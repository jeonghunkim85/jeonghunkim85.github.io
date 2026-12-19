// history.js — 활동 기록(아이템 획득·사용·되팔기, 포켓몬 획득, 배틀, 코인·XP) 수집·정리·묶음
//
// 세이브(state.history)에 newest-first 배열로 쌓는다. 웹앱(localStorage·Drive)과
// 안드로이드 앱이 같은 필드 이름·같은 정리 규칙을 쓴다(poke-routine-android game/History.kt).
//
//   { id, at(ISO), date(YYYY-MM-DD), time(HH:MM), kind, name, emoji, qty,
//     coins, xp, itemId, speciesId, stage, isNew, isShiny, source, note, pending, pokemonId }
//
// kind: item_get | item_use | item_sell | pokemon | battle | coin_xp
//   coin_xp — 루틴 체크/해제·소급 등으로 코인·XP가 늘거나 줄었을 때.
//   coins·xp 는 부호 있는 증감(늘면 +, 줄면 −)이다.
import {
  dateKey, addDays, nowHHMM, isDateKey, isTimeString, uid, clamp, round1, formatDateShort,
} from './util.js';

/** 기록 종류 — 아이템 획득/사용/판매, 포켓몬 획득, 배틀, 코인·XP 변동 */
export const HISTORY_KINDS = ['item_get', 'item_use', 'item_sell', 'pokemon', 'battle', 'coin_xp'];

/** 화면에 보여 주는 기간(일) — 저장소 정리 기준 */
export const HISTORY_KEEP_DAYS = 7;
/** 어떤 경우에도 지우지 않는 최근 일수(요구사항: 최소 최근 3일) */
export const HISTORY_MIN_DAYS = 3;
/** 전체 보관 상한(최근 3일은 넘어도 지키고, 그보다 오래된 것부터 버린다).
 *  v1.6.2: 루틴 체크마다 코인·XP 줄이 쌓이므로 200 → 500 으로 넓혔다(안드로이드와 같은 값). */
export const HISTORY_MAX = 500;

export const KIND_TEXT = {
  item_get: '아이템 획득',
  item_use: '아이템 사용',
  item_sell: '아이템 판매',
  pokemon: '포켓몬 획득',
  battle: '배틀',
  coin_xp: '코인·XP',
};

/** 기록 보기 필터 칩 — 전체 / 코인·XP / 포켓몬 / 아이템 / 배틀 */
export const HISTORY_FILTERS = [
  { id: 'all', label: '전체' },
  { id: 'coin_xp', label: '코인·XP' },
  { id: 'pokemon', label: '포켓몬' },
  { id: 'item', label: '아이템' },
  { id: 'battle', label: '배틀' },
];

export const EGG_TIER_TEXT = { normal: '일반 알', great: '고급 알', rare: '희귀 알' };

/* ── 정규화 ─────────────────────────────────────── */
/** 저장된 기록 배열을 읽어 쓸 수 있는 모양으로 맞춘다(모르는 항목은 버린다). */
export function normalizeHistory(raw) {
  if (!Array.isArray(raw)) return [];
  const out = [];
  for (const e of raw) {
    if (!e || typeof e !== 'object') continue;
    const kind = HISTORY_KINDS.includes(e.kind)
      ? e.kind
      : (Number(e.speciesId) > 0 ? 'pokemon' : null);
    if (!kind) continue;
    const at = typeof e.at === 'string' && e.at ? e.at : '';
    const date = isDateKey(e.date) ? e.date : (isDateKey(at.slice(0, 10)) ? at.slice(0, 10) : null);
    if (!date) continue;
    out.push({
      id: typeof e.id === 'string' && e.id ? e.id.slice(0, 48) : uid('hi'),
      at: at || `${date}T00:00:00.000Z`,
      date,
      time: isTimeString(e.time) ? e.time : '00:00',
      kind,
      name: (String(e.name || '').trim() || (kind === 'pokemon' ? '포켓몬' : kind === 'coin_xp' ? '코인·XP' : '아이템')).slice(0, 40),
      emoji: (String(e.emoji || '').slice(0, 8)) || (kind === 'pokemon' ? '🐣' : kind === 'coin_xp' ? '🪙' : '🎁'),
      qty: clamp(Math.round(Number(e.qty) || 1), 1, 99),
      coins: Math.round(Number(e.coins) || 0),
      xp: round1(Number(e.xp) || 0),
      itemId: e.itemId ? String(e.itemId).slice(0, 20) : null,
      speciesId: Number(e.speciesId) > 0 ? Math.round(Number(e.speciesId)) : null,
      stage: clamp(Math.round(Number(e.stage) || 0), 0, 3),
      isNew: !!e.isNew,
      isShiny: !!e.isShiny,
      source: e.source ? String(e.source).slice(0, 16) : null,
      note: String(e.note || '').slice(0, 80),
      pending: !!e.pending,
      pokemonId: e.pokemonId ? String(e.pokemonId).slice(0, 48) : null,
    });
  }
  /* 화면은 최신이 위 — at 이 큰 것부터 */
  out.sort((a, b) => (a.at < b.at ? 1 : a.at > b.at ? -1 : 0));
  return out.slice(0, HISTORY_MAX * 2);
}

