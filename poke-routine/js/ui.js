// ui.js — 메인 대시보드 렌더링과 사용자 조작
import { getState, refresh } from './context.js';
import * as game from './game.js';
import { spriteChain, pokemonInfo } from './api.js';
import {
  $sel, $all, esc, formatDateLong, formatDateShort, keyToDate, WEEKDAYS, dateKey,
  minutesLeft, humanLeft, generationOf, nowMinutes,
} from './util.js';
import { toast, openSheet, closeSheet, loadSprite, dexNoText, confirmSheet, bindSheetOnce, applyRarityBadge } from './ui-kit.js';
import { sfx } from './fx.js';
import { renderDex } from './dex.js';
import { renderSettings, openRoutineEditor } from './settings.js';
import { openShop } from './shop.js';
import * as history from './history.js';
import * as lock from './lock.js';
import * as battle from './battle.js';
import { renderBattle, bindBattle } from './battle-ui.js';

const uiState = {
  view: 'today',
  selectedDate: null,
  calMonth: null,
};

const EMOJI_SET = ['💧', '🧘', '🚿', '📖', '🧹', '💊', '🏃', '🦷', '🛏️', '🍎', '🧴', '📝', '🎧', '🌱', '☀️', '🧺', '⏰', '✏️', '📚'];

let lastTickMin = -1;
let lockWasUnlocked = false;
/* 체크 해제 확인 팝업이 떠 있는 동안 같은 항목을 또 누르지 않게 막는다 */
let uncheckPrompting = false;

const STAGE_LABEL = ['🥚 알', '🐣 부화', '✨ 2단계', '💫 3단계'];

/* ── 공통 ───────────────────────────────────────── */
function state() { return getState(); }

function ensureCalMonth() {
  if (!uiState.calMonth) {
    const d = keyToDate(state().meta.activeDate);
    uiState.calMonth = { y: d.getFullYear(), m: d.getMonth() };
  }
  return uiState.calMonth;
}

export function currentView() { return uiState.view; }

export function setView(name) {
  const valid = ['today', 'record', 'dex', 'settings', 'battle'];
  let v = valid.includes(name) ? name : 'today';
  const st0 = state();
  /* 배틀 기능이 꺼져 있으면 배틀 화면으로 가지 않는다 */
  if (v === 'battle' && st0 && st0.settings && st0.settings.battle && st0.settings.battle.enabled === false) v = 'today';
  uiState.view = v;
  document.body.dataset.view = v;
  $all('.tabbar .tab').forEach((b) => b.classList.toggle('active', b.dataset.tab === v));
  const backdrop = $sel('#viewBackdrop');
  if (backdrop) backdrop.hidden = (v === 'today' || v === 'record');
  if (v === 'dex') renderDex();
  if (v === 'settings') renderSettings();
  if (v === 'battle') renderBattle();
  if (v === 'today' || v === 'record' || v === 'battle') {
    try { window.scrollTo({ top: 0, behavior: 'smooth' }); } catch (e) { /* noop */ }
  }
}

/* ── 전체 렌더 ──────────────────────────────────── */
export function render() {
  const st = state();
  if (!st) return;
  if (!uiState.selectedDate) uiState.selectedDate = st.meta.activeDate;
  renderHeader();
  renderStage();
  renderCoins();
  renderToday();
  renderCalendar();
  renderDetail();
  lock.renderLockUI();
  if (uiState.view === 'dex') renderDex();
  if (uiState.view === 'settings') renderSettings();
  if (uiState.view === 'battle') renderBattle();
}

/* ── 코인 표시 ─────────────────────────────────── */
export function renderCoins() {
  const st = state();
  if (!st) return;
  const n = Math.max(0, Math.round(Number(st.coins) || 0));
  const short = n >= 10000 ? `${(n / 1000).toFixed(1)}k` : String(n);
  const el = $sel('#coinAmount');
  if (el) el.textContent = `🪙 ${short}`;
  const btn = $sel('#btnShop');
  if (btn) btn.setAttribute('aria-label', `상점과 가방 열기 — 보유 코인 ${n}`);
}

export function renderHeader() {
  const st = state();
  const dateEl = $sel('#headerDate');
  if (dateEl) {
    const narrow = window.matchMedia && window.matchMedia('(max-width: 767px)').matches;
    if (narrow) {
      const d = keyToDate(st.meta.activeDate);
      dateEl.textContent = `${d.getMonth() + 1}/${d.getDate()} (${WEEKDAYS[d.getDay()]})`;
    } else {
      dateEl.textContent = formatDateLong(st.meta.activeDate);
    }
  }
  const streakEl = $sel('#headerStreak');
  if (streakEl) {
    const n = game.streak(st);
    streakEl.textContent = `🔥 ${n}일 연속`;
    streakEl.style.opacity = n > 0 ? '1' : '.6';
  }
  /* 헤더 🎟 도전권 칩 · 배틀 진입 버튼/탭 (배틀 기능이 꺼져 있으면 숨김) */
  const battleOn = !(st.settings && st.settings.battle && st.settings.battle.enabled === false);
  const ticketEl = $sel('#headerTickets');
  if (ticketEl) {
    ticketEl.hidden = !battleOn;
    if (battleOn) {
      const ti = battle.ticketInfo(st);
      const nEl = $sel('#headerTicketsN');
      if (nEl) nEl.textContent = String(ti.remaining);
      ticketEl.classList.toggle('has-ticket', ti.remaining > 0);
      ticketEl.setAttribute('aria-label', `오늘 남은 배틀 도전권 ${ti.remaining}장 (최대 ${ti.cap}장)`);
      ticketEl.title = ti.mode === 'check'
        ? `오늘 체크 ${ti.checked}개 · 최대 ${ti.cap}장 · 남은 ${ti.remaining}장`
        : `오늘 목표 ${ti.goalAchieved ? '달성' : '미달성'} · 최대 ${ti.cap}장 · 남은 ${ti.remaining}장`;
    }
  }
  const bBtn = $sel('#btnBattle');
  if (bBtn) bBtn.hidden = !battleOn;
  const bTab = $sel('#tabBattle');
  if (bTab) bTab.hidden = !battleOn;
}

