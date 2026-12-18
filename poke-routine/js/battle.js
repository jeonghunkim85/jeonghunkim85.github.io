// battle.js — 포켓루틴 배틀 순수 로직(화면 없음)
//
//  · 50레벨 스탯(종족값 · 성격 25종 ±10% · 등급 보정 · HP×1.5)
//  · 18타입 상성(복합 타입 곱연산) · 자속 ×1.5 · 물리/특수 · 명중 · PP · 선공도 · 랭크 · 상태이상
//  · 대표 기술 4개 자동 선별(selectMoves4) · 후보 풀 추출(extractMovePool)
//  · 도전권(목표 달성 시 기본 2장 / 체크 1개당) · 보상 · 일일 초기화 · settle()
//  · SP(기력) — 팀 단위 풀(시작 3 · 최대 10 · 매 턴 끝 +2) · 기술별 SP 비용 · 0 SP 기본 공격 폴백
//  · AI(연습·관장전·챔피언전) · 파워 맞춤(핸디캡 1.00~1.15) · 추천 자동 편성
//
// 난수는 모두 인자(rng)로 주입한다 — 단위 테스트에서 고정할 수 있다.
// 세이브 스키마 기본값은 store.js(BATTLE_*) 와 맞춘다.
import DEFAULT_DATA from './battle-data.js';
import { dayStats } from './game.js';
import * as history from './history.js';
import { dateKey, nowHHMM, clamp } from './util.js';
import { makeBattleSettings, makeBattleState, BATTLE_BADGES } from './store.js';

/* ── 번들 데이터(테스트·스크립트에서 교체 가능) ───── */
let DATA = DEFAULT_DATA;
export function setData(d) { DATA = d; }
export function getData() { return DATA; }

/* ── 상수 ───────────────────────────────────────── */
export const HP_MULT = 1.5;
export const DMG_SCALE = 1.0;
export const CRIT_RATE = 1 / 24;
export const CRIT_MULT = 1.5;
export const STAB = 1.5;
export const LEVEL = 50;

export const TYPES = [
  'normal', 'fire', 'water', 'electric', 'grass', 'ice', 'fighting', 'poison', 'ground', 'flying',
  'psychic', 'bug', 'rock', 'ghost', 'dragon', 'dark', 'steel', 'fairy',
];

export const STAT_KEYS = ['atk', 'def', 'spa', 'spd', 'spe'];
export const STAT_KO = { hp: 'HP', atk: '공격', def: '방어', spa: '특수공격', spd: '특수방어', spe: '스피드' };
export const BADGES = BATTLE_BADGES;
export const BADGE_NAME = { fire: '🔥 불꽃 배지', grass: '🌿 풀 배지', water: '💧 물 배지', psychic: '🌙 에스퍼 배지' };

export const RARITY_MULT = { common: 1.00, uncommon: 1.03, rare: 1.06, legendary: 1.09, mythical: 1.12 };

/* SP(기력) — 플레이어·AI 각각 팀 단위 풀: 시작 3 · 최대 10 · 매 턴 끝 +2(교체한 턴에도) */
export const SP_START = 3;
export const SP_MAX = 10;
export const SP_REGEN = 2;
/* AI 최선 수 선택 확률 — 관장전 0.88 · 챔피언전 0.95 */
export const AI_BEST_RATE = { gym: 0.88, champion: 0.95 };
/* 불리한 판단 기준 — 기대 데미지가 상대 HP의 30% 미만이면 교체를 살핀다 */
export const AI_SWITCH_RATIO = 0.3;
export const AI_SWITCH_RATE = { gym: 0.45, champion: 0.8 };

/* 앱 성격 25종 ↔ 실제 포켓몬 ±10% (5×5 격자 + 무보정 5종) — 기획서 5-2 표 그대로 */
export const NATURE_TABLE = {
  /* 공격 ↑ */
  용감: { up: 'atk', down: 'spe' },
  장난: { up: 'atk', down: 'def' },
  고집: { up: 'atk', down: 'spa' },
  외강내유: { up: 'atk', down: 'spd' },
  /* 방어 ↑ */
  대담: { up: 'def', down: 'atk' },
  느긋: { up: 'def', down: 'spe' },
  애교: { up: 'def', down: 'spa' },
  무사태평: { up: 'def', down: 'spd' },
  /* 특수공격 ↑ */
  조심: { up: 'spa', down: 'atk' },
  차분: { up: 'spa', down: 'spe' },
  의젓: { up: 'spa', down: 'def' },
  총명: { up: 'spa', down: 'spd' },
  /* 특수방어 ↑ */
  냉정: { up: 'spd', down: 'atk' },
  유순: { up: 'spd', down: 'def' },
  냉소: { up: 'spd', down: 'spa' },
  천진난만: { up: 'spd', down: 'spe' },
  /* 스피드 ↑ */
  명랑: { up: 'spe', down: 'spa' },
  겁쟁이: { up: 'spe', down: 'atk' },
  쾌활: { up: 'spe', down: 'spd' },
  덤벙: { up: 'spe', down: 'def' },
  /* 무보정 */
  온순: { up: null, down: null },
  수줍: { up: null, down: null },
  성실: { up: null, down: null },
  발랄: { up: null, down: null },
  혼란: { up: null, down: null },
};

export const AILMENT_KO = { burn: '화상', poison: '독', paralysis: '마비', sleep: '잠듦' };

/* 보상 — 기획서 6장 */
export const REWARDS = {
  gym: { win: 15, lose: 3, draw: 3 },
  champion: { win: 25, lose: 3, draw: 3 },
  practice: { win: 0, lose: 0, draw: 0 },
};

export const TIER_LABEL = { gym: '관장전', champion: '챔피언전', practice: '연습' };
export const TIER_SIZE = { gym: 3, champion: 6, practice: 3 };

/* 기준 버전 그룹 우선순위 — 기획서 3-3 */
export const VG_ORDER = ['scarlet-violet', 'sword-shield', 'ultra-sun-ultra-moon', 'black-2-white-2'];

/* 일회성·조건부·고정 데미지·자폭·반동·두 턴 기술 — 대표 기술 후보에서 뺀다 */
export const EXCLUDED_MOVES = new Set([
  /* 자폭·희생 */
  'self-destruct', 'explosion', 'misty-explosion', 'final-gambit', 'memento', 'healing-wish', 'lunar-dance', 'revival-blessing',
  /* 고정 데미지·반사 */
  'night-shade', 'seismic-toss', 'dragon-rage', 'sonic-boom', 'super-fang', 'endeavor', 'psywave', 'counter',
  'mirror-coat', 'metal-burst', 'bide', 'comeuppance', 'ruination', 'nature\'s-madness',
  /* 일격필살 */
  'guillotine', 'horn-drill', 'fissure', 'sheer-cold',
  /* 조건부 */
  'sucker-punch', 'fake-out', 'first-impression', 'focus-punch', 'revenge', 'avalanche', 'payback', 'assurance',
  'electro-ball', 'gyro-ball', 'fling', 'natural-gift', 'present', 'spit-up', 'trump-card', 'stored-power',
  'power-trip', 'punishment', 'wake-up-slap', 'dream-eater', 'snore', 'sleep-talk', 'hex', 'venoshock', 'brine',
  'acrobatics', 'facade', 'retaliate', 'synchronoise', 'hold-back', 'false-swipe', 'last-resort', 'steel-roller',
  'shell-trap', 'burn-up', 'double-shock', 'eruption', 'water-spout', 'dragon-energy', 'crush-grip', 'wring-out',
  'grass-knot', 'heavy-slam', 'heat-crash', 'low-kick', 'magnitude', 'weather-ball', 'feint', 'sky-drop', 'clear-smog',
  'poltergeist', 'dream-eater', 'jaw-lock', 'anchor-shot', 'thousand-arrows', 'sparkling-aria',
  /* 두 턴·반동·재충전(우리 엔진에 없는 규칙은 뺀다) */
  'solar-beam', 'solar-blade', 'fly', 'dig', 'dive', 'bounce', 'phantom-force', 'shadow-force', 'sky-attack',
  'razor-wind', 'skull-bash', 'freeze-shock', 'ice-burn', 'meteor-beam', 'electro-shot', 'geomancy', 'dig',
  'hyper-beam', 'giga-impact', 'blast-burn', 'hydro-cannon', 'frenzy-plant', 'rock-wrecker', 'eternabeam',
  'prismatic-laser', 'roar-of-time', 'sky-drop', 'uproar', 'rollout', 'ice-ball', 'fury-cutter', 'thrash',
  'petal-dance', 'outrage', 'dark-void', 'hyperspace-fury', 'hyperspace-hole', 'steam-eruption',
  /* 축적 없이 못 쓰거나(꿀꺽) 턴을 건너뛰어 나중에 맞는 기술(미래예측)
     · HP 에 따라 위력이 바뀌는 조건부 기술(조아뜯기·기사회생) */
  'swallow', 'future-sight', 'doom-desire', 'flail', 'reversal', 'return', 'frustration', 'beat-up',
]);

