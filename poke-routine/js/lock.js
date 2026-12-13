// lock.js — 부모님 잠금(PIN). 아이가 체크하는 것은 자유롭게, 설정·소급·민감한 항목은 부모님만.
import { getState, refresh } from './context.js';
import * as store from './store.js';
import { esc } from './util.js';
import { openSheet, closeSheet, toast } from './ui-kit.js';

const UNLOCK_MS = 10 * 60 * 1000; // 한 번 열면 10분 유지(부모님 동작이 있을 때마다 연장)
const DEFAULT_PIN = '0000';
let unlockedUntil = 0;
let manualLockAt = 0;

export function isUnlocked() {
  return Date.now() < unlockedUntil;
}

export function remainingMs() {
  return Math.max(0, unlockedUntil - Date.now());
}

export function remainingText() {
  const m = Math.ceil(remainingMs() / 60000);
  return m > 0 ? `${m}분` : '';
}

/** 방금 부모님이 직접 잠근 경우(자동 잠금 안내를 띄우지 않기 위해) */
export function manualLockRecently(ms = 6000) {
  return manualLockAt > 0 && Date.now() - manualLockAt < ms;
}

export function pinOf() {
  const st = getState();
  return (st && st.security && st.security.pin) || DEFAULT_PIN;
}

export function isDefaultPin() {
  return pinOf() === DEFAULT_PIN;
}

export function verifyPin(pin) {
  return String(pin || '') === pinOf();
}

export function lockNow(silent) {
  const was = isUnlocked();
  unlockedUntil = 0;
  if (was) manualLockAt = Date.now();
  renderLockUI();
  try { refresh({ silent: true }); } catch (e) { /* noop */ }
  if (was && !silent) toast('다시 잠갔어요. 부모님 메뉴는 잠겨 있습니다.', { kind: 'ok' });
}

function setUnlocked(ms = UNLOCK_MS) {
  unlockedUntil = Date.now() + ms;
  renderLockUI();
}

/** 부모님 동작이 있을 때마다 10분을 다시 채운다. */
export function touch() {
  if (isUnlocked()) {
    unlockedUntil = Date.now() + UNLOCK_MS;
    renderLockUI();
  }
}

export function changePin(pin, pin2) {
  const a = String(pin || '');
  const b = String(pin2 == null ? pin : pin2);
  if (!/^\d{4}$/.test(a)) return { ok: false, message: '숫자 4자리로 정해 주세요.' };
  if (a !== b) return { ok: false, message: '두 번 입력한 비밀번호가 달라요.' };
  const st = getState();
  if (!st) return { ok: false, message: '앱 상태를 읽지 못했어요.' };
  st.security = st.security || {};
  st.security.pin = a;
  st.security.pinChanged = a !== DEFAULT_PIN;
  st.security.updatedAt = new Date().toISOString();
  setUnlocked();
  try { refresh({ silent: true }); } catch (e) { /* noop */ }
  return { ok: true, message: a === DEFAULT_PIN ? '다시 초기 비밀번호(0000)로 바꿨어요.' : '부모님 비밀번호를 바꿨어요.' };
}

/** 비밀번호를 잊었을 때: 세이브는 두고 PIN만 0000으로 되돌린다. */
export function resetPinToDefault() {
  const st = getState();
  if (!st) return false;
  st.security = { pin: DEFAULT_PIN, pinChanged: false, updatedAt: new Date().toISOString() };
  store.saveState(st);
  setUnlocked();
  try { refresh({ silent: true }); } catch (e) { /* noop */ }
  return true;
}

/* ── 헤더 배지 ──────────────────────────────────── */
export function renderLockUI() {
  const btn = document.querySelector('#btnParentLock');
  const unlocked = isUnlocked();
  if (btn) {
    btn.classList.toggle('is-unlocked', unlocked);
    btn.dataset.locked = unlocked ? '0' : '1';
    btn.setAttribute('aria-pressed', unlocked ? 'true' : 'false');
    btn.setAttribute('aria-label', unlocked ? `부모님 모드 사용 중, 남은 시간 ${remainingText() || '없음'}` : '부모님 잠금 — 눌러서 잠금 해제');
    const icon = btn.querySelector('.lock-ico');
    const label = btn.querySelector('.lock-label');
    const short = btn.querySelector('.lock-short');
    if (icon) icon.textContent = unlocked ? '🔓' : '🔒';
    if (label) label.textContent = unlocked ? '부모님 모드' : '부모님 잠금';
    if (short) short.textContent = unlocked ? '부모님' : '잠금';
  }
  document.querySelectorAll('[data-lock-state]').forEach((el) => {
    el.textContent = unlocked ? `🔓 부모님 모드${remainingText() ? ` · ${remainingText()} 남음` : ''}` : '🔒 부모님 잠금';
    el.classList.toggle('unlocked', unlocked);
  });
  document.querySelectorAll('[data-lock-only="unlocked"]').forEach((el) => { el.hidden = !unlocked; });
  document.querySelectorAll('[data-lock-only="locked"]').forEach((el) => { el.hidden = unlocked; });
}

