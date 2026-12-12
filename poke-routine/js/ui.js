// ui.js — 메인 대시보드 렌더링과 사용자 조작
import { getState, refresh } from './context.js';
import * as game from './game.js';
import { spriteChain, pokemonInfo } from './api.js';
import {
  $sel, $all, esc, formatDateLong, formatDateShort, keyToDate,
  minutesLeft, humanLeft, generationOf, nowMinutes,
} from './util.js';
import { toast, openSheet, closeSheet, loadSprite, dexNoText, confirmSheet, bindSheetOnce } from './ui-kit.js';
import { sfx } from './fx.js';
import { renderDex } from './dex.js';
import { renderSettings, openRoutineEditor } from './settings.js';

const uiState = {
  view: 'today',
  selectedDate: null,
  calMonth: null,
};

const EMOJI_SET = ['💧', '🧘', '🚿', '📖', '🧹', '💊', '🏃', '🦷', '🛏️', '🍎', '🧴', '📝', '🎧', '🌱', '☀️', '🧺'];

let lastTickMin = -1;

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
  const valid = ['today', 'record', 'dex', 'settings'];
  const v = valid.includes(name) ? name : 'today';
  uiState.view = v;
  document.body.dataset.view = v;
  $all('.tabbar .tab').forEach((b) => b.classList.toggle('active', b.dataset.tab === v));
  const backdrop = $sel('#viewBackdrop');
  if (backdrop) backdrop.hidden = (v === 'today' || v === 'record');
  if (v === 'dex') renderDex();
  if (v === 'settings') renderSettings();
  if (v === 'today' || v === 'record') {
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
  renderToday();
  renderCalendar();
  renderDetail();
  if (uiState.view === 'dex') renderDex();
  if (uiState.view === 'settings') renderSettings();
}

export function renderHeader() {
  const st = state();
  const dateEl = $sel('#headerDate');
  if (dateEl) dateEl.textContent = formatDateLong(st.meta.activeDate);
  const streakEl = $sel('#headerStreak');
  if (streakEl) {
    const n = game.streak(st);
    streakEl.textContent = `🔥 ${n}일 연속`;
    streakEl.style.opacity = n > 0 ? '1' : '.6';
  }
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
      ? `오늘 목표 ${stats.goal}개 · 체크 1개 ≈ ${per} XP (지각 70%)`
      : '오늘 체크리스트가 비어 있어요';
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
    sub.textContent = stats.total
      ? `${stats.done + stats.late} / ${stats.total} 완료 · ${Math.round(stats.ratio * 100)}%`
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
export function renderDetail() {
  const st = state();
  const key = uiState.selectedDate || st.meta.activeDate;
  const log = st.dailyLogs[key];
  const titleEl = $sel('#detailTitle');
  const subEl = $sel('#detailSub');
  const body = $sel('#detailBody');
  if (!body) return;

  if (titleEl) titleEl.textContent = formatDateShort(key);

  if (!log || !log.items.length) {
    if (subEl) subEl.textContent = '';
    body.innerHTML = `<p class="empty">이 날은 기록이 없어요.</p>`;
    return;
  }

  const s = game.summarize(st, log);
  if (subEl) subEl.textContent = `${s.done} / ${s.total} 완료`;
  const xp = Math.round(s.xp);
  const summary = `<div class="summary-line"><span>${s.done} / ${s.total} 완료 · ${Math.round(s.ratio * 100)}%</span><span>${s.achieved ? '⭐ 목표 달성' : `+${xp} XP`}</span></div>`;

  const rows = log.items.map((it) => {
    const icon = it.status === 'done' ? '✅' : it.status === 'late' ? '⏰' : it.status === 'missed' ? '❌' : '⬜';
    const cls = it.status === 'done' ? 'done' : it.status === 'late' ? 'late' : it.status === 'missed' ? 'missed' : '';
    const time = it.completedAt ? `${it.completedAt} 완료` : (it.status === 'missed' ? '미완료' : `마감 ${it.deadline || '23:59'}`);
    return `<div class="d-row ${cls}"><span class="st" aria-hidden="true">${icon}</span><span class="tt">${esc(it.emoji || '')} ${esc(it.title)}</span><span class="tm">${time}</span></div>`;
  }).join('');

  body.innerHTML = summary + rows;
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
export function openAddItem() {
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
          game.addAdHoc(state(), {
            title,
            emoji: picked,
            deadline: deadlineVal || null,
            carryOver: wrap.querySelector('#addCarry').checked,
          });
          closeSheet();
          refresh();
          toast(`“${title}” 추가했어요`, { kind: 'ok' });
          return true;
        },
      },
    ],
  });
}

/* ── 항목 메뉴 ──────────────────────────────────── */
export function openItemMenu(itemId) {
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

/* ── 이벤트 연결 ────────────────────────────────── */
function onChecklistClick(e) {
  const moreBtn = e.target.closest('[data-more]');
  if (moreBtn) {
    e.stopPropagation();
    openItemMenu(moreBtn.dataset.more);
    return;
  }
  const row = e.target.closest('[data-id]');
  if (!row) return;
  const st = state();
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
  $all('.tabbar .tab').forEach((b) => b.addEventListener('click', () => setView(b.dataset.tab)));

  const addBtn = $sel('#btnAddToday');
  if (addBtn) addBtn.addEventListener('click', openAddItem);

  const list = $sel('#checklist');
  if (list) list.addEventListener('click', onChecklistClick);

  const spriteBtn = $sel('#stageSpriteBtn');
  if (spriteBtn) spriteBtn.addEventListener('click', onStageTap);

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
    if (Math.abs(window.innerWidth) && uiState.view === 'today') {
      // 뷰포트 전환 시 레이아웃만 CSS가 처리한다
    }
  });
}

/* 주기적 갱신(카운트다운) — 분이 바뀔 때만 다시 그린다 */
export function tick() {
  const st = state();
  if (!st) return;
  const m = nowMinutes();
  if (m === lastTickMin) return;
  lastTickMin = m;
  renderToday();
}

export { uiState };
