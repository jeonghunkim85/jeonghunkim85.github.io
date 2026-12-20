// 도감 마일스톤 보너스·인스턴트 할 일 2배 XP 자체 점검(개발용): node test/milestone.test.mjs
import assert from 'node:assert';
import * as store from '../js/store.js';
import * as game from '../js/game.js';
import * as shop from '../js/shop.js';
import * as history from '../js/history.js';

const results = [];
function t(name, fn) {
  try { fn(); results.push(`✅ ${name}`); } catch (e) { results.push(`❌ ${name} — ${e.message}`); process.exitCode = 1; }
}

/** 도감 항목 n개를 가진 세이브 — speciesId 1..n (이로치는 n+1000) */
function withDex(n, opts = {}) {
  const st = store.createDefaultState();
  st.meta.activeDate = '2026-12-18';
  for (let i = 0; i < n; i += 1) {
    const sid = i + 1;
    st.pokemon.pokedex.push({
      key: `${sid}`, id: `dx${sid}`, speciesId: sid, dexNo: sid, name: `포켓몬${sid}`,
      finalId: sid, isShiny: false, nature: '명랑', generation: 1, hatchedAt: '2026-12-18',
      graduatedAt: null, lastGraduatedAt: null, chainIds: [sid], names: [`포켓몬${sid}`],
      count: 1, stage: 1, stageCount: 1, firstSeenAt: '2026-12-18', lastSeenAt: '2026-12-18', source: 'hatch',
    });
  }
  if (opts.unit !== undefined) st.settings.dexMilestoneUnit = opts.unit;
  if (opts.coins !== undefined) st.settings.dexMilestoneCoins = opts.coins;
  return st;
}

/** 도감 필드가 없던 예전 세이브(새 기능 이전)를 만든다 */
function legacySave(n) {
  const raw = JSON.parse(JSON.stringify(store.buildExport(withDex(n))));
  delete raw.dexMilestone;
  delete raw.settings.dexMilestoneUnit;
  delete raw.settings.dexMilestoneCoins;
  return raw;
}

function addDex(st, n) {
  for (let i = 0; i < n; i += 1) {
    const sid = 5000 + st.pokemon.pokedex.length;
    st.pokemon.pokedex.push({
      key: `${sid}`, id: `dx${sid}`, speciesId: sid, dexNo: sid, name: `새포켓몬${sid}`,
      finalId: sid, isShiny: false, nature: '명랑', generation: 1, hatchedAt: '2026-12-18',
      graduatedAt: null, lastGraduatedAt: null, chainIds: [sid], names: [`새포켓몬${sid}`],
      count: 1, stage: 1, stageCount: 1, firstSeenAt: '2026-12-18', lastSeenAt: '2026-12-18', source: 'hatch',
    });
  }
}

t('기본값: 단위 10마리·보너스 200코인, 기준점 0', () => {
  const st = store.createDefaultState();
  assert.equal(st.settings.dexMilestoneUnit, 10);
  assert.equal(st.settings.dexMilestoneCoins, 200);
  assert.equal(st.dexMilestone.reached, 0);
  assert.deepEqual(shop.dexMilestoneConfig(st), { unit: 10, coins: 200 });
});

t('기존 세이브 마이그레이션: 도감 27마리(필드 없음) → 기준 20으로 잡히고 소급 지급 없음', () => {
  const raw = JSON.parse(JSON.stringify(store.buildExport(withDex(27))));
  delete raw.dexMilestone;
  delete raw.settings.dexMilestoneUnit;
  delete raw.settings.dexMilestoneCoins;
  raw.coins = 123;
  const st = store.normalizeState(raw);
  assert.equal(st.settings.dexMilestoneUnit, 10);
  assert.equal(st.settings.dexMilestoneCoins, 200);
  assert.equal(st.dexMilestone.reached, 20);
  const res = shop.reconcileDexMilestone(st);
  assert.equal(res.granted, 0, '기존 세이브에는 소급 지급하지 않는다');
  assert.equal(st.coins, 123);
  assert.equal(st.dexMilestone.reached, 20);
});

t('도감이 새 단위(30마리)를 넘으면 +200 코인·기록·토스트 정보를 돌려준다', () => {
  const st = store.normalizeState(legacySave(27));
  st.coins = 100;
  assert.equal(st.dexMilestone.reached, 20);
  addDex(st, 2); // 29 — 아직 아님
  assert.equal(shop.reconcileDexMilestone(st).granted, 0);
  addDex(st, 1); // 30
  const res = shop.reconcileDexMilestone(st);
  assert.equal(res.granted, 200);
  assert.equal(res.coins, 200);
  assert.deepEqual(res.milestones, [30]);
  assert.equal(st.coins, 300);
  assert.equal(st.dexMilestone.reached, 30);
  // 기록에 남는다
  const rec = st.history[0];
  assert.equal(rec.kind, 'item_get');
  assert.equal(rec.coins, 200);
  assert.equal(rec.source, 'dex_milestone');
  assert.match(rec.name, /도감 30마리 달성/);
  // 같은 상태로 다시 부르면 중복 지급 없음
  assert.equal(shop.reconcileDexMilestone(st).granted, 0);
  assert.equal(st.coins, 300);
  assert.equal(st.history.length, 1);
});

