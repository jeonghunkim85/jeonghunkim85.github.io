// api.js — PokéAPI / PokeAPI Sprites 런타임 로딩 + localStorage 캐시
import { SHINY_RATE } from './game.js';

export const API = 'https://pokeapi.co/api/v2';
const SPRITE = 'https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon';
const CACHE_KEY = 'pokeroutine.data.v1';
export const MAX_DEX = 649;

export const TYPE_KO = {
  normal: '노말', fire: '불꽃', water: '물', grass: '풀', electric: '전기', ice: '얼음',
  fighting: '격투', poison: '독', ground: '땅', flying: '비행', psychic: '에스퍼', bug: '벌레',
  rock: '바위', ghost: '고스트', dragon: '드래곤', dark: '악', steel: '강철', fairy: '페어리',
};

const LIMITS = { species: 260, chains: 140, pokemon: 140 };

/* ── 등급(레어리티) ─────────────────────────────
   PokéAPI pokemon-species 의 is_legendary · is_mythical · capture_rate 로 정한다.
   웹앱과 안드로이드 앱이 같은 기준을 쓴다. */
export const RARITY = [
  { key: 'common', label: '일반' },
  { key: 'uncommon', label: '고급' },
  { key: 'rare', label: '희귀' },
  { key: 'legendary', label: '전설' },
  { key: 'mythical', label: '환상' },
];

const RARITY_BY_KEY = Object.fromEntries(RARITY.map((r) => [r.key, r]));

/** 종 정보(또는 캐시 레코드) → { key, label } */
export function getSpeciesRarity(species) {
  if (!species) return RARITY_BY_KEY.common;
  if (species.isMythical === true) return RARITY_BY_KEY.mythical;
  if (species.isLegendary === true) return RARITY_BY_KEY.legendary;
  const cap = Number(species.captureRate != null ? species.captureRate : species.cap);
  if (!Number.isFinite(cap) || cap > 120) return RARITY_BY_KEY.common;
  if (cap <= 45) return RARITY_BY_KEY.rare;
  return RARITY_BY_KEY.uncommon;
}

/** 예전 캐시(등급 필드가 없는 레코드)인지 — 맞으면 PokéAPI 를 다시 조회해 보강한다. */
function needsRarityRefresh(rec) {
  return !rec
    || rec.isLegendary === undefined
    || rec.isMythical === undefined
    || rec.captureRate === undefined || rec.captureRate === null;
}

let cache = { v: 1, species: {}, chains: {}, pokemon: {} };
let saveTimer = 0;

function loadCache() {
  try {
    const raw = localStorage.getItem(CACHE_KEY);
    if (!raw) return;
    const parsed = JSON.parse(raw);
    if (parsed && parsed.v === 1) {
      cache = {
        v: 1,
        species: parsed.species && typeof parsed.species === 'object' ? parsed.species : {},
        chains: parsed.chains && typeof parsed.chains === 'object' ? parsed.chains : {},
        pokemon: parsed.pokemon && typeof parsed.pokemon === 'object' ? parsed.pokemon : {},
      };
    }
  } catch (e) { /* 캐시는 없어도 동작한다 */ }
}

function trimBucket(name) {
  const bucket = cache[name];
  const keys = Object.keys(bucket);
  const limit = LIMITS[name] || 200;
  if (keys.length <= limit) return;
  for (const k of keys.slice(0, keys.length - limit)) delete bucket[k];
}

function persistSoon() {
  clearTimeout(saveTimer);
  saveTimer = setTimeout(() => {
    try {
      trimBucket('species'); trimBucket('chains'); trimBucket('pokemon');
      localStorage.setItem(CACHE_KEY, JSON.stringify(cache));
    } catch (e) { /* 용량 초과 시 캐시만 포기 */ }
  }, 700);
}

loadCache();

export function idOfUrl(url) {
  const m = String(url || '').match(/(\d+)\/?$/);
  return m ? Number(m[1]) : 0;
}

async function getJson(url, tries = 2) {
  let lastErr = null;
  for (let i = 0; i < tries; i += 1) {
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), 12000);
    try {
      const res = await fetch(url, {
        signal: ctrl.signal,
        headers: { Accept: 'application/json' },
        cache: 'force-cache',
      });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      return await res.json();
    } catch (e) {
      lastErr = e;
    } finally {
      clearTimeout(timer);
    }
  }
  throw lastErr || new Error('네트워크 오류');
}

const inflight = new Map();

function once(key, factory) {
  if (inflight.has(key)) return inflight.get(key);
  const p = factory().finally(() => inflight.delete(key));
  inflight.set(key, p);
  return p;
}

