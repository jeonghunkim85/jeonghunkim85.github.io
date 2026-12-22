// game.js — XP 계산, 부화/진화/졸업 진행, 오늘의 체크리스트 관리
import {
  dateKey, weekdayOf, addDays, nowHHMM, hhmmToMin, uid, clamp, round1, generationOf, formatDateShort,
} from './util.js';
import { DEFAULT_ROUTINES } from './store.js';
import * as history from './history.js';

export const GRADUATE_XP = 100;
/** 루틴 XP → 코인 비율(1 XP = 1 코인) — shop.js 와 history.js 가 같은 값을 쓴다 */
export const COIN_PER_XP = 1;
export const THRESHOLDS = [30, 60, 85];
export const STAGE_KEYS = ['egg', 'hatched', 'evolved1', 'evolved2'];
export const BUDGET = { relaxed: 40, evolve: 100, fast: 200 };
export const SHINY_RATE = 1 / 32;
export const SHINY_CHARM_RATE = 1 / 8;
/* 이로치 천장(pity) 확률 곡선 — 마지막 이로치 이후 연속 일반 알 횟수(state.shinyPity)로 회차를 센다.
   빛나는 부적 보유: 1~8회 12.5% → 9회 22.5% → 10회 32.5% → 11회 42.5% → 12회 100%
   부적 미보유:      1~24회 3.125% → 25회부터 +4%p씩 → 40회 100%
   UI(game.shinyPityInfo)와 확률 계산(shinyRateOf)이 같은 상수를 쓴다. */
export const SHINY_PITY_CHARM = { base: SHINY_CHARM_RATE, softStart: 9, step: 0.10, hardCap: 12 };
export const SHINY_PITY_NORMAL = { base: SHINY_RATE, softStart: 25, step: 0.04, hardCap: 40 };
export const EGG_TIER_KEYS = ['normal', 'great', 'rare'];
/* 홈 화면 위젯·앱 표시용 단계 이름(화면의 이모지 라벨과 같은 단계) */
export const STAGE_LABEL = ['알', '부화', '1진화', '2진화'];

/** 천장 곡선 선택 — 빛나는 부적 보유 여부에 따른다 */
export function shinyPityConfig(state) {
  return state && state.shinyCharm ? SHINY_PITY_CHARM : SHINY_PITY_NORMAL;
}

/**
 * 이로치 부화 확률 — 빛나는 부적 보유 여부와 천장(shinyPity)에 따른 소프트/하드 천장 곡선.
 * 이번에 굴릴 회차 roll = max(0, shinyPity) + 1.
 * · roll >= hardCap  → 1 (확정 이로치, api.resolveLine 은 rng() < 1 이라 항상 이로치)
 * · roll >= softStart → min(1, base + (roll - softStart + 1) * step)
 * · 그 외 → base
 */
export function shinyRateOf(state) {
  const cfg = shinyPityConfig(state);
  const roll = Math.max(0, Math.floor(Number(state && state.shinyPity) || 0)) + 1;
  if (roll >= cfg.hardCap) return 1;
  if (roll >= cfg.softStart) return Math.min(1, cfg.base + (roll - cfg.softStart + 1) * cfg.step);
  return cfg.base;
}

/** 상점 UI·테스트가 같은 상수·계산을 재사용하는 천장 정보(중복 상수 금지) */
export function shinyPityInfo(state) {
  const cfg = shinyPityConfig(state);
  const hasCharm = !!(state && state.shinyCharm);
  const pity = Math.max(0, Math.floor(Number(state && state.shinyPity) || 0));
  const roll = pity + 1;
  const rate = shinyRateOf(state);
  const guaranteed = rate >= 1;
  return {
    hasCharm,
    pity,
    roll,
    cap: cfg.hardCap,
    hardCap: cfg.hardCap,
    softStart: cfg.softStart,
    step: cfg.step,
    base: cfg.base,
    /* 표시용 진행도 — 부적을 뒤늦게 사서 현재 pity 가 천장을 넘겨도 '천장 직전'으로 보여 준다 */
    progress: Math.min(pity, cfg.hardCap - 1),
    rate,
    guaranteed,
    soft: !guaranteed && roll >= cfg.softStart,
  };
}

export const NATURES = [
  '명랑', '조심', '대담', '차분', '용감', '온순', '장난', '느긋', '수줍', '의젓',
  '총명', '쾌활', '성실', '냉정', '유순', '겁쟁이', '발랄', '고집', '덤벙', '애교',
  '무사태평', '혼란', '천진난만', '외강내유', '냉소',
];

export function growthBudget(state) {
  return BUDGET[state.settings.growthMode] || BUDGET.evolve;
}

export function goalCount(state, total) {
  const raw = Number(state.settings.dailyGoalCount) || 0;
  if (raw > 0) return Math.max(1, Math.min(Math.round(raw), Math.max(total, 1)));
  return Math.max(total, 1);
}

