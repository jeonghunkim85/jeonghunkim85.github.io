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
/* 주석은 빼고 본다 — v1.5.9 설명 주석에 남은 단어(“backdrop-filter 제거”·“max-height:calc(100vh - 96px)를 없앴다”)를
   규칙으로 잘못 잡지 않도록. */
const cssRules = css.replace(/\/\*[\s\S]*?\*\//g, '');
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
  const hits = cssRules
    .split('\n')
    .map((line, i) => [i + 1, line])
    .filter(([, line]) => /\d\s*dv(?:h|w|i|b|min|max)\b/.test(line))
    .map(([n, line]) => `${n}행: ${line.trim()}`);
  assert.deepEqual(hits, [], `동적 뷰포트 단위는 쓰지 않는다(vh 로) —\n${hits.join('\n')}`);
});

/* ── v1.5.9: 높이 계산에 vh 자체를 쓰지 않는다 ─────── */
// vh 가 0px 로 평가되는 웹뷰에서는 max-height:calc(100vh - 96px) 가 0 이 되어
// 오늘 체크리스트(.checklist{flex:1;min-height:0})가 0px 으로 접혀 내용이 보이지 않았다.
// 높이·최대높이에는 % 만 쓰고, 그 부모가 position:fixed(inset:0) 이라 % 가 뷰포트 기준으로 풀린다.
t('높이(max-height·height·min-height)에 vh 를 쓰지 않는다', () => {
  const hits = cssRules
    .split('\n')
    .map((line, i) => [i + 1, line])
    .filter(([, line]) => /(?:^|[;{\s])(?:max-height|height|min-height)\s*:[^;]*\d(?:vh|vw)\b/.test(line))
    .map(([n, line]) => `${n}행: ${line.trim()}`);
  assert.deepEqual(hits, [], `높이는 % 로 잡는다(vh 는 웹뷰에서 0px) —\n${hits.join('\n')}`);
});

t('팝업 시트 높이는 % 로 잡는다', () => {
  const panel = cssRules.match(/\.sheet-panel\{([\s\S]*?)\}/);
  assert.ok(panel, '.sheet-panel 규칙이 있어야 한다');
  assert.match(panel[1], /max-height:min\(86%,900px\)/);
});

t('설정·도감 고정 패널 높이는 % 로 잡는다', () => {
  assert.match(cssRules, /max-height:86%/);
});

t('모바일 하단 시트 높이는 % 로 잡는다', () => {
  assert.match(cssRules, /max-height:88%/);
});

t('오늘 카드의 높이 제한을 풀어 체크리스트가 접히지 않는다', () => {
  const block = cssRules.match(/@media \(min-width:1024px\)\{([\s\S]*?)\n\}/);
  assert.ok(block, '@media (min-width:1024px) 블록이 있어야 한다');
  const today = block[1].match(/\.today-card\{([^}]*)\}/);
  assert.ok(today, '.today-card 규칙이 있어야 한다');
  assert.ok(!/max-height/.test(today[1]), 'v1.5.9 — today-card 에 max-height 를 두면 vh:0 인 웹뷰에서 체크리스트가 0px 으로 접힌다');
});

/* ── v1.5.9: backdrop-filter·등장 애니메이션 제거 ──── */
t('backdrop-filter 를 쓰지 않는다(웹뷰 레이어 클리핑 방지)', () => {
  const hits = cssRules
    .split('\n')
    .map((line, i) => [i + 1, line])
    .filter(([, line]) => /backdrop-filter/.test(line))
    .map(([n, line]) => `${n}행: ${line.trim()}`);
  assert.deepEqual(hits, [], `backdrop-filter 는 fixed/overflow 와 겹치면 웹뷰에서 내용을 잘라낸다 —\n${hits.join('\n')}`);
});

t('체크리스트·도감·패널에 등장 애니메이션을 걸지 않는다', () => {
  for (const anim of ['rowIn', 'sheetIn', 'sheetUp']) {
    assert.ok(!new RegExp(`animation:\\s*${anim}\\b`).test(cssRules), `${anim} 애니메이션 사용처가 남아 있다`);
  }
  const item = cssRules.match(/\n\.item\{([\s\S]*?)\}/);
  assert.ok(item, '.item 규칙이 있어야 한다');
  assert.ok(!/animation/.test(item[1]), '.item 에 animation 이 있으면 웹뷰에서 행이 비어 보일 수 있다');
  const cell = cssRules.match(/\n\.dex-cell\{([\s\S]*?)\}/);
  assert.ok(cell, '.dex-cell 규칙이 있어야 한다');
  assert.ok(!/animation/.test(cell[1]), '.dex-cell 에 animation 이 있으면 웹뷰에서 카드가 비어 보일 수 있다');
});

