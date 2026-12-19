// main.js — 앱 시작, 날짜 전환, 진행 처리 오케스트레이션
import { setState, getState, onRefresh, refresh } from './context.js';
import * as store from './store.js';
import * as game from './game.js';
import * as api from './api.js';
import { dateKey, $sel } from './util.js';
import { render, bindUI, tick, setView } from './ui.js';
import { bindDex } from './dex.js';
import { bindSettings } from './settings.js';
import { playEvents, unlockAudio, sfx } from './fx.js';
import { toast } from './ui-kit.js';
import * as lock from './lock.js';
import * as sync from './sync.js';
import * as shop from './shop.js';
import * as history from './history.js';
import * as battle from './battle.js';

/* 진단용 오류 수집(콘솔을 볼 수 없는 환경에서도 상태 확인 가능) */
window.__pkErrors = [];
window.addEventListener('error', (e) => {
  window.__pkErrors.push(`error: ${e.message || e.error || ''}`);
});
window.addEventListener('unhandledrejection', (e) => {
  const r = e.reason;
  window.__pkErrors.push(`promise: ${(r && (r.message || r)) || ''}`);
});

let eggBusy = false;
let eggFailAt = 0;

/* ── 오늘 로그 확보 ─────────────────────────────── */
function ensureTodayLog() {
  const st = getState();
  game.ensureTodayLog(st, st.meta.activeDate);
}

/* ── 날짜 전환 ──────────────────────────────────── */
function rollover() {
  const st = getState();
  const today = dateKey();
  if (!st.meta.activeDate) st.meta.activeDate = today;
  if (st.meta.activeDate === today) {
    game.ensureTodayLog(st, today);
    return false;
  }
  const prev = st.meta.activeDate;
  const prevLog = st.dailyLogs[prev];
  const carried = prevLog
    ? prevLog.items.filter((i) => i.isAdHoc && i.carryOver && i.status === 'pending')
    : [];

  // 자정 직전에 100 XP를 넘겼는데 화면이 닫혀 있던 경우까지 놓치지 않게 먼저 정산한다
  game.reconcileProgression(st);
  shop.reconcileCoins(st);

  for (const key of Object.keys(st.dailyLogs).sort()) {
    if (key < today) game.finalizeLog(st, key);
  }
  game.normalizePokemonForNewDay(st, prev, today);
  st.meta.activeDate = today;
  /* 배틀 일일 값(도전권 사용·코인·전적) 초기화 — 배지·트로피·최근 전적·파티는 유지 */
  battle.dailyReset(st);
  game.ensureTodayLog(st, today, carried);
  history.pruneHistory(st);
  store.saveState(st);
  return true;
}

/* ── 알 종 확정(네트워크) ───────────────────────── */
async function ensureEgg(force) {
  const st = getState();
  if (!st.pokemon.current) {
    const dayXp = game.dayStats(st, st.meta.activeDate).xpEarned;
    st.pokemon.current = game.newEgg(st, { xpBaseDate: st.meta.activeDate, xpBaseDayValue: dayXp });
  }
  const cur = st.pokemon.current;
  if (!cur || cur.speciesId || eggBusy) return;
  if (!force && Date.now() < eggFailAt) return;
  eggBusy = true;
  try {
    const tier = cur.eggTier || 'normal';
    const st0 = getState();
    const rate = game.shinyRateOf(st0);
    /* 도감에 없는 종을 먼저 뽑고, 분기 진화에서도 아직 없는 진화형을 먼저 고른다 */
    const ownedIds = game.ownedSpeciesIds(st0);
    const speciesId = await api.pickEggSpeciesId(tier, { ownedIds });
    if (!speciesId) throw new Error('알 종을 뽑지 못했습니다.');
    const line = await api.resolveLine(speciesId, { shinyRate: rate, ownedIds });
    const now = getState();
    const target = now.pokemon.current;
    if (target && !target.speciesId) {
      game.applyEggSpecies(target, line);
      /* 종이 늦게 정해진 알의 기록(이름='알')을 지금 종 이름으로 고친다 */
      history.resolvePendingPokemon(now, target);
      store.saveState(now);
      render();
    }
  } catch (e) {
    eggFailAt = Date.now() + 45000;
    console.warn('[포켓루틴] 알 정보를 불러오지 못했습니다.', e);
  } finally {
    eggBusy = false;
  }
}

/* 목표 달성 보너스(코인·이상한 사탕) 정산 알림 — start()와 refreshAll()이 같은 문구를 쓴다 */
function notifyGoalBonus(coins, delay = 1500) {
  if (!coins) return;
  const bonus = Math.round(Number(coins.bonus) || 0);
  const candy = Math.round(Number(coins.candy) || 0);
  if (!bonus && !candy) return;
  const msg = candy
    ? `🎉 오늘 목표 달성! +${bonus} 🪙 과 🍬 이상한 사탕 ${candy}개`
    : `🎉 오늘 목표 달성! +${bonus} 🪙`;
  setTimeout(() => toast(msg, { kind: 'ok', ms: 3600 }), delay);
}

