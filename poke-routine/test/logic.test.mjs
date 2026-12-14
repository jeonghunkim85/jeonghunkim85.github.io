// 포켓루틴 핵심 로직 자체 점검(개발용): node test/logic.test.mjs
import assert from 'node:assert';
import * as store from '../js/store.js';
import * as game from '../js/game.js';

const results = [];
function t(name, fn) {
  try { fn(); results.push(`✅ ${name}`); } catch (e) { results.push(`❌ ${name} — ${e.message}`); process.exitCode = 1; }
}

t('기본 상태: 데일리 루틴 5개, 마감 07:50/23:59/21:30, 초기 PIN 0000', () => {
  const st = store.createDefaultState();
  assert.equal(st.routines.length, 5);
  const byTitle = Object.fromEntries(st.routines.map((r) => [r.title, r]));
  assert.deepEqual(Object.keys(byTitle), ['아침에 일찍 일어나기', '수학 1 페이지', '영어(라즈) 1권', '줄넘기 20회', '샤워하기']);
  assert.equal(byTitle['아침에 일찍 일어나기'].deadline, '07:50');
  assert.equal(byTitle['수학 1 페이지'].deadline, null);
  assert.equal(byTitle['영어(라즈) 1권'].deadline, null);
  assert.equal(byTitle['줄넘기 20회'].deadline, null);
  assert.equal(byTitle['샤워하기'].deadline, '21:30');
  assert.equal(st.security.pin, '0000');
  assert.equal(st.sync.enabled, false);
});

t('오늘 로그 생성 후 5개 항목', () => {
  const st = store.createDefaultState();
  game.ensureTodayLog(st, st.meta.activeDate);
  const log = st.dailyLogs[st.meta.activeDate];
  assert.equal(log.items.length, 5);
  assert.equal(log.items[0].deadline, '07:50');
  assert.equal(log.items[1].deadline, null);
});

t('과거 소급: 전체 완료 시 100 XP, 상태·달성률 재계산', () => {
  const st = store.createDefaultState();
  st.meta.activeDate = '2026-12-13';
  const past = '2026-12-10';
  game.setRetroAll(st, past, true);
  game.refreshRetroLog(st, past);
  const log = st.dailyLogs[past];
  assert.equal(log.items.length, 5);
  assert.ok(log.items.every((i) => i.status === 'done' && i.retro));
  assert.equal(log.confirmed, true);
  const s = game.summarize(st, log);
  assert.equal(s.done, 5);
  assert.equal(s.xp, 100);
  assert.equal(s.achieved, true);
});

t('소급 XP 지급 → 부화·진화·졸업·도감 등록까지 이어진다 (중복 지급 없음)', () => {
  const st = store.createDefaultState();
  st.meta.activeDate = '2026-12-13';
  game.ensureTodayLog(st, st.meta.activeDate);
  st.pokemon.current = game.newEgg(st, { xpBaseDate: st.meta.activeDate, xpBaseDayValue: 0 });
  game.applyEggSpecies(st.pokemon.current, {
    baseId: 4, chainIds: [4, 5, 6], names: ['파이리', '리자드', '리자몽'], isShiny: false,
  });
  const before = game.liveXp(st.pokemon.current, st.meta.activeDate, 0);
  assert.equal(before, 0);
  const past = '2026-12-10';
  game.setRetroAll(st, past, true);
  game.refreshRetroLog(st, past);
  const gained = game.summarize(st, st.dailyLogs[past]).xp;
  assert.equal(gained, 100);
  const granted = game.creditRetroXp(st, past, gained);
  assert.equal(granted, 100);
  const events = game.reconcileProgression(st);
  const types = events.map((e) => e.type);
  assert.ok(types.includes('hatch'), `hatch 없음: ${types}`);
  assert.ok(types.includes('evolve'), `evolve 없음: ${types}`);
  assert.ok(types.includes('graduate'), `graduate 없음: ${types}`);
  assert.equal(st.pokemon.pokedex.length, 3);
  assert.deepEqual(st.pokemon.pokedex.map((e) => e.speciesId), [4, 5, 6]);
  assert.deepEqual(st.pokemon.pokedex.map((e) => e.name), ['파이리', '리자드', '리자몽']);
  assert.ok(st.pokemon.pokedex.every((e) => e.count === 1 && e.stageCount === 3));
  assert.equal(st.pokemon.pokedex[0].stage, 1);
  assert.equal(st.pokemon.pokedex[2].stage, 3);
  assert.equal(st.pokemon.pokedex[2].graduatedAt, '2026-12-13');
  assert.equal(st.pokemon.pokedex[0].graduatedAt, null);
  // 같은 소급을 다시 계산해도 XP가 두 번 붙지 않는다
  const curXp = game.liveXp(st.pokemon.current, st.meta.activeDate, game.dayStats(st, st.meta.activeDate).xpEarned);
  game.setRetroAll(st, past, true);
  game.refreshRetroLog(st, past);
  const again = game.creditRetroXp(st, past, game.summarize(st, st.dailyLogs[past]).xp);
  assert.equal(again, 0);
  // 껐다가 다시 채워도 이미 지급한 몫은 다시 주지 않는다
  game.setRetroAll(st, past, false);
  game.refreshRetroLog(st, past);
  game.setRetroAll(st, past, true);
  game.refreshRetroLog(st, past);
  assert.equal(game.creditRetroXp(st, past, game.summarize(st, st.dailyLogs[past]).xp), 0);
  assert.equal(game.liveXp(st.pokemon.current, st.meta.activeDate, game.dayStats(st, st.meta.activeDate).xpEarned), curXp);
});

