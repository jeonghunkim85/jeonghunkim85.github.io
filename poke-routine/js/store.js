// store.js — 상태 스키마, localStorage 저장, 세이브 내보내기/불러오기 검증
import { dateKey, isDateKey, isTimeString, uid, clamp, WEEKDAYS } from './util.js';
import { normalizeHistory } from './history.js';

export const SAVE_KEY = 'pokeroutine.save.v1';
export const SCHEMA_VERSION = 2;
export const GROWTH_MODES = ['relaxed', 'evolve', 'fast'];
export const STATUSES = ['pending', 'done', 'late', 'missed'];

/* ── 배틀 설정·세이브 기본값 (v2 · 안드로이드와 같은 이름·범위) ──
   ticketMode: 'goal'(기본 — 오늘 목표 달성 시 maxTickets 장이 열림) | 'check'(체크 1개당 1장) */
export const BATTLE_TICKET_MODES = ['goal', 'check'];
export const BATTLE_DEFAULTS = { enabled: true, ticketMode: 'goal', maxTickets: 2, dailyCoinCap: 40, practice: false };
export const BATTLE_TICKET_MIN = 1;
export const BATTLE_TICKET_MAX = 5;
export const BATTLE_COIN_CAP_MIN = 0;
export const BATTLE_COIN_CAP_MAX = 100;
export const BATTLE_BADGES = ['fire', 'grass', 'water', 'psychic'];
export const BATTLE_TIERS = ['practice', 'gym', 'champion'];
export const BATTLE_RESULTS = ['win', 'lose', 'draw'];
export const BATTLE_MOVE_CACHE_MAX = 120;
export const BATTLE_RECENT_MAX = 20;

export function clampBattleTickets(v, fallback = BATTLE_DEFAULTS.maxTickets) {
  if (v === null || v === undefined || v === '') return fallback;
  const n = Number(v);
  if (!Number.isFinite(n)) return fallback;
  return clamp(Math.round(n), BATTLE_TICKET_MIN, BATTLE_TICKET_MAX);
}

/** 하루 배틀 코인 상한 — 0~100, 10 단위로 맞춘다 */
export function clampBattleCoinCap(v, fallback = BATTLE_DEFAULTS.dailyCoinCap) {
  if (v === null || v === undefined || v === '') return fallback;
  const n = Number(v);
  if (!Number.isFinite(n)) return fallback;
  return clamp(Math.round(n / 10) * 10, BATTLE_COIN_CAP_MIN, BATTLE_COIN_CAP_MAX);
}

export function makeBattleSettings(src = {}) {
  const s = src && typeof src === 'object' ? src : {};
  return {
    enabled: s.enabled !== false,
    ticketMode: BATTLE_TICKET_MODES.includes(s.ticketMode) ? s.ticketMode : 'goal',
    maxTickets: clampBattleTickets(s.maxTickets),
    dailyCoinCap: clampBattleCoinCap(s.dailyCoinCap),
    practice: !!s.practice,
  };
}

function normRecentBattle(raw) {
  if (!raw || typeof raw !== 'object') return null;
  const tier = BATTLE_TIERS.includes(raw.tier) ? raw.tier : null;
  const result = BATTLE_RESULTS.includes(raw.result) ? raw.result : null;
  if (!tier || !result) return null;
  return {
    at: typeof raw.at === 'string' ? raw.at : new Date().toISOString(),
    date: isDateKey(raw.date) ? raw.date : null,
    time: isTimeString(raw.time) ? raw.time : '00:00',
    tier,
    result,
    turns: Math.max(0, Math.round(Number(raw.turns) || 0)),
    coins: Math.max(0, Math.round(Number(raw.coins) || 0)),
    party: Array.isArray(raw.party) ? raw.party.slice(0, 6).map(String) : [],
    survivors: Math.max(0, Math.round(Number(raw.survivors) || 0)),
    opponent: String(raw.opponent || '').slice(0, 40),
    opponentParty: Array.isArray(raw.opponentParty) ? raw.opponentParty.slice(0, 6).map(Number).filter((n) => Number.isFinite(n)) : [],
    badge: typeof raw.badge === 'string' ? raw.badge.slice(0, 20) : null,
  };
}