/* ── 안드로이드 앱(WebView)·홈 화면 위젯 연동 ─────────── */
/* 네이티브 앱(AndroidBridge)에서만 동작한다. 일반 브라우저에서는 조용히 넘어간다. */
function pushWidgetState() {
  const bridge = window.AndroidBridge;
  if (!bridge || typeof bridge.updateWidget !== 'function') return;
  try {
    const st = getState();
    if (!st) return;
    const snap = game.widgetSnapshot(st);
    const payload = {
      ...snap,
      /* 위젯은 정지 이미지만 보여 줄 수 있어 웹 화면(움직이는 GIF) 대신 같은 포켓몬의
         공식 일러스트 PNG를 먼저 쓰고, 실패하면 기본 스프라이트 PNG로 넘긴다. */
      spriteUrl: snap.spriteId ? api.artwork(snap.spriteId, snap.isShiny) : '',
      spriteFallbackUrl: snap.spriteId ? api.plainSprite(snap.spriteId, snap.isShiny) : '',
      /* 위젯 GIF 애니메이션 테스트용 — 앱이 GIF 파일을 그대로 넘겨 보여 준다.
         Showdown GIF가 없는 포켓몬은 예전 흑백 animated GIF로 넘어간다. */
      animatedSpriteUrl: snap.spriteId ? api.showdownSprite(snap.spriteId, snap.isShiny) : '',
      animatedSpriteFallbackUrl: snap.spriteId ? api.animatedSprite(snap.spriteId, snap.isShiny) : '',
    };
    bridge.updateWidget(JSON.stringify(payload));
  } catch (e) {
    console.warn('[포켓루틴] 위젯 상태를 보내지 못했습니다.', e);
  }
}

/* 도감 마일스톤 보너스 알림 — "🎉 도감 10마리 달성! +200 코인" (한 번에 여러 단위를 넘으면 차례로) */
function notifyDexMilestone(res, delay = 1500) {
  if (!res || !Array.isArray(res.milestones) || !res.milestones.length) return;
  const coins = Math.round(Number(res.coins) || 0);
  if (!(coins > 0)) return;
  const msgs = res.milestones.map((m) => `🎉 도감 ${m}마리 달성! +${coins} 코인`);
  setTimeout(() => {
    msgs.forEach((msg, i) => setTimeout(() => toast(msg, { kind: 'ok', ms: 3600 }), i * 700));
  }, delay);
}

/* ── 전체 갱신 ────────────────────────────────────── */
function refreshAll(opts = {}) {
  const st = getState();
  if (!st) return;
  ensureTodayLog();
  /* 기존 세이브 보정으로 도감 항목이 늘어난 순간은 마일스톤 소급 지급으로 이어지지 않게 기준만 다시 잡는다 */
  if (game.migrateDexStages(st) > 0) shop.rebaseDexMilestone(st);
  const events = game.reconcileProgression(st);
  const coins = shop.reconcileCoins(st);
  const dexBonus = shop.reconcileDexMilestone(st);
  battle.dailyReset(st);
  store.saveState(st);
  render();
  lock.renderLockUI();
  pushWidgetState();
  sync.onStateChanged();
  if (events.length) {
    playEvents(events, { sound: st.settings.soundEnabled !== false && !opts.silent });
    const grad = events.filter((e) => e.type === 'graduate').length;
    if (grad) {
      setTimeout(() => toast(`🎓 도감에 ${grad}마리 등록! 새 알이 놓였어요`, { kind: 'ok', ms: 3400 }), 600);
    }
  }
  notifyGoalBonus(coins);
  notifyDexMilestone(dexBonus, 2000);
  const cur = st.pokemon.current;
  if (cur && !cur.speciesId) ensureEgg(false);
}

onRefresh(refreshAll);

/* ── 안드로이드 앱(웹뷰 모드)에서만 보이는 '네이티브 모드로 전환' 버튼 ─────────
   네이티브 앱의 WebModeScreen 이 WebView 에 `AndroidScreenBridge.switchToNative()` 를
   붙여 준다. 일반 브라우저에는 그 객체가 없으므로 설정 항목 자체가 숨어 있다가,
   앱 웹뷰에서 열렸을 때만 보인다. 누르면 앱이 세이브를 먼저 대조한 뒤 네이티브 화면으로 돌아간다. */