/* ── 스테이지 ───────────────────────────────────── */
export function renderStage() {
  const st = state();
  const key = st.meta.activeDate;
  const p = st.pokemon.current;
  const stats = game.dayStats(st, key);
  const xp = p ? game.liveXp(p, key, stats.xpEarned) : 0;
  const idx = game.stageIndexFor(xp);
  const v = p ? game.stageVisual(p) : { name: '알', spriteId: 0, chainNames: [], stageIndex: 0 };
  const visualIdx = p && p.speciesId ? idx : 0;
  const isEgg = visualIdx === 0;

  const wrap = $sel('#stageSpriteBtn');
  const img = $sel('#stageSprite');
  if (wrap) wrap.classList.toggle('is-egg', isEgg);
  if (img) {
    if (isEgg || !v.spriteId) {
      img.hidden = true;
      img.dataset.src = '';
    } else {
      loadSprite(img, spriteChain(v.spriteId, p.isShiny), v.name);
    }
  }

  const pill = $sel('#stagePill');
  if (pill) pill.textContent = STAGE_LABEL[visualIdx] || STAGE_LABEL[0];

  const shinyPill = $sel('#stageShiny');
  if (shinyPill) shinyPill.hidden = !(p && p.isShiny && !isEgg);

  const naturePill = $sel('#stageNature');
  if (naturePill) {
    naturePill.hidden = isEgg || !p;
    if (p) naturePill.textContent = p.nature || '—';
  }

  /* 등급 배지 — 부화한 뒤(단계 ≥ 1) 지금 화면에 보이는 모습의 종 기준 */
  const rarityPill = $sel('#stageRarity');
  if (rarityPill) applyRarityBadge(rarityPill, isEgg || !v.spriteId ? 0 : v.spriteId);

  const lv = $sel('#stageLv');
  if (lv) lv.textContent = isEgg ? 'Lv.—' : `Lv.${game.levelOf(xp)}`;

  const nameEl = $sel('#stageName');
  if (nameEl) nameEl.textContent = isEgg ? '알' : (v.name || '포켓몬');

  const subEl = $sel('#stageSub');
  if (subEl) {
    if (isEgg) {
      subEl.textContent = p && p.pending
        ? '알이 도착했어요 · 준비 중…'
        : (st.settings.growthMode === 'relaxed' ? '루틴을 채우면 부화해요' : '루틴을 30% 채우면 부화해요');
    } else {
      subEl.textContent = `${p.nature || ''} · ${generationOf(p.speciesId)}세대`;
    }
  }

  const lineEl = $sel('#stageLine');
  if (lineEl) {
    const names = v.chainNames || [];
    if (isEgg || names.length < 2) {
      lineEl.hidden = true;
    } else {
      const ci = Math.min(Math.max(visualIdx - 1, 0), names.length - 1);
      lineEl.hidden = false;
      lineEl.innerHTML = names.map((n, i) => (i === ci ? `<b>${esc(n)}</b>` : `<span>${esc(n)}</span>`)).join(' <i>→</i> ');
    }
  }

  const pct = Math.max(0, Math.min(100, (xp / game.GRADUATE_XP) * 100));
  const fill = $sel('#xpFill');
  if (fill) fill.style.width = `${pct.toFixed(1)}%`;
  const bar = $sel('#xpBar');
  if (bar) bar.setAttribute('aria-valuenow', String(Math.round(pct)));

  const xpText = $sel('#xpText');
  if (xpText) xpText.textContent = `${Math.round(xp)} / 100 XP`;

  const next = game.nextThresholdFor(xp);
  const xpNext = $sel('#xpNext');
  if (xpNext) xpNext.textContent = `${next.label}까지 ${Math.max(0, Math.ceil(next.at - xp))} XP`;

  const hint = $sel('#stageHint');
  if (hint) {
    const per = Math.round(stats.per);
    hint.textContent = stats.total
      ? `오늘 목표 ${stats.goal}개 · 체크 1개 ≈ ${per} XP (지각 70%)${stats.xpOver > 0 ? ` · 예산보다 +${Math.round(stats.xpOver)} XP 더 벌었어요` : ''}`
      : '오늘 체크리스트가 비어 있어요';
  }

  /* ⚔️ 배틀! 버튼 — 도감이 비면 안내로 바꾸고, 기능이 꺼지면 숨긴다 */
  const bp = $sel('#btnBattlePill');
  if (bp) {
    const battleOn = !(st.settings && st.settings.battle && st.settings.battle.enabled === false);
    bp.hidden = !battleOn;
    if (battleOn) {
      if (!st.pokemon.pokedex.length) {
        bp.disabled = true;
        bp.innerHTML = '🥚 알이 부화하면 배틀할 수 있어요';
        bp.classList.remove('is-ready');
        bp.setAttribute('aria-label', '알이 부화하면 배틀할 수 있어요');
      } else {
        bp.disabled = false;
        const ti = battle.ticketInfo(st);
        const tEl = $sel('#battlePillTickets');
        if (tEl) tEl.textContent = `🎟${ti.remaining}`;
        bp.classList.toggle('is-ready', ti.remaining > 0);
        bp.setAttribute('aria-label', `배틀 열기 — 오늘 남은 도전권 ${ti.remaining}장`);
      }
    }
  }
}

