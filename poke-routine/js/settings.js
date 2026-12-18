// settings.js — 설정 화면, 루틴 관리, 세이브 내보내기/불러오기
import { getState, refresh } from './context.js';
import * as game from './game.js';
import * as store from './store.js';
import * as lock from './lock.js';
import * as sync from './sync.js';
import * as shop from './shop.js';
import { $sel, $all, esc, daysLabel, WEEKDAYS, dateKey, formatDateLong } from './util.js';
import { toast, openSheet, closeSheet, confirmSheet } from './ui-kit.js';
import * as battle from './battle.js';
import { leaveBattleView } from './battle-ui.js';

const EMOJI_SET = ['💧', '🧘', '🚿', '📖', '🧹', '💊', '🏃', '🦷', '🛏️', '🍎', '🧴', '📝', '🎧', '🌱', '☀️', '🧺', '✅'];

const GROWTH_HINT = {
  relaxed: '하루 최대 40 XP — 2~3일에 1마리씩 천천히 키워요.',
  evolve: '하루 루틴을 모두 채우면 100 XP — 하루에 1마리를 도감에 등록해요.',
  fast: '하루 최대 200 XP — 잘 채우면 하루에 2마리까지 등록할 수 있어요.',
};

function state() { return getState(); }

/* ── 렌더 ───────────────────────────────────────── */
export function renderSettings() {
  const st = state();
  if (!st) return;

  const goal = $sel('#setGoal');
  if (goal && document.activeElement !== goal) goal.value = St(String(st.settings.dailyGoalCount || 0));

  const seg = $sel('#setGrowth');
  if (seg) {
    $all('button', seg).forEach((b) => b.setAttribute('aria-checked', b.dataset.mode === st.settings.growthMode ? 'true' : 'false'));
  }
  const hint = $sel('#growthHint');
  if (hint) hint.textContent = GROWTH_HINT[st.settings.growthMode] || GROWTH_HINT.evolve;

  const sound = $sel('#setSound');
  if (sound) sound.checked = st.settings.soundEnabled !== false;

  renderDexMilestoneBlock();
  renderBattleBlock();
  renderLockBlock();
  renderDriveBlock();
  renderRoutineList();

  const meta = $sel('#saveMeta');
  if (meta) {
    const saved = st.meta.savedAt ? new Date(st.meta.savedAt) : null;
    meta.textContent = saved
      ? `브라우저에 자동 저장 중 · 마지막 저장 ${saved.getHours()}:${String(saved.getMinutes()).padStart(2, '0')}`
      : '모든 변경은 이 브라우저에 자동 저장됩니다.';
  }

  const stat = $sel('#statLine');
  if (stat) {
    const days = game.totalRecordedDays(st);
    const dex = st.pokemon.pokedex.length;
    const shiny = st.pokemon.pokedex.filter((e) => e.isShiny).length;
    const cur = st.pokemon.current;
    const stats = game.dayStats(st, st.meta.activeDate);
    const xp = cur ? Math.round(game.liveXp(cur, st.meta.activeDate, stats.xpEarned)) : 0;
    stat.textContent = `기록 ${days}일 · 도감 ${dex}종(✨${shiny}) · 연속 ${game.streak(st)}일 · 현재 ${xp} XP`;
  }
}

function St(v) { return String(v); }

/* ⚔️ 배틀 설정 — 부모님 전용(.parent-only). 기본: 켜짐 · 목표 달성 시 · 2장 · 40🪙 · 연습 OFF */
function renderBattleBlock() {
  const st = state();
  if (!st) return;
  const sb = st.settings.battle || {};
  const enabled = $sel('#setBattleEnabled');
  if (enabled) enabled.checked = sb.enabled !== false;
  const modeBox = $sel('#setBattleMode');
  if (modeBox) {
    $all('button', modeBox).forEach((b) => b.setAttribute('aria-checked', b.dataset.mode === (sb.ticketMode === 'check' ? 'check' : 'goal') ? 'true' : 'false'));
  }
  const cap = Math.max(1, Math.min(5, Math.round(Number(sb.maxTickets) || 2)));
  const coinsCap = Math.max(0, Math.min(100, Math.round(Number(sb.dailyCoinCap) || 0)));
  const tEl = $sel('#setBattleTickets');
  if (tEl) tEl.textContent = String(cap);
  const cEl = $sel('#setBattleCap');
  if (cEl) cEl.textContent = String(coinsCap);
  const practice = $sel('#setBattlePractice');
  if (practice) practice.checked = !!sb.practice;
  const modeHint = $sel('#battleModeHint');
  if (modeHint) {
    modeHint.textContent = sb.ticketMode === 'check'
      ? `오늘 체크한 항목 1개마다 도전권 1장 (하루 최대 ${cap}장) · 지금 체크 ${battle.ticketInfo(st).checked}개`
      : `오늘 목표를 달성하면 도전권 ${cap}장이 열리고, 체크를 해제해 미달성이 되면 회수해요(이미 쓴 장은 제외).`;
  }
  const statusEl = $sel('#battleStatusLine');
  if (statusEl) {
    const ti = battle.ticketInfo(st);
    const b = st.battle || {};
    const badges = (b.badges || []).map((id) => ({ fire: '🔥', grass: '🌿', water: '💧', psychic: '🌙' }[id] || '')).join('') || '없음';
    const partyN = (b.party || []).length;
    statusEl.textContent = sb.enabled === false
      ? '배틀 기능이 꺼져 있어요 · 배지·전적은 보존됩니다'
      : `오늘 상태: 🎟 ${ti.remaining} / ${cap} 남음 · 배틀 코인 ${b.coinsToday || 0} / ${coinsCap}🪙 · 승리 ${b.winsToday || 0} · 패배 ${b.lossesToday || 0} · 배지 ${badges}${b.trophy ? ' + 👑 트로피' : ''} · 파티 ${partyN} / 6`;
  }
}

