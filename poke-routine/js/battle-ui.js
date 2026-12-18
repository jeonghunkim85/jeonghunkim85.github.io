// battle-ui.js — 배틀 로비 · 파티 편성 · 배틀 화면 · 교체 패널 · 결과 화면 (v1.6.1 · SP 기력)
// 규칙·계산은 js/battle.js(순수 로직), 여기서는 화면과 연출만 다룬다.
import { getState, refresh } from './context.js';
import * as battle from './battle.js';
import * as api from './api.js';
import * as store from './store.js';
import { $sel, $all, esc, dateKey } from './util.js';
import { toast, openSheet, closeSheet, loadSprite, confirmSheet } from './ui-kit.js';
import { sfx } from './fx.js';

const TYPE_ICON = {
  normal: '⭐', fire: '🔥', water: '💧', electric: '⚡', grass: '🌿', ice: '🧊', fighting: '🥊', poison: '☠️',
  ground: '⛰️', flying: '🪽', psychic: '🔮', bug: '🐛', rock: '🪨', ghost: '👻', dragon: '🐉', dark: '🌑',
  steel: '⚙️', fairy: '✨',
};
const TIER_ICON = { gym: '🥊', champion: '👑', practice: '🎈' };
const TIER_SUB = {
  gym: '오늘의 관장 3마리 · 앞 3마리 출전 · 승리 +15🪙 · 첫 승리 배지',
  champion: '루틴 마스터 6마리 · 내 파티 전부 · 승리 +25🪙 · 첫 승리 트로피',
  practice: '연습 3:3 · 도전권 0 · 보상 0 · 상대가 쓸 기술을 예고해요',
};
const SPEED_DELAY = {
  move: 420, damage: 780, faint: 700, guard: 900, switch: 520, send: 520, skip: 500, wake: 500,
  residual: 760, heal: 640, boost: 640, ailment: 640, end: 0, noeffect: 500, miss: 500, fail: 500, nopp: 400,
  spend: 300, sp: 380, nosp: 420,
};

const bs = {
  tier: 'gym',
  session: null,
  sessionMeta: null,
  result: null,
  animating: false,
  busy: false,
  speed: '1',
  dexFilter: 'all',
  logText: '',
  lastHit: null,
  preload: false,
};
let nav = { setView: () => {} };

/* ── 종 정보 캐시(로비 표시용) ──────────────────── */
const infoMemo = new Map();       // pokedex key → {id, types, stats(base), moves4, rarity, fallback}
const rarityMemo = new Map();     // pokedex key → rarity key
const rarityAsked = new Set();
const infoPending = new Set();
let rerenderTimer = 0;

function state() { return getState(); }
function isBattleView() { return document.body && document.body.dataset.view === 'battle'; }
function scheduleRender() {
  clearTimeout(rerenderTimer);
  rerenderTimer = setTimeout(() => { if (isBattleView() && !bs.session) renderBattle(); }, 60);
}
function sleep(ms) { return new Promise((r) => setTimeout(r, ms)); }

function baseStatsOf(stats) { return battle.baseStatsOf(stats); }

async function loadEntryInfo(entry, opts = {}) {
  if (!entry) return null;
  const key = entry.key;
  const cached = infoMemo.get(key);
  if (cached && !cached.fallback && !opts.force) return cached;
  if (cached && cached.fallback && !opts.force) return cached;
  const id = entry.speciesId;
  try {
    const [p, sp] = await Promise.all([
      api.battleInfo(id),
      api.species(id).catch(() => null),
    ]);
    const rarity = sp ? api.getSpeciesRarity(sp).key : 'common';
    rarityMemo.set(key, rarity);
    const info = {
      id,
      types: p.types,
      stats: baseStatsOf(p.stats),
      moves4: p.moves4 && p.moves4.length ? p.moves4 : battle.fallbackMoves(p.types || ['normal']),
      rarity,
      fallback: false,
    };
    infoMemo.set(key, info);
    return info;
  } catch (e) {
    const fb = battle.makeFallbackInfo(entry);
    infoMemo.set(key, fb);
    return fb;
  }
}

function infoOf(entry) { return entry ? (infoMemo.get(entry.key) || null) : null; }

function ensureRarity(entry) {
  if (!entry || rarityMemo.has(entry.key) || rarityAsked.has(entry.key)) return;
  rarityAsked.add(entry.key);
  api.species(entry.speciesId).then((sp) => {
    rarityMemo.set(entry.key, api.getSpeciesRarity(sp).key);
    scheduleRender();
  }).catch(() => { rarityMemo.set(entry.key, 'common'); scheduleRender(); });
}

function rarityOf(entry) {
  const info = infoOf(entry);
  return (info && info.rarity) || rarityMemo.get(entry.key) || null;
}

/* ── 작은 HTML 조각 ─────────────────────────────── */
function typeChips(types, small) {
  return (types || []).map((t) => `<span class="type-tag type-chip ${t}${small ? ' sm' : ''}">${TYPE_ICON[t] || ''} ${esc(api.TYPE_KO[t] || t)}</span>`).join('');
}
function spriteImg(speciesId, shiny, name, cls = '') {
  if (!speciesId) return '';
  return `<img class="${cls}" alt="${esc(name || '')}" loading="lazy" decoding="async" data-sprite-id="${Number(speciesId)}" data-sprite-shiny="${shiny ? 1 : 0}" data-sprite-name="${esc(name || '')}">`;
}
function applySprites(scope) {
  $all('img[data-sprite-id]', scope || document).forEach((img) => {
    const id = Number(img.dataset.spriteId);
    if (!id) return;
    loadSprite(img, api.spriteChain(id, img.dataset.spriteShiny === '1'), img.dataset.spriteName || '');
  });
}
function hpPct(mon) { return Math.max(0, Math.min(100, Math.round((mon.hp / Math.max(1, mon.maxHp)) * 100))); }
function hpColorClass(pct) { return pct > 50 ? 'hp-high' : pct > 20 ? 'hp-mid' : 'hp-low'; }
function hpBarHTML(mon) {
  const pct = hpPct(mon);
  return `<div class="hp-bar" role="progressbar" aria-valuemin="0" aria-valuemax="100" aria-valuenow="${pct}"><i class="${hpColorClass(pct)}" style="width:${pct}%"></i></div>`;
}
function ballsHTML(party, activeIdx, isOpp) {
  return `<span class="balls" aria-label="${isOpp ? '상대' : '내'} 파티 ${party.length}마리">${party.map((m, i) => {
    const cls = m.fainted ? 'off' : (i === activeIdx ? 'on active' : 'on');
    return `<i class="ball ${cls}"></i>`;
  }).join('')}</span>`;
}
function statusEffectText(rec) {
  const e = rec.e || {};
  if (e.heal) return `체력 ${e.heal}% 회복`;
  if (e.boost) {
    return Object.entries(e.boost).map(([k, v]) => `${battle.STAT_KO[k]} ${v > 0 ? `↑${v > 1 ? v : ''}` : ''}`.trim()).join(' · ');
  }
  if (e.ailment) return `${battle.AILMENT_KO[e.ailment]} 상태`;
  return '효과 없음';
}
function moveNameOf(name) {
  const rec = battle.getData().moves[name];
  return rec ? rec.k : name;
}

