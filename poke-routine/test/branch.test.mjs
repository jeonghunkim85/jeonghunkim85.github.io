// 포켓루틴 '도감 미보유 우선' 자체 점검(개발용): node test/branch.test.mjs
//  - 알에서 종 뽑기(pickRandomSpeciesId·pickEggSpeciesId): 도감에 없는 종 우선, 다 모으면 전체 fallback
//  - 분기 진화(resolveLine): 직접 미보유 진화형 + 하위에 미보유가 있는 분기 우선, 다 모으면 전체 fallback
import assert from 'node:assert';

const results = [];
function t(name, fn) {
  try { fn(); results.push(`✅ ${name}`); } catch (e) { results.push(`❌ ${name} — ${e.message}`); process.exitCode = 1; }
}
async function ta(name, fn) {
  try { await fn(); results.push(`✅ ${name}`); } catch (e) { results.push(`❌ ${name} — ${e.message}`); process.exitCode = 1; }
}

/* ── 브라우저 대신 localStorage·fetch 스텁 ───────── */
const store = new Map();
globalThis.localStorage = {
  getItem: (k) => (store.has(k) ? store.get(k) : null),
  setItem: (k, v) => { store.set(k, String(v)); },
  removeItem: (k) => { store.delete(k); },
};

const speciesRec = (id, ko, extra = {}) => ({
  id, ko, en: ko, cap: 120, chainId: 0, from: null, gen: 1,
  legendary: false, isLegendary: false, isMythical: false, captureRate: 120, color: 'red',
  ...extra,
});

/* 1~5번은 포획률 45(희귀 알 후보) — 알 등급 테스트용 */
store.set('pokeroutine.data.v1', JSON.stringify({
  v: 1,
  species: {
    1: speciesRec(1, '이상해씨', { cap: 45, captureRate: 45 }),
    2: speciesRec(2, '이상해풀', { cap: 45, captureRate: 45 }),
    3: speciesRec(3, '이상해꽃', { cap: 45, captureRate: 45 }),
    4: speciesRec(4, '파이리', { cap: 45, captureRate: 45 }),
    5: speciesRec(5, '리자드', { cap: 45, captureRate: 45 }),
  },
  chains: {},
  pokemon: {},
}));

/* 진화 체인(테스트용 합성 데이터) */
const CHAINS = {
  /* 이브이 — 8갈래 분기(2단계) */
  9001: {
    species: { name: 'eevee', url: 'https://pokeapi.co/api/v2/pokemon-species/133/' },
    evolves_to: [134, 135, 136, 196, 197, 470, 471, 700].map((id) => ({
      species: { name: `e${id}`, url: `https://pokeapi.co/api/v2/pokemon-species/${id}/` },
      evolution_details: [{ min_level: 25, trigger: { name: 'level-up' } }],
      evolves_to: [],
    })),
  },
  /* 3단계 분기 — 900 → (901 → 903, 904), (902 → 905) */
  9002: {
    species: { name: 'base', url: 'https://pokeapi.co/api/v2/pokemon-species/900/' },
    evolves_to: [
      {
        species: { name: 'c901', url: 'https://pokeapi.co/api/v2/pokemon-species/901/' },
        evolution_details: [{ min_level: 16, trigger: { name: 'level-up' } }],
        evolves_to: [
          {
            species: { name: 'c903', url: 'https://pokeapi.co/api/v2/pokemon-species/903/' },
            evolution_details: [{ min_level: 32, trigger: { name: 'level-up' } }],
            evolves_to: [],
          },
          {
            species: { name: 'c904', url: 'https://pokeapi.co/api/v2/pokemon-species/904/' },
            evolution_details: [{ item: { name: 'stone' }, trigger: { name: 'use-item' } }],
            evolves_to: [],
          },
        ],
      },
      {
        species: { name: 'c902', url: 'https://pokeapi.co/api/v2/pokemon-species/902/' },
        evolution_details: [{ min_level: 16, trigger: { name: 'level-up' } }],
        evolves_to: [
          {
            species: { name: 'c905', url: 'https://pokeapi.co/api/v2/pokemon-species/905/' },
            evolution_details: [{ min_level: 36, trigger: { name: 'level-up' } }],
            evolves_to: [],
          },
        ],
      },
    ],
  },
};

const CHAIN_OF = { 133: 9001, 900: 9002 };
for (const id of [134, 135, 136, 196, 197, 470, 471, 700]) CHAIN_OF[id] = 9001;
for (const id of [901, 902, 903, 904, 905]) CHAIN_OF[id] = 9002;

