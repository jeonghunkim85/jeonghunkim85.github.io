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
  assert.equal(st.pokemon.pokedex.length, 1);
  assert.equal(st.pokemon.pokedex[0].speciesId, 4);
  assert.equal(st.pokemon.pokedex[0].graduatedAt, '2026-12-13');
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

console.log(results.join('\n'));
console.log(results.every((r) => r.startsWith('✅')) ? '\nALL PASS' : '\nSOME FAILED');