/* 상대 1마리 기준 그 몬스터의 최고 기술(상성 배지 힌트) */
function bestMoveForMon(mon, target) {
  let best = null;
  (mon.moves || []).forEach((slot) => {
    const rec = battle.getData().moves[slot.n];
    if (!rec || slot.pp <= 0) return;
    if (rec.c === 'status') {
      if (!best && rec.e) best = { n: slot.n, rec, eff: 1, score: 0.5, status: true };
      return;
    }
    const eff = battle.effAgainst(rec.t, target.types);
    const score = eff * (Number(rec.p) || 0);
    if (!best || best.status || score > best.score) best = { n: slot.n, rec, eff, score, status: false };
  });
  return best;
}

function bestHintForInfo(info, target) {
  if (!info || !target) return '';
  let best = null;
  for (const n of info.moves4 || []) {
    const rec = battle.getData().moves[n];
    if (!rec) continue;
    if (rec.c === 'status') { if (!best && rec.e) best = { n, rec, eff: 1, status: true, score: 0.5 }; continue; }
    const eff = battle.effAgainst(rec.t, target.types);
    const score = eff * (Number(rec.p) || 0);
    if (!best || best.status || score > best.score) best = { n, rec, eff, score, status: false };
  }
  if (!best) return '';
  const badge = battle.effBadge(best.eff, { status: best.status });
  return `${esc(best.rec.k)} ${badge.icon} ${badge.label}`;
}

/* ── 공통 헤더 ──────────────────────────────────── */
function lobbyHeaderHTML(st, ti) {
  const sb = st.settings.battle || {};
  const modeText = ti.mode === 'check'
    ? `오늘 체크 ${ti.checked}개 → 도전권 ${ti.remaining}장 남음`
    : `오늘 목표 ${ti.goalAchieved ? '달성 ✓' : '미달성'} → 도전권 ${ti.remaining}장 남음`;
  return `<div class="bt-lobby-head">
    <div class="head-text">
      <h2 id="battleTitle">⚔️ 배틀 · 파티 편성</h2>
      <p class="sub">${esc(st.meta.activeDate)} · ${modeText}${sb.ticketMode === 'check' ? ' · 체크 1개당 1장' : ''}</p>
    </div>
    <div class="bt-head-chips">
      <span class="pill ticket-pill ${ti.remaining > 0 ? 'has-ticket' : ''}" title="오늘 남은 도전권">🎟 <b>${ti.remaining}</b> / ${ti.cap}</span>
      <span class="pill shop-pill"><span aria-hidden="true">🪙</span> ${Math.max(0, Math.round(Number(st.coins) || 0))}</span>
      <button type="button" class="btn ghost close-view" data-bt-close>닫기</button>
    </div>
  </div>`;
}