t('과거 소급: 지각(⏰)은 70% XP, 미완료는 0', () => {
  const st = store.createDefaultState();
  st.meta.activeDate = '2026-12-13';
  const past = '2026-12-11';
  game.setRetroAll(st, past, true);
  const log = st.dailyLogs[past];
  game.setRetroStatus(st, past, log.items[0].id, 'late');
  game.setRetroStatus(st, past, log.items[1].id, 'pending');
  game.refreshRetroLog(st, past);
  const s = game.summarize(st, log);
  assert.equal(s.done, 4);
  assert.equal(s.xp, 20 * 3 + 20 * 0.7);
});

t('기본 체크리스트 적용: 루틴 5개로 교체, 오늘 항목도 5개, 오늘만 할 일은 유지', () => {
  const st = store.createDefaultState();
  st.routines = [store.makeRoutine({ title: '옛 루틴', deadline: '09:00' })];
  const key = st.meta.activeDate;
  game.ensureTodayLog(st, key);
  game.addAdHoc(st, { title: '오늘만 숙제' });
  const n = game.applyDefaultRoutines(st);
  assert.equal(n, 5);
  assert.equal(st.routines.length, 5);
  const log = st.dailyLogs[key];
  assert.equal(log.items.filter((i) => !i.isAdHoc).length, 5);
  assert.equal(log.items.filter((i) => i.isAdHoc).length, 1);
  assert.ok(st.routines.every((r) => r.days.length === 7));
});

t('세이브 내보내기에 PIN·동기화 설정이 담기지 않는다', () => {
  const st = store.createDefaultState();
  st.security.pin = '2580';
  st.sync.enabled = true;
  st.sync.baseUrl = 'https://nas.example.com';
  const payload = store.buildExport(st);
  assert.equal(payload.security, undefined);
  assert.equal(payload.sync, undefined);
  assert.equal(JSON.stringify(payload).includes('2580'), false);
});

t('세이브 정규화: 없거나 깨진 PIN은 0000으로, 올바른 4자리는 유지', () => {
  const a = store.normalizeState({ version: 1, security: { pin: '12' } });
  assert.equal(a.security.pin, '0000');
  const b = store.normalizeState({ version: 1, security: { pin: '4321' } });
  assert.equal(b.security.pin, '4321');
  assert.equal(b.security.pinChanged, true);
});

t('연속 달성일: 소급으로 채운 날도 이어서 계산된다', () => {
  const st = store.createDefaultState();
  st.meta.activeDate = '2026-12-13';
  for (const d of ['2026-12-11', '2026-12-12']) {
    game.setRetroAll(st, d, true);
    game.refreshRetroLog(st, d);
  }
  game.ensureTodayLog(st, '2026-12-13');
  assert.equal(game.streak(st), 2);
});

/* ── 도감 단계별 등록 · 상점/가방 ─────────────────── */
import * as shop from '../js/shop.js';

const LINE = { baseId: 158, chainIds: [158, 159, 160], names: ['리아코', '엘리게이', '장크로다일'], isShiny: false };

