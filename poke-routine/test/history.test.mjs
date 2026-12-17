// 포켓루틴 활동 기록(history.js) 자체 점검(개발용): node test/history.test.mjs
import assert from 'node:assert';
import * as store from '../js/store.js';
import * as game from '../js/game.js';
import * as shop from '../js/shop.js';
import * as history from '../js/history.js';

const results = [];
function t(name, fn) {
  try { fn(); results.push(`✅ ${name}`); } catch (e) { results.push(`❌ ${name} — ${e.message}`); process.exitCode = 1; }
}

const LINE = { baseId: 158, chainIds: [158, 159, 160], names: ['리아코', '엘리게이', '장크로다일'], isShiny: false };

function freshState(day = '2026-12-17') {
  const st = store.createDefaultState();
  st.meta.activeDate = day;
  game.ensureTodayLog(st, day);
  st.pokemon.current = game.newEgg(st, { xpBaseDate: day, xpBaseDayValue: 0 });
  game.applyEggSpecies(st.pokemon.current, LINE);
  return st;
}

function markDone(st, n) {
  const log = st.dailyLogs[st.meta.activeDate];
  for (let i = 0; i < Math.min(n, log.items.length); i += 1) {
    log.items[i].status = 'done';
    log.items[i].completedAt = '07:00';
  }
}

/* ── 기본 스키마 ─────────────────────────────────── */
t('기본 세이브: history 는 빈 목록', () => {
  const st = store.createDefaultState();
  assert.deepEqual(st.history, []);
  const back = store.normalizeState(JSON.parse(JSON.stringify(store.buildExport(st))));
  assert.deepEqual(back.history, []);
});

t('history 필드가 없던 예전 세이브도 빈 목록으로 열린다', () => {
  const old = store.normalizeState({
    version: 1, routines: [], dailyLogs: {}, coins: 10,
    pokemon: { current: null, pokedex: [] }, meta: { activeDate: '2026-12-17' },
  });
  assert.deepEqual(old.history, []);
  assert.equal(old.coins, 10);
});

t('기록 필드는 내보내기·정규화를 거쳐도 그대로 남는다', () => {
  const st = freshState();
  st.coins = 500;
  shop.buyItem(st, 'candy', 2);
  const e = st.history[0];
  assert.equal(e.kind, 'item_get');
  assert.equal(e.name, '이상한 사탕');
  assert.equal(e.qty, 2);
  assert.equal(e.coins, -120);
  assert.equal(e.itemId, 'candy');
  assert.equal(e.date, '2026-12-17');
  assert.match(e.time, /^\d{2}:\d{2}$/);

  const payload = store.buildExport(st);
  assert.equal(payload.history.length, 1);
  const back = store.normalizeState(JSON.parse(JSON.stringify(payload)));
  assert.equal(back.history.length, 1);
  for (const k of ['id', 'at', 'date', 'time', 'kind', 'name', 'emoji', 'qty', 'coins', 'xp',
    'itemId', 'speciesId', 'stage', 'isNew', 'isShiny', 'source', 'note', 'pending', 'pokemonId']) {
    assert.ok(Object.prototype.hasOwnProperty.call(back.history[0], k), `필드 ${k} 없음`);
  }
  assert.equal(back.history[0].name, '이상한 사탕');
  assert.equal(back.history[0].coins, -120);
});

/* ── 아이템 기록 ─────────────────────────────────── */
t('상점 구매·되팔기·사용이 모두 기록된다', () => {
  const st = freshState();
  st.coins = 1000;
  shop.buyItem(st, 'candy', 2);
  shop.buyItem(st, 'charm', 1);
  assert.equal(st.history.length, 2);
  assert.equal(st.history[0].name, '빛나는 부적');
  assert.equal(st.history[0].coins, -400);

  shop.sellItem(st, 'candy', 1);
  assert.equal(st.history[0].kind, 'item_sell');
  assert.equal(st.history[0].qty, 1);
  assert.equal(st.history[0].coins, 60);

  shop.useCandy(st);
  assert.equal(st.history[0].kind, 'item_use');
  assert.equal(st.history[0].xp, 25);
  assert.equal(st.history[0].itemId, 'candy');

  shop.addBagItem(st, 'mint', 1);
  game.grantXp(st, 30);
  game.reconcileProgression(st);
  const mint = shop.useMint(st);
  assert.equal(st.history[0].kind, 'item_use');
  assert.equal(st.history[0].name, '성격 민트');
  assert.ok(st.history[0].note.includes(mint.to), st.history[0].note);

  shop.addBagItem(st, 'eggGreat', 1);
  shop.useEgg(st, 'eggGreat');
  assert.equal(st.history[0].name, '고급 알');
  assert.equal(st.history[0].kind, 'item_use');
});