/* ── PIN 입력 시트(숫자 패드) ───────────────────── */
export function promptUnlock(reason) {
  return new Promise((resolve) => {
    let done = false;
    let buf = '';
    const dots = [];
    const finish = (v) => {
      if (done) return;
      done = true;
      resolve(v);
    };

    const wrap = document.createElement('div');
    wrap.className = 'pin-pad';
    wrap.innerHTML = `
      <p class="pin-reason">${esc(reason || '부모님만 바꿀 수 있는 메뉴예요.')}</p>
      <div class="pin-dots" role="img" aria-label="비밀번호 입력 상태">
        <i></i><i></i><i></i><i></i>
      </div>
      <p class="pin-msg" id="pinMsg" aria-live="polite"></p>
      <div class="pin-keys">
        ${[1, 2, 3, 4, 5, 6, 7, 8, 9].map((n) => `<button type="button" data-key="${n}">${n}</button>`).join('')}
        <button type="button" data-key="back" aria-label="한 자리 지우기">⌫</button>
        <button type="button" data-key="0">0</button>
        <button type="button" data-key="ok" aria-label="열기">✓</button>
      </div>
      ${isDefaultPin() ? '<p class="pin-hint">처음 비밀번호는 <b>0000</b>이에요. 설정에서 꼭 바꿔 주세요.</p>' : ''}
      <button type="button" class="pin-forgot" data-forgot="1">비밀번호를 잊으셨나요?</button>
      <div class="pin-reset-box" hidden>
        <p>세이브는 그대로 두고 <b>부모님 비밀번호만 0000</b>으로 되돌립니다.<br>아이가 누르지 않도록 주의해 주세요.</p>
        <div class="btn-row"><button type="button" class="btn small" data-reset-cancel="1">취소</button><button type="button" class="btn small danger-text" data-reset-pin="1">0000으로 되돌리기</button></div>
      </div>
    `;
    Array.from(wrap.querySelectorAll('.pin-dots i')).forEach((el) => dots.push(el));
    const msg = wrap.querySelector('#pinMsg');
    const dotHost = wrap.querySelector('.pin-dots');

    const paint = () => dots.forEach((d, i) => d.classList.toggle('on', i < buf.length));

    const submit = () => {
      if (buf.length !== 4) {
        msg.textContent = '숫자 4자리를 입력해 주세요.';
        return;
      }
      if (verifyPin(buf)) {
        setUnlocked();
        msg.textContent = '';
        finish(true);
        closeSheet();
        toast('부모님 모드로 열었어요 (10분간 유지)', { kind: 'ok', ms: 3000 });
        try { refresh({ silent: true }); } catch (e) { /* noop */ }
      } else {
        buf = '';
        paint();
        msg.textContent = '비밀번호가 달라요. 다시 입력해 주세요.';
        dotHost.classList.remove('shake');
        void dotHost.offsetWidth;
        dotHost.classList.add('shake');
      }
    };

    wrap.addEventListener('click', (e) => {
      const forgot = e.target.closest('[data-forgot]');
      if (forgot) {
        const box = wrap.querySelector('.pin-reset-box');
        if (box) box.hidden = !box.hidden;
        return;
      }
      if (e.target.closest('[data-reset-cancel]')) {
        const box = wrap.querySelector('.pin-reset-box');
        if (box) box.hidden = true;
        return;
      }
      if (e.target.closest('[data-reset-pin]')) {
        resetPinToDefault();
        finish(true);
        closeSheet();
        toast('부모님 비밀번호를 초기값 0000으로 되돌렸어요. 바로 새 비밀번호로 바꿔 주세요.', { kind: 'ok', ms: 4200 });
        return;
      }
      const b = e.target.closest('[data-key]');
      if (!b) return;
      const k = b.dataset.key;
      if (k === 'back') buf = buf.slice(0, -1);
      else if (k === 'ok') { submit(); return; }
      else if (buf.length < 4) buf += k;
      paint();
      if (buf.length === 4) submit();
    });

    openSheet({
      title: '🔒 부모님 잠금',
      subtitle: '루틴 설정·소급 입력·동기화는 부모님만 바꿀 수 있어요.',
      content: wrap,
      actions: [
        { label: '취소', kind: 'ghost', onClick: () => finish(false) },
      ],
      onClose: () => finish(false),
    });
  });
}

/** 잠겨 있으면 PIN을 물어보고, 열렸으면 true. 부모님 동작마다 10분을 연장한다. */
export async function requireParent(reason) {
  if (isUnlocked()) {
    touch();
    return true;
  }
  const ok = await promptUnlock(reason);
  return !!ok;
}

/* ── PIN 변경 시트 ──────────────────────────────── */
export function openPinChange() {
  const wrap = document.createElement('div');
  wrap.className = 'pin-change';
  wrap.innerHTML = `
    <div class="form-row">
      <label for="pinNew">새 비밀번호 (숫자 4자리)</label>
      <input class="input" id="pinNew" type="password" inputmode="numeric" pattern="[0-9]{4}" maxlength="4" autocomplete="new-password" placeholder="••••">
    </div>
    <div class="form-row">
      <label for="pinNew2">한 번 더 입력</label>
      <input class="input" id="pinNew2" type="password" inputmode="numeric" pattern="[0-9]{4}" maxlength="4" autocomplete="new-password" placeholder="••••">
    </div>
    <p class="hint">아이가 추측하기 어려운 네 자리로 정해 주세요. 잊어버리면 세이브 초기화 말고는 되돌릴 방법이 없어요.</p>
  `;
  openSheet({
    title: '🔑 부모님 비밀번호 변경',
    subtitle: '이 기기에만 저장됩니다.',
    content: wrap,
    actions: [
      { label: '취소', kind: 'ghost' },
      {
        label: '변경',
        kind: 'primary',
        keepOpen: true,
        onClick: () => {
          const a = wrap.querySelector('#pinNew').value.trim();
          const b = wrap.querySelector('#pinNew2').value.trim();
          const res = changePin(a, b);
          if (!res.ok) {
            toast(res.message, { kind: 'warn' });
            wrap.querySelector('#pinNew').focus();
            return false;
          }
          closeSheet();
          toast(res.message, { kind: 'ok' });
          return true;
        },
      },
    ],
  });
}
