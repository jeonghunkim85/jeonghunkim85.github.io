// 포켓루틴 이로치 천장(Pity) 자체 점검(개발용): node test/pity.test.mjs
//  - 상태 필드 shinyPity: 기본 0, 구버전 세이브 0, 음수·소수 정규화, 내보내기/불러오기 왕복
//  - 확률 곡선: 부적 보유(12.5% → 22.5/32.5/42.5% → 12회차 100%) · 미보유(3.125% → 25회차부터 +4%p → 40회차 100%)
//  - 갱신: 알이 실제로 적용되는 순간에만 1회(+1 또는 0 리셋), 중복 적용·네트워크 재시도로 두 번 세지 않음
//  - 부적 구매·되팔기: shinyPity 는 그대로, 곡선만 바뀜(미보유로 쌓고 사면 다음 알 확정)
//  - 확률 1 이면 api.resolveLine 이 항상 이로치
import assert from 'node:assert';

const results = [];
function t(name, fn) {
  try { fn(); results.push(`✅ ${name}`); } catch (e) { results.push(`❌ ${name} — ${e.message}`); process.exitCode = 1; }
}
async function ta(name, fn) {
  try { await fn(); results.push(`✅ ${name}`); } catch (e) { results.push(`❌ ${name} — ${e.message}`); process.exitCode = 1; }
}

const near = (actual, expected, eps = 1e-9) => {
  assert.ok(Math.abs(actual - expected) <= eps, `expected ${expected} ± ${eps}, got ${actual}`);
};

/* ── 브라우저 대신 localStorage·fetch 스텁(api.js 는 import 시 캐시를 읽는다) ── */
const local = new Map();
globalThis.localStorage = {
  getItem: (k) => (local.has(k) ? local.get(k) : null),
  setItem: (k, v) => { local.set(k, String(v)); },
  removeItem: (k) => { local.delete(k); },
};

/* 4 → 5 → 6 파이리 계열 하나만 있는 합성 진화 체인 */
const speciesRec = (id, ko) => ({
  id, ko, en: `sp${id}`, cap: 45, chainId: 7001, from: id === 4 ? null : id - 1, gen: 1,
  legendary: false, isLegendary: false, isMythical: false, captureRate: 45, color: 'red',
});
local.set('pokeroutine.data.v1', JSON.stringify({
  v: 1,
  species: { 4: speciesRec(4, '파이리'), 5: speciesRec(5, '리자드'), 6: speciesRec(6, '리자몽') },
  chains: {},
  pokemon: {},
}));

globalThis.fetch = async (url) => {
  const s = String(url);
  if (/evolution-chain\/7001\/?$/.test(s)) {
    return {
      ok: true,
      json: async () => ({
        id: 7001,
        chain: {
          species: { name: 'charmander', url: 'https://pokeapi.co/api/v2/pokemon-species/4/' },
          evolution_details: [],
          evolves_to: [{
            species: { name: 'charmeleon', url: 'https://pokeapi.co/api/v2/pokemon-species/5/' },
            evolution_details: [{ min_level: 16, trigger: { name: 'level-up' } }],
            evolves_to: [{
              species: { name: 'charizard', url: 'https://pokeapi.co/api/v2/pokemon-species/6/' },
              evolution_details: [{ min_level: 36, trigger: { name: 'level-up' } }],
              evolves_to: [],
            }],
          }],
        },
      }),
    };
  }
  const m = s.match(/pokemon-species\/(\d+)\/?$/);
  if (m && [4, 5, 6].includes(Number(m[1]))) {
    const id = Number(m[1]);
    return {
      ok: true,
      json: async () => ({
        id,
        name: `sp${id}`,
        names: [{ name: `종${id}`, language: { name: 'ko' } }],
        capture_rate: 45,
        evolution_chain: { url: 'https://pokeapi.co/api/v2/evolution-chain/7001/' },
        evolves_from_species: id === 4 ? null : { url: `https://pokeapi.co/api/v2/pokemon-species/${id - 1}/` },
        generation: { url: 'https://pokeapi.co/api/v2/generation/1/' },
        is_legendary: false,
        is_mythical: false,
        color: { name: 'red' },
      }),
    };
  }
  return { ok: false, status: 404, json: async () => ({}) };
};