/** 오늘(또는 지정 날짜)의 XP·달성률 계산. 각 항목의 xpEarned/xpMax 도 함께 갱신한다. */
export function dayStats(state, key) {
  const log = state.dailyLogs[key] || null;
  const items = log ? log.items : [];
  const total = items.length;
  const budget = growthBudget(state);
  const goal = goalCount(state, total);
  const per = budget / goal;
  let done = 0, late = 0, pending = 0, missed = 0, earned = 0;
  for (const it of items) {
    /* 어려운 항목(doubleXp)은 기본 XP의 두 배 — 지각도 두 배 기준의 70% */
    const itemPer = per * (it.doubleXp ? 2 : 1);
    let e = 0;
    if (it.status === 'done') { e = itemPer; done += 1; }
    else if (it.status === 'late') { e = itemPer * 0.7; late += 1; }
    else if (it.status === 'missed') { missed += 1; }
    else pending += 1;
    earned += e;
    it.xpMax = round1(itemPer);
    it.xpEarned = round1(e);
  }
  /* 하루 XP 상한 없음 — 목표 개수를 넘겨 완료한 만큼 전부 적립한다(지각 70%).
     budget·goal 은 항목당 기본 XP(per = budget / goal)와 목표 달성 판정의 기준으로만 쓴다. */
  const xpEarned = round1(earned);
  const ratio = total ? (done + late) / total : 0;
  /* 목표 달성 = 오늘 목표 개수를 다 채쳤거나(지각 포함) XP 예산을 채웠을 때 */
  const goalAchieved = (done + late) >= goal || xpEarned >= budget - 0.001;
  if (log) {
    log.goal = goal;
    log.goalAchieved = goalAchieved;
  }
  return {
    log, budget, goal, per, total, done, late, pending, missed, xpEarned, ratio,
    /* percent = 진행 바 너비용(100%에서 멈춘다). 상한이 없어 예산을 넘길 수 있으므로
       실제 획득 비율은 percentActual 로 따로 둔다. */
    percent: budget ? Math.min(100, Math.round((xpEarned / budget) * 100)) : 0,
    percentActual: budget ? Math.round((xpEarned / budget) * 100) : 0,
    xpOver: budget ? round1(Math.max(0, xpEarned - budget)) : round1(Math.max(0, xpEarned)),
    goalAchieved,
  };
}

/** 달력/통계용 요약 — 상태를 건드리지 않는다. */
export function summarize(state, log) {
  if (!log || !Array.isArray(log.items) || !log.items.length) {
    return { total: 0, done: 0, ratio: 0, achieved: false, goalReached: false, hasData: false, xp: 0 };
  }
  const total = log.items.length;
  const budget = growthBudget(state);
  const per = budget / goalCount(state, total);
  let done = 0, earned = 0;
  for (const it of log.items) {
    const itemPer = per * (it.doubleXp ? 2 : 1);
    if (it.status === 'done') { done += 1; earned += itemPer; }
    else if (it.status === 'late') { done += 1; earned += itemPer * 0.7; }
  }
  return {
    total, done,
    ratio: total ? done / total : 0,
    achieved: total > 0 && done >= total,
    goalReached: earned >= budget - 0.001,
    hasData: true,
    /* 하루 상한 없이 그날 완료한 만큼 전부(지각 70%) */
    xp: round1(earned),
  };
}

export function stageIndexFor(xp) {
  if (xp < THRESHOLDS[0]) return 0;
  if (xp < THRESHOLDS[1]) return 1;
  if (xp < THRESHOLDS[2]) return 2;
  return 3;
}

export function liveXp(p, key, dayXp) {
  if (!p) return 0;
  const base = Number(p.xpBase) || 0;
  const diff = p.xpBaseDate === key ? dayXp - (Number(p.xpBaseDayValue) || 0) : dayXp;
  return Math.max(0, base + diff);
}

export function stageVisual(p) {
  const idx = Math.max(0, STAGE_KEYS.indexOf(p.stage));
  const ids = Array.isArray(p.chainIds) && p.chainIds.length ? p.chainIds : (p.speciesId ? [p.speciesId] : []);
  const names = Array.isArray(p.names) && p.names.length
    ? p.names
    : (p.name && p.name !== '알' ? [p.name] : []);
  const lastIdx = Math.max(ids.length - 1, 0);
  const i = Math.min(Math.max(idx - 1, 0), lastIdx);
  return {
    stageIndex: idx,
    spriteId: ids[i] || p.speciesId || 0,
    name: idx === 0 ? '알' : (names[i] || p.name || '포켓몬'),
    chainNames: names.slice(0, 3),
    chainIds: ids.slice(0, 3),
    maxStage: Math.min(Math.max(ids.length, 1), 3),
  };
}

/* 안드로이드 위젯용 요약 — renderStage()와 같은 기준으로 이름·단계·XP·진행률·오늘 완료를 계산한다.
   (스프라이트 URL은 순환 import를 피하려고 호출하는 쪽에서 api.js로 붙인다) */
export function widgetSnapshot(state, key = state.meta && state.meta.activeDate) {
  const k = key || dateKey();
  const p = state.pokemon && state.pokemon.current;
  const stats = dayStats(state, k);
  const xp = p ? liveXp(p, k, stats.xpEarned) : 0;
  const visualIdx = p && p.speciesId ? stageIndexFor(xp) : 0;
  const isEgg = visualIdx === 0;
  /* 화면(stageVisual+stageIndexFor)과 같은 매핑: XP 단계에 맞는 진화 전 이름·스프라이트 */
  const ids = p && Array.isArray(p.chainIds) && p.chainIds.length ? p.chainIds : (p && p.speciesId ? [p.speciesId] : []);
  const names = p && Array.isArray(p.names) && p.names.length
    ? p.names
    : (p && p.name && p.name !== '알' ? [p.name] : []);
  const i = Math.min(Math.max(visualIdx - 1, 0), Math.max(ids.length - 1, 0));
  const target = GRADUATE_XP;
  return {
    pokemonName: isEgg ? '신비한 알' : (names[i] || (p && p.name) || '포켓몬'),
    stageLabel: STAGE_LABEL[visualIdx] || STAGE_LABEL[0],
    stageIndex: visualIdx,
    isEgg,
    spriteId: isEgg ? 0 : (ids[i] || (p && p.speciesId) || 0),
    isShiny: !!(p && p.isShiny && !isEgg),
    xp: Math.round(xp),
    xpTarget: target,
    progressPct: Math.max(0, Math.min(100, Math.round((xp / target) * 100))),
    todayDone: stats.done + stats.late,
    todayTotal: stats.total,
    coins: Math.max(0, Math.round(Number(state.coins) || Number(state.shop && state.shop.coins) || 0)),
    date: k,
  };
}