t('한 번에 여러 단위를 넘으면 단위마다 차례로 지급한다(10·20 → +400)', () => {
  const st = store.createDefaultState();
  addDex(st, 25);
  const res = shop.reconcileDexMilestone(st);
  assert.equal(res.granted, 400);
  assert.deepEqual(res.milestones, [10, 20]);
  assert.equal(st.coins, 400);
  assert.equal(st.dexMilestone.reached, 20);
  assert.equal(st.history.length, 2);
  assert.ok(st.history.some((e) => e.name.includes('도감 10마리')));
  assert.ok(st.history.some((e) => e.name.includes('도감 20마리')));
});

t('보너스 코인 0이면 꺼짐 — 지급 없이 기준만 옮기고, 다시 켜도 소급 없음', () => {
  const st = store.createDefaultState();
  st.settings.dexMilestoneCoins = 0;
  addDex(st, 12);
  assert.equal(shop.reconcileDexMilestone(st).granted, 0);
  assert.equal(st.coins, 0);
  assert.equal(st.dexMilestone.reached, 10);
  // 다시 켜면 현재(12) 이하 기준(10)으로 맞춰 두고 다음 20부터
  shop.setDexMilestoneSettings(st, { coins: 200 });
  assert.equal(st.dexMilestone.reached, 10);
  assert.equal(shop.reconcileDexMilestone(st).granted, 0);
  addDex(st, 8); // 20
  const res = shop.reconcileDexMilestone(st);
  assert.equal(res.granted, 200);
  assert.deepEqual(res.milestones, [20]);
  assert.equal(st.coins, 200);
});

t('단위를 바꾸면 현재 도감 이하 기준으로 다시 맞춘다(소급 폭주 없음)', () => {
  const st = withDex(23);
  st.settings.dexMilestoneUnit = 10;
  st.dexMilestone.reached = 20;
  // 10 → 15 : 현재 23 → 기준 15. 15마리 마일스톤을 소급해 주지 않는다
  shop.setDexMilestoneSettings(st, { unit: 15 });
  assert.equal(st.dexMilestone.reached, 15);
  assert.equal(st.coins, 0);
  assert.equal(shop.reconcileDexMilestone(st).granted, 0);
  addDex(st, 7); // 30 = 15*2
  const res = shop.reconcileDexMilestone(st);
  assert.equal(res.granted, 200);
  assert.deepEqual(res.milestones, [30]);
  // 15 → 5 : 현재 30 → 기준 30(이미 지난 5·10·15·20·25는 소급하지 않는다)
  shop.setDexMilestoneSettings(st, { unit: 5 });
  assert.equal(st.dexMilestone.reached, 30);
  addDex(st, 4); // 34 — 아직 35 아님
  assert.equal(shop.reconcileDexMilestone(st).granted, 0);
  addDex(st, 1); // 35
  const res2 = shop.reconcileDexMilestone(st);
  assert.deepEqual(res2.milestones, [35]);
  assert.equal(res2.granted, 200);
});

t('다른 기기에서 단위가 바뀐 세이브(기준이 단위의 배수가 아님)는 소급 없이 현재 기준으로 맞춘다', () => {
  const st = withDex(23);
  st.settings.dexMilestoneUnit = 15;
  st.dexMilestone.reached = 20; // 10마리 단위 시절 값
  const res = shop.reconcileDexMilestone(st);
  assert.equal(res.granted, 0);
  assert.equal(st.dexMilestone.reached, 15);
  assert.equal(st.coins, 0);
});

t('이로치는 도감 카운트(별도 항목)와 같이 한 마리씩 센다', () => {
  const st = store.createDefaultState();
  addDex(st, 9);
  st.pokemon.pokedex.push({
    key: '1-s', id: 'dxs', speciesId: 1, dexNo: 1, name: '이상해씨', finalId: 1, isShiny: true,
    nature: '명랑', generation: 1, hatchedAt: '2026-12-18', graduatedAt: null, lastGraduatedAt: null,
    chainIds: [1], names: ['이상해씨'], count: 1, stage: 1, stageCount: 1,
    firstSeenAt: '2026-12-18', lastSeenAt: '2026-12-18', source: 'hatch',
  });
  assert.equal(shop.dexCount(st), 10);
  const res = shop.reconcileDexMilestone(st);
  assert.deepEqual(res.milestones, [10]);
  assert.equal(st.coins, 200);
});