/* ── 오늘 체크리스트 ────────────────────────────── */
function itemRow(it) {
  const checked = it.status === 'done' || it.status === 'late';
  const deadline = it.deadline || '23:59';
  const left = minutesLeft(deadline);
  const pending = it.status === 'pending';
  const urgent = pending && left <= 30 && left >= 0;
  const overdue = pending && left < 0;
  const cls = [
    'item',
    it.status === 'done' ? 'is-done' : '',
    it.status === 'late' ? 'is-late' : '',
    it.status === 'missed' ? 'is-missed' : '',
    (urgent || overdue) ? 'is-urgent' : '',
  ].filter(Boolean).join(' ');

  const metas = [];
  /* 어려운 항목의 2배 XP — 아이가 보상을 바로 알 수 있게 항상 맨 앞에 붙인다 */
  if (it.doubleXp) metas.push('<span class="badge double">⭐ 2배 XP</span>');
  if (it.status === 'done') {
    metas.push(`<span class="dt">${esc(it.completedAt || '')} 완료</span>`);
    if (it.isAdHoc) metas.push('<span class="badge ad">오늘만</span>');
  } else if (it.status === 'late') {
    metas.push(`<span class="dt">${esc(it.completedAt || '')} 완료</span>`);
    metas.push('<span class="badge late">지각</span>');
    if (it.isAdHoc) metas.push('<span class="badge ad">오늘만</span>');
  } else if (it.status === 'missed') {
    metas.push('<span class="badge missed">미완료</span>');
    metas.push(`<span class="dt">마감 ${deadline}</span>`);
  } else {
    metas.push(`<span class="dt">마감 ${deadline}</span>`);
    if (urgent) {
      metas.push('<span class="badge urgent">임박</span>');
      metas.push(`<span class="dt">${Math.max(0, left)}분 남음</span>`);
    } else if (overdue) {
      metas.push('<span class="badge urgent">마감 지남</span>');
      metas.push(`<span class="dt">${humanLeft(-left)} 지남</span>`);
    } else if (left < 360) {
      metas.push(`<span>· ${humanLeft(left)} 남음</span>`);
    }
    if (it.isAdHoc) metas.push('<span class="badge ad">오늘만</span>');
    if (it.carryOver) metas.push('<span class="badge ad">이월</span>');
  }

  const xp = pending || it.status === 'missed' ? it.xpMax : it.xpEarned;
  return `<li class="${cls}" data-id="${it.id}">
    <button type="button" class="check ${checked ? (it.status === 'late' ? 'late' : 'checked') : ''}" data-check="${it.id}" aria-pressed="${checked}" aria-label="${esc(it.title)} ${checked ? '완료 취소' : '완료'}">✓</button>
    <div class="item-main">
      <div class="item-title"><span class="emoji" aria-hidden="true">${esc(it.emoji || '✅')}</span><span class="txt">${esc(it.title)}</span></div>
      <div class="item-meta">${metas.join('')}</div>
    </div>
    <div class="item-xp">+${Math.round(xp)}<span class="unit"> XP</span></div>
    <button type="button" class="more" data-more="${it.id}" aria-label="항목 메뉴">⋯</button>
  </li>`;
}

export function renderToday() {
  const st = state();
  const key = st.meta.activeDate;
  const log = st.dailyLogs[key];
  const stats = game.dayStats(st, key);
  const list = $sel('#checklist');
  const empty = $sel('#checklistEmpty');
  const sub = $sel('#todaySub');
  const bar = $sel('#todayProgress');

  if (sub) {
    /* 상한이 없어 하루 XP가 예산을 넘을 수 있으므로 실제 적립 XP를 그대로 보여 준다 */
    sub.textContent = stats.total
      ? `${stats.done + stats.late} / ${stats.total} 완료 · ${Math.round(stats.ratio * 100)}%${stats.xpEarned > 0 ? ` · +${Math.round(stats.xpEarned)} XP` : ''}`
      : '오늘 할 일이 없어요';
  }
  if (bar) bar.style.width = `${Math.round(stats.ratio * 100)}%`;
  if (!list) return;

  if (!log || !log.items.length) {
    list.innerHTML = '';
    if (empty) empty.hidden = false;
    return;
  }
  if (empty) empty.hidden = true;
  list.innerHTML = log.items.map(itemRow).join('');
  lastTickMin = nowMinutes();
}

/* ── 월별 달력 ──────────────────────────────────── */
export function renderCalendar() {
  const st = state();
  const { y, m } = ensureCalMonth();
  const title = $sel('#calTitle');
  if (title) title.textContent = `${y}년 ${m + 1}월`;

  const first = new Date(y, m, 1);
  const startDow = first.getDay();
  const daysInMonth = new Date(y, m + 1, 0).getDate();
  const today = st.meta.activeDate;
  const grid = $sel('#calGrid');
  if (!grid) return;

  let html = '';
  for (let i = 0; i < startDow; i += 1) html += '<div class="cal-cell blank" aria-hidden="true"></div>';

  let dataDays = 0;
  let ratioSum = 0;
  let stars = 0;

  for (let d = 1; d <= daysInMonth; d += 1) {
    const key = `${y}-${String(m + 1).padStart(2, '0')}-${String(d).padStart(2, '0')}`;
    const log = st.dailyLogs[key];
    const s = game.summarize(st, log);
    const has = !!log && log.items.length > 0;
    if (has) { dataDays += 1; ratioSum += s.ratio; }
    if (s.achieved) stars += 1;

    let cls = 'cal-cell';
    if (!has) cls += ' no-data';
    else if (s.ratio >= 0.999) cls += ' r3';
    else if (s.ratio >= 0.5) cls += ' r2';
    else if (s.ratio > 0) cls += ' r1';
    else cls += ' no-data';
    if (key > today) cls += ' is-future';
    if (key === today) cls += ' is-today';
    if (key === uiState.selectedDate) cls += ' is-selected';

    const label = has
      ? `${formatDateShort(key)} ${Math.round(s.ratio * 100)}%${s.achieved ? ' 달성' : ''}`
      : `${formatDateShort(key)} 기록 없음`;
    html += `<button type="button" class="${cls}" data-date="${key}" aria-label="${label}" title="${label}">
      <span class="daynum">${d}</span>
      ${s.achieved ? '<span class="star" aria-hidden="true">⭐</span>' : ''}
    </button>`;
  }

  grid.innerHTML = html;

  const stat = $sel('#calStat');
  if (stat) {
    if (!dataDays) stat.textContent = '이번 달 기록이 없어요';
    else {
      const avg = Math.round((ratioSum / dataDays) * 100);
      stat.textContent = `이번 달 평균 달성률 ${avg}% · ⭐ ${stars}일`;
    }
  }
}