/** 배틀 설정 저장 — 부모님 잠금을 거친다 */
async function applyBattleSettings(patch, msg) {
  if (!(await lock.requireParent('배틀 설정은 부모님만 바꿀 수 있어요.'))) { renderSettings(); return false; }
  const st = state();
  st.settings.battle = store.makeBattleSettings({ ...(st.settings.battle || {}), ...patch });
  if (st.settings.battle.enabled === false) leaveBattleView();
  refresh();
  if (msg) toast(msg, { kind: 'ok', ms: 3000 });
  return true;
}

/* 도감 마일스톤 보너스 — 부모님이 단위(마리)와 보너스 코인을 정한다 */
function renderDexMilestoneBlock() {
  const st = state();
  if (!st) return;
  const cfg = shop.dexMilestoneConfig(st);
  const unitEl = $sel('#setDexUnit');
  if (unitEl && document.activeElement !== unitEl) unitEl.value = String(cfg.unit);
  const coinsEl = $sel('#setDexCoins');
  if (coinsEl && document.activeElement !== coinsEl) coinsEl.value = String(cfg.coins);
  $all('#dexUnitPresets [data-unit]').forEach((b) => b.setAttribute('aria-pressed', Number(b.dataset.unit) === cfg.unit ? 'true' : 'false'));
  $all('#dexCoinPresets [data-coins]').forEach((b) => b.setAttribute('aria-pressed', Number(b.dataset.coins) === cfg.coins ? 'true' : 'false'));
  const hint = $sel('#dexMilestoneHint');
  if (hint) {
    const count = shop.dexCount(st);
    if (cfg.coins <= 0) {
      hint.textContent = `지금은 꺼져 있어요. 코인을 1 이상으로 정하면 도감이 ${cfg.unit}마리 늘 때마다 보너스를 드려요. (지금 도감 ${count}마리)`;
    } else {
      hint.textContent = `지금 도감 ${count}마리 · 다음 보너스는 ${shop.nextDexMilestone(count, cfg.unit)}마리 달성 때 +${cfg.coins} 🪙 (${cfg.unit}마리마다)`;
    }
  }
}

function renderLockBlock() {
  const unlocked = lock.isUnlocked();
  const view = $sel('#settingsView');
  if (view) view.classList.toggle('is-locked', !unlocked);

  const status = $sel('#settingsLockStatus');
  if (status) {
    status.textContent = unlocked
      ? `🔓 부모님 모드${lock.remainingText() ? ` · ${lock.remainingText()} 남음` : ''}`
      : '🔒 부모님 잠금';
    status.classList.toggle('unlocked', unlocked);
  }
  const toggle = $sel('#btnLockToggle');
  if (toggle) toggle.textContent = unlocked ? '🔒 지금 잠그기' : '🔓 잠금 해제';
  const hint = $sel('#pinDefaultHint');
  if (hint) hint.hidden = !lock.isDefaultPin();
}

