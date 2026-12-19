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

t('정리: 상한을 넘겨도 최근 3일 기록은 절대 잘리지 않는다', () => {
  const st = store.createDefaultState();
  st.meta.activeDate = '2026-12-17';
  const list = [];
  /* 최근 3일에 HISTORY_MAX 보다 많은 건 — 상한보다 최근 3일이 우선 */
  const days = ['2026-12-17', '2026-12-16', '2026-12-15'];
  const perDay = Math.ceil(history.HISTORY_MAX / days.length) + 40;
  for (const d of days) {
    for (let i = 0; i < perDay; i += 1) {
      const hh = String(Math.floor(i / 60)).padStart(2, '0');
      const mm = String(i % 60).padStart(2, '0');
      list.push({
        id: `hi_${d}_${i}`, at: `${d}T${hh}:${mm}:00.000Z`, date: d, time: `${hh}:${mm}`,
        kind: 'item_get', name: `${d}-${i}`, emoji: '🍬', qty: 1, coins: -60, itemId: 'candy', source: 'shop', note: '',
      });
    }
  }
  list.sort((a, b) => (a.at < b.at ? 1 : -1));
  st.history = list;
  const total = days.length * perDay;
  assert.ok(total > history.HISTORY_MAX, '상한보다 많아야 한다');
  assert.equal(st.history.length, total);
  history.pruneHistory(st);
  const recent = st.history.filter((e) => e.date >= '2026-12-15');
  assert.equal(recent.length, total, '최근 3일 기록은 하나도 빠지면 안 됨(상한보다 우선)');
  assert.equal(st.history.length, total);
});

