// ui-kit.js — 토스트, 모달 시트, 스프라이트 로더
import { esc, $sel } from './util.js';
import { species, getSpeciesRarity } from './api.js';

/* ── 토스트 ───────────────────────────────────────
 * v1.6.4 — 토스트는 하나씩 차례로 보여 준다(큐).
 * 한 번의 갱신에서 "🎓 도감 등록" · "🎉 오늘 목표 달성" · "🎉 도감 마일스톤" 처럼
 * 여러 알림이 한꺼번에 들어와도 서로 가리거나 금방 묻히지 않고, 각자 표시 시간을 온전히 갖는다. */
const toastQueue = [];
let toastBusy = false;
const TOAST_QUEUE_MAX = 12;

export function toast(message, opts = {}) {
  const host = $sel('#toasts');
  if (!host) return;
  const text = String(message == null ? '' : message);
  if (!text) return;
  const item = {
    message: text,
    kind: opts.kind || 'info',
    ms: Math.max(600, Number(opts.ms) || 2800),
  };
  if (toastQueue.length >= TOAST_QUEUE_MAX) toastQueue.shift();
  toastQueue.push(item);
  pumpToasts();
}

function pumpToasts() {
  if (toastBusy) return;
  const host = $sel('#toasts');
  if (!host) { toastQueue.length = 0; return; }
  const item = toastQueue.shift();
  if (!item) { toastBusy = false; return; }
  toastBusy = true;
  const el = document.createElement('div');
  el.className = `toast ${item.kind}`;
  el.textContent = item.message;
  host.appendChild(el);
  setTimeout(() => {
    el.style.transition = 'opacity .25s ease, transform .25s ease';
    el.style.opacity = '0';
    el.style.transform = 'translateY(8px)';
    setTimeout(() => { el.remove(); toastBusy = false; pumpToasts(); }, 260);
  }, item.ms);
}

/* ── 도감 마일스톤 축하 배너 ─────────────────────
 * 도감이 단위(기본 10마리)를 넘어 코인이 지급될 때, 일반 토스트나 부화·진화·졸업 연출에
 * 묻히지 않도록 화면 위쪽에 금색 축하 배너를 띄운다. 여러 단위를 한 번에 넘으면 차례로 보여 준다.
 * (탭하면 바로 닫히고, 표시 시간이 지나면 저절로 닫힌다) */
const milestoneQueue = [];
let milestoneBusy = false;
const MILESTONE_MS = 4200;
const MILESTONE_QUEUE_MAX = 12;

export function celebrateMilestone(messages, opts = {}) {
  const list = (Array.isArray(messages) ? messages : [messages])
    .map((m) => String(m == null ? '' : m))
    .filter(Boolean);
  if (!list.length) return;
  for (const message of list) {
    if (milestoneQueue.length >= MILESTONE_QUEUE_MAX) break;
    milestoneQueue.push({ message, ms: Math.max(1500, Number(opts.ms) || MILESTONE_MS) });
  }
  pumpMilestones();
}

function pumpMilestones() {
  if (milestoneBusy) return;
  const host = $sel('#milestoneBanner');
  if (!host) { milestoneQueue.length = 0; return; }
  const item = milestoneQueue.shift();
  if (!item) { milestoneBusy = false; return; }
  milestoneBusy = true;
  host.textContent = '';
  const title = document.createElement('div');
  title.className = 'ms-title';
  title.textContent = '🏅 도감 마일스톤 달성!';
  const body = document.createElement('div');
  body.className = 'ms-body';
  body.textContent = item.message;
  host.append(title, body);
  host.hidden = false;
  let done = false;
  const finish = () => {
    if (done) return;
    done = true;
    host.hidden = true;
    host.textContent = '';
    host.onclick = null;
    milestoneBusy = false;
    pumpMilestones();
  };
  host.onclick = finish;
  setTimeout(finish, item.ms);
}

/* ── 모달 시트 ──────────────────────────────────── */
let currentClose = null;

export function sheetOpen() {
  const sheet = $sel('#sheet');
  return !!(sheet && !sheet.hidden);
}

export function closeSheet() {
  const sheet = $sel('#sheet');
  const panel = $sel('#sheetPanel');
  if (!sheet || sheet.hidden) return;
  sheet.hidden = true;
  if (panel) panel.innerHTML = '';
  const fn = currentClose;
  currentClose = null;
  if (fn) { try { fn(); } catch (e) { /* noop */ } }
}

/**
 * openSheet({ title, subtitle, content, actions })
 * content: HTMLElement | string(HTML)
 * actions: [{ label, kind: 'primary'|'ghost'|'danger-text', onClick(close), keepOpen }]
 */