function renderDriveBlock() {
  const st = state();
  const c = st.sync || {};
  const enabled = $sel('#setSyncEnabled');
  if (enabled) enabled.checked = !!c.enabled;
  const auto = $sel('#setSyncAuto');
  if (auto) auto.checked = c.autoSync !== false;
  const cid = $sel('#setSyncClient');
  if (cid && document.activeElement !== cid) cid.value = sync.resolveClientId(c.clientId);
  const cidHint = $sel('#setSyncClientHint');
  if (cidHint) cidHint.hidden = !!c.clientId;

  const userBox = $sel('#driveUserBox');
  if (userBox) {
    const u = c.user;
    if (u && sync.connected()) {
      const initial = (u.name || u.email || 'G').slice(0, 1);
      userBox.innerHTML = `<div class="sync-user-card">
        <span class="sync-avatar" aria-hidden="true">${esc(initial)}</span>
        <div class="sync-user-text"><b>${esc(u.name || 'Google 사용자')}</b><span class="sub">${esc(u.email || '')}</span></div>
        <span class="badge ad">연결됨</span>
      </div>`;
    } else {
      userBox.innerHTML = '<p class="hint">아직 Google 계정을 연결하지 않았어요. 연결하면 이 기기 세이브를 Drive의 앱 전용 숨김 공간(<code>drive.appdata</code>)에 백업합니다.</p>';
    }
  }

  const meta = $sel('#driveMeta');
  if (meta) meta.textContent = sync.syncStatusText();
  const login = $sel('#btnDriveConnect');
  if (login) login.hidden = sync.connected();
  const logout = $sel('#btnDriveDisconnect');
  if (logout) logout.hidden = !sync.connected();
  const off = $sel('#driveOffHint');
  if (off) off.hidden = !!c.enabled;
  const body = $sel('#driveBody');
  if (body) body.classList.toggle('is-off', !c.enabled);
  ['btnDriveBackup', 'btnDriveRestore', 'btnDriveCheck'].forEach((id) => {
    const b = $sel(`#${id}`);
    if (b) b.disabled = !c.enabled;
  });
}

function renderRoutineList() {
  const st = state();
  const host = $sel('#routineList');
  if (!host) return;
  if (!st.routines.length) {
    host.innerHTML = '<p class="empty">고정 루틴이 없어요. <b>＋ 루틴 추가</b>로 만들어 보세요.</p>';
    return;
  }
  host.innerHTML = st.routines.map((r) => `
    <li class="rt-row ${r.active ? '' : 'off'}" data-rid="${r.id}">
      <span class="rt-emoji" aria-hidden="true">${esc(r.emoji || '✅')}</span>
      <div>
        <div class="rt-title">${esc(r.title)}</div>
        <div class="rt-meta">${r.deadline ? `마감 ${r.deadline}` : '마감 23:59'} · ${daysLabel(r.days)}${r.doubleXp ? ' · <span class="badge double">⭐ 2배</span>' : ''}${r.active ? '' : ' · <span class="off-tag">꺼짐</span>'}</div>
      </div>
      <button type="button" class="rt-btn" data-act="toggle" aria-label="${r.active ? '잠시 끄기' : '다시 켜기'}" title="${r.active ? '잠시 끄기' : '다시 켜기'}">${r.active ? '⏸' : '▶'}</button>
      <button type="button" class="rt-btn" data-act="edit" aria-label="수정" title="수정">✏️</button>
    </li>`).join('');
}