/* ── 로비 · 파티 편성 ───────────────────────────── */
function renderLobby() {
  const root = $sel('#battleRoot');
  if (!root) return;
  const st = state();
  if (!st) return;
  const sb = st.settings.battle || {};
  const ti = battle.ticketInfo(st);
  const cast = st.battle || { party: [], badges: [], trophy: false };
  const pokedex = st.pokemon.pokedex || [];
  const byKey = new Map(pokedex.map((e) => [e.key, e]));
  const partyKeys = (cast.party || []).filter((k) => byKey.has(k)).slice(0, 6);
  const opps = {
    gym: battle.pickOpponent(st.meta.activeDate, 'gym'),
    champion: battle.pickOpponent(st.meta.activeDate, 'champion'),
    practice: battle.pickOpponent(st.meta.activeDate, 'practice'),
  };
  const tier = bs.tier;
  if (tier === 'practice' && !sb.practice) bs.tier = 'gym';
  const selTier = bs.tier;
  const selOpp = opps[selTier];
  const selLead = selOpp && selOpp.party && selOpp.party[0] ? selOpp.party[0] : null;

  /* ── 난이도 카드 ── */
  const rewardLine = (t) => {
    if (t === 'gym') return battle.REWARDS.gym.win;
    if (t === 'champion') return battle.REWARDS.champion.win;
    return 0;
  };
  const gymOpp = opps.gym.opponent;
  const champOpp = opps.champion.opponent;
  const pracOpp = opps.practice.opponent;
  const tierCard = (t, title, sub, opp, extraCls = '', disabled = false) => {
    const on = selTier === t && !disabled;
    return `<button type="button" class="tier-card ${on ? 'is-on' : ''} ${extraCls}" data-bt-tier="${t}" ${disabled ? 'disabled' : ''} aria-pressed="${on}">
      <span class="tier-check" aria-hidden="true">${on ? '✓' : ''}</span>
      <span class="tier-title">${TIER_ICON[t]} ${title}</span>
      <span class="tier-sub">${sub}</span>
      <span class="tier-opp">${opp ? `${esc(opp.emoji || '')} ${esc(opp.name)} — ${opp.party.map((p) => esc(p.name)).join(' · ')}` : ''}</span>
    </button>`;
  };
  const gymOwned = gymOpp && cast.badges.includes(gymOpp.badge);
  const gymSub = `관장전 3:3 · 승리 +${battle.REWARDS.gym.win}🪙 · ${gymOwned ? '배지 보유 ✓' : '첫 승리 배지'}`;
  const champSub = `챔피언전 6:6 · 승리 +${battle.REWARDS.champion.win}🪙 · ${cast.trophy ? '트로피 보유 ✓' : '첫 승리 트로피'}`;
  const practiceCard = sb.practice
    ? tierCard('practice', '연습 모드 3:3', '도전권 0 · 보상 0 · 기술 예고', pracOpp, 'tier-practice')
    : `<div class="tier-card tier-practice is-locked" aria-disabled="true">
        <span class="tier-title">🎈 연습 모드 — OFF</span>
        <span class="tier-sub">부모님 설정에서 켜면 여기에 나타나요. 도전권 0 · 보상 0 · 상대 기술 예고.</span>
        <span class="tier-opp">🔒 부모님 설정 &gt; 배틀 &gt; 연습 모드 허용 (기본 OFF)</span>
      </div>`;

  /* ── 내 파티 6칸 ── */
  const slots = [];
  for (let i = 0; i < 6; i += 1) {
    const key = partyKeys[i];
    const entry = key ? byKey.get(key) : null;
    if (!entry) {
      slots.push(`<button type="button" class="party-slot empty" data-bt-add="1" aria-label="빈 칸 — 도감에서 추가">
        <span class="slot-plus" aria-hidden="true">＋</span><small>도감에서 추가</small></button>`);
      continue;
    }
    const info = infoOf(entry);
    const stats = info ? battle.buildStats(info.stats, entry.nature || '성실', info.rarity || 'common') : null;
    const hint = bestHintForInfo(info, selLead);
    slots.push(`<div class="party-slot" data-slot="${i}">
      <span class="slot-no">${i + 1}</span>
      ${spriteImg(entry.speciesId, entry.isShiny, entry.name, 'slot-sprite')}
      <div class="slot-main">
        <div class="slot-name">${esc(entry.name)}${entry.isShiny ? ' <span aria-hidden="true">✨</span>' : ''}
          <span class="rar-badge rar-${info ? info.rarity : (rarityOf(entry) || 'common')}">${rarityLabel(info ? info.rarity : rarityOf(entry))}</span></div>
        <div class="slot-types">${info ? typeChips(info.types, true) : '<span class="type-chip sm">타입 …</span>'}</div>
        ${stats ? `<div class="slot-stats">❤${stats.hp} ⚔${stats.atk} ✦${stats.spa} ⚡${stats.spe}</div>` : '<div class="slot-stats muted">정보 불러오는 중…</div>'}
        ${hint ? `<div class="slot-hint">${hint}</div>` : ''}
      </div>
      <div class="slot-btns">
        <button type="button" class="slot-btn" data-bt-up="${i}" aria-label="${esc(entry.name)} 위로" ${i === 0 ? 'disabled' : ''}>▲</button>
        <button type="button" class="slot-btn" data-bt-down="${i}" aria-label="${esc(entry.name)} 아래로" ${i === partyKeys.length - 1 ? 'disabled' : ''}>▼</button>
        <button type="button" class="slot-btn danger" data-bt-remove="${i}" aria-label="${esc(entry.name)} 파티에서 빼기">✕</button>
      </div>
    </div>`);
  }

  /* ── 도감 그리드 ── */
  const filters = [
    ['all', '전체'], ['common', '일반'], ['uncommon', '고급'], ['rare', '희귀'], ['legendary', '전설'], ['mythical', '환상'], ['shiny', '✨ 이로치'],
  ];
  const filtered = pokedex.filter((e) => {
    if (bs.dexFilter === 'all') return true;
    if (bs.dexFilter === 'shiny') return e.isShiny;
    return rarityOf(e) === bs.dexFilter;
  }).sort((a, b) => (a.dexNo || 0) - (b.dexNo || 0));
  const dexCards = filtered.map((e) => {
    const inParty = partyKeys.includes(e.key);
    const info = infoOf(e);
    const stats = info ? battle.buildStats(info.stats, e.nature || '성실', info.rarity || 'common') : null;
    return `<button type="button" class="dex-pick ${inParty ? 'is-in' : ''}" data-bt-dex="${esc(e.key)}" aria-pressed="${inParty}" aria-label="${esc(e.name)} ${inParty ? '파티에서 빼기' : '파티에 넣기'}">
      ${spriteImg(e.speciesId, e.isShiny, e.name, 'dp-sprite')}
      <span class="dp-name">${esc(e.name)}${e.isShiny ? ' ✨' : ''}</span>
      <span class="dp-types">${info ? typeChips(info.types, true) : `<span class="rar-badge rar-${rarityOf(e) || 'common'}">${rarityLabel(rarityOf(e))}</span>`}</span>
      ${stats ? `<span class="dp-stats">❤${stats.hp} ⚔${stats.atk} ✦${stats.spa}</span>` : ''}
      ${inParty ? '<span class="dp-check" aria-hidden="true">✓</span>' : ''}
    </button>`;
  }).join('');

  /* ── 하단 요약 ── */
  const leadCount = selTier === 'champion' ? 6 : 3;
  const starters = partyKeys.slice(0, leadCount).map((k) => byKey.get(k)).filter(Boolean);
  const starterNames = starters.map((e) => `${e.name}${e.isShiny ? ' ✨' : ''}`).join(' · ') || '없음';
  const hintParts = starters.map((e) => `${esc(e.name)} — ${bestHintForInfo(infoOf(e), selLead) || '상성 계산 중…'}`);
  const selStartable = selTier === 'practice' ? !!sb.practice : ti.remaining > 0;
  const startLabel = selTier === 'gym' ? '🏁 관장전 시작' : selTier === 'champion' ? '🏁 챔피언전 시작' : '🏁 연습 시작';
  const startSub = selTier === 'practice' ? '도전권 0장 · 보상 없음' : '🎟 도전권 1장 사용';
  const noTicketMsg = sb.ticketMode === 'check'
    ? '오늘 체크한 항목 수만큼 도전권이 생겨요! (체크 1개 = 🎟 1장)'
    : `오늘 목표를 달성하면 도전권 ${ti.cap}장이 열려요!`;
  const noDex = !pokedex.length;

  root.innerHTML = `
    ${lobbyHeaderHTML(st, ti)}
    ${noDex ? '<div class="bt-notice">🥚 도감이 비어 있어요. 알이 부화하면 배틀할 수 있어요!</div>' : ''}
    ${!noDex && ti.remaining <= 0 && selTier !== 'practice' ? `<div class="bt-notice warn">🎟 ${noTicketMsg}</div>` : ''}
    <div class="battle-tiers" role="group" aria-label="난이도 선택">
      ${tierCard('gym', '관장전 3:3', gymSub, gymOpp)}
      ${tierCard('champion', '챔피언전 6:6', champSub, champOpp)}
      ${practiceCard}
    </div>
    <div class="battle-lobby-grid">
      <div class="battle-party">
        <div class="bp-head">
          <h3>🎯 내 파티 ${partyKeys.length} / 6</h3>
          <button type="button" class="btn small" data-bt-recommend ${bs.busy ? 'disabled' : ''}>✨ 추천 자동 편성</button>
        </div>
        <div class="party-slots">${slots.join('')}</div>
        <p class="hint">↕ 위에서부터 출전 순서 · 관장전 3:3은 앞 3마리, 챔피언전 6:6은 파티 전부 출전</p>
      </div>
      <div class="battle-dex">
        <div class="bp-head">
          <h3>📖 도감에서 선택 <small class="muted">보유 ${pokedex.length}마리</small></h3>
        </div>
        <div class="dex-pick-filters" role="group" aria-label="등급 필터">
          ${filters.map(([v, l]) => `<button type="button" class="rar-chip ${v === 'all' ? 'is-all' : v === 'shiny' ? '' : 'rar-' + v}" data-bt-filter="${v}" aria-pressed="${bs.dexFilter === v}">${l}</button>`).join('')}
        </div>
        <div class="dex-picks">${dexCards || '<p class="empty">조건에 맞는 포켓몬이 없어요.</p>'}</div>
        <p class="hint">💡 카드를 누르면 파티에 추가/빼기 · 카드 안 숫자는 50레벨 최종 스탯(등급·성격 반영)</p>
      </div>
    </div>
    <div class="battle-foot">
      <div class="bf-summary">
        <div class="bf-line">선택 ${partyKeys.length} / 6 · ${battle.TIER_LABEL[selTier]} ${leadCount}:${leadCount} 출전: ${esc(starterNames)}</div>
        ${hintParts.length ? `<div class="bf-hint">상대 ${esc(selOpp?.opponent?.name || '')} 기준 — ${hintParts.join(' · ')}</div>` : ''}
      </div>
      <div class="bf-actions">
        <span class="bf-ticket">${esc(startSub)}</span>
        <button type="button" class="btn primary bt-start" data-bt-start ${(!selStartable || noDex || bs.busy) ? 'disabled' : ''}>${bs.busy ? '준비 중…' : startLabel}</button>
      </div>
    </div>
  `;
  applySprites(root);

  /* 파티에 든 포켓몬 정보를 비동기로 받아 온다(온라인 1회 → 캐시) */
  for (const key of partyKeys) {
    const e = byKey.get(key);
    if (!e) continue;
    const cached = infoMemo.get(key);
    if ((!cached || cached.fallback) && !infoPending.has(key)) {
      infoPending.add(key);
      loadEntryInfo(e, { force: !!cached }).then(() => { infoPending.delete(key); scheduleRender(); });
    }
  }
  for (const e of pokedex) ensureRarity(e);
}