t('하루 목표 100% 달성 보너스(사탕)·코인도 한 번만 기록된다', () => {
  const st = freshState();
  markDone(st, 5);
  const res = shop.reconcileCoins(st);
  assert.equal(res.candy, 1);
  const bonus = st.history.filter((e) => e.source === 'bonus');
  assert.equal(bonus.length, 1);
  assert.equal(bonus[0].kind, 'item_get');
  assert.equal(bonus[0].name, '이상한 사탕');
  assert.equal(bonus[0].coins, 30);
  shop.reconcileCoins(st);
  assert.equal(st.history.filter((e) => e.source === 'bonus').length, 1, '두 번 기록되면 안 됨');
});

/* ── 포켓몬 기록 ─────────────────────────────────── */
t('부화·진화·졸업이 차례로 기록되고 신규 등록 여부가 구분된다', () => {
  const st = freshState();
  markDone(st, 2); // 40 XP → 부화
  game.reconcileProgression(st);
  let mons = st.history.filter((e) => e.kind === 'pokemon');
  assert.equal(mons.length, 1);
  assert.equal(mons[0].name, '리아코');
  assert.equal(mons[0].stage, 1);
  assert.equal(mons[0].source, 'hatch');
  assert.equal(mons[0].isNew, true);
  assert.equal(mons[0].emoji, '🐣');

  markDone(st, 3); // 60 XP → 1차 진화
  game.reconcileProgression(st);
  mons = st.history.filter((e) => e.kind === 'pokemon');
  assert.equal(mons[0].name, '엘리게이');
  assert.equal(mons[0].stage, 2);
  assert.equal(mons[0].source, 'evolve');
  assert.equal(mons[0].isNew, true);

  markDone(st, 5); // 100 XP → 2차 진화 + 졸업
  game.reconcileProgression(st);
  mons = st.history.filter((e) => e.kind === 'pokemon');
  const names = mons.map((e) => e.name);
  assert.ok(names.includes('장크로다일'), names.join(','));
  const grad = mons.find((e) => e.source === 'graduate');
  assert.ok(grad, '졸업 기록 없음');
  assert.equal(grad.emoji, '🎓');
  assert.equal(grad.name, '장크로다일');
  assert.equal(st.pokemon.current.stage, 'egg', '졸업 뒤 새 알');
});

t('같은 종을 다시 키우면 도감 새 등록이 아니라 isNew=false 로 남는다', () => {
  const st = freshState();
  game.grantXp(st, 30);
  game.reconcileProgression(st);
  assert.equal(st.history[0].isNew, true);

  st.pokemon.current = game.newEgg(st, { xpBaseDate: st.meta.activeDate, xpBaseDayValue: 0 });
  game.applyEggSpecies(st.pokemon.current, LINE);
  game.grantXp(st, 30);
  game.reconcileProgression(st);
  assert.equal(st.history[0].isNew, false);
  assert.equal(st.history[0].name, '리아코');
});

t('소급 XP로 한 번에 올라가도 부화·진화·졸업이 모두 남는다', () => {
  const st = freshState();
  game.grantXp(st, 100);
  game.reconcileProgression(st);
  const mons = st.history.filter((e) => e.kind === 'pokemon');
  assert.ok(mons.some((e) => e.source === 'hatch'), '부화 없음');
  assert.ok(mons.some((e) => e.source === 'evolve'), '진화 없음');
  assert.ok(mons.some((e) => e.source === 'graduate'), '졸업 없음');
});