function freshState(line = LINE, day = '2026-12-13') {
  const st = store.createDefaultState();
  st.meta.activeDate = day;
  game.ensureTodayLog(st, day);
  st.pokemon.current = game.newEgg(st, { xpBaseDate: day, xpBaseDayValue: 0 });
  game.applyEggSpecies(st.pokemon.current, line);
  return st;
}

function markDone(st, idx) {
  const log = st.dailyLogs[st.meta.activeDate];
  log.items[idx].status = 'done';
  log.items[idx].completedAt = '07:00';
}

t('부화 30%에서 1단계, 60%·85%에서 2·3단계가 도감에 차례로 등록된다', () => {
  const st = freshState();
  markDone(st, 0);
  markDone(st, 1);
  const ev1 = game.reconcileProgression(st);
  assert.deepEqual(ev1.map((e) => e.type), ['hatch']);
  assert.deepEqual(st.pokemon.pokedex.map((e) => e.speciesId), [158]);
  assert.deepEqual(st.pokemon.pokedex.map((e) => e.name), ['리아코']);
  assert.equal(st.pokemon.pokedex[0].stage, 1);

  markDone(st, 2);
  game.reconcileProgression(st);
  assert.deepEqual(st.pokemon.pokedex.map((e) => e.speciesId), [158, 159]);

  markDone(st, 3);
  markDone(st, 4);
  const ev3 = game.reconcileProgression(st);
  assert.ok(ev3.some((e) => e.type === 'evolve' && e.stageIndex === 3));
  assert.deepEqual(st.pokemon.pokedex.map((e) => e.speciesId), [158, 159, 160]);
  assert.deepEqual(st.pokemon.pokedex.map((e) => e.name), ['리아코', '엘리게이', '장크로다일']);
  assert.deepEqual(st.pokemon.pokedex.map((e) => e.stage), [1, 2, 3]);
  assert.equal(st.pokemon.pokedex.length, 3, '졸업해도 항목은 3개 그대로');
  assert.ok(st.pokemon.pokedex.every((e) => e.count === 1));
  assert.equal(st.pokemon.pokedex[2].graduatedAt, st.meta.activeDate);
  assert.equal(st.pokemon.pokedex[2].lastGraduatedAt, st.meta.activeDate);
  assert.equal(st.pokemon.pokedex[0].graduatedAt, null);
  assert.equal(st.pokemon.current.stage, 'egg');
});

t('같은 종을 또 키우면 새 항목 없이 count와 lastSeenAt만 갱신된다', () => {
  const st = freshState();
  game.grantXp(st, 30);
  game.reconcileProgression(st);
  assert.equal(st.pokemon.pokedex.length, 1);

  st.pokemon.current = game.newEgg(st, { xpBaseDate: st.meta.activeDate, xpBaseDayValue: 0 });
  game.applyEggSpecies(st.pokemon.current, LINE);
  game.grantXp(st, 30);
  game.reconcileProgression(st);
  assert.equal(st.pokemon.pokedex.length, 1);
  assert.equal(st.pokemon.pokedex[0].count, 2);
  assert.equal(st.pokemon.pokedex[0].lastSeenAt, st.meta.activeDate);
});

t('새 알이 같은 종이라도 migrateDexStages가 count 증가를 막지 않는다', () => {
  const st = freshState();
  game.grantXp(st, 30);
  game.reconcileProgression(st);
  assert.equal(st.pokemon.pokedex[0].count, 1);

  const egg = game.newEgg(st, { xpBaseDate: st.meta.activeDate, xpBaseDayValue: 0 });
  game.applyEggSpecies(egg, LINE);
  st.pokemon.current = egg;
  game.migrateDexStages(st);
  assert.deepEqual(st.pokemon.current.dexStages, [], '알 단계는 등록 전으로 남겨 둔다');

  game.grantXp(st, 30);
  game.reconcileProgression(st);
  assert.equal(st.pokemon.pokedex.length, 1);
  assert.equal(st.pokemon.pokedex[0].count, 2);
});