function shiftMonth(delta) {
  const { y, m } = ensureCalMonth();
  const d = new Date(y, m + delta, 1);
  uiState.calMonth = { y: d.getFullYear(), m: d.getMonth() };
  renderCalendar();
}

/* ── 날짜 상세 ──────────────────────────────────── */
function lockNoticeHTML() {
  return `<div class="lock-notice">
    <span class="lock-notice-title">🔒 부모님 잠금 해제 시 소급 수정 가능</span>
    <p class="hint">과거 기록은 부모님만 고칠 수 있어요. 아이는 오늘 체크리스트를 자유롭게 체크할 수 있습니다.</p>
    <button type="button" class="btn primary" data-unlock="1">🔓 부모님 잠금 해제</button>
  </div>`;
}

function retroBarHTML(log) {
  const edited = log && log.editedAt ? '<span class="badge ad">소급 수정됨</span>' : '';
  return `<div class="retro-bar">
    <div class="retro-head"><span class="retro-title">🛠 과거 기록 소급 적용</span>${edited}</div>
    <p class="hint">각 항목을 ⬜ 미완료 · ✅ 완료 · ⏰ 지각으로 바꾸면 달성률·연속 달성일·XP가 바로 다시 계산돼요. 늘어난 XP는 지금 키우는 포켓몬에게 들어갑니다.</p>
    <div class="btn-row">
      <button type="button" class="btn small" data-retro="all">✅ 전체 완료</button>
      <button type="button" class="btn small" data-retro="clear">⬜ 전체 미완료</button>
    </div>
  </div>`;
}

function retroEmptyHTML() {
  return `<p class="empty">이 날은 기록이 없어요.</p>
  <div class="retro-bar">
    <div class="retro-head"><span class="retro-title">🛠 과거 기록 소급 적용</span></div>
    <p class="hint">여행·아픈 날처럼 체크를 못 한 날을 채울 수 있어요. 그 요일의 고정 루틴으로 기록을 만듭니다.</p>
    <div class="btn-row"><button type="button" class="btn primary" data-retro-fill="1">✅ 이 날 전체 완료로 채우기</button></div>
  </div>`;
}

function detailRow(it, editable) {
  const icon = it.status === 'done' ? '✅' : it.status === 'late' ? '⏰' : it.status === 'missed' ? '❌' : '⬜';
  const cls = it.status === 'done' ? 'done' : it.status === 'late' ? 'late' : it.status === 'missed' ? 'missed' : '';
  const time = it.retro && (it.status === 'done' || it.status === 'late')
    ? '소급 입력'
    : it.completedAt ? `${it.completedAt} 완료` : (it.status === 'missed' ? '미완료' : `마감 ${it.deadline || '23:59'}`);
  const title = `<span class="tt">${esc(it.emoji || '')} ${esc(it.title)}</span>`;
  if (!editable) {
    return `<div class="d-row ${cls}"><span class="st" aria-hidden="true">${icon}</span>${title}<span class="tm">${time}</span></div>`;
  }
  const isPending = it.status === 'pending' || it.status === 'missed';
  return `<div class="d-row retro-row ${cls}" data-rid="${it.id}">
    <span class="st" aria-hidden="true">${icon}</span>${title}<span class="tm">${time}</span>
    <div class="retro-seg" role="group" aria-label="${esc(it.title)} 상태 바꾸기">
      <button type="button" data-set="pending" aria-pressed="${isPending ? 'true' : 'false'}" aria-label="미완료">⬜</button>
      <button type="button" data-set="done" aria-pressed="${it.status === 'done' ? 'true' : 'false'}" aria-label="기한 내 완료">✅</button>
      <button type="button" data-set="late" aria-pressed="${it.status === 'late' ? 'true' : 'false'}" aria-label="지각 완료">⏰</button>
    </div>
  </div>`;
}

export function renderDetail() {
  const st = state();
  const key = uiState.selectedDate || st.meta.activeDate;
  const log = st.dailyLogs[key];
  const titleEl = $sel('#detailTitle');
  const subEl = $sel('#detailSub');
  const body = $sel('#detailBody');
  if (!body) return;

  const isPast = key < st.meta.activeDate;
  const editable = isPast && lock.isUnlocked();

  if (titleEl) titleEl.textContent = formatDateShort(key);

  if (!log || !log.items.length) {
    if (subEl) subEl.textContent = '';
    body.innerHTML = isPast ? (editable ? retroEmptyHTML() : `<p class="empty">이 날은 기록이 없어요.</p>${lockNoticeHTML()}`) : '<p class="empty">이 날은 기록이 없어요.</p>';
    return;
  }

  const s = game.summarize(st, log);
  if (subEl) subEl.textContent = `${s.done} / ${s.total} 완료`;
  const xp = Math.round(s.xp);
  const summary = `<div class="summary-line"><span>${s.done} / ${s.total} 완료 · ${Math.round(s.ratio * 100)}%</span><span>${s.achieved ? '⭐ ' : ''}+${xp} XP</span></div>`;
  const rows = log.items.map((it) => detailRow(it, editable)).join('');
  const retro = isPast ? (editable ? retroBarHTML(log) : lockNoticeHTML()) : '';
  body.innerHTML = summary + retro + rows;
}