const store = await import('../js/store.js');
const game = await import('../js/game.js');
const shop = await import('../js/shop.js');
const api = await import('../js/api.js');

const LINE_NORMAL = { baseId: 4, chainIds: [4, 5, 6], names: ['파이리', '리자드', '리자몽'], isShiny: false };
const LINE_SHINY = { ...LINE_NORMAL, isShiny: true };
const freshState = () => {
  const st = store.createDefaultState();
  st.meta.activeDate = '2026-12-22';
  game.ensureTodayLog(st, st.meta.activeDate);
  return st;
};
const openEgg = (st) => {
  st.pokemon.current = game.newEgg(st, { xpBaseDate: st.meta.activeDate, xpBaseDayValue: 0 });
  return st.pokemon.current;
};

/* ── 상태 필드와 정규화 ─────────────────────────── */

t('기본 상태: shinyPity 는 0 에서 시작한다', () => {
  const st = store.createDefaultState();
  assert.equal(st.shinyPity, 0);
  assert.equal(st.shinyCharm, false);
});

t('구버전 세이브: shinyPity 가 없으면 0 으로 열린다', () => {
  const old = store.normalizeState({ version: 1, settings: {}, routines: [] });
  assert.equal(old.shinyPity, 0);
  const noDex = store.normalizeState({ version: 2, shinyCharm: true });
  assert.equal(noDex.shinyPity, 0);
});

t('정규화: 음수·소수·문자열·잘못된 값을 Math.max(0, Math.floor(Number(v) || 0)) 로 정리한다', () => {
  const norm = (v) => store.normalizeState({ version: 2, shinyPity: v }).shinyPity;
  assert.equal(norm(-5), 0);
  assert.equal(norm(-0.4), 0);
  assert.equal(norm(3.9), 3);
  assert.equal(norm('4'), 4);
  assert.equal(norm('7.8'), 7);
  assert.equal(norm('abc'), 0);
  assert.equal(norm(null), 0);
  assert.equal(norm(undefined), 0);
  assert.equal(norm(NaN), 0);
});

t('내보내기/불러오기: shinyPity 가 그대로 왕복한다', () => {
  const st = freshState();
  st.shinyPity = 7;
  const payload = store.buildExport(st);
  assert.equal(payload.shinyPity, 7);
  const back = store.normalizeState(JSON.parse(JSON.stringify(payload)));
  assert.equal(back.shinyPity, 7);
  const v = store.validateSave(JSON.parse(JSON.stringify(payload)));
  assert.equal(v.ok, true);
  assert.equal(v.normalized.shinyPity, 7);
});

/* ── 확률 곡선 ─────────────────────────────────── */

t('부적 보유: 1~8회 12.5% · 9회 22.5% · 10회 32.5% · 11회 42.5% · 12회(하드 천장) 100%', () => {
  const st = freshState();
  st.shinyCharm = true;
  for (let pity = 0; pity <= 7; pity += 1) {
    st.shinyPity = pity;
    near(game.shinyRateOf(st), 0.125, 1e-9);
  }
  st.shinyPity = 8; near(game.shinyRateOf(st), 0.225, 1e-9);
  st.shinyPity = 9; near(game.shinyRateOf(st), 0.325, 1e-9);
  st.shinyPity = 10; near(game.shinyRateOf(st), 0.425, 1e-9);
  st.shinyPity = 11; assert.equal(game.shinyRateOf(st), 1);
  st.shinyPity = 12; assert.equal(game.shinyRateOf(st), 1);
  st.shinyPity = 25; assert.equal(game.shinyRateOf(st), 1);
});