function rarityLabel(key) {
  const hit = api.RARITY.find((r) => r.key === key);
  return hit ? hit.label : '일반';
}

/* ── 배틀 화면 ──────────────────────────────────── */
function spChipHTML(side) {
  const b = bs.session;
  const sp = battle.spOf(b, side);
  const pips = Array.from({ length: battle.SP_MAX }, (_, i) => `<i class="${i < sp ? 'on' : ''}"></i>`).join('');
  const who = side === 'my' ? '내' : '상대';
  const each = side === 'my' ? ` · 턴당 +${battle.SP_REGEN}` : '';
  const label = side === 'my' ? `⚡ SP ${sp}/${battle.SP_MAX}` : `⚡ 상대 SP ${sp}/${battle.SP_MAX}`;
  return `<span class="bt-sp sp-${side}" title="${who} SP ${sp}/${battle.SP_MAX} · 매 턴 끝 +${battle.SP_REGEN} 회복(최대 ${battle.SP_MAX})"><b>${label}</b>${each ? `<small>${each}</small>` : ''}<span class="bt-sp-pips" aria-hidden="true">${pips}</span></span>`;
}

function monPanelHTML(mon, side, opts = {}) {
  const isOpp = side === 'opp';
  const pct = hpPct(mon);
  const hit = bs.lastHit && bs.lastHit.side === side ? bs.lastHit : null;
  const activeParty = isOpp ? bs.session.oppParty : bs.session.myParty;
  const activeIdx = isOpp ? bs.session.oppActive : bs.session.myActive;
  const guardChip = mon.isShiny
    ? `<span class="bt-chip guard ${mon.guardUsed ? 'used' : ''}">✨ ${mon.guardUsed ? '반짝 수호 사용함' : '반짝 수호'}</span>` : '';
  const natureChip = `<span class="bt-chip nature" title="${esc(mon.nature)} — ${esc(battle.natureEffectText(mon.nature))}">${esc(mon.nature)} · ${esc(battle.natureEffectText(mon.nature))}</span>`;
  const rarityChip = `<span class="rar-badge rar-${mon.rarity}">${rarityLabel(mon.rarity)}</span>`;
  return `<div class="bt-mon ${isOpp ? 'is-opp' : 'is-my'} ${hit ? 'is-hit' : ''}" data-side="${side}">
    <div class="bt-mon-sprite">
      ${spriteImg(mon.speciesId, mon.isShiny, mon.name, 'bt-sprite')}
      ${hit ? `<span class="bt-hit">−${hit.amount}</span>` : ''}
    </div>
    <div class="bt-mon-info">
      <div class="bt-mon-name">${isOpp ? '<span class="bt-who">상대</span> ' : ''}${esc(mon.name)}${mon.isShiny ? ' ✨' : ''} ${rarityChip}</div>
      <div class="bt-mon-tags">${typeChips(mon.types)}${spChipHTML(side)}${isOpp ? '' : natureChip}${isOpp ? '' : guardChip}${mon.status ? `<span class="bt-chip status st-${mon.status}">${battle.AILMENT_KO[mon.status]}</span>` : ''}</div>
      <div class="bt-hp-row">
        ${hpBarHTML(mon)}
        <span class="bt-hp-text">❤ ${mon.hp} / ${mon.maxHp} (${pct}%)</span>
      </div>
      <div class="bt-mon-foot">
        ${ballsHTML(activeParty, activeIdx, isOpp)}
        <span class="bt-remain">${isOpp ? '상대' : '내'} ${activeParty.filter((m) => !m.fainted).length}마리 남음${isOpp ? '' : ` · ${activeIdx + 1}번`}</span>
        ${isOpp ? '' : `<span class="bt-stat-mini">⚔${battle.statWithRank(mon, 'atk')} ✦${battle.statWithRank(mon, 'spa')} ⚡${battle.statWithRank(mon, 'spe')}</span>`}
      </div>
    </div>
  </div>`;
}

