// sync.js — (선택) Google SSO + Google Drive(appDataFolder) 세이브 백업/동기화
// 기본은 이 브라우저(localStorage) 단독. 켜면 Google OAuth 액세스 토큰으로 앱 전용 숨김 공간에 JSON 한 개를 둔다.
// 서버 없음: 모든 요청은 브라우저 → Google API 직통.
import { getState, refresh } from './context.js';
import * as store from './store.js';
import * as game from './game.js';
import { dateKey } from './util.js';
import { toast, openSheet } from './ui-kit.js';

const GSI_SRC = 'https://accounts.google.com/gsi/client';
const SCOPES = [
  'https://www.googleapis.com/auth/drive.appdata',
  'https://www.googleapis.com/auth/userinfo.email',
  'https://www.googleapis.com/auth/userinfo.profile',
].join(' ');
/* 포켓루틴 기본 OAuth 클라이언트(웹 애플리케이션). 비밀값이 아니라 공개되는 식별자이며,
   설정에서 다른 Client ID를 넣으면 그 값이 우선한다. */
export const DEFAULT_CLIENT_ID = '153898637235-j4903o22emsevbnci1g8t8igdjq9quui.apps.googleusercontent.com';

/** 저장된 Client ID가 비어 있으면 기본값을 쓴다 */
export function resolveClientId(stored) {
  const v = String(stored == null ? '' : stored).trim();
  return v || DEFAULT_CLIENT_ID;
}

const FILE_NAME = 'poke-routine-save.json';
const DRIVE = 'https://www.googleapis.com/drive/v3';
const UPLOAD = 'https://www.googleapis.com/upload/drive/v3';
const USERINFO = 'https://www.googleapis.com/oauth2/v3/userinfo';
const TOKEN_KEY = 'pokeroutine.gtoken.v2';

let token = null;
let tokenExp = 0;
let gsiPromise = null;
let tokenClient = null;
let tokenClientId = '';
let authWaiter = null;
let autoTimer = 0;
let lastPushHash = '';
let applyingRemote = false;
let busy = false;

/* ── 설정 ───────────────────────────────────────── */
export function syncConfig() {
  const st = getState();
  return st ? st.sync : null;
}

export function saveSyncConfig(patch) {
  const st = getState();
  if (!st) return null;
  st.sync = st.sync || {};
  const base = {
    enabled: false, autoSync: true, clientId: '', user: null,
    lastSyncAt: null, driveFileId: null, driveModifiedTime: null,
  };
  st.sync = { ...base, ...st.sync, ...patch };
  store.saveState(st);
  return st.sync;
}

export function connected() {
  return !!getToken();
}

export function currentUser() {
  const c = syncConfig();
  return c && c.user ? c.user : null;
}

/* ── 토큰(세션 동안만 유지) ─────────────────────── */
function restoreToken() {
  if (token && tokenExp > Date.now() + 30000) return token;
  try {
    const raw = sessionStorage.getItem(TOKEN_KEY);
    if (!raw) return null;
    const o = JSON.parse(raw);
    if (o && o.token && Number(o.expiresAt) > Date.now() + 30000) {
      token = o.token;
      tokenExp = Number(o.expiresAt);
      return token;
    }
  } catch (e) { /* noop */ }
  return null;
}

function getToken() {
  restoreToken();
  return token && tokenExp > Date.now() + 30000 ? token : null;
}

function setToken(accessToken, expiresIn) {
  token = accessToken;
  tokenExp = Date.now() + (Number(expiresIn) || 3600) * 1000;
  try {
    sessionStorage.setItem(TOKEN_KEY, JSON.stringify({ token, expiresAt: tokenExp }));
  } catch (e) { /* 사생활 보호 모드에서는 세션 메모리로만 동작 */ }
}

function clearToken() {
  token = null;
  tokenExp = 0;
  try { sessionStorage.removeItem(TOKEN_KEY); } catch (e) { /* noop */ }
}