t('기존 세이브 보정: 최종형 1마리만 있던 도감에 앞단계가 채워진다', () => {
  const st = store.normalizeState({
    version: 1,
    routines: [],
    dailyLogs: {},
    meta: { activeDate: '2026-12-13' },
    pokemon: {
      current: null,
      pokedex: [{
        key: '158', speciesId: 158, dexNo: 158, name: '장크로다일', finalId: 160,
        isShiny: false, hatchedAt: '2026-12-10', graduatedAt: '2026-12-12', lastGraduatedAt: '2026-12-12',
        chainIds: [158, 159, 160], names: ['리아코', '엘리게이', '장크로다일'], count: 1,
      }],
    },
  });
  const added = game.migrateDexStages(st);
  assert.equal(added, 2);
  assert.deepEqual(st.pokemon.pokedex.map((e) => e.speciesId).sort((a, b) => a - b), [158, 159, 160]);
  const final = st.pokemon.pokedex.find((e) => e.speciesId === 160);
  assert.equal(final.name, '장크로다일');
  assert.equal(final.graduatedAt, '2026-12-12');
  const base = st.pokemon.pokedex.find((e) => e.speciesId === 158);
  assert.equal(base.name, '리아코');
  assert.equal(base.stage, 1);
  assert.equal(base.source, 'migrate');
  // 두 번 돌려도 더 늘지 않는다(멱등)
  assert.equal(game.migrateDexStages(st), 0);
  assert.equal(st.pokemon.pokedex.length, 3);
});

t('진화 연출 카드에는 진화한 단계의 도감 번호가 찍힌다', () => {
  const st = freshState();
  markDone(st, 0);
  markDone(st, 1);
  game.reconcileProgression(st);
  markDone(st, 2);
  const ev = game.reconcileProgression(st);
  const evolve = ev.find((e) => e.type === 'evolve');
  assert.ok(evolve, 'evolve 이벤트 없음');
  assert.equal(evolve.pokemon.dexNo, 159);
  assert.equal(evolve.pokemon.name, '엘리게이');
});

t('코인: 체크하면 XP와 같은 양이 쌓이고, 해제 후 재체크해도 중복 지급되지 않는다', () => {
  const st = freshState();
  markDone(st, 0);
  const first = shop.reconcileCoins(st);
  assert.equal(first.gained, 20);
  assert.equal(st.coins, 20);
  assert.equal(shop.reconcileCoins(st).gained, 0, '다시 계산해도 더 쌓이지 않음');

  st.dailyLogs[st.meta.activeDate].items[0].status = 'pending';
  shop.reconcileCoins(st);
  markDone(st, 0);
  const again = shop.reconcileCoins(st);
  assert.equal(again.gained, 0, '해제 → 재체크로 무한 파밍되지 않음');
  assert.equal(st.coins, 20);
});

t('코인: 하루 목표 100% 달성 시 +30 코인과 이상한 사탕 1개(하루 한 번)', () => {
  const st = freshState();
  for (let i = 0; i < 5; i += 1) markDone(st, i);
  const res = shop.reconcileCoins(st);
  assert.equal(res.gained, 100);
  assert.equal(res.bonus, 30);
  assert.equal(res.candy, 1);
  assert.equal(st.coins, 130);
  assert.equal(shop.bagCount(st, 'candy'), 1);
  const again = shop.reconcileCoins(st);
  assert.equal(again.gained, 0);
  assert.equal(again.bonus, 0);
  assert.equal(st.coins, 130);
});

t('하루 목표를 다 채우면 지각이 있어도 보너스 코인·사탕을 받는다', () => {
  const st = freshState();
  const log = st.dailyLogs[st.meta.activeDate];
  log.items[0].status = 'late';
  log.items[0].completedAt = '08:40';
  for (let i = 1; i < 5; i += 1) markDone(st, i);
  const res = shop.reconcileCoins(st);
  assert.equal(Math.round(res.gained), 94);
  assert.equal(res.bonus, 30);
  assert.equal(res.candy, 1);
  assert.equal(st.coins, 94 + 30);
  assert.equal(game.dayStats(st, st.meta.activeDate).goalAchieved, true);
});

t('상점 구매: 코인 차감·가방 수량·부족/재구매 차단', () => {
  const st = freshState();
  st.coins = 500;
  const a = shop.buyItem(st, 'candy', 2);
  assert.equal(a.ok, true);
  assert.equal(a.cost, 120);
  assert.equal(st.coins, 380);
  assert.equal(shop.bagCount(st, 'candy'), 2);

  const b = shop.buyItem(st, 'eggRare', 1);
  assert.equal(b.ok, true);
  assert.equal(st.coins, 80);
  assert.equal(shop.bagCount(st, 'eggRare'), 1);

  const poor = shop.buyItem(st, 'charm', 1);
  assert.equal(poor.ok, false);
  assert.equal(poor.reason, 'coins');
  assert.equal(st.coins, 80, '실패 시 코인이 빠지지 않음');

  st.coins = 400;
  const c = shop.buyItem(st, 'charm', 1);
  assert.equal(c.ok, true);
  assert.equal(st.shinyCharm, true);
  assert.equal(st.coins, 0);
  assert.equal(shop.buyItem(st, 'charm', 1).reason, 'owned');
  assert.equal(shop.buyItem(st, 'mint', 3).reason, 'coins');
});

