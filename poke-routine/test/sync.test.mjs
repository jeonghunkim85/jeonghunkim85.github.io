// Google Drive 동기화 판단·요청 본문 자체 점검(개발용): node test/sync.test.mjs
import assert from 'node:assert';
import { planSync, buildMultipart, hashOf, DEFAULT_CLIENT_ID, resolveClientId } from '../js/sync.js';
import * as store from '../js/store.js';

const out = [];
function t(name, fn) {
  try { fn(); out.push(`✅ ${name}`); } catch (e) { out.push(`❌ ${name} — ${e.message}`); process.exitCode = 1; }
}

const LAST = '2026-12-13T01:00:00.000Z';

t('Drive에 파일이 없으면 업로드', () => {
  assert.equal(planSync({ remoteTime: null, lastSyncAt: LAST, localSaved: LAST }), 'upload');
});

t('처음 연결(동기화 이력 없음) + Drive에 파일 있음 → 충돌로 물어본다', () => {
  assert.equal(planSync({ remoteTime: '2026-12-13T02:00:00.000Z', lastSyncAt: null, localSaved: LAST }), 'conflict');
});

t('Drive가 더 새롭고 이 기기는 그대로 → pull', () => {
  assert.equal(planSync({ remoteTime: '2026-12-13T02:00:00.000Z', lastSyncAt: LAST, localSaved: '2026-12-13T00:30:00.000Z' }), 'pull');
});

t('이 기기가 더 새롭고 Drive는 그대로 → push', () => {
  assert.equal(planSync({ remoteTime: '2026-12-13T00:59:00.000Z', lastSyncAt: LAST, localSaved: '2026-12-13T02:00:00.000Z' }), 'push');
});

t('양쪽 다 바뀌면 → conflict', () => {
  assert.equal(planSync({ remoteTime: '2026-12-13T02:00:00.000Z', lastSyncAt: LAST, localSaved: '2026-12-13T03:00:00.000Z' }), 'conflict');
});

t('양쪽 다 그대로 → same', () => {
  assert.equal(planSync({ remoteTime: LAST, lastSyncAt: LAST, localSaved: '2026-12-12T23:00:00.000Z' }), 'same');
});

t('multipart 업로드 본문: 메타데이터(appDataFolder) + JSON 본문 + 경계', () => {
  const json = JSON.stringify({ version: 1, settings: {} });
  const { boundary, body } = buildMultipart({ name: 'poke-routine-save.json', parents: ['appDataFolder'], mimeType: 'application/json' }, json);
  assert.ok(body.includes(`--${boundary}`));
  assert.ok(body.includes('"parents":["appDataFolder"]'));
  assert.ok(body.includes('poke-routine-save.json'));
  assert.ok(body.includes(json));
  assert.ok(body.trimEnd().endsWith(`--${boundary}--`));
  assert.ok(!body.includes('undefined'));
});

t('자동 업로드 해시: 같은 내용은 같고, 바뀌면 달라진다', () => {
  assert.equal(hashOf('{"a":1}'), hashOf('{"a":1}'));
  assert.notEqual(hashOf('{"a":1}'), hashOf('{"a":2}'));
});

t('Drive 백업 본문(세이브 내보내기)에 코인·가방·빛나는 부적이 함께 담긴다', () => {
  const st = store.createDefaultState();
  st.coins = 120;
  st.bag.candy = 3;
  st.bag.eggRare = 1;
  st.shinyCharm = true;
  const json = JSON.stringify(store.buildExport(st));
  const { body } = buildMultipart({ name: 'poke-routine-save.json', parents: ['appDataFolder'], mimeType: 'application/json' }, json);
  assert.ok(body.includes('"coins":120'));
  assert.ok(body.includes('"candy":3'));
  assert.ok(body.includes('"eggRare":1'));
  assert.ok(body.includes('"shinyCharm":true'));

  const back = store.normalizeState(JSON.parse(json));
  assert.equal(back.coins, 120);
  assert.equal(back.bag.candy, 3);
  assert.equal(back.bag.eggRare, 1);
  assert.equal(back.shinyCharm, true);
});

t('Client ID 기본값: 저장값이 비어 있으면 포켓루틴 기본 클라이언트를 쓴다', () => {
  assert.match(DEFAULT_CLIENT_ID, /^\d+-[a-z0-9]+\.apps\.googleusercontent\.com$/);
  assert.equal(resolveClientId(''), DEFAULT_CLIENT_ID);
  assert.equal(resolveClientId(null), DEFAULT_CLIENT_ID);
  assert.equal(resolveClientId('   '), DEFAULT_CLIENT_ID);
  assert.equal(resolveClientId(undefined), DEFAULT_CLIENT_ID);
});

t('Client ID 기본값: 사용자가 넣은 다른 ID가 있으면 그것을 그대로 쓴다', () => {
  const custom = '9999-zzz.apps.googleusercontent.com';
  assert.equal(resolveClientId(custom), custom);
  assert.equal(resolveClientId(`  ${custom}  `), custom);
});

console.log(out.join('\n'));
console.log(out.every((r) => r.startsWith('✅')) ? '\nALL PASS' : '\nSOME FAILED');