globalThis.fetch = async (url) => {
  const s = String(url);
  const mChain = s.match(/evolution-chain\/(\d+)\/?$/);
  if (mChain) {
    const id = Number(mChain[1]);
    const chain = CHAINS[id];
    if (!chain) return { ok: false, status: 404, json: async () => ({}) };
    return { ok: true, json: async () => ({ id, chain }) };
  }
  const mSp = s.match(/pokemon-species\/(\d+)\/?$/);
  if (mSp) {
    const id = Number(mSp[1]);
    if (!CHAIN_OF[id]) return { ok: false, status: 404, json: async () => ({}) };
    return {
      ok: true,
      json: async () => ({
        id,
        name: `sp${id}`,
        names: [{ name: `종${id}`, language: { name: 'ko' } }],
        capture_rate: 120,
        evolution_chain: { url: `https://pokeapi.co/api/v2/evolution-chain/${CHAIN_OF[id]}/` },
        evolves_from_species: null,
        generation: { url: 'https://pokeapi.co/api/v2/generation/1/' },
        is_legendary: false,
        is_mythical: false,
        color: { name: 'red' },
      }),
    };
  }
  return { ok: false, status: 404, json: async () => ({}) };
};

const api = await import('../js/api.js');
const game = await import('../js/game.js');

const EEVEE_TO = [134, 135, 136, 196, 197, 470, 471, 700];
const ALL_IDS = Array.from({ length: api.MAX_DEX }, (_, i) => i + 1);
const rngOf = (...values) => {
  let i = 0;
  return () => values[Math.min(i++, values.length - 1)];
};

/* ── 알 종 뽑기: 도감에 없는 종 우선 ─────────────── */

t('pickRandomSpeciesId: 도감에 없는 종만 뽑는다(일부 보유)', () => {
  /* 649종 중 25·150번만 빼고 전부 보유 → 남은 후보는 그 둘뿐 */
  const owned = new Set(ALL_IDS.filter((id) => id !== 25 && id !== 150));
  const picked = new Set();
  for (let i = 0; i < 40; i += 1) picked.add(api.pickRandomSpeciesId({ ownedIds: owned }));
  assert.deepEqual([...picked].sort((a, b) => a - b), [25, 150], `미보유 종만 나와야 하는데 ${[...picked]}`);
});

t('pickRandomSpeciesId: 도감을 다 모으면 전체에서 뽑는다(fallback)', () => {
  const owned = new Set(ALL_IDS);
  const picked = new Set();
  for (let i = 0; i < 40; i += 1) {
    const id = api.pickRandomSpeciesId({ ownedIds: owned });
    assert.ok(id >= 1 && id <= api.MAX_DEX, `뽑힌 번호가 범위를 벗어남: ${id}`);
    picked.add(id);
  }
  assert.ok(picked.size > 1, '전체 fallback 이면 여러 종이 나와야 한다');
});

t('pickRandomSpeciesId: 등급 조건에 미보유 종이 없으면 보유 종으로 fallback', () => {
  /* 포획률 45 이하(1~5번)는 모두 보유, 3번만 미보유 */
  const ownedAll = new Set([1, 2, 3, 4, 5]);
  assert.ok([1, 2, 3, 4, 5].includes(api.pickRandomSpeciesId({ maxCap: 45, ownedIds: ownedAll })),
    '미보유 후보가 없으면 등급 조건을 만족하는 보유 종에서 뽑아야 한다');
  const ownedWithout3 = new Set([1, 2, 4, 5]);
  for (let i = 0; i < 30; i += 1) {
    assert.equal(api.pickRandomSpeciesId({ maxCap: 45, ownedIds: ownedWithout3 }), 3, '미보유 3번만 나와야 한다');
  }
});

await ta('pickEggSpeciesId: 희귀 알에서 도감에 없는 종만 뽑는다', async () => {
  /* 포획률 45 이하 후보는 캐시의 1~5번뿐 — 5번만 미보유 */
  const owned = new Set([1, 2, 3, 4]);
  for (let i = 0; i < 20; i += 1) {
    const id = await api.pickEggSpeciesId('rare', { ownedIds: owned });
    assert.equal(id, 5, '미보유 후보는 5번뿐');
  }
});

await ta('pickEggSpeciesId: 미보유 종이 없으면 기존처럼 뽑는다(fallback)', async () => {
  const owned = new Set([1, 2, 3, 4, 5]);
  const picked = new Set();
  for (let i = 0; i < 20; i += 1) {
    const id = await api.pickEggSpeciesId('rare', { ownedIds: owned });
    assert.ok([1, 2, 3, 4, 5].includes(id), `등급 조건(포획률 45 이하) 종이어야 함: ${id}`);
    picked.add(id);
  }
  assert.ok(picked.size > 1, 'fallback 이면 여러 종이 나와야 한다');
});

/* ── 분기 진화: 도감에 없는 진화형 우선 ─────────── */

