// 포켓몬 등급(일반·고급·희귀·전설·환상) 판별 자체 점검(개발용): node test/rarity.test.mjs
import assert from 'node:assert';

const results = [];
function t(name, fn) {
  try { fn(); results.push(`✅ ${name}`); } catch (e) { results.push(`❌ ${name} — ${e.message}`); process.exitCode = 1; }
}
async function ta(name, fn) {
  try { await fn(); results.push(`✅ ${name}`); } catch (e) { results.push(`❌ ${name} — ${e.message}`); process.exitCode = 1; }
}

/* api.js 는 모듈을 읽을 때 localStorage 를 본다 → 브라우저 대신 최소 스텁을 깔아 둔다 */
const store = new Map();
globalThis.localStorage = {
  getItem: (k) => (store.has(k) ? store.get(k) : null),
  setItem: (k, v) => { store.set(k, String(v)); },
  removeItem: (k) => { store.delete(k); },
};
const CACHE_KEY = 'pokeroutine.data.v1';

/* 예전(v1.5.1) 캐시: 등급 필드가 없는 레코드 / 이미 등급 필드가 있는 레코드 */
store.set(CACHE_KEY, JSON.stringify({
  v: 1,
  species: {
    151: { id: 151, ko: '뮤', en: 'mew', cap: 45, chainId: 68, from: null, gen: 1, legendary: true, color: 'pink' },
    150: { id: 150, ko: '뮤츠', en: 'mewtwo', cap: 3, chainId: 67, from: null, gen: 1, legendary: true, color: 'purple',
      isLegendary: true, isMythical: false, captureRate: 3 },
  },
  chains: {},
  pokemon: {},
}));

let fetchCount = 0;
const fetchedIds = [];
globalThis.fetch = async (url) => {
  fetchCount += 1;
  fetchedIds.push(String(url));
  const id = Number(String(url).match(/(\d+)\/?$/)[1]);
  return {
    ok: true,
    json: async () => ({
      id,
      name: 'mew',
      names: [{ name: '뮤', language: { name: 'ko' } }],
      capture_rate: 45,
      evolution_chain: { url: 'https://pokeapi.co/api/v2/evolution-chain/68/' },
      evolves_from_species: null,
      generation: { url: 'https://pokeapi.co/api/v2/generation/1/' },
      is_legendary: false,
      is_mythical: true,
      color: { name: 'pink' },
    }),
  };
};

const api = await import('../js/api.js');

/* ── 기준표 ─────────────────────────────────────── */
t('등급 목록: 일반·고급·희귀·전설·환상 다섯 가지', () => {
  assert.deepEqual(api.RARITY.map((r) => r.key), ['common', 'uncommon', 'rare', 'legendary', 'mythical']);
  assert.deepEqual(api.RARITY.map((r) => r.label), ['일반', '고급', '희귀', '전설', '환상']);
});

t('환상(is_mythical)이 전설보다 먼저 — 둘 다면 환상', () => {
  assert.equal(api.getSpeciesRarity({ isLegendary: true, isMythical: true, captureRate: 3 }).key, 'mythical');
  assert.equal(api.getSpeciesRarity({ isLegendary: true, isMythical: false, captureRate: 3 }).key, 'legendary');
  assert.equal(api.getSpeciesRarity({ isLegendary: false, isMythical: true, captureRate: 45 }).key, 'mythical');
});

t('포획률 경계: 45 이하 희귀, 46~120 고급, 121 이상 일반', () => {
  const r = (cap) => api.getSpeciesRarity({ isLegendary: false, isMythical: false, captureRate: cap }).key;
  assert.equal(r(3), 'rare');
  assert.equal(r(45), 'rare');
  assert.equal(r(46), 'uncommon');
  assert.equal(r(120), 'uncommon');
  assert.equal(r(121), 'common');
  assert.equal(r(255), 'common');
});

t('등급 라벨도 함께 돌려준다', () => {
  assert.equal(api.getSpeciesRarity({ isLegendary: false, isMythical: false, captureRate: 255 }).label, '일반');
  assert.equal(api.getSpeciesRarity({ isLegendary: false, isMythical: false, captureRate: 100 }).label, '고급');
  assert.equal(api.getSpeciesRarity({ isLegendary: true, isMythical: false, captureRate: 3 }).label, '전설');
});

t('종 정보가 없으면 일반으로 본다(예전 레코드의 cap 폴백 포함)', () => {
  assert.equal(api.getSpeciesRarity(null).key, 'common');
  assert.equal(api.getSpeciesRarity(undefined).key, 'common');
  // 등급 필드 없이 cap 만 있는 아주 옛 레코드도 cap 으로 판별
  assert.equal(api.getSpeciesRarity({ cap: 30 }).key, 'rare');
  assert.equal(api.getSpeciesRarity({ cap: 100 }).key, 'uncommon');
  assert.equal(api.getSpeciesRarity({ cap: 200 }).key, 'common');
});