t('가방 사용: 이상한 사탕 +25 XP로 부화가 일어난다', () => {
  const st = freshState();
  shop.addBagItem(st, 'candy', 2);
  const res = shop.useCandy(st);
  assert.equal(res.ok, true);
  assert.equal(res.granted, 25);
  assert.equal(shop.bagCount(st, 'candy'), 1);
  assert.equal(game.liveXp(st.pokemon.current, st.meta.activeDate, game.dayStats(st, st.meta.activeDate).xpEarned), 25);
  assert.equal(game.reconcileProgression(st).length, 0, '25 XP로는 아직 부화 전');

  const res2 = shop.useCandy(st);
  assert.equal(res2.granted, 25);
  const ev = game.reconcileProgression(st);
  assert.deepEqual(ev.map((e) => e.type), ['hatch']);
  assert.equal(st.pokemon.pokedex.length, 1);
  assert.equal(st.pokemon.current.xp, 50);
  assert.equal(shop.useCandy(st).reason, 'empty');
});

t('가방 사용: 민트는 부화 후에만, 성격이 다른 성격으로 바뀐다', () => {
  const st = freshState();
  shop.addBagItem(st, 'mint', 2);
  const eggUse = shop.useMint(st);
  assert.equal(eggUse.ok, false);
  assert.equal(eggUse.reason, 'egg');
  assert.equal(shop.bagCount(st, 'mint'), 2, '알 상태에서는 아이템이 소모되지 않음');

  game.grantXp(st, 30);
  game.reconcileProgression(st);
  const before = st.pokemon.current.nature;
  const res = shop.useMint(st);
  assert.equal(res.ok, true);
  assert.notEqual(res.to, before);
  assert.equal(st.pokemon.current.nature, res.to);
  assert.equal(shop.bagCount(st, 'mint'), 1);
});

t('가방 사용: 등급별 알이 현재 포켓몬을 새 알로 바꾼다', () => {
  const st = freshState();
  game.grantXp(st, 30);
  game.reconcileProgression(st);
  const prevName = st.pokemon.current.name;
  shop.addBagItem(st, 'eggGreat', 1);
  const res = shop.useEgg(st, 'eggGreat');
  assert.equal(res.ok, true);
  assert.equal(res.tier, 'great');
  assert.equal(res.prevName, prevName);
  assert.equal(st.pokemon.current.stage, 'egg');
  assert.equal(st.pokemon.current.speciesId, null);
  assert.equal(st.pokemon.current.eggTier, 'great');
  assert.equal(shop.bagCount(st, 'eggGreat'), 0);
  assert.equal(shop.useEgg(st, 'eggGreat').reason, 'empty');
  // 이미 등록된 단계는 도감에 남아 있다
  assert.equal(st.pokemon.pokedex.length, 1);
});

t('세이브: coins·bag·shinyCharm·단계 필드가 내보내기/정규화에 모두 담긴다', () => {
  const st = freshState();
  st.coins = 275;
  shop.addBagItem(st, 'candy', 2);
  st.shinyCharm = true;
  game.grantXp(st, 30);
  game.reconcileProgression(st);
  const payload = store.buildExport(st);
  assert.equal(payload.coins, 275);
  assert.equal(payload.bag.candy, 2);
  assert.equal(payload.shinyCharm, true);
  assert.equal(payload.pokemon.pokedex[0].stage, 1);
  assert.equal(payload.pokemon.pokedex[0].stageCount, 3);
  assert.deepEqual(payload.pokemon.current.dexStages, [0]);

  const back = store.normalizeState(JSON.parse(JSON.stringify(payload)));
  assert.equal(back.coins, 275);
  assert.equal(back.bag.candy, 2);
  assert.equal(back.shinyCharm, true);
  assert.equal(back.bag.eggRare, 0);
  assert.deepEqual(back.pokemon.current.dexStages, [0]);
  assert.equal(back.pokemon.pokedex[0].stage, 1);
  assert.equal(back.pokemon.pokedex[0].lastSeenAt, st.meta.activeDate);

  const v = store.validateSave(JSON.parse(JSON.stringify(payload)));
  assert.equal(v.ok, true);
  assert.equal(v.summary.coins, 275);
  assert.equal(v.summary.bagItems, 2);
  assert.equal(v.summary.shinyCharm, true);
});