/* ── 말풍선 ─────────────────────────────────────── */
function bubbleMessage() {
  const st = state();
  const stats = game.dayStats(st, st.meta.activeDate);
  const p = st.pokemon.current;
  const xp = p ? game.liveXp(p, st.meta.activeDate, stats.xpEarned) : 0;
  const idx = game.stageIndexFor(xp);
  if (idx === 0) {
    const toHatch = Math.max(0, 30 - xp);
    if (stats.total === 0) return '오늘 할 일을 추가하면 알이 자라요!';
    return toHatch > 0 ? `부화까지 ${Math.ceil(toHatch)} XP 남았어요!` : '곧 알이 깨어나요...';
  }
  const pending = (stats.log ? stats.log.items : []).filter((i) => i.status === 'pending');
  if (pending.length) {
    const urgent = pending
      .map((i) => ({ i, left: minutesLeft(i.deadline || '23:59') }))
      .sort((a, b) => a.left - b.left)[0];
    if (urgent.left >= 0 && urgent.left <= 120) {
      return `${urgent.i.title} 마감까지 ${Math.max(0, urgent.left)}분 남았어요!`;
    }
  }
  const remain = Math.max(0, stats.goal - stats.done - stats.late);
  if (remain > 0) return `오늘 목표까지 딱 ${remain}개!`;
  if (stats.goalAchieved) return '오늘 목표 완료! 최고예요 ✨';
  return '오늘도 화이팅!';
}

function showBubble() {
  const b = $sel('#stageBubble');
  if (!b) return;
  b.textContent = bubbleMessage();
  b.hidden = false;
  b.classList.remove('show');
  void b.offsetWidth;
  b.classList.add('show');
  clearTimeout(showBubble.timer);
  showBubble.timer = setTimeout(() => {
    b.classList.remove('show');
    setTimeout(() => { b.hidden = true; }, 220);
  }, 2600);
}

/* ── 할 일 추가 시트 ────────────────────────────── */
export async function openAddItem() {
  if (!(await lock.requireParent('오늘 할 일을 추가하려면 부모님 비밀번호가 필요해요.'))) return;
  const wrap = document.createElement('div');
  wrap.className = 'form-row';
  let picked = '📌';
  wrap.innerHTML = `
    <div class="form-row">
      <label for="addTitle">할 일</label>
      <input class="input" id="addTitle" type="text" maxlength="60" placeholder="예) 스쿼트 20개" autocomplete="off">
    </div>
    <div class="form-row">
      <span class="form-label">아이콘</span>
      <div class="emoji-pick" id="addEmoji"></div>
    </div>
    <div class="form-row">
      <label for="addDeadline">마감 시각 (비우면 23:59)</label>
      <input class="input" id="addDeadline" type="time" step="60">
      <div class="preset-row" id="addPresets">
        <button type="button" data-t="08:00">08:00</button>
        <button type="button" data-t="12:00">12:00</button>
        <button type="button" data-t="18:00">18:00</button>
        <button type="button" data-t="21:00">21:00</button>
        <button type="button" data-t="23:59">23:59</button>
        <button type="button" data-t="clear">지우기</button>
      </div>
    </div>
    <label class="checkbox-row"><input type="checkbox" id="addDouble"> ⭐ 2배 XP <small class="hint">— 어려운 일이면 체크 한 번에 두 배를 줘요</small></label>
    <label class="checkbox-row"><input type="checkbox" id="addCarry"> 못 하면 내일로 넘기기</label>
  `;
  const dlInput = wrap.querySelector('#addDeadline');
  wrap.querySelector('#addPresets').addEventListener('click', (ev) => {
    const b = ev.target.closest('button[data-t]');
    if (!b) return;
    dlInput.value = b.dataset.t === 'clear' ? '' : b.dataset.t;
  });
  const emojiHost = wrap.querySelector('#addEmoji');
  for (const em of ['📌', ...EMOJI_SET]) {
    const b = document.createElement('button');
    b.type = 'button';
    b.textContent = em;
    b.setAttribute('aria-pressed', em === picked ? 'true' : 'false');
    b.addEventListener('click', () => {
      picked = em;
      Array.from(emojiHost.children).forEach((c) => c.setAttribute('aria-pressed', c === b ? 'true' : 'false'));
    });
    emojiHost.appendChild(b);
  }

  openSheet({
    title: '오늘만 할 일 추가',
    subtitle: '오늘 체크리스트에만 들어가요. 내일로 넘기려면 아래를 체크하세요.',
    content: wrap,
    actions: [
      { label: '취소', kind: 'ghost' },
      {
        label: '추가',
        kind: 'primary',
        keepOpen: true,
        onClick: () => {
          const title = wrap.querySelector('#addTitle').value.trim();
          if (!title) {
            toast('할 일 이름을 입력해 주세요.', { kind: 'warn' });
            wrap.querySelector('#addTitle').focus();
            return false;
          }
          const deadlineVal = wrap.querySelector('#addDeadline').value;
          const doubleXp = wrap.querySelector('#addDouble').checked;
          game.addAdHoc(state(), {
            title,
            emoji: picked,
            deadline: deadlineVal || null,
            carryOver: wrap.querySelector('#addCarry').checked,
            doubleXp,
          });
          closeSheet();
          refresh();
          toast(doubleXp ? `“${title}” 추가했어요 (⭐ 2배 XP)` : `“${title}” 추가했어요`, { kind: 'ok' });
          return true;
        },
      },
    ],
  });
}