/* ── 후보 기술 풀 추출 (api.js · build 스크립트와 같은 규칙) ── */
export function extractMovePool(rawMoves) {
  const uniq = (arr) => Array.from(new Set(arr));
  for (const vg of VG_ORDER) {
    const levelUp = [];
    const other = [];
    for (const m of rawMoves || []) {
      for (const d of m.version_group_details || []) {
        if (!d.version_group || d.version_group.name !== vg) continue;
        const method = d.move_learn_method && d.move_learn_method.name;
        const lv = Number(d.level_learned_at) || 0;
        if (method === 'level-up' && lv >= 1 && lv <= 50) levelUp.push(m.move.name);
        else if (method === 'machine' || method === 'tutor') other.push(m.move.name);
      }
    }
    const lu = uniq(levelUp);
    const pool = lu.length >= 5 ? lu : uniq([...lu, ...uniq(other)]);
    if (pool.length) return { vg, pool };
  }
  const all = [];
  for (const m of rawMoves || []) {
    for (const d of m.version_group_details || []) {
      const method = d.move_learn_method && d.move_learn_method.name;
      const lv = Number(d.level_learned_at) || 0;
      if (method === 'level-up' && lv >= 1 && lv <= 50) all.push(m.move.name);
    }
  }
  return { vg: null, pool: uniq(all) };
}

/* ── 성격·스탯 ──────────────────────────────────── */
export function natureMods(nature) {
  const n = NATURE_TABLE[nature] || null;
  const m = { atk: 1, def: 1, spa: 1, spd: 1, spe: 1 };
  if (n && n.up) m[n.up] = 1.1;
  if (n && n.down) m[n.down] = 0.9;
  return m;
}

export function natureEffectText(nature) {
  const n = NATURE_TABLE[nature];
  if (!n || !n.up) return '무보정';
  return `${STAT_KO[n.up]}↑ ${STAT_KO[n.down]}↓`;
}

const STAT_NAME_MAP = {
  hp: 'hp', attack: 'atk', defense: 'def', 'special-attack': 'spa', 'special-defense': 'spd', speed: 'spe',
  atk: 'atk', def: 'def', spa: 'spa', spd: 'spd', spe: 'spe',
};

/** PokéAPI stats 배열([{name, v}]) 또는 {hp,atk,…} → {hp,atk,def,spa,spd,spe} */
export function baseStatsOf(stats) {
  const out = { hp: 0, atk: 0, def: 0, spa: 0, spd: 0, spe: 0 };
  if (Array.isArray(stats)) {
    for (const s of stats) {
      const key = STAT_NAME_MAP[s && s.name];
      if (!key) continue;
      out[key] = Number(s.v != null ? s.v : s.base_stat) || 0;
    }
    return out;
  }
  if (stats && typeof stats === 'object') {
    for (const k of Object.keys(out)) out[k] = Number(stats[k]) || 0;
  }
  return out;
}

/** 최종 50레벨 스탯 — HP=floor(floor((b+75)×1.5)×등급), 나머지=floor(floor((b+20)×성격)×등급), 최소 1 */
export function buildStats(base, nature = '성실', rarity = 'common') {
  const b = baseStatsOf(base);
  const rm = RARITY_MULT[rarity] || 1;
  const nm = natureMods(nature);
  const out = {};
  out.hp = Math.max(1, Math.floor(Math.floor((b.hp + 75) * HP_MULT) * rm));
  for (const k of STAT_KEYS) {
    out[k] = Math.max(1, Math.floor(Math.floor((b[k] + 20) * nm[k]) * rm));
  }
  return out;
}

export function sumStats(stats) {
  let s = 0;
  for (const k of ['hp', ...STAT_KEYS]) s += Number(stats && stats[k]) || 0;
  return s;
}

/** 상대 팀 파워 맞춤 — 내 합 ÷ 상대 합을 1.00~1.15로 자른다.
 *  내 파티가 약해도 상대를 깎지 않고 제 실력(1.00) 그대로, 내 파티가 더 강하면 상대도 최대 1.15배까지 올라간다. */
export function handicapScale(mySum, oppSum) {
  if (!(oppSum > 0)) return 1;
  const ratio = Number(mySum) / Number(oppSum);
  const rounded = Math.round(ratio * 1000) / 1000;
  return clamp(Number.isFinite(rounded) ? rounded : 1, 1.00, 1.15);
}

export function applyHandicap(stats, scale) {
  const out = {};
  for (const k of ['hp', ...STAT_KEYS]) out[k] = Math.max(1, Math.floor(Number(stats[k]) * scale));
  return out;
}

/* ── 랭크 ───────────────────────────────────────── */
export function rankMult(stage) {
  const s = clamp(Math.round(Number(stage) || 0), -6, 6);
  return s >= 0 ? (2 + s) / 2 : 2 / (2 - s);
}

export function zeroRanks() { return { atk: 0, def: 0, spa: 0, spd: 0, spe: 0 }; }

/** 랭크·마비·화상이 반영된 실전 스탯(내림). HP 는 그대로. */
export function statWithRank(mon, key) {
  if (key === 'hp') return mon.stats.hp;
  let v = Math.floor(mon.stats[key] * rankMult(mon.ranks && mon.ranks[key]));
  if (key === 'spe' && mon.status === 'paralysis') v = Math.floor(v * 0.5);
  return Math.max(1, v);
}

export function effSpeed(mon) { return statWithRank(mon, 'spe'); }

/* ── 18타입 상성 ────────────────────────────────── */
export function typeMult(atkType, defType, data = DATA) {
  const row = data.typeChart && data.typeChart[atkType];
  const v = row ? row[defType] : undefined;
  return v === undefined ? 1 : v;
}

export function effAgainst(moveType, defTypes, data = DATA) {
  let mult = 1;
  for (const t of defTypes || []) mult *= typeMult(moveType, t, data);
  return mult;
}

export function effBadge(mult, opts = {}) {
  if (opts.status) return { key: 'status', icon: '✨', label: '변화 기술', text: '✨ 변화 기술', mult: null };
  const m = Number(mult);
  let key, icon, label;
  if (m >= 4) { key = 'great4'; icon = '💥'; label = '효과 굉장! ×4'; }
  else if (m >= 2) { key = 'great'; icon = '🎯'; label = '효과 굉장! ×2'; }
  else if (m >= 1) { key = 'normal'; icon = '➖'; label = '보통 ×1'; }
  else if (m >= 0.25) { key = 'weak'; icon = '🛡️'; label = `효과 별로 ×${m}`; }
  else if (m > 0) { key = 'weak'; icon = '🛡️'; label = `효과 별로 ×${m}`; }
  else { key = 'none'; icon = '🚫'; label = '효과 없음 ×0'; }
  return { key, icon, label, text: `${icon} ${label}`, mult: m };
}

/* ── 기술 메타 도우미 ───────────────────────────── */
export function moveMeta(nameOrRec, data = DATA) {
  if (!nameOrRec) return null;
  if (typeof nameOrRec === 'string') return (data.moves && data.moves[nameOrRec]) || null;
  return nameOrRec;
}

/**
 * 기술 SP 비용 —
 *  · 회복기(heal > 0, drain 이 아닌 회복 변화기): 3 SP
 *  · 그 외 변화·버프기(status): 2 SP
 *  · 공격기: 위력 ≤ 50 → 0 / 51~80 → 2 / 81~105 → 3 / ≥ 106 → 4
 */
export function moveSpCost(move, data = DATA) {
  const rec = moveRecOf(move, data);
  if (!rec) return 0;
  if (rec.c === 'status') {
    const e = rec.e || {};
    if (Number(e.heal) > 0 && !e.drain) return 3;
    return 2;
  }
  const p = Number(rec.p) || 0;
  if (p <= 50) return 0;
  if (p <= 80) return 2;
  if (p <= 105) return 3;
  return 4;
}