/**
 * 최상위 battle 블록 정규화.
 * pokedexKeys(Set)를 주면 party 에서 도감에 없는 key·중복·7번째 칸을 버린다.
 * date 가 activeDate 와 다르면 일일 값(usedToday·coinsToday·wins·losses)만 0으로 초기화한다.
 */
export function makeBattleState(src, activeDate, pokedexKeys = null) {
  const raw = src && typeof src === 'object' ? src : {};
  const today = isDateKey(activeDate) ? activeDate : dateKey();
  const sameDay = raw.date === today;
  const validKeys = pokedexKeys instanceof Set ? pokedexKeys : null;
  const party = [];
  if (Array.isArray(raw.party)) {
    for (const k of raw.party) {
      const key = String(k);
      if (party.includes(key)) continue;
      if (validKeys && !validKeys.has(key)) continue;
      party.push(key);
      if (party.length >= 6) break;
    }
  }
  const moveCache = {};
  if (raw.moveCache && typeof raw.moveCache === 'object' && !Array.isArray(raw.moveCache)) {
    let n = 0;
    for (const [sid, list] of Object.entries(raw.moveCache)) {
      if (n >= BATTLE_MOVE_CACHE_MAX) break;
      if (!/^\d+$/.test(sid)) continue;
      if (!Array.isArray(list) || list.length !== 4) continue;
      const moves = list.map((x) => String(x).slice(0, 40));
      if (new Set(moves).size !== 4) continue;
      moveCache[sid] = moves;
      n += 1;
    }
  }
  const badges = [];
  if (Array.isArray(raw.badges)) {
    for (const b of raw.badges) if (BATTLE_BADGES.includes(b) && !badges.includes(b)) badges.push(b);
  }
  const recent = [];
  if (Array.isArray(raw.recent)) {
    for (const r of raw.recent) {
      const n = normRecentBattle(r);
      if (n) recent.push(n);
      if (recent.length >= BATTLE_RECENT_MAX) break;
    }
  }
  return {
    date: today,
    usedToday: sameDay ? Math.max(0, Math.round(Number(raw.usedToday) || 0)) : 0,
    coinsToday: sameDay ? Math.max(0, Math.min(BATTLE_COIN_CAP_MAX, Math.round(Number(raw.coinsToday) || 0))) : 0,
    winsToday: sameDay ? Math.max(0, Math.round(Number(raw.winsToday) || 0)) : 0,
    lossesToday: sameDay ? Math.max(0, Math.round(Number(raw.lossesToday) || 0)) : 0,
    badges,
    trophy: !!raw.trophy,
    party,
    moveCache,
    recent,
  };
}

export const DEFAULT_PIN = '0000';
export const PIN_PATTERN = /^\d{4}$/;

/* 도감 마일스톤 보너스 설정 기본값 — 안드로이드 앱(data/Models.kt·game/Shop.kt)과 같은 이름·범위를 쓴다 */
export const DEX_MILESTONE_UNIT_DEFAULT = 10;
export const DEX_MILESTONE_COINS_DEFAULT = 200;
export const DEX_MILESTONE_UNIT_MIN = 1;
export const DEX_MILESTONE_UNIT_MAX = 100;
export const DEX_MILESTONE_COINS_MAX = 10000;

/** 마리 수 단위 — 비었거나 숫자가 아니면 기본값 10, 숫자면 1~100으로 맞춘다 */
export function clampDexUnit(v, fallback = DEX_MILESTONE_UNIT_DEFAULT) {
  if (v === null || v === undefined || v === '') return fallback;
  const n = Number(v);
  if (!Number.isFinite(n)) return fallback;
  return clamp(Math.round(n), DEX_MILESTONE_UNIT_MIN, DEX_MILESTONE_UNIT_MAX);
}

/** 보너스 코인 — 0이면 꺼짐. 숫자가 아니면 기본값 200 */
export function clampDexCoins(v, fallback = DEX_MILESTONE_COINS_DEFAULT) {
  if (v === null || v === undefined || v === '') return fallback;
  const n = Number(v);
  if (!Number.isFinite(n)) return fallback;
  return clamp(Math.round(n), 0, DEX_MILESTONE_COINS_MAX);
}