/* ── 기록 보기 ────────────────────────────────────── */
/** 코인·XP 증감 칩 — '+20 XP'(파랑) / '+20 🪙'(금색), 줄었으면 −와 회색 계열 */
function histDelta(html, cls, value) {
  if (!html) return '';
  return `<span class="hist-delta ${cls} ${Number(value) > 0 ? 'up' : 'down'}">${esc(html)}</span>`;
}

function histRow(e) {
  const noQty = e.kind === 'pokemon' || e.kind === 'battle' || e.kind === 'coin_xp';
  const qty = noQty ? '' : (e.qty > 1 ? ` <b class="hist-qty">×${e.qty}</b>` : '');
  const badge = e.kind === 'pokemon' && e.isNew ? ' <span class="hist-new">새 등록</span>' : '';
  const note = history.entryNote(e);
  const deltas = histDelta(history.xpText(e.xp), 'is-xp', e.xp) + histDelta(history.coinText(e.coins), 'is-coin', e.coins);
  return `<li class="hist-row kind-${e.kind}">
    <span class="hist-time">${esc(e.time)}</span>
    <span class="hist-ico" aria-hidden="true">${esc(e.emoji)}</span>
    <span class="hist-main">
      <span class="hist-name">${esc(e.name)}${qty}${badge}</span>
      ${note || deltas ? `<span class="hist-detail">${note ? `<span class="hist-note">${esc(note)}</span>` : ''}${deltas}</span>` : ''}
    </span>
    <span class="hist-kind">${esc(history.KIND_TEXT[e.kind] || '기록')}</span>
  </li>`;
}

/** 기록 보기 시트 — 오늘·어제·그제… 날짜별로 최근 7일 기록을 보여 준다(부모님 잠금 없이).
 *  위의 필터 칩(전체 · 코인·XP · 포켓몬 · 아이템 · 배틀)으로 보고 싶은 이력만 모아 볼 수 있다. */
export function openHistory() {
  const st = state();
  if (!st) return;
  const today = (st.meta && st.meta.activeDate) || dateKey();
  const all = history.recentHistory(st, history.HISTORY_KEEP_DAYS);
  let filter = 'all';

  const wrap = document.createElement('div');
  wrap.className = 'hist-wrap';
  const chips = document.createElement('div');
  chips.className = 'hist-filters';
  chips.setAttribute('role', 'group');
  chips.setAttribute('aria-label', '기록 종류');
  const days = document.createElement('div');
  days.className = 'hist-days';

  const draw = () => {
    chips.innerHTML = '';
    for (const f of history.HISTORY_FILTERS) {
      const n = history.filterHistory(all, f.id).length;
      const b = document.createElement('button');
      b.type = 'button';
      b.className = `hist-chip${f.id === filter ? ' is-on' : ''}`;
      b.dataset.histFilter = f.id;
      b.setAttribute('aria-pressed', f.id === filter ? 'true' : 'false');
      b.textContent = n ? `${f.label} ${n}` : f.label;
      b.addEventListener('click', () => { filter = f.id; draw(); });
      chips.appendChild(b);
    }
    const groups = history.groupByDate(history.filterHistory(all, filter), today);
    days.innerHTML = groups.length
      ? groups.map((g) => `<section class="hist-day">
        <h3 class="hist-day-head">
          <span class="hist-day-label">${esc(g.label)}${g.date === today ? '' : ` <span class="hist-date">${esc(g.date.slice(5).replace('-', '/'))}</span>`}</span>
          <span class="hist-day-count">${g.entries.length}건</span>
        </h3>
        <ul class="hist-list">${g.entries.map(histRow).join('')}</ul>
      </section>`).join('')
        + `<p class="hint hist-foot">최근 ${history.HISTORY_KEEP_DAYS}일 기록을 보여 줘요. 그보다 오래된 기록은 자동으로 정리돼요.</p>`
      : all.length
        ? `<p class="empty">이 종류의 기록은 없어요.<br><span class="muted">다른 칩을 눌러 다른 기록을 봐 주세요.</span></p>`
        : `<p class="empty">아직 기록이 없어요.<br><span class="muted">루틴을 체크하거나 상점에서 아이템을 사면 여기에 쌓여요.</span></p>`;
  };

  wrap.appendChild(chips);
  wrap.appendChild(days);
  draw();

  openSheet({
    title: '📜 기록 보기',
    subtitle: '코인·경험치 변동, 아이템 획득 · 사용 · 되팔기, 포켓몬 획득, 배틀을 날짜별로 모았어요.',
    content: wrap,
    actions: [{ label: '닫기', kind: 'ghost' }],
  });
}