/* ── SP(기력) 상태 ──────────────────────────────── */
function ensureSp(battle) {
  if (!battle.sp || typeof battle.sp !== 'object') battle.sp = { my: SP_START, opp: SP_START };
  for (const side of ['my', 'opp']) {
    const v = Math.round(Number(battle.sp[side]));
    battle.sp[side] = Number.isFinite(v) ? clamp(v, 0, SP_MAX) : SP_START;
  }
  return battle.sp;
}

/** 지금 그 진영의 SP(0~10) — 값이 없으면 시작값 3 */
export function spOf(battle, side) {
  const v = battle && battle.sp ? Math.round(Number(battle.sp[side])) : NaN;
  return Number.isFinite(v) ? clamp(v, 0, SP_MAX) : SP_START;
}

/** 그 진영의 지금 활성 몬스터가 이 칸의 기술을 쓸 수 있는지(PP 남음 + SP 충분). index -1 은 기본 공격(0 SP)이라 항상 가능 */
export function canUseMove(battle, side, index, data = DATA) {
  if (index === -1) return true;
  const mon = activeMon(battle, side);
  if (!mon || !mon.moves) return false;
  const slot = mon.moves[index];
  if (!slot || slot.pp <= 0) return false;
  return moveSpCost(slot.n, data) <= spOf(battle, side);
}

/** 타입별 폴백 공격기 + 몸통박치기 기본기로 항상 4개를 채운다 */
export function fallbackMoves(types, data = DATA) {
  const fb = data.fallback || {};
  const names = [];
  for (const t of types || []) if (fb[t] && data.moves[fb[t]]) names.push(fb[t]);
  for (const n of ['tackle', 'quick-attack', 'headbutt', 'body-slam']) {
    if (data.moves[n]) names.push(n);
  }
  const uniq = Array.from(new Set(names)).filter((n) => data.moves[n]);
  /* 그래도 4개가 안 되면 번들에서 아무 공격기나 채운다 */
  if (uniq.length < 4) {
    for (const n of Object.keys(data.moves || {})) {
      const m = data.moves[n];
      if (m.c !== 'status' && m.p > 0 && !EXCLUDED_MOVES.has(n)) uniq.push(n);
      if (uniq.length >= 4) break;
    }
  }
  return uniq.slice(0, 4);
}

export function makeFallbackInfo(entry, data = DATA) {
  return {
    id: entry && entry.speciesId,
    types: ['normal'],
    stats: { hp: 60, atk: 60, def: 60, spa: 60, spd: 60, spe: 60 },
    moves4: fallbackMoves(['normal'], data),
    rarity: 'common',
    fallback: true,
  };
}

/* ── 대표 기술 4개 자동 선별 ─────────────────────── */
function attackScore(rec, ctx, data) {
  const stats = ctx.stats;
  const atk = stats.atk, spa = stats.spa;
  const best = Math.max(atk, spa, 1);
  const acc = rec.a == null ? 1 : rec.a / 100;
  const stab = (ctx.types || []).includes(rec.t) ? STAB : 1.0;
  const statRatio = rec.c === 'physical' ? atk / best : spa / best;
  /* 견제 가산 — 2배 이상이 있는 타입이면 +20%, 0배가 있으면 −10% */
  let twoX = false;
  let zeroX = false;
  for (const def of TYPES) {
    const m = typeMult(rec.t, def, data);
    if (m >= 2) twoX = true;
    if (m === 0) zeroX = true;
  }
  const coverage = (twoX ? 1.2 : 1.0) * (zeroX ? 0.9 : 1.0);
  return (Number(rec.p) || 0) * acc * stab * statRatio * coverage;
}

function statusScore(rec, data) {
  if (!rec || !rec.e) return -1;
  if (rec.e.heal) return 3;
  if (rec.e.boost) return 2;
  if (rec.e.ailment) return 1;
  return -1;
}

/**
 * 후보 기술 풀에서 대표 기술 4개를 결정적으로 고른다(난수 없음).
 *   ① 주 자속 공격기 ② 보조 자속/견제 공격기 ③ 견제 공격기 ④ 변화기(회복 > 랭크 버프 > 상태이상)
 * 남는 칸은 남은 공격기 점수 순 → 변화기 → 몸통박치기 기본기.
 */
export function selectMoves4(pool, ctx, data = DATA) {
  const types = (ctx && ctx.types) || [];
  const stats = baseStatsOf(ctx && ctx.stats);
  const c = { types, stats };
  const seen = new Set();
  const attacks = [];
  const statuses = [];
  const names = Array.isArray(pool) ? pool : [];
  for (const name of names) {
    if (seen.has(name)) continue;
    seen.add(name);
    if (EXCLUDED_MOVES.has(name)) continue;
    const rec = data.moves && data.moves[name];
    if (!rec) continue;
    /* 18타입 상성표 밖(섀도 기술 등)은 후보에서 뺀다 */
    if (!TYPES.includes(rec.t)) continue;
    if (rec.c === 'status') {
      if (statusScore(rec, data) >= 0) statuses.push({ n: name, rec, score: attackScore(rec, c, data) });
    } else if ((rec.c === 'physical' || rec.c === 'special') && rec.p > 0) {
      attacks.push({ n: name, rec, score: attackScore(rec, c, data) });
    }
  }
  const picked = [];
  const pick = (item) => { if (item && !picked.includes(item.n)) picked.push(item.n); return item; };
  const isStab = (a) => types.includes(a.rec.t);
  const byScore = (a, b) => b.score - a.score;

  /* ① 주 자속 공격기 — 자속 공격기 중 최고 점수 */
  const stabAttacks = attacks.filter(isStab).sort(byScore);
  pick(stabAttacks[0]);
  /* ② 보조 자속 공격기(두 번째 타입) 또는 견제 공격기 — 남은 공격기 중 최고 점수(자속이 아니어도 됨) */
  const restAttacks = attacks.filter((a) => !picked.includes(a.n)).sort(byScore);
  const secondType = types.length > 1 ? types.find((t) => stabAttacks[0] && t !== stabAttacks[0].rec.t) : null;
  const secondaryStab = secondType ? restAttacks.find((a) => a.rec.t === secondType) : null;
  const coverage = restAttacks.find((a) => !isStab(a));
  if (secondaryStab && coverage) {
    /* 둘 다 있으면 점수가 높은 쪽을 ②로, 다른 쪽을 ③으로 */
    if (secondaryStab.score >= coverage.score) pick(secondaryStab); else pick(coverage);
  } else {
    pick(secondaryStab || coverage || restAttacks[0]);
  }
  /* ③ 견제 공격기(비자속) — 없으면 남은 공격기 최고 점수 */
  const rest2 = attacks.filter((a) => !picked.includes(a.n)).sort(byScore);
  pick(rest2.find((a) => !isStab(a)) || rest2[0]);
  /* ④ 변화기 — 회복 > 랭크 버프 > 상태이상, 같은 등급이면 명중 높은 순 → 풀 순서 */
  const statusRanked = statuses.slice().sort((a, b) => {
    const d = statusScore(b.rec, data) - statusScore(a.rec, data);
    if (d) return d;
    const accA = a.rec.a == null ? 100 : a.rec.a;
    const accB = b.rec.a == null ? 100 : b.rec.a;
    if (accA !== accB) return accB - accA;
    return names.indexOf(a.n) - names.indexOf(b.n);
  });
  pick(statusRanked[0]);
  /* 남은 칸 — 남은 공격기 점수 순 → 남은 변화기 → 기본기 */
  for (const a of attacks.slice().sort(byScore)) { if (picked.length >= 4) break; pick(a); }
  for (const s of statusRanked) { if (picked.length >= 4) break; pick(s); }
  for (const n of fallbackMoves(types, data)) { if (picked.length >= 4) break; if (!picked.includes(n)) picked.push(n); }
  /* 마지막 안전장치: 번들에서 공격기를 채워 항상 4개 */
  if (picked.length < 4) {
    for (const n of Object.keys(data.moves || {})) {
      if (picked.length >= 4) break;
      const m = data.moves[n];
      if (m.c !== 'status' && m.p > 0 && !EXCLUDED_MOVES.has(n) && !picked.includes(n)) picked.push(n);
    }
  }
  return picked.slice(0, 4);
}

/* ── 데미지 ─────────────────────────────────────── */
function moveRecOf(move, data = DATA) {
  if (!move) return null;
  if (typeof move === 'string') return data.moves[move] || null;
  return move;
}

/**
 * 데미지 계산(기획서 5-5).
 * opts: { roll: 0.85~1.00, crit: boolean } — 주지 않으면 rng 로 정한다(난수 16단계 · 급소 1/24).
 */