/* ── 쌓기 ───────────────────────────────────────── */
/**
 * 기록 한 줄을 맨 앞에 넣는다. date·time 을 주지 않으면 state.meta.activeDate 와 지금 시각을 쓴다.
 * 넣은 뒤 바로 정리(pruneHistory)해서 최근 3일은 언제나 남고 전체 상한도 지킨다.
 */
export function addHistory(state, entry) {
  if (!state || !entry) return null;
  if (!Array.isArray(state.history)) state.history = [];
  const today = (state.meta && state.meta.activeDate) || dateKey();
  const made = normalizeHistory([{
    ...entry,
    id: entry.id || uid('hi'),
    at: entry.at || new Date().toISOString(),
    date: entry.date || today,
    time: entry.time || nowHHMM(),
  }])[0];
  if (!made) return null;
  state.history.unshift(made);
  pruneHistory(state);
  return made;
}

/** 아이템 획득·사용·판매 기록 */
export function addItem(state, data = {}) {
  const kind = HISTORY_KINDS.includes(data.kind) ? data.kind : 'item_get';
  return addHistory(state, {
    kind,
    name: data.name,
    emoji: data.emoji,
    qty: data.qty == null ? 1 : data.qty,
    coins: data.coins || 0,
    xp: data.xp || 0,
    itemId: data.itemId || null,
    source: data.source || null,
    note: data.note || '',
  });
}

/** 포켓몬 획득 기록 — stage(1·2·3) 칸의 종 이름으로 남긴다. 종이 아직 없으면 pending 으로 두고 나중에 채운다. */
export function addPokemon(state, p, opts = {}) {
  if (!p) return null;
  const chainLen = Math.max(1, Math.min(3, Array.isArray(p.chainIds) ? p.chainIds.length : 1));
  const stage = clamp(Math.round(Number(opts.stage) || 1), 1, 3);
  const idx = Math.min(Math.max(stage - 1, 0), chainLen - 1);
  const name = (Array.isArray(p.names) && p.names[idx])
    || (p.name && p.name !== '알' ? p.name : '알');
  const source = opts.source || (stage === 1 ? 'hatch' : 'evolve');
  return addHistory(state, {
    kind: 'pokemon',
    name,
    emoji: opts.emoji || (source === 'graduate' ? '🎓' : stage === 1 ? '🐣' : '✨'),
    qty: 1,
    speciesId: p.speciesId || null,
    stage,
    isNew: !!opts.isNew,
    isShiny: !!p.isShiny,
    source,
    note: opts.note || '',
    pending: !p.speciesId,
    pokemonId: p.id || null,
  });
}

/**
 * 종이 늦게 정해진 알의 기록을 채운다 — 알 부화 시점에 종을 몰라 '알'로 남은 항목을
 * 지금 포켓몬의 종 이름·도감 번호로 고친다(main.js 알 종 확정 직후).
 */
export function resolvePendingPokemon(state, p) {
  if (!p || !p.speciesId || !Array.isArray(state && state.history)) return 0;
  const chainLen = Math.max(1, Math.min(3, Array.isArray(p.chainIds) ? p.chainIds.length : 1));
  let fixed = 0;
  for (const e of state.history) {
    if (e.kind !== 'pokemon' || !e.pending) continue;
    if (e.pokemonId && p.id && e.pokemonId !== p.id) continue;
    const idx = Math.min(Math.max((Number(e.stage) || 1) - 1, 0), chainLen - 1);
    if (Array.isArray(p.names) && p.names[idx]) e.name = p.names[idx];
    else if (p.name && p.name !== '알') e.name = p.name;
    e.speciesId = p.speciesId;
    e.pending = false;
    fixed += 1;
  }
  return fixed;
}

/* ── 정리 ───────────────────────────────────────── */
/**
 * 보관 규칙 — ① HISTORY_KEEP_DAYS(7)일보다 오래된 기록은 버린다.
 * ② 그래도 HISTORY_MAX(200)개를 넘으면 최근 HISTORY_MIN_DAYS(3)일은 그대로 두고
 *    그보다 오래된 것부터 상한에 맞게 덜어 낸다(최근 3일은 절대 잘리지 않는다).
 */
export function pruneHistory(state) {
  if (!state) return 0;
  if (!Array.isArray(state.history)) { state.history = []; return 0; }
  const before = state.history.length;
  const today = (state.meta && state.meta.activeDate) || dateKey();
  const oldest = addDays(today, -(HISTORY_KEEP_DAYS - 1));
  let kept = state.history.filter((e) => e && e.date >= oldest);

  if (kept.length > HISTORY_MAX) {
    const keepFrom = addDays(today, -(HISTORY_MIN_DAYS - 1));
    const recent = kept.filter((e) => e.date >= keepFrom);
    const older = kept.filter((e) => e.date < keepFrom);
    const room = Math.max(0, HISTORY_MAX - recent.length);
    const keepIds = new Set(recent.map((e) => e.id));
    /* newest-first 배열이라 오래된 무리의 앞쪽이 더 최근이다 */
    for (const e of older.slice(0, room)) keepIds.add(e.id);
    kept = kept.filter((e) => keepIds.has(e.id));
  }
  state.history = kept;
  return before - kept.length;
}