t('부적 미보유: 1~24회 3.125% · 25회(24번째 이후)부터 +4%p · 40회(하드 천장) 100%', () => {
  const st = freshState();
  for (let pity = 0; pity <= 23; pity += 1) {
    st.shinyPity = pity;
    near(game.shinyRateOf(st), 1 / 32, 1e-12);
  }
  st.shinyPity = 24; near(game.shinyRateOf(st), 0.03125 + 0.04, 1e-9);
  st.shinyPity = 25; near(game.shinyRateOf(st), 0.03125 + 0.08, 1e-9);
  st.shinyPity = 30; near(game.shinyRateOf(st), 0.03125 + 0.04 * 7, 1e-9);
  st.shinyPity = 38; near(game.shinyRateOf(st), 0.63125, 1e-9);
  st.shinyPity = 39; assert.equal(game.shinyRateOf(st), 1);
  st.shinyPity = 40; assert.equal(game.shinyRateOf(st), 1);
});

t('shinyPityInfo: UI 가 쓰는 같은 상수·계산(부적 보유/미보유, 소프트 구간, 확정)', () => {
  const st = freshState();
  st.shinyPity = 3;
  let info = game.shinyPityInfo(st);
  assert.equal(info.hasCharm, false);
  assert.equal(info.cap, 40);
  assert.equal(info.progress, 3);
  assert.equal(info.roll, 4);
  assert.equal(info.guaranteed, false);
  assert.equal(info.soft, false);
  near(info.rate, 1 / 32, 1e-12);

  st.shinyPity = 24;
  info = game.shinyPityInfo(st);
  assert.equal(info.soft, true);
  near(info.rate, 0.07125, 1e-9);

  st.shinyCharm = true;
  st.shinyPity = 3;
  info = game.shinyPityInfo(st);
  assert.equal(info.hasCharm, true);
  assert.equal(info.cap, 12);
  assert.equal(info.progress, 3);

  st.shinyPity = 8;
  info = game.shinyPityInfo(st);
  assert.equal(info.soft, true);
  assert.equal(info.guaranteed, false);
  near(info.rate, 0.225, 1e-9);

  st.shinyPity = 11;
  info = game.shinyPityInfo(st);
  assert.equal(info.guaranteed, true);
  assert.equal(info.soft, false);
  assert.equal(info.rate, 1);

  /* 부적을 뒤늦게 사서 pity 가 천장을 넘긴 경우: 다음 알은 확정, 표시 진행도는 천장 직전(11/12)으로 자른다 */
  st.shinyPity = 20;
  info = game.shinyPityInfo(st);
  assert.equal(info.guaranteed, true);
  assert.equal(info.progress, 11);
  assert.equal(info.cap, 12);
});

/* ── 상점 UI 한 줄 ─────────────────────────────── */

t('상점 천장 한 줄: 미보유 "천장 n / 40 · 다음 알 3.1%"', () => {
  const st = freshState();
  st.shinyPity = 3;
  assert.equal(shop.shinyPityLine(st), '천장 3 / 40 · 다음 알 3.1%');
  st.shinyPity = 0;
  assert.equal(shop.shinyPityLine(st), '천장 0 / 40 · 다음 알 3.1%');
  st.shinyPity = 38;
  assert.equal(shop.shinyPityLine(st), '천장 38 / 40 · 다음 알 63.1%');
  st.shinyPity = 39;
  assert.equal(shop.shinyPityLine(st), '천장 39 / 40 · 다음 알 100% 확정!');
});

t('상점 천장 한 줄: 부적 보유 "보유 중 · 천장 n / 12 · 다음 알 12.5%" 와 소프트·확정 문구', () => {
  const st = freshState();
  st.shinyCharm = true;
  st.shinyPity = 3;
  assert.equal(shop.shinyPityLine(st), '보유 중 · 천장 3 / 12 · 다음 알 12.5%');
  st.shinyPity = 8;
  assert.equal(shop.shinyPityLine(st), '보유 중 · 천장 8 / 12 · 다음 알 22.5%');
  st.shinyPity = 10;
  assert.equal(shop.shinyPityLine(st), '보유 중 · 천장 10 / 12 · 다음 알 42.5%');
  st.shinyPity = 11;
  assert.equal(shop.shinyPityLine(st), '보유 중 · 천장 11 / 12 · 다음 알 100% 확정!');
});

/* ── 갱신 시점: 적용 순간 1회 ───────────────────── */