const ownedOf = (owned, ids) => new Set(owned.filter((id) => !ids.includes(id)));

await ta('resolveLine: 이브이 분기 — 일부 보유면 미보유 진화형만 고른다', async () => {
  const owned = new Set([134, 135, 136]); /* 3종 보유 */
  const fresh = EEVEE_TO.filter((id) => !owned.has(id));
  for (let i = 0; i < 30; i += 1) {
    const line = await api.resolveLine(133, { ownedIds: owned, shinyRate: 0 });
    assert.equal(line.baseId, 133);
    assert.equal(line.chainIds.length, 2);
    assert.ok(fresh.includes(line.chainIds[1]), `미보유 진화형이어야 함: ${line.chainIds[1]}`);
    assert.equal(line.names[1], `종${line.chainIds[1]}`);
  }
});

await ta('resolveLine: 이브이 8종을 다 모으면 전체에서 무작위로 고른다', async () => {
  const owned = new Set(EEVEE_TO);
  const picked = new Set();
  for (let i = 0; i < 30; i += 1) {
    const line = await api.resolveLine(133, { ownedIds: owned, shinyRate: 0 });
    assert.ok(EEVEE_TO.includes(line.chainIds[1]), `분기 안의 종이어야 함: ${line.chainIds[1]}`);
    picked.add(line.chainIds[1]);
  }
  assert.ok(picked.size > 1, 'fallback 이면 여러 분기가 나와야 한다');
  /* 결정적 rng 로도 확인 — 0 = 첫 분기, 0.99 = 마지막 분기 */
  const first = await api.resolveLine(133, { ownedIds: owned, shinyRate: 0, random: rngOf(0) });
  assert.equal(first.chainIds[1], EEVEE_TO[0]);
  const last = await api.resolveLine(133, { ownedIds: owned, shinyRate: 0, random: rngOf(0.99) });
  assert.equal(last.chainIds[1], EEVEE_TO[EEVEE_TO.length - 1]);
});

await ta('resolveLine: 3단계 분기 — 다음 단계는 보유여도 하위에 미보유가 있으면 그 분기를 고른다', async () => {
  /* 900(기본)·901·902·904·905 보유, 903 만 미보유 → 901 → 903 으로만 간다 */
  const owned = new Set([900, 901, 902, 904, 905]);
  for (let i = 0; i < 20; i += 1) {
    const line = await api.resolveLine(900, { ownedIds: owned, shinyRate: 0 });
    assert.deepEqual(line.chainIds, [900, 901, 903], `하위 미보유 분기를 골라야 함: ${line.chainIds}`);
    assert.deepEqual(line.names, ['종900', '종901', '종903']);
  }
});

await ta('resolveLine: 3단계 분기도 전부 보유면 전체에서 무작위로 고른다', async () => {
  const owned = new Set([900, 901, 902, 903, 904, 905]);
  const paths = new Set();
  for (let i = 0; i < 30; i += 1) {
    const line = await api.resolveLine(900, { ownedIds: owned, shinyRate: 0 });
    assert.equal(line.chainIds.length, 3);
    assert.equal(line.chainIds[0], 900);
    assert.ok([901, 902].includes(line.chainIds[1]));
    assert.ok([903, 904, 905].includes(line.chainIds[2]));
    paths.add(line.chainIds.join('-'));
  }
  assert.ok(paths.size > 1, 'fallback 이면 여러 경로가 나와야 한다');
});

await ta('resolveLine: ownedIds 가 없으면 예전처럼 전체 분기에서 무작위', async () => {
  const picked = new Set();
  for (let i = 0; i < 30; i += 1) {
    const line = await api.resolveLine(133, { shinyRate: 0 });
    picked.add(line.chainIds[1]);
  }
  assert.ok(picked.size > 1, '전체 분기가 나와야 한다');
  assert.ok([...picked].every((id) => EEVEE_TO.includes(id)));
});

/* ── game.ownedSpeciesIds ───────────────────────── */

t('ownedSpeciesIds: 도감 항목의 speciesId 만 모은다(이로치 중복 없음)', () => {
  const st = {
    pokemon: {
      pokedex: [
        { speciesId: 133, isShiny: false },
        { speciesId: 134, isShiny: true },
        { speciesId: 0 },
        { speciesId: '135' },
        { speciesId: null },
      ],
    },
  };
  assert.deepEqual([...game.ownedSpeciesIds(st)].sort((a, b) => a - b), [133, 134, 135]);
  assert.equal(game.ownedSpeciesIds(null).size, 0);
  assert.equal(game.ownedSpeciesIds({}).size, 0);
});

console.log(results.join('\n'));
console.log(results.every((r) => r.startsWith('✅')) ? '\nALL PASS' : '\nSOME FAILED');