export function newEgg(state, opts = {}) {
  const xpBase = Math.max(0, Number(opts.xpBase) || 0);
  state.pokemon.counter = (Number(state.pokemon.counter) || 0) + 1;
  return {
    id: uid('pk'),
    stage: 'egg',
    speciesId: null,
    dexNo: 0,
    name: '알',
    chainIds: [],
    names: [],
    isShiny: false,
    nature: NATURES[Math.floor(Math.random() * NATURES.length)],
    xp: round1(xpBase),
    nextThreshold: GRADUATE_XP,
    hatchedAt: null,
    placedAt: new Date().toISOString(),
    xpBase,
    xpBaseDate: opts.xpBaseDate || null,
    xpBaseDayValue: Number(opts.xpBaseDayValue) || 0,
    pending: true,
    eggTier: EGG_TIER_KEYS.includes(opts.eggTier) ? opts.eggTier : null,
    dexStages: [],
  };
}

/** 이로치 결과를 천장 카운터에 반영한다 — 이로치면 0으로 초기화, 일반이면 +1 */
export function recordShinyOutcome(state, isShiny) {
  if (!state) return 0;
  const cur = Math.max(0, Math.floor(Number(state.shinyPity) || 0));
  state.shinyPity = isShiny ? 0 : cur + 1;
  return state.shinyPity;
}

/**
 * 알의 진화 라인을 확정 적용한다. state 를 주면 **알이 아직 종이 없던 순간(speciesId == null)** 에만
 * 이로치 천장 카운터를 한 번 갱신한다 — 네트워크 재시도·중복 호출로 두 번 세지 않는다.
 */
export function applyEggSpecies(p, line, state = null) {
  if (!p || !line) return;
  const firstApply = !p.speciesId;
  p.speciesId = line.baseId;
  p.dexNo = line.baseId;
  p.chainIds = line.chainIds.slice(0, 3);
  p.names = line.names.slice(0, 3);
  p.isShiny = !!line.isShiny;
  p.name = p.names[0] || '알';
  p.pending = false;
  if (state && firstApply) recordShinyOutcome(state, !!line.isShiny);
}

function snapshotForEvent(p, v) {
  return {
    name: v.name,
    spriteId: v.spriteId,
    isShiny: p.isShiny,
    nature: p.nature,
    /* 연출 카드에는 그 단계의 도감 번호를 보여 준다(진화형은 진화 후 번호) */
    dexNo: v.spriteId || p.dexNo || p.speciesId || 0,
    stageIndex: v.stageIndex,
    chainNames: v.chainNames,
    generation: generationOf(v.spriteId || p.speciesId || 0),
  };
}

/* ── 도감: 진화 단계별 등록 ──────────────────────── */
export function dexKeyOf(speciesId, isShiny) {
  return `${Number(speciesId)}${isShiny ? '-s' : ''}`;
}

/** 1·2·3단계가 진화 라인의 몇 번째 칸인지(2단계 라인은 마지막 칸으로 모인다) */
export function dexStageIndexFor(stageIdx, chainLen) {
  if (!chainLen) return -1;
  return Math.min(Math.max(stageIdx - 1, 0), chainLen - 1);
}

/**
 * 한 개체의 해당 진화 단계(chainIdx = 0부터)를 도감에 등록한다.
 * 같은 단계를 다시 등록해도(재계산·새로고침) 이 개체에서는 count를 두 번 올리지 않고 lastSeenAt만 갱신한다.
 */
export function registerDexStage(state, p, chainIdx, opts = {}) {
  const ids = Array.isArray(p.chainIds) ? p.chainIds : [];
  const speciesId = Number(ids[chainIdx]);
  if (!Number.isFinite(speciesId) || speciesId <= 0) return null;
  const names = Array.isArray(p.names) ? p.names : [];
  const now = state.meta.activeDate;
  const key = dexKeyOf(speciesId, p.isShiny);
  if (!Array.isArray(p.dexStages)) p.dexStages = [];
  const firstForThisPokemon = !p.dexStages.includes(chainIdx);
  const pokedex = state.pokemon.pokedex;
  let entry = pokedex.find((e) => dexKeyOf(e.speciesId, e.isShiny) === key || e.key === key);
  if (entry) {
    if (firstForThisPokemon) entry.count = Math.max(1, Number(entry.count) || 1) + 1;
    entry.lastSeenAt = now;
    if (!entry.firstSeenAt) entry.firstSeenAt = now;
    entry.key = key;
    if (!entry.stage) entry.stage = chainIdx + 1;
    if (!entry.stageCount) entry.stageCount = Math.max(1, ids.length);
    if (opts.graduated) {
      if (!entry.graduatedAt) entry.graduatedAt = now;
      entry.lastGraduatedAt = now;
    }
  } else {
    entry = {
      key,
      id: uid('dx'),
      speciesId,
      dexNo: speciesId,
      name: names[chainIdx] || p.name || '포켓몬',
      finalId: speciesId,
      isShiny: !!p.isShiny,
      nature: p.nature,
      generation: generationOf(speciesId),
      hatchedAt: p.hatchedAt || null,
      graduatedAt: opts.graduated ? now : null,
      lastGraduatedAt: opts.graduated ? now : null,
      chainIds: ids.slice(0, 3),
      names: names.slice(0, 3),
      count: 1,
      stage: chainIdx + 1,
      stageCount: Math.max(1, ids.length),
      firstSeenAt: now,
      lastSeenAt: now,
      source: opts.source || (chainIdx === 0 ? 'hatch' : 'evolve'),
    };
    pokedex.push(entry);
  }
  if (firstForThisPokemon) p.dexStages.push(chainIdx);
  return entry;
}