/* ── 항목 메뉴 ──────────────────────────────────── */
export async function openItemMenu(itemId) {
  if (!(await lock.requireParent('항목을 수정하거나 삭제하려면 부모님 비밀번호가 필요해요.'))) return;
  const st = state();
  const log = st.dailyLogs[st.meta.activeDate];
  const it = log && log.items.find((i) => i.id === itemId);
  if (!it) return;

  const box = document.createElement('div');
  box.className = 'sheet-body';
  const mk = (label, onClick) => {
    const b = document.createElement('button');
    b.type = 'button';
    b.className = 'btn';
    b.style.justifyContent = 'flex-start';
    b.textContent = label;
    b.addEventListener('click', onClick);
    box.appendChild(b);
  };

  if (it.routineId) {
    mk('✏️ 고정 루틴 수정', () => {
      closeSheet();
      openRoutineEditor(it.routineId);
    });
  }
  mk('🗑 오늘 목록에서 삭제', async () => {
    closeSheet();
    const ok = await confirmSheet({
      title: '이 항목을 삭제할까요?',
      message: `“${esc(it.title)}” 항목이 오늘 목록에서 빠집니다. 고정 루틴은 그대로 남아요.`,
      confirmText: '삭제',
      danger: true,
    });
    if (!ok) return;
    game.removeItem(st, itemId);
    refresh();
    toast('삭제했어요', { kind: 'ok' });
  });

  openSheet({
    title: it.title,
    subtitle: `${it.deadline ? `마감 ${it.deadline}` : '마감 23:59'} · ${it.routineId ? '고정 루틴' : '오늘만 할 일'}`,
    content: box,
    actions: [{ label: '닫기', kind: 'ghost' }],
  });
}

/* ── 부모님 잠금 메뉴 ───────────────────────────── */
export async function onParentLockClick() {
  if (!lock.isUnlocked()) {
    await lock.promptUnlock('루틴 설정·과거 기록 소급·동기화는 부모님만 바꿀 수 있어요.');
    return;
  }
  const box = document.createElement('div');
  box.className = 'sheet-body';
  const mk = (label, cls, fn) => {
    const b = document.createElement('button');
    b.type = 'button';
    b.className = `btn ${cls}`;
    b.style.width = '100%';
    b.textContent = label;
    b.addEventListener('click', fn);
    box.appendChild(b);
  };
  mk('🔒 지금 잠그기', '', () => { closeSheet(); lock.lockNow(); });
  mk('⏱ 10분 더 열어 두기', '', () => { lock.touch(); closeSheet(); toast('부모님 모드를 10분 더 유지해요', { kind: 'ok' }); });
  mk('🔑 비밀번호 변경', '', () => { closeSheet(); lock.openPinChange(); });
  mk('🛠 과거 기록 소급 적용', '', () => {
    closeSheet();
    const st = state();
    if (uiState.selectedDate && uiState.selectedDate >= st.meta.activeDate) uiState.selectedDate = st.meta.activeDate;
    toast('달력에서 고칠 과거 날짜를 눌러 주세요', { kind: 'info', ms: 3200 });
    setView('record');
  });
  openSheet({
    title: '🔓 부모님 모드',
    subtitle: `지금부터 ${lock.remainingText() || '10분'} 동안 부모님 메뉴가 열려 있어요. 끝나면 자동으로 다시 잠깁니다.`,
    content: box,
    actions: [{ label: '닫기', kind: 'ghost' }],
  });
}

async function onDetailBodyClick(e) {
  const unlockBtn = e.target.closest('[data-unlock]');
  if (unlockBtn) {
    await lock.promptUnlock('과거 기록을 고치려면 부모님 비밀번호가 필요해요.');
    return;
  }
  const fillBtn = e.target.closest('[data-retro-fill]');
  const allBtn = e.target.closest('[data-retro]');
  const setBtn = e.target.closest('[data-set]');
  if (!fillBtn && !allBtn && !setBtn) return;
  if (!(await lock.requireParent('과거 기록은 부모님만 고칠 수 있어요.'))) return;

  const st = state();
  const key = uiState.selectedDate || st.meta.activeDate;
  if (!(key < st.meta.activeDate)) return;

  const log = st.dailyLogs[key];
  const items = log ? log.items : [];
  const isChecked = (it) => it.status === 'done' || it.status === 'late';
  let retroName = '과거 기록 소급';
  let retroEmoji = '🛠';

  if (fillBtn) { game.setRetroAll(st, key, true); retroName = '과거 기록 전체 완료'; retroEmoji = '✅'; }
  else if (allBtn) {
    const complete = allBtn.dataset.retro === 'all';
    /* 전체 미완료로 되돌리기도 해제이므로 확인을 거친다 */
    if (!complete) {
      const checkedCount = items.filter(isChecked).length;
      if (!checkedCount) { toast('이미 모두 미완료예요', { kind: 'info' }); return; }
      const ok = await confirmUncheck(
        `이 날 완료 기록 ${checkedCount}개를 모두 미완료로 되돌릴까요?<br>달성률과 연속 달성일이 다시 계산돼요.`,
      );
      if (!ok) return;
    }
    game.setRetroAll(st, key, complete);
    retroName = complete ? '과거 기록 전체 완료' : '과거 기록 전체 해제';
    retroEmoji = complete ? '✅' : '⬜';
  } else {
    const row = setBtn.closest('[data-rid]');
    const target = row ? items.find((i) => i.id === row.dataset.rid) : null;
    if (row && target) {
      /* 완료 → 미완료로 되돌릴 때만 확인한다(미완료 → 완료는 한 번에) */
      if (setBtn.dataset.set === 'pending' && isChecked(target)) {
        const ok = await confirmUncheck(
          `‘${esc(target.title)}’ 완료를 취소할까요?<br>달성률과 연속 달성일이 다시 계산돼요.`,
        );
        if (!ok) return;
      }
      game.setRetroStatus(st, key, row.dataset.rid, setBtn.dataset.set);
      retroName = target.title;
      retroEmoji = target.emoji || '🛠';
    }
  }
  game.refreshRetroLog(st, key);

  const afterLog = st.dailyLogs[key];
  const after = afterLog ? game.summarize(st, afterLog).xp : 0;
  const granted = game.creditRetroXp(st, key, after, { name: retroName, emoji: retroEmoji, note: `과거 기록 소급 · ${formatDateShort(key)}` });

  refresh();
  if (granted > 0) toast(`소급 반영 · +${granted} XP를 지금 포켓몬에게 줬어요`, { kind: 'ok', ms: 3200 });
  else toast('과거 기록을 고쳤어요', { kind: 'ok' });
}

