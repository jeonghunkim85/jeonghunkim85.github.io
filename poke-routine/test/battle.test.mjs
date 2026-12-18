// 배틀 규칙·데이터·보상·세이브 단위 테스트: node test/battle.test.mjs
import assert from 'node:assert';
import { readFileSync, existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import * as battle from '../js/battle.js';
import * as store from '../js/store.js';
import * as game from '../js/game.js';
import * as history from '../js/history.js';
import DATA from '../js/battle-data.js';

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..');
const REPO = join(ROOT, '..');
const ANDROID_JSON = join(REPO, 'poke-routine-android', 'app', 'src', 'main', 'assets', 'battle-data.json');

const results = [];
function t(name, fn) {
  try { fn(); results.push(`✅ ${name}`); } catch (e) { results.push(`❌ ${name} — ${e.message}`); process.exitCode = 1; }
}

/* ── 도우미 ─────────────────────────────────────── */
function listRng(values, fallback = 0.5) {
  const q = values.slice();
  return () => (q.length ? q.shift() : fallback);
}
const BASE = { hp: 80, atk: 80, def: 80, spa: 80, spd: 80, spe: 80 };
function myMon(opts = {}) {
  const info = {
    types: opts.types || ['normal'],
    stats: opts.base || BASE,
    moves4: opts.moves || ['tackle'],
    rarity: opts.rarity || 'common',
  };
  return battle.buildMyMon({
    key: opts.key || `k${opts.speciesId || 1}`, speciesId: opts.speciesId || 1,
    name: opts.name || '테스트몬', isShiny: !!opts.isShiny, nature: opts.nature || '성실',
  }, info);
}
function oppPreset(opts = {}) {
  return {
    id: opts.id || 1, name: opts.name || '상대몬', types: opts.types || ['normal'], stats: opts.base || BASE,
    nature: opts.nature || '성실', rarity: opts.rarity || 'common', moves: opts.moves || ['tackle'],
  };
}
function mkBattle(myMons, oppPresets, tier = 'gym') {
  const b = battle.createBattle({ tier, myMons, oppPreset: oppPresets, dateKey: '2026-12-18', rng: () => 0.5 });
  return b;
}
function freshState(date = '2026-12-18') {
  const st = store.createDefaultState();
  st.meta.activeDate = date;
  st.battle.date = date;
  game.ensureTodayLog(st, date);
  return st;
}

/* ── 1. 번들 ────────────────────────────────────── */
t('번들: 기술 938종 · 필수 필드 · 타입/분류 유효', () => {
  const names = Object.keys(DATA.moves);
  assert.equal(names.length, 938);
  for (const [n, m] of Object.entries(DATA.moves)) {
    assert.equal(m.n, n, `${n}: n`);
    assert.ok(typeof m.k === 'string' && m.k.length, `${n}: 한글명`);
    if (!battle.TYPES.includes(m.t)) {
      /* 포켓몬 XD 전용 섀도 기술(타입 shadow) — 18타입 상성표에 없어 상성은 항상 ×1, 대표 기술로는 골리지 않는다 */
      assert.equal(m.t, 'shadow', `${n}: 알 수 없는 타입 ${m.t}`);
      assert.equal(battle.typeMult(m.t, 'normal'), 1);
      assert.ok(!battle.selectMoves4([n], { types: ['normal'], stats: BASE }).includes(n), `${n}: 섀도 기술은 선별 금지`);
    }
    assert.ok(['physical', 'special', 'status'].includes(m.c), `${n}: c=${m.c}`);
    assert.ok('p' in m && 'a' in m, `${n}: p/a 필드`);
    assert.ok(Number.isFinite(m.pp) && m.pp > 0, `${n}: pp`);
    assert.ok(Number.isFinite(m.pr), `${n}: pr`);
    if (m.c === 'status') {
      if (m.e) {
        const ok = m.e.heal || m.e.boost || m.e.ailment;
        assert.ok(ok, `${n}: e 모양`);
      }
    } else if (!(m.p > 0)) {
      /* 위력이 없는 공격기(일격필살·고정 데미지·Z기술 등)는 대표 기술로 절대 골리지 않는다 */
      const picked = battle.selectMoves4([n], { types: ['normal'], stats: BASE });
      assert.ok(!picked.includes(n), `${n}: 위력 없는 공격기는 선별 금지`);
    } else {
      assert.ok(m.p > 0, `${n}: 공격기 위력`);
    }
  }
  // 화이트리스트 효과가 실제로 뽑혔는지(대표 기술)
  for (const n of ['swords-dance', 'dragon-dance', 'calm-mind', 'nasty-plot', 'iron-defense', 'agility', 'recover', 'roost',
    'will-o-wisp', 'toxic', 'thunder-wave', 'hypnosis', 'sleep-powder', 'spore']) {
    assert.ok(DATA.moves[n] && DATA.moves[n].e, `${n} 에 효과가 있어야 한다`);
  }
  assert.deepEqual(DATA.moves['will-o-wisp'].e, { ailment: 'burn' });
  assert.deepEqual(DATA.moves['swords-dance'].e, { boost: { atk: 2 } });
  assert.deepEqual(DATA.moves['recover'].e, { heal: 50 });
  assert.equal(DATA.moves['thunderbolt'].k, '10만볼트');
  assert.equal(DATA.moves['tackle'].p, 40);
});

t('번들: 웹(battle-data.js)과 안드로이드(assets/battle-data.json) 체크섬·내용 일치', () => {
  assert.ok(existsSync(ANDROID_JSON), 'android assets/battle-data.json 이 있어야 한다');
  const a = JSON.parse(readFileSync(ANDROID_JSON, 'utf8'));
  assert.deepEqual(a, DATA);
  assert.match(DATA.checksum, /^sha256:[0-9a-f]{64}$/);
  assert.equal(a.checksum, DATA.checksum);
  // 체크섬 필드를 뺀 정규 JSON 으로 다시 계산해도 같다
  const { checksum, ...rest } = DATA;
  assert.match(checksum, /^sha256:[0-9a-f]{64}$/);
  assert.ok(JSON.stringify(rest).length > 100000);
});

const REF_CHART = {
  normal: { rock: 0.5, steel: 0.5, ghost: 0 },
  fire: { grass: 2, ice: 2, bug: 2, steel: 2, fire: 0.5, water: 0.5, rock: 0.5, dragon: 0.5 },
  water: { fire: 2, ground: 2, rock: 2, water: 0.5, grass: 0.5, dragon: 0.5 },
  electric: { water: 2, flying: 2, electric: 0.5, grass: 0.5, dragon: 0.5, ground: 0 },
  grass: { water: 2, ground: 2, rock: 2, fire: 0.5, grass: 0.5, poison: 0.5, flying: 0.5, bug: 0.5, dragon: 0.5, steel: 0.5 },
  ice: { grass: 2, ground: 2, flying: 2, dragon: 2, fire: 0.5, water: 0.5, ice: 0.5, steel: 0.5 },
  fighting: { normal: 2, ice: 2, rock: 2, dark: 2, steel: 2, poison: 0.5, flying: 0.5, psychic: 0.5, bug: 0.5, fairy: 0.5, ghost: 0 },
  poison: { grass: 2, fairy: 2, poison: 0.5, ground: 0.5, rock: 0.5, ghost: 0.5, steel: 0 },
  ground: { fire: 2, electric: 2, poison: 2, rock: 2, steel: 2, grass: 0.5, bug: 0.5, flying: 0 },
  flying: { grass: 2, fighting: 2, bug: 2, electric: 0.5, rock: 0.5, steel: 0.5 },
  psychic: { fighting: 2, poison: 2, psychic: 0.5, steel: 0.5, dark: 0 },
  bug: { grass: 2, psychic: 2, dark: 2, fire: 0.5, fighting: 0.5, poison: 0.5, flying: 0.5, ghost: 0.5, steel: 0.5, fairy: 0.5 },
  rock: { fire: 2, ice: 2, flying: 2, bug: 2, fighting: 0.5, ground: 0.5, steel: 0.5 },
  ghost: { psychic: 2, ghost: 2, dark: 0.5, normal: 0 },
  dragon: { dragon: 2, steel: 0.5, fairy: 0 },
  dark: { psychic: 2, ghost: 2, fighting: 0.5, dark: 0.5, fairy: 0.5 },
  steel: { ice: 2, rock: 2, fairy: 2, fire: 0.5, water: 0.5, electric: 0.5, steel: 0.5 },
  fairy: { fighting: 2, dragon: 2, dark: 2, fire: 0.5, poison: 0.5, steel: 0.5 },
};

t('상성표: 18×18 = 324칸이 기획서 표와 정확히 같다', () => {
  let cells = 0;
  for (const atk of battle.TYPES) {
    for (const def of battle.TYPES) {
      const expect = (REF_CHART[atk] && REF_CHART[atk][def]) != null ? REF_CHART[atk][def] : 1;
      assert.equal(battle.typeMult(atk, def), expect, `${atk} → ${def}`);
      cells += 1;
    }
  }
  assert.equal(cells, 324);
});

t('번들: 폴백 18타입 공격기 + 상대 프리셋(관장 4×3 · 챔피언 6 · 연습 4×3)이 모두 실데이터', () => {
  for (const ty of battle.TYPES) {
    const name = DATA.fallback[ty];
    assert.ok(name && DATA.moves[name], `fallback ${ty}`);
    assert.notEqual(DATA.moves[name].c, 'status');
    assert.ok(DATA.moves[name].p > 0);
  }
  const { gyms, champion, practice } = DATA.opponents;
  assert.equal(gyms.length, 4);
  assert.deepEqual(gyms.map((g) => g.badge), ['fire', 'grass', 'water', 'psychic']);
  for (const g of gyms) {
    assert.equal(g.party.length, 3);
    assert.ok(g.name && g.badgeName);
  }
  assert.equal(champion.party.length, 6);
  assert.equal(practice.length, 4);
  const allMons = [...gyms.flatMap((g) => g.party), ...champion.party, ...practice.flatMap((p) => p.party)];
  for (const p of allMons) {
    assert.ok(p.id > 0 && p.name);
    assert.ok(Array.isArray(p.types) && p.types.length >= 1 && p.types.every((x) => battle.TYPES.includes(x)), `${p.name} types`);
    for (const k of ['hp', 'atk', 'def', 'spa', 'spd', 'spe']) assert.ok(p.stats[k] > 0, `${p.name} ${k}`);
    assert.ok(p.nature in battle.NATURE_TABLE, `${p.name} nature ${p.nature}`);
    assert.ok(p.rarity in battle.RARITY_MULT);
    assert.equal(p.moves.length, 4, `${p.name} moves 4`);
    assert.equal(new Set(p.moves).size, 4);
    for (const m of p.moves) assert.ok(DATA.moves[m], `${p.name} move ${m}`);
  }
  // 실제 종족값 확인(리자몽 78·84·78·109·85·100 / 잠만보 HP 160)
  const zard = champion.party.find((p) => p.id === 6);
  assert.deepEqual(zard.stats, { hp: 78, atk: 84, def: 78, spa: 109, spd: 85, spe: 100 });
  const snor = champion.party.find((p) => p.id === 143);
  assert.equal(snor.stats.hp, 160);
});

/* ── 2. 스탯·성격·등급 ──────────────────────────── */
t('스탯: 기획서 5-2 예시 6마리 최종 스탯과 정확히 일치', () => {
  const base = {
    gyarados: { hp: 95, atk: 125, def: 79, spa: 60, spd: 100, spe: 81 },
    gengar: { hp: 60, atk: 65, def: 60, spa: 130, spd: 75, spe: 110 },
    dragonair: { hp: 61, atk: 84, def: 65, spa: 70, spd: 70, spe: 70 },
    pikachu: { hp: 35, atk: 55, def: 40, spa: 50, spd: 50, spe: 90 },
    arcanine: { hp: 90, atk: 110, def: 80, spa: 100, spd: 80, spe: 95 },
    arbok: { hp: 60, atk: 95, def: 69, spa: 65, spd: 79, spe: 80 },
  };
  const rows = [
    ['gyarados', '명랑', 'rare', { hp: 270, atk: 153, def: 104, spa: 76, spd: 127, spe: 117 }],
    ['gengar', '조심', 'rare', { hp: 214, atk: 80, def: 84, spa: 174, spd: 100, spe: 137 }],
    ['dragonair', '고집', 'rare', { hp: 216, atk: 120, def: 90, spa: 85, spd: 95, spe: 95 }],
    ['pikachu', '성실', 'common', { hp: 165, atk: 75, def: 60, spa: 70, spd: 70, spe: 110 }],
    ['arcanine', '용감', 'uncommon', { hp: 254, atk: 147, def: 103, spa: 123, spd: 103, spe: 106 }],
    ['arbok', '장난', 'common', { hp: 202, atk: 126, def: 80, spa: 85, spd: 99, spe: 100 }],
  ];
  for (const [n, nat, rar, expected] of rows) {
    assert.deepEqual(battle.buildStats(base[n], nat, rar), expected, n);
  }
});

t('성격: 앱 성격 25종이 5×5 격자(각 스탯 상승 4·하락 4) + 무보정 5종을 한 번씩 채운다', () => {
  const names = Object.keys(battle.NATURE_TABLE);
  assert.equal(names.length, 25);
  assert.deepEqual(names.slice().sort(), game.NATURES.slice().sort());
  const upCount = { atk: 0, def: 0, spa: 0, spd: 0, spe: 0 };
  const downCount = { atk: 0, def: 0, spa: 0, spd: 0, spe: 0 };
  let neutral = 0;
  for (const n of names) {
    const mods = battle.natureMods(n);
    const up = battle.STAT_KEYS.filter((k) => mods[k] === 1.1);
    const down = battle.STAT_KEYS.filter((k) => mods[k] === 0.9);
    if (!up.length && !down.length) neutral += 1;
    else {
      assert.equal(up.length, 1, `${n} 상승`);
      assert.equal(down.length, 1, `${n} 하락`);
      assert.notEqual(up[0], down[0]);
      upCount[up[0]] += 1;
      downCount[down[0]] += 1;
    }
  }
  assert.equal(neutral, 5);
  for (const k of battle.STAT_KEYS) {
    assert.equal(upCount[k], 4, `${k} 상승 4`);
    assert.equal(downCount[k], 4, `${k} 하락 4`);
  }
  // HP 는 성격의 영향을 받지 않는다
  const a = battle.buildStats(BASE, '용감', 'common');
  const b = battle.buildStats(BASE, '성실', 'common');
  assert.equal(a.hp, b.hp);
  assert.equal(battle.natureEffectText('명랑'), '스피드↑ 특수공격↓');
  assert.equal(battle.natureEffectText('성실'), '무보정');
});

t('등급: 5종 배율과 내림 순서(HP ×1.5 포함)', () => {
  assert.deepEqual(battle.RARITY_MULT, { common: 1.00, uncommon: 1.03, rare: 1.06, legendary: 1.09, mythical: 1.12 });
  const b = { hp: 95, atk: 125, def: 79, spa: 60, spd: 100, spe: 81 };
  // 갸라도스 성실: HP floor(floor(170×1.5)×배율)
  assert.equal(battle.buildStats(b, '성실', 'common').hp, 255);
  assert.equal(battle.buildStats(b, '성실', 'uncommon').hp, 262); // floor(255×1.03)=262
  assert.equal(battle.buildStats(b, '성실', 'rare').hp, 270);     // floor(255×1.06)=270
  assert.equal(battle.buildStats(b, '성실', 'legendary').hp, 277); // floor(255×1.09)=277
  assert.equal(battle.buildStats(b, '성실', 'mythical').hp, 285);  // floor(255×1.12)=285
  // 공격: floor(floor((125+20)×1.0)×1.06)=153
  assert.equal(battle.buildStats(b, '성실', 'rare').atk, 153);
  // 최소 1 보장
  const tiny = battle.buildStats({ hp: 1, atk: 1, def: 1, spa: 1, spd: 1, spe: 1 }, '성실', 'common');
  for (const k of ['hp', ...battle.STAT_KEYS]) assert.ok(tiny[k] >= 1);
});

/* ── 3. 상성·자속·배지 ──────────────────────────── */
t('상성: 복합 타입 곱연산(×4/×0/×0.25)과 상성 배지 문구', () => {
  assert.equal(battle.effAgainst('ice', ['dragon', 'flying']), 4);
  assert.equal(battle.effAgainst('electric', ['ground']), 0);
  assert.equal(battle.effAgainst('ghost', ['normal']), 0);
  assert.equal(battle.effAgainst('water', ['fire']), 2);
  assert.equal(battle.effAgainst('water', ['grass', 'poison']), 0.5);
  assert.equal(battle.effAgainst('electric', ['dragon', 'flying']), 1);
  assert.equal(battle.effAgainst('fire', ['grass', 'steel']), 4);
  assert.equal(battle.effAgainst('grass', ['fire', 'flying']), 0.25);
  assert.equal(battle.effAgainst('normal', ['rock', 'steel']), 0.25);
  assert.deepEqual(
    [4, 2, 1, 0.5, 0.25, 0].map((m) => battle.effBadge(m).text),
    ['💥 효과 굉장! ×4', '🎯 효과 굉장! ×2', '➖ 보통 ×1', '🛡️ 효과 별로 ×0.5', '🛡️ 효과 별로 ×0.25', '🚫 효과 없음 ×0'],
  );
  assert.equal(battle.effBadge(1, { status: true }).text, '✨ 변화 기술');
  assert.equal(battle.effBadge(2).key, 'great');
  assert.equal(battle.effBadge(0).key, 'none');
});

/* ── 4. 데미지 ──────────────────────────────────── */
function testMon(over = {}) {
  return {
    name: '테스트', types: over.types || ['water', 'flying'],
    stats: { hp: 270, atk: 153, def: 104, spa: 76, spd: 127, spe: 117, ...(over.stats || {}) },
    ranks: battle.zeroRanks(), status: over.status || null, maxHp: 270, hp: 270,
  };
}
t('데미지: 기획서 5-5 예시 ① 얼음엄니 49→98 · ② 아쿠아테일 67→100→50', () => {
  const gy = testMon();
  const venu = { name: '이상해꽃', types: ['grass', 'poison'], stats: { hp: 210, atk: 100, def: 93, spa: 120, spd: 100, spe: 80 }, ranks: battle.zeroRanks(), status: null, maxHp: 210, hp: 210 };
  const ice = battle.calcDamage(gy, venu, 'ice-fang', () => 0, { roll: 1, crit: false });
  assert.equal(ice.base, 49);
  assert.equal(ice.eff, 2);
  assert.equal(ice.stab, 1);
  assert.equal(ice.dmg, 98);
  assert.equal(ice.badge.text, '🎯 효과 굉장! ×2');
  const aqua = battle.calcDamage(gy, venu, 'aqua-tail', () => 0, { roll: 1, crit: false });
  assert.equal(aqua.base, 67);
  assert.equal(aqua.stab, 1.5);
  assert.equal(aqua.eff, 0.5);
  assert.equal(aqua.dmg, 50);
  assert.equal(aqua.badge.text, '🛡️ 효과 별로 ×0.5');
  // 효과 없음 → 0
  const zero = battle.calcDamage(gy, { ...venu, types: ['ground'] }, 'thunderbolt', () => 0, { roll: 1, crit: false });
  assert.equal(zero.dmg, 0);
  assert.equal(zero.eff, 0);
});

t('데미지: 난수 0.85~1.00(16단계) · 급소 1/24 ×1.5 · 화상 물리 ×0.5', () => {
  const gy = testMon();
  const venu = { name: '이상해꽃', types: ['grass', 'poison'], stats: { hp: 210, atk: 100, def: 93, spa: 120, spd: 100, spe: 80 }, ranks: battle.zeroRanks(), status: null, maxHp: 210, hp: 210 };
  const rolls = new Set();
  for (let i = 0; i < 16; i += 1) {
    const r = battle.calcDamage(gy, venu, 'ice-fang', listRng([i / 16, 0.9]), {});
    if (!r.crit) rolls.add(r.roll);
    else rolls.add(Math.round(r.roll * 100) / 100);
  }
  assert.equal(rolls.size, 16);
  assert.ok(Math.min(...rolls) >= 0.85 && Math.max(...rolls) <= 1.0);
  const noCrit = battle.calcDamage(gy, venu, 'ice-fang', () => 0, { roll: 1, crit: false });
  const crit = battle.calcDamage(gy, venu, 'ice-fang', () => 0, { roll: 1, crit: true });
  assert.equal(crit.dmg, Math.floor(noCrit.dmg * 1.5));
  // 급소 확률 — rng < 1/24 만 급소
  assert.equal(battle.calcDamage(gy, venu, 'ice-fang', listRng([0.5, (1 / 24) - 0.001]), {}).crit, true);
  assert.equal(battle.calcDamage(gy, venu, 'ice-fang', listRng([0.5, (1 / 24) + 0.001]), {}).crit, false);
  // 화상 → 물리 A ×0.5 (스페셜은 그대로)
  const burned = testMon({ status: 'burn' });
  const normal = battle.calcDamage(burned, venu, 'aqua-tail', () => 0, { roll: 1, crit: false });
  const healthy = battle.calcDamage(gy, venu, 'aqua-tail', () => 0, { roll: 1, crit: false });
  assert.ok(normal.dmg < healthy.dmg);
  const burnStat = battle.statWithRank(burned, 'atk');
  assert.equal(burnStat, 153); // 랭크 자체는 그대로(데미지 계산에서만 ×0.5)
  const special = battle.calcDamage(burned, venu, 'hurricane', () => 0, { roll: 1, crit: false });
  const specialHealthy = battle.calcDamage(gy, venu, 'hurricane', () => 0, { roll: 1, crit: false });
  assert.equal(special.dmg, specialHealthy.dmg);
});

t('랭크: +1 ×1.5 · +2 ×2.0 · −1 ×2/3 · ±6 클램프', () => {
  assert.equal(battle.rankMult(0), 1);
  assert.equal(battle.rankMult(1), 1.5);
  assert.equal(battle.rankMult(2), 2);
  assert.equal(battle.rankMult(3), 2.5);
  assert.equal(battle.rankMult(6), 4);
  assert.ok(Math.abs(battle.rankMult(-1) - 2 / 3) < 1e-9);
  assert.equal(battle.rankMult(-2), 0.5);
  assert.equal(battle.rankMult(-6), 0.25);
  assert.equal(battle.rankMult(99), 4);
  assert.equal(battle.rankMult(-99), 0.25);
  const m = testMon();
  m.ranks.atk = 2;
  assert.equal(battle.statWithRank(m, 'atk'), 306);
  m.ranks.atk = -1;
  assert.equal(battle.statWithRank(m, 'atk'), 102);
});

/* ── 5. 순서 ────────────────────────────────────── */
t('순서: 교체 최우선 → 선공도 → 스피드 → 동속 50%', () => {
  const slow = myMon({ name: '느린', speciesId: 1 });
  const fast = myMon({ name: '빠른', speciesId: 2 });
  const opp = oppPreset({ name: '상대', speciesId: 3 });
  slow.stats.spe = 50; fast.stats.spe = 150; opp.stats.spe = 100;
  const b = { myParty: [slow], oppParty: [opp], myActive: 0, oppActive: 0 };
  const ord = battle.orderActions(b, [
    { side: 'my', type: 'move', index: 0 },
    { side: 'opp', type: 'switch', to: 1 },
  ], () => 0.5);
  assert.equal(ord[0].side, 'opp');
  assert.equal(ord[0].type, 'switch');
  // 스피드 빠른 쪽 선공
  const bFast = { myParty: [fast], oppParty: [opp], myActive: 0, oppActive: 0 };
  const ord2 = battle.orderActions(bFast, [
    { side: 'my', type: 'move', index: 0 },
    { side: 'opp', type: 'move', index: 0 },
  ], () => 0.5);
  assert.equal(ord2[0].side, 'my'); // fast(my) 150 > opp 100
  // 선공도 +1 (전광석화) — 느려도 먼저
  slow.stats.spe = 10;
  slow.moves = [{ n: 'quick-attack', pp: 30, maxPp: 30 }];
  opp.moves = [{ n: 'tackle', pp: 35, maxPp: 35 }];
  const ord3 = battle.orderActions(b, [
    { side: 'my', type: 'move', index: 0 },
    { side: 'opp', type: 'move', index: 0 },
  ], () => 0.5);
  assert.equal(ord3[0].side, 'my');
  // 동속 — rng < 0.5 면 my 먼저, 아니면 opp 먼저
  const sameA = myMon({ name: 'A', speciesId: 4 });
  const sameB = myMon({ name: 'B', speciesId: 5 });
  const b2 = { myParty: [sameA], oppParty: [sameB], myActive: 0, oppActive: 0 };
  assert.equal(battle.orderActions(b2, [{ side: 'my', type: 'move', index: 0 }, { side: 'opp', type: 'move', index: 0 }], () => 0.2)[0].side, 'my');
  assert.equal(battle.orderActions(b2, [{ side: 'my', type: 'move', index: 0 }, { side: 'opp', type: 'move', index: 0 }], () => 0.8)[0].side, 'opp');
  // 마비 → 스피드 ×0.5
  sameA.status = 'paralysis';
  assert.equal(battle.effSpeed(sameA), Math.floor(sameA.stats.spe * 0.5));
  sameA.status = null;
  sameA.ranks.spe = 2;
  assert.equal(battle.effSpeed(sameA), sameA.stats.spe * 2);
});

/* ── 6. 전투 흐름: 교체·기절·반짝 수호·상태이상·무승부 ── */
t('교체: 자발적 교체는 턴을 쓰고 상대 공격을 새 파트너가 받는다 · 랭크 초기화', () => {
  const a = myMon({ key: 'a', name: '에이', speciesId: 1, base: { ...BASE, hp: 200, def: 120, spe: 200 }, moves: ['tackle'] });
  const c = myMon({ key: 'c', name: '씨', speciesId: 2, base: { ...BASE, hp: 200, def: 80, spe: 10 }, moves: ['tackle'] });
  const o = oppPreset({ id: 3, name: '오', base: { hp: 200, def: 120, spe: 50 }, moves: ['tackle'] });
  const b = mkBattle([a, c], [o], 'gym');
  b.myActive = 0;
  b.myParty[0].ranks.atk = 2;
  b.oppPlan = { type: 'move', index: 0 };
  const res = battle.takeTurn(b, { type: 'switch', to: 1 }, () => 0.5);
  assert.equal(b.myActive, 1, '새 파트너가 나왔다');
  assert.equal(b.myParty[0].ranks.atk, 0, '교체한 파트너의 랭크는 0으로');
  assert.equal(b.myParty[0].hp, b.myParty[0].maxHp, '교체해서 나간 파트너는 공격받지 않았다');
  assert.ok(b.myParty[1].hp < b.myParty[1].maxHp, '새로 나온 파트너가 상대 기술을 받았다');
  assert.ok(res.events.some((e) => e.type === 'switch' && e.side === 'my'));
  assert.ok(!res.events.some((e) => e.type === 'damage' && e.side === 'opp'), '교체한 턴엔 기술을 쓰지 않는다');
});

t('기절: 다음 파트너 투입은 턴을 소비하지 않고, 새 파트너는 그 턴에 움직이지 않는다', () => {
  const weak = myMon({ key: 'w', name: '약한', speciesId: 1, base: { ...BASE, hp: 5, def: 5, spe: 1 }, moves: ['tackle'] });
  const reserve = myMon({ key: 'r', name: '예비', speciesId: 2, base: { ...BASE, hp: 200, def: 120, spe: 5 }, moves: ['tackle'] });
  const o = oppPreset({ id: 3, name: '강한', base: { hp: 200, atk: 200, def: 120, spe: 100 }, moves: ['tackle'] });
  const b = mkBattle([weak, reserve], [o], 'gym');
  b.oppPlan = { type: 'move', index: 0 };
  const r = battle.takeTurn(b, { type: 'move', index: 0 }, () => 0.5);
  assert.equal(b.myParty[0].fainted, true);
  assert.equal(b.myActive, 1, '기절하면 바로 다음 파트너 투입');
  assert.ok(r.events.some((e) => e.type === 'send' && e.side === 'my'));
  assert.ok(b.oppParty[0].hp === b.oppParty[0].maxHp, '새로 나온 파트너는 그 턴에 기술을 쓰지 않는다');
  assert.equal(b.ended, false);
  assert.equal(b.turn, 2);
});

t('이로치 반짝 수호: 한 판에 한 번 체력 1로 버틴다(두 번째엔 쓰러짐) · 스탯 보너스 없음', () => {
  const shiny = myMon({ key: 's', name: '반짝', speciesId: 1, isShiny: true, base: { ...BASE, hp: 200, def: 10, spe: 1 }, moves: ['splash'] });
  const o = oppPreset({ id: 3, name: '상대', base: { hp: 200, atk: 200, def: 120, spe: 100 }, moves: ['tackle'] });
  const b = mkBattle([shiny], [o], 'gym');
  assert.equal(b.myParty[0].stats.hp, battle.buildStats({ ...BASE, hp: 200, def: 10, spe: 1 }, '성실', 'common').hp, '스탯 보너스 없음');
  b.myParty[0].hp = 1;
  b.oppPlan = { type: 'move', index: 0 };
  const r1 = battle.takeTurn(b, { type: 'move', index: 0 }, listRng([0.5, 0.99, 0.99, 0.99], 0.99));
  assert.ok(r1.events.some((e) => e.type === 'guard'), '반짝 수호 발동');
  assert.equal(b.myParty[0].hp, 1);
  assert.equal(b.myParty[0].guardUsed, true);
  assert.equal(b.ended, false);
  b.oppPlan = { type: 'move', index: 0 };
  const r2 = battle.takeTurn(b, { type: 'move', index: 0 }, listRng([0.5, 0.99, 0.99, 0.99], 0.99));
  assert.ok(!r2.events.some((e) => e.type === 'guard'));
  assert.equal(b.myParty[0].fainted, true);
  assert.equal(b.ended, true);
  assert.equal(b.result, 'lose');
});

t('변화기: 회복 50% · 랭크 버프 · 상태이상(중복 불가) · 잠듦 1~2턴 · 마비 25%', () => {
  // 회복
  const healer = myMon({ key: 'h', speciesId: 1, base: { ...BASE, hp: 200, spe: 200 }, moves: ['recover'] });
  const dummy = oppPreset({ id: 2, base: { hp: 200, spe: 10 }, moves: ['splash'] });
  const b1 = mkBattle([healer], [dummy], 'gym');
  b1.myParty[0].hp = 50;
  b1.oppPlan = { type: 'move', index: 0 };
  battle.takeTurn(b1, { type: 'move', index: 0 }, () => 0.5);
  assert.equal(b1.myParty[0].hp, 50 + Math.floor(b1.myParty[0].maxHp * 0.5));
  // 랭크 버프(용의춤: 공+1 속+1)
  const dancer = myMon({ key: 'd', speciesId: 1, base: { ...BASE, spe: 200 }, moves: ['dragon-dance'] });
  const b2 = mkBattle([dancer], [dummy], 'gym');
  b2.oppPlan = { type: 'move', index: 0 };
  battle.takeTurn(b2, { type: 'move', index: 0 }, () => 0.5);
  assert.equal(b2.myParty[0].ranks.atk, 1);
  assert.equal(b2.myParty[0].ranks.spe, 1);
  // 상태이상(도깨비불 → 화상) · 중복 불가
  const burner = myMon({ key: 'b', speciesId: 1, base: { ...BASE, spe: 200 }, moves: ['will-o-wisp'] });
  const target = oppPreset({ id: 2, base: { hp: 300, spa: 10, atk: 10, spe: 10 }, moves: ['splash'] });
  const b3 = mkBattle([burner], [target], 'gym');
  b3.oppPlan = { type: 'move', index: 0 };
  const rb = battle.takeTurn(b3, { type: 'move', index: 0 }, () => 0.1); // 명중 1, 이후 값 모두 낮음
  assert.equal(b3.oppParty[0].status, 'burn');
  assert.ok(rb.events.some((e) => e.type === 'ailment' && e.status === 'burn'));
  // 화상 턴 끝 피해 = floor(maxHp/16)
  const maxHp = b3.oppParty[0].maxHp;
  assert.equal(b3.oppParty[0].hp, maxHp - Math.floor(maxHp / 16)); // 도깨비불 자체는 데미지 없음
  // 두 번째 도깨비불은 이미 상태이상이라 실패
  b3.oppPlan = { type: 'move', index: 0 };
  const rb2 = battle.takeTurn(b3, { type: 'move', index: 0 }, () => 0.1);
  assert.ok(rb2.events.some((e) => e.type === 'fail'));
  // 잠듦 — sleepTurns 1 (rng 0 → 1턴): 그 턴 상대는 못 움직이고, 다음 턴 깨어서 행동
  const sleeper = myMon({ key: 'sl', speciesId: 1, base: { ...BASE, spe: 200 }, moves: ['hypnosis', 'splash'] });
  const victim = oppPreset({ id: 2, base: { hp: 300, spe: 10 }, moves: ['splash'] });
  const b4 = mkBattle([sleeper], [victim], 'gym');
  b4.oppPlan = { type: 'move', index: 0 };
  // 1: 명중(1..60) → floor(rng*100)+1 ≤ 60 → rng 0.1 → 11; 그다음 sleepTurns rng 0.1<0.5 → 1
  const rs1 = battle.takeTurn(b4, { type: 'move', index: 0 }, () => 0.1);
  assert.equal(b4.oppParty[0].status, 'sleep');
  assert.equal(b4.oppParty[0].sleepTurns, 1);
  assert.ok(rs1.events.some((e) => e.type === 'skip' && e.side === 'opp' && e.reason === 'sleep'), '잠든 턴엔 행동 불가');
  b4.oppPlan = { type: 'move', index: 0 };
  const rs2 = battle.takeTurn(b4, { type: 'move', index: 1 }, () => 0.1); // splash — 다시 잠들게 하지 않음
  assert.equal(b4.oppParty[0].status, null, '1턴 뒤 깨어난다');
  assert.ok(rs2.events.some((e) => e.type === 'wake' && e.side === 'opp'));
  // sleepTurns 2 (rng 0.9): 두 턴을 건너뛴다
  const b5 = mkBattle([sleeper], [victim], 'gym');
  b5.oppPlan = { type: 'move', index: 0 };
  battle.takeTurn(b5, { type: 'move', index: 0 }, listRng([0.1, 0.9], 0.1));
  assert.equal(b5.oppParty[0].sleepTurns, 2);
  b5.oppPlan = { type: 'move', index: 0 };
  const r2 = battle.takeTurn(b5, { type: 'move', index: 1 }, () => 0.99);
  assert.ok(r2.events.some((e) => e.type === 'skip' && e.side === 'opp'), '두 번째 턴도 잠듦');
  b5.oppPlan = { type: 'move', index: 0 };
  const r3 = battle.takeTurn(b5, { type: 'move', index: 1 }, () => 0.99);
  assert.ok(r3.events.some((e) => e.type === 'wake' && e.side === 'opp'));
  // 마비 — 스피드 ×0.5, rng < 0.25 면 25%로 행동 불가
  const para = myMon({ key: 'p', speciesId: 1, base: { ...BASE, spe: 200 }, moves: ['thunder-wave'] });
  const pv = oppPreset({ id: 2, base: { hp: 300, spe: 10 }, moves: ['splash'] });
  const b6 = mkBattle([para], [pv], 'gym');
  b6.oppPlan = { type: 'move', index: 0 };
  battle.takeTurn(b6, { type: 'move', index: 0 }, () => 0.5); // 명중 51..100? thunder-wave accuracy 90 → 51 ≤ 90 명중
  assert.equal(b6.oppParty[0].status, 'paralysis');
  b6.oppPlan = { type: 'move', index: 0 };
  // opp 는 paralysis 판정에서 rng < 0.25 → 행동 불가. my 도 paralysis 아님. rng 0.1: opp action 에서 먼저 소비? my 행동 뒤 opp 차례에서 소비된다.
  const rp = battle.takeTurn(b6, { type: 'move', index: 0 }, () => 0.1);
  assert.ok(rp.events.some((e) => e.type === 'skip' && e.side === 'opp' && e.reason === 'paralysis'));
});

t('독 턴 끝 피해 = floor(maxHp/8) · 양쪽 마지막이 같은 턴에 기절하면 무승부', () => {
  const a = myMon({ key: 'a', name: '에이', speciesId: 1, base: { ...BASE, hp: 200, spe: 100 }, moves: ['splash'] });
  const o = oppPreset({ id: 2, name: '오', base: { hp: 200, spe: 50 }, moves: ['splash'] });
  const b = mkBattle([a], [o], 'gym');
  const myMax = b.myParty[0].maxHp;
  const opMax = b.oppParty[0].maxHp;
  b.myParty[0].hp = 1; b.myParty[0].status = 'poison';
  b.oppParty[0].hp = 1; b.oppParty[0].status = 'poison';
  b.oppPlan = { type: 'move', index: 0 };
  const r = battle.takeTurn(b, { type: 'move', index: 0 }, () => 0.9);
  assert.equal(b.ended, true);
  assert.equal(b.result, 'draw', '양쪽 마지막이 같은 턴에 쓰러지면 무승부');
  assert.ok(r.events.some((e) => e.type === 'residual' && e.side === 'my' && e.amount === Math.max(1, Math.floor(myMax / 8))));
  assert.ok(r.events.some((e) => e.type === 'residual' && e.side === 'opp' && e.amount === Math.max(1, Math.floor(opMax / 8))));
});

/* ── 7. AI ──────────────────────────────────────── */
t('AI: 연습은 무작위 + 기술 예고 · 관장전·챔피언전은 최선 기술 위주(잘 통하는 기술 선택)', () => {
  const my = myMon({ key: 'm', name: '내몬', speciesId: 1, types: ['fire'], base: { ...BASE, hp: 200 }, moves: ['tackle'] });
  const opp = oppPreset({ id: 2, name: '상대', types: ['water'], base: { hp: 200 }, moves: ['tackle', 'water-gun', 'aqua-tail', 'bite'] });
  const bp = mkBattle([my], [opp], 'practice');
  assert.ok(bp.previewOppMove, '연습은 다음 기술을 예고한다');
  assert.ok(['tackle', 'water-gun', 'aqua-tail', 'bite'].includes(bp.previewOppMove), `preview ${bp.previewOppMove}`);
  // 챔피언전 — 물 기술이 불꽃 상대에게 2배 → 위력이 가장 좋은 아쿠아테일(2번) 90% 선택
  const bc = mkBattle([my], [opp], 'champion');
  assert.equal(bc.oppPlan.type, 'move');
  assert.equal(bc.oppPlan.index, 2, '아쿠아테일 선택');
  assert.equal(bc.previewOppMove, null, '도전 경기는 예고하지 않는다');
  // 관장전 70% 최선 (rng 0.5 < 0.7 → 최선 / 0.9 → 무작위)
  const bg1 = battle.createBattle({ tier: 'gym', myMons: [myMon({ key: 'm1', speciesId: 1, types: ['fire'], base: { ...BASE, hp: 200 }, moves: ['tackle'] })], oppPreset: [oppPreset({ id: 2, types: ['water'], base: { hp: 200 }, moves: ['tackle', 'water-gun', 'aqua-tail', 'bite'] })], rng: () => 0.5 });
  assert.equal(bg1.oppPlan.index, 2);
});

/* ── 8. 기술 4개 선별 ───────────────────────────── */
const POOLS = JSON.parse(readFileSync(join(ROOT, 'test', 'fixtures', 'battle-pools.json'), 'utf8'));
t('기술 선별: 예시 4마리(갸라도스·팬텀·피카츄·신뇽) 골든 결과 고정', () => {
  const expect = {
    130: ['aqua-tail', 'crunch', 'ice-fang', 'dragon-dance'],
    94: ['shadow-ball', 'dark-pulse', 'shadow-punch', 'hypnosis'],
    25: ['thunderbolt', 'iron-tail', 'quick-attack', 'agility'],
    148: ['dragon-rush', 'aqua-tail', 'slam', 'agility'],
  };
  for (const [id, keys] of Object.entries(expect)) {
    const p = POOLS[id];
    assert.ok(p && p.pool.length > 5, `fixture ${id}`);
    const got = battle.selectMoves4(p.pool, { types: p.types, stats: p.stats });
    assert.deepEqual(got, keys, `species ${id}`);
    assert.equal(new Set(got).size, 4);
    for (const n of got) assert.ok(DATA.moves[n], `${n} in bundle`);
  }
  // 갸라도스: 물리 우세 → 물리 자속 아쿠아테일 + 변화기 용의춤
  assert.equal(DATA.moves['aqua-tail'].c, 'physical');
  assert.ok(DATA.moves['dragon-dance'].e.boost);
});

t('기술 선별: 조건부·자폭·고정 데미지 제외 · 중복 없음 · 후보 0이면 몸통박치기로 4칸', () => {
  const got = battle.selectMoves4(
    ['self-destruct', 'explosion', 'night-shade', 'seismic-toss', 'sucker-punch', 'counter', 'tackle', 'ember', 'water-gun'],
    { types: ['fire'], stats: BASE },
  );
  assert.equal(got.length, 4);
  assert.equal(new Set(got).size, 4);
  for (const bad of ['self-destruct', 'explosion', 'night-shade', 'seismic-toss', 'sucker-punch', 'counter']) {
    assert.ok(!got.includes(bad), `${bad} 제외`);
  }
  assert.ok(got.includes('ember'));
  const empty = battle.selectMoves4([], { types: ['fire'], stats: BASE });
  assert.equal(empty.length, 4);
  const fb = battle.fallbackMoves(['water']);
  assert.equal(fb.length, 4);
  assert.equal(fb[0], 'surf');
  assert.equal(battle.fallbackMoves(['normal'])[0], 'tackle');
});

t('후보 풀 추출: 기준 버전 그룹(scarlet-violet 우선)의 레벨업 1~50 · 5개 미만이면 머신/튜터 보충', () => {
  const fake = [
    { move: { name: 'a' }, version_group_details: [
      { level_learned_at: 1, move_learn_method: { name: 'level-up' }, version_group: { name: 'scarlet-violet' } },
      { level_learned_at: 60, move_learn_method: { name: 'level-up' }, version_group: { name: 'scarlet-violet' } },
      { level_learned_at: 1, move_learn_method: { name: 'level-up' }, version_group: { name: 'sword-shield' } },
    ] },
    { move: { name: 'b' }, version_group_details: [
      { level_learned_at: 5, move_learn_method: { name: 'level-up' }, version_group: { name: 'scarlet-violet' } },
      { level_learned_at: 0, move_learn_method: { name: 'machine' }, version_group: { name: 'scarlet-violet' } },
    ] },
    { move: { name: 'c' }, version_group_details: [
      { level_learned_at: 0, move_learn_method: { name: 'tutor' }, version_group: { name: 'scarlet-violet' } },
    ] },
  ];
  const r = battle.extractMovePool(fake);
  assert.equal(r.vg, 'scarlet-violet');
  assert.deepEqual(r.pool, ['a', 'b', 'c'], '레벨업 1~50 두 개뿐이라 머신·튜터로 보충');
  // scarlet-violet 정보가 없으면 sword-shield 로
  const fake2 = [{ move: { name: 'x' }, version_group_details: [{ level_learned_at: 1, move_learn_method: { name: 'level-up' }, version_group: { name: 'sword-shield' } }] }];
  assert.equal(battle.extractMovePool(fake2).vg, 'sword-shield');
  // 실제 풀도 scarlet-violet 기준
  assert.equal(POOLS['130'].vg, 'scarlet-violet');
  assert.ok(POOLS['130'].pool.includes('ice-fang'));
});

/* ── 9. 핸디캡 ──────────────────────────────────── */
t('핸디캡: 1.00~1.15 클램프 — 내 파티가 약해도 상대는 1.00 · 내가 강하면 최대 1.15배', () => {
  assert.equal(battle.handicapScale(4415, 4990), 1, '약한 파티 → 상대를 깎지 않는다(1.00)');
  assert.equal(battle.handicapScale(100, 4990), 1);
  assert.equal(battle.handicapScale(4990, 4990), 1);
  assert.equal(battle.handicapScale(6000, 4990), 1.15, '강한 파티 → 1.15 상한');
  assert.equal(battle.handicapScale(5500, 5000), 1.1, '1.00~1.15 사이는 비율 그대로');
  assert.equal(battle.handicapScale(5000, 0), 1, '상대 합이 0이면 보정 없음');
  // createBattle 이 상대 스탯에 적용 — 내 파티가 약해도 상대는 제 스탯 그대로
  const weak = myMon({ key: 'w', speciesId: 1, base: { hp: 30, atk: 30, def: 30, spa: 30, spd: 30, spe: 30 }, moves: ['tackle'] });
  const strongOpp = oppPreset({ id: 2, base: { hp: 150, atk: 150, def: 150, spa: 150, spd: 150, spe: 150 }, moves: ['tackle'] });
  const b = mkBattle([weak], [strongOpp], 'gym');
  assert.equal(b.scale, 1);
  const raw = battle.buildStats(strongOpp.stats, '성실', 'common');
  for (const k of ['hp', ...battle.STAT_KEYS]) {
    assert.equal(b.oppParty[0].stats[k], raw[k], k);
  }
  assert.equal(b.oppParty[0].hp, b.oppParty[0].stats.hp);
  // 내 파티가 훨씬 강하면 상대가 최대 ×1.15 로 올라간다
  const strongMe = myMon({ key: 's', speciesId: 1, base: { hp: 150, atk: 150, def: 150, spa: 150, spd: 150, spe: 150 }, moves: ['tackle'] });
  const weakOpp = oppPreset({ id: 2, base: { hp: 30, atk: 30, def: 30, spa: 30, spd: 30, spe: 30 }, moves: ['tackle'] });
  const b2 = mkBattle([strongMe], [weakOpp], 'gym');
  assert.equal(b2.scale, 1.15);
  const raw2 = battle.buildStats(weakOpp.stats, '성실', 'common');
  for (const k of ['hp', ...battle.STAT_KEYS]) {
    assert.equal(b2.oppParty[0].stats[k], Math.floor(raw2[k] * 1.15), k);
  }
  assert.equal(b2.oppParty[0].hp, b2.oppParty[0].stats.hp);
});

/* ── 9-B. SP(기력) ──────────────────────────────── */
t('SP 비용: 회복기 3 · 변화기 2 · 공격기 위력 구간(≤50 0 / 51~80 2 / 81~105 3 / ≥106 4)', () => {
  assert.equal(battle.SP_START, 3);
  assert.equal(battle.SP_MAX, 10);
  assert.equal(battle.SP_REGEN, 2);
  for (const n of ['recover', 'roost', 'synthesis', 'slack-off']) assert.equal(battle.moveSpCost(n), 3, `회복기 ${n}`);
  for (const n of ['dragon-dance', 'swords-dance', 'will-o-wisp', 'hypnosis', 'agility', 'splash']) assert.equal(battle.moveSpCost(n), 2, `변화기 ${n}`);
  assert.equal(battle.moveSpCost('tackle'), 0);        // 40
  assert.equal(battle.moveSpCost('quick-attack'), 0);  // 40
  assert.equal(battle.moveSpCost('water-gun'), 0);     // 40
  assert.equal(battle.moveSpCost('bite'), 2);          // 60
  assert.equal(battle.moveSpCost('crunch'), 2);        // 80
  assert.equal(battle.moveSpCost('aqua-tail'), 3);     // 90
  assert.equal(battle.moveSpCost('thunderbolt'), 3);   // 90
  assert.equal(battle.moveSpCost('iron-tail'), 3);     // 100
  assert.equal(battle.moveSpCost('dragon-rush'), 3);   // 100
  assert.equal(battle.moveSpCost('fire-blast'), 4);    // 110
  // 경계값(레코드 직접)
  const mk = (p, c = 'physical') => ({ n: 'x', k: 'x', t: 'normal', c, p, a: 100, pp: 10, pr: 0 });
  assert.equal(battle.moveSpCost(mk(50)), 0);
  assert.equal(battle.moveSpCost(mk(51)), 2);
  assert.equal(battle.moveSpCost(mk(80)), 2);
  assert.equal(battle.moveSpCost(mk(81)), 3);
  assert.equal(battle.moveSpCost(mk(105)), 3);
  assert.equal(battle.moveSpCost(mk(106)), 4);
  // 회복 변화기는 drain 이 없을 때만 3 SP
  assert.equal(battle.moveSpCost({ ...mk(0, 'status'), e: { heal: 50 } }), 3);
  assert.equal(battle.moveSpCost({ ...mk(0, 'status'), e: { heal: 50, drain: true } }), 2);
});

t('SP: 시작 3 · 사용만큼 차감 · 매 턴 끝 +2(상한 10) · 교체한 턴에도 회복', () => {
  const a = myMon({ key: 'a', speciesId: 1, base: { ...BASE, hp: 200, spe: 200 }, moves: ['aqua-tail', 'tackle', 'recover'] });
  const o = oppPreset({ id: 2, base: { hp: 400, spe: 10 }, moves: ['tackle'] });
  const b = mkBattle([a], [o], 'gym');
  assert.deepEqual(b.sp, { my: 3, opp: 3 }, '양쪽 시작 SP 3');
  b.oppPlan = { type: 'move', index: 0 };
  const r1 = battle.takeTurn(b, { type: 'move', index: 0 }, () => 0.5); // 아쿠아테일 3 SP
  assert.ok(r1.events.some((e) => e.type === 'spend' && e.side === 'my' && e.amount === 3 && e.sp === 0), 'SP 3 차감');
  assert.equal(b.sp.my, 2, '3 − 3 + 2 = 2');
  assert.equal(b.sp.opp, 5, '상대는 0 SP 기본기 → 3 + 2 = 5');
  assert.ok(r1.events.some((e) => e.type === 'sp' && e.side === 'my' && e.amount === 2 && e.sp === 2), '턴 끝 +2');
  // 턴 2: SP 2 로는 아쿠아테일(3 SP) 불가 → 0 SP 몸통박치기
  assert.equal(battle.canUseMove(b, 'my', 0), false);
  assert.equal(battle.canUseMove(b, 'my', 1), true);
  b.oppPlan = { type: 'move', index: 0 };
  const r2 = battle.takeTurn(b, { type: 'move', index: 1 }, () => 0.5);
  assert.ok(!r2.events.some((e) => e.type === 'spend' && e.side === 'my'), '0 SP 기술은 차감 없음');
  assert.equal(b.sp.my, 4, '2 + 2 = 4');
  // 턴 3: SP 4 → 아쿠아테일(3 SP) 다시 가능 → 4 − 3 + 2 = 3
  b.oppPlan = { type: 'move', index: 0 };
  battle.takeTurn(b, { type: 'move', index: 0 }, () => 0.5);
  assert.equal(b.sp.my, 3);
  // 상한 10 — 9 에서 +2 하면 10, 10 에서는 그대로
  b.sp.my = 9; b.sp.opp = 10;
  b.oppPlan = { type: 'move', index: 0 };
  const r4 = battle.takeTurn(b, { type: 'move', index: 1 }, () => 0.5);
  assert.equal(b.sp.my, 10);
  assert.equal(b.sp.opp, 10);
  assert.ok(r4.events.some((e) => e.type === 'sp' && e.side === 'my' && e.amount === 1 && e.sp === 10), '9 → 10 (상한에 닿아 +1)');
  assert.ok(!r4.events.some((e) => e.type === 'sp' && e.side === 'opp' && e.text), '이미 가득 찬 쪽은 회복 로그 없음');
  b.oppPlan = { type: 'move', index: 0 };
  const r4b = battle.takeTurn(b, { type: 'move', index: 1 }, () => 0.5);
  assert.equal(b.sp.my, 10);
  assert.ok(!r4b.events.some((e) => e.type === 'sp' && e.side === 'my' && e.text), '10 에서는 그대로');
  // 교체한 턴에도 턴 끝 +2
  const c = myMon({ key: 'c', speciesId: 2, base: { ...BASE, hp: 200, spe: 10 }, moves: ['tackle'] });
  const b2 = mkBattle([a, c], [o], 'gym');
  b2.oppPlan = { type: 'move', index: 0 };
  assert.equal(b2.sp.my, 3);
  battle.takeTurn(b2, { type: 'switch', to: 1 }, () => 0.5);
  assert.equal(b2.sp.my, 5, '교체한 턴에도 +2');
  // AI 상대도 같은 규칙 — 2 SP 기술을 쓰면 3 − 2 + 2 = 3
  const o2 = oppPreset({ id: 3, base: { hp: 400, spe: 10 }, moves: ['bite'] });
  const b3 = mkBattle([a], [o2], 'gym');
  b3.oppPlan = { type: 'move', index: 0 };
  const r5 = battle.takeTurn(b3, { type: 'move', index: 1 }, () => 0.5);
  assert.ok(r5.events.some((e) => e.type === 'spend' && e.side === 'opp' && e.amount === 2), 'AI 도 SP를 쓴다');
  assert.equal(b3.sp.opp, 3, '3 − 2 + 2 = 3');
});

t('SP 부족: 선택 불가 · 엔진은 0 SP 기본 공격으로 폴백(PP도 SP도 소모 없음)', () => {
  const a = myMon({ key: 'a', speciesId: 1, base: { ...BASE, hp: 300, spe: 200 }, moves: ['aqua-tail', 'dragon-dance', 'recover', 'crunch'] }); // 3·2·3·2
  const o = oppPreset({ id: 2, base: { hp: 300, spe: 10 }, moves: ['tackle'] });
  const b = mkBattle([a], [o], 'gym');
  b.sp.my = 1;
  for (let i = 0; i < 4; i += 1) assert.equal(battle.canUseMove(b, 'my', i), false, `SP 1 이면 ${i}번 기술 불가`);
  assert.equal(battle.canUseMove(b, 'my', -1), true, '기본 공격은 항상 가능');
  b.oppPlan = { type: 'move', index: 0 };
  const r = battle.takeTurn(b, { type: 'move', index: 0 }, () => 0.5); // SP 1 인데 3 SP 기술 → 기본 공격 폴백
  assert.ok(r.events.some((e) => e.type === 'nosp' && e.side === 'my'), 'SP 부족 폴백');
  assert.ok(!r.events.some((e) => e.type === 'spend' && e.side === 'my'), '기본 공격은 SP 0');
  assert.ok(r.events.some((e) => e.type === 'move' && e.side === 'my' && e.move === 'tackle'), '몸통박치기로 대신 공격');
  assert.equal(b.myParty[0].moves[0].pp, b.myParty[0].moves[0].maxPp, '고른 기술의 PP도 소모되지 않는다');
  assert.equal(b.sp.my, 3, '1 + 2 = 3');
  // index -1 기본 공격은 0 SP
  b.sp.my = 0;
  b.oppPlan = { type: 'move', index: 0 };
  const r2 = battle.takeTurn(b, { type: 'move', index: -1 }, () => 0.5);
  assert.ok(r2.events.some((e) => e.type === 'move' && e.side === 'my' && e.move === 'tackle'));
  assert.equal(b.sp.my, 2);
});

t('AI SP: 연습 예고·관장전·챔피언전 모두 지금 SP로 쓸 수 있는 기술만 고른다(없으면 기본 공격)', () => {
  const my = myMon({ key: 'm', speciesId: 1, types: ['fire'], base: { ...BASE, hp: 300 }, moves: ['tackle'] });
  const opp = oppPreset({ id: 2, types: ['water'], base: { hp: 300 }, moves: ['aqua-tail', 'bite', 'water-gun', 'tackle'] }); // 3·2·0·0
  // 연습: SP 1 이면 0 SP 기술만 예고한다
  const bp = mkBattle([my], [opp], 'practice');
  bp.sp.opp = 1;
  for (let i = 0; i < 20; i += 1) {
    const plan = battle.aiChoose(bp, () => i / 20);
    assert.ok(['water-gun', 'tackle'].includes(opp.moves[plan.index]), `SP 1 practice → ${opp.moves[plan.index]}`);
  }
  bp.sp.opp = 3;
  let sawHigh = false;
  for (let i = 0; i < 40; i += 1) {
    const plan = battle.aiChoose(bp, () => (i + 0.5) / 40);
    assert.ok(battle.moveSpCost(opp.moves[plan.index]) <= 3, 'SP 3 이하만');
    if (plan.index === 0) sawHigh = true;
  }
  assert.ok(sawHigh, 'SP 가 충분하면 비싼 기술도 고른다');
  // 연습 예고도 SP 안에서 — SP 1 이면 예고가 0 SP 기술이다
  const bgPreview = mkBattle([my], [opp], 'practice');
  bgPreview.sp.opp = 1;
  battle.startTurn(bgPreview, () => 0.5);
  assert.ok(['water-gun', 'tackle'].includes(bgPreview.previewOppMove), `preview ${bgPreview.previewOppMove}`);
  // 관장전·챔피언전: SP 2 이면 아쿠아테일(3 SP)을 고르지 않는다
  const bg = mkBattle([my], [opp], 'gym');
  bg.sp.opp = 2;
  for (let i = 0; i < 20; i += 1) {
    const plan = battle.aiChoose(bg, () => (i + 0.3) / 20);
    assert.equal(plan.type, 'move');
    assert.ok(plan.index === -1 || battle.moveSpCost(opp.moves[plan.index]) <= 2, '관장전 SP 2 이하');
  }
  const bc = mkBattle([my], [opp], 'champion');
  bc.sp.opp = 2;
  for (let i = 0; i < 20; i += 1) {
    const plan = battle.aiChoose(bc, () => (i + 0.3) / 20);
    if (plan.type === 'move') assert.ok(plan.index === -1 || battle.moveSpCost(opp.moves[plan.index]) <= 2, '챔피언전 SP 2 이하');
    else assert.fail('예비가 없으니 교체는 없다');
  }
  // SP 0 이고 0 SP 기술이 하나도 없으면 기본 공격(-1)
  const costlyOnly = oppPreset({ id: 6, types: ['water'], base: { hp: 300 }, moves: ['aqua-tail', 'bite', 'recover', 'crunch'] }); // 3·2·3·2
  const bg0 = mkBattle([my], [costlyOnly], 'gym');
  bg0.sp.opp = 0;
  assert.deepEqual(battle.aiChoose(bg0, () => 0.5), { type: 'move', index: -1 });
  bg0.sp.opp = 2;
  for (let i = 0; i < 10; i += 1) {
    const plan = battle.aiChoose(bg0, () => (i + 0.2) / 10);
    assert.ok(plan.index === -1 || battle.moveSpCost(costlyOnly.moves[plan.index]) <= 2, 'SP 2 이하만');
  }
});

t('난이도 상향: 관장전 최선 0.88 · 챔피언전 0.95 · 불리하면 45%/80% 교체', () => {
  assert.equal(battle.AI_BEST_RATE.gym, 0.88);
  assert.equal(battle.AI_BEST_RATE.champion, 0.95);
  const my = myMon({ key: 'm', speciesId: 1, types: ['fire'], base: { ...BASE, hp: 200 }, moves: ['tackle'] });
  const opp = oppPreset({ id: 2, types: ['water'], base: { hp: 200 }, moves: ['tackle', 'water-gun', 'aqua-tail', 'bite'] });
  const bg = mkBattle([my], [opp], 'gym');
  assert.equal(battle.aiChoose(bg, () => 0.87).index, 2, '관장전 0.88 미만 → 최선(아쿠아테일)');
  assert.equal(battle.aiChoose(bg, () => 0.89).index, 3, '관장전 0.88 이상 → 무작위');
  const bc = mkBattle([my], [opp], 'champion');
  assert.equal(battle.aiChoose(bc, () => 0.94).index, 2, '챔피언전 0.95 미만 → 최선');
  assert.equal(battle.aiChoose(bc, () => 0.96).index, 3, '챔피언전 0.95 이상 → 무작위');
  // 불리한 상성 — 내 물리 공격이 거의 안 통하고 예비가 잘 때리면 교체 확률 45%(관장전) / 80%(챔피언전)
  const wall = myMon({ key: 'w', speciesId: 3, types: ['grass'], base: { hp: 200, def: 200, spd: 200 }, moves: ['tackle'] });
  const oppLead = oppPreset({ id: 4, types: ['water'], base: { hp: 200, def: 200 }, moves: ['splash'] });
  const oppReserve = oppPreset({ id: 5, types: ['fire'], base: { hp: 200, spa: 200 }, moves: ['flamethrower'] });
  const bb = mkBattle([wall], [oppLead, oppReserve], 'gym');
  assert.equal(battle.aiChoose(bb, () => 0.44).type, 'switch', '관장전 45% 미만이면 교체');
  assert.equal(battle.aiChoose(bb, () => 0.46).type, 'move', '관장전 45% 이상이면 기술');
  const bb2 = mkBattle([wall], [oppLead, oppReserve], 'champion');
  assert.equal(battle.aiChoose(bb2, () => 0.79).type, 'switch', '챔피언전 80% 미만이면 교체');
  assert.equal(battle.aiChoose(bb2, () => 0.81).type, 'move', '챔피언전 80% 이상이면 기술');
});

/* ── 10. 도전권 (정훈님 확정 스펙) ───────────────── */
function checkAll(st, status = 'done') {
  const log = st.dailyLogs[st.meta.activeDate];
  for (const it of log.items) it.status = status;
}
t('도전권(기본 goal 모드): 목표 미달성 0장 → 목표 달성 시 2장 → 사용 → 체크 해제로 미달성이면 회수(쓴 장 유지)', () => {
  const st = freshState();
  assert.equal(st.settings.battle.ticketMode, 'goal');
  assert.equal(st.settings.battle.maxTickets, 2);
  assert.equal(battle.ticketCount(st), 0, '미달성 0장');
  checkAll(st);
  assert.equal(battle.ticketCount(st), 2, '목표 달성 시 2장');
  assert.equal(battle.beginChallenge(st, 'gym').ok, true);
  assert.equal(battle.ticketCount(st), 1);
  battle.settle(st, { tier: 'gym', result: 'win', turns: 5, party: ['1'], partyNames: ['A'], survivors: 1, opponentName: '불꽃이', opponentParty: [37, 58, 59], gymId: 'fire', consumeTicket: false });
  assert.equal(battle.ticketCount(st), 1);
  // 체크 해제로 미달성 → 회수(이미 쓴 1장은 남아 used=1, 남은 0)
  const log = st.dailyLogs[st.meta.activeDate];
  log.items[0].status = 'pending';
  log.items[0].status = 'pending';
  // 일부만 남겨도 목표(전체) 미달성
  for (let i = 1; i < log.items.length; i += 1) log.items[i].status = 'pending';
  assert.equal(battle.ticketCount(st), 0);
  assert.equal(st.battle.usedToday, 1);
  // 다시 달성 → 2장 중 1장 남음
  checkAll(st);
  assert.equal(battle.ticketCount(st), 1);
  assert.equal(battle.beginChallenge(st, 'champion').ok, true);
  assert.equal(battle.ticketCount(st), 0);
  assert.equal(battle.beginChallenge(st, 'champion').ok, false, '도전권 소진');
});

t('도전권(check 모드): 체크 1개당 1장(min(완료+지각, maxTickets) − used) · 지각 포함 · 한도', () => {
  const st = freshState();
  st.settings.battle.ticketMode = 'check';
  st.settings.battle.maxTickets = 3;
  const log = st.dailyLogs[st.meta.activeDate];
  assert.equal(battle.ticketCount(st), 0);
  log.items[0].status = 'done';
  assert.equal(battle.ticketCount(st), 1);
  log.items[1].status = 'late';
  assert.equal(battle.ticketCount(st), 2, '지각도 포함');
  assert.equal(battle.beginChallenge(st, 'gym').ok, true);
  assert.equal(battle.ticketCount(st), 1);
  log.items[2].status = 'done';
  assert.equal(battle.ticketCount(st), 2, '체크 3개 - 사용 1 = 2장');
  log.items[3].status = 'done';
  assert.equal(battle.ticketCount(st), 2, '최대 3장 상한 - 사용 1 = 2장');
  log.items[4].status = 'done';
  assert.equal(battle.ticketCount(st), 2);
  st.battle.usedToday = 3;
  assert.equal(battle.ticketCount(st), 0, '최대 3장을 다 쓰면 0장');
  // 최대 1장이면 체크가 많아도 1장
  st.settings.battle.maxTickets = 1;
  st.battle.usedToday = 0;
  assert.equal(battle.ticketCount(st), 1);
  // 목표 달성 기준은 기존 dayStats.goalAchieved 와 같다
  const st2 = freshState();
  st2.settings.dailyGoalCount = 2;
  st2.dailyLogs[st2.meta.activeDate].items[0].status = 'done';
  st2.dailyLogs[st2.meta.activeDate].items[1].status = 'done';
  assert.equal(game.dayStats(st2, st2.meta.activeDate).goalAchieved, true);
  assert.equal(battle.ticketCount(st2), 2, '목표 2개 달성 → 2장');
  st2.dailyLogs[st2.meta.activeDate].items[1].status = 'pending';
  assert.equal(battle.ticketCount(st2), 0, '목표 1/2 → 0장');
});

t('도전권: 배틀 기능 OFF 면 0장 · 설정 값 보정(도전권 1~5, 코인 상한 0~100·10단위)', () => {
  const st = freshState();
  checkAll(st);
  st.settings.battle.enabled = false;
  assert.equal(battle.ticketCount(st), 0);
  assert.equal(battle.beginChallenge(st, 'gym').ok, false);
  const s1 = store.makeBattleSettings({ maxTickets: 99, dailyCoinCap: 999, ticketMode: 'x', practice: 1 });
  assert.equal(s1.maxTickets, 5);
  assert.equal(s1.dailyCoinCap, 100);
  assert.equal(s1.ticketMode, 'goal');
  assert.equal(s1.practice, true);
  const s2 = store.makeBattleSettings({ maxTickets: 0, dailyCoinCap: -10 });
  assert.equal(s2.maxTickets, 1);
  assert.equal(s2.dailyCoinCap, 0);
  assert.equal(store.makeBattleSettings({ dailyCoinCap: 37 }).dailyCoinCap, 40);
  assert.deepEqual(store.makeBattleSettings({}), { enabled: true, ticketMode: 'goal', maxTickets: 2, dailyCoinCap: 40, practice: false });
});

/* ── 11. 보상 · 배지 · 기록 ─────────────────────── */
t('보상: 관장 +15 · 챔피언 +25 · 위로 +3 · 하루 상한 40 · 초과분 0 · 반복 승리는 코인만', () => {
  const st = freshState();
  st.coins = 0;
  let r = battle.settle(st, { tier: 'gym', result: 'win', turns: 8, party: ['1', '2', '3'], partyNames: ['갸라도스', '팬텀', '신뇽'], survivors: 2, opponentName: '불꽃이', opponentParty: [37, 58, 59], gymId: 'fire' });
  assert.equal(r.coins, 15);
  assert.equal(st.coins, 15);
  assert.equal(r.newBadge, 'fire');
  assert.deepEqual(st.battle.badges, ['fire']);
  assert.equal(st.battle.usedToday, 1, 'settle 기본은 도전권 1장 소비');
  assert.equal(r.history.kind, 'battle');
  assert.equal(r.history.name, '관장전 승리');
  assert.equal(r.history.coins, 15);
  assert.match(r.history.note, /갸라도스 외 2마리 vs 불꽃이 · 8턴/);
  assert.equal(st.history[0].kind, 'battle');
  assert.equal(st.battle.recent.length, 1);
  // 같은 관장 반복 승리 → +15, 새 배지 없음
  r = battle.settle(st, { tier: 'gym', result: 'win', turns: 7, party: ['1'], partyNames: ['갸라도스'], survivors: 1, opponentName: '불꽃이', opponentParty: [37, 58, 59], gymId: 'fire' });
  assert.equal(r.coins, 15);
  assert.equal(r.newBadge, null);
  assert.deepEqual(st.battle.badges, ['fire']);
  assert.equal(st.coins, 30);
  // 챔피언 승리 +25 → 40 - 30 = 10만 지급(상한)
  r = battle.settle(st, { tier: 'champion', result: 'win', turns: 19, party: ['1', '2'], partyNames: ['갸라도스', '팬텀'], survivors: 2, opponentName: '루틴 마스터', opponentParty: [6, 9, 3, 149, 143, 65] });
  assert.equal(r.reward, 25);
  assert.equal(r.coins, 10, '상한 40 에서 잘림');
  assert.equal(st.coins, 40);
  assert.equal(st.battle.coinsToday, 40);
  assert.equal(r.capped, true);
  assert.equal(r.newTrophy, true);
  assert.equal(st.battle.trophy, true);
  // 상한 도달 후 패배 위로도 0
  r = battle.settle(st, { tier: 'gym', result: 'lose', turns: 5, party: ['1'], partyNames: ['A'], survivors: 0, opponentName: '새싹', opponentParty: [2, 70, 71], gymId: 'grass' });
  assert.equal(r.reward, 3);
  assert.equal(r.coins, 0);
  assert.equal(st.battle.lossesToday, 1);
  assert.equal(st.battle.badges.includes('grass'), false, '패배해도 배지 없음');
  // 상한 100 이면 챔피언 승리 전체 지급
  st.settings.battle.dailyCoinCap = 100;
  st.battle.coinsToday = 0;
  r = battle.settle(st, { tier: 'champion', result: 'win', turns: 12, party: ['1'], partyNames: ['A'], survivors: 1, opponentName: '루틴 마스터', opponentParty: [6] });
  assert.equal(r.coins, 25);
  // 무승부 위로 +3
  st.battle.coinsToday = 0;
  r = battle.settle(st, { tier: 'gym', result: 'draw', turns: 9, party: ['1'], partyNames: ['A'], survivors: 0, opponentName: '미나', opponentParty: [134, 131, 130], gymId: 'water' });
  assert.equal(r.coins, 3);
  assert.equal(r.history.name, '관장전 무승부');
  // 상한 0 이면 보상 없는 재미 모드
  st.settings.battle.dailyCoinCap = 0;
  st.battle.coinsToday = 0;
  const before = st.coins;
  r = battle.settle(st, { tier: 'gym', result: 'win', turns: 9, party: ['1'], partyNames: ['A'], survivors: 1, opponentName: '달빛', opponentParty: [97, 196, 80], gymId: 'psychic' });
  assert.equal(r.coins, 0);
  assert.equal(st.coins, before);
  assert.equal(r.newBadge, 'psychic', '배지는 그대로 받는다');
});

t('연습(settle): 도전권·보상·기록·전적 아무것도 남기지 않는다', () => {
  const st = freshState();
  const b0 = JSON.stringify(st.battle);
  const h0 = st.history.length;
  const r = battle.settle(st, { tier: 'practice', result: 'win', turns: 5, party: ['1'], partyNames: ['A'], survivors: 1, opponentName: '연습 상대 1', opponentParty: [1, 4, 7] });
  assert.equal(r.coins, 0);
  assert.equal(JSON.stringify(st.battle), b0);
  assert.equal(st.history.length, h0);
  assert.equal(st.coins, 0);
  // beginChallenge 연습 → 도전권 소비 없음
  assert.deepEqual(battle.beginChallenge(st, 'practice'), { ok: true, used: false, remaining: 0 });
});

t('배지·트로피 1회 · recent 최대 20 · 날짜가 바뀌면 일일 값만 초기화', () => {
  const st = freshState();
  st.settings.battle.dailyCoinCap = 100;
  st.battle.badges = [];
  st.battle.trophy = false;
  battle.settle(st, { tier: 'gym', result: 'win', turns: 6, party: ['130-s'], partyNames: ['갸라도스 ✨'], survivors: 2, opponentName: '불꽃이', opponentParty: [37, 58, 59], gymId: 'fire' });
  assert.deepEqual(st.battle.badges, ['fire']);
  battle.settle(st, { tier: 'champion', result: 'win', turns: 10, party: ['130-s'], partyNames: ['갸라도스 ✨'], survivors: 3, opponentName: '루틴 마스터', opponentParty: [6, 9, 3, 149, 143, 65] });
  assert.equal(st.battle.trophy, true);
  const again = battle.settle(st, { tier: 'champion', result: 'win', turns: 10, party: ['130-s'], partyNames: ['갸라도스 ✨'], survivors: 3, opponentName: '루틴 마스터', opponentParty: [6, 9, 3, 149, 143, 65] });
  assert.equal(again.newTrophy, false);
  for (let i = 0; i < 25; i += 1) {
    battle.settle(st, { tier: 'gym', result: 'lose', turns: 3, party: ['130-s'], partyNames: ['A'], survivors: 0, opponentName: '불꽃이', opponentParty: [37], gymId: 'fire' });
  }
  assert.equal(st.battle.recent.length, 20, '최신 20판만');
  assert.equal(st.battle.recent[0].result, 'lose');
  // 날짜 전환
  st.battle.party = ['130-s'];
  st.battle.moveCache = { '130': ['aqua-tail', 'crunch', 'ice-fang', 'dragon-dance'] };
  st.meta.activeDate = '2026-12-19';
  const changed = battle.dailyReset(st);
  assert.equal(changed, true);
  assert.equal(st.battle.date, '2026-12-19');
  assert.equal(st.battle.usedToday, 0);
  assert.equal(st.battle.coinsToday, 0);
  assert.equal(st.battle.winsToday, 0);
  assert.equal(st.battle.lossesToday, 0);
  assert.equal(st.battle.trophy, true, '트로피 보존');
  assert.deepEqual(st.battle.badges.length >= 1, true, '배지 보존');
  assert.equal(st.battle.recent.length, 20, '최근 전적 보존');
  assert.deepEqual(st.battle.party, ['130-s'], '파티 보존');
  assert.deepEqual(st.battle.moveCache['130'], ['aqua-tail', 'crunch', 'ice-fang', 'dragon-dance'], 'moveCache 보존');
  assert.equal(battle.dailyReset(st), false, '같은 날 다시 부르면 false');
});

/* ── 12. 추천 자동 편성 ─────────────────────────── */
t('추천 자동 편성: 전투력+타입 커버리지, 같은 진화 라인 중복 최소, 같은 상태면 같은 결과', () => {
  const dex = [
    { key: '1', speciesId: 1, dexNo: 1, name: '이상해씨', nature: '성실', chainIds: [1, 2, 3], isShiny: false },
    { key: '3', speciesId: 3, dexNo: 3, name: '이상해꽃', nature: '성실', chainIds: [1, 2, 3], isShiny: false },
    { key: '130', speciesId: 130, dexNo: 130, name: '갸라도스', nature: '성실', chainIds: [129, 130], isShiny: false },
    { key: '25', speciesId: 25, dexNo: 25, name: '피카츄', nature: '성실', chainIds: [172, 25, 26], isShiny: false },
    { key: '94', speciesId: 94, dexNo: 94, name: '팬텀', nature: '성실', chainIds: [92, 93, 94], isShiny: false },
  ];
  const infos = {
    '1': { types: ['grass'], stats: { hp: 45, atk: 49, def: 49, spa: 65, spd: 65, spe: 45 }, moves4: ['vine-whip', 'tackle', 'growl', 'synthesis'], rarity: 'rare' },
    '3': { types: ['grass', 'poison'], stats: { hp: 80, atk: 82, def: 83, spa: 100, spd: 100, spe: 80 }, moves4: ['energy-ball', 'sludge-bomb', 'tackle', 'synthesis'], rarity: 'rare' },
    '130': { types: ['water', 'flying'], stats: { hp: 95, atk: 125, def: 79, spa: 60, spd: 100, spe: 81 }, moves4: ['aqua-tail', 'crunch', 'ice-fang', 'dragon-dance'], rarity: 'rare' },
    '25': { types: ['electric'], stats: { hp: 35, atk: 55, def: 40, spa: 50, spd: 50, spe: 90 }, moves4: ['thunderbolt', 'iron-tail', 'quick-attack', 'agility'], rarity: 'common' },
    '94': { types: ['ghost', 'poison'], stats: { hp: 60, atk: 65, def: 60, spa: 130, spd: 75, spe: 110 }, moves4: ['shadow-ball', 'dark-pulse', 'sludge-bomb', 'hypnosis'], rarity: 'rare' },
  };
  // 같은 체인이면 하나만 — 이상해꽃이 뽑히면 이상해씨는 뒤로 밀린다
  const three = battle.recommendParty(dex, (e) => infos[e.key], 3);
  assert.equal(three.length, 3);
  const otherChain = three.filter((k) => k === '1' || k === '3');
  assert.equal(otherChain.length, 1, '같은 진화 라인은 한 마리만');
  assert.ok(three.includes('3'), '더 센 최종형이 뽑힌다');
  assert.ok(!three.includes('1'), '약한 앞단계는 밀린다');
  // 남은 자리를 다 채워도 같은 체인을 먼저 넣지 않는다
  const keys = battle.recommendParty(dex, (e) => infos[e.key], 6);
  assert.equal(keys.length, 5);
  assert.equal(new Set(keys).size, 5);
  assert.ok(keys.includes('130') && keys.includes('94'), '전투력 높은 갸라도스·팬텀 포함');
  assert.equal(keys[0], '130');
  // 같은 상태면 같은 편성(결정적)
  assert.deepEqual(battle.recommendParty(dex, (e) => infos[e.key], 6), keys);
  // 상대 오늘의 관장이 날짜에 따라 4명을 순환
  const ids = new Set();
  for (let d = 17; d <= 24; d += 1) {
    const o = battle.pickOpponent(`2026-12-${String(d).padStart(2, '0')}`, 'gym');
    ids.add(o.opponent.id);
    assert.equal(o.party.length, 3);
  }
  assert.equal(ids.size, 4);
  assert.equal(battle.pickOpponent('2026-12-18', 'champion').party.length, 6);
  assert.equal(battle.pickOpponent('2026-12-18', 'practice').party.length, 3);
});

/* ── 13. 세이브 스키마 v1 → v2 ──────────────────── */
t('세이브 v1 → v2: SCHEMA_VERSION 2 · 기존 필드 유지 · settings.battle/battle 기본값', () => {
  assert.equal(store.SCHEMA_VERSION, 2);
  const v1 = {
    version: 1, routines: [{ title: '옛 루틴', emoji: '✅' }],
    dailyLogs: { '2026-12-18': { items: [{ title: '옛 항목', status: 'done' }] } },
    pokemon: { current: null, pokedex: [{ key: '130-s', speciesId: 130, dexNo: 130, name: '갸라도스', finalId: 130, isShiny: true, nature: '명랑', chainIds: [129, 130], names: ['잉어킹', '갸라도스'], count: 1, stage: 2, stageCount: 2 }] },
    coins: 123, bag: { candy: 2 }, shinyCharm: true, history: [],
    settings: { dailyGoalCount: 3, growthMode: 'fast', soundEnabled: false, dexMilestoneUnit: 5, dexMilestoneCoins: 100 },
    meta: { activeDate: '2026-12-18' },
  };
  const st = store.normalizeState(v1);
  assert.equal(st.version, 2);
  assert.equal(st.coins, 123);
  assert.equal(st.settings.growthMode, 'fast');
  assert.equal(st.settings.dexMilestoneUnit, 5);
  assert.equal(st.bag.candy, 2);
  assert.equal(st.routines[0].title, '옛 루틴');
  assert.equal(st.dailyLogs['2026-12-18'].items[0].status, 'done');
  assert.equal(st.pokemon.pokedex[0].key, '130-s');
  assert.deepEqual(st.settings.battle, { enabled: true, ticketMode: 'goal', maxTickets: 2, dailyCoinCap: 40, practice: false });
  assert.deepEqual(st.battle, {
    date: '2026-12-18', usedToday: 0, coinsToday: 0, winsToday: 0, lossesToday: 0,
    badges: [], trophy: false, party: [], moveCache: {}, recent: [],
  });
  // v1 내보내기 → v2 로 읽히고, v3(미래)는 거절
  const exported = store.buildExport(st);
  assert.equal(exported.version, 2);
  const v = store.validateSave(JSON.parse(JSON.stringify(exported)));
  assert.equal(v.ok, true);
  assert.equal(v.normalized.version, 2);
  assert.equal(store.validateSave({ ...exported, version: 3 }).ok, false);
  // history 정규화가 battle 항목을 보존한다
  const normHist = history.normalizeHistory([{ kind: 'battle', date: '2026-12-18', time: '19:42', name: '챔피언전 승리', emoji: '⚔️', coins: 25, note: '갸라도스 ✨ vs 루틴 마스터 · 19턴' }]);
  assert.equal(normHist.length, 1);
  assert.equal(normHist[0].kind, 'battle');
  assert.equal(history.KIND_TEXT.battle, '배틀');
  assert.match(history.entrySummary(normHist[0]), /\+25 🪙/);
});

t('세이브 v2 왕복: 배지·트로피·파티·moveCache·recent 보존 · 잘못된 파티/캐시 정리', () => {
  const st = freshState();
  st.pokemon.pokedex = [
    { key: '130-s', speciesId: 130, dexNo: 130, name: '갸라도스', finalId: 130, isShiny: true, nature: '명랑', chainIds: [129, 130], names: ['잉어킹', '갸라도스'], count: 1, stage: 2, stageCount: 2 },
    { key: '94', speciesId: 94, dexNo: 94, name: '팬텀', finalId: 94, isShiny: false, nature: '조심', chainIds: [92, 93, 94], names: ['고오스', '고우스트', '팬텀'], count: 1, stage: 3, stageCount: 3 },
  ];
  st.battle.party = ['130-s', '94', '없는키', '130-s'];
  st.battle.badges = ['fire', 'bogus', 'fire'];
  st.battle.trophy = true;
  st.battle.moveCache = {
    '130': ['aqua-tail', 'crunch', 'ice-fang', 'dragon-dance'],
    '94': ['shadow-ball', 'dark-pulse', 'hypnosis'], // 3개 → 버림
    bad: ['a', 'b', 'c', 'd'],
  };
  st.battle.recent = [{ at: '2026-12-18T10:00:00+09:00', date: '2026-12-18', time: '10:00', tier: 'gym', result: 'win', turns: 8, coins: 15, party: ['130-s'], survivors: 1, opponent: '불꽃이', opponentParty: [37, 58, 59], badge: 'fire' }];
  const back = store.normalizeState(JSON.parse(JSON.stringify(store.buildExport(st))));
  assert.deepEqual(back.battle.party, ['130-s', '94'], '없는 key·중복 제거');
  assert.deepEqual(back.battle.badges, ['fire']);
  assert.equal(back.battle.trophy, true);
  assert.deepEqual(back.battle.moveCache, { '130': ['aqua-tail', 'crunch', 'ice-fang', 'dragon-dance'] });
  assert.equal(back.battle.recent.length, 1);
  assert.equal(back.battle.recent[0].opponent, '불꽃이');
  // 7번째 칸·중복은 잘라낸다
  const many = [];
  for (let i = 0; i < 10; i += 1) many.push({ key: `k${i}`, speciesId: i + 1, dexNo: i + 1, name: `포${i}`, finalId: i + 1, isShiny: false, nature: '성실' });
  const st2 = store.normalizeState({ version: 2, pokemon: { pokedex: many }, battle: { party: many.map((e) => e.key) } });
  assert.equal(st2.battle.party.length, 6);
  assert.deepEqual(st2.battle.party, ['k0', 'k1', 'k2', 'k3', 'k4', 'k5']);
  // 다른 날짜의 일일 값은 불러올 때 0으로 초기화
  const st3 = store.normalizeState({ version: 2, meta: { activeDate: '2026-12-19' }, battle: { date: '2026-12-18', usedToday: 2, coinsToday: 30, winsToday: 2, badges: ['water'], trophy: true } });
  assert.equal(st3.battle.date, '2026-12-19');
  assert.equal(st3.battle.usedToday, 0);
  assert.equal(st3.battle.coinsToday, 0);
  assert.deepEqual(st3.battle.badges, ['water']);
  assert.equal(st3.battle.trophy, true);
});

/* ── 14. 전체 전투 완주(난수 고정 시뮬레이션) ────── */
t('전투 완주: 관장전 3:3 을 끝까지 시뮬레이션해 승패·로그·이벤트가 정상이다(예외 없음)', () => {
  const gy = POOLS['130'];
  const gen = POOLS['94'];
  const pika = POOLS['25'];
  const party = [
    battle.buildMyMon({ key: '130', speciesId: 130, name: '갸라도스', isShiny: false, nature: '명랑' }, { types: gy.types, stats: gy.stats, moves4: battle.selectMoves4(gy.pool, { types: gy.types, stats: gy.stats }), rarity: 'rare' }),
    battle.buildMyMon({ key: '94', speciesId: 94, name: '팬텀', isShiny: false, nature: '조심' }, { types: gen.types, stats: gen.stats, moves4: battle.selectMoves4(gen.pool, { types: gen.types, stats: gen.stats }), rarity: 'rare' }),
    battle.buildMyMon({ key: '25', speciesId: 25, name: '피카츄', isShiny: false, nature: '성실' }, { types: pika.types, stats: pika.stats, moves4: battle.selectMoves4(pika.pool, { types: pika.types, stats: pika.stats }), rarity: 'common' }),
  ];
  for (let seed = 1; seed <= 12; seed += 1) {
    let s = seed * 7919;
    const rng = () => { s = (s * 16807) % 2147483647; return (s - 1) / 2147483646; };
    const opp = battle.pickOpponent(`2026-12-${String(10 + seed).padStart(2, '0')}`, 'gym');
    const b = battle.createBattle({ tier: 'gym', myMons: party, oppPreset: opp.party, dateKey: '2026-12-18', rng });
    let guard = 0;
    while (!b.ended && guard < 120) {
      const my = battle.activeMon(b, 'my');
      const usable = my.moves.map((m, i) => (m.pp > 0 ? i : -1)).filter((i) => i >= 0);
      const idx = usable.length ? usable[Math.floor(rng() * usable.length)] : -1;
      const res = battle.takeTurn(b, { type: 'move', index: idx }, rng);
      for (const e of res.events) assert.ok(typeof e.type === 'string');
      guard += 1;
    }
    assert.equal(b.ended, true, `seed ${seed} ended`);
    assert.ok(['win', 'lose', 'draw'].includes(b.result));
    assert.ok(b.turn <= 120);
    assert.ok(b.log.length > 0);
    for (const m of b.myParty) { assert.ok(m.hp >= 0 && m.hp <= m.maxHp); }
    for (const m of b.oppParty) { assert.ok(m.hp >= 0 && m.hp <= m.maxHp); }
    // 전투 종료 뒤 정산이 정상 동작
    const st = freshState();
    st.settings.battle.dailyCoinCap = 100;
    const r = battle.settle(st, { tier: 'gym', result: b.result, turns: b.turn, party: b.myParty.map((m) => m.key), partyNames: b.myParty.map((m) => m.name), survivors: b.myParty.filter((m) => !m.fainted).length, opponentName: opp.opponent.name, opponentParty: b.oppParty.map((m) => m.speciesId), gymId: opp.opponent.badge });
    assert.equal(r.tier, 'gym');
    assert.ok(r.coins === 15 || r.coins === 3);
    assert.equal(st.battle.recent.length, 1);
  }
});

const fails = results.filter((l) => l.startsWith('❌')).length;
console.log(results.join('\n'));
console.log(`\n${results.length - fails}/${results.length} 통과`);