export function openSheet(opts = {}) {
  const sheet = $sel('#sheet');
  const panel = $sel('#sheetPanel');
  if (!sheet || !panel) return () => {};

  panel.innerHTML = '';

  if (opts.title) {
    const h = document.createElement('h2');
    h.className = 'sheet-title';
    h.id = 'sheetTitle';
    h.textContent = opts.title;
    panel.appendChild(h);
  }
  if (opts.subtitle) {
    const p = document.createElement('p');
    p.className = 'sheet-sub';
    p.innerHTML = opts.subtitle;
    panel.appendChild(p);
  }

  const body = document.createElement('div');
  body.className = 'sheet-body';
  if (typeof opts.content === 'string') body.innerHTML = opts.content;
  else if (opts.content) body.appendChild(opts.content);
  panel.appendChild(body);

  const close = () => closeSheet();

  if (Array.isArray(opts.actions) && opts.actions.length) {
    const row = document.createElement('div');
    row.className = 'sheet-actions';
    for (const a of opts.actions) {
      const b = document.createElement('button');
      b.type = 'button';
      b.className = `btn ${a.kind || 'ghost'}`;
      b.textContent = a.label;
      b.addEventListener('click', async () => {
        if (typeof a.onClick === 'function') {
          const res = await a.onClick(close);
          if (res === false) return;
        }
        if (!a.keepOpen) close();
      });
      row.appendChild(b);
    }
    panel.appendChild(row);
  }

  if (opts.onClose) currentClose = opts.onClose;
  else currentClose = null;

  sheet.hidden = false;
  const focusTarget = panel.querySelector('input, select, textarea, button');
  if (focusTarget && opts.autofocus !== false) {
    setTimeout(() => { try { focusTarget.focus({ preventScroll: true }); } catch (e) { /* noop */ } }, 60);
  }
  return close;
}

export function bindSheetOnce() {
  const sheet = $sel('#sheet');
  if (!sheet || sheet.dataset.bound) return;
  sheet.dataset.bound = '1';
  sheet.addEventListener('click', (e) => {
    if (e.target.closest('[data-sheet-close]')) closeSheet();
  });
  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && sheetOpen()) closeSheet();
  });
}

/* ── 확인 대화상자 ──────────────────────────────── */
export function confirmSheet(opts = {}) {
  return new Promise((resolve) => {
    let done = false;
    const finish = (v) => { if (done) return; done = true; resolve(v); };
    openSheet({
      title: opts.title || '확인',
      subtitle: opts.message || '',
      content: '',
      actions: [
        { label: opts.cancelText || '취소', kind: 'ghost', onClick: () => finish(false) },
        { label: opts.confirmText || '확인', kind: opts.danger ? 'danger-text' : 'primary', onClick: () => finish(true) },
      ],
      onClose: () => finish(false),
    });
  });
}

/* ── 스프라이트 로더(폴백 체인) ─────────────────── */
export function loadSprite(img, urls, alt = '') {
  if (!img) return;
  const list = (urls || []).filter(Boolean);
  if (!list.length) { img.hidden = true; img.removeAttribute('src'); return; }
  if (img.dataset.src === list[0] && !img.hidden) return;
  img.dataset.src = list[0];
  img.dataset.try = '0';
  img.hidden = false;
  img.alt = alt;
  img.onerror = () => {
    const i = Number(img.dataset.try || 0) + 1;
    img.dataset.try = String(i);
    if (i < list.length) {
      img.src = list[i];
    } else {
      img.onerror = null;
      img.hidden = true;
      img.dataset.src = '';
    }
  };
  img.src = list[0];
}

export function dexNoText(n) {
  return `No.${String(n || 0).padStart(4, '0')}`;
}

/* ── 등급 배지 ───────────────────────────────────
   el 의 원래 클래스를 기억해 두고 등급별 클래스(rar-common 등)를 바꿔 단다. */
export function applyRarityBadge(el, speciesId) {
  if (!el) return;
  if (!el.dataset.baseClass) el.dataset.baseClass = el.className || 'rar-badge';
  const id = Number(speciesId) || 0;
  if (!id) {
    el.hidden = true;
    el.dataset.rarityFor = '';
    return;
  }
  el.dataset.rarityFor = String(id);
  species(id).then((sp) => {
    if (!el.isConnected || el.dataset.rarityFor !== String(id)) return;
    const r = getSpeciesRarity(sp);
    el.className = `${el.dataset.baseClass} rar-${r.key}`;
    el.textContent = r.label;
    el.title = `등급 ${r.label}`;
    el.hidden = false;
  }).catch(() => { /* 등급을 못 받아오면 배지는 숨긴 채로 둔다 */ });
}

export function el(tag, className, html) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (html !== undefined) node.innerHTML = html;
  return node;
}

export { esc };