/* ── 이벤트 연결 ────────────────────────────────── */
/** 완료된 항목을 해제할 때 앱 안 확인 팝업을 띄운다. 체크는 팝업 없이 한 번에 된다. */
async function confirmUncheck(messageHTML) {
  if (uncheckPrompting) return false;
  uncheckPrompting = true;
  try {
    return await confirmSheet({
      title: '완료 취소',
      message: messageHTML,
      cancelText: '취소',
      confirmText: '해제',
      danger: true,
    });
  } finally {
    uncheckPrompting = false;
  }
}

async function onChecklistClick(e) {
  const moreBtn = e.target.closest('[data-more]');
  if (moreBtn) {
    e.stopPropagation();
    openItemMenu(moreBtn.dataset.more);
    return;
  }
  const row = e.target.closest('[data-id]');
  if (!row) return;
  const st = state();
  const log = st.dailyLogs[st.meta.activeDate];
  const target = log ? log.items.find((i) => i.id === row.dataset.id) : null;
  if (!target) return;
  /* 이미 완료(또는 지각 완료)된 항목은 확인을 거친 뒤에만 해제한다 */
  if (target.status === 'done' || target.status === 'late') {
    const ok = await confirmUncheck(
      `‘${esc(target.title)}’ 완료를 취소할까요?<br>해제하면 오늘 얻은 XP도 함께 줄어들어요.`,
    );
    if (!ok) return;
  }
  const it = game.toggleItem(st, row.dataset.id);
  if (!it) return;
  sfx[it.status === 'pending' ? 'uncheck' : 'check'](st.settings.soundEnabled);
  refresh();
}

function onStageTap() {
  const wrap = $sel('#stageSpriteBtn');
  if (wrap) {
    wrap.classList.remove('jump');
    void wrap.offsetWidth;
    wrap.classList.add('jump');
  }
  showBubble();
}

export function bindUI() {
  bindSheetOnce();

  const dexBtn = $sel('#btnDex');
  if (dexBtn) dexBtn.addEventListener('click', () => setView('dex'));
  const setBtn = $sel('#btnSettings');
  if (setBtn) setBtn.addEventListener('click', () => setView('settings'));
  $all('[data-close-view]').forEach((b) => b.addEventListener('click', () => setView('today')));
  const backdrop = $sel('#viewBackdrop');
  if (backdrop) backdrop.addEventListener('click', () => setView('today'));
  $all('.tabbar .tab').forEach((b) => b.addEventListener('click', () => {
    if (b.dataset.tab === 'battle') {
      const st = state();
      if (st && st.settings && st.settings.battle && st.settings.battle.enabled === false) return;
      if (st && !(st.pokemon.pokedex && st.pokemon.pokedex.length)) { toast('알이 부화하면 배틀할 수 있어요', { kind: 'info', ms: 2600 }); return; }
    }
    setView(b.dataset.tab);
  }));

  const addBtn = $sel('#btnAddToday');
  if (addBtn) addBtn.addEventListener('click', openAddItem);

  const list = $sel('#checklist');
  if (list) list.addEventListener('click', onChecklistClick);

  const spriteBtn = $sel('#stageSpriteBtn');
  if (spriteBtn) spriteBtn.addEventListener('click', onStageTap);

  const shopBtn = $sel('#btnShop');
  if (shopBtn) shopBtn.addEventListener('click', () => openShop('shop'));

  const battleBtn = $sel('#btnBattle');
  if (battleBtn) battleBtn.addEventListener('click', () => setView('battle'));
  const battlePill = $sel('#btnBattlePill');
  if (battlePill) battlePill.addEventListener('click', () => { if (!battlePill.disabled) setView('battle'); });
  bindBattle({ setView });

  const histBtn = $sel('#btnHistory');
  if (histBtn) histBtn.addEventListener('click', openHistory);
  const histPill = $sel('#btnHistoryPill');
  if (histPill) histPill.addEventListener('click', openHistory);

  const lockBtn = $sel('#btnParentLock');
  if (lockBtn) lockBtn.addEventListener('click', onParentLockClick);

  const detailBody = $sel('#detailBody');
  if (detailBody) detailBody.addEventListener('click', onDetailBodyClick);

  const prev = $sel('#calPrev');
  if (prev) prev.addEventListener('click', () => shiftMonth(-1));
  const next = $sel('#calNext');
  if (next) next.addEventListener('click', () => shiftMonth(1));

  const grid = $sel('#calGrid');
  if (grid) {
    grid.addEventListener('click', (e) => {
      const b = e.target.closest('[data-date]');
      if (!b) return;
      uiState.selectedDate = b.dataset.date;
      renderCalendar();
      renderDetail();
    });
  }

  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && uiState.view !== 'today') setView('today');
  });

  window.addEventListener('resize', () => {
    renderHeader();
  });
}

/* 주기적 갱신(카운트다운) — 분이 바뀔 때만 다시 그린다 */
export function tick() {
  const st = state();
  if (!st) return;
  lock.renderLockUI();
  if (lockWasUnlocked && !lock.isUnlocked()) {
    lockWasUnlocked = false;
    render();
    if (!lock.manualLockRecently()) toast('부모님 모드가 10분 지나 다시 잠겼어요', { kind: 'info', ms: 3000 });
    return;
  }
  lockWasUnlocked = lock.isUnlocked();
  const m = nowMinutes();
  if (m === lastTickMin) return;
  lastTickMin = m;
  renderToday();
}

export { uiState };