/* ── 보기 ───────────────────────────────────────── */
export function historyOf(state) {
  return Array.isArray(state && state.history) ? state.history : [];
}

/** 최근 days일(기본 7일) 기록. 최신이 먼저 온다. */
export function recentHistory(state, days = HISTORY_KEEP_DAYS) {
  const today = (state.meta && state.meta.activeDate) || dateKey();
  const from = addDays(today, -(Math.max(1, days) - 1));
  return historyOf(state).filter((e) => e.date >= from && e.date <= today);
}

/** '오늘 · 어제 · 그제 · 12월 14일 (일)' — 날짜 묶음 제목 */
export function dayLabel(date, today = dateKey()) {
  if (date === today) return '오늘';
  if (date === addDays(today, -1)) return '어제';
  if (date === addDays(today, -2)) return '그제';
  return formatDateShort(date);
}

/** 날짜별로 묶는다 — [{ date, label, entries }] 최신 날짜가 먼저. */
export function groupByDate(entries, today = dateKey()) {
  const map = new Map();
  for (const e of entries) {
    if (!map.has(e.date)) map.set(e.date, []);
    map.get(e.date).push(e);
  }
  return Array.from(map.entries())
    .sort((a, b) => (a[0] < b[0] ? 1 : a[0] > b[0] ? -1 : 0))
    .map(([date, list]) => ({ date, label: dayLabel(date, today), entries: list }));
}

/** '+20 XP' / '−10 XP' / '' — 경험치 증감 표시(부호 포함, 늘면 +, 줄면 −) */
export function xpText(xp) {
  const v = round1(Number(xp) || 0);
  if (!v) return '';
  return `${v > 0 ? '+' : '−'}${Math.abs(v)} XP`;
}

/** '+20 🪙' / '−100 🪙' / '' — 코인 증감 표시(부호 포함) */
export function coinText(coins) {
  const v = Math.round(Number(coins) || 0);
  if (!v) return '';
  return `${v > 0 ? '+' : '−'}${Math.abs(v)} 🪙`;
}

/** 증감(코인·XP)을 뺀 설명 — '×2 · 상점에서 구매', '도감 새 등록 · 고급 알에서 부화' */
export function entryNote(e) {
  if (!e) return '';
  const parts = [];
  if (e.kind === 'pokemon') {
    if (e.isNew) parts.push('도감 새 등록');
    if (e.isShiny) parts.push('이로치');
  } else if (e.kind !== 'battle' && e.kind !== 'coin_xp' && e.qty > 1) {
    parts.push(`×${e.qty}`);
  }
  if (e.note) parts.push(e.note);
  return parts.join(' · ');
}

/** 한 줄 설명 — '×2 · 상점에서 구매 · −120 🪙', '루틴 완료 · +20 XP · +20 🪙' 처럼 붙여 쓴다 */
export function entrySummary(e) {
  if (!e) return '';
  return [entryNote(e), xpText(e.xp), coinText(e.coins)].filter(Boolean).join(' · ');
}

/* ── 필터 ───────────────────────────────────────── */
/** 코인·XP 가 움직인 줄인지 — 코인·XP 종류이거나, 코인/XP 값이 0이 아니면 */
export function hasCoinXp(e) {
  if (!e) return false;
  return e.kind === 'coin_xp' || Math.round(Number(e.coins) || 0) !== 0 || round1(Number(e.xp) || 0) !== 0;
}

/** 필터 칩(id)으로 기록을 거른다 — all · coin_xp · pokemon · item · battle */
export function filterHistory(entries, id = 'all') {
  const list = Array.isArray(entries) ? entries : [];
  switch (id) {
    case 'coin_xp': return list.filter(hasCoinXp);
    case 'pokemon': return list.filter((e) => e.kind === 'pokemon');
    case 'item': return list.filter((e) => e.kind === 'item_get' || e.kind === 'item_use' || e.kind === 'item_sell');
    case 'battle': return list.filter((e) => e.kind === 'battle');
    default: return list.slice();
  }
}

/** 포켓몬 획득 기록의 짧은 설명 — 부화/진화/졸업 + 알 등급 */
export function pokemonNote(source, stage, eggTier) {
  if (source === 'graduate') return '100% 졸업 · 도감 등록';
  if (source === 'hatch' || stage === 1) {
    return EGG_TIER_TEXT[eggTier] ? `${EGG_TIER_TEXT[eggTier]}에서 부화` : '알 부화';
  }
  if (stage === 2) return '1차 진화';
  if (stage === 3) return '2차 진화';
  return '진화';
}