/* ── Google Identity Services (OAuth2 토큰) ─────── */
function loadGsi() {
  if (window.google && window.google.accounts && window.google.accounts.oauth2) return Promise.resolve();
  if (gsiPromise) return gsiPromise;
  gsiPromise = new Promise((resolve, reject) => {
    const s = document.createElement('script');
    s.src = GSI_SRC;
    s.async = true;
    s.defer = true;
    s.onload = () => resolve();
    s.onerror = () => {
      gsiPromise = null;
      reject(new Error('Google 로그인 스크립트를 불러오지 못했어요. 네트워크를 확인해 주세요.'));
    };
    document.head.appendChild(s);
  });
  return gsiPromise;
}

export function preload() {
  loadGsi().catch(() => {});
}

function finishAuth(err, resp) {
  const w = authWaiter;
  authWaiter = null;
  if (!w) return;
  if (err) w.reject(err);
  else w.resolve(resp);
}

async function initTokenClient(clientId) {
  await loadGsi();
  if (!window.google || !window.google.accounts || !window.google.accounts.oauth2) {
    throw new Error('Google OAuth를 불러오지 못했어요. 잠시 뒤 다시 시도해 주세요.');
  }
  tokenClient = window.google.accounts.oauth2.initTokenClient({
    client_id: clientId,
    scope: SCOPES,
    callback: (resp) => {
      if (resp && resp.error) finishAuth(new Error(resp.error === 'access_denied' ? 'Google 연결을 취소했어요.' : `Google 오류: ${resp.error}`));
      else finishAuth(null, resp);
    },
    error_callback: (err) => {
      const code = (err && (err.type || err.message)) || 'unknown';
      finishAuth(new Error(code === 'popup_closed' ? '로그인 창을 닫았어요.' : `Google 로그인 오류: ${code}`));
    },
  });
  tokenClientId = clientId;
  return tokenClient;
}

async function requestToken(clientId, prompt) {
  if (!tokenClient || tokenClientId !== clientId) await initTokenClient(clientId);
  return new Promise((resolve, reject) => {
    authWaiter = { resolve, reject };
    try {
      tokenClient.requestAccessToken(prompt ? { prompt } : {});
    } catch (e) {
      authWaiter = null;
      reject(e);
    }
  });
}

async function fetchUserInfo() {
  const tk = getToken();
  if (!tk) return null;
  const res = await fetch(USERINFO, { headers: { Authorization: `Bearer ${tk}`, Accept: 'application/json' } });
  if (!res.ok) return null;
  const j = await res.json();
  if (!j || !j.sub) return null;
  return { sub: String(j.sub), email: j.email || '', name: j.name || '', picture: j.picture || '' };
}

function failureMessage(err) {
  const msg = String((err && err.message) || err || '');
  if (/popup_closed|닫았어요/.test(msg)) return msg;
  if (/access_denied/.test(msg)) return 'Google 연결을 취소했어요.';
  if (/invalid_client|unauthorized_client|OAuth client/i.test(msg)) {
    return 'Client ID가 올바르지 않거나 이 사이트가 승인된 JavaScript 원본에 없어요.';
  }
  if (/Failed to fetch|NetworkError|Load failed/i.test(msg)) {
    return 'Google API에 연결하지 못했어요. 네트워크를 확인해 주세요.';
  }
  if (/로그인이 필요|만료/.test(msg)) return msg;
  return msg || '알 수 없는 오류';
}

/** Google 계정 연결 (사용자 클릭에서 호출) */
export async function googleConnect(opts = {}) {
  const c = syncConfig() || {};
  const clientId = resolveClientId(c.clientId);
  if (busy) return false;
  busy = true;
  try {
    const resp = await requestToken(clientId, opts.prompt === undefined ? (c.user ? '' : 'consent') : opts.prompt);
    if (!resp || !resp.access_token) throw new Error('Google 액세스 토큰을 받지 못했어요.');
    setToken(resp.access_token, resp.expires_in);
    const user = await fetchUserInfo();
    if (!user) throw new Error('Google 계정 정보를 확인하지 못했어요. 연결을 다시 시도해 주세요.');
    saveSyncConfig({ user, enabled: true });
    refresh({ silent: true });
    toast(`${user.email || user.name || 'Google'} 계정을 연결했어요`, { kind: 'ok' });
    await checkDrive({ interactive: true, firstConnect: true });
    return true;
  } catch (e) {
    toast(failureMessage(e), { kind: 'err', ms: 4600 });
    return false;
  } finally {
    busy = false;
  }
}