function moveButtonHTML(slot, idx, my, opp, sp = battle.SP_MAX) {
  const rec = battle.getData().moves[slot.n];
  if (!rec) return '';
  const isStatus = rec.c === 'status';
  const eff = isStatus ? 1 : battle.effAgainst(rec.t, opp.types);
  const badge = battle.effBadge(eff, { status: isStatus });
  const dmg = isStatus ? 0 : battle.estimateDamage(my, opp, rec);
  const stab = !isStatus && my.types.includes(rec.t);
  const bestScore = isStatus ? -1 : dmg * eff;
  const cost = battle.moveSpCost(rec);
  const noPp = slot.pp <= 0;
  const short = !noPp && sp < cost;
  const disabled = noPp || short;
  const costText = cost === 0 ? '무료(0 SP)' : `⚡ ${cost} SP`;
  return `<button type="button" class="bt-move badge-${badge.key}${short ? ' is-short' : ''}" data-bt-move="${idx}" data-score="${bestScore}" data-sp-cost="${cost}" ${disabled ? 'disabled' : ''} aria-label="${esc(rec.k)} ${esc(badge.label)} PP ${slot.pp}/${slot.maxPp} · ${costText}${short ? ' · SP 부족' : ''}">
    <span class="bt-toprow"><span class="bt-badge ${badge.key}">${esc(badge.text)}</span><span class="bt-cost ${cost === 0 ? 'free' : ''}">${costText}</span></span>
    <span class="bt-mname"><span class="bt-ticon" aria-hidden="true">${TYPE_ICON[rec.t] || ''}</span> ${esc(rec.k)}</span>
    <span class="bt-mmeta">
      <span>${rec.c === 'physical' ? '물리' : rec.c === 'special' ? '특수' : '변화'}</span>
      ${isStatus ? `<span>${esc(statusEffectText(rec))}</span>` : `<span>위력 ${rec.p}</span><span>명중 ${rec.a == null ? '100' : rec.a}%</span>`}
      ${stab ? '<span class="bt-stab">자속 ×1.5</span>' : ''}
    </span>
    <span class="bt-mfoot"><span class="bt-pp">PP ${slot.pp}/${slot.maxPp}</span>${short ? '<span class="bt-sp-short">SP 부족</span>' : ''}</span>
  </button>`;
}

/* 4개 기술 모두 SP·PP가 부족할 때의 0 SP 기본 공격 버튼 */
function basicAttackButtonHTML() {
  const rec = battle.getData().moves.tackle || { k: '몸통박치기', p: 40 };
  return `<button type="button" class="bt-move bt-basic" data-bt-move="-1" data-sp-cost="0" aria-label="${esc(rec.k)} 기본 공격 · 무료(0 SP) · 위력 ${rec.p}">
    <span class="bt-toprow"><span class="bt-badge normal">➖ 기본 공격</span><span class="bt-cost free">무료(0 SP)</span></span>
    <span class="bt-mname"><span class="bt-ticon" aria-hidden="true">⭐</span> ${esc(rec.k)}</span>
    <span class="bt-mmeta"><span>물리</span><span>위력 ${rec.p}</span><span>명중 100%</span></span>
    <span class="bt-mfoot"><span class="bt-pp">SP 부족 시 대체 공격</span></span>
  </button>`;
}

function renderBattleScreen() {
  const root = $sel('#battleRoot');
  const b = bs.session;
  if (!root || !b) return;
  const my = battle.activeMon(b, 'my');
  const opp = battle.activeMon(b, 'opp');
  if (!my || !opp) return;
  const meta = bs.sessionMeta || {};
  const spMy = battle.spOf(b, 'my');
  const usable = my.moves.map((slot, i) => ({ slot, i }))
    .filter(({ slot }) => slot.pp > 0 && battle.moveSpCost(slot.n) <= spMy);
  const anyUsable = usable.length > 0;
  /* 최선 기술 추천 테두리(.is-best) — 연습 모드에서만, 지금 SP로 쓸 수 있는 기술 중에서 */
  let bestIdx = -1;
  if (b.tier === 'practice' && anyUsable) {
    bestIdx = usable.map(({ slot, i }) => {
      const rec = battle.getData().moves[slot.n];
      if (!rec || rec.c === 'status') return { i, score: -1 };
      const eff = battle.effAgainst(rec.t, opp.types);
      return { i, score: battle.estimateDamage(my, opp, rec) * (eff > 0 ? 1 : 0.001) };
    }).sort((a, c) => c.score - a.score)[0].i;
  }
  const movesHTML = my.moves.map((slot, i) => moveButtonHTML(slot, i, my, opp, spMy)).join('')
    + (anyUsable ? '' : basicAttackButtonHTML());
  const reserve = battle.validSwitches(b, 'my');
  const logText = bs.logText || '기술을 골라 주세요!';
  const previewName = b.tier === 'practice' && b.previewOppMove ? moveNameOf(b.previewOppMove) : null;
  const tier = b.tier;
  const size = battle.TIER_SIZE[tier];
  root.innerHTML = `<div class="bt-wrap">
    <div class="bt-top">
      <span class="pill bt-tier">${TIER_ICON[tier]} ${battle.TIER_LABEL[tier]} · ${size}:${size}</span>
      <span class="bt-turn">${b.turn}턴</span>
      <span class="pill bt-oppname">${esc(meta.opponentName || '상대')}</span>
      <span class="grow"></span>
      <div class="bt-speed" role="group" aria-label="전투 연출 배속">
        <button type="button" data-bt-speed="1" aria-pressed="${bs.speed === '1'}">1×</button>
        <button type="button" data-bt-speed="2" aria-pressed="${bs.speed === '2'}">2×</button>
        <button type="button" data-bt-speed="fast" aria-pressed="${bs.speed === 'fast'}">빠름</button>
      </div>
      <button type="button" class="btn small ghost" data-bt-forfeit ${bs.animating ? 'disabled' : ''}>🏳️ 그만두기</button>
    </div>
    <div class="bt-field">
      ${monPanelHTML(opp, 'opp')}
      <div class="bt-log" id="btLog" role="status" aria-live="polite"><span class="bt-log-turn">${b.turn}턴</span><span class="bt-log-text">${esc(logText)}</span></div>
      ${monPanelHTML(my, 'my')}
    </div>
    ${previewName ? `<div class="bt-preview">🎈 상대가 다음에 <b>${esc(previewName)}</b>을(를) 쓸 것 같아!</div>` : ''}
    ${anyUsable ? '' : `<div class="bt-notice warn">⚡ SP가 부족해요 — 기본 공격(0 SP)으로 이번 턴을 넘겨요. (턴이 끝나면 SP +${battle.SP_REGEN})</div>`}
    <div class="bt-moves" role="group" aria-label="기술 고르기">${movesHTML}</div>
    <div class="bt-bottom">
      <button type="button" class="btn bt-switch-btn" data-bt-switch ${(!reserve.length || bs.animating) ? 'disabled' : ''}>
        🔄 교체 <small>남은 ${reserve.length}마리 · 턴을 써요 · 상대가 먼저 침</small>
      </button>
    </div>
  </div>`;
  if (b.tier === 'practice' && bestIdx >= 0) {
    const bestEl = root.querySelector(`.bt-move[data-bt-move="${bestIdx}"]`);
    if (bestEl && !bestEl.disabled) bestEl.classList.add('is-best');
  }
  applySprites(root);
}