t('이로치 확률: 빛나는 부적 보유 시 1/8', () => {
  const st = store.createDefaultState();
  assert.equal(game.shinyRateOf(st), 1 / 32);
  st.shinyCharm = true;
  assert.equal(game.shinyRateOf(st), 1 / 8);
});

/* ── 하루 XP 상한 없음 · 상한 초과 소급 ─────────────── */
/** 목표 5개(루틴 5 + 오늘만 3 = 8개) 상태. 항목당 20 XP, 8개 다 하면 160 XP. */
function overGoalState(day = '2026-12-13') {
  const st = freshState(LINE, day);
  st.settings.dailyGoalCount = 5;
  for (const title of ['받아쓰기', '독서록', '줄넘기 100회']) game.addAdHoc(st, { title });
  return st;
}

t('하루 XP 상한 없음: 목표를 넘겨 완료하면 154 XP 전부 적립된다', () => {
  const st = overGoalState();
  const log = st.dailyLogs[st.meta.activeDate];
  assert.equal(log.items.length, 8);
  for (let i = 0; i < 8; i += 1) markDone(st, i);
  log.items[0].status = 'late';            // 20 XP×7 + 14 XP = 154
  const s = game.dayStats(st, st.meta.activeDate);
  assert.equal(s.per, 20);
  assert.equal(s.xpEarned, 154, '상한 100 XP로 잘리지 않는다');
  assert.equal(s.xpOver, 54);
  assert.equal(s.percent, 100, '진행 바 너비는 100%에서 머문다');
  assert.equal(s.percentActual, 154);
  assert.equal(s.goalAchieved, true);
  assert.equal(game.summarize(st, log).xp, 154, '달력·기록도 154 XP');
});

t('상한 초과 소급: 상한 100 XP로 저장된 오늘 세이브가 앱을 열면 +54 XP·+54 코인까지 반영', () => {
  const st = overGoalState();
  const key = st.meta.activeDate;
  const log = st.dailyLogs[key];
  for (let i = 0; i < 8; i += 1) markDone(st, i);
  log.items[0].status = 'late';
  // 예전 코드가 저장한 상태: 이미 졸업해 새 알이 놓였고 남은 몫은 0으로 잘렸다. 코인도 100까지.
  st.pokemon.current = game.newEgg(st, { xpBase: 0, xpBaseDate: key, xpBaseDayValue: 100 });
  game.applyEggSpecies(st.pokemon.current, LINE);
  log.coinsGranted = 100;
  log.goalBonusGranted = true;      // 목표 보너스(+30)는 이미 받은 상태
  st.coins = 130;

  const events = game.reconcileProgression(st);
  assert.deepEqual(events.map((e) => e.type), ['hatch'], `이벤트: ${events.map((e) => e.type)}`);
  assert.equal(st.pokemon.current.xp, 54, '못 받은 54 XP가 새 알에 소급');
  assert.equal(st.pokemon.current.stage, 'hatched');

  const coins = shop.reconcileCoins(st);
  assert.equal(coins.gained, 54, '못 받은 54 코인도 소급 지급');
  assert.equal(coins.bonus, 0, '목표 보너스는 다시 주지 않는다');
  assert.equal(st.coins, 184);
  assert.equal(shop.reconcileCoins(st).gained, 0, '다시 열어도 중복 지급 없음');
  assert.equal(st.coins, 184);
});

