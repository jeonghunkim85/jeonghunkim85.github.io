// 앱 셸(HTML·CSS·안드로이드 웹뷰 다리) 자체 점검(개발용): node test/shell.test.mjs
//
// v1.5.7 에서 고친 두 가지가 다시 어긋나지 않게 지킨다.
//  1) 안드로이드 앱(웹뷰 모드)에서만 보이는 '네이티브 모드로 전환' 버튼 — 설정 안에 있고, 기본은 숨김
//  2) 등장 애니메이션이 opacity:0 에서 시작하면 WebView 에서 내용이 영영 투명해진다
//     (오늘의 체크리스트가 비어 보이고 부모님 잠금·설정 팝업이 깨져 보이던 원인)
import assert from 'node:assert';
import { readFileSync, readdirSync } from 'node:fs';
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

/* ── 뷰포트 높이는 vh 만 (v1.5.8) ─────────────────── */
// 태블릿의 Android System WebView 는 동적 뷰포트 단위를 '지원함'으로 파싱하면서도 0px 로 평가한다.
// 그러면 max-height:calc(100vh - 100px) 를 뒤에서 덮어써 max-height:0 이 되고,
// padding 만 남아 설정·부모님 잠금 팝업이 40px 짜리 납작한 띠가 된다(2026-12-17 사진).
// vh 폴백을 앞에 두는 것으로는 못 막는다(뒤 선언이 이기므로). 그래서 아예 쓰지 않는다.
// grep -rn "dvh" poke-routine/ → 0건이어야 한다.
t('css/app.css 에 동적 뷰포트 단위가 없다(태블릿 WebView 에서 0px 가 됨)', () => {
  const hits = css
    .split('\n')
    .map((line, i) => [i + 1, line])
    .filter(([, line]) => /\d\s*dv(?:h|w|i|b|min|max)\b/.test(line))
    .map(([n, line]) => `${n}행: ${line.trim()}`);
  assert.deepEqual(hits, [], `동적 뷰포트 단위는 쓰지 않는다(vh 로) —\n${hits.join('\n')}`);
});

t('팝업 시트 높이는 vh 로 잡는다', () => {
  const panel = css.match(/\.sheet-panel\{([\s\S]*?)\}/);
  assert.ok(panel, '.sheet-panel 규칙이 있어야 한다');
  assert.match(panel[1], /max-height:min\(86vh,900px\)/);
});

t('설정·도감 고정 패널 높이는 vh 로 잡는다', () => {
  assert.match(css, /max-height:calc\(100vh - 100px\)/);
});

t('모바일 하단 시트 높이는 vh 로 잡는다', () => {
  assert.match(css, /max-height:88vh/);
});

t('자바스크립트도 동적 뷰포트 단위를 쓰지 않는다', () => {
  const files = readdirSync(join(ROOT, 'js')).filter((f) => f.endsWith('.js'));
  const hits = files.filter((f) => /\d\s*dv(?:h|w|i|b|min|max)\b/.test(read(`js/${f}`)));
  assert.deepEqual(hits, [], `js 에서도 vh 만 쓴다: ${hits.join(', ')}`);
});

/* ── 버전·캐시 ──────────────────────────────────── */
t('index.html 의 캐시 키가 package.json 버전과 함께 올라가 있다', () => {
  assert.equal(pkg.version, '1.5.8');
  assert.match(html, /css\/app\.css\?v=20261217g/);
  assert.match(html, /js\/main\.js\?v=20261217g/);
  assert.match(html, /v1\.5\.8/);
});

t('서비스 워커 버전이 올라가 있다', () => {
  assert.match(swJs, /const VERSION = 'v31';/);
});

const fails = out.filter((l) => l.startsWith('❌')).length;
console.log(out.join('\n'));
console.log(`\n${out.length - fails}/${out.length} 통과`);