/* 받침 유무에 맞는 조사 — '새싹을', '미나를' */
function josa(word, withBatchim, withoutBatchim) {
  const s = String(word || '').trim();
  if (!s) return withoutBatchim;
  const ch = s.charCodeAt(s.length - 1);
  if (ch < 0xAC00 || ch > 0xD7A3) return withoutBatchim;
  return (ch - 0xAC00) % 28 > 0 ? withBatchim : withoutBatchim;
}

/* ── 결과 화면 ──────────────────────────────────── */
function renderResultScreen() {
  const root = $sel('#battleRoot');
  const r = bs.result;
  if (!root || !r) return;
  const isPractice = r.tier === 'practice';
  const tierSize = battle.TIER_SIZE[r.tier] || 3;
  let title;
  if (r.result === 'win') {
    title = r.tier === 'champion' ? '🏆 챔피언을 이겼어요!' : r.tier === 'gym' ? `🏆 ${esc(r.opponentName)}${josa(r.opponentName, '을', '를')} 이겼어요!` : '🏆 연습 경기 승리!';
  } else if (r.result === 'draw') title = '🤝 무승부!';
  else title = `😤 아쉬워요! ${esc(r.opponentName)}${josa(r.opponentName, '이', '가')} 조금 더 강했어요.`;
  const sub = r.result === 'win'
    ? (r.tier === 'champion' ? '내 파티가 루틴 마스터를 이겼어요!' : '상대 파티를 모두 쓰러뜨렸어요!')
    : r.result === 'draw' ? '양쪽 마지막 포켓몬이 함께 쓰러졌어요.' : '다음엔 이길 수 있어요!';
  const partyRows = r.party.map((m) => `<li class="res-mon ${m.fainted ? 'is-faint' : ''}">${m.isShiny ? '✨ ' : ''}${esc(m.name)} <b>${m.fainted ? '기절' : `❤${m.hp} · 끝까지`}</b></li>`).join('');
  let rewardHTML = '';
  if (isPractice) {
    rewardHTML = '<div class="res-tile"><b>🎈 연습 경기</b><span>도전권 0 · 보상 0 · 기록 없음</span></div>';
  } else {
    const coinLine = r.coins > 0 ? `+${r.coins} 🪙` : r.capped ? '오늘 상한 도달' : '보상 없음';
    const capNote = `오늘 ${r.coinsToday} / ${r.cap} 🪙 상한`;
    rewardHTML += `<div class="res-tile coin"><b>${coinLine}</b><span>${r.result === 'win' ? '승리 코인' : '위로 코인'} · ${capNote}</span></div>`;
    if (r.newBadge) {
      rewardHTML += `<div class="res-tile badge"><b>🏅 ${esc(battle.BADGE_NAME[r.newBadge] || r.newBadge)}</b><span>첫 승리! 새 배지 획득</span></div>`;
    } else if (r.newTrophy) {
      rewardHTML += '<div class="res-tile badge"><b>👑 챔피언 트로피</b><span>첫 승리! 새 트로피 획득</span></div>';
    }
    if (r.capped) rewardHTML += '<div class="res-tile note"><b>오늘 배틀 코인을 다 받았어요</b><span>내일 다시 받을 수 있어요</span></div>';
  }
  const retryTicket = r.tier === 'practice' ? true : (r.tier === 'champion' || r.tier === 'gym') && battle.ticketCount(state()) > 0;
  const retryLabel = r.tier === 'practice' ? '🔁 다시 연습' : retryTicket ? '🔁 다시 도전 (🎟1)' : '🎟 도전권이 없어요';
  root.innerHTML = `<div class="bt-result">
    <div class="bt-result-head">
      <span class="pill">${TIER_ICON[r.tier]} ${battle.TIER_LABEL[r.tier]} · ${tierSize}:${tierSize} · ${r.turns}턴</span>
      <button type="button" class="btn ghost close-view" data-bt-today>✅ 오늘 할 일로</button>
    </div>
    <div class="res-hero res-${r.result}">
      <h2 id="battleTitle">${title}</h2>
      <p class="sub">${sub}</p>
    </div>
    <ul class="res-party">${partyRows}</ul>
    <div class="res-tiles">${rewardHTML}</div>
    <div class="res-summary">
      <span>👑 ${r.turns}턴</span>
      <span>🎯 남은 파티 ${r.survivors}마리</span>
      ${isPractice ? '' : `<span>📊 오늘 ${r.winsToday}승 ${r.lossesToday}패</span>`}
    </div>
    ${r.result !== 'win' && !isPractice ? '<p class="hint">배지·트로피는 빼앗기지 않아요!</p>' : ''}
    <div class="res-actions">
      <button type="button" class="btn primary" data-bt-rematch ${retryTicket ? '' : 'disabled'}>${retryLabel}</button>
      <button type="button" class="btn" data-bt-party>📖 파티 바꾸기</button>
      <button type="button" class="btn" data-bt-today>✅ 오늘 할 일로</button>
    </div>
  </div>`;
}

export function renderBattle() {
  if (bs.session) { renderBattleScreen(); return; }
  if (bs.result) { renderResultScreen(); return; }
  renderLobby();
}

/* ── 턴 실행 · 연출 ─────────────────────────────── */
function speedFactor() {
  if (bs.speed === 'fast') return 0;
  if (bs.speed === '2') return 0.5;
  return 1;
}

async function runTurn(action) {
  if (bs.animating || bs.busy || !bs.session || bs.session.ended) return;
  bs.animating = true;
  bs.logText = '';
  bs.lastHit = null;
  renderBattleScreen();
  const b = bs.session;
  let res;
  try {
    res = battle.takeTurn(b, action, Math.random);
  } catch (e) {
    console.warn('[포켓루틴] 배틀 처리 오류', e);
    bs.animating = false;
    toast('배틀 처리 중 문제가 생겼어요. 다시 시도해 주세요.', { kind: 'err' });
    renderBattleScreen();
    return;
  }
  const sfxOn = state() && state().settings.soundEnabled !== false;
  for (const e of res.events) {
    if (e.text) bs.logText = e.text;
    if (e.type === 'damage') bs.lastHit = { side: e.side, amount: e.amount, eff: e.eff };
    else if (e.type === 'switch' || e.type === 'send' || e.type === 'heal') bs.lastHit = null;
    renderBattleScreen();
    if (sfxOn) {
      if (e.type === 'damage') sfx.uncheck(true);
      else if (e.type === 'faint') sfx.error(true);
      else if (e.type === 'guard') sfx.evolve(true);
    }
    const base = SPEED_DELAY[e.type] != null ? SPEED_DELAY[e.type] : 500;
    const wait = Math.round(base * speedFactor());
    if (wait > 0) await sleep(wait);
  }
  bs.lastHit = null;
  bs.animating = false;
  if (b.ended) finishBattle();
  else { bs.logText = '기술을 골라 주세요!'; renderBattleScreen(); }
}