t('일반 알을 적용하면 shinyPity 가 +1, 이로치면 0 으로 리셋된다', () => {
  const st = freshState();
  assert.equal(st.shinyPity, 0);
  const egg = openEgg(st);
  game.applyEggSpecies(egg, LINE_NORMAL, st);
  assert.equal(st.shinyPity, 1);
  game.applyEggSpecies(openEgg(st), LINE_NORMAL, st);
  assert.equal(st.shinyPity, 2);
  game.applyEggSpecies(openEgg(st), LINE_SHINY, st);
  assert.equal(st.shinyPity, 0);
  game.applyEggSpecies(openEgg(st), LINE_NORMAL, st);
  assert.equal(st.shinyPity, 1);
});

t('중복 적용·연속 호출: 이미 종이 정해진 개체에 다시 적용해도 두 번 세지 않는다', () => {
  const st = freshState();
  const egg = openEgg(st);
  game.applyEggSpecies(egg, LINE_NORMAL, st);
  assert.equal(st.shinyPity, 1);
  /* 같은 개체에 다시 적용(재시도 등) — speciesId 가 이미 있어 카운트하지 않는다 */
  game.applyEggSpecies(egg, LINE_NORMAL, st);
  game.applyEggSpecies(egg, LINE_SHINY, st);
  assert.equal(st.shinyPity, 1, '이미 적용된 개체에 다시 불러도 pity 가 바뀌면 안 된다');
  assert.equal(egg.isShiny, true, '개체 값 자체는 갱신 규칙대로');
  /* 새 알은 다시 센다 */
  game.applyEggSpecies(openEgg(st), LINE_NORMAL, st);
  assert.equal(st.shinyPity, 2);
});

t('네트워크 실패 후 재시도: 적용 전에는 알 종이 비어 있어 pity 가 그대로, 성공 때 한 번만 오른다', () => {
  const st = freshState();
  const egg = openEgg(st);
  /* 실패한 시도 — ensureEgg 의 catch 경로에서는 applyEggSpecies 를 부르지 않는다 */
  assert.equal(egg.speciesId, null);
  assert.equal(st.shinyPity, 0);
  /* 재시도 성공 — 가드(target && !target.speciesId) 안에서 한 번만 적용 */
  if (egg && !egg.speciesId) game.applyEggSpecies(egg, LINE_NORMAL, st);
  assert.equal(st.shinyPity, 1);
  assert.equal(egg.speciesId, 4);
  /* 두 번째 ensureEgg 호출은 cur.speciesId 가 있어 조기 반환 — 다시 세지 않는다 */
  if (egg && !egg.speciesId) game.applyEggSpecies(egg, LINE_NORMAL, st);
  assert.equal(st.shinyPity, 1);
});

t('state 를 넘기지 않는 기존 호출(applyEggSpecies(p, line))은 천장 카운터를 건드리지 않는다', () => {
  const st = freshState();
  st.shinyPity = 4;
  const egg = openEgg(st);
  game.applyEggSpecies(egg, LINE_NORMAL);
  assert.equal(st.shinyPity, 4);
  assert.equal(egg.speciesId, 4);
  assert.equal(game.recordShinyOutcome(st, true), 0);
  assert.equal(game.recordShinyOutcome(st, false), 1);
});

/* ── 부적 구매·되팔기 엣지 케이스 ───────────────── */

t('부적 구매·되팔기: shinyPity 는 유지되고 곡선만 바뀐다', () => {
  const st = freshState();
  st.coins = 1000;
  st.shinyPity = 5;
  near(game.shinyRateOf(st), 1 / 32, 1e-12);
  const bought = shop.buyItem(st, 'charm');
  assert.equal(bought.ok, true);
  assert.equal(st.coins, 600);
  assert.equal(st.shinyCharm, true);
  assert.equal(st.shinyPity, 5, '구매는 천장 카운터를 건드리지 않는다');
  near(game.shinyRateOf(st), 0.125, 1e-9);

  const again = shop.buyItem(st, 'charm');
  assert.equal(again.ok, false);
  assert.equal(again.reason, 'owned');
  assert.equal(st.shinyPity, 5);

  const sold = shop.sellItem(st, 'charm');
  assert.equal(sold.ok, true);
  assert.equal(sold.refund, 400);
  assert.equal(st.shinyCharm, false);
  assert.equal(st.coins, 1000);
  assert.equal(st.shinyPity, 5, '되팔기도 천장 카운터를 건드리지 않는다');
  near(game.shinyRateOf(st), 1 / 32, 1e-12);
  assert.equal(shop.sellItem(st, 'charm').reason, 'empty');
});