export function calcDamage(att, def, move, rng = Math.random, opts = {}, data = DATA) {
  const rec = moveRecOf(move, data);
  if (!rec || rec.c === 'status' || !(Number(rec.p) > 0)) {
    return { dmg: 0, eff: 1, stab: 1, crit: false, base: 0, roll: 1, badge: effBadge(1), statusMove: true };
  }
  const eff = effAgainst(rec.t, def.types, data);
  if (eff === 0) return { dmg: 0, eff: 0, stab: 1, crit: false, base: 0, roll: 1, badge: effBadge(0) };
  const physical = rec.c === 'physical';
  const atkKey = physical ? 'atk' : 'spa';
  const defKey = physical ? 'def' : 'spd';
  let A = statWithRank(att, atkKey);
  if (physical && att.status === 'burn') A = Math.max(1, Math.floor(A * 0.5));
  const D = Math.max(1, statWithRank(def, defKey));
  const base = Math.floor(Math.floor((22 * rec.p * A) / D) / 50) + 2;
  const stab = (att.types || []).includes(rec.t) ? STAB : 1.0;
  const roll = opts.roll != null ? Number(opts.roll) : (85 + Math.floor(rng() * 16)) / 100;
  const crit = opts.crit != null ? !!opts.crit : (rng() < CRIT_RATE);
  let dmg = Math.floor(base * stab);
  dmg = Math.floor(dmg * eff);
  dmg = Math.floor(dmg * roll);
  dmg = Math.floor(dmg * (crit ? CRIT_MULT : 1));
  dmg = Math.floor(dmg * DMG_SCALE);
  dmg = Math.max(1, dmg);
  return { dmg, eff, stab, crit, base, roll, badge: effBadge(eff) };
}

/** 난수·급소 없이 기대 데미지(난수 1.00) — AI 판단·상성 힌트용 */
export function estimateDamage(att, def, move, data = DATA) {
  const rec = moveRecOf(move, data);
  if (!rec || rec.c === 'status' || !(Number(rec.p) > 0)) return 0;
  const eff = effAgainst(rec.t, def.types, data);
  if (eff === 0) return 0;
  return calcDamage(att, def, rec, () => 0, { roll: 1, crit: false }, data).dmg;
}

/* ── 몬스터 빌드 ────────────────────────────────── */
function fillMoveNames(names, types, data = DATA) {
  const out = [];
  for (const n of names || []) {
    if (out.length >= 4) break;
    if (data.moves[n] && !out.includes(n)) out.push(n);
  }
  for (const n of fallbackMoves(types, data)) {
    if (out.length >= 4) break;
    if (!out.includes(n)) out.push(n);
  }
  return out.slice(0, 4);
}

function moveSlots(names, types, data = DATA) {
  return fillMoveNames(names, types, data).map((n) => {
    const rec = data.moves[n];
    const pp = Math.max(1, Number(rec.pp) || 10);
    return { n, pp, maxPp: pp };
  });
}

/** 도감 항목 + 종 정보 → 배틀용 몬스터 */
export function buildMyMon(entry, info, data = DATA) {
  const inf = info || makeFallbackInfo(entry, data);
  const types = (inf.types && inf.types.length ? inf.types : ['normal']).slice(0, 2);
  const rarity = inf.rarity || 'common';
  const stats = buildStats(inf.stats, entry.nature || '성실', rarity);
  return {
    key: entry.key,
    speciesId: entry.speciesId,
    name: entry.name || '포켓몬',
    isShiny: !!entry.isShiny,
    isOpponent: false,
    types,
    nature: entry.nature || '성실',
    rarity,
    stats,
    maxHp: stats.hp,
    hp: stats.hp,
    moves: moveSlots(inf.moves4, types, data),
    ranks: zeroRanks(),
    status: null,
    sleepTurns: 0,
    guardUsed: false,
    fainted: false,
    fallback: !!inf.fallback,
  };
}

function buildOppMon(preset, data = DATA) {
  const types = (preset.types || ['normal']).slice(0, 2);
  const rarity = preset.rarity || 'common';
  const stats = buildStats(preset.stats, preset.nature || '성실', rarity);
  return {
    key: `opp-${preset.id}`,
    speciesId: preset.id,
    name: preset.name || '포켓몬',
    isShiny: false,
    isOpponent: true,
    types,
    nature: preset.nature || '성실',
    rarity,
    stats,
    maxHp: stats.hp,
    hp: stats.hp,
    moves: moveSlots(preset.moves, types, data),
    ranks: zeroRanks(),
    status: null,
    sleepTurns: 0,
    guardUsed: true, /* 상대는 반짝 수호 없음(이로치 프리셋이 없다) */
    fainted: false,
  };
}

export function activeIndex(battle, side) { return side === 'my' ? battle.myActive : battle.oppActive; }
export function activeMon(battle, side) {
  const party = side === 'my' ? battle.myParty : battle.oppParty;
  return party[activeIndex(battle, side)] || null;
}
export function otherSide(side) { return side === 'my' ? 'opp' : 'my'; }
function label(m) { return `${m.isShiny ? '✨ ' : ''}${m.name}`; }

/* ── 배틀 생성 ──────────────────────────────────── */
export function createBattle({ tier = 'gym', myMons = [], oppPreset = [], dateKey: dateStr = null, rng = Math.random } = {}) {
  const t = ['gym', 'champion', 'practice'].includes(tier) ? tier : 'gym';
  const size = TIER_SIZE[t];
  const myParty = myMons.slice(0, size);
  const oppParty = oppPreset.slice(0, size).map((p) => buildOppMon(p));
  const scale = handicapScale(sumStatsOfParty(myParty), sumStatsOfParty(oppParty));
  for (const m of oppParty) {
    m.stats = applyHandicap(m.stats, scale);
    m.maxHp = m.stats.hp;
    m.hp = m.maxHp;
  }
  const battle = {
    tier: t,
    date: dateStr || dateKey(),
    turn: 1,
    ended: false,
    result: null,
    myParty,
    oppParty,
    myActive: 0,
    oppActive: 0,
    scale,
    sp: { my: SP_START, opp: SP_START },
    log: [],
    oppPlan: null,
    previewOppMove: null,
  };
  startTurn(battle, rng);
  return battle;
}

function sumStatsOfParty(party) {
  let s = 0;
  for (const m of party) s += sumStats(m.stats);
  return s;
}

export function validSwitches(battle, side) {
  const party = side === 'my' ? battle.myParty : battle.oppParty;
  const act = activeIndex(battle, side);
  const out = [];
  party.forEach((m, i) => { if (i !== act && !m.fainted) out.push(i); });
  return out;
}

/* ── 상대 정하기(날짜 시드 · 오프라인 동일) ──────── */
export function pickOpponent(dateStr, tier, data = DATA) {
  const iso = /^\d{4}-\d{2}-\d{2}$/.test(String(dateStr || '')) ? dateStr : dateKey();
  const days = Math.floor(Date.parse(`${iso}T00:00:00Z`) / 86400000);
  const opps = data.opponents || {};
  if (tier === 'champion') {
    const ch = opps.champion || { id: 'champion', name: '루틴 마스터', emoji: '👑', party: [] };
    return { tier, opponent: ch, party: ch.party || [] };
  }
  if (tier === 'practice') {
    const list = Array.isArray(opps.practice) ? opps.practice : [];
    if (!list.length) return { tier, opponent: null, party: [] };
    const idx = ((days % list.length) + list.length) % list.length;
    return { tier, opponent: list[idx], party: list[idx].party || [] };
  }
  const gyms = Array.isArray(opps.gyms) ? opps.gyms : [];
  if (!gyms.length) return { tier: 'gym', opponent: null, party: [] };
  const idx = ((days % gyms.length) + gyms.length) % gyms.length;
  return { tier: 'gym', opponent: gyms[idx], party: gyms[idx].party || [] };
}

/* ── AI ─────────────────────────────────────────── */
function statusPlanScore(me, foe, rec) {
  const e = rec.e || {};
  const hpRatio = me.hp / me.maxHp;
  if (e.heal) {
    if (me.hp >= me.maxHp) return 0;
    return Math.min(0.35, (e.heal / 100) * 0.7);
  }
  if (e.boost) {
    if (hpRatio <= 0.5) return 0.03;
    /* 이미 최대로 올린 스탯이면 쓸모없다 */
    const allMax = Object.keys(e.boost).every((k) => (me.ranks[k] || 0) >= 2);
    return allMax ? 0 : 0.14;
  }
  if (e.ailment) {
    if (foe.status) return 0;
    const acc = rec.a == null ? 100 : rec.a;
    return 0.12 * (acc / 100);
  }
  return 0;
}