/** 가방에 담기는 소모품 키(코인 상점 구매 → 가방 사용) */
export const BAG_KEYS = ['candy', 'mint', 'eggNormal', 'eggGreat', 'eggRare'];
export const EGG_TIERS = ['normal', 'great', 'rare'];

export function makeBag(src = {}) {
  const bag = {};
  for (const k of BAG_KEYS) bag[k] = Math.max(0, Math.round(Number(src && src[k]) || 0));
  return bag;
}

/** 서은이의 실제 데일리 체크리스트 5개 (신규 사용자·'기본 체크리스트 적용' 시 사용) */
export const DEFAULT_ROUTINES = [
  { title: '아침에 일찍 일어나기', emoji: '⏰', deadline: '07:50', days: [0, 1, 2, 3, 4, 5, 6] },
  { title: '수학 1 페이지', emoji: '✏️', deadline: null, days: [0, 1, 2, 3, 4, 5, 6] },
  { title: '영어(라즈) 1권', emoji: '📚', deadline: null, days: [0, 1, 2, 3, 4, 5, 6] },
  { title: '줄넘기 20회', emoji: '🏃', deadline: null, days: [0, 1, 2, 3, 4, 5, 6] },
  { title: '샤워하기', emoji: '🚿', deadline: '21:30', days: [0, 1, 2, 3, 4, 5, 6] },
];

export function makeRoutine(src = {}) {
  const days = Array.isArray(src.days)
    ? src.days.map(Number).filter((d) => Number.isInteger(d) && d >= 0 && d <= 6)
    : [0, 1, 2, 3, 4, 5, 6];
  return {
    id: typeof src.id === 'string' && src.id ? src.id : uid('rt'),
    title: String(src.title || '새 루틴').slice(0, 60),
    emoji: String(src.emoji || '✅').slice(0, 8),
    deadline: isTimeString(src.deadline) ? src.deadline : null,
    days: Array.from(new Set(days)).sort((a, b) => a - b),
    active: src.active !== false,
    /* 어려운 항목에 주는 2배 XP 표시 — 없던 세이브는 false로 읽힌다 */
    doubleXp: !!src.doubleXp,
    createdAt: src.createdAt || new Date().toISOString(),
  };
}

export function createDefaultState() {
  const today = dateKey();
  const now = new Date().toISOString();
  return {
    version: SCHEMA_VERSION,
    createdAt: now,
    settings: {
      dailyGoalCount: 0, growthMode: 'evolve', soundEnabled: true,
      dexMilestoneUnit: DEX_MILESTONE_UNIT_DEFAULT, dexMilestoneCoins: DEX_MILESTONE_COINS_DEFAULT,
      /* 배틀 설정 — 기본: 켜짐 · 목표 달성 시 지급 · 하루 2장 · 코인 상한 40 · 연습 OFF */
      battle: makeBattleSettings({}),
    },
    routines: DEFAULT_ROUTINES.map((r) => makeRoutine(r)),
    dailyLogs: {},
    pokemon: { current: null, pokedex: [], counter: 0 },
    /* 상점 재화 — 루틴 체크 XP와 같은 양(1 XP = 1 코인)이 쌓인다 */
    coins: 0,
    bag: makeBag(),
    shinyCharm: false,
    /* 이로치 천장(Pity) — 마지막 이로치 이후 연속 일반 알 횟수. 이로치가 나오면 0으로 돌아간다 */
    shinyPity: 0,
    /* 도감 마일스톤 보너스 — 마지막으로 정산한 단위(도감 수 배수). 새 세이브는 0에서 시작한다 */
    dexMilestone: { reached: 0 },
    /* 활동 기록 — 아이템 획득·사용·판매, 포켓몬 획득, 배틀(history.js). 없던 세이브는 빈 목록으로 열린다 */
    history: [],
    /* 배틀 세이브(v2) — 일일 값·배지·트로피·파티·기술 캐시·최근 전적 */
    battle: makeBattleState(null, today, new Set()),
    /* 부모님 잠금(PIN)과 서버 동기화 설정은 이 기기에만 남는다(세이브 내보내기·서버 업로드 제외) */
    security: { pin: DEFAULT_PIN, pinChanged: false, updatedAt: now },
    sync: {
      enabled: false, autoSync: true, clientId: '', user: null,
      lastSyncAt: null, driveFileId: null, driveModifiedTime: null,
    },
    meta: { activeDate: today, lastOpenedAt: now, savedAt: now },
  };
}