t('설정·도감 고정 패널과 시트 패널에 animation 이 없다', () => {
  const view = cssRules.match(/@media \(min-width:768px\)\{[\s\S]*?body\[data-view="dex"\] \.view-dex,\s*body\[data-view="settings"\] \.view-settings\{([\s\S]*?)\n  \}/);
  assert.ok(view, '768px 이상 설정·도감 패널 규칙이 있어야 한다');
  assert.ok(!/animation/.test(view[1]), '패널에 animation 이 남아 있다');
  const panel = cssRules.match(/\.sheet-panel\{([\s\S]*?)\}/);
  assert.ok(!/animation/.test(panel[1]), '.sheet-panel 에 animation 이 남아 있다');
});

t('자바스크립트도 동적 뷰포트 단위를 쓰지 않는다', () => {
  const files = readdirSync(join(ROOT, 'js')).filter((f) => f.endsWith('.js'));
  const hits = files.filter((f) => /\d\s*dv(?:h|w|i|b|min|max)\b/.test(read(`js/${f}`)));
  assert.deepEqual(hits, [], `js 에서도 vh 만 쓴다: ${hits.join(', ')}`);
});

/* ── 버전·캐시 ──────────────────────────────────── */
t('index.html 의 캐시 키가 package.json 버전과 함께 올라가 있다', () => {
  assert.equal(pkg.version, '1.6.5');
  assert.match(html, /css\/app\.css\?v=20261222a/);
  assert.match(html, /js\/main\.js\?v=20261222a/);
  assert.match(html, /v1\.6\.5/);
});

t('서비스 워커 버전이 올라가 있다', () => {
  assert.match(swJs, /const VERSION = 'v40';/);
});

/* ── v1.5.9: 화면에 보이는 버전 배지 ─────────────── */
t('상단에 웹앱 버전 배지가 있고 웹뷰 모드에서 표시가 바뀐다', () => {
  assert.match(html, /id="appVer"[^>]*>v1\.6\.5</);
  assert.match(mainJs, /export const APP_VERSION = '1\.6\.5'/);
  assert.match(mainJs, /AndroidScreenBridge/);
  assert.match(mainJs, /· 웹뷰/);
  assert.match(mainJs, /showVersionBadge\(\);/);
  assert.match(cssRules, /\.app-ver\{/);
});

/* ── v1.5.10: 도감 마일스톤 보너스 설정 · 인스턴트 2배 XP ── */
t('설정의 부모님 전용 영역에 도감 마일스톤 설정(단위·코인)이 있다', () => {
  const settingsView = html.slice(html.indexOf('id="settingsView"'), html.indexOf('</main>'));
  const growthBlock = settingsView.slice(settingsView.indexOf('성장 설정'), settingsView.indexOf('고정 루틴'));
  assert.match(growthBlock, /id="setDexUnit"/, '단위 입력이 성장 설정 안에 있어야 한다');
  assert.match(growthBlock, /id="setDexCoins"/, '코인 입력이 성장 설정 안에 있어야 한다');
  assert.match(growthBlock, /dexUnitPresets/);
  assert.match(growthBlock, /dexCoinPresets/);
  const settingsJs = read('js/settings.js');
  assert.match(settingsJs, /lock\.requireParent\(DEX_PARENT_MSG\)/, '도감 마일스톤 설정은 부모님 잠금을 거쳐야 한다');
  assert.match(settingsJs, /shop\.setDexMilestoneSettings/);
});

t('인스턴트 할일 추가 시트에 ⭐ 2배 XP 토글이 있다', () => {
  const uiJs = read('js/ui.js');
  const addSheet = uiJs.slice(uiJs.indexOf('export async function openAddItem'), uiJs.indexOf('/* ── 기록 보기'));
  assert.match(addSheet, /id="addDouble"/, '2배 XP 체크박스가 인스턴트 추가 시트에 있어야 한다');
  assert.match(addSheet, /⭐ 2배 XP/);
  assert.match(addSheet, /doubleXp/);
});

/* ── v1.6.0: 배틀 — 진입점 · 화면 · 설정 · 금지 규칙 ── */
t('오늘 화면에 ⚔️ 배틀! 버튼과 헤더 🎟 도전권 칩이 있다', () => {
  assert.match(html, /id="btnBattlePill"/);
  assert.match(html, /id="battlePillTickets"/);
  assert.match(html, /id="headerTickets"/);
  assert.match(html, /data-tab="battle"/);
  assert.match(html, /id="battleView"/);
  const uiJs = read('js/ui.js');
  assert.match(uiJs, /bt\.remaining|ti\.remaining/);
});

t('부모님용 ⚔️ 배틀 설정 블록이 .parent-only 안에 있고 연습 모드 기본 OFF·목표 달성 시 지급이다', () => {
  const block = html.slice(html.indexOf('id="battleSettingsBlock"'), html.indexOf('id="driveBlock"'));
  assert.match(block, /class="setting-block parent-only"/);
  assert.match(block, /id="setBattleEnabled"/);
  assert.match(block, /id="setBattleMode"/);
  assert.match(block, /data-mode="goal"/);
  assert.match(block, /data-mode="check"/);
  assert.match(block, /id="setBattleTickets"/);
  assert.match(block, /id="setBattleCap"/);
  assert.match(block, /id="setBattlePractice"/);
  assert.match(block, /기본 OFF/);
  const storeJs = read('js/store.js');
  assert.match(storeJs, /BATTLE_DEFAULTS = \{ enabled: true, ticketMode: 'goal', maxTickets: 2, dailyCoinCap: 40, practice: false \}/);
});

t('서비스 워커 셸에 배틀 파일 3개가 들어 있다', () => {
  assert.match(swJs, /\.\/js\/battle-data\.js/);
  assert.match(swJs, /\.\/js\/battle\.js/);
  assert.match(swJs, /\.\/js\/battle-ui\.js/);
});

t('배틀 CSS 에 vh·backdrop-filter·opacity:0 등장 애니메이션이 없다', () => {
  const markIdx = css.indexOf('v1.6.0 — ⚔️ 배틀');
  assert.ok(markIdx > 0, '배틀 CSS 블록이 있어야 한다');
  const blockStart = css.lastIndexOf('/*', markIdx);
  const tail = css.slice(blockStart).replace(/\/\*[\s\S]*?\*\//g, '');
  assert.ok(tail.length > 500, '배틀 CSS 블록이 있어야 한다');
  assert.ok(!/backdrop-filter/.test(tail));
  assert.ok(!/\d\s*dv(?:h|w|i|b|min|max)\b/.test(tail));
  assert.ok(!/(?:^|[;{\s])(?:max-height|height|min-height)\s*:[^;]*\d(?:vh|vw)\b/.test(tail));
  assert.ok(!/opacity\s*:\s*0[;}]/.test(tail), 'opacity:0 으로 시작하는 등장 애니메이션 금지');
  for (const name of ['btShake', 'btFloat']) {
    const m = tail.match(new RegExp(`@keyframes\\s+${name}\\s*\\{([^\\n]*)`));
    assert.ok(m, `${name} 키프레임`);
    assert.ok(!/opacity/.test(m[1]), `${name} 은 transform 만 쓴다`);
  }
});

/* ── v1.6.1: SP(기력) · 난이도 상향 ── */
t('배틀 화면에 SP 표시·비용 뱃지·SP 부족 비활성·연습 전용 최선 테두리가 있다', () => {
  const uiJs = read('js/battle-ui.js');
  const battleJs = read('js/battle.js');
  assert.match(uiJs, /bt-sp sp-\$\{side\}/, '내·상대 SP 칩');
  assert.match(uiJs, /턴당 \+\$\{battle\.SP_REGEN\}/, '턴당 +2 안내');
  assert.match(uiJs, /무료\(0 SP\)/, '0 SP 뱃지');
  assert.match(uiJs, /⚡ \$\{cost\} SP/, 'SP 비용 뱃지');
  assert.match(uiJs, /SP 부족/, 'SP 부족 표시');
  assert.match(uiJs, /is-short/, 'SP 부족 비활성 스타일');
  assert.match(uiJs, /const disabled = noPp \|\| short;/, 'SP 부족 기술 disabled');
  assert.match(uiJs, /if \(b\.tier === 'practice' && bestIdx >= 0\)/, '최선 기술 테두리는 연습 모드에서만');
  assert.match(uiJs, /data-bt-move="-1"/, '0 SP 기본 공격 폴백 버튼');
  assert.match(battleJs, /export function moveSpCost/, 'moveSpCost');
  assert.match(battleJs, /SP_START = 3/, '시작 SP 3');
  assert.match(battleJs, /SP_MAX = 10/, '최대 SP 10');
  assert.match(battleJs, /SP_REGEN = 2/, '턴당 +2');
  assert.match(cssRules, /\.bt-sp\{/, 'SP 칩 CSS');
  assert.match(cssRules, /\.bt-cost\{/, 'SP 비용 뱃지 CSS');
});

/* ── v1.6.2: 📜 기록 — 코인·XP 이력 · 필터 칩 ── */
t('기록보기에 코인·XP 이력(필터 칩·증감 뱃지)이 있고 금지 CSS 를 쓰지 않는다', () => {
  const uiJs = read('js/ui.js');
  const historyJs = read('js/history.js');
  assert.match(historyJs, /coin_xp: '코인·XP'/, 'coin_xp 종류');
  assert.match(historyJs, /HISTORY_FILTERS = \[/, '필터 칩 정의');
  assert.match(historyJs, /export function filterHistory/, '필터 함수');
  assert.match(historyJs, /export function xpText/, 'XP 증감 표기');
  assert.match(historyJs, /export function coinText/, '코인 증감 표기');
  assert.match(historyJs, /HISTORY_MAX = 500/, '보관 상한 500');
  assert.match(uiJs, /hist-filters/, '필터 칩 컨테이너');
  assert.match(uiJs, /hist-delta/, '증감 뱃지');
  const start = css.indexOf('/* v1.6.2 — 코인·XP 이력');
  const end = css.indexOf('/* 폰 폭(82px 카드)', start);
  assert.ok(start > 0 && end > start, 'v1.6.2 기록 CSS 블록이 있어야 한다');
  const block = css.slice(start, end).replace(/\/\*[\s\S]*?\*\//g, '');
  assert.ok(block.length > 300, 'v1.6.2 기록 CSS 블록이 있어야 한다');
  assert.ok(!/backdrop-filter/.test(block));
  assert.ok(!/\d\s*dv(?:h|w|i|b|min|max)\b/.test(block));
  assert.ok(!/(?:^|[;{\s])(?:max-height|height|min-height)\s*:[^;]*\d(?:vh|vw)\b/.test(block));
  assert.ok(!/animation\s*:/.test(block), 'v1.6.2 CSS 에 등장 애니메이션 금지');
  assert.match(cssRules, /\.hist-chip\[aria-pressed="true"\]\{/);
  assert.match(cssRules, /\.hist-delta\.is-coin\.down\{/);
});

/* ── v1.6.3: 연습 모드 OFF 시 로비에서 완전히 숨김 · 설정 잠금 숨김 확인 ── */
t('연습 모드가 꺼져 있으면 배틀 로비에 연습 카드·안내를 그리지 않는다 (v1.6.3)', () => {
  const uiJs = read('js/battle-ui.js');
  const lobby = uiJs.slice(uiJs.indexOf('function renderLobby'), uiJs.indexOf('function rarityLabel'));
  assert.match(lobby, /const practiceCard = sb\.practice\s*\?\s*tierCard\('practice'/, '연습 카드는 sb.practice 가 켜졌을 때만 만든다');
  assert.ok(!/연습 모드 — OFF/.test(lobby), '꺼진 연습 모드 안내 카드가 남아 있으면 안 된다');
  assert.ok(!/tier-practice is-locked/.test(lobby), '잠긴 연습 카드 스타일이 남아 있으면 안 된다');
  assert.ok(!/연습 모드 허용/.test(lobby), '로비에서 부모님 설정 경로를 안내하지 않는다');
});

t('웹앱 설정 화면은 부모님 잠금 전에는 부모님 전용 블록을 숨긴다', () => {
  assert.match(cssRules, /\.view-settings\.is-locked \.parent-only\{display:none !important\}/);
  const settingsJs = read('js/settings.js');
  assert.match(settingsJs, /classList\.toggle\('is-locked', !unlocked\)/);
  const settingsView = html.slice(html.indexOf('id="settingsView"'), html.indexOf('</main>'));
  for (const id of ['battleSettingsBlock', 'driveBlock']) {
    assert.match(settingsView, new RegExp(`class="setting-block parent-only" id="${id}"`));
  }
  assert.equal((settingsView.match(/class="setting-block parent-only"/g) || []).length, 5, '부모님 전용 블록 5개(성장·루틴·배틀·Drive·세이브)');
});

/* ── v1.6.4: 도감 마일스톤 코인 지급 알림 — 축하 배너 · 토스트 큐 · 연출 뒤 표시 ── */
t('도감 마일스톤 축하 배너 요소가 index.html 에 있고 기본 숨김이다', () => {
  assert.match(html, /<div class="milestone-banner" id="milestoneBanner" hidden role="alert" aria-live="assertive"><\/div>/);
});

t('토스트는 하나씩 차례로 보여 주는 큐로 바뀌었다(겹쳐도 덮여 사라지지 않게)', () => {
  const kit = read('js/ui-kit.js');
  assert.match(kit, /const toastQueue = \[\]/);
  assert.match(kit, /function pumpToasts\(\)/);
  assert.match(kit, /toastQueue\.push\(item\);\s*\n\s*pumpToasts\(\);/);
  assert.match(kit, /export function celebrateMilestone\(messages/);
  assert.match(kit, /const milestoneQueue = \[\]/);
  assert.match(kit, /function pumpMilestones\(\)/);
  assert.match(kit, /🏅 도감 마일스톤 달성!/);
  // 새 토스트가 이전 토스트를 바로 지우지 않는다(큐를 거쳐 하나씩)
  assert.ok(!/host\.innerHTML\s*=\s*''/.test(kit.slice(kit.indexOf('function pumpToasts'), kit.indexOf('function pumpMilestones'))));
});

t('fx.js 는 연출이 끝난 뒤 실행할 afterEvents 훅을 제공한다', () => {
  const fx = read('js/fx.js');
  assert.match(fx, /export function eventsBusy\(\)/);
  assert.match(fx, /export function afterEvents\(fn, maxWait = 9000\)/);
  assert.match(fx, /flushIdleWaiters\(\);/);
  assert.match(fx, /if \(!eventsBusy\(\)\) \{ fn\(\); return; \}/);
});

t('main.js 는 갱신·시작 두 경로 모두에서 마일스톤 배너를 띄운다(문구는 shop.dexMilestoneMessages)', () => {
  assert.match(mainJs, /import \{ toast, celebrateMilestone \} from '\.\/ui-kit\.js'/);
  assert.match(mainJs, /import \{ playEvents, afterEvents, unlockAudio, sfx \} from '\.\/fx\.js'/);
  assert.match(mainJs, /function notifyDexMilestones\(res\)/);
  assert.match(mainJs, /const msgs = shop\.dexMilestoneMessages\(res\);\n\s*if \(!msgs\.length\) return;\n\s*afterEvents\(\(\) => celebrateMilestone\(msgs\)\);/);
  assert.equal((mainJs.match(/notifyDexMilestones\(dexBonus\)/g) || []).length, 2, 'refreshAll 과 start 두 곳');
  assert.ok(!/notifyDexMilestone\(/.test(mainJs), '옛 단일 setTimeout 토스트 notifyDexMilestone 은 남아 있지 않다');
  const shopJs = read('js/shop.js');
  assert.match(shopJs, /export function dexMilestoneMessages\(res\)/);
  assert.match(shopJs, /🎉 도감 \$\{m\}마리 달성! \+\$\{coins\} 🪙/);
});

t('마일스톤 배너 CSS 는 금색·최상위 z-index 이고 금지 규칙을 쓰지 않는다', () => {
  const m = cssRules.match(/\n\.milestone-banner\{([\s\S]*?)\}/);
  assert.ok(m, '.milestone-banner 규칙이 있어야 한다');
  assert.match(m[1], /position:fixed/);
  assert.match(m[1], /z-index:130/);
  assert.ok(!/\d\s*dv(?:h|w|i|b|min|max)\b/.test(m[1]));
  assert.ok(!/backdrop-filter/.test(m[1]));
  assert.ok(!/(?:^|[;{\s])(?:max-height|height|min-height)\s*:[^;]*\d(?:vh|vw)\b/.test(m[1]));
  const mark = css.indexOf('v1.6.4 — 도감 마일스톤 축하 배너');
  const block = css.slice(css.lastIndexOf('/*', mark), css.indexOf('/* ── 애니메이션')).replace(/\/\*[\s\S]*?\*\//g, '');
  assert.ok(block.length > 200);
  assert.ok(!/animation\s*:/.test(block), 'v1.6.4 배너 CSS 에 등장 애니메이션 금지');
  assert.ok(!/\bvh\b|\bdvh\b|backdrop-filter/.test(block), '주석을 뺀 v1.6.4 배너 CSS 에 금지 규칙 금지');
  assert.match(cssRules, /\.milestone-banner\[hidden\]\{display:none\}/);
  assert.match(cssRules, /\.milestone-banner \.ms-title\{/);
  assert.match(cssRules, /\.milestone-banner \.ms-body\{/);
});

/* ── v1.6.5: 이로치 천장(Pity) — 상점 부적 카드 한 줄 · 확률 곡선 · 적용 순간 1회 갱신 ── */
t('이로치 천장: game.js 가 부적·미보유 곡선 상수와 shinyPityInfo·recordShinyOutcome 을 제공한다', () => {
  const gameJs = read('js/game.js');
  assert.match(gameJs, /SHINY_PITY_CHARM = \{ base: SHINY_CHARM_RATE, softStart: 9, step: 0\.10, hardCap: 12 \}/);
  assert.match(gameJs, /SHINY_PITY_NORMAL = \{ base: SHINY_RATE, softStart: 25, step: 0\.04, hardCap: 40 \}/);
  assert.match(gameJs, /export function shinyRateOf\(state\)/);
  assert.match(gameJs, /export function shinyPityInfo\(state\)/);
  assert.match(gameJs, /export function recordShinyOutcome\(state, isShiny\)/);
  assert.match(gameJs, /if \(state && firstApply\) recordShinyOutcome\(state, !!line\.isShiny\)/);
});

t('이로치 천장: 알이 실제로 적용되는 순간 main.js 가 state 를 넘겨 한 번만 갱신한다', () => {
  assert.match(mainJs, /if \(target && !target\.speciesId\) \{\n\s*\/\*[^\n]*\*\/\n\s*game\.applyEggSpecies\(target, line, now\);/);
  assert.equal((mainJs.match(/applyEggSpecies\(/g) || []).length, 1, 'applyEggSpecies 호출은 ensureEgg 한 곳');
});

t('이로치 천장: 상점 빛나는 부적 카드·가방 섹션에 천장 진행도와 다음 알 확률 한 줄이 있다', () => {
  const shopJs = read('js/shop.js');
  assert.match(shopJs, /export function shinyPityLine\(state\)/);
  assert.match(shopJs, /game\.shinyPityInfo\(state\)/);
  assert.match(shopJs, /info\.hasCharm \? '보유 중 · ' : ''/);
  assert.match(shopJs, /천장 \$\{info\.progress\} \/ \$\{info\.cap\} · \$\{next\}/);
  assert.match(shopJs, /다음 알 100% 확정!/);
  assert.match(shopJs, /data-pity="shop"/);
  assert.match(shopJs, /data-pity="bag"/);
});

t('이로치 천장: 세이브 기본값·정규화·내보내기에 shinyPity 가 있다', () => {
  const storeJs = read('js/store.js');
  assert.match(storeJs, /shinyPity: 0,/);
  assert.match(storeJs, /base\.shinyPity = Math\.max\(0, Math\.floor\(Number\(raw\.shinyPity\) \|\| 0\)\)/);
  assert.match(storeJs, /shinyPity: Math\.max\(0, Math\.floor\(Number\(state\.shinyPity\) \|\| 0\)\),/);
});

t('이로치 천장 CSS 는 한 줄 강조뿐이고 금지 규칙을 쓰지 않는다', () => {
  const mark = css.indexOf('v1.6.5 — 이로치 천장');
  assert.ok(mark > 0, 'v1.6.5 CSS 블록이 있어야 한다');
  const block = css.slice(css.lastIndexOf('/*', mark), css.indexOf('/* ── 애니메이션')).replace(/\/\*[\s\S]*?\*\//g, '');
  assert.ok(block.length > 60);
  assert.match(block, /\.shop-main \.hint\.pity-line\{/);
  assert.ok(!/\d\s*dv(?:h|w|i|b|min|max)\b/.test(block));
  assert.ok(!/backdrop-filter/.test(block));
  assert.ok(!/(?:^|[;{\s])(?:max-height|height|min-height)\s*:[^;]*\d(?:vh|vw)\b/.test(block));
  assert.ok(!/animation\s*:/.test(block));
});

const fails = out.filter((l) => l.startsWith('❌')).length;
console.log(out.join('\n'));
console.log(`\n${out.length - fails}/${out.length} 통과`);