function bestAttackScore(me, foe, data = DATA, sp = SP_MAX) {
  let best = { index: -1, ratio: 0 };
  me.moves.forEach((slot, i) => {
    if (slot.pp <= 0) return;
    const rec = data.moves[slot.n];
    if (!rec || rec.c === 'status') return;
    if (moveSpCost(rec, data) > sp) return; /* 지금 SP로 쓸 수 없는 기술은 후보에서 뺀다 */
    const dmg = estimateDamage(me, foe, rec, data);
    const ratio = dmg / Math.max(1, foe.maxHp);
    if (ratio > best.ratio) best = { index: i, ratio };
  });
  return best;
}

function bestReserveFor(battle, side, foe, data = DATA) {
  const party = side === 'my' ? battle.myParty : battle.oppParty;
  const act = activeIndex(battle, side);
  const sp = spOf(battle, side);
  let best = { to: -1, ratio: 0 };
  party.forEach((m, i) => {
    if (i === act || m.fainted) return;
    const r = bestAttackScore(m, foe, data, sp).ratio;
    if (r > best.ratio) best = { to: i, ratio: r };
  });
  return best;
}

/** 상대 AI의 이번 턴 행동 선택 → { type:'move', index } | { type:'switch', to }
 *  AI도 플레이어와 같은 팀 SP 풀을 쓰므로, 지금 SP로 쓸 수 있는 기술(PP 남음 + 비용 ≤ SP)만 고른다.
 *  쓸 수 있는 기술이 없으면 0 SP 기본 공격(index -1)으로 넘어간다. */
export function aiChoose(battle, rng = Math.random, data = DATA) {
  const me = activeMon(battle, 'opp');
  const foe = activeMon(battle, 'my');
  if (!me || !foe) return { type: 'move', index: 0 };
  const sp = spOf(battle, 'opp');
  const usable = [];
  me.moves.forEach((slot, i) => { if (slot.pp > 0 && moveSpCost(slot.n, data) <= sp) usable.push(i); });
  if (!usable.length) return { type: 'move', index: -1 }; /* PP 소진·SP 부족 → 기본 공격(0 SP) */

  if (battle.tier === 'practice') {
    /* 연습 — 지금 SP로 쓸 수 있는 수 중 무작위(다음 수 예고도 이 안에서 고른다) */
    const idx = usable[Math.min(usable.length - 1, Math.floor(rng() * usable.length))];
    return { type: 'move', index: idx };
  }

  /* 기술별 점수(데미지 비율 또는 변화기 점수) — SP로 쓸 수 있는 기술만 */
  const scored = usable.map((i) => {
    const rec = data.moves[me.moves[i].n];
    if (!rec) return { index: i, score: 0 };
    if (rec.c === 'status') return { index: i, score: statusPlanScore(me, foe, rec), rec };
    const ratio = estimateDamage(me, foe, rec, data) / Math.max(1, foe.maxHp);
    return { index: i, score: ratio, ratio, rec };
  }).sort((a, b) => b.score - a.score);
  const top = scored[0];
  const randomUsable = () => usable[Math.min(usable.length - 1, Math.floor(rng() * usable.length))];

  const hpRatio = me.hp / me.maxHp;
  const reserve = bestReserveFor(battle, 'opp', foe, data);
  const bestRatio = top && top.ratio != null ? top.ratio : 0;

  if (battle.tier === 'champion') {
    /* 체력이 낮으면 회복 → 방어 랭크 버프로 버티기 */
    if (hpRatio < 0.4) {
      const heal = scored.find((s) => s.rec && s.rec.c === 'status' && s.rec.e && s.rec.e.heal && s.score > 0);
      if (heal) return { type: 'move', index: heal.index };
      const guard = scored.find((s) => s.rec && s.rec.c === 'status' && s.rec.e && s.rec.e.boost
        && (('def' in s.rec.e.boost) || ('spd' in s.rec.e.boost)) && (me.ranks.def || 0) < 2 && (me.ranks.spd || 0) < 2);
      if (guard && hpRatio < 0.28) return { type: 'move', index: guard.index };
    }
    /* 불리하면(기대 데미지 30% 미만) 더 잘 때리는 예비로 교체 — 80% */
    if (bestRatio < AI_SWITCH_RATIO && reserve.to >= 0 && reserve.ratio > bestRatio + 0.1 && rng() < AI_SWITCH_RATE.champion) {
      return { type: 'switch', to: reserve.to };
    }
    if (rng() < AI_BEST_RATE.champion) return { type: 'move', index: top.index };
    return { type: 'move', index: randomUsable() };
  }

  /* 관장전 — 최선 88% · 무작위 12% · 크게 불리하면(기대 데미지 30% 미만) 45% 교체 */
  if (bestRatio < AI_SWITCH_RATIO && reserve.to >= 0 && reserve.ratio > bestRatio + 0.1 && rng() < AI_SWITCH_RATE.gym) {
    return { type: 'switch', to: reserve.to };
  }
  if (rng() < AI_BEST_RATE.gym) return { type: 'move', index: top.index };
  return { type: 'move', index: randomUsable() };
}

/** 턴 시작 — 상대 AI 행동을 미리 정하고(연습은 기술 예고) 저장한다 */
export function startTurn(battle, rng = Math.random, data = DATA) {
  if (!battle || battle.ended) return null;
  const plan = aiChoose(battle, rng, data);
  battle.oppPlan = plan;
  const opp = activeMon(battle, 'opp');
  if (battle.tier === 'practice' && plan && plan.type === 'move' && plan.index >= 0 && opp && opp.moves[plan.index]) {
    battle.previewOppMove = opp.moves[plan.index].n;
  } else {
    battle.previewOppMove = null;
  }
  return plan;
}

/* ── 행동 순서 ──────────────────────────────────── */
/**
 * actions: [{ side:'my'|'opp', type:'move', index } | { side, type:'switch', to }]
 * 교체(최우선) → 선공도 높은 기술 → (유효) 스피드 높은 쪽 → 동속 50% 난수.
 */
export function orderActions(battle, actions, rng = Math.random, data = DATA) {
  const decorated = actions.map((a) => {
    const mon = activeMon(battle, a.side);
    let priority = 0;
    if (a.type === 'switch') priority = 1000;
    else if (mon && a.index >= 0 && mon.moves[a.index]) {
      const rec = data.moves[mon.moves[a.index].n];
      priority = rec ? (Number(rec.pr) || 0) : 0;
    }
    const speed = mon ? effSpeed(mon) : 0;
    return { ...a, priority, speed, actor: mon };
  });
  /* 동속·동선공도일 때만 50% 난수를 뽑는다(그 밖에는 난수를 쓰지 않는다) */
  let tie = 0;
  if (decorated.length === 2 && decorated[0].priority === decorated[1].priority && decorated[0].speed === decorated[1].speed) {
    tie = rng() < 0.5 ? 0 : 1;
  }
  return decorated
    .map((d, i) => ({ ...d, _i: i }))
    .sort((a, b) => {
      if (b.priority !== a.priority) return b.priority - a.priority;
      if (b.speed !== a.speed) return b.speed - a.speed;
      if (a.side === 'my' && b.side === 'opp') return tie === 0 ? -1 : 1;
      if (a.side === 'opp' && b.side === 'my') return tie === 0 ? 1 : -1;
      return a._i - b._i;
    });
}

/* ── 한 턴 처리 ─────────────────────────────────── */
function doSwitch(battle, side, to, emit) {
  const party = side === 'my' ? battle.myParty : battle.oppParty;
  const curIdx = activeIndex(battle, side);
  const cur = party[curIdx];
  const next = party[to];
  if (!next || to === curIdx || next.fainted) return false;
  if (cur) cur.ranks = zeroRanks();
  if (side === 'my') battle.myActive = to; else battle.oppActive = to;
  next.ranks = zeroRanks();
  emit({ type: 'switch', side, to, mon: next, text: `${label(cur)} → ${label(next)} 교체!` });
  return true;
}