/** 연결 해제: 토큰 취소 + 이 기기 설정만 해제(Drive 파일은 그대로 둔다) */
export function disconnect() {
  const tk = getToken();
  try {
    if (tk && window.google && window.google.accounts && window.google.accounts.oauth2) {
      window.google.accounts.oauth2.revoke(tk, () => {});
    }
  } catch (e) { /* noop */ }
  clearToken();
  saveSyncConfig({ user: null, lastSyncAt: null, driveFileId: null, driveModifiedTime: null });
  refresh({ silent: true });
  toast('Google 연결을 해제했어요. Drive에 백업한 세이브는 지워지지 않아요.', { kind: 'ok', ms: 3600 });
}

/* ── Drive REST ─────────────────────────────────── */
async function driveFetch(url, opts = {}) {
  const tk = getToken();
  if (!tk) throw new Error('Google 로그인이 필요해요. 아래에서 계정을 연결해 주세요.');
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), 20000);
  try {
    const res = await fetch(url, {
      ...opts,
      signal: ctrl.signal,
      cache: 'no-store',
      headers: { ...(opts.headers || {}), Authorization: `Bearer ${tk}` },
    });
    if (res.status === 401 || res.status === 403) {
      let detail = '';
      try { const j = await res.json(); detail = (j && j.error && j.error.message) || ''; } catch (e) { detail = ''; }
      if (res.status === 401) {
        clearToken();
        saveSyncConfig({ user: null });
        refresh({ silent: true });
        throw new Error('로그인이 만료됐어요. Google 계정을 다시 연결해 주세요.');
      }
      throw new Error(`Drive 접근이 거부됐어요${detail ? ` (${detail})` : ''}. Drive API 사용 설정과 승인된 JavaScript 원본을 확인해 주세요.`);
    }
    if (!res.ok) {
      let detail = '';
      try { const j = await res.json(); detail = (j && j.error && j.error.message) || ''; } catch (e) { detail = ''; }
      throw new Error(detail || `Drive 오류 (HTTP ${res.status})`);
    }
    return res;
  } catch (e) {
    if (e && (e.name === 'AbortError' || /aborted/i.test(e.message || ''))) throw new Error('Drive 응답이 늦어 시간 초과했어요.');
    throw e;
  } finally {
    clearTimeout(timer);
  }
}

export async function findFile() {
  const q = encodeURIComponent(`name='${FILE_NAME}' and trashed=false`);
  const fields = encodeURIComponent('files(id,name,modifiedTime,size)');
  const res = await driveFetch(`${DRIVE}/files?spaces=appDataFolder&q=${q}&fields=${fields}&orderBy=modifiedTime desc&pageSize=10`);
  const j = await res.json();
  const files = (j && j.files) || [];
  return files[0] || null;
}

export function buildMultipart(meta, json) {
  const boundary = `pokeboundary_${Date.now().toString(36)}${Math.random().toString(36).slice(2, 8)}`;
  const body = [
    `--${boundary}`,
    'Content-Type: application/json; charset=UTF-8',
    '',
    JSON.stringify(meta),
    `--${boundary}`,
    'Content-Type: application/json; charset=UTF-8',
    '',
    json,
    `--${boundary}--`,
    '',
  ].join('\r\n');
  return { boundary, body };
}

function payloadNow() {
  return store.buildExport(getState());
}

function payloadText() {
  return JSON.stringify(payloadNow());
}