t('종을 모른 채 부화한 기록은 종이 정해질 때 이름이 채워진다', () => {
  const st = store.createDefaultState();
  st.meta.activeDate = '2026-12-17';
  game.ensureTodayLog(st, st.meta.activeDate);
  st.pokemon.current = game.newEgg(st, { xpBaseDate: st.meta.activeDate, xpBaseDayValue: 0 });
  game.grantXp(st, 30);
  game.reconcileProgression(st);
  let mon = st.history.find((e) => e.kind === 'pokemon');
  assert.ok(mon, '부화 기록 없음');
  assert.equal(mon.name, '알');
  assert.equal(mon.pending, true);

  game.applyEggSpecies(st.pokemon.current, LINE);
  const fixed = history.resolvePendingPokemon(st, st.pokemon.current);
  assert.equal(fixed, 1);
  mon = st.history.find((e) => e.kind === 'pokemon');
  assert.equal(mon.name, '리아코');
  assert.equal(mon.speciesId, 158);
  assert.equal(mon.pending, false);
});

/* ── 보존 기간 ─────────────────────────────────── */
t('정리: 7일이 지난 기록은 사라지고 최근 3일은 남는다', () => {
  const st = store.createDefaultState();
  st.meta.activeDate = '2026-12-17';
  const mk = (date, at, name) => ({
    id: `hi_${date}_${at}`, at, date, time: at.slice(11, 16), kind: 'item_get',
    name, emoji: '🍬', qty: 1, coins: -60, itemId: 'candy', source: 'shop', note: '상점에서 구매',
  });
  st.history = [
    mk('2026-12-17', '2026-12-17T10:00:00.000Z', '오늘'),
    mk('2026-12-16', '2026-12-16T10:00:00.000Z', '어제'),
    mk('2026-12-15', '2026-12-15T10:00:00.000Z', '그제'),
    mk('2026-12-11', '2026-12-11T10:00:00.000Z', '7일째'),
    mk('2026-12-10', '2026-12-10T10:00:00.000Z', '8일 전'),
    mk('2026-12-01', '2026-12-01T10:00:00.000Z', '훨씬 전'),
  ];
  const removed = history.pruneHistory(st);
  assert.equal(removed, 2);
  assert.deepEqual(st.history.map((e) => e.name), ['오늘', '어제', '그제', '7일째']);
});

t('정리: 상한(200)을 넘겨도 최근 3일 기록은 절대 잘리지 않는다', () => {
  const st = store.createDefaultState();
  st.meta.activeDate = '2026-12-17';
  const list = [];
  /* 최근 3일에 250건 — 상한(200)보다 많다 */
  const days = ['2026-12-17', '2026-12-16', '2026-12-15'];
  for (const d of days) {
    for (let i = 0; i < 84; i += 1) {
      const hh = String(i % 24).padStart(2, '0');
      list.push({
        id: `hi_${d}_${i}`, at: `${d}T${hh}:00:00.000Z`, date: d, time: `${hh}:00`,
        kind: 'item_get', name: `${d}-${i}`, emoji: '🍬', qty: 1, coins: -60, itemId: 'candy', source: 'shop', note: '',
      });
    }
  }
  list.sort((a, b) => (a.at < b.at ? 1 : -1));
  st.history = list;
  assert.equal(st.history.length, 252);
  history.pruneHistory(st);
  const recent = st.history.filter((e) => e.date >= '2026-12-15');
  assert.equal(recent.length, 252, '최근 3일 기록은 하나도 빠지면 안 됨(상한보다 우선)');
  assert.equal(st.history.length, 252);
});