/** 지금 단계까지의 모든 진화형을 도감에 올린다(부화·진화·종 정보 지연 도착 모두 커버) */
export function registerStagesUpTo(state, p, stageIdx) {
  if (!p || !p.speciesId) return [];
  const ids = Array.isArray(p.chainIds) ? p.chainIds : [];
  const out = [];
  for (let s = 1; s <= Math.min(3, stageIdx); s += 1) {
    const idx = dexStageIndexFor(s, ids.length);
    if (idx < 0) continue;
    const e = registerDexStage(state, p, idx, {});
    if (e) out.push(e);
  }
  return out;
}

/** 졸업(100%) — 마지막 진화형을 도감에 등록하고 졸업 기록을 남긴다 */
export function addToPokedex(state, p) {
  const ids = Array.isArray(p.chainIds) ? p.chainIds : [];
  const lastIdx = ids.length ? Math.min(ids.length, 3) - 1 : 0;
  registerStagesUpTo(state, p, ids.length || 1);
  return registerDexStage(state, p, lastIdx, { graduated: true, source: 'graduate' });
}

function laterKey(a, b) {
  if (!a) return b || null;
  if (!b) return a;
  return a > b ? a : b;
}

/**
 * 도감에 이미 등록된 종 id 집합 — 알에서 새 종 뽑기·분기 진화에서 '미보유 우선'에 쓴다.
 * 이로치 여부와 상관없이 종(speciesId) 기준으로 모은다.
 */
export function ownedSpeciesIds(state) {
  const ids = new Set();
  const list = state && state.pokemon && Array.isArray(state.pokemon.pokedex) ? state.pokemon.pokedex : [];
  for (const e of list) {
    const n = Number(e && e.speciesId);
    if (Number.isFinite(n) && n > 0) ids.add(n);
  }
  return ids;
}

/**
 * 기존 세이브 보정: 예전에는 졸업할 때 최종 진화형 1마리만 등록되어 앞단계가 비어 있었다.
 * ① 옛 항목(speciesId=라인 첫 단계, finalId=최종형)을 최종형 항목으로 바로잡고
 * ② 앞 단계 항목을 만들어 채운다. ③ 같은 종+이로치 항목은 하나로 합친다.
 */
export function migrateDexStages(state) {
  if (!state || !state.pokemon || !Array.isArray(state.pokemon.pokedex)) return 0;
  const now = state.meta.activeDate;
  let added = 0;

  for (const e of state.pokemon.pokedex) {
    const ids = Array.isArray(e.chainIds) ? e.chainIds : [];
    if (ids.length > 1 && e.finalId && ids.includes(e.finalId) && Number(e.speciesId) !== Number(e.finalId)) {
      const i = ids.indexOf(e.finalId);
      e.speciesId = e.finalId;
      e.dexNo = e.finalId;
      if (e.names && e.names[i]) e.name = e.names[i];
      e.stage = i + 1;
      e.stageCount = ids.length;
    }
    if (!e.stage) e.stage = Math.max(1, (Array.isArray(e.chainIds) ? e.chainIds.indexOf(e.speciesId) : -1) + 1);
    if (!e.stageCount) e.stageCount = Math.max(1, (Array.isArray(e.chainIds) ? e.chainIds.length : 1));
    e.key = dexKeyOf(e.speciesId, e.isShiny);
    if (!e.firstSeenAt) e.firstSeenAt = e.hatchedAt || e.graduatedAt || now;
    if (!e.lastSeenAt) e.lastSeenAt = e.lastGraduatedAt || e.graduatedAt || e.hatchedAt || now;
  }

  /* 같은 종+이로치 항목 합치기 */
  const byKey = new Map();
  for (const e of state.pokemon.pokedex) {
    const hit = byKey.get(e.key);
    if (!hit) { byKey.set(e.key, e); continue; }
    hit.count = Math.max(1, Number(hit.count) || 1) + Math.max(1, Number(e.count) || 1);
    hit.firstSeenAt = laterKey(hit.firstSeenAt, e.firstSeenAt);
    hit.lastSeenAt = laterKey(hit.lastSeenAt, e.lastSeenAt);
    hit.graduatedAt = laterKey(hit.graduatedAt, e.graduatedAt);
    hit.lastGraduatedAt = laterKey(hit.lastGraduatedAt, e.lastGraduatedAt);
  }
  state.pokemon.pokedex = Array.from(byKey.values());

  /* 앞 단계 채우기 */
  const have = new Set(state.pokemon.pokedex.map((e) => e.key));
  for (const e of state.pokemon.pokedex.slice()) {
    const ids = Array.isArray(e.chainIds) ? e.chainIds : [];
    const stage = Math.max(1, Number(e.stage) || 1);
    for (let i = 0; i < Math.min(stage - 1, ids.length); i += 1) {
      const key = dexKeyOf(ids[i], e.isShiny);
      if (have.has(key)) continue;
      const seenAt = e.firstSeenAt || e.hatchedAt || e.graduatedAt || now;
      state.pokemon.pokedex.push({
        key,
        id: uid('dx'),
        speciesId: ids[i],
        dexNo: ids[i],
        name: (e.names && e.names[i]) || '포켓몬',
        finalId: ids[i],
        isShiny: !!e.isShiny,
        nature: e.nature || '',
        generation: generationOf(ids[i]),
        hatchedAt: e.hatchedAt || null,
        graduatedAt: null,
        lastGraduatedAt: null,
        chainIds: ids.slice(0, 3),
        names: (e.names || []).slice(0, 3),
        count: 1,
        stage: i + 1,
        stageCount: Math.max(1, ids.length),
        firstSeenAt: seenAt,
        lastSeenAt: seenAt,
        source: 'migrate',
      });
      have.add(key);
      added += 1;
    }
  }

  /* 현재 키우는 포켓몬이 이미 지나온 단계는 다시 세지 않도록 표시한다.
     (알 단계는 아직 등록 전이므로 건드리지 않는다 — 알을 깨면 새로 카운트되어야 함) */
  const cur = state.pokemon.current;
  if (cur) {
    if (!Array.isArray(cur.dexStages)) cur.dexStages = [];
    const reached = STAGE_KEYS.indexOf(cur.stage);
    if (!cur.dexStages.length && reached > 0 && Array.isArray(cur.chainIds)) {
      cur.chainIds.forEach((sid, idx) => {
        if (idx + 1 > reached) return;
        const exists = state.pokemon.pokedex.some((e) => Number(e.speciesId) === Number(sid) && !!e.isShiny === !!cur.isShiny);
        if (exists) cur.dexStages.push(idx);
      });
    }
  }
  return added;
}