/* ── 정규화(불러오기·마이그레이션 공용) ─────────────── */
function normItem(raw) {
  if (!raw || typeof raw !== 'object') return null;
  const title = String(raw.title || '').trim();
  if (!title) return null;
  return {
    id: typeof raw.id === 'string' && raw.id ? raw.id : uid('it'),
    routineId: typeof raw.routineId === 'string' ? raw.routineId : null,
    title: title.slice(0, 80),
    emoji: String(raw.emoji || '✅').slice(0, 8),
    deadline: isTimeString(raw.deadline) ? raw.deadline : null,
    isAdHoc: !!raw.isAdHoc,
    carryOver: !!raw.carryOver,
    doubleXp: !!raw.doubleXp,
    status: STATUSES.includes(raw.status) ? raw.status : 'pending',
    completedAt: isTimeString(raw.completedAt) ? raw.completedAt : null,
    xpEarned: Number(raw.xpEarned) || 0,
    xpMax: Number(raw.xpMax) || 0,
    retro: !!raw.retro,
  };
}

function normSyncUser(raw) {
  if (!raw || typeof raw !== 'object') return null;
  const sub = String(raw.sub || '').slice(0, 64);
  if (!sub) return null;
  return {
    sub,
    email: String(raw.email || '').slice(0, 120),
    name: String(raw.name || '').slice(0, 80),
    picture: String(raw.picture || '').slice(0, 400),
  };
}

function normLog(key, raw) {
  const items = Array.isArray(raw?.items) ? raw.items.map(normItem).filter(Boolean) : [];
  return {
    date: key,
    items,
    goal: Number(raw?.goal) || 0,
    goalAchieved: !!raw?.goalAchieved,
    confirmed: !!raw?.confirmed,
    xpGranted: Math.max(0, Number(raw?.xpGranted) || 0),
    coinsGranted: Math.max(0, Math.round(Number(raw?.coinsGranted) || 0)),
    goalBonusGranted: !!raw?.goalBonusGranted,
    editedAt: typeof raw?.editedAt === 'string' ? raw.editedAt : null,
    createdAt: raw?.createdAt || new Date().toISOString(),
  };
}

function normCurrent(raw) {
  if (!raw || typeof raw !== 'object') return null;
  const xp = Number(raw.xp);
  const safeXp = Number.isFinite(xp) ? clamp(xp, 0, 1000) : 0;
  const stage = ['egg', 'hatched', 'evolved1', 'evolved2'].includes(raw.stage) ? raw.stage : 'egg';
  const chainIds = Array.isArray(raw.chainIds) ? raw.chainIds.map(Number).filter((n) => Number.isFinite(n) && n > 0) : [];
  const names = Array.isArray(raw.names) ? raw.names.map((s) => String(s).slice(0, 40)) : [];
  const speciesId = Number(raw.speciesId);
  return {
    id: typeof raw.id === 'string' && raw.id ? raw.id : uid('pk'),
    stage,
    speciesId: Number.isFinite(speciesId) && speciesId > 0 ? speciesId : null,
    dexNo: Number(raw.dexNo) || (Number.isFinite(speciesId) ? speciesId : 0),
    name: String(raw.name || '알').slice(0, 40),
    chainIds,
    names,
    isShiny: !!raw.isShiny,
    nature: String(raw.nature || '명랑').slice(0, 20),
    xp: safeXp,
    nextThreshold: 100,
    hatchedAt: isDateKey(raw.hatchedAt) ? raw.hatchedAt : null,
    placedAt: raw.placedAt || new Date().toISOString(),
    xpBase: Number.isFinite(Number(raw.xpBase)) ? Number(raw.xpBase) : safeXp,
    xpBaseDate: isDateKey(raw.xpBaseDate) ? raw.xpBaseDate : null,
    xpBaseDayValue: Number.isFinite(Number(raw.xpBaseDayValue)) ? Number(raw.xpBaseDayValue) : 0,
    pending: raw.pending === undefined ? !speciesId : !!raw.pending,
    eggTier: EGG_TIERS.includes(raw.eggTier) ? raw.eggTier : null,
    /* 이 개체로 이미 도감에 등록한 진화 단계 인덱스(중복 카운트 방지) */
    dexStages: Array.isArray(raw.dexStages)
      ? Array.from(new Set(raw.dexStages.map(Number).filter((n) => Number.isInteger(n) && n >= 0 && n <= 3)))
      : [],
  };
}