function applyStatusEffect(battle, side, mon, target, rec, emit, rng) {
  const e = rec.e || null;
  if (!e) {
    emit({ type: 'noeffect', side, text: `${label(mon)}의 ${rec.k}! 하지만 아무 일도 일어나지 않았다.` });
    return;
  }
  if (e.heal) {
    if (mon.hp >= mon.maxHp) {
      emit({ type: 'noeffect', side, text: `${label(mon)}의 ${rec.k}! 하지만 체력이 가득 차서 효과가 없었다.` });
      return;
    }
    const before = mon.hp;
    const amt = Math.min(mon.maxHp - mon.hp, Math.floor((mon.maxHp * e.heal) / 100));
    mon.hp += amt;
    emit({ type: 'heal', side, amount: amt, hpBefore: before, hpAfter: mon.hp, maxHp: mon.maxHp, text: `${label(mon)}의 ${rec.k}! 체력이 ${amt} 회복됐다!` });
    return;
  }
  if (e.boost) {
    let changed = false;
    const parts = [];
    for (const k of Object.keys(e.boost)) {
      const before = (mon.ranks[k] || 0);
      const after = clamp(before + e.boost[k], -6, 6);
      if (after !== before) { mon.ranks[k] = after; changed = true; parts.push(`${STAT_KO[k]} ${after > 0 ? '↑' : '↓'}`); }
    }
    emit({
      type: 'boost', side, ranks: { ...mon.ranks },
      text: changed ? `${label(mon)}의 ${rec.k}! ${parts.join(' · ')}` : `${label(mon)}의 ${rec.k}! 하지만 더 이상 변하지 않았다!`,
    });
    return;
  }
  if (e.ailment) {
    if (target.status) {
      emit({ type: 'fail', side, text: `${label(mon)}의 ${rec.k}! 하지만 ${label(target)}는(은) 이미 상태이상이다!` });
      return;
    }
    target.status = e.ailment;
    if (e.ailment === 'sleep') target.sleepTurns = rng() < 0.5 ? 1 : 2;
    emit({ type: 'ailment', side: otherSide(side), status: e.ailment, text: `${label(target)}는(은) ${AILMENT_KO[e.ailment]} 상태가 됐다!` });
  }
}

function guardOrFaint(battle, side, emit) {
  const mon = activeMon(battle, side);
  if (!mon || mon.hp > 0) return false;
  if (mon.isShiny && !mon.guardUsed) {
    mon.guardUsed = true;
    mon.hp = 1;
    emit({ type: 'guard', side, text: `✨ ${label(mon)}의 반짝 수호! 체력 1로 버텨냈다!` });
    return false;
  }
  mon.hp = 0;
  mon.fainted = true;
  emit({ type: 'faint', side, text: `${label(mon)}는(은) 쓰러졌다!` });
  return true;
}

function afterFaint(battle, side, emit) {
  const party = side === 'my' ? battle.myParty : battle.oppParty;
  const nextIdx = party.findIndex((p) => !p.fainted);
  if (nextIdx < 0) return;
  if (side === 'my') battle.myActive = nextIdx; else battle.oppActive = nextIdx;
  party[nextIdx].ranks = zeroRanks();
  emit({ type: 'send', side, mon: party[nextIdx], text: side === 'my' ? `${label(party[nextIdx])} 내보내기!` : `상대 ${label(party[nextIdx])} 등장!` });
}

function checkWipe(battle, emit) {
  const myAlive = battle.myParty.some((p) => !p.fainted);
  const oppAlive = battle.oppParty.some((p) => !p.fainted);
  if (myAlive && oppAlive) return false;
  battle.ended = true;
  if (!myAlive && !oppAlive) battle.result = 'draw';
  else battle.result = oppAlive ? 'lose' : 'win';
  battle.oppPlan = null;
  battle.previewOppMove = null;
  const text = battle.result === 'win' ? '승리! 상대 파티를 모두 쓰러뜨렸다!' : battle.result === 'lose' ? '패배… 내 파티가 모두 쓰러졌다.' : '무승부! 둘 다 마지막 포켓몬이 쓰러졌다.';
  emit({ type: 'end', result: battle.result, text });
  return true;
}

/**
 * 한 턴을 처리한다. playerAction: { type:'move', index } | { type:'switch', to }
 * 돌려주는 값: { events, ended, result, turn }
 */