async function createOnDrive(json) {
  const meta = { name: FILE_NAME, parents: ['appDataFolder'], mimeType: 'application/json' };
  const { boundary, body } = buildMultipart(meta, json);
  const res = await driveFetch(`${UPLOAD}/files?uploadType=multipart`, {
    method: 'POST',
    headers: { 'Content-Type': `multipart/related; boundary=${boundary}` },
    body,
  });
  const j = await res.json();
  return { id: j.id, modifiedTime: j.modifiedTime };
}

async function updateOnDrive(fileId, json) {
  const res = await driveFetch(`${UPLOAD}/files/${encodeURIComponent(fileId)}?uploadType=media`, {
    method: 'PATCH',
    headers: { 'Content-Type': 'application/json; charset=UTF-8' },
    body: json,
  });
  const j = await res.json();
  return { id: j.id || fileId, modifiedTime: j.modifiedTime };
}

export async function downloadFile(fileId) {
  const res = await driveFetch(`${DRIVE}/files/${encodeURIComponent(fileId)}?alt=media`);
  const text = await res.text();
  const data = JSON.parse(text);
  return data;
}

/* ── 동기화 판단 ────────────────────────────────── */
/**
 * remoteTime(Drive 파일 modifiedTime) / lastSyncAt(마지막 동기화) / localSaved(이 기기 마지막 저장)을 비교한다.
 * 'upload' | 'push' | 'pull' | 'conflict' | 'same'
 */
export function planSync({ remoteTime, lastSyncAt, localSaved }) {
  if (!remoteTime) return 'upload';
  const remote = new Date(remoteTime).getTime();
  const last = lastSyncAt ? new Date(lastSyncAt).getTime() : 0;
  const local = localSaved ? new Date(localSaved).getTime() : 0;
  const remoteNewer = !last || remote > last + 1000;
  const localChanged = !last || local > last + 1000;
  if (remoteNewer && localChanged) return 'conflict';
  if (remoteNewer) return 'pull';
  if (localChanged) return 'push';
  return 'same';
}

function applyPayload(payload) {
  const res = store.validateSave(payload);
  if (!res.ok) throw new Error(`백업 파일이 올바르지 않아요: ${res.errors[0] || '형식 오류'}`);
  const st = getState();
  const keepSecurity = st.security;
  const keepSync = st.sync;
  const normalized = res.normalized;
  const today = dateKey();
  normalized.meta.activeDate = today;
  Object.keys(st).forEach((k) => { delete st[k]; });
  Object.assign(st, normalized);
  st.security = keepSecurity;
  st.sync = keepSync;
  if (!st.dailyLogs[today]) st.dailyLogs[today] = game.buildLog(st, today);
  store.saveState(st);
  lastPushHash = hashOf(payloadText());
  applyingRemote = true;
  try { refresh({ silent: true }); } finally { applyingRemote = false; }
}

