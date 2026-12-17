// 앱 셸(HTML·CSS·안드로이드 웹뷰 다리) 자체 점검(개발용): node test/shell.test.mjs
//
// v1.5.7 에서 고친 두 가지가 다시 어긋나지 않게 지킨다.
//  1) 안드로이드 앱(웹뷰 모드)에서만 보이는 '네이티브 모드로 전환' 버튼 — 설정 안에 있고, 기본은 숨김
//  2) 등장 애니메이션이 opacity:0 에서 시작하면 WebView 에서 내용이 영영 투명해진다
//     (오늘의 체크리스트가 비어 보이고 부모님 잠금·설정 팝업이 깨져 보이던 원인)
import assert from 'node:assert';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..');
const read = (p) => readFileSync(join(ROOT, p), 'utf8');

const out = [];
function t(name, fn) {
  try { fn(); out.push(`✅ ${name}`); } catch (e) { out.push(`❌ ${name} — ${e.message}`); process.exitCode = 1; }
}

const html = read('index.html');
const css = read('css/app.css');
const mainJs = read('js/main.js');
const swJs = read('sw.js');
const pkg = JSON.parse(read('package.json'));

/* ── 네이티브 전환 버튼 ─────────────────────────── */
t('설정 화면에 네이티브 전환 블록이 기본 숨김으로 있다', () => {
  assert.match(html, /id="nativeBlock"[^>]*hidden/, 'nativeBlock 은 hidden 으로 시작해야 한다(브라우저에선 안 보임)');
});

t('네이티브 전환 버튼이 설정(view-settings) 안에 있다', () => {
  const settingsStart = html.indexOf('id="settingsView"');
  const mainEnd = html.indexOf('</main>');
  const idx = html.indexOf('id="btnToNative"');
  assert.ok(settingsStart > 0, 'settingsView 가 있어야 한다');
  assert.ok(idx > settingsStart && idx < mainEnd, 'btnToNative 는 설정 뷰 안에 있어야 한다');
  assert.match(html, /📱 네이티브 모드로 전환/);
});

t('상단바를 가리던 플로팅 "네이티브로" 칩 문구가 웹앱에 없다', () => {
  assert.ok(!/⇄\s*네이티브로/.test(html), '웹앱 HTML 에 플로팅 칩 문구가 남아 있으면 안 된다');
});

t('AndroidScreenBridge 가 있을 때만 블록을 연다', () => {
  assert.match(mainJs, /window\.AndroidScreenBridge/);
  assert.match(mainJs, /typeof bridge\.switchToNative !== 'function'/);
  assert.match(mainJs, /block\.hidden = false/);
  assert.match(mainJs, /bridge\.switchToNative\(\)/);
});

t('시작할 때 다리 연결을 건다', () => {
  assert.match(mainJs, /bindNativeBridge\(\);/);
  assert.match(mainJs, /export function bindNativeBridge/);
});

/* ── 등장 애니메이션은 투명도로 시작하지 않는다 ── */
const ENTRANCE = ['rowIn', 'fadeIn', 'sheetIn', 'toastIn', 'popUp', 'revealPop', 'stampIn', 'sheetUp'];
for (const name of ENTRANCE) {
  t(`@keyframes ${name} 이 opacity:0 에서 시작하지 않는다`, () => {
    const m = css.match(new RegExp(`@keyframes\\s+${name}\\s*\\{([^\\n]*)\\}`));
    assert.ok(m, `${name} 키프레임을 찾지 못함`);
    assert.ok(!/opacity\s*:\s*0[;}]/.test(m[1]), `${name} 에 opacity:0 이 있으면 웹뷰에서 내용이 사라진다`);
  });
}

t('체크리스트 행 애니메이션은 transform 만 움직인다', () => {
  const m = css.match(/@keyframes\s+rowIn\s*\{([^}]*)\}/);
  assert.ok(m && /transform/.test(m[1]) && !/opacity/.test(m[1]));
});

/* ── 상·하단 시스템 바 / dvh 폴백 ───────────────── */
t('팝업 시트 높이에 vh 폴백이 있다(dvh 모르는 WebView)', () => {
  const panel = css.match(/\.sheet-panel\{([\s\S]*?)\}/);
  assert.ok(panel, '.sheet-panel 규칙이 있어야 한다');
  const body = panel[1];
  const vh = body.indexOf('max-height:min(86vh,900px)');
  const dvh = body.indexOf('max-height:min(86dvh,900px)');
  assert.ok(vh > -1 && dvh > vh, 'vh 폴백이 dvh 선언보다 먼저 와야 한다');
});

t('설정·도감 고정 패널에도 vh 폴백이 있다', () => {
  assert.match(css, /max-height:calc\(100vh - 100px\);\s*\/\*[^*]*\*\/\s*max-height:calc\(100dvh - 100px\)/);
});

t('모바일 하단 시트에도 vh 폴백이 있다', () => {
  assert.match(css, /max-height:88vh;max-height:88dvh/);
});

/* ── 버전·캐시 ──────────────────────────────────── */
t('index.html 의 캐시 키가 package.json 버전과 함께 올라가 있다', () => {
  assert.equal(pkg.version, '1.5.7');
  assert.match(html, /css\/app\.css\?v=20261217f/);
  assert.match(html, /js\/main\.js\?v=20261217f/);
  assert.match(html, /v1\.5\.7/);
});

t('서비스 워커 버전이 올라가 있다', () => {
  assert.match(swJs, /const VERSION = 'v30';/);
});

const fails = out.filter((l) => l.startsWith('❌')).length;
console.log(out.join('\n'));
console.log(`\n${out.length - fails}/${out.length} 통과`);