/* ── 루틴 편집 시트 ─────────────────────────────── */
export function openRoutineEditor(routineId) {
  const st = state();
  const routine = routineId ? st.routines.find((r) => r.id === routineId) : null;
  const isEdit = !!routine;
  let pickedEmoji = routine ? routine.emoji : '✅';
  let days = routine ? routine.days.slice() : [0, 1, 2, 3, 4, 5, 6];

  const wrap = document.createElement('div');
  wrap.className = 'sheet-body';
  wrap.innerHTML = `
    <div class="form-row">
      <label for="rtTitle">루틴 이름</label>
      <input class="input" id="rtTitle" type="text" maxlength="60" autocomplete="off" placeholder="예) 샤워 끝내기" value="${routine ? esc(routine.title) : ''}">
    </div>
    <div class="form-row">
      <span class="form-label">아이콘</span>
      <div class="emoji-pick" id="rtEmoji"></div>
    </div>
    <div class="form-row">
      <label for="rtDeadline">마감 시각 (비우면 23:59)</label>
      <div class="preset-row">
        <input class="input" id="rtDeadline" type="time" step="60" style="max-width:150px" value="${routine && routine.deadline ? routine.deadline : ''}">
        <button type="button" class="btn small" id="rtNoTime">시간 없음</button>
      </div>
      <div class="preset-row" id="rtPresets">
        <button type="button" data-t="08:00">08:00</button>
        <button type="button" data-t="12:00">12:00</button>
        <button type="button" data-t="18:00">18:00</button>
        <button type="button" data-t="21:00">21:00</button>
        <button type="button" data-t="23:59">23:59</button>
      </div>
      <small class="hint">마감 30분 전부터 <b>임박</b> 표시가 뜨고, 마감을 넘겨 체크하면 지각(70% XP)이 됩니다.</small>
    </div>
    <div class="form-row">
      <span class="form-label">반복 요일</span>
      <div class="day-pick" id="rtDays"></div>
      <div class="preset-row" style="margin-top:6px">
        <button type="button" data-preset="all">매일</button>
        <button type="button" data-preset="weekday">평일</button>
        <button type="button" data-preset="weekend">주말</button>
      </div>
    </div>
    <label class="checkbox-row"><input type="checkbox" id="rtDouble" ${routine && routine.doubleXp ? 'checked' : ''}> ⭐ 2배 XP <small class="hint">— 샤워하기처럼 어려운 항목은 체크 한 번에 두 배를 줘요</small></label>
    <label class="checkbox-row"><input type="checkbox" id="rtActive" ${!routine || routine.active ? 'checked' : ''}> 사용하기</label>
  `;

  const emojiHost = wrap.querySelector('#rtEmoji');
  for (const em of Array.from(new Set([pickedEmoji, ...EMOJI_SET]))) {
    const b = document.createElement('button');
    b.type = 'button';
    b.textContent = em;
    b.setAttribute('aria-pressed', em === pickedEmoji ? 'true' : 'false');
    b.addEventListener('click', () => {
      pickedEmoji = em;
      Array.from(emojiHost.children).forEach((c) => c.setAttribute('aria-pressed', c === b ? 'true' : 'false'));
    });
    emojiHost.appendChild(b);
  }

  const dayHost = wrap.querySelector('#rtDays');
  const dayButtons = [];
  for (let i = 0; i < 7; i += 1) {
    const b = document.createElement('button');
    b.type = 'button';
    b.textContent = WEEKDAYS[i];
    b.setAttribute('aria-pressed', days.includes(i) ? 'true' : 'false');
    b.addEventListener('click', () => {
      if (days.includes(i)) days = days.filter((d) => d !== i);
      else days = days.concat(i).sort((a, b2) => a - b2);
      b.setAttribute('aria-pressed', days.includes(i) ? 'true' : 'false');
    });
    dayButtons.push(b);
    dayHost.appendChild(b);
  }
  wrap.querySelectorAll('[data-preset]').forEach((b) => {
    b.addEventListener('click', () => {
      const p = b.dataset.preset;
      days = p === 'all' ? [0, 1, 2, 3, 4, 5, 6] : p === 'weekday' ? [1, 2, 3, 4, 5] : [0, 6];
      dayButtons.forEach((btn, i) => btn.setAttribute('aria-pressed', days.includes(i) ? 'true' : 'false'));
    });
  });
  wrap.querySelector('#rtNoTime').addEventListener('click', () => { wrap.querySelector('#rtDeadline').value = ''; });
  wrap.querySelector('#rtPresets').addEventListener('click', (ev) => {
    const b = ev.target.closest('button[data-t]');
    if (!b) return;
    wrap.querySelector('#rtDeadline').value = b.dataset.t;
  });

  const actions = [{ label: '취소', kind: 'ghost' }];
  if (isEdit) {
    actions.push({
      label: '삭제',
      kind: 'danger-text',
      onClick: async () => {
        const ok = await confirmSheet({
          title: '루틴을 삭제할까요?',
          message: `“${esc(routine.title)}” 루틴이 사라집니다. 지난 기록은 그대로 남아요.`,
          confirmText: '삭제',
          danger: true,
        });
        if (!ok) return false;
        game.deleteRoutine(state(), routine.id);
        refresh();
        toast('루틴을 삭제했어요', { kind: 'ok' });
        closeSheet();
        return true;
      },
    });
  }
  actions.push({
    label: isEdit ? '저장' : '추가',
    kind: 'primary',
    keepOpen: true,
    onClick: () => {
      const title = wrap.querySelector('#rtTitle').value.trim();
      if (!title) {
        toast('루틴 이름을 입력해 주세요.', { kind: 'warn' });
        wrap.querySelector('#rtTitle').focus();
        return false;
      }
      if (!days.length) {
        toast('반복할 요일을 하나 이상 골라 주세요.', { kind: 'warn' });
        return false;
      }
      const dl = wrap.querySelector('#rtDeadline').value || null;
      const active = wrap.querySelector('#rtActive').checked;
      const doubleXp = wrap.querySelector('#rtDouble').checked;
      if (isEdit) {
        game.updateRoutine(state(), { id: routine.id, title, emoji: pickedEmoji, deadline: dl, days, active, doubleXp });
      } else {
        game.addRoutine(state(), { title, emoji: pickedEmoji, deadline: dl, days, active, doubleXp });
      }
      closeSheet();
      refresh();
      toast(isEdit ? '루틴을 저장했어요' : '루틴을 추가했어요', { kind: 'ok' });
      return true;
    },
  });

  openSheet({
    title: isEdit ? '고정 루틴 수정' : '고정 루틴 추가',
    subtitle: '매일 자정에 오늘의 체크리스트로 자동 생성돼요.',
    content: wrap,
    actions,
  });
}