function finishBattle() {
  const st = state();
  const b = bs.session;
  const meta = bs.sessionMeta || {};
  if (!st || !b) return;
  const survivors = b.myParty.filter((m) => !m.fainted).length;
  const names = b.myParty.map((m) => `${m.name}${m.isShiny ? ' ✨' : ''}`);
  const res = battle.settle(st, {
    tier: b.tier,
    result: b.result,
    turns: b.turn,
    party: b.myParty.map((m) => m.key),
    partyNames: names,
    survivors,
    opponentName: meta.opponentName,
    opponentParty: b.oppParty.map((m) => m.speciesId),
    gymId: meta.gymId,
    badgeName: meta.badgeName,
    consumeTicket: false,
  });
  bs.result = {
    ...res,
    tier: b.tier,
    result: b.result,
    turns: b.turn,
    survivors,
    party: b.myParty.map((m) => ({ name: m.name, isShiny: m.isShiny, hp: m.hp, maxHp: m.maxHp, fainted: m.fainted })),
    opponentName: meta.opponentName || '상대',
    coinsToday: st.battle.coinsToday,
    cap: st.settings.battle.dailyCoinCap,
    winsToday: st.battle.winsToday,
    lossesToday: st.battle.lossesToday,
  };
  bs.session = null;
  bs.sessionMeta = null;
  bs.animating = false;
  bs.logText = '';
  store.saveState(st);
  if (st.settings.soundEnabled !== false) {
    if (b.result === 'win') sfx.hatch(true); else sfx.error(true);
  }
  refresh();
}

/* ── 교체 패널 ──────────────────────────────────── */
function openSwitchPanel() {
  const b = bs.session;
  if (!b || bs.animating) return;
  const opp = battle.activeMon(b, 'opp');
  if (!opp) return;
  const wrap = document.createElement('div');
  wrap.className = 'bt-switch-list';
  const cards = b.myParty.map((m, i) => {
    const cur = i === b.myActive;
    const dead = m.fainted;
    const best = bestMoveForMon(m, opp);
    const badge = best ? battle.effBadge(best.eff, { status: best.status }) : null;
    return `<button type="button" class="bt-switch-card ${cur ? 'is-cur' : ''} ${dead ? 'is-dead' : ''}" data-bt-pick="${i}" ${(cur || dead) ? 'disabled' : ''}>
      ${spriteImg(m.speciesId, m.isShiny, m.name, 'sw-sprite')}
      <span class="sw-main">
        <span class="sw-name">${esc(m.name)}${m.isShiny ? ' ✨' : ''} <span class="rar-badge rar-${m.rarity}">${rarityLabel(m.rarity)}</span></span>
        <span class="sw-types">${typeChips(m.types, true)}</span>
        <span class="sw-hp">❤ ${m.hp}/${m.maxHp} ${cur ? '· 지금 싸우는 중' : dead ? '· 기절 (되돌아올 수 없어요)' : ''}</span>
        ${(!cur && !dead && best) ? `<span class="sw-hint">${esc(best.rec.k)} → ${badge.icon} ${badge.label}</span>` : ''}
      </span>
      <span class="sw-go">${cur ? '교체 불가' : dead ? '기절' : '내보내기'}</span>
    </button>`;
  }).join('');
  wrap.innerHTML = cards;
  wrap.addEventListener('click', (e) => {
    const btn = e.target.closest('[data-bt-pick]');
    if (!btn || btn.disabled) return;
    const to = Number(btn.dataset.btPick);
    closeSheet();
    runTurn({ type: 'switch', to });
  });
  openSheet({
    title: '🔄 누구를 내보낼까?',
    subtitle: `상대: ${esc(opp.name)} ${(opp.types || []).map((t) => api.TYPE_KO[t] || t).join('/')} · ❤ ${opp.hp}/${opp.maxHp}`,
    content: wrap,
    actions: [{ label: '취소하고 기술 고르기', kind: 'ghost' }],
  });
  applySprites($sel('#sheetPanel'));
}

/* ── 시작 · 추천 · 그만두기 ──────────────────────── */
async function autoRecommend() {
  const st = state();
  const dex = st.pokemon.pokedex || [];
  if (!dex.length) return [];
  for (let i = 0; i < dex.length; i += 4) {
    const batch = dex.slice(i, i + 4).filter((e) => !infoMemo.get(e.key) || infoMemo.get(e.key).fallback);
    if (batch.length) await Promise.all(batch.map((e) => loadEntryInfo(e, { force: true })));
  }
  const keys = battle.recommendParty(dex, (e) => infoMemo.get(e.key) || null, 6);
  if (keys.length) {
    st.battle.party = keys;
    store.saveState(st);
  }
  return keys;
}

async function startBattle(tier) {
  if (bs.busy) return;
  const st = state();
  if (!st) return;
  const sb = st.settings.battle || {};
  if (sb.enabled === false) { toast('배틀 기능이 꺼져 있어요.', { kind: 'warn' }); return; }
  if (tier === 'practice' && !sb.practice) { toast('연습 모드는 부모님 설정에서 켤 수 있어요.', { kind: 'warn' }); return; }
  const ti = battle.ticketInfo(st);
  if (tier !== 'practice' && ti.remaining <= 0) {
    toast(sb.ticketMode === 'check' ? '오늘 체크한 항목 수만큼 도전권이 생겨요!' : '오늘 목표를 달성하면 도전권이 열려요!', { kind: 'warn' });
    return;
  }
  bs.busy = true;
  renderBattle();
  try {
    const byKey = new Map((st.pokemon.pokedex || []).map((e) => [e.key, e]));
    let partyKeys = (st.battle.party || []).filter((k) => byKey.has(k)).slice(0, 6);
    if (!partyKeys.length) {
      partyKeys = await autoRecommend();
      if (!partyKeys.length) {
        toast('파티로 쓸 포켓몬 정보를 불러오지 못했어요. 온라인에서 다시 시도해 주세요.', { kind: 'warn', ms: 3400 });
        return;
      }
    }
    const entries = partyKeys.map((k) => byKey.get(k)).filter(Boolean);
    const infos = await Promise.all(entries.map((e) => loadEntryInfo(e)));
    const opp = battle.pickOpponent(st.meta.activeDate, tier);
    if (!opp.opponent || !opp.party.length) { toast('상대 정보를 찾지 못했어요.', { kind: 'err' }); return; }
    const begin = battle.beginChallenge(st, tier);
    if (!begin.ok) { toast(begin.reason === 'no-ticket' ? '도전권이 없어요.' : '배틀을 시작할 수 없어요.', { kind: 'warn' }); return; }
    const myMons = entries.map((e, i) => battle.buildMyMon(e, infos[i] || undefined));
    const b = battle.createBattle({ tier, myMons, oppPreset: opp.party, dateKey: st.meta.activeDate, rng: Math.random });
    bs.session = b;
    bs.sessionMeta = {
      opponentName: opp.opponent.name,
      gymId: tier === 'gym' ? (opp.opponent.badge || opp.opponent.id) : undefined,
      badgeName: opp.opponent.badgeName || '',
      tier,
    };
    bs.result = null;
    bs.logText = '';
    bs.lastHit = null;
    bs.animating = false;
    store.saveState(st);
    refresh();
  } catch (e) {
    console.warn('[포켓루틴] 배틀 시작 실패', e);
    toast('배틀을 준비하지 못했어요. 잠시 뒤 다시 시도해 주세요.', { kind: 'err' });
  } finally {
    bs.busy = false;
    renderBattle();
  }
}