function fmtTime(iso) {
  if (!iso) return '—';
  try {
    const d = new Date(iso);
    return `${d.getMonth() + 1}/${d.getDate()} ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
  } catch (e) {
    return String(iso);
  }
}

export function hashOf(text) {
  let h = 5381;
  for (let i = 0; i < text.length; i += 1) h = ((h * 33) ^ text.charCodeAt(i)) >>> 0;
  return String(h);
}

function askChoice(title, subtitle, choices) {
  return new Promise((resolve) => {
    let done = false;
    const finish = (v) => { if (done) return; done = true; resolve(v); };
    const box = document.createElement('div');
    box.className = 'sync-choice';
    for (const ch of choices) {
      const b = document.createElement('button');
      b.type = 'button';
      b.className = `btn ${ch.kind || ''}`;
      b.textContent = ch.label;
      b.addEventListener('click', () => { finish(ch.value); });
      box.appendChild(b);
    }
    openSheet({
      title,
      subtitle,
      content: box,
      actions: [{ label: '나중에', kind: 'ghost', onClick: () => finish('cancel') }],
      onClose: () => finish('cancel'),
    });
  });
}

/* ── 백업 / 복원 / 자동 ─────────────────────────── */
export async function backupNow(opts = {}) {
  const interactive = opts.interactive !== false;
  if (!getToken()) {
    if (interactive) toast('먼저 Google 계정을 연결해 주세요.', { kind: 'warn' });
    return 'no-auth';
  }
  try {
    const json = payloadText();
    const file = await findFile();
    const saved = file ? await updateOnDrive(file.id, json) : await createOnDrive(json);
    const now = new Date().toISOString();
    saveSyncConfig({ driveFileId: saved.id, driveModifiedTime: saved.modifiedTime || now, lastSyncAt: now });
    lastPushHash = hashOf(json);
    if (interactive) toast('☁️ Google Drive에 백업했어요', { kind: 'ok' });
    refresh({ silent: true });
    return 'uploaded';
  } catch (e) {
    if (interactive) toast(`백업 실패 · ${failureMessage(e)}`, { kind: 'err', ms: 4800 });
    return `error:${failureMessage(e)}`;
  }
}

export async function restoreNow() {
  if (!getToken()) {
    toast('먼저 Google 계정을 연결해 주세요.', { kind: 'warn' });
    return 'no-auth';
  }
  try {
    const file = await findFile();
    if (!file) {
      toast('Drive에 백업 파일이 아직 없어요. 먼저 백업해 주세요.', { kind: 'warn' });
      return 'empty';
    }
    const data = await downloadFile(file.id);
    const res = store.validateSave(data);
    if (!res.ok) throw new Error(res.errors[0] || '세이브 형식 오류');
    const s = res.summary;
    const ok = await askChoice(
      'Drive 백업을 이 기기에 불러올까요?',
      `Drive 저장 ${fmtTime(file.modifiedTime)} · 기록 ${s.days}일 · 도감 ${s.pokemon}마리 · 루틴 ${s.routines}개. 지금 이 기기 데이터를 덮어씁니다.`,
      [{ label: '불러오기(복원)', kind: 'primary', value: 'yes' }],
    );
    if (ok !== 'yes') return 'cancel';
    applyPayload(data);
    saveSyncConfig({ driveFileId: file.id, driveModifiedTime: file.modifiedTime, lastSyncAt: new Date().toISOString() });
    toast('☁️ Drive 백업을 불러왔어요', { kind: 'ok' });
    return 'restored';
  } catch (e) {
    toast(`불러오기 실패 · ${failureMessage(e)}`, { kind: 'err', ms: 4800 });
    return `error:${failureMessage(e)}`;
  }
}

/** 앱 진입/연결 시 Drive 최신 상태 확인 */
export async function checkDrive(opts = {}) {
  const interactive = !!opts.interactive;
  const c = syncConfig();
  if (!c || !c.enabled || !getToken()) return 'off';
  if (busy) return 'busy';
  busy = true;
  try {
    const file = await findFile();
    const st = getState();
    const action = planSync({
      remoteTime: file && file.modifiedTime,
      lastSyncAt: c.lastSyncAt,
      localSaved: st.meta.savedAt,
    });
    if (action === 'upload' || action === 'push') {
      const json = payloadText();
      const saved = file ? await updateOnDrive(file.id, json) : await createOnDrive(json);
      const now = new Date().toISOString();
      saveSyncConfig({ driveFileId: saved.id, driveModifiedTime: saved.modifiedTime || now, lastSyncAt: now });
      lastPushHash = hashOf(json);
      if (interactive) toast('☁️ 이 기기 세이브를 Drive에 올렸어요', { kind: 'ok' });
      refresh({ silent: true });
      return 'uploaded';
    }
    if (action === 'pull') {
      const data = await downloadFile(file.id);
      applyPayload(data);
      saveSyncConfig({ driveFileId: file.id, driveModifiedTime: file.modifiedTime, lastSyncAt: new Date().toISOString() });
      if (interactive) toast('☁️ Drive의 최신 세이브를 받았어요', { kind: 'ok' });
      return 'pulled';
    }
    if (action === 'conflict') {
      const choice = await askChoice(
        '동기화 충돌',
        `이 기기(${fmtTime(st.meta.savedAt)})와 Drive(${fmtTime(file.modifiedTime)})에 서로 다른 최근 저장이 있어요. 어느 쪽을 남길까요?`,
        [
          { label: 'Drive 백업으로 맞추기', kind: 'primary', value: 'pull' },
          { label: '이 기기 세이브로 덮어쓰기', kind: 'ghost', value: 'push' },
        ],
      );
      if (choice === 'pull') {
        const data = await downloadFile(file.id);
        applyPayload(data);
        saveSyncConfig({ driveFileId: file.id, driveModifiedTime: file.modifiedTime, lastSyncAt: new Date().toISOString() });
        toast('☁️ Drive 백업으로 맞췄어요', { kind: 'ok' });
        return 'pulled';
      }
      if (choice === 'push') return backupNow({ interactive: true });
      return 'cancel';
    }
    saveSyncConfig({ driveFileId: file.id, driveModifiedTime: file.modifiedTime });
    if (interactive) toast('☁️ 이미 최신 상태예요', { kind: 'ok' });
    refresh({ silent: true });
    return 'same';
  } catch (e) {
    if (interactive) toast(`동기화 실패 · ${failureMessage(e)}`, { kind: 'err', ms: 5200 });
    return `error:${failureMessage(e)}`;
  } finally {
    busy = false;
  }
}

/** 체크·소급·설정 변경 시 2.5초 뒤 조용히 백업(내용이 그대로면 건너뜀) */
export function onStateChanged() {
  const c = syncConfig();
  if (!c || !c.enabled || !c.autoSync || !getToken() || applyingRemote) return;
  clearTimeout(autoTimer);
  autoTimer = setTimeout(() => {
    const cc = syncConfig();
    if (!cc || !cc.enabled || !cc.autoSync || !getToken()) return;
    const json = payloadText();
    const h = hashOf(json);
    if (h === lastPushHash) return;
    findFile()
      .then((file) => {
        const cur = syncConfig();
        if (file && cur.lastSyncAt && new Date(file.modifiedTime).getTime() > new Date(cur.lastSyncAt).getTime() + 1000) {
          // 다른 기기가 먼저 Drive를 바꿨다 → 자동 업로드하지 않고 다음 확인/수동 동기화 때 물어본다
          return null;
        }
        return file ? updateOnDrive(file.id, json) : createOnDrive(json);
      })
      .then((saved) => {
        if (!saved) return;
        const now = new Date().toISOString();
        saveSyncConfig({ driveFileId: saved.id, driveModifiedTime: saved.modifiedTime || now, lastSyncAt: now });
        lastPushHash = h;
      })
      .catch(() => { /* 자동 백업 실패는 조용히 넘기고 다음 변경 때 다시 시도 */ });
  }, 2500);
}

/** 앱 진입 시(세션에 토큰이 남아 있으면) Drive 최신 상태 확인 */
export function initSync() {
  const c = syncConfig();
  if (!c || !c.enabled) return;
  if (!restoreToken()) return;
  setTimeout(() => { checkDrive({ interactive: false }); }, 1800);
}

export function syncStatusText() {
  const c = syncConfig();
  if (!c) return '';
  if (!c.enabled) return 'Drive 동기화 꺼짐 · 이 기기에만 저장';
  if (!connected()) return `마지막 백업 ${fmtTime(c.lastSyncAt)} · Google 연결 필요`;
  if (!c.lastSyncAt) return '연결됨 · 아직 백업 전';
  return `마지막 백업 ${fmtTime(c.lastSyncAt)} · Drive ${fmtTime(c.driveModifiedTime)}${c.autoSync ? ' · 자동' : ''}`;
}

export function lastSyncText() {
  const c = syncConfig();
  return c ? fmtTime(c.lastSyncAt) : '—';
}

export const __test = { planSync, buildMultipart, hashOf };