export function bindNativeBridge() {
  const block = $sel('#nativeBlock');
  const btn = $sel('#btnToNative');
  if (!block || !btn) return;
  const bridge = window.AndroidScreenBridge;
  if (!bridge || typeof bridge.switchToNative !== 'function') {
    block.hidden = true;
    return;
  }
  block.hidden = false;
  btn.addEventListener('click', () => {
    btn.disabled = true;
    btn.textContent = '네이티브 모드로 바꾸는 중…';
    try {
      bridge.switchToNative();
    } catch (e) {
      btn.disabled = false;
      btn.textContent = '📱 네이티브 모드로 전환';
      toast('네이티브 모드로 바꾸지 못했어요. 잠시 뒤 다시 눌러 주세요.', { kind: 'err' });
    }
  });
}

/* ── 버전 배지 ─────────────────────────────────────
   상단 오른쪽에 지금 화면이 실제로 불러온 웹앱 버전을 아주 작게 보여 준다.
   안드로이드 앱의 웹뷰 모드(`AndroidScreenBridge` 가 있는 경우)에서는 `v1.5.9 · 웹뷰` 로,
   일반 브라우저에서는 `v1.5.10` 로 나온다. 웹뷰 캐시에 묶여 예전 화면이 떠 있을 때 바로 알아채기 위한 표시다. */
export const APP_VERSION = '1.6.2';

export function showVersionBadge() {
  const el = $sel('#appVer');
  if (!el) return;
  const bridge = window.AndroidScreenBridge;
  const inWebView = !!(bridge && typeof bridge.switchToNative === 'function');
  el.textContent = inWebView ? `v${APP_VERSION} · 웹뷰` : `v${APP_VERSION}`;
  el.classList.toggle('is-webview', inWebView);
  el.title = inWebView ? '안드로이드 웹뷰 모드에서 불러온 웹앱 버전' : '웹앱 버전';
}

/* ── 시작 ───────────────────────────────────────── */
function start() {
  /* 화면을 그리기 전에 먼저 버전부터 찍는다 — 뒤에서 무엇이 실패해도 버전은 보이게 */
  showVersionBadge();

  const st = store.loadState();
  setState(st);

  const rolled = rollover();
  ensureTodayLog();
  battle.dailyReset(st);
  if (game.migrateDexStages(st) > 0) shop.rebaseDexMilestone(st);
  game.reconcileProgression(st);
  const coins = shop.reconcileCoins(st);
  const dexBonus = shop.reconcileDexMilestone(st);
  store.saveState(st);

  bindUI();
  bindDex();
  bindSettings();
  bindNativeBridge();
  render();
  lock.renderLockUI();
  pushWidgetState();
  /* 앱을 열 때 뒤늦게 정산된 목표 달성 보너스·도감 마일스톤도 알린다(화면이 그려진 뒤에) */
  notifyGoalBonus(coins, 1200);
  notifyDexMilestone(dexBonus, 2400);
  if (location.hash === '#dex') setView('dex');
  if (location.hash === '#settings') setView('settings');
  if (location.hash === '#battle') setView('battle');
  ensureEgg(true);
  sync.preload();
  sync.initSync();

  // 첫 사용자 제스처에서 오디오 잠금 해제(iOS)
  const unlock = () => {
    unlockAudio();
    window.removeEventListener('pointerdown', unlock);
    window.removeEventListener('keydown', unlock);
  };
  window.addEventListener('pointerdown', unlock, { once: true });
  window.addEventListener('keydown', unlock, { once: true });

  setInterval(() => {
    try {
      if (rollover()) {
        refreshAll({ silent: true });
        toast('새로운 하루예요. 오늘 루틴을 시작해요!', { kind: 'ok', ms: 3200 });
      } else {
        tick();
      }
    } catch (e) {
      console.warn(e);
    }
  }, 20000);

  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible') {
      try {
        if (rollover()) refreshAll({ silent: true });
        else tick();
      } catch (e) { console.warn(e); }
    }
  });

  if (rolled) console.info('[포켓루틴] 날짜가 바뀌어 오늘 루틴을 새로 만들었습니다.');

  // 포획률 가중치 정확도를 위해 종 정보를 조금씩 미리 받아 둔다(백그라운드, 실패해도 무해)
  setTimeout(() => { api.warmSpeciesIndex(5).catch(() => {}); }, 9000);

  // 서비스 워커(오프라인 캐시)
  if ('serviceWorker' in navigator) {
    window.addEventListener('load', () => {
      navigator.serviceWorker.register('./sw.js').catch(() => {});
    });
  }

  // 진단용(개발자 도구 없이 확인할 때 사용)
  window.__pk = {
    get state() { return getState(); },
    api, game, store, render, setView, lock, sync, battle,
    errors: window.__pkErrors,
  };
}

if (document.readyState === 'loading') {
  document.addEventListener('DOMContentLoaded', start, { once: true });
} else {
  start();
}