export function takeTurn(battle, playerAction, rng = Math.random, data = DATA) {
  const ev = [];
  if (!battle || battle.ended) return { events: ev, ended: true, result: battle ? battle.result : null, turn: battle ? battle.turn : 0 };
  ensureSp(battle);
  const turn = battle.turn;
  const emit = (e) => {
    e.turn = turn;
    ev.push(e);
    const text = typeof e.text === 'string' ? e.text : '';
    if (text) {
      battle.log.push(text);
      if (battle.log.length > 80) battle.log.shift();
    }
  };

  /* 1. 턴 시작 — 잠듦: 잠든 턴 수를 하나 빼고 0이 되면 깨어난다 */
  const skipStart = { my: false, opp: false };
  for (const side of ['my', 'opp']) {
    const m = activeMon(battle, side);
    if (!m) continue;
    if (m.status === 'sleep') {
      m.sleepTurns = Math.max(0, (Number(m.sleepTurns) || 0) - 1);
      if (m.sleepTurns > 0) {
        skipStart[side] = true;
        emit({ type: 'skip', side, reason: 'sleep', text: `${label(m)}는(은) 잠들어 움직이지 못했다!` });
      } else {
        m.status = null;
        emit({ type: 'wake', side, text: `${label(m)}가(이) 잠에서 깨어났다!` });
      }
    }
  }

  /* 2. 행동 결정(상대는 턴 시작 때 정해 둔 계획) */
  const oppAction = battle.oppPlan && (battle.oppPlan.type === 'move' || battle.oppPlan.type === 'switch')
    ? { ...battle.oppPlan, side: 'opp' }
    : { ...aiChoose(battle, rng, data), side: 'opp' };
  const myAction = { ...(playerAction || { type: 'move', index: 0 }), side: 'my' };
  /* 잘못된 교체 대상은 막는다(지금 싸우는 중·기절) */
  if (myAction.type === 'switch') {
    const party = battle.myParty;
    const to = myAction.to;
    if (to === battle.myActive || !party[to] || party[to].fainted) { myAction.type = 'move'; myAction.index = 0; }
  }
  if (oppAction.type === 'switch') {
    const party = battle.oppParty;
    const to = oppAction.to;
    if (to === battle.oppActive || !party[to] || party[to].fainted) { oppAction.type = 'move'; oppAction.index = firstUsable(battle.oppParty[battle.oppActive], spOf(battle, 'opp')); }
  }

  /* 3. 순서 결정 */
  const ordered = orderActions(battle, [myAction, oppAction], rng, data);

  /* 4. 행동 실행 */
  for (const act of ordered) {
    if (battle.ended) break;
    const side = act.side;
    /* 턴 시작 때 행동을 고른 원래 몬스터 — 그 사이 기절해 다른 파트너가 나왔다면 이 턴엔 움직이지 않는다 */
    const actor = act.actor || activeMon(battle, side);
    if (activeMon(battle, side) !== actor) continue;
    const mon = actor;
    const foe = activeMon(battle, otherSide(side));
    if (!mon || mon.fainted) continue;

    if (act.type === 'switch') {
      if (skipStart[side] || mon.status === 'sleep') continue;
      if (mon.status === 'paralysis' && rng() < 0.25) {
        emit({ type: 'skip', side, reason: 'paralysis', text: `${label(mon)}는(은) 몸이 저려서 움직이지 못했다!` });
        continue;
      }
      doSwitch(battle, side, act.to, emit);
      continue;
    }

    /* 기절로 인한 교체 뒤에는 새 몬스터가 이미 서 있다 — 이 턴의 행동은 그대로 진행 */
    if (skipStart[side]) continue;
    if (mon.status === 'sleep') {
      emit({ type: 'skip', side, reason: 'sleep', text: `${label(mon)}는(은) 잠들어 움직이지 못했다!` });
      continue;
    }
    if (mon.status === 'paralysis' && rng() < 0.25) {
      emit({ type: 'skip', side, reason: 'paralysis', text: `${label(mon)}는(은) 몸이 저려서 움직이지 못했다!` });
      continue;
    }
    if (!foe || foe.fainted) continue;

    let rec = null;
    let moveName = '';
    let spCost = 0;
    if (act.index === -1) {
      /* 기본 공격(0 SP) — 폴백 */
      rec = basicAttack(data);
      moveName = rec.k;
    } else {
      const slot = mon.moves[act.index];
      if (!slot) continue;
      rec = data.moves[slot.n];
      if (!rec) continue;
      spCost = moveSpCost(rec, data);
      if (spCost > spOf(battle, side)) {
        /* SP 부족 — 선택 자체가 막혀 있지만, 만약 들어오면 0 SP 기본 공격으로 안전하게 전환 */
        emit({ type: 'nosp', side, text: `⚡ ${label(mon)}은(는) SP가 부족해 기본 공격으로 전환!` });
        rec = basicAttack(data);
        moveName = rec.k;
        spCost = 0;
      } else {
        if (slot.pp <= 0) {
          emit({ type: 'nopp', side, text: `${label(mon)}의 ${(data.moves[slot.n] || {}).k || slot.n}은(는) PP가 다 떨어졌다!` });
          continue;
        }
        slot.pp -= 1;
        moveName = rec.k;
      }
    }
    /* SP 소모 — 기술을 실제로 시도했을 때(빗나가도 소모, 기본 공격은 0 SP) */
    if (spCost > 0) {
      const left = Math.max(0, spOf(battle, side) - spCost);
      battle.sp[side] = left;
      emit({ type: 'spend', side, amount: spCost, sp: left, max: SP_MAX, text: `⚡ ${label(mon)} ${moveName} — SP −${spCost} (${left}/${SP_MAX})` });
    }

    /* 명중 판정 — 1~100 난수 ≤ 명중률 (null = 반드시 명중) */
    const acc = rec.a == null ? 100 : rec.a;
    const hitRoll = Math.floor(rng() * 100) + 1;
    if (hitRoll > acc) {
      emit({ type: 'miss', side, move: rec.n, moveName, text: `${label(mon)}의 ${moveName}! 하지만 빗나갔다!` });
      continue;
    }

    if (rec.c === 'status') {
      emit({ type: 'move', side, move: rec.n, moveName, text: `${label(mon)}의 ${moveName}!` });
      applyStatusEffect(battle, side, mon, foe, rec, emit, rng);
      continue;
    }

    const res = calcDamage(mon, foe, rec, rng, {}, data);
    if (res.eff === 0) {
      emit({ type: 'move', side, move: rec.n, moveName, text: `${label(mon)}의 ${moveName}!` });
      emit({ type: 'noeffect', side, target: otherSide(side), text: `하지만 ${label(foe)}에게 효과가 없었다!` });
      continue;
    }
    const before = foe.hp;
    foe.hp = Math.max(0, foe.hp - res.dmg);
    emit({ type: 'move', side, move: rec.n, moveName, badge: res.badge, eff: res.eff, text: `${label(mon)}의 ${moveName}!` });
    emit({
      type: 'damage', side: otherSide(side), by: side, move: rec.n, moveName, amount: res.dmg, eff: res.eff,
      badge: res.badge, crit: res.crit, hpBefore: before, hpAfter: foe.hp, maxHp: foe.maxHp,
      text: `${res.crit ? '급소! ' : ''}${res.badge.text} → ${label(foe)}에게 ${res.dmg} 피해!`,
    });
    if (foe.hp <= 0) {
      const fainted = guardOrFaint(battle, otherSide(side), emit);
      if (fainted) {
        if (checkWipe(battle, emit)) break;
        afterFaint(battle, otherSide(side), emit);
      }
    }
  }

  /* 5. 턴 끝 — 화상 1/16 · 독 1/8 (둘 다 내림, 최소 1) */
  if (!battle.ended) {
    const residual = [];
    for (const side of ['my', 'opp']) {
      const m = activeMon(battle, side);
      if (!m || m.fainted) continue;
      if (m.status === 'burn' || m.status === 'poison') {
        const amt = Math.max(1, Math.floor(m.maxHp / (m.status === 'burn' ? 16 : 8)));
        const before = m.hp;
        m.hp = Math.max(0, m.hp - amt);
        residual.push({ side, status: m.status, amount: amt, hpBefore: before, hpAfter: m.hp });
      }
    }
    for (const r of residual) {
      emit({
        type: 'residual', side: r.side, status: r.status, amount: r.amount, hpBefore: r.hpBefore, hpAfter: r.hpAfter, maxHp: activeMon(battle, r.side).maxHp,
        text: `${AILMENT_KO[r.status]} 피해! ${label(activeMon(battle, r.side))}에게 ${r.amount} 피해!`,
      });
    }
    const faintedSides = [];
    for (const side of ['my', 'opp']) {
      const m = activeMon(battle, side);
      if (m && m.hp <= 0) { if (guardOrFaint(battle, side, emit)) faintedSides.push(side); }
    }
    if (faintedSides.length) {
      if (!checkWipe(battle, emit)) {
        for (const side of faintedSides) afterFaint(battle, side, emit);
      }
    }
  }

  /* 6. 턴 끝 — SP +2 회복(상한 10 · 교체한 턴에도) → 다음 턴 */
  if (!battle.ended) {
    for (const side of ['my', 'opp']) {
      const before = spOf(battle, side);
      const after = Math.min(SP_MAX, before + SP_REGEN);
      battle.sp[side] = after;
      const gained = after - before;
      emit({
        type: 'sp', side, amount: gained, sp: after, max: SP_MAX,
        text: gained > 0 ? `⚡ ${side === 'my' ? '내' : '상대'} SP +${gained} (${after}/${SP_MAX})` : '',
      });
    }
    battle.turn += 1;
    startTurn(battle, rng, data);
  }

  return { events: ev, ended: battle.ended, result: battle.result, turn };
}

const BASIC_ATTACK_FALLBACK = { n: 'tackle', k: '몸통박치기', t: 'normal', c: 'physical', p: 40, a: 100, pp: 35, pr: 0 };
/** 0 SP 기본 공격 — 모든 기술의 SP가 부족할 때의 안전장치 */
function basicAttack(data = DATA) {
  return (data && data.moves && data.moves.tackle) || BASIC_ATTACK_FALLBACK;
}

function firstUsable(mon, sp = SP_MAX) {
  if (!mon) return 0;
  const i = mon.moves.findIndex((s) => s.pp > 0 && moveSpCost(s.n) <= sp);
  return i >= 0 ? i : -1;
}

/* ── 추천 자동 편성 ──────────────────────────────── */
/**
 * pokedex 항목들 + infoOf(entry) → info 로 6칸을 결정적으로 채운다.
 * 전투력(최종 6스탯 합) + 타입 커버리지 + 진화 라인 중복 최소 + 속도 요원 1마리.
 */
export function recommendParty(entries, infoOf, limit = 6, data = DATA) {
  const list = (entries || []).filter((e) => e && typeof infoOf === 'function');
  const items = [];
  for (const e of list) {
    const info = infoOf(e);
    if (!info) continue;
    const stats = buildStats(info.stats, e.nature || '성실', info.rarity || 'common');
    const power = sumStats(stats);
    const cover = new Set();
    for (const n of info.moves4 || []) {
      const rec = data.moves[n];
      if (!rec || rec.c === 'status' || !(rec.p > 0)) continue;
      for (const def of TYPES) if (typeMult(rec.t, def, data) >= 2) cover.add(def);
    }
    items.push({ entry: e, info, stats, power, cover, chainIds: (e.chainIds && e.chainIds.length ? e.chainIds : [e.speciesId]).map(Number) });
  }
  if (!items.length) return [];
  /* 속도 요원 — 스피드 최상위 1마리 */
  let speedAgent = null;
  for (const it of items) if (!speedAgent || it.stats.spe > speedAgent.stats.spe) speedAgent = it;

  const chosen = [];
  const usedChains = new Set();
  const covered = new Set();
  let tookSpeedAgent = false;
  const tie = (a, b) => (a.entry.dexNo || 0) - (b.entry.dexNo || 0) || String(a.entry.key).localeCompare(String(b.entry.key));

  while (chosen.length < limit && chosen.length < items.length) {
    let best = null;
    let bestScore = -Infinity;
    for (const it of items) {
      if (chosen.includes(it)) continue;
      const overlap = it.chainIds.some((id) => usedChains.has(id));
      let fresh = 0;
      for (const t of it.cover) if (!covered.has(t)) fresh += 1;
      let score = it.power + fresh * 80;
      if (it === speedAgent && !tookSpeedAgent) score += 150;
      if (overlap) score -= 100000; /* 같은 진화 라인은 최대한 한 마리만 */
      if (score > bestScore || (score === bestScore && best && tie(it, best) < 0)) { bestScore = score; best = it; }
    }
    if (!best) break;
    chosen.push(best);
    if (best === speedAgent) tookSpeedAgent = true;
    for (const id of best.chainIds) usedChains.add(id);
    for (const t of best.cover) covered.add(t);
  }
  return chosen.map((it) => it.entry.key);
}