/* ── 캐시 호환 ──────────────────────────────────── */
await ta('등급 필드가 이미 있는 캐시는 PokéAPI 를 다시 부르지 않는다', async () => {
  const before = fetchCount;
  const sp = await api.species(150);
  assert.equal(fetchCount, before, '캐시 히트인데 네트워크를 불렀다');
  assert.equal(sp.ko, '뮤츠');
  assert.equal(api.getSpeciesRarity(sp).key, 'legendary');
});

await ta('등급 필드가 빠진 예전 캐시는 다시 조회해 채운다(isLegendary·isMythical·captureRate)', async () => {
  const before = fetchCount;
  const sp = await api.species(151);
  assert.equal(fetchCount, before + 1, '예전 캐시인데 재조회하지 않았다');
  assert.ok(fetchedIds.some((u) => u.includes('/pokemon-species/151')));
  assert.equal(sp.isLegendary, false);
  assert.equal(sp.isMythical, true);
  assert.equal(sp.captureRate, 45);
  assert.equal(api.getSpeciesRarity(sp).key, 'mythical');
  // 기존 필드(cap·legendary)는 그대로 남아 다른 코드가 계속 쓴다
  assert.equal(sp.cap, 45);
  assert.equal(sp.legendary, true);
});

await ta('한 번 보강한 레코드는 다음부터 캐시로 쓴다', async () => {
  const before = fetchCount;
  const sp = await api.species(151);
  assert.equal(fetchCount, before, '보강한 뒤에도 네트워크를 다시 불렀다');
  assert.equal(sp.isMythical, true);
});

/* ── 도감 필터(세대·보유·등급·검색) AND 조건 ───────────── */
const { dexMatches } = await import('../js/util.js');
const D = (o) => ({ speciesId: 39, dexNo: 39, name: '푸린', isShiny: false, stage: 2, stageCount: 3, ...o });

t('등급 필터: 전체는 모두 통과, 지정 등급만 통과한다', () => {
  assert.equal(dexMatches(D(), { rarity: 'all' }, 'uncommon'), true);
  assert.equal(dexMatches(D(), { rarity: 'uncommon' }, 'uncommon'), true);
  assert.equal(dexMatches(D(), { rarity: 'rare' }, 'uncommon'), false);
  /* 등급을 아직 모르면(null) 등급 필터에서는 빠진다 */
  assert.equal(dexMatches(D(), { rarity: 'uncommon' }, null), false);
  assert.equal(dexMatches(D(), { rarity: 'all' }, null), true);
});

t('등급 필터는 세대·보유·검색 필터와 AND로 함께 걸린다', () => {
  const m = (e, f, r) => dexMatches(e, f, r);
  /* 1세대 뮤(151) 전설·환상 */
  assert.equal(m(D({ speciesId: 151, dexNo: 151, name: '뮤' }), { gen: 1, rarity: 'mythical' }, 'mythical'), true);
  assert.equal(m(D({ speciesId: 151, dexNo: 151, name: '뮤' }), { gen: 2, rarity: 'mythical' }, 'mythical'), false);
  /* 이로치만 + 등급 */
  assert.equal(m(D({ isShiny: false }), { kind: 'shiny', rarity: 'uncommon' }, 'uncommon'), false);
  assert.equal(m(D({ isShiny: true }), { kind: 'shiny', rarity: 'uncommon' }, 'uncommon'), true);
  /* 검색(이름·번호) + 등급 */
  assert.equal(m(D(), { q: '푸린', rarity: 'uncommon' }, 'uncommon'), true);
  assert.equal(m(D(), { q: '0039', rarity: 'uncommon' }, 'uncommon'), true);
  assert.equal(m(D(), { q: '39', rarity: 'uncommon' }, 'uncommon'), true);
  assert.equal(m(D(), { q: '뮤', rarity: 'uncommon' }, 'uncommon'), false);
});

t('등급 필터 다섯 값이 모두 동작한다', () => {
  for (const key of ['common', 'uncommon', 'rare', 'legendary', 'mythical']) {
    assert.equal(dexMatches(D(), { rarity: key }, key), true, `${key} 불일치`);
  }
});

const failed = results.filter((r) => r.startsWith('❌'));
for (const line of results) console.log(line);
console.log(`\n${results.length - failed.length} / ${results.length} 통과`);
