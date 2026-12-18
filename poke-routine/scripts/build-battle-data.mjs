#!/usr/bin/env node
// build-battle-data.mjs — 포켓루틴 배틀 데이터 번들 생성 스크립트
//
// PokéAPI(pokeapi.co)에서 기술 938종 메타 · 18타입 상성표 · 상대 프리셋(관장 4×3 · 챔피언 6 · 연습 4×3) ·
// 폴백 기술을 뽑아 아래 두 산출물을 같은 체크섬으로 만든다.
//   - poke-routine/js/battle-data.js                               (웹 · SW SHELL 캐시)
//   - poke-routine-android/app/src/main/assets/battle-data.json  (안드로이드 assets)
//
// 수동 실행: node scripts/build-battle-data.mjs   (poke-routine 폴더에서)
// 원본 응답은 캐시 폴더(BATTLE_CACHE_DIR, 기본 <repo>/../.battle-cache)에 저장해 재실행을 빠르게 한다.
// 산출물은 자동 생성 파일이므로 손으로 고치지 않는다. 데이터 출처: https://pokeapi.co
import { readFileSync, writeFileSync, existsSync, mkdirSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const HERE = dirname(fileURLToPath(import.meta.url));          // …/poke-routine/scripts
const WEB_ROOT = resolve(HERE, '..');                          // …/poke-routine
const REPO_ROOT = resolve(WEB_ROOT, '..');                     // …/poke_repo
const ANDROID_OUT = join(REPO_ROOT, 'poke-routine-android', 'app', 'src', 'main', 'assets', 'battle-data.json');
const WEB_OUT = join(WEB_ROOT, 'js', 'battle-data.js');
const POOLS_OUT = join(WEB_ROOT, 'test', 'fixtures', 'battle-pools.json');
const CACHE_DIR = process.env.BATTLE_CACHE_DIR || join(REPO_ROOT, '.battle-cache');

const API = 'https://pokeapi.co/api/v2';
const GENERATED_AT = '2026-12-18';
const CONCURRENCY = 8;
const TRIES = 4;

export const TYPE_LIST = [
  'normal', 'fire', 'water', 'electric', 'grass', 'ice', 'fighting', 'poison', 'ground', 'flying',
  'psychic', 'bug', 'rock', 'ghost', 'dragon', 'dark', 'steel', 'fairy',
];

/* 상대 프리셋 — 기획서 5-9 표. 성격은 프리셋에 고정한다(연습은 무보정 '성실'). */
const GYMS = [
  {
    id: 'fire', name: '불꽃이', emoji: '🔥', type: 'fire', badge: 'fire', badgeName: '불꽃 배지',
    party: [
      { id: 37, name: '식스테일', nature: '조심' },
      { id: 58, name: '가디', nature: '고집' },
      { id: 59, name: '윈디', nature: '고집' },
    ],
  },
  {
    id: 'grass', name: '새싹', emoji: '🌿', type: 'grass', badge: 'grass', badgeName: '풀 배지',
    party: [
      { id: 2, name: '이상해풀', nature: '차분' },
      { id: 70, name: '우츠동', nature: '고집' },
      { id: 71, name: '라플레시아', nature: '조심' },
    ],
  },
  {
    id: 'water', name: '미나', emoji: '💧', type: 'water', badge: 'water', badgeName: '물 배지',
    party: [
      { id: 134, name: '샤미드', nature: '조심' },
      { id: 131, name: '라프라스', nature: '차분' },
      { id: 130, name: '갸라도스', nature: '고집' },
    ],
  },
  {
    id: 'psychic', name: '달빛', emoji: '🌙', type: 'psychic', badge: 'psychic', badgeName: '에스퍼 배지',
    party: [
      { id: 97, name: '슬리프', nature: '조심' },
      { id: 196, name: '에브이', nature: '조심' },
      { id: 80, name: '야도란', nature: '차분' },
    ],
  },
];

const CHAMPION = {
  id: 'champion', name: '루틴 마스터', emoji: '👑', type: 'champion', badge: null, badgeName: '챔피언 트로피',
  party: [
    { id: 6, name: '리자몽', nature: '조심' },
    { id: 9, name: '거북왕', nature: '차분' },
    { id: 3, name: '이상해꽃', nature: '차분' },
    { id: 149, name: '망나뇽', nature: '고집' },
    { id: 143, name: '잠만보', nature: '고집' },
    { id: 65, name: '후딘', nature: '겁쟁이' },
  ],
};

/* 연습 풀 — 3마리 묶음 4개 (날짜 시드로 순환) */
const PRACTICE = [
  { id: 'p1', name: '연습 상대 1', emoji: '🎈', party: [{ id: 1, name: '이상해씨', nature: '성실' }, { id: 4, name: '파이리', nature: '성실' }, { id: 7, name: '꼬부기', nature: '성실' }] },
  { id: 'p2', name: '연습 상대 2', emoji: '🎈', party: [{ id: 25, name: '피카츄', nature: '성실' }, { id: 37, name: '식스테일', nature: '성실' }, { id: 133, name: '이브이', nature: '성실' }] },
  { id: 'p3', name: '연습 상대 3', emoji: '🎈', party: [{ id: 16, name: '구구', nature: '성실' }, { id: 19, name: '꼬렛', nature: '성실' }, { id: 74, name: '롱돌', nature: '성실' }] },
  { id: 'p4', name: '연습 상대 4', emoji: '🎈', party: [{ id: 43, name: '뚜벅쵸', nature: '성실' }, { id: 54, name: '고라파덕', nature: '성실' }, { id: 63, name: '캐이시', nature: '성실' }] },
];

/* 폴백 — 캐시 없이 오프라인일 때 쓰는 타입별 기본 공격기. 노말은 몸통박치기(tackle). */
const FALLBACK = {
  normal: 'tackle', fire: 'flamethrower', water: 'surf', electric: 'thunderbolt', grass: 'energy-ball',
  ice: 'ice-beam', fighting: 'brick-break', poison: 'sludge-bomb', ground: 'earthquake', flying: 'air-slash',
  psychic: 'psychic', bug: 'x-scissor', rock: 'rock-slide', ghost: 'shadow-ball', dragon: 'dragon-claw',
  dark: 'crunch', steel: 'flash-cannon', fairy: 'moonblast',
};

const AILMENTS = { burn: 'burn', poison: 'poison', paralysis: 'paralysis', sleep: 'sleep' };
const STAT_KEYS = {
  attack: 'atk', defense: 'def', 'special-attack': 'spa', 'special-defense': 'spd', speed: 'spe',
};

/* 기준 버전 그룹 우선순위 — 기획서 3-3 */
const VG_ORDER = ['scarlet-violet', 'sword-shield', 'ultra-sun-ultra-moon', 'black-2-white-2'];

function sleep(ms) { return new Promise((r) => setTimeout(r, ms)); }

async function fetchJson(url, tries = TRIES) {
  let lastErr = null;
  for (let i = 0; i < tries; i += 1) {
    try {
      const ctrl = new AbortController();
      const timer = setTimeout(() => ctrl.abort(), 20000);
      try {
        const res = await fetch(url, { headers: { Accept: 'application/json', 'User-Agent': 'poke-routine-build-battle-data/1.0' }, signal: ctrl.signal });
        if (!res.ok) throw new Error(`HTTP ${res.status} ${url}`);
        return await res.json();
      } finally {
        clearTimeout(timer);
      }
    } catch (e) {
      lastErr = e;
      await sleep(400 * (i + 1));
    }
  }
  throw lastErr || new Error(`fetch failed: ${url}`);
}

async function mapLimit(items, limit, fn) {
  const out = new Array(items.length);
  let next = 0;
  let done = 0;
  async function worker() {
    while (next < items.length) {
      const i = next; next += 1;
      out[i] = await fn(items[i], i);
      done += 1;
      if (done % 100 === 0) process.stdout.write(`  … ${done}/${items.length}\n`);
    }
  }
  await Promise.all(Array.from({ length: Math.min(limit, items.length) }, worker));
  return out;
}

function cachePath(name) {
  return join(CACHE_DIR, name);
}

function readCache(name) {
  try { return JSON.parse(readFileSync(cachePath(name), 'utf8')); } catch (e) { return null; }
}

function writeCache(name, obj) {
  mkdirSync(CACHE_DIR, { recursive: true });
  writeFileSync(cachePath(name), JSON.stringify(obj));
}

/* ── 후보 기술 풀 추출 (js/api.js 의 extractMovePool 과 같은 규칙) ── */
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
  /* 4개 기준 버전 그룹에 정보가 없으면 모든 버전 그룹의 레벨업(1~50)을 모은다 */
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

/* ── 기술 레코드 정규화 ───────────────────────────── */
function normMove(raw) {
  const ko = (raw.names || []).find((n) => n.language && n.language.name === 'ko');
  const rec = {
    n: raw.name,
    k: (ko && ko.name) || raw.name,
    t: raw.type && raw.type.name,
    c: raw.damage_class && raw.damage_class.name,
    p: typeof raw.power === 'number' ? raw.power : null,
    a: typeof raw.accuracy === 'number' ? raw.accuracy : null,
    pp: typeof raw.pp === 'number' ? raw.pp : 10,
    pr: typeof raw.priority === 'number' ? raw.priority : 0,
  };
  if (rec.c === 'status') {
    const meta = raw.meta || {};
    const cat = meta.category && meta.category.name;
    const target = raw.target && raw.target.name;
    if (cat === 'heal' && target === 'user') {
      rec.e = { heal: 50 };
    } else if (cat === 'net-good-stats' && target === 'user' && Array.isArray(raw.stat_changes) && raw.stat_changes.length) {
      const boost = {};
      let ok = true;
      for (const sc of raw.stat_changes) {
        const key = STAT_KEYS[sc.stat && sc.stat.name];
        const ch = Number(sc.change) || 0;
        if (!key || ch <= 0) { ok = false; break; }
        boost[key] = Math.min(3, (boost[key] || 0) + ch);
      }
      if (ok && Object.keys(boost).length) rec.e = { boost };
    } else if (cat === 'ailment' && meta.ailment && AILMENTS[meta.ailment.name] && target !== 'user' && (!Array.isArray(raw.stat_changes) || raw.stat_changes.length === 0)) {
      rec.e = { ailment: AILMENTS[meta.ailment.name] };
    }
  }
  return rec;
}

async function collectMoves() {
  const listCache = readCache('move-list.json');
  let list = listCache;
  if (!list) {
    const res = await fetchJson(`${API}/move?limit=2000`);
    list = res.results.map((r) => r.name);
    writeCache('move-list.json', list);
  }
  const rawCache = readCache('moves-raw.json') || {};
  const missing = list.filter((n) => !rawCache[n]);
  console.log(`기술 ${list.length}종 · 받아야 할 것 ${missing.length}종`);
  if (missing.length) {
    const fetched = await mapLimit(missing, CONCURRENCY, async (name) => {
      const raw = await fetchJson(`${API}/move/${name}`);
      return normMove(raw);
    });
    for (let i = 0; i < missing.length; i += 1) rawCache[missing[i]] = fetched[i];
    writeCache('moves-raw.json', rawCache);
  }
  const moves = {};
  for (const name of list) {
    const rec = rawCache[name];
    if (rec) moves[name] = rec;
  }
  return moves;
}

async function collectTypeChart() {
  const cached = readCache('type-chart.json');
  if (cached) return cached;
  const chart = {};
  for (const t of TYPE_LIST) {
    const raw = await fetchJson(`${API}/type/${t}`);
    const rel = raw.damage_relations || {};
    const row = {};
    for (const x of rel.double_damage_to || []) row[x.name] = 2;
    for (const x of rel.half_damage_to || []) row[x.name] = 0.5;
    for (const x of rel.no_damage_to || []) row[x.name] = 0;
    /* 상성에 적힌 18타입 밖(unknown 등)은 버린다 */
    for (const k of Object.keys(row)) if (!TYPE_LIST.includes(k)) delete row[k];
    chart[t] = row;
  }
  writeCache('type-chart.json', chart);
  return chart;
}

function rarityOf(sp) {
  if (sp.is_mythical) return 'mythical';
  if (sp.is_legendary) return 'legendary';
  const cap = Number(sp.capture_rate);
  if (!Number.isFinite(cap) || cap > 120) return 'common';
  if (cap <= 45) return 'rare';
  return 'uncommon';
}

function baseStatMap(rawStats) {
  const names = { hp: 'hp', attack: 'atk', defense: 'def', 'special-attack': 'spa', 'special-defense': 'spd', speed: 'spe' };
  const out = { hp: 0, atk: 0, def: 0, spa: 0, spd: 0, spe: 0 };
  for (const s of rawStats || []) {
    const nm = (s.stat && s.stat.name) || s.name;
    const v = s.base_stat != null ? s.base_stat : s.v;
    if (!names[nm]) continue;
    out[names[nm]] = Number(v) || 0;
  }
  return out;
}

function slimPokemon(raw) {
  return {
    id: raw.id,
    types: (raw.types || []).slice().sort((a, b) => (a.slot || 0) - (b.slot || 0)).map((t) => (t && t.type ? t.type.name : t)),
    stats: (raw.stats || []).map((s) => ({
      name: (s.stat && s.stat.name) || s.name,
      v: s.base_stat != null ? s.base_stat : s.v,
    })),
    moves: (raw.moves || []).map((m) => ({
      move: { name: (m.move && m.move.name) || m.move },
      version_group_details: (m.version_group_details || []).map((d) => ({
        level_learned_at: d.level_learned_at,
        move_learn_method: { name: (d.move_learn_method && d.move_learn_method.name) || d.move_learn_method },
        version_group: { name: (d.version_group && d.version_group.name) || d.version_group },
      })),
    })),
  };
}

async function fetchPokemonRaw(id) {
  const name = `pokemon-${id}.json`;
  const hit = readCache(name);
  if (hit && hit.id != null && Array.isArray(hit.moves)) {
    const isSlim = Array.isArray(hit.types) && typeof hit.types[0] === 'string'
      && Array.isArray(hit.stats) && hit.stats[0] && hit.stats[0].name && hit.stats[0].v !== undefined
      && hit.moves[0] && hit.moves[0].move && typeof hit.moves[0].move.name === 'string' && !hit.moves[0].move.url;
    if (isSlim) return hit;
    const slim0 = slimPokemon(hit);
    writeCache(name, slim0);
    return slim0;
  }
  const raw = await fetchJson(`${API}/pokemon/${id}`);
  const slim = slimPokemon(raw);
  writeCache(name, slim);
  return slim;
}

async function fetchSpeciesRaw(id) {
  const name = `species-${id}.json`;
  const hit = readCache(name);
  if (hit) return hit;
  const raw = await fetchJson(`${API}/pokemon-species/${id}`);
  const ko = (raw.names || []).find((n) => n.language && n.language.name === 'ko');
  const slim = {
    id: raw.id,
    ko: (ko && ko.name) || raw.name,
    en: raw.name,
    capture_rate: raw.capture_rate,
    is_legendary: !!raw.is_legendary,
    is_mythical: !!raw.is_mythical,
  };
  writeCache(name, slim);
  return slim;
}

/* ── 상대 프리셋 파티 만들기 ──────────────────────── */
async function buildOpponentTeam(party, selectMoves4, data) {
  const out = [];
  for (const slot of party) {
    const raw = await fetchPokemonRaw(slot.id);
    const sp = await fetchSpeciesRaw(slot.id);
    const types = raw.types;
    const stats = baseStatMap(raw.stats);
    const { vg, pool } = extractMovePool(raw.moves);
    const moves4 = selectMoves4(pool, { types, stats }, data);
    out.push({
      id: slot.id,
      name: sp.ko || slot.name,
      types,
      stats,
      nature: slot.nature,
      rarity: rarityOf(sp),
      moves: moves4,
      vg,
    });
  }
  return out;
}

async function main() {
  console.log('▶ 포켓루틴 배틀 데이터 번들 생성');
  const [moves, typeChart] = await Promise.all([collectMoves(), collectTypeChart()]);
  console.log(`기술 ${Object.keys(moves).length}종 · 타입 ${Object.keys(typeChart).length}종`);

  /* selectMoves4 는 battle.js 를 그대로 쓴다(웹·앱·스크립트가 같은 선별 규칙을 공유) */
  if (!existsSync(WEB_OUT)) {
    mkdirSync(dirname(WEB_OUT), { recursive: true });
    writeFileSync(WEB_OUT, '// placeholder — build-battle-data.mjs 가 덮어쓴다\nexport default { version: 1, moves: {}, typeChart: {}, opponents: { gyms: [], champion: null, practice: [] }, fallback: {}, checksum: "" };\n');
  }
  const battle = await import(`${new URL('../js/battle.js', import.meta.url).href}?t=${Date.now()}`);
  const draft = {
    version: 1,
    generatedAt: GENERATED_AT,
    source: 'https://pokeapi.co',
    moves,
    typeChart,
    opponents: { gyms: [], champion: null, practice: [] },
    fallback: { ...FALLBACK },
  };
  battle.setData(draft);

  console.log('상대 프리셋 생성 중…');
  const gyms = [];
  for (const g of GYMS) {
    const team = await buildOpponentTeam(g.party, battle.selectMoves4, draft);
    gyms.push({ id: g.id, name: g.name, emoji: g.emoji, type: g.type, badge: g.badge, badgeName: g.badgeName, party: team });
  }
  const championParty = await buildOpponentTeam(CHAMPION.party, battle.selectMoves4, draft);
  const champion = { id: CHAMPION.id, name: CHAMPION.name, emoji: CHAMPION.emoji, type: CHAMPION.type, badge: null, badgeName: CHAMPION.badgeName, party: championParty };
  const practice = [];
  for (const p of PRACTICE) {
    const team = await buildOpponentTeam(p.party, battle.selectMoves4, draft);
    practice.push({ id: p.id, name: p.name, emoji: p.emoji, party: team });
  }
  draft.opponents = { gyms, champion, practice };

  /* 기준 예시 4마리(기획서 3-5)의 후보 풀을 테스트 픽스처로 저장 — 골든 테스트용 실데이터 */
  const pools = {};
  for (const id of [130, 94, 25, 148]) {
    const raw = await fetchPokemonRaw(id);
    const { vg, pool } = extractMovePool(raw.moves);
    pools[String(id)] = { vg, pool, types: raw.types.map((t) => (t && t.type ? t.type.name : t)).filter(Boolean), stats: baseStatMap(raw.stats) };
  }
  mkdirSync(dirname(POOLS_OUT), { recursive: true });
  writeFileSync(POOLS_OUT, `${JSON.stringify(pools, null, 2)}\n`);

  /* 체크섬 — checksum 필드를 뺀 정규 JSON 의 sha256 */
  const canonical = JSON.stringify(draft);
  const checksum = `sha256:${createHash('sha256').update(canonical).digest('hex')}`;
  const final = { ...draft, checksum };

  const prettyJson = `${JSON.stringify(final, null, 2)}\n`;
  mkdirSync(dirname(ANDROID_OUT), { recursive: true });
  writeFileSync(ANDROID_OUT, prettyJson);

  const webJs = `// AUTO-GENERATED by scripts/build-battle-data.mjs — 손으로 고치지 마세요.\n`
    + `// PokéAPI(https://pokeapi.co) 기술 938종 메타 · 18타입 상성표 · 상대 프리셋 · 폴백. checksum: ${checksum}\n`
    + `export default ${JSON.stringify(final)};\n`;
  writeFileSync(WEB_OUT, webJs);

  const moveCount = Object.keys(moves).length;
  console.log(`✅ 완료 — 기술 ${moveCount}종 · 관장 ${gyms.length}인 · 챔피언 ${championParty.length}마리 · 연습 ${practice.length}팀`);
  console.log(`   checksum ${checksum}`);
  console.log(`   웹  ${WEB_OUT} (${webJs.length.toLocaleString()} bytes)`);
  console.log(`   앱  ${ANDROID_OUT} (${prettyJson.length.toLocaleString()} bytes)`);
}

const isMain = process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url);
if (isMain) {
  main().catch((e) => { console.error(e); process.exit(1); });
}