function normDexEntry(raw) {
  if (!raw || typeof raw !== 'object') return null;
  const speciesId = Number(raw.speciesId);
  if (!Number.isFinite(speciesId) || speciesId <= 0) return null;
  return {
    key: String(raw.key || `${speciesId}${raw.isShiny ? '-s' : ''}`),
    id: typeof raw.id === 'string' && raw.id ? raw.id : uid('dx'),
    speciesId,
    dexNo: Number(raw.dexNo) || speciesId,
    name: String(raw.name || '').slice(0, 40),
    finalId: Number(raw.finalId) || speciesId,
    isShiny: !!raw.isShiny,
    nature: String(raw.nature || '').slice(0, 20),
    generation: Number(raw.generation) || 0,
    hatchedAt: isDateKey(raw.hatchedAt) ? raw.hatchedAt : null,
    graduatedAt: isDateKey(raw.graduatedAt) ? raw.graduatedAt : null,
    lastGraduatedAt: isDateKey(raw.lastGraduatedAt) ? raw.lastGraduatedAt : null,
    chainIds: Array.isArray(raw.chainIds) ? raw.chainIds.map(Number).filter(Boolean) : [],
    names: Array.isArray(raw.names) ? raw.names.map(String) : [],
    count: Math.max(1, Number(raw.count) || 1),
    /* 진화 단계(1=부화형, 2=1차 진화, 3=최종 진화) — 단계별 도감 등록에 사용 */
    stage: Math.max(1, Math.min(3, Math.round(Number(raw.stage) || 0))) || 1,
    stageCount: Math.max(1, Math.min(3, Math.round(Number(raw.stageCount) || 0))) || 1,
    firstSeenAt: isDateKey(raw.firstSeenAt) ? raw.firstSeenAt : null,
    lastSeenAt: isDateKey(raw.lastSeenAt) ? raw.lastSeenAt : null,
    source: String(raw.source || '').slice(0, 16) || null,
  };
}