t('코인도 상한 없음: 목표를 넘겨 벌면 1 XP = 1 코인으로 전부 쌓인다', () => {
  const st = overGoalState();
  for (let i = 0; i < 8; i += 1) markDone(st, i);   // 8 × 20 = 160 XP
  const res = shop.reconcileCoins(st);
  assert.equal(res.gained, 160);
  assert.equal(res.bonus, 30, '목표 달성 보너스는 그대로 하루 한 번');
  assert.equal(st.coins, 190);
  assert.equal(shop.reconcileCoins(st).gained, 0);
  // 체크를 풀었다 다시 켜도 이미 준 몫은 다시 주지 않는다
  st.dailyLogs[st.meta.activeDate].items[5].status = 'pending';
  shop.reconcileCoins(st);
  markDone(st, 5);
  assert.equal(shop.reconcileCoins(st).gained, 0);
  assert.equal(st.coins, 190);
});

t('자정 넘김: 하루 154 XP를 넘긴 새 알의 54 XP가 다음 날로 이어진다', () => {
  const st = overGoalState();
  const key = st.meta.activeDate;
  const log = st.dailyLogs[key];
  for (let i = 0; i < 8; i += 1) markDone(st, i);
  log.items[0].status = 'late';
  const events = game.reconcileProgression(st);
  assert.ok(events.some((e) => e.type === 'graduate'));
  assert.equal(st.pokemon.current.xp, 54);
  game.normalizePokemonForNewDay(st, key, '2026-12-14');
  assert.equal(st.pokemon.current.xpBase, 54);
  st.meta.activeDate = '2026-12-14';
  game.ensureTodayLog(st, '2026-12-14');
  assert.equal(game.liveXp(st.pokemon.current, '2026-12-14', game.dayStats(st, '2026-12-14').xpEarned), 54);
});

t('안드로이드 위젯: 알 단계에서는 이름·단계·진행률·스프라이트가 화면과 같은 기준으로 나온다', () => {
  const st = store.createDefaultState();
  st.meta.activeDate = '2026-12-14';
  game.ensureTodayLog(st, st.meta.activeDate);
  st.pokemon.current = game.newEgg(st, { xpBaseDate: st.meta.activeDate, xpBaseDayValue: 0 });
  game.applyEggSpecies(st.pokemon.current, {
    baseId: 4, chainIds: [4, 5, 6], names: ['파이리', '리자드', '리자몽'], isShiny: false,
  });
  st.coins = 120;
  const log = st.dailyLogs[st.meta.activeDate];
  log.items[0].status = 'done';
  const snap = game.widgetSnapshot(st);
  assert.equal(snap.pokemonName, '신비한 알');
  assert.equal(snap.stageLabel, '알');
  assert.equal(snap.isEgg, true);
  assert.equal(snap.spriteId, 0, '알은 스프라이트를 보여 주지 않는다');
  assert.equal(snap.xp, 20, '5개 목표에서 1개 완료 = 20 XP');
  assert.equal(snap.progressPct, 20);
  assert.equal(snap.todayTotal, 5);
  assert.equal(snap.coins, 120);
  assert.equal(snap.xpTarget, 100);
  assert.equal(snap.date, st.meta.activeDate);
});

t('안드로이드 위젯: 부화·진화 단계에서는 이름·스프라이트·진행률이 단계에 맞게 갱신된다', () => {
  const st = store.createDefaultState();
  st.meta.activeDate = '2026-12-14';
  game.ensureTodayLog(st, st.meta.activeDate);
  st.pokemon.current = game.newEgg(st, { xpBaseDate: st.meta.activeDate, xpBaseDayValue: 0 });
  game.applyEggSpecies(st.pokemon.current, {
    baseId: 4, chainIds: [4, 5, 6], names: ['파이리', '리자드', '리자몽'], isShiny: false,
  });
  const key = st.meta.activeDate;
  st.pokemon.current.xp = 40;
  st.pokemon.current.xpBase = 40;
  st.pokemon.current.xpBaseDate = key;
  st.pokemon.current.xpBaseDayValue = 0;
  const hatched = game.widgetSnapshot(st);
  assert.equal(hatched.stageLabel, '부화');
  assert.equal(hatched.pokemonName, '파이리');
  assert.equal(hatched.spriteId, 4);
  assert.equal(hatched.progressPct, 40);
  st.pokemon.current.xp = 90;
  st.pokemon.current.xpBase = 90;
  const evolved = game.widgetSnapshot(st);
  assert.equal(evolved.stageLabel, '2진화');
  assert.equal(evolved.pokemonName, '리자몽');
  assert.equal(evolved.spriteId, 6);
  assert.equal(evolved.progressPct, 90);
});