/* ── 종(포켓몬) 정보 ─────────────────────────────── */
export function species(id) {
  const n = Number(id);
  if (!n) return Promise.reject(new Error('잘못된 도감 번호'));
  const hit = cache.species[n];
  if (hit && !needsRarityRefresh(hit)) return Promise.resolve(hit);
  return once(`s:${n}`, async () => {
    let raw;
    try {
      raw = await getJson(`${API}/pokemon-species/${n}`);
    } catch (e) {
      /* 등급 필드가 없는 예전 캐시뿐이면 그 레코드로 계속 쓴다(오프라인에서도 화면이 살아 있게) */
      if (hit) return hit;
      throw e;
    }
    const koName = (raw.names || []).find((x) => x.language && x.language.name === 'ko');
    const rec = {
      id: raw.id,
      ko: (koName && koName.name) || raw.name,
      en: raw.name,
      cap: typeof raw.capture_rate === 'number' ? raw.capture_rate : 120,
      chainId: idOfUrl(raw.evolution_chain && raw.evolution_chain.url),
      from: idOfUrl(raw.evolves_from_species && raw.evolves_from_species.url) || null,
      gen: idOfUrl(raw.generation && raw.generation.url),
      legendary: !!(raw.is_legendary || raw.is_mythical),
      isLegendary: Boolean(raw.is_legendary),
      isMythical: Boolean(raw.is_mythical),
      captureRate: Number(raw.capture_rate != null ? raw.capture_rate : 255),
      color: (raw.color && raw.color.name) || '',
    };
    cache.species[n] = rec;
    persistSoon();
    return rec;
  });
}

/* ── 진화 체인 ──────────────────────────────────── */
function normNode(node) {
  const det = (node.evolution_details && node.evolution_details[0]) || {};
  return {
    id: idOfUrl(node.species && node.species.url),
    en: node.species && node.species.name,
    lvl: det.min_level == null ? null : det.min_level,
    trig: (det.trigger && det.trigger.name) || '',
    to: Array.isArray(node.evolves_to) ? node.evolves_to.map(normNode) : [],
  };
}

export function chain(chainId) {
  const n = Number(chainId);
  if (!n) return Promise.reject(new Error('진화 체인 없음'));
  const hit = cache.chains[n];
  if (hit) return Promise.resolve(hit);
  return once(`c:${n}`, async () => {
    const raw = await getJson(`${API}/evolution-chain/${n}`);
    const rec = { id: n, base: normNode(raw.chain), count: 0 };
    rec.count = (function count(node) { return 1 + node.to.reduce((a, c) => a + count(c), 0); })(rec.base);
    cache.chains[n] = rec;
    persistSoon();
    return rec;
  });
}

function findNode(node, id) {
  if (!node) return null;
  if (node.id === id) return node;
  for (const child of node.to) {
    const found = findNode(child, id);
    if (found) return found;
  }
  return null;
}

/* ── 무작위 종 선택 (포획률 가중치) ─────────────── */
export const EGG_TIER_CAP = { normal: 255, great: 120, rare: 45 };

/** maxCap을 주면 포획률이 그 이하인 종만 뽑는다(아직 정보를 모르는 종은 120으로 본다). */
export function pickRandomSpeciesId(opts = {}) {
  const maxCap = Number(opts.maxCap) || 255;
  let total = 0;
  const weights = new Array(MAX_DEX + 1);
  for (let id = 1; id <= MAX_DEX; id += 1) {
    const c = cache.species[id];
    let w;
    if (c) {
      const cap = Number(c.cap) || 120;
      w = cap > maxCap ? 0 : (c.legendary ? 4 : Math.max(4, Math.min(255, cap)));
    } else {
      w = maxCap >= 120 ? 110 : 0;
    }
    weights[id] = w;
    total += w;
  }
  if (!(total > 0)) return 0;
  let r = Math.random() * total;
  for (let id = 1; id <= MAX_DEX; id += 1) {
    r -= weights[id];
    if (r <= 0) return id;
  }
  return 1;
}

/**
 * 등급별 알에서 나올 종을 뽑는다.
 * 일반 알 = 전체, 고급 알 = captureRate ≤ 120, 희귀 알 = captureRate ≤ 45(스타터·전설 등)
 */