export function normalizeState(raw) {
  const base = createDefaultState();
  if (!raw || typeof raw !== 'object') return base;

  const s = raw.settings && typeof raw.settings === 'object' ? raw.settings : {};
  const goal = Number(s.dailyGoalCount);
  base.settings.dailyGoalCount = Number.isFinite(goal) ? clamp(Math.round(goal), 0, 30) : 0;
  base.settings.growthMode = GROWTH_MODES.includes(s.growthMode) ? s.growthMode : 'evolve';
  base.settings.soundEnabled = s.soundEnabled !== false;
  base.settings.dexMilestoneUnit = clampDexUnit(s.dexMilestoneUnit);
  base.settings.dexMilestoneCoins = clampDexCoins(s.dexMilestoneCoins);
  base.settings.battle = makeBattleSettings(s.battle);

  if (Array.isArray(raw.routines)) {
    base.routines = raw.routines
      .filter((r) => r && typeof r === 'object' && String(r.title || '').trim())
      .map((r) => makeRoutine(r));
  }

  base.dailyLogs = {};
  if (raw.dailyLogs && typeof raw.dailyLogs === 'object') {
    for (const [key, log] of Object.entries(raw.dailyLogs)) {
      if (!isDateKey(key)) continue;
      base.dailyLogs[key] = normLog(key, log);
    }
  }

  base.coins = Math.max(0, Math.min(99999999, Math.round(Number(raw.coins) || 0)));
  base.bag = makeBag(raw.bag && typeof raw.bag === 'object' ? raw.bag : {});
  base.shinyCharm = !!raw.shinyCharm;
  /* 이로치 천장 — 없던 세이브는 0, 음수·소수는 정리한다 */
  base.shinyPity = Math.max(0, Math.floor(Number(raw.shinyPity) || 0));
  /* 활동 기록 — 필드가 없던 예전 세이브는 빈 목록 */
  base.history = normalizeHistory(raw.history);

  const pk = raw.pokemon && typeof raw.pokemon === 'object' ? raw.pokemon : {};
  base.pokemon.current = normCurrent(pk.current);
  base.pokemon.pokedex = Array.isArray(pk.pokedex) ? pk.pokedex.map(normDexEntry).filter(Boolean) : [];
  base.pokemon.counter = Number(pk.counter) || base.pokemon.pokedex.length;

  /* 도감 마일스톤 — 필드가 없던 기존 세이브는 지금 도감 수 이하 마일스톤을 이미 달성한 것으로
     기준만 잡아 두어(소급 지급 없음) 앞으로 새 단위를 넘을 때부터 코인을 준다. */
  const dm = raw.dexMilestone && typeof raw.dexMilestone === 'object' ? raw.dexMilestone : null;
  const dmReached = dm ? Number(dm.reached) : NaN;
  if (Number.isFinite(dmReached) && dmReached >= 0) {
    base.dexMilestone.reached = Math.round(dmReached);
  } else {
    const cnt = base.pokemon.pokedex.length;
    const u = base.settings.dexMilestoneUnit;
    base.dexMilestone.reached = Math.floor(cnt / u) * u;
  }

  if (base.pokemon.current && !base.pokemon.current.xpBaseDate) {
    // 다른 기기에서 가져온 세이브: 오늘부터 이어서 키운다
    base.pokemon.current.xpBaseDate = dateKey();
    base.pokemon.current.xpBaseDayValue = 0;
  }

  const sec = raw.security && typeof raw.security === 'object' ? raw.security : {};
  const pin = String(sec.pin || '');
  if (PIN_PATTERN.test(pin)) {
    base.security.pin = pin;
    base.security.pinChanged = !!sec.pinChanged || pin !== DEFAULT_PIN;
  }
  if (typeof sec.updatedAt === 'string') base.security.updatedAt = sec.updatedAt;

  const sy = raw.sync && typeof raw.sync === 'object' ? raw.sync : {};
  base.sync.enabled = !!sy.enabled;
  base.sync.autoSync = sy.autoSync !== false;
  base.sync.clientId = String(sy.clientId || '').trim().slice(0, 200);
  base.sync.lastSyncAt = typeof sy.lastSyncAt === 'string' ? sy.lastSyncAt : null;
  base.sync.driveFileId = typeof sy.driveFileId === 'string' ? sy.driveFileId.slice(0, 200) : null;
  base.sync.driveModifiedTime = typeof sy.driveModifiedTime === 'string' ? sy.driveModifiedTime : null;
  base.sync.user = normSyncUser(sy.user);

  base.createdAt = raw.createdAt || base.createdAt;
  base.meta.activeDate = isDateKey(raw.meta?.activeDate) ? raw.meta.activeDate : dateKey();
  base.meta.lastOpenedAt = raw.meta?.lastOpenedAt || base.meta.lastOpenedAt;
  /* 배틀(v2) — 없던 v1 세이브에는 기본 블록을 채우고, 도감 key 기준으로 파티를 정리한다 */
  base.battle = makeBattleState(raw.battle, base.meta.activeDate, new Set(base.pokemon.pokedex.map((e) => e.key)));
  return base;
}

/* ── 저장/불러오기 ──────────────────────────────── */
export function loadState() {
  let raw = null;
  try { raw = localStorage.getItem(SAVE_KEY); } catch (e) { raw = null; }
  if (!raw) {
    const fresh = createDefaultState();
    saveState(fresh);
    return fresh;
  }
  try {
    return normalizeState(JSON.parse(raw));
  } catch (e) {
    console.warn('[포켓루틴] 저장된 데이터를 읽지 못했습니다.', e);
    return createDefaultState();
  }
}