/** 오늘 XP를 반영해 단계 전환·졸업을 처리하고 연출용 이벤트 목록을 돌려준다. */
export function reconcileProgression(state) {
  const key = state.meta.activeDate;
  const stats = dayStats(state, key);
  const dayXp = stats.xpEarned;
  if (!state.pokemon.current) {
    state.pokemon.current = newEgg(state, { xpBaseDate: key, xpBaseDayValue: dayXp });
  }
  const events = [];
  let guard = 0;
  /* 하루 상한이 없어 하루 XP가 100을 크게 넘을 수 있으므로(여러 마리 졸업),
     그날 XP에 맞춰 반복 한도를 넉넉히 잡는다. */
  const guardMax = 12 + Math.ceil(Math.max(0, dayXp) / GRADUATE_XP);

  while (guard < guardMax) {
    guard += 1;
    const p = state.pokemon.current;
    if (!p) break;
    const xp = liveXp(p, key, dayXp);
    const graduating = xp >= GRADUATE_XP - 0.001;
    const idx = graduating ? 3 : stageIndexFor(xp);
    const cur = Math.max(0, STAGE_KEYS.indexOf(p.stage));
    p.xp = round1(xp);

    if (idx > cur) {
      for (let i = cur + 1; i <= idx; i += 1) {
        /* 기록: 이 단계 포켓몬이 도감에 처음 들어가는지 먼저 확인한다(신규 등록/이미 등록 구분) */
        const stageIdx = dexStageIndexFor(i, Array.isArray(p.chainIds) ? p.chainIds.length : 0);
        const stageSpecies = Array.isArray(p.chainIds) && p.chainIds[stageIdx] ? p.chainIds[stageIdx] : p.speciesId;
        const stageKey = stageSpecies ? dexKeyOf(stageSpecies, p.isShiny) : null;
        const hadDex = stageKey
          ? state.pokemon.pokedex.some((e) => e.key === stageKey || dexKeyOf(e.speciesId, e.isShiny) === stageKey)
          : false;
        p.stage = STAGE_KEYS[i];
        if (i === 1 && !p.hatchedAt) p.hatchedAt = key;
        /* 부화·진화하는 순간 해당 단계 포켓몬을 도감에 개별 등록 */
        registerStagesUpTo(state, p, i);
        history.addPokemon(state, p, {
          stage: i,
          source: i === 1 ? 'hatch' : 'evolve',
          isNew: !hadDex,
          note: history.pokemonNote(i === 1 ? 'hatch' : 'evolve', i, p.eggTier),
        });
        events.push({
          type: i === 1 ? 'hatch' : 'evolve',
          stageIndex: i,
          pokemon: snapshotForEvent(p, stageVisual(p)),
          xp: round1(xp),
        });
      }
    } else if (idx < cur) {
      p.stage = STAGE_KEYS[idx];
      if (idx === 0) p.hatchedAt = null;
    }
    /* 알 종류가 늦게 확정된 경우처럼 단계 전환 없이 지나가는 경우도 놓치지 않는다 */
    if (idx > 0) registerStagesUpTo(state, p, idx);

    if (graduating) {
      // 종 정보가 아직 도착하지 않은 알은 도감에 넣지 않는다(다음 갱신 때 처리)
      if (!p.speciesId) break;
      const chainLen = Math.max(1, Math.min(3, Array.isArray(p.chainIds) ? p.chainIds.length : 1));
      const finalSpecies = Array.isArray(p.chainIds) && p.chainIds[chainLen - 1] ? p.chainIds[chainLen - 1] : p.speciesId;
      const finalKey = finalSpecies ? dexKeyOf(finalSpecies, p.isShiny) : null;
      const hadFinal = finalKey
        ? state.pokemon.pokedex.some((e) => e.key === finalKey || dexKeyOf(e.speciesId, e.isShiny) === finalKey)
        : false;
      events.push({ type: 'graduate', pokemon: snapshotForEvent(p, stageVisual(p)), xp: GRADUATE_XP });
      addToPokedex(state, p);
      history.addPokemon(state, p, {
        stage: chainLen,
        source: 'graduate',
        isNew: !hadFinal,
        note: history.pokemonNote('graduate', chainLen, p.eggTier),
      });
      const leftover = Math.max(0, xp - GRADUATE_XP);
      state.pokemon.current = newEgg(state, { xpBase: leftover, xpBaseDate: key, xpBaseDayValue: dayXp });
      continue;
    }
    break;
  }

  const cur = state.pokemon.current;
  if (cur) cur.xp = round1(liveXp(cur, key, dayXp));
  return events;
}