/* ── 내보내기 / 불러오기 ────────────────────────── */
function exportFileName() {
  return `poke-routine-save-${dateKey()}.json`;
}

function downloadJson() {
  const st = state();
  const text = store.exportJson(st);
  /* 안드로이드 앱에서는 WebView가 blob: 다운로드를 지원하지 않아 네이티브 저장 경로로 넘긴다 */
  const bridge = window.AndroidBridge;
  if (bridge && typeof bridge.saveTextFile === 'function') {
    try {
      bridge.saveTextFile(exportFileName(), text);
      return;
    } catch (e) { /* 실패하면 아래 브라우저 저장 경로로 */ }
  }
  try {
    const blob = new Blob([text], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = exportFileName();
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 2000);
    toast(`세이브 파일을 저장했어요 (${exportFileName()})`, { kind: 'ok', ms: 3200 });
  } catch (e) {
    toast('파일 저장에 실패했어요.', { kind: 'err' });
  }
}

async function copyJson() {
  const text = store.exportJson(state());
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text);
    } else {
      const ta = document.createElement('textarea');
      ta.value = text;
      ta.style.position = 'fixed';
      ta.style.opacity = '0';
      document.body.appendChild(ta);
      ta.select();
      document.execCommand('copy');
      ta.remove();
    }
    toast('세이브 JSON을 클립보드에 복사했어요', { kind: 'ok' });
  } catch (e) {
    toast('복사에 실패했어요. 파일로 내보내기를 써 주세요.', { kind: 'err' });
  }
}

function previewImport(text) {
  let raw;
  try {
    raw = JSON.parse(text);
  } catch (e) {
    toast('JSON을 읽지 못했어요. 형식을 확인해 주세요.', { kind: 'err' });
    return;
  }
  const res = store.validateSave(raw);
  if (!res.ok) {
    openSheet({
      title: '불러올 수 없어요',
      subtitle: '세이브 파일을 확인해 주세요.',
      content: `<div class="form-row"><ul style="font-size:.85rem;line-height:1.6">${res.errors.map((x) => `<li>· ${esc(x)}</li>`).join('')}</ul></div>`,
      actions: [{ label: '닫기', kind: 'ghost' }],
    });
    return;
  }
  const s = res.summary;
  const body = `
    <div class="summary-line"><span>포켓몬 ${s.pokemon}마리</span><span>기록 ${s.days}일치</span></div>
    <dl style="display:grid;grid-template-columns:auto 1fr;gap:4px 12px;font-size:.85rem;margin:0">
      <dt class="muted">루틴</dt><dd>${s.routines}개</dd>
      <dt class="muted">체크 항목</dt><dd>${s.items}개</dd>
      <dt class="muted">기간</dt><dd>${esc(s.dateRange)}</dd>
      <dt class="muted">현재 포켓몬</dt><dd>${s.hasCurrent ? '있음' : '없음'}</dd>
      <dt class="muted">코인·가방</dt><dd>🪙 ${s.coins || 0} · 아이템 ${s.bagItems || 0}개${s.shinyCharm ? ' · ✨ 부적 보유' : ''}</dd>
      <dt class="muted">스키마</dt><dd>v${s.version}</dd>
    </dl>
    <p class="sub">지금 브라우저에 저장된 데이터를 이 세이브로 <b>덮어씁니다</b>.</p>`;

  openSheet({
    title: '이 세이브로 불러올까요?',
    subtitle: '미리보기를 확인한 뒤 불러오세요.',
    content: body,
    actions: [
      { label: '취소', kind: 'ghost' },
      {
        label: '불러오기',
        kind: 'primary',
        onClick: () => {
          applyImported(res.normalized);
          toast('세이브를 불러왔어요', { kind: 'ok' });
        },
      },
    ],
  });
}

function applyImported(normalized) {
  const st = state();
  const today = dateKey();
  const keepSecurity = st.security;
  const keepSync = st.sync;
  normalized.meta.activeDate = today;
  Object.keys(st).forEach((k) => { delete st[k]; });
  Object.assign(st, normalized);
  /* 불러온 세이브가 부모님 잠금·동기화 설정을 덮어쓰지 않게 한다 */
  st.security = keepSecurity || st.security;
  st.sync = keepSync || st.sync;
  if (!st.dailyLogs[today]) st.dailyLogs[today] = game.buildLog(st, today);
  store.saveState(st);
  refresh();
}