export function saveState(state) {
  try {
    state.meta = state.meta || {};
    state.meta.savedAt = new Date().toISOString();
    localStorage.setItem(SAVE_KEY, JSON.stringify(state));
    return true;
  } catch (e) {
    console.warn('[포켓루틴] 저장 실패', e);
    return false;
  }
}

export function clearSave() {
  try { localStorage.removeItem(SAVE_KEY); } catch (e) { /* noop */ }
}

/* ── 내보내기 ───────────────────────────────────── */
export function buildExport(state) {
  const payload = {
    version: SCHEMA_VERSION,
    exportedAt: new Date().toISOString(),
    settings: { ...state.settings },
    routines: state.routines.map((r) => ({ ...r, days: r.days.slice() })),
    dailyLogs: JSON.parse(JSON.stringify(state.dailyLogs)),
    pokemon: {
      current: state.pokemon.current ? { ...state.pokemon.current, dexStages: (state.pokemon.current.dexStages || []).slice() } : null,
      pokedex: state.pokemon.pokedex.map((e) => ({ ...e })),
    },
    coins: Math.max(0, Number(state.coins) || 0),
    bag: makeBag(state.bag),
    shinyCharm: !!state.shinyCharm,
    shinyPity: Math.max(0, Math.floor(Number(state.shinyPity) || 0)),
    dexMilestone: { reached: Math.max(0, Math.round(Number(state.dexMilestone && state.dexMilestone.reached) || 0)) },
    history: normalizeHistory(state.history).map((e) => ({ ...e })),
    battle: makeBattleState(state.battle, state.meta.activeDate, new Set(state.pokemon.pokedex.map((e) => e.key))),
    meta: { activeDate: state.meta.activeDate },
  };
  return payload;
}

export function exportJson(state) {
  return JSON.stringify(buildExport(state), null, 2);
}

/* ── 불러오기 검증 ──────────────────────────────── */
export function validateSave(raw) {
  const errors = [];
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) {
    return { ok: false, errors: ['JSON 최상위가 객체가 아닙니다.'], summary: null };
  }
  const version = Number(raw.version);
  if (!Number.isFinite(version) || version < 1) errors.push('version 값이 없습니다.');
  if (version > SCHEMA_VERSION) errors.push(`지원하지 않는 버전입니다 (v${version}).`);
  if (raw.routines !== undefined && !Array.isArray(raw.routines)) errors.push('routines 가 배열이 아닙니다.');
  if (raw.dailyLogs !== undefined && (typeof raw.dailyLogs !== 'object' || Array.isArray(raw.dailyLogs))) {
    errors.push('dailyLogs 가 객체가 아닙니다.');
  }
  if (raw.pokemon !== undefined && (typeof raw.pokemon !== 'object' || Array.isArray(raw.pokemon))) {
    errors.push('pokemon 이 객체가 아닙니다.');
  }
  const looksLikeOurs = raw.settings || raw.routines || raw.dailyLogs || raw.pokemon;
  if (!looksLikeOurs) errors.push('포켓루틴 세이브 형식이 아닙니다.');

  if (errors.length) return { ok: false, errors, summary: null };

  const normalized = normalizeState(raw);
  const days = Object.keys(normalized.dailyLogs).length;
  const items = Object.values(normalized.dailyLogs).reduce((a, l) => a + l.items.length, 0);
  const summary = {
    version: normalized.version,
    routines: normalized.routines.length,
    days,
    items,
    pokemon: normalized.pokemon.pokedex.length,
    hasCurrent: !!normalized.pokemon.current,
    coins: normalized.coins,
    bagItems: Object.values(normalized.bag).reduce((a, n) => a + n, 0),
    shinyCharm: normalized.shinyCharm,
    battleParty: normalized.battle.party.length,
    battleBadges: normalized.battle.badges.length,
    activeDate: normalized.meta.activeDate,
    dateRange: days
      ? `${Object.keys(normalized.dailyLogs).sort()[0]} ~ ${Object.keys(normalized.dailyLogs).sort().slice(-1)[0]}`
      : '—',
  };
  return { ok: true, errors: [], summary, normalized };
}

export function weekdaysText(days) {
  const arr = Array.isArray(days) ? days.slice().sort((a, b) => a - b) : [];
  return arr.map((d) => WEEKDAYS[d]).join('·');
}