export function normalizePokemonForNewDay(state, prevKey, newKey) {
  const p = state.pokemon.current;
  if (!p) return;
  const prevStats = dayStats(state, prevKey);
  const xp = liveXp(p, prevKey, prevStats.xpEarned);
  p.xpBase = Math.min(xp, GRADUATE_XP - 0.1);
  p.xpBaseDate = newKey;
  p.xpBaseDayValue = 0;
  p.xp = p.xpBase;
}

export function buildLog(state, key, carried = []) {
  const wd = weekdayOf(key);
  const items = state.routines
    .filter((r) => r.active && Array.isArray(r.days) && r.days.includes(wd))
    .map((r) => ({
      id: uid('it'),
      routineId: r.id,
      title: r.title,
      emoji: r.emoji,
      deadline: r.deadline || null,
      isAdHoc: false,
      carryOver: false,
      doubleXp: !!r.doubleXp,
      status: 'pending',
      completedAt: null,
      xpEarned: 0,
      xpMax: 0,
    }));
  for (const c of carried) {
    items.push({
      id: uid('it'),
      routineId: null,
      title: c.title,
      emoji: c.emoji || '📌',
      deadline: c.deadline || null,
      isAdHoc: true,
      carryOver: true,
      /* 이월된 할 일도 ⭐ 2배 XP 설정을 그대로 이어 받는다 */
      doubleXp: !!c.doubleXp,
      status: 'pending',
      completedAt: null,
      xpEarned: 0,
      xpMax: 0,
    });
  }
  return {
    date: key,
    items,
    goal: 0,
    goalAchieved: false,
    confirmed: false,
    createdAt: new Date().toISOString(),
  };
}

export function ensureTodayLog(state, key = state.meta.activeDate, carried = []) {
  if (!state.dailyLogs[key]) state.dailyLogs[key] = buildLog(state, key, carried);
  return state.dailyLogs[key];
}

export function finalizeLog(state, key) {
  const log = state.dailyLogs[key];
  if (!log || log.confirmed) return null;
  const before = dayStats(state, key);
  for (const it of log.items) if (it.status === 'pending') it.status = 'missed';
  const after = dayStats(state, key);
  log.goal = before.goal;
  log.goalAchieved = after.goalAchieved;
  log.confirmed = true;
  log.finalizedAt = new Date().toISOString();
  return log;
}

export function toggleItem(state, itemId) {
  const key = state.meta.activeDate;
  const log = state.dailyLogs[key];
  if (!log) return null;
  const it = log.items.find((i) => i.id === itemId);
  if (!it) return null;
  /* 체크·해제로 오늘 XP가 얼마나 달라지는지 먼저 재 둔다(기록용) */
  const beforeXp = dayStats(state, key).xpEarned;
  const prevStatus = it.status;
  const wasChecked = prevStatus === 'done' || prevStatus === 'late';
  if (!wasChecked) {
    const now = nowHHMM();
    const deadline = it.deadline || '23:59';
    const late = hhmmToMin(now) > hhmmToMin(deadline);
    it.status = late ? 'late' : 'done';
    it.completedAt = now;
  } else {
    it.status = 'pending';
    it.completedAt = null;
  }
  const afterXp = dayStats(state, key).xpEarned;
  const dXp = round1(afterXp - beforeXp);
  if (!wasChecked) {
    /* 체크·지각 완료 — 1 XP = 1 코인도 함께 늘어나므로 한 줄에 같이 남긴다 */
    const dCoins = grantRoutineCoins(state);
    if (dXp !== 0 || dCoins > 0) {
      history.addHistory(state, {
        kind: 'coin_xp',
        name: it.title,
        emoji: it.emoji,
        qty: 1,
        xp: dXp,
        coins: dCoins,
        source: it.status === 'late' ? 'late' : 'check',
        note: it.status === 'late' ? '지각 완료' : '루틴 완료',
      });
    }
  } else if (dXp < 0) {
    /* 체크 해제 — 줄어든 XP를 음수로 남긴다(이미 준 코인은 회수하지 않는다) */
    history.addHistory(state, {
      kind: 'coin_xp',
      name: it.title,
      emoji: it.emoji,
      qty: 1,
      xp: dXp,
      coins: 0,
      source: 'uncheck',
      note: prevStatus === 'late' ? '지각 체크 해제' : '체크 해제',
    });
  }
  return it;
}

/**
 * 오늘 루틴 XP 와 같은 양(1 XP = 1 코인)을 코인으로 지급한다.
 * 하루 XP 상한이 없으므로 코인도 상한 없이 쌓인다 — 목표 개수를 넘겨 완료한 만큼 그대로.
 * log.coinsGranted 에 지금까지 준 몫을 남겨 체크 해제→재체크로 무한 파밍되지 않게 한다.
 * 예전 상한 코드로 100 XP(100 코인)까지만 받아 둔 세이브도, 앱을 열어 이 함수가 돌 때
 * target - already 만큼이 자동으로 채워져 소급 지급된다(예: 154 XP → +54 코인).
 * @returns {number} 이번에 새로 지급한 코인
 */