async function onForfeit() {
  const b = bs.session;
  if (!b || bs.animating) return;
  if (b.tier === 'practice') {
    bs.session = null; bs.sessionMeta = null; bs.logText = ''; bs.lastHit = null;
    renderBattle();
    return;
  }
  const ok = await confirmSheet({
    title: '그만둘까요?',
    message: '도전권 1장을 쓰고 나갑니다. 이 판은 <b>패배</b>로 기록돼요.',
    confirmText: '그만두기',
    danger: true,
  });
  if (!ok) return;
  b.result = 'lose';
  b.ended = true;
  b.oppPlan = null;
  b.previewOppMove = null;
  finishBattle();
}

/* ── 파티 편집 ──────────────────────────────────── */
function currentPartyKeys() {
  const st = state();
  if (!st) return [];
  const valid = new Set((st.pokemon.pokedex || []).map((e) => e.key));
  return (st.battle.party || []).filter((k) => valid.has(k)).slice(0, 6);
}
function setParty(keys) {
  const st = state();
  st.battle.party = keys.slice(0, 6);
  store.saveState(st);
  refresh();
}

async function onRootClick(e) {
  const t = e.target;
  if (t.closest('[data-bt-close]') || t.closest('[data-bt-today]')) { nav.setView('today'); return; }
  const tierBtn = t.closest('[data-bt-tier]');
  if (tierBtn) {
    const v = tierBtn.dataset.btTier;
    if (v === 'practice' && !(state().settings.battle || {}).practice) return;
    bs.tier = v;
    bs.result = null;
    renderBattle();
    return;
  }
  const filterBtn = t.closest('[data-bt-filter]');
  if (filterBtn) { bs.dexFilter = filterBtn.dataset.btFilter; renderBattle(); return; }

  if (t.closest('[data-bt-recommend]')) {
    if (bs.busy) return;
    bs.busy = true;
    renderBattle();
    try {
      const keys = await autoRecommend();
      if (keys.length) toast('✨ 추천 파티로 채웠어요', { kind: 'ok' });
      else toast('추천할 포켓몬 정보를 불러오지 못했어요', { kind: 'warn' });
    } finally { bs.busy = false; refresh(); }
    return;
  }
  if (t.closest('[data-bt-add]')) {
    const grid = $sel('.battle-dex');
    if (grid) { try { grid.scrollIntoView({ behavior: 'smooth', block: 'start' }); } catch (err) { /* noop */ } }
    return;
  }
  const dexBtn = t.closest('[data-bt-dex]');
  if (dexBtn) {
    const key = dexBtn.dataset.btDex;
    const keys = currentPartyKeys();
    if (keys.includes(key)) setParty(keys.filter((k) => k !== key));
    else if (keys.length >= 6) toast('파티는 최대 6마리예요. 한 마리를 빼고 넣어 주세요.', { kind: 'warn' });
    else setParty([...keys, key]);
    return;
  }
  const upBtn = t.closest('[data-bt-up]');
  const downBtn = t.closest('[data-bt-down]');
  const rmBtn = t.closest('[data-bt-remove]');
  if (upBtn || downBtn || rmBtn) {
    const keys = currentPartyKeys();
    if (upBtn) { const i = Number(upBtn.dataset.btUp); if (i > 0) { [keys[i - 1], keys[i]] = [keys[i], keys[i - 1]]; setParty(keys); } }
    else if (downBtn) { const i = Number(downBtn.dataset.btDown); if (i < keys.length - 1) { [keys[i + 1], keys[i]] = [keys[i], keys[i + 1]]; setParty(keys); } }
    else if (rmBtn) { const i = Number(rmBtn.dataset.btRemove); keys.splice(i, 1); setParty(keys); }
    return;
  }
  if (t.closest('[data-bt-start]')) {
    const btn = t.closest('[data-bt-start]');
    if (btn.disabled) return;
    await startBattle(bs.tier);
    return;
  }
  const speedBtn = t.closest('[data-bt-speed]');
  if (speedBtn) { bs.speed = speedBtn.dataset.btSpeed; renderBattleScreen(); return; }
  const moveBtn = t.closest('[data-bt-move]');
  if (moveBtn) {
    if (moveBtn.disabled || bs.animating) return;
    runTurn({ type: 'move', index: Number(moveBtn.dataset.btMove) });
    return;
  }
  if (t.closest('[data-bt-switch]')) { openSwitchPanel(); return; }
  if (t.closest('[data-bt-forfeit]')) { onForfeit(); return; }
  if (t.closest('[data-bt-rematch]')) {
    const btn = t.closest('[data-bt-rematch]');
    if (btn.disabled) return;
    const tier = bs.result ? bs.result.tier : bs.tier;
    bs.result = null;
    await startBattle(tier);
    return;
  }
  if (t.closest('[data-bt-party]')) {
    const tier = bs.result ? bs.result.tier : bs.tier;
    bs.result = null;
    bs.tier = tier === 'practice' && !(state().settings.battle || {}).practice ? 'gym' : tier;
    renderBattle();
    return;
  }
}

export function bindBattle(navObj) {
  if (navObj && typeof navObj.setView === 'function') nav = navObj;
  const root = $sel('#battleRoot');
  if (!root || root.dataset.bound) return;
  root.dataset.bound = '1';
  root.addEventListener('click', onRootClick);
}

/* 설정 변경 등으로 배틀 기능이 꺼질 때 진행 중 세션 정리 */
export function cancelBattleSession() {
  if (bs.session) {
    bs.session = null; bs.sessionMeta = null; bs.logText = ''; bs.lastHit = null; bs.animating = false;
  }
  if (bs.result) bs.result = null;
}

export function battleUiState() { return bs; }

/** 배틀 기능이 꺼졌을 때 — 진행 중 배틀을 정리하고 오늘 화면으로 돌아간다 */
export function leaveBattleView() {
  cancelBattleSession();
  nav.setView('today');
}