/* ── 연결 ───────────────────────────────────────── */
export function bindSettings() {
  const goal = $sel('#setGoal');
  if (goal) {
    goal.addEventListener('change', () => {
      if (!lock.isUnlocked()) return;
      const st = state();
      const v = Math.max(0, Math.min(30, Math.round(Number(goal.value) || 0)));
      goal.value = String(v);
      st.settings.dailyGoalCount = v;
      refresh();
      toast(v ? `오늘 목표를 ${v}개로 설정했어요` : '오늘 목표를 체크리스트 전체로 되돌렸어요', { kind: 'ok' });
    });
  }

  const seg = $sel('#setGrowth');
  if (seg) {
    seg.addEventListener('click', (e) => {
      const b = e.target.closest('button[data-mode]');
      if (!b || !lock.isUnlocked()) return;
      const st = state();
      st.settings.growthMode = b.dataset.mode;
      refresh();
      toast(GROWTH_HINT[st.settings.growthMode] || '', { kind: 'ok', ms: 3200 });
    });
  }

  const sound = $sel('#setSound');
  if (sound) {
    sound.addEventListener('change', () => {
      state().settings.soundEnabled = sound.checked;
      refresh();
    });
  }

  /* ── ⚔️ 배틀 설정 (부모님 전용) ── */
  const bEnabled = $sel('#setBattleEnabled');
  if (bEnabled) {
    bEnabled.addEventListener('change', async () => {
      const on = bEnabled.checked;
      if (!(await applyBattleSettings({ enabled: on }, on ? '배틀 기능을 켰어요' : '배틀 기능을 껐어요. 배지·전적은 보존됩니다'))) renderBattleBlock();
    });
  }
  const bMode = $sel('#setBattleMode');
  if (bMode) {
    bMode.addEventListener('click', async (e) => {
      const b = e.target.closest('button[data-mode]');
      if (!b) return;
      const mode = b.dataset.mode === 'check' ? 'check' : 'goal';
      if (!(await applyBattleSettings({ ticketMode: mode }, mode === 'check' ? '도전권을 체크 1개당 1장으로 바꿨어요' : '도전권을 목표 달성 시 지급으로 바꿨어요'))) renderBattleBlock();
    });
  }
  const bSteps = $sel('#battleSettingsBlock');
  if (bSteps) {
    bSteps.addEventListener('click', async (e) => {
      const b = e.target.closest('button[data-bstep]');
      if (!b) return;
      const st = state();
      const cur = st.settings.battle || {};
      const delta = Number(b.dataset.delta) || 0;
      if (b.dataset.bstep === 'ticket') {
        const next = Math.max(1, Math.min(5, Math.round(Number(cur.maxTickets) || 2) + Math.sign(delta)));
        if (next === Math.round(Number(cur.maxTickets) || 2)) return;
        await applyBattleSettings({ maxTickets: next }, `하루 최대 도전권을 ${next}장으로 설정했어요`);
      } else if (b.dataset.bstep === 'cap') {
        const next = Math.max(0, Math.min(100, Math.round((Number(cur.dailyCoinCap) || 0) / 10) * 10 + delta));
        if (next === (Number(cur.dailyCoinCap) || 0)) return;
        await applyBattleSettings({ dailyCoinCap: next }, next === 0 ? '하루 배틀 코인 상한을 0으로 — 보상 없는 재미 모드예요' : `하루 배틀 코인 상한을 ${next}🪙로 설정했어요`);
      }
    });
  }
  const bPractice = $sel('#setBattlePractice');
  if (bPractice) {
    bPractice.addEventListener('change', async () => {
      const on = bPractice.checked;
      if (!(await applyBattleSettings({ practice: on }, on ? '연습 모드를 허용했어요 — 로비에 연습 카드가 나타납니다' : '연습 모드를 껐어요'))) renderBattleBlock();
    });
  }

  /* ── 도감 마일스톤 보너스 설정 — 부모님만 바꿀 수 있다 ── */
  const DEX_PARENT_MSG = '도감 마일스톤 보너스 설정은 부모님만 바꿀 수 있어요.';
  const applyDexMilestone = async (opts) => {
    if (!(await lock.requireParent(DEX_PARENT_MSG))) { renderSettings(); return; }
    const cfg = shop.setDexMilestoneSettings(state(), opts);
    refresh();
    toast(cfg.coins > 0
      ? `도감 ${cfg.unit}마리마다 +${cfg.coins} 🪙 보너스로 설정했어요`
      : '도감 마일스톤 보너스를 껐어요', { kind: 'ok', ms: 3200 });
  };
  const dexUnit = $sel('#setDexUnit');
  if (dexUnit) {
    dexUnit.addEventListener('change', () => {
      const raw = dexUnit.value.trim();
      const v = Number(raw);
      if (!raw || !Number.isFinite(v)) { renderDexMilestoneBlock(); return; }
      applyDexMilestone({ unit: v });
    });
  }
  const dexCoins = $sel('#setDexCoins');
  if (dexCoins) {
    dexCoins.addEventListener('change', () => {
      const raw = dexCoins.value.trim();
      const v = Number(raw);
      if (!raw || !Number.isFinite(v)) { renderDexMilestoneBlock(); return; }
      applyDexMilestone({ coins: v });
    });
  }
  const dexUnitPresets = $sel('#dexUnitPresets');
  if (dexUnitPresets) {
    dexUnitPresets.addEventListener('click', (e) => {
      const b = e.target.closest('button[data-unit]');
      if (!b) return;
      applyDexMilestone({ unit: Number(b.dataset.unit) });
    });
  }
  const dexCoinPresets = $sel('#dexCoinPresets');
  if (dexCoinPresets) {
    dexCoinPresets.addEventListener('click', (e) => {
      const b = e.target.closest('button[data-coins]');
      if (!b) return;
      applyDexMilestone({ coins: Number(b.dataset.coins) });
    });
  }

  const addRoutine = $sel('#btnAddRoutine');
  if (addRoutine) addRoutine.addEventListener('click', async () => {
    if (!(await lock.requireParent('고정 루틴을 바꾸려면 부모님 비밀번호가 필요해요.'))) return;
    openRoutineEditor(null);
  });

  const defaults = $sel('#btnDefaultRoutines');
  if (defaults) defaults.addEventListener('click', async () => {
    if (!(await lock.requireParent('기본 체크리스트를 적용하려면 부모님 비밀번호가 필요해요.'))) return;
    const st = state();
    const ok = await confirmSheet({
      title: '기본 체크리스트 5개를 적용할까요?',
      message: '지금 고정 루틴을 <b>아침에 일찍 일어나기·수학 1 페이지·영어(라즈) 1권·줄넘기 20회·샤워하기</b> 5개로 바꾸고 오늘 체크리스트도 새로 만듭니다. 지난 기록은 그대로 남아요.',
      confirmText: '적용',
    });
    if (!ok) return;
    const n = game.applyDefaultRoutines(st);
    refresh();
    toast(`기본 체크리스트 ${n}개를 적용했어요`, { kind: 'ok' });
  });

  const lockToggle = $sel('#btnLockToggle');
  if (lockToggle) {
    lockToggle.addEventListener('click', async () => {
      if (lock.isUnlocked()) lock.lockNow();
      else await lock.promptUnlock('루틴·성장·동기화·세이브는 부모님만 바꿀 수 있어요.');
    });
  }
  const changePin = $sel('#btnChangePin');
  if (changePin) {
    changePin.addEventListener('click', async () => {
      if (!(await lock.requireParent('비밀번호를 바꾸려면 먼저 잠금을 풀어 주세요.'))) return;
      lock.openPinChange();
    });
  }

  /* ── Google Drive 동기화 ── */
  const syncEnabled = $sel('#setSyncEnabled');
  if (syncEnabled) {
    syncEnabled.addEventListener('change', () => {
      sync.saveSyncConfig({ enabled: syncEnabled.checked });
      refresh();
      toast(syncEnabled.checked
        ? 'Drive 동기화를 켜 두었어요. 아래에서 Google 계정을 연결해 주세요.'
        : 'Drive 동기화를 껐어요. 이 기기에만 저장합니다.', { kind: 'ok', ms: 3400 });
    });
  }
  const syncAuto = $sel('#setSyncAuto');
  if (syncAuto) {
    syncAuto.addEventListener('change', () => {
      sync.saveSyncConfig({ autoSync: syncAuto.checked });
      refresh();
      toast(syncAuto.checked ? '바뀔 때마다 자동으로 Drive에 백업해요' : '자동 백업을 껐어요. ‘지금 백업’으로 직접 올릴 수 있어요.', { kind: 'ok' });
    });
  }

  const syncClient = $sel('#setSyncClient');
  if (syncClient) {
    syncClient.addEventListener('change', () => {
      const v = syncClient.value.trim();
      const custom = v && v !== sync.DEFAULT_CLIENT_ID;
      if (custom && !/\.apps\.googleusercontent\.com$/i.test(v)) {
        toast('Client ID는 보통 …apps.googleusercontent.com으로 끝나요. 그래도 저장했어요.', { kind: 'warn', ms: 3600 });
      }
      sync.saveSyncConfig({ clientId: v === sync.DEFAULT_CLIENT_ID ? '' : v });
      refresh();
      sync.preload();
    });
  }

  const driveConnect = $sel('#btnDriveConnect');
  if (driveConnect) driveConnect.addEventListener('click', () => { sync.googleConnect(); });
  const driveDisconnect = $sel('#btnDriveDisconnect');
  if (driveDisconnect) {
    driveDisconnect.addEventListener('click', async () => {
      const ok = await confirmSheet({
        title: 'Google 연결을 해제할까요?',
        message: '이 기기의 Drive 동기화만 끓니다. <b>Drive에 백업한 세이브는 그대로 남아 있어요.</b>',
        confirmText: '해제',
      });
      if (ok) sync.disconnect();
    });
  }
  const driveCheck = $sel('#btnDriveCheck');
  if (driveCheck) driveCheck.addEventListener('click', async () => {
    await sync.checkDrive({ interactive: true });
    refresh();
  });
  const driveBackup = $sel('#btnDriveBackup');
  if (driveBackup) driveBackup.addEventListener('click', async () => {
    await sync.backupNow({ interactive: true });
    refresh();
  });
  const driveRestore = $sel('#btnDriveRestore');
  if (driveRestore) driveRestore.addEventListener('click', async () => {
    await sync.restoreNow();
    refresh();
  });

  const list = $sel('#routineList');
  if (list) {
    list.addEventListener('click', async (e) => {
      const row = e.target.closest('[data-rid]');
      if (!row) return;
      if (!(await lock.requireParent('고정 루틴을 바꾸려면 부모님 비밀번호가 필요해요.'))) return;
      const act = e.target.closest('[data-act]');
      const st = state();
      const r = st.routines.find((x) => x.id === row.dataset.rid);
      if (!r) return;
      if (!act || act.dataset.act === 'edit') {
        openRoutineEditor(r.id);
      } else if (act.dataset.act === 'toggle') {
        game.updateRoutine(st, { id: r.id, active: !r.active });
        refresh();
      }
    });
  }

  const expFile = $sel('#btnExportFile');
  if (expFile) expFile.addEventListener('click', downloadJson);
  const expClip = $sel('#btnExportClip');
  if (expClip) expClip.addEventListener('click', copyJson);

  const impFile = $sel('#btnImportFile');
  const fileInput = $sel('#importFile');
  if (impFile && fileInput) {
    impFile.addEventListener('click', () => fileInput.click());
    fileInput.addEventListener('change', () => {
      const f = fileInput.files && fileInput.files[0];
      if (!f) return;
      const reader = new FileReader();
      reader.onload = () => previewImport(String(reader.result || ''));
      reader.onerror = () => toast('파일을 읽지 못했어요.', { kind: 'err' });
      reader.readAsText(f);
      fileInput.value = '';
    });
  }

  const impText = $sel('#btnImportText');
  if (impText) {
    impText.addEventListener('click', () => {
      const ta = document.createElement('textarea');
      ta.className = 'input';
      ta.style.minHeight = '180px';
      ta.style.fontFamily = 'ui-monospace,SFMono-Regular,Menlo,monospace';
      ta.style.fontSize = '.78rem';
      ta.style.padding = '10px';
      ta.placeholder = '{ "version": 1, ... }';
      openSheet({
        title: '붙여넣기로 불러오기',
        subtitle: '내보낸 세이브 JSON을 붙여넣고 <b>미리보기</b>를 누르세요.',
        content: ta,
        actions: [
          { label: '취소', kind: 'ghost' },
          {
            label: '미리보기',
            kind: 'primary',
            onClick: () => {
              const text = ta.value.trim();
              if (!text) { toast('JSON을 붙여넣어 주세요.', { kind: 'warn' }); return false; }
              closeSheet();
              setTimeout(() => previewImport(text), 120);
              return true;
            },
          },
        ],
      });
    });
  }

  const reset = $sel('#btnReset');
  if (reset) {
    reset.addEventListener('click', async () => {
      if (!(await lock.requireParent('모든 데이터를 초기화하려면 부모님 비밀번호가 필요해요.'))) return;
      const ok = await confirmSheet({
        title: '모든 데이터를 초기화할까요?',
        message: '루틴·기록·도감과 <b>부모님 비밀번호·동기화 설정</b>이 모두 사라지고 처음 상태(비밀번호 0000)로 돌아갑니다. 되돌릴 수 없으니 먼저 <b>파일로 내보내기</b>를 권해요.',
        confirmText: '초기화',
        danger: true,
      });
      if (!ok) return;
      store.clearSave();
      const fresh = store.createDefaultState();
      game.ensureTodayLog(fresh, fresh.meta.activeDate);
      const st = state();
      Object.keys(st).forEach((k) => { delete st[k]; });
      Object.assign(st, fresh);
      store.saveState(st);
      refresh();
      toast('처음 상태로 초기화했어요', { kind: 'ok' });
    });
  }
}