t('설정값 보정과 내보내기/불러오기 왕복', () => {
  const st = store.createDefaultState();
  st.settings.dexMilestoneUnit = 'abc';
  st.settings.dexMilestoneCoins = -5;
  let n = store.normalizeState(JSON.parse(JSON.stringify(store.buildExport(st))));
  assert.equal(n.settings.dexMilestoneUnit, 10);
  assert.equal(n.settings.dexMilestoneCoins, 0);
  st.settings.dexMilestoneUnit = 25;
  st.settings.dexMilestoneCoins = 500;
  st.dexMilestone.reached = 25;
  const exp = store.buildExport(st);
  assert.deepEqual(exp.dexMilestone, { reached: 25 });
  assert.equal(exp.settings.dexMilestoneUnit, 25);
  assert.equal(exp.settings.dexMilestoneCoins, 500);
  const v = store.validateSave(JSON.parse(JSON.stringify(exp)));
  assert.equal(v.ok, true);
  assert.equal(v.normalized.dexMilestone.reached, 25);
  assert.equal(v.normalized.settings.dexMilestoneUnit, 25);
  assert.equal(v.normalized.settings.dexMilestoneCoins, 500);
  // 잘못된 범위는 보이는 대로 보정
  const bad = store.normalizeState({ version: 1, settings: { dexMilestoneUnit: 999, dexMilestoneCoins: 999999 }, pokemon: { pokedex: [] } });
  assert.equal(bad.settings.dexMilestoneUnit, 100);
  assert.equal(bad.settings.dexMilestoneCoins, 10000);
});

t('인스턴트 할 일 2배 XP — addAdHoc(doubleXp) 는 XP·코인을 2배로 계산한다', () => {
  const st = store.createDefaultState();
  const key = st.meta.activeDate;
  st.meta.activeDate = '2026-12-18';
  game.ensureTodayLog(st, '2026-12-18');
  const log = st.dailyLogs['2026-12-18'];
  const item = game.addAdHoc(st, { title: '스쿼트 50개', emoji: '🏋️', doubleXp: true });
  assert.equal(item.doubleXp, true);
  const s0 = game.dayStats(st, '2026-12-18');
  assert.equal(s0.total, 6);
  const baseXp = s0.per;
  const round1 = (x) => Math.round(x * 10) / 10;
  const target = log.items.find((i) => i.id === item.id);
  assert.equal(target.xpMax, round1(baseXp * 2), `2배 XP 여야 함: ${target.xpMax} vs ${baseXp * 2}`);
  target.status = 'done';
  const s1 = game.dayStats(st, '2026-12-18');
  assert.equal(target.xpEarned, round1(baseXp * 2));
  const sum = game.summarize(st, log);
  assert.ok(sum.xp > 0);
  // 코인도 2배 XP 만큼(1 XP = 1 코인) 쌓인다
  const coins = shop.reconcileCoins(st);
  assert.equal(coins.gained, Math.round(s1.xpEarned));
  // basic (non-double) ad hoc is not doubled
  const plain = game.addAdHoc(st, { title: '물 마시기', emoji: '💧' });
  assert.equal(plain.doubleXp, false);
  // 이월돼도 doubleXp 가 유지된다
  const carried = game.buildLog(st, '2026-12-19', [item]);
  const carriedItem = carried.items.find((i) => i.isAdHoc && i.title === '스쿼트 50개');
  assert.ok(carriedItem);
  assert.equal(carriedItem.doubleXp, true);
  assert.equal(carriedItem.carryOver, true);
});

t('history.normalizeHistory 는 도감 마일스톤 기록(source=dex_milestone)을 보존한다', () => {
  const st = store.createDefaultState();
  addDex(st, 10);
  shop.reconcileDexMilestone(st);
  const back = history.normalizeHistory(JSON.parse(JSON.stringify(st.history)));
  assert.equal(back.length, 1);
  assert.equal(back[0].coins, 200);
  assert.equal(back[0].source, 'dex_milestone');
  assert.equal(history.entrySummary(back[0]).includes('+200 🪙'), true);
});

t('v1.6.4 — 도감 마일스톤 알림 문구: 단위마다 "🎉 도감 N마리 달성! +코인 🪙", 코인 0이면 없음', () => {
  const one = shop.dexMilestoneMessages({ milestones: [10], coins: 200, granted: 200 });
  assert.deepEqual(one, ['🎉 도감 10마리 달성! +200 🪙']);
  // 한 번에 여러 단위를 건너뛰면 오름차순으로 한 줄씩
  const many = shop.dexMilestoneMessages({ milestones: [20, 10], coins: 150, granted: 300 });
  assert.deepEqual(many, ['🎉 도감 10마리 달성! +150 🪙', '🎉 도감 20마리 달성! +150 🪙']);
  // 지급이 없으면(코인 0·빈 목록) 알리지 않는다
  assert.deepEqual(shop.dexMilestoneMessages({ milestones: [], coins: 200, granted: 0 }), []);
  assert.deepEqual(shop.dexMilestoneMessages({ milestones: [10], coins: 0, granted: 0 }), []);
  assert.deepEqual(shop.dexMilestoneMessages(null), []);
  // 실제 정산 결과와 이어서 쓴다
  const st = store.createDefaultState();
  addDex(st, 20);
  const res = shop.reconcileDexMilestone(st);
  assert.deepEqual(shop.dexMilestoneMessages(res), [
    '🎉 도감 10마리 달성! +200 🪙',
    '🎉 도감 20마리 달성! +200 🪙',
  ]);
});

const fails = results.filter((l) => l.startsWith('❌')).length;
console.log(results.join('\n'));
console.log(`\n${results.length - fails}/${results.length} 통과`);