export async function pickEggSpeciesId(tier = 'normal') {
  const maxCap = EGG_TIER_CAP[tier] || 255;
  if (maxCap >= 255) return pickRandomSpeciesId();
  for (let attempt = 0; attempt < 6; attempt += 1) {
    const id = pickRandomSpeciesId({ maxCap });
    if (!id) break;
    let sp = null;
    try { sp = await species(id); } catch (e) { sp = null; }
    if (sp) {
      if ((Number(sp.cap) || 120) <= maxCap) return id;
    } else if (maxCap >= 120) {
      return id;
    }
  }
  /* 캐시에 조건에 맞는 종이 없으면 후보를 직접 조회해 찾는다 */
  for (let i = 0; i < 12; i += 1) {
    const id = 1 + Math.floor(Math.random() * MAX_DEX);
    try {
      const sp = await species(id);
      if ((Number(sp.cap) || 120) <= maxCap) return id;
    } catch (e) { /* 다음 후보 */ }
  }
  return pickRandomSpeciesId();
}

/* ── 한 진화 라인 확정 ──────────────────────────── */
export async function resolveLine(id, opts = {}) {
  let sp = await species(id);
  let guard = 0;
  while (sp.from && guard < 6) {
    sp = await species(sp.from);
    guard += 1;
  }
  const ch = await chain(sp.chainId);
  let node = ch.base;
  if (node.id !== sp.id) {
    const found = findNode(ch.base, sp.id);
    if (found) node = found;
  }
  const path = [node];
  let g2 = 0;
  while (node.to.length && path.length < 3 && g2 < 5) {
    const options = node.to;
    node = options[Math.floor(Math.random() * options.length)];
    path.push(node);
    g2 += 1;
  }
  const ids = [];
  const names = [];
  for (const n of path) {
    const s = await species(n.id);
    ids.push(n.id);
    names.push(s.ko);
  }
  return {
    baseId: ids[0],
    chainIds: ids,
    names,
    isShiny: Math.random() < (Number.isFinite(Number(opts.shinyRate)) ? Number(opts.shinyRate) : SHINY_RATE),
  };
}

/* ── 종 상세(타입) ──────────────────────────────── */
export function pokemonInfo(id) {
  const n = Number(id);
  if (!n) return Promise.reject(new Error('잘못된 번호'));
  const hit = cache.pokemon[n];
  if (hit) return Promise.resolve(hit);
  return once(`p:${n}`, async () => {
    const raw = await getJson(`${API}/pokemon/${n}`);
    const rec = {
      id: raw.id,
      types: (raw.types || []).sort((a, b) => a.slot - b.slot).map((t) => t.type.name),
      stats: (raw.stats || []).map((s) => ({ name: s.stat.name, v: s.base_stat })),
      height: raw.height,
      weight: raw.weight,
    };
    cache.pokemon[n] = rec;
    persistSoon();
    return rec;
  });
}

/* ── 스프라이트 URL ─────────────────────────────── */
export function animatedSprite(id, shiny) {
  if (!id) return '';
  return `${SPRITE}/versions/generation-v/black-white/animated/${shiny ? 'shiny/' : ''}${id}.gif`;
}

/** 안드로이드 위젯의 움직이는 GIF용 — Showdown 스프라이트(해상도가 더 높다) */
export function showdownSprite(id, shiny) {
  if (!id) return '';
  return `${SPRITE}/other/showdown/${shiny ? 'shiny/' : ''}${id}.gif`;
}

export function artwork(id, shiny) {
  if (!id) return '';
  return `${SPRITE}/other/official-artwork/${shiny ? 'shiny/' : ''}${id}.png`;
}

export function plainSprite(id, shiny) {
  if (!id) return '';
  return `${SPRITE}/${shiny ? 'shiny/' : ''}${id}.png`;
}

export function spriteChain(id, shiny) {
  if (!id) return [];
  return [animatedSprite(id, shiny), artwork(id, shiny), plainSprite(id, shiny)];
}

/* ── 캐시 워밍업(포획률 가중치 정확도 향상) ─────── */
export async function warmSpeciesIndex(count = 6) {
  const missing = [];
  for (let id = 1; id <= MAX_DEX; id += 1) if (!cache.species[id]) missing.push(id);
  if (!missing.length) return 0;
  for (let i = missing.length - 1; i > 0; i -= 1) {
    const j = Math.floor(Math.random() * (i + 1));
    [missing[i], missing[j]] = [missing[j], missing[i]];
  }
  let done = 0;
  for (const id of missing.slice(0, count)) {
    try {
      await species(id);
      done += 1;
    } catch (e) {
      break;
    }
  }
  return done;
}

export function cacheStats() {
  return {
    species: Object.keys(cache.species).length,
    chains: Object.keys(cache.chains).length,
    pokemon: Object.keys(cache.pokemon).length,
  };
}

export function clearCache() {
  cache = { v: 1, species: {}, chains: {}, pokemon: {} };
  try { localStorage.removeItem(CACHE_KEY); } catch (e) { /* noop */ }
}