t('⭐ 2배 XP: doubleXp 루틴은 오늘 항목에 이어지고, 완료·지각 XP와 코인이 두 배', () => {
  const st = store.createDefaultState();
  st.meta.activeDate = '2026-12-14';
  game.ensureTodayLog(st, st.meta.activeDate);
  const routine = st.routines.find((r) => r.title === '샤워하기');
  game.updateRoutine(st, { id: routine.id, doubleXp: true });
  const log = st.dailyLogs[st.meta.activeDate];
  const shower = log.items.find((i) => i.routineId === routine.id);
  assert.equal(shower.doubleXp, true, '오늘 항목에 2배 표시가 따라온다');
  const base = game.dayStats(st, st.meta.activeDate);
  assert.equal(base.per, 20);
  assert.equal(shower.xpMax, 40, '기본 20 XP의 두 배');

  shower.status = 'done';
  const doneStats = game.dayStats(st, st.meta.activeDate);
  assert.equal(shower.xpEarned, 40);
  assert.equal(doneStats.xpEarned, 40);
  assert.equal(doneStats.goalAchieved, false, '한 항목으로 목표를 채우지는 않는다');

  shower.status = 'late';
  game.dayStats(st, st.meta.activeDate);
  assert.equal(shower.xpEarned, 28, '지각은 두 배 기준의 70%(40 × 0.7)');

  shower.status = 'done';
  game.dayStats(st, st.meta.activeDate);
  const coins = shop.reconcileCoins(st);
  assert.equal(coins.gained, 40, '1 XP = 1 코인이므로 코인도 두 배');
  assert.equal(st.coins, 40);
  assert.equal(game.summarize(st, log).xp, 40, '달력·기록 요약도 같은 계산');
});

t('⭐ 2배 XP 플래그는 세이브 정규화·내보내기를 거쳐도 남고, 옛 세이브는 false로 읽힌다', () => {
  const st = store.createDefaultState();
  st.routines[0].doubleXp = true;
  const back = store.normalizeState(JSON.parse(store.exportJson(st)));
  assert.equal(back.routines[0].doubleXp, true);
  const log = game.buildLog(back, '2026-12-14');
  assert.equal(log.items[0].doubleXp, true, '새로 만드는 오늘 항목에도 두 배가 붙는다');

  const old = store.normalizeState({ version: 1, routines: [{ title: '옛 루틴' }], settings: {} });
  assert.equal(old.routines[0].doubleXp, false);
  const oldLog = store.normalizeState({
    version: 1,
    routines: [{ title: '옛 루틴' }],
    dailyLogs: { '2026-12-14': { items: [{ title: '옛 항목', status: 'done' }] } },
  }).dailyLogs['2026-12-14'];
  assert.equal(oldLog.items[0].doubleXp, false);
});

t('가방 되팔기: 구매가 100% 환불, 수량 1개 차감, 0개일 때 방어', () => {
  const st = store.createDefaultState();
  st.coins = 0;
  shop.addBagItem(st, 'candy', 2);
  const res = shop.sellItem(st, 'candy');
  assert.equal(res.ok, true);
  assert.equal(res.refund, 60, '이상한 사탕 60 🪙 전액');
  assert.equal(st.coins, 60);
  assert.equal(shop.bagCount(st, 'candy'), 1);

  assert.equal(shop.sellItem(st, 'candy').refund, 60);
  assert.equal(shop.bagCount(st, 'candy'), 0);
  assert.equal(st.coins, 120);

  const empty = shop.sellItem(st, 'candy');
  assert.equal(empty.ok, false);
  assert.equal(empty.reason, 'empty');
  assert.equal(st.coins, 120, '못 팔면 코인이 늘지 않는다');

  shop.addBagItem(st, 'eggGreat', 1);
  assert.equal(shop.sellItem(st, 'eggGreat').refund, 150);
  assert.equal(st.coins, 270);

  /* 빛나는 부적은 보유 중일 때만 팔 수 있고, 팔면 보유 플래그가 꺼진다 */
  assert.equal(shop.sellItem(st, 'charm').ok, false);
  st.shinyCharm = true;
  const charm = shop.sellItem(st, 'charm');
  assert.equal(charm.ok, true);
  assert.equal(charm.refund, 400);
  assert.equal(st.shinyCharm, false);
  assert.equal(st.coins, 670);
});

console.log(results.join('\n'));
console.log(results.every((r) => r.startsWith('✅')) ? '\nALL PASS' : '\nSOME FAILED');