/* ── 도전권 · 일일 초기화 ────────────────────────── */
function settingsOf(state) {
  if (!state.settings) state.settings = {};
  state.settings.battle = makeBattleSettings(state.settings.battle);
  return state.settings.battle;
}

function ensureBattle(state) {
  const keys = new Set(((state.pokemon && state.pokemon.pokedex) || []).map((e) => e.key));
  if (!state.battle || typeof state.battle !== 'object') {
    state.battle = makeBattleState(null, (state.meta && state.meta.activeDate) || dateKey(), keys);
  }
  return state.battle;
}

/** 날짜가 바뀌면 일일 값만 0으로 — 배지·트로피·최근 전적·파티·moveCache 는 영구 */
export function dailyReset(state) {
  if (!state || !state.meta) return false;
  const today = state.meta.activeDate;
  const b = ensureBattle(state);
  if (b.date === today) return false;
  b.date = today;
  b.usedToday = 0;
  b.coinsToday = 0;
  b.winsToday = 0;
  b.lossesToday = 0;
  return true;
}

/**
 * 남은 도전권 — 기획서 4-2 + 정훈님 수정(지급 방식 선택):
 *  · mode 'goal'(기본): 오늘 목표 달성(dayStats.goalAchieved) 시 maxTickets 장이 열리고, 미달성이면 회수(이미 쓴 장은 유지)
 *  · mode 'check': min(오늘 완료+지각 수, maxTickets) − usedToday
 */
export function ticketInfo(state) {
  const sb = settingsOf(state);
  const b = ensureBattle(state);
  const today = state.meta.activeDate;
  const log = state.dailyLogs && state.dailyLogs[today];
  const items = log && Array.isArray(log.items) ? log.items : [];
  let checked = 0;
  for (const it of items) if (it && (it.status === 'done' || it.status === 'late')) checked += 1;
  const st = dayStats(state, today);
  const cap = Math.max(1, Math.min(5, Math.round(Number(sb.maxTickets) || 2)));
  const mode = sb.ticketMode === 'check' ? 'check' : 'goal';
  const used = Math.max(0, Math.round(Number(b.usedToday) || 0));
  let unlocked = 0;
  if (sb.enabled !== false) {
    if (mode === 'check') unlocked = Math.min(checked, cap);
    else unlocked = st.goalAchieved ? cap : 0;
  }
  const remaining = Math.max(0, unlocked - used);
  return { mode, cap, used, checked, unlocked, remaining, goalAchieved: !!st.goalAchieved, enabled: sb.enabled !== false };
}

export function ticketCount(state) { return ticketInfo(state).remaining; }

/** 도전 경기 시작 — 도전권 1장을 지금 쓴다(연습은 0장) */
export function beginChallenge(state, tier) {
  const sb = settingsOf(state);
  if (sb.enabled === false) return { ok: false, reason: 'disabled' };
  if (tier === 'practice') return { ok: true, used: false, remaining: ticketInfo(state).remaining };
  if (tier !== 'gym' && tier !== 'champion') return { ok: false, reason: 'tier' };
  dailyReset(state);
  const info = ticketInfo(state);
  if (info.remaining <= 0) return { ok: false, reason: 'no-ticket', remaining: 0 };
  state.battle.usedToday = Math.max(0, Math.round(Number(state.battle.usedToday) || 0)) + 1;
  return { ok: true, used: true, remaining: ticketInfo(state).remaining };
}

/* ── 정산(보상 · 배지 · 기록) ────────────────────── */
/**
 * settle(state, { tier, result, turns, party, partyNames, survivors, opponentName, opponentParty, gymId, consumeTicket })
 *  · 관장전 승리 +15 · 챔피언전 승리 +25 · 패배/무승부 위로 +3 · 하루 코인 상한(기본 40)에서 자름
 *  · 관장 배지·챔피언 트로피는 첫 승리에서만. 연습은 아무것도 남기지 않는다.
 */
export function settle(state, info = {}) {
  const sb = settingsOf(state);
  const b = ensureBattle(state);
  const today = state.meta.activeDate;
  if (b.date !== today) dailyReset(state);
  const tier = ['gym', 'champion', 'practice'].includes(info.tier) ? info.tier : 'gym';
  const result = ['win', 'lose', 'draw'].includes(info.result) ? info.result : 'lose';
  const turns = Math.max(0, Math.round(Number(info.turns) || 0));
  const survivors = Math.max(0, Math.round(Number(info.survivors) || 0));

  if (tier === 'practice') {
    return {
      tier, result, turns, reward: 0, coins: 0, granted: 0, cap: sb.dailyCoinCap, capped: false, atCap: false,
      newBadge: null, badge: null, newTrophy: false, trophy: false, record: null, history: null, ticketUsed: false,
    };
  }

  const ticketUsed = info.consumeTicket !== false;
  if (ticketUsed) b.usedToday = Math.max(0, Math.round(Number(b.usedToday) || 0) + 1);

  const reward = (REWARDS[tier] && REWARDS[tier][result]) || 0;
  const cap = Math.max(0, Math.round(Number(sb.dailyCoinCap) || 0));
  const room = Math.max(0, cap - (Number(b.coinsToday) || 0));
  const granted = Math.min(reward, room);
  b.coinsToday = Math.min(cap, Math.max(0, Math.round(Number(b.coinsToday) || 0)) + granted);
  if (granted > 0) state.coins = Math.max(0, Math.round(Number(state.coins) || 0)) + granted;

  let newBadge = null;
  if (tier === 'gym' && result === 'win') {
    const gid = BADGES.includes(info.gymId) ? info.gymId : null;
    if (gid && !b.badges.includes(gid)) { b.badges.push(gid); newBadge = gid; }
  }
  let newTrophy = false;
  if (tier === 'champion' && result === 'win' && !b.trophy) { b.trophy = true; newTrophy = true; }

  if (result === 'win') b.winsToday = Math.max(0, Math.round(Number(b.winsToday) || 0)) + 1;
  else if (result === 'lose') b.lossesToday = Math.max(0, Math.round(Number(b.lossesToday) || 0)) + 1;

  const opponentName = String(info.opponentName || (tier === 'champion' ? '루틴 마스터' : '관장')).slice(0, 40);
  const partyKeys = Array.isArray(info.party) ? info.party.slice(0, 6).map(String) : [];
  const oppPartyIds = Array.isArray(info.opponentParty) ? info.opponentParty.slice(0, 6).map(Number).filter((n) => Number.isFinite(n)) : [];
  const record = {
    at: new Date().toISOString(),
    date: today,
    time: nowHHMM(),
    tier,
    result,
    turns,
    coins: granted,
    party: partyKeys,
    survivors,
    opponent: opponentName,
    opponentParty: oppPartyIds,
    badge: newBadge || (newTrophy ? 'trophy' : null),
  };
  b.recent.unshift(record);
  if (b.recent.length > 20) b.recent = b.recent.slice(0, 20);

  const resultName = result === 'win' ? '승리' : result === 'lose' ? '패배' : '무승부';
  const name = `${tier === 'gym' ? '관장전' : '챔피언전'} ${resultName}`;
  const partyNames = Array.isArray(info.partyNames) ? info.partyNames.filter(Boolean) : [];
  const who = partyNames.length
    ? (partyNames.length > 1 ? `${partyNames[0]} 외 ${partyNames.length - 1}마리` : partyNames[0])
    : (partyKeys[0] || '내 파티');
  const extra = newBadge
    ? ` · ${info.badgeName || BADGE_NAME[newBadge] || '배지'}`
    : newTrophy ? ' · 👑 챔피언 트로피' : '';
  const note = `${who} vs ${opponentName} · ${turns}턴${extra}`;
  const hist = history.addHistory(state, {
    kind: 'battle',
    name,
    emoji: '⚔️',
    qty: 1,
    coins: granted,
    xp: 0,
    source: 'battle',
    note,
  });

  return {
    tier, result, turns, reward, coins: granted, granted, cap,
    capped: granted < reward || room <= 0,
    atCap: b.coinsToday >= cap,
    newBadge, badge: newBadge,
    newTrophy, trophy: newTrophy,
    record, history: hist, ticketUsed,
  };
}

/* 하위 호환 별칭 — 문서(8-2)의 이름 */
export const orderTurn = orderActions;
export const makeOpponentParty = pickOpponent;
export const resetDaily = dailyReset;

export function _debug() { return { DATA }; }
export { makeBattleState };