export function grantRoutineCoins(state) {
  if (!state || !state.meta || !state.dailyLogs) return 0;
  const key = state.meta.activeDate;
  const log = key ? state.dailyLogs[key] : null;
  if (!log) return 0;
  const stats = dayStats(state, key);
  const target = Math.round(stats.xpEarned * COIN_PER_XP);
  const already = Math.max(0, Math.round(Number(log.coinsGranted) || 0));
  if (target <= already) return 0;
  const add = target - already;
  state.coins = Math.max(0, Math.round(Number(state.coins) || 0)) + add;
  log.coinsGranted = already + add;
  return add;
}

export function addAdHoc(state, data) {
  const key = state.meta.activeDate;
  const log = ensureTodayLog(state, key);
  const item = {
    id: uid('it'),
    routineId: null,
    title: String(data.title || '').trim().slice(0, 80) || '할 일',
    emoji: data.emoji || '📌',
    deadline: data.deadline || null,
    isAdHoc: true,
    carryOver: !!data.carryOver,
    doubleXp: !!data.doubleXp,
    status: 'pending',
    completedAt: null,
    xpEarned: 0,
    xpMax: 0,
  };
  log.items.push(item);
  return item;
}

export function removeItem(state, itemId) {
  const log = state.dailyLogs[state.meta.activeDate];
  if (!log) return false;
  const idx = log.items.findIndex((i) => i.id === itemId);
  if (idx < 0) return false;
  log.items.splice(idx, 1);
  return true;
}

export function syncRoutineToToday(state, routine) {
  const log = state.dailyLogs[state.meta.activeDate];
  if (!log || !routine) return;
  for (const it of log.items) {
    if (it.routineId === routine.id && it.status === 'pending') {
      it.title = routine.title;
      it.emoji = routine.emoji;
      it.deadline = routine.deadline || null;
      it.doubleXp = !!routine.doubleXp;
    }
  }
}

export function addRoutine(state, data) {
  const r = {
    id: uid('rt'),
    title: String(data.title || '').trim().slice(0, 60) || '새 루틴',
    emoji: data.emoji || '✅',
    deadline: data.deadline || null,
    days: Array.isArray(data.days) && data.days.length ? Array.from(new Set(data.days)).sort((a, b) => a - b) : [0, 1, 2, 3, 4, 5, 6],
    active: data.active !== false,
    doubleXp: !!data.doubleXp,
    createdAt: new Date().toISOString(),
  };
  state.routines.push(r);
  const key = state.meta.activeDate;
  if (r.active && r.days.includes(weekdayOf(key))) {
    const log = ensureTodayLog(state, key);
    log.items.push({
      id: uid('it'), routineId: r.id, title: r.title, emoji: r.emoji, deadline: r.deadline || null,
      isAdHoc: false, carryOver: false, doubleXp: !!r.doubleXp,
      status: 'pending', completedAt: null, xpEarned: 0, xpMax: 0,
    });
  }
  return r;
}

export function updateRoutine(state, data) {
  const r = state.routines.find((x) => x.id === data.id);
  if (!r) return null;
  if (data.title !== undefined) r.title = String(data.title).trim().slice(0, 60) || r.title;
  if (data.emoji !== undefined) r.emoji = String(data.emoji).slice(0, 8) || r.emoji;
  if (data.deadline !== undefined) r.deadline = data.deadline || null;
  if (Array.isArray(data.days) && data.days.length) r.days = Array.from(new Set(data.days)).sort((a, b) => a - b);
  if (data.active !== undefined) r.active = !!data.active;
  if (data.doubleXp !== undefined) r.doubleXp = !!data.doubleXp;
  syncRoutineToToday(state, r);
  return r;
}

export function deleteRoutine(state, id) {
  const i = state.routines.findIndex((r) => r.id === id);
  if (i < 0) return false;
  state.routines.splice(i, 1);
  const log = state.dailyLogs[state.meta.activeDate];
  if (log) {
    log.items = log.items.filter((it) => !(it.routineId === id && it.status === 'pending'));
  }
  return true;
}

export function streak(state) {
  let count = 0;
  let key = state.meta.activeDate;
  const today = key;
  for (let i = 0; i < 800; i += 1) {
    const log = state.dailyLogs[key];
    if (!log) break;
    const s = summarize(state, log);
    if (!s.achieved) {
      if (key === today) { key = addDays(key, -1); continue; }
      break;
    }
    count += 1;
    key = addDays(key, -1);
  }
  return count;
}

export function totalRecordedDays(state) {
  return Object.values(state.dailyLogs)
    .filter((l) => l.confirmed || l.items.some((i) => i.status !== 'pending'))
    .length;
}

export function nextThresholdFor(xp) {
  if (xp < THRESHOLDS[0]) return { at: THRESHOLDS[0], label: '부화' };
  if (xp < THRESHOLDS[1]) return { at: THRESHOLDS[1], label: '진화' };
  if (xp < THRESHOLDS[2]) return { at: THRESHOLDS[2], label: '진화' };
  return { at: GRADUATE_XP, label: '도감 등록' };
}

export function levelOf(xp) {
  return clamp(5 + Math.floor(xp / 5), 1, 25);
}