t('정리: 오래된 무리가 상한을 넘으면 최근 3일은 두고 오래된 것부터 덜어 낸다', () => {
  const st = store.createDefaultState();
  st.meta.activeDate = '2026-12-17';
  const list = [];
  /* 최근 3일 30건 + 4~7일 전 250건 = 280건 */
  for (const d of ['2026-12-17', '2026-12-16', '2026-12-15']) {
    for (let i = 0; i < 10; i += 1) {
      list.push({ id: `r_${d}_${i}`, at: `${d}T12:${String(i).padStart(2, '0')}:00.000Z`, date: d, time: '12:00', kind: 'item_get', name: `new-${d}-${i}`, emoji: '🍬', qty: 1, coins: 0, source: 'shop', note: '' });
    }
  }
  for (const d of ['2026-12-14', '2026-12-13', '2026-12-12', '2026-12-11']) {
    for (let i = 0; i < 63; i += 1) {
      list.push({ id: `o_${d}_${i}`, at: `${d}T10:${String(i).padStart(2, '0')}:00.000Z`, date: d, time: '10:00', kind: 'item_get', name: `old-${d}-${i}`, emoji: '🍬', qty: 1, coins: 0, source: 'shop', note: '' });
    }
  }
  list.sort((a, b) => (a.at < b.at ? 1 : -1));
  st.history = list;
  history.pruneHistory(st);
  assert.equal(st.history.length, history.HISTORY_MAX);
  assert.equal(st.history.filter((e) => e.date >= '2026-12-15').length, 30, '최근 3일 30건은 그대로');
  /* 남은 오래된 것은 더 최근(12-14) 쪽부터다 */
  const keptOld = st.history.filter((e) => e.date < '2026-12-15');
  assert.equal(keptOld.length, history.HISTORY_MAX - 30);
  assert.ok(keptOld[0].date >= keptOld[keptOld.length - 1].date);
  assert.ok(keptOld.some((e) => e.date === '2026-12-14'));
});

/* ── 날짜 묶음·표시 ─────────────────────────────── */
t('날짜 묶음: 오늘·어제·그제 라벨과 최신 날짜 우선 정렬', () => {
  const st = store.createDefaultState();
  st.meta.activeDate = '2026-12-17';
  st.history = [
    { id: 'a', at: '2026-12-17T10:00:00.000Z', date: '2026-12-17', time: '19:00', kind: 'item_get', name: '오늘 것', emoji: '🍬', qty: 1 },
    { id: 'b', at: '2026-12-16T10:00:00.000Z', date: '2026-12-16', time: '20:00', kind: 'pokemon', name: '어제 것', emoji: '🐣', qty: 1 },
    { id: 'c', at: '2026-12-15T10:00:00.000Z', date: '2026-12-15', time: '21:00', kind: 'item_sell', name: '그제 것', emoji: '🍬', qty: 1 },
    { id: 'd', at: '2026-12-13T10:00:00.000Z', date: '2026-12-13', time: '09:30', kind: 'item_use', name: '나흘 전', emoji: '🌿', qty: 1 },
  ];
  const groups = history.groupByDate(history.recentHistory(st), '2026-12-17');
  assert.deepEqual(groups.map((g) => g.label), ['오늘', '어제', '그제', '12월 13일 (일)']);
  assert.deepEqual(groups.map((g) => g.entries.length), [1, 1, 1, 1]);
  assert.equal(groups[0].entries[0].name, '오늘 것');
});

t('한 줄 설명: 수량·코인·XP·새 등록을 붙여 쓴다', () => {
  const bought = history.entrySummary({
    kind: 'item_get', qty: 2, note: '상점에서 구매', coins: -120, xp: 0, isNew: false,
  });
  assert.equal(bought, '×2 · 상점에서 구매 · −120 🪙');

  const sold = history.entrySummary({ kind: 'item_sell', qty: 1, note: '되팔기', coins: 60 });
  assert.equal(sold, '되팔기 · +60 🪙');

  const candy = history.entrySummary({ kind: 'item_use', qty: 1, note: '지금 포켓몬에게 XP', xp: 25 });
  assert.equal(candy, '지금 포켓몬에게 XP · +25 XP');

  const mon = history.entrySummary({ kind: 'pokemon', qty: 1, isNew: true, note: '고급 알에서 부화' });
  assert.equal(mon, '도감 새 등록 · 고급 알에서 부화');

  const shiny = history.entrySummary({ kind: 'pokemon', qty: 1, isNew: false, isShiny: true, note: '1차 진화' });
  assert.equal(shiny, '이로치 · 1차 진화');
});

/* ── 결과 ───────────────────────────────────────── */
for (const line of results) console.log(line);
const failed = results.filter((r) => r.startsWith('❌')).length;
console.log(`\n${results.length - failed} / ${results.length} 통과`);