t('부적 미보유로 천장을 넘겨 쌓은 뒤 부적을 사면 다음 알이 확정 이로치다', () => {
  const st = freshState();
  st.coins = 400;
  st.shinyPity = 20;
  near(game.shinyRateOf(st), 1 / 32, 1e-12);
  assert.equal(shop.shinyPityLine(st), '천장 20 / 40 · 다음 알 3.1%');
  const bought = shop.buyItem(st, 'charm');
  assert.equal(bought.ok, true);
  assert.equal(st.shinyPity, 20);
  assert.equal(game.shinyRateOf(st), 1, '부적 곡선에서는 12회차 이상 — 100% 확정');
  assert.equal(shop.shinyPityLine(st), '보유 중 · 천장 11 / 12 · 다음 알 100% 확정!');
  /* 확정 알을 적용하면 이로치로 0 리셋 */
  const egg = openEgg(st);
  game.applyEggSpecies(egg, LINE_SHINY, st);
  assert.equal(st.shinyPity, 0);
  near(game.shinyRateOf(st), 0.125, 1e-9);
});

t('부적을 되팔면 쌓여 있던 천장이 미보유 곡선으로 돌아간다', () => {
  const st = freshState();
  st.shinyCharm = true;
  st.shinyPity = 10; /* 보유: 11회차 42.5% */
  near(game.shinyRateOf(st), 0.425, 1e-9);
  shop.sellItem(st, 'charm');
  assert.equal(st.shinyPity, 10);
  near(game.shinyRateOf(st), 1 / 32, 1e-12); /* 미보유: 11회차 — 아직 소프트 구간 전 */
  assert.equal(shop.shinyPityLine(st), '천장 10 / 40 · 다음 알 3.1%');
});

/* ── 확률 1 = 확정 이로치 ───────────────────────── */

await ta('확률이 1 이면 resolveLine 이 RNG 값과 무관하게 항상 이로치를 뽑는다', async () => {
  const st = freshState();
  st.shinyCharm = true;
  st.shinyPity = 11;
  assert.equal(game.shinyRateOf(st), 1);
  const line = await api.resolveLine(4, { shinyRate: game.shinyRateOf(st), random: () => 0.999999999 });
  assert.equal(line.isShiny, true);
  assert.equal(line.baseId, 4);
  assert.deepEqual(line.chainIds, [4, 5, 6]);
});

await ta('확률이 1 미만이면 rng() < rate 로만 이로치가 나온다(부적 기본 12.5%)', async () => {
  const st = freshState();
  st.shinyCharm = true;
  st.shinyPity = 0;
  const rate = game.shinyRateOf(st);
  assert.equal(rate, 0.125);
  const hit = await api.resolveLine(4, { shinyRate: rate, random: () => 0.124999 });
  assert.equal(hit.isShiny, true);
  const miss = await api.resolveLine(4, { shinyRate: rate, random: () => 0.125 });
  assert.equal(miss.isShiny, false);
});

/* ── Drive 동기화 본문 ─────────────────────────── */

t('Drive 동기화/내보내기 JSON 본문에 shinyPity 가 함께 담긴다', () => {
  const st = freshState();
  st.shinyPity = 5;
  st.shinyCharm = true;
  const json = JSON.stringify(store.buildExport(st));
  assert.ok(json.includes('"shinyPity":5'));
  const back = store.normalizeState(JSON.parse(json));
  assert.equal(back.shinyPity, 5);
  assert.equal(back.shinyCharm, true);
});

console.log(results.join('\n'));
console.log(results.every((r) => r.startsWith('✅')) ? '\nALL PASS' : '\nSOME FAILED');