/* ── 기본 체크리스트 5개 적용 ───────────────────── */
export function applyDefaultRoutines(state) {
  const key = state.meta.activeDate;
  const log = state.dailyLogs[key] || null;
  const adHoc = log ? log.items.filter((i) => i.isAdHoc) : [];
  const prevByTitle = new Map();
  if (log) {
    for (const it of log.items) if (!it.isAdHoc) prevByTitle.set(it.title, it);
  }
  state.routines = DEFAULT_ROUTINES.map((r) => ({
    id: uid('rt'),
    title: r.title,
    emoji: r.emoji,
    deadline: r.deadline || null,
    days: r.days.slice(),
    active: true,
    createdAt: new Date().toISOString(),
  }));
  const wd = weekdayOf(key);
  const items = [];
  for (const r of state.routines) {
    if (!r.active || !r.days.includes(wd)) continue;
    const prev = prevByTitle.get(r.title);
    const keep = prev && ['done', 'late', 'missed'].includes(prev.status);
    items.push({
      id: uid('it'),
      routineId: r.id,
      title: r.title,
      emoji: r.emoji,
      deadline: r.deadline || null,
      isAdHoc: false,
      carryOver: false,
      doubleXp: !!r.doubleXp,
      status: keep ? prev.status : 'pending',
      completedAt: keep ? (prev.completedAt || null) : null,
      retro: keep ? !!prev.retro : false,
      xpEarned: 0,
      xpMax: 0,
    });
  }
  if (log) {
    log.items = items.concat(adHoc);
  } else if (items.length) {
    state.dailyLogs[key] = {
      date: key, items, goal: 0, goalAchieved: false, confirmed: false,
      createdAt: new Date().toISOString(),
    };
  }
  dayStats(state, key);
  return state.routines.length;
}

/* ── 과거 기록 소급 적용(부모님 전용) ───────────── */
const RETRO_STATUSES = ['pending', 'done', 'late'];

/** 과거 날짜의 항목 상태를 바꾼다. 완료 시각은 알 수 없으므로 retro 표시로 남긴다. */
export function setRetroStatus(state, key, itemId, status) {
  const log = state.dailyLogs[key];
  if (!log || !RETRO_STATUSES.includes(status)) return null;
  const it = log.items.find((i) => i.id === itemId);
  if (!it) return null;
  it.status = status;
  it.retro = true;
  it.completedAt = null;
  log.editedAt = new Date().toISOString();
  return it;
}

/** 과거 날짜 전체를 완료(true) 또는 미완료(false)로 한 번에 채운다. */
export function setRetroAll(state, key, complete) {
  if (!state.dailyLogs[key]) state.dailyLogs[key] = buildLog(state, key, []);
  const log = state.dailyLogs[key];
  if (!log.items.length) return null;
  for (const it of log.items) {
    it.status = complete ? 'done' : 'pending';
    it.retro = true;
    it.completedAt = null;
  }
  log.editedAt = new Date().toISOString();
  return log;
}

/** 히스토리만 다시 계산해 기록 확정 상태를 유지한다(오늘 날짜는 확정하지 않는다). */
export function refreshRetroLog(state, key) {
  const log = state.dailyLogs[key];
  if (!log) return null;
  dayStats(state, key);
  if (key < state.meta.activeDate) log.confirmed = true;
  return log;
}

/** 과거 기록에서 늘어난 XP를 현재 포켓몬에게 실제로 지급한다(중복 지급 방지는 차분 계산). */
export function grantXp(state, delta) {
  const add = round1(Number(delta) || 0);
  if (!(add > 0)) return 0;
  const key = state.meta.activeDate;
  const stats = dayStats(state, key);
  if (!state.pokemon.current) {
    state.pokemon.current = newEgg(state, { xpBaseDate: key, xpBaseDayValue: stats.xpEarned });
  }
  const p = state.pokemon.current;
  const before = liveXp(p, key, stats.xpEarned);
  const next = Math.max(0, round1(before + add));
  p.xpBase = next;
  p.xpBaseDate = key;
  p.xpBaseDayValue = stats.xpEarned;
  p.xp = next;
  return round1(next - before);
}

/**
 * 과거 기록 소급으로 얻은 XP를 현재 포켓몬에게 지급한다.
 * log.xpGranted(이 날짜에서 지금까지 지급한 누적 XP)와 비교해 차분만 준다.
 * 완료를 잠갔다 다시 켜도 이미 준 몫은 다시 주지 않는다(중복 지급 방지).
 * 실제로 지급했으면 기록(coin_xp)에도 한 줄 남긴다.
 * opts: { name(루틴 이름·'과거 기록 전체 완료'), emoji, note(날짜 표시) }
 */
export function creditRetroXp(state, key, afterXp, opts = {}) {
  const log = state.dailyLogs[key];
  if (!log) return 0;
  const already = Number(log.xpGranted) || 0;
  const delta = round1((Number(afterXp) || 0) - already);
  if (!(delta > 0)) return 0;
  const granted = grantXp(state, delta);
  log.xpGranted = round1(already + granted);
  if (granted > 0) {
    history.addHistory(state, {
      kind: 'coin_xp',
      name: String(opts.name || '과거 기록 소급').slice(0, 40),
      emoji: String(opts.emoji || '🛠').slice(0, 8),
      qty: 1,
      xp: granted,
      coins: 0,
      source: 'retro',
      note: String(opts.note || formatDateShort(key)).slice(0, 80),
    });
  }
  return granted;
}

export function todayKey() { return dateKey(); }

export function remainingToGoal(state) {
  const s = dayStats(state, state.meta.activeDate);
  return Math.max(0, s.goal - s.done - s.late);
}