t('정리: 오래된 무리가 상한을 넘으면 최근 3일은 두고 오래된 것부터 덜어 낸다', () => {
  const st = store.createDefaultState();
  st.meta.activeDate = '2026-12-17';
  const list = [];
  /* 최근 3일 30건 + 4~7일 전 오래된 기록(상한을 넘길 만큼) */
  for (const d of ['2026-12-17', '2026-12-16', '2026-12-15']) {
    for (let i = 0; i < 10; i += 1) {
      list.push({ id: `r_${d}_${i}`, at: `${d}T12:${String(i).padStart(2, '0')}:00.000Z`, date: d, time: '12:00', kind: 'item_get', name: `new-${d}-${i}`, emoji: '🍬', qty: 1, coins: 0, source: 'shop', note: '' });
    }
  }
  const olderDays = ['2026-12-14', '2026-12-13', '2026-12-12', '2026-12-11'];
  const perDay = Math.ceil((history.HISTORY_MAX - 30) / olderDays.length) + 20;
  for (const d of olderDays) {
    for (let i = 0; i < perDay; i += 1) {
      const hh = String(8 + Math.floor(i / 60)).padStart(2, '0');
      const mm = String(i % 60).padStart(2, '0');
      list.push({ id: `o_${d}_${i}`, at: `${d}T${hh}:${mm}:00.000Z`, date: d, time: `${hh}:${mm}`, kind: 'item_get', name: `old-${d}-${i}`, emoji: '🍬', qty: 1, coins: 0, source: 'shop', note: '' });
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

/* ── 코인·XP 이력(v1.6.2) ─────────────────────── */
t('루틴 체크: 코인·XP가 한 줄(+20 XP · +20 🪙)로 남고 코인도 함께 늘어난다', () => {
  const st = freshState();
  const log = st.dailyLogs[st.meta.activeDate];
  const item = log.items[1]; // 마감 없음(23:59) → 지각 아님
  const before = st.coins;
  const it = game.toggleItem(st, item.id);
  assert.equal(it.status, 'done');
  const e = st.history[0];
  assert.equal(e.kind, 'coin_xp');
  assert.equal(e.name, item.title);
  assert.equal(e.xp, 20);
  assert.equal(e.coins, 20);
  assert.equal(e.source, 'check');
  assert.equal(e.note, '루틴 완료');
  assert.equal(history.entrySummary(e), '루틴 완료 · +20 XP · +20 🪙');
  assert.equal(st.coins, before + 20, '체크하는 순간 1 XP = 1 코인이 함께 쌓인다');
  assert.equal(history.coinText(e.coins), '+20 🪙');
  assert.equal(history.xpText(e.xp), '+20 XP');
  // 바로 이어서 도는 reconcileCoins 는 같은 몫을 또 주지 않는다(중복 기록 없음)
  const rec = shop.reconcileCoins(st);
  assert.equal(rec.gained, 0);
  assert.equal(st.history.filter((x) => x.kind === 'coin_xp').length, 1);
});

t('지각 체크는 70% XP와 같은 코인으로 "지각 완료" 로 남는다', () => {
  const st = freshState();
  const log = st.dailyLogs[st.meta.activeDate];
  log.items[0].deadline = '00:00'; // 항상 마감 지남
  game.toggleItem(st, log.items[0].id);
  const e = st.history[0];
  assert.equal(log.items[0].status, 'late');
  assert.equal(e.kind, 'coin_xp');
  assert.equal(e.source, 'late');
  assert.equal(e.note, '지각 완료');
  assert.equal(e.xp, 14);
  assert.equal(e.coins, 14);
  assert.equal(history.entrySummary(e), '지각 완료 · +14 XP · +14 🪙');
});

t('체크 해제: 줄어든 XP를 음수로 남기고, 이미 준 코인은 회수하지 않는다', () => {
  const st = freshState();
  const log = st.dailyLogs[st.meta.activeDate];
  const item = log.items[1];
  game.toggleItem(st, item.id);
  assert.equal(st.coins, 20);
  game.toggleItem(st, item.id); // 해제
  assert.equal(item.status, 'pending');
  const e = st.history[0];
  assert.equal(e.kind, 'coin_xp');
  assert.equal(e.source, 'uncheck');
  assert.equal(e.note, '체크 해제');
  assert.equal(e.xp, -20);
  assert.equal(e.coins, 0);
  assert.equal(history.entrySummary(e), '체크 해제 · −20 XP');
  assert.equal(st.coins, 20, '코인은 그대로');
  // 다시 체크하면 XP만 돌아오고 코인은 이미 준 몫이라 더 주지 않는다
  game.toggleItem(st, item.id);
  const again = st.history[0];
  assert.equal(again.xp, 20);
  assert.equal(again.coins, 0);
  assert.equal(history.entrySummary(again), '루틴 완료 · +20 XP');
  assert.equal(st.coins, 20);
});

t('과거 소급: 실제로 지급된 XP가 "과거 기록 소급" 줄로 남는다(중복 없음)', () => {
  const st = freshState('2026-12-17');
  const past = '2026-12-10';
  game.setRetroAll(st, past, true);
  game.refreshRetroLog(st, past);
  const after = game.summarize(st, st.dailyLogs[past]).xp;
  assert.equal(after, 100);
  const granted = game.creditRetroXp(st, past, after, { name: '과거 기록 전체 완료', emoji: '✅', note: '과거 기록 소급 · 12월 10일 (목)' });
  assert.equal(granted, 100);
  const e = st.history[0];
  assert.equal(e.kind, 'coin_xp');
  assert.equal(e.name, '과거 기록 전체 완료');
  assert.equal(e.xp, 100);
  assert.equal(e.coins, 0);
  assert.equal(e.source, 'retro');
  assert.equal(e.note, '과거 기록 소급 · 12월 10일 (목)');
  assert.equal(history.entrySummary(e), '과거 기록 소급 · 12월 10일 (목) · +100 XP');
  // 같은 소급을 다시 계산해도 줄이 늘지 않는다
  game.creditRetroXp(st, past, after);
  assert.equal(st.history.filter((x) => x.source === 'retro').length, 1);
  // 반대로 되돌려도 XP를 회수하지 않으므로 새 줄이 없다
  game.setRetroAll(st, past, false);
  game.refreshRetroLog(st, past);
  game.creditRetroXp(st, past, game.summarize(st, st.dailyLogs[past]).xp);
  assert.equal(st.history.filter((x) => x.source === 'retro').length, 1);
});

t('루틴 밖에서 오늘 XP가 늘면(성장 설정 변경 등) reconcileCoins 가 "오늘 루틴 XP 정산" 줄을 남긴다', () => {
  const st = freshState();
  markDone(st, 2); // 40 XP (직접 상태만 바꿈 — toggleItem 을 거치지 않음)
  const res = shop.reconcileCoins(st);
  assert.equal(res.gained, 40);
  const e = st.history.filter((x) => x.kind === 'coin_xp');
  assert.equal(e.length, 1);
  assert.equal(e[0].source, 'routine');
  assert.equal(e[0].name, '오늘 루틴 XP 정산');
  assert.equal(e[0].xp, 40);
  assert.equal(e[0].coins, 40);
  // 다시 불러도 중복 없음
  shop.reconcileCoins(st);
  assert.equal(st.history.filter((x) => x.source === 'routine').length, 1);
});

t('모든 코인·XP 변동이 기록에 남는다: 상점·사탕·목표 보너스·도감 마일스톤·배틀·체크', () => {
  const st = freshState();
  st.coins = 1000;
  shop.buyItem(st, 'candy', 2);      // −120 🪙
  shop.sellItem(st, 'candy', 1);     // +60 🪙
  shop.useCandy(st);                 // +25 XP
  markDone(st, 5);
  shop.reconcileCoins(st);           // +100 🪙 (루틴 정산) · +30 🪙 (목표 보너스)
  assert.equal(history.coinText(st.history.find((x) => x.source === 'shop').coins), '−120 🪙');
  assert.equal(history.xpText(st.history.find((x) => x.kind === 'item_use').xp), '+25 XP');
  assert.equal(history.coinText(st.history.find((x) => x.source === 'bonus').coins), '+30 🪙');
  // 코인·XP 필터에는 코인이/XP가 움직인 줄만 모인다
  const all = st.history;
  const coinXp = history.filterHistory(all, 'coin_xp');
  assert.ok(coinXp.every((x) => history.hasCoinXp(x)));
  assert.ok(coinXp.some((x) => x.kind === 'item_get' && x.coins === -120), '상점 구매도 코인·XP 필터에 들어온다');
  assert.ok(coinXp.some((x) => x.source === 'bonus'));
  assert.ok(!coinXp.some((x) => x.kind === 'pokemon'));
  assert.ok(history.filterHistory(all, 'item').every((x) => ['item_get', 'item_use', 'item_sell'].includes(x.kind)));
});

t('필터: 전체·코인·XP·포켓몬·아이템·배틀 칩으로 나눠 본다', () => {
  const st = freshState();
  const log = st.dailyLogs[st.meta.activeDate];
  game.toggleItem(st, log.items[1].id); // coin_xp
  game.grantXp(st, 30);
  game.reconcileProgression(st); // pokemon
  st.coins = 500;
  shop.buyItem(st, 'candy', 1); // item_get · coins
  st.history.push({ id: 'b1', at: new Date().toISOString(), date: st.meta.activeDate, time: '12:00', kind: 'battle', name: '관장전 승리', emoji: '⚔️', qty: 1, coins: 15, xp: 0, note: '1턴' });
  const all = st.history;
  assert.equal(history.filterHistory(all, 'all').length, all.length);
  assert.ok(history.filterHistory(all, 'pokemon').every((x) => x.kind === 'pokemon'));
  assert.ok(history.filterHistory(all, 'battle').every((x) => x.kind === 'battle'));
  assert.equal(history.filterHistory(all, 'battle').length, 1);
  assert.ok(history.filterHistory(all, 'item').length >= 1);
  assert.ok(history.filterHistory(all, 'coin_xp').some((x) => x.kind === 'battle'), '배틀 보상도 코인·XP');
  assert.deepEqual(history.HISTORY_FILTERS.map((f) => f.label), ['전체', '코인·XP', '포켓몬', '아이템', '배틀']);
});

t('coin_xp 기록도 정규화·내보내기를 거쳐 kind·부호 있는 증감이 그대로 남는다', () => {
  const st = freshState();
  const log = st.dailyLogs[st.meta.activeDate];
  game.toggleItem(st, log.items[1].id);
  const back = store.normalizeState(JSON.parse(JSON.stringify(store.buildExport(st))));
  const e = back.history.find((x) => x.kind === 'coin_xp');
  assert.ok(e);
  assert.equal(e.name, log.items[1].title);
  assert.equal(e.xp, 20);
  assert.equal(e.coins, 20);
  // 필드가 빠진 최소한의 coin_xp 기록도 기본 이름·이모지로 살아난다
  const min = history.normalizeHistory([{ kind: 'coin_xp', date: '2026-12-17', time: '09:00', xp: -5, coins: 0 }]);
  assert.equal(min.length, 1);
  assert.equal(min[0].name, '코인·XP');
  assert.equal(min[0].emoji, '🪙');
});

/* ── 결과 ───────────────────────────────────────── */
for (const line of results) console.log(line);
const failed = results.filter((r) => r.startsWith('❌')).length;
console.log(`\n${results.length - failed} / ${results.length} 통과`);
