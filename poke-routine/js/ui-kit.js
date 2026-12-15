// ui-kit.js — 토스트, 모달 시트, 스프라이트 로더
import { esc, $sel } from './util.js';
import { species, getSpeciesRarity } from './api.js';

/* ── 토스트 ─────────────────────────────────────── */
export function toast(message, opts = {}) {
  const host = $sel('#toasts');
  if (!host) return;
  const kind = opts.kind || 'info';
  const el = document.createElement('div');
  el.className = `toast ${kind}`;
  el.textContent = message;
  host.appendChild(el);
  const ms = opts.ms || 2800;
  setTimeout(() => {
    el.style.transition = 'opacity .25s ease, transform .25s ease';
    el.style.opacity = '0';
    el.style.transform = 'translateY(8px)';
    setTimeout(() => el.remove(), 260);
  }, ms);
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
