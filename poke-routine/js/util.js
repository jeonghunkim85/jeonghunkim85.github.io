// util.js — 날짜/문자열/숫자 공용 도우미

export const WEEKDAYS = ['일', '월', '화', '수', '목', '금', '토'];

export const pad2 = (n) => String(n).padStart(2, '0');

export function dateKey(d = new Date()) {
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`;
}

export function keyToDate(key) {
  const parts = String(key).split('-').map(Number);
  return new Date(parts[0], (parts[1] || 1) - 1, parts[2] || 1);
}

export function addDays(key, n) {
  const d = keyToDate(key);
  d.setDate(d.getDate() + n);
  return dateKey(d);
}

export function weekdayOf(key) {
  return keyToDate(key).getDay();
}

export function isDateKey(s) {
  return typeof s === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(s) && !Number.isNaN(keyToDate(s).getTime());
}

export function formatDateLong(key) {
  const d = keyToDate(key);
  return `${d.getFullYear()}년 ${d.getMonth() + 1}월 ${d.getDate()}일 (${WEEKDAYS[d.getDay()]})`;
}

export function formatDateShort(key) {
  const d = keyToDate(key);
  return `${d.getMonth() + 1}월 ${d.getDate()}일 (${WEEKDAYS[d.getDay()]})`;
}

export function isTimeString(s) {
  return typeof s === 'string' && /^([01]\d|2[0-3]):[0-5]\d$/.test(s);
}

export function hhmmToMin(hhmm) {
  const parts = String(hhmm || '00:00').split(':');
  const h = Number(parts[0]) || 0;
  const m = Number(parts[1]) || 0;
  return h * 60 + m;
}

export function minToHHMM(min) {
  const v = ((Math.round(min) % 1440) + 1440) % 1440;
  return `${pad2(Math.floor(v / 60))}:${pad2(v % 60)}`;
}

export function nowMinutes() {
  const d = new Date();
  return d.getHours() * 60 + d.getMinutes();
}

export function nowHHMM() {
  const d = new Date();
  return `${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}

export function minutesLeft(hhmm) {
  return hhmmToMin(hhmm) - nowMinutes();
}

export function humanLeft(min) {
  const m = Math.max(0, Math.round(min));
  if (m < 60) return `${m}분`;
  const h = Math.floor(m / 60);
  const r = m % 60;
  return r ? `${h}시간 ${r}분` : `${h}시간`;
}

export function uid(prefix = 'id') {
  return `${prefix}_${Date.now().toString(36)}${Math.random().toString(36).slice(2, 7)}`;
}

export function clamp(v, min, max) {
  return Math.min(max, Math.max(min, v));
}

export function round1(n) {
  return Math.round(n * 10) / 10;
}

export function esc(s) {
  return String(s == null ? '' : s).replace(/[&<>"']/g, (c) => (
    { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]
  ));
}

export function $sel(sel, root = document) { return root.querySelector(sel); }
export function $all(sel, root = document) { return Array.from(root.querySelectorAll(sel)); }

/**
 * 도감 필터(세대·보유·등급·검색)의 AND 조건 — 화면(dex.js)과 단위 테스트가 같은 규칙을 쓴다.
 * rarityKey 는 그 항목의 등급 키(common·uncommon·rare·legendary·mythical), 아직 모르면 null.
 */
export function dexMatches(entry, filters = {}, rarityKey = null) {
  if (!entry) return false;
  const gen = Number(filters.gen) || 0;
  if (gen && generationOf(entry.speciesId) !== gen) return false;
  const kind = filters.kind || 'all';
  if (kind === 'shiny' && !entry.isShiny) return false;
  if (kind === 'normal' && entry.isShiny) return false;
  const rarity = filters.rarity || 'all';
  if (rarity !== 'all' && rarityKey !== rarity) return false;
  const q = String(filters.q || '').trim().toLowerCase();
  if (q) {
    const nameHit = String(entry.name || '').toLowerCase().includes(q);
    /* 번호는 원래 값(39)과 표기형(0039·No.0039) 모두로 찾을 수 있게 한다 */
    const noPlain = String(entry.dexNo || '').replace(/\D/g, '');
    const noPad = noPlain.padStart(4, '0');
    const qPlain = q.replace(/^no\.?/, '').replace(/^#/, '').replace(/\D/g, '');
    const noHit = !!qPlain && (noPlain.includes(qPlain) || noPad.includes(qPlain));
    if (!nameHit && !noHit) return false;
  }
  return true;
}

export function on(target, type, fn, opts) {
  if (!target) return () => {};
  target.addEventListener(type, fn, opts);
  return () => target.removeEventListener(type, fn, opts);
}

export function sleep(ms) { return new Promise((r) => setTimeout(r, ms)); }

export function num(n) { return Number(n).toLocaleString('ko-KR'); }

export function daysLabel(days) {
  const arr = Array.isArray(days) ? days.slice().sort((a, b) => a - b) : [];
  if (arr.length === 7) return '매일';
  if (arr.length === 5 && [1, 2, 3, 4, 5].every((d) => arr.includes(d))) return '평일';
  if (arr.length === 2 && arr.includes(0) && arr.includes(6)) return '주말';
  if (!arr.length) return '없음';
  return arr.map((d) => WEEKDAYS[d]).join('·');
}

export function generationOf(id) {
  const n = Number(id);
  if (n <= 151) return 1;
  if (n <= 251) return 2;
  if (n <= 386) return 3;
  if (n <= 493) return 4;
  return 5;
}
