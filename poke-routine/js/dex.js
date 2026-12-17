// dex.js — 도감 화면
import { getState } from './context.js';
import {
  spriteChain, pokemonInfo, TYPE_KO, MAX_DEX, species as speciesInfo, getSpeciesRarity,
} from './api.js';
import { $sel, $all, esc, generationOf, keyToDate, dexMatches } from './util.js';
import { loadSprite, openSheet, dexNoText, toast, applyRarityBadge } from './ui-kit.js';

const filters = { gen: 0, kind: 'all', q: '', rarity: 'all' };

/* 등급 필터용 종별 등급 캐시 — 배지와 같은 기준(finalId 종의 등급)을 쓴다. */
const rarityMap = new Map();
const rarityAsked = new Set();
let rarityTimer = 0;

function state() { return getState(); }

function raritySpeciesId(entry) {
  return Number(entry && (entry.finalId || entry.speciesId)) || 0;
}

function rarityKeyOf(entry) {
  const id = raritySpeciesId(entry);
  if (!id) return null;
  return rarityMap.has(id) ? rarityMap.get(id) : null;
}

/** 아직 모르는 등급을 PokéAPI(캐시 우선)에서 받아 두고, 등급 필터가 켜져 있으면 다시 그린다. */
function ensureRarities(list) {
  for (const e of list) {
    const id = raritySpeciesId(e);
    if (!id || rarityMap.has(id) || rarityAsked.has(id)) continue;
    rarityAsked.add(id);
    speciesInfo(id).then((sp) => {
      rarityMap.set(id, getSpeciesRarity(sp).key);
    }).catch(() => {
      /* 오프라인 등으로 못 받아오면 일반으로 본다(배지와 같은 폴백) */
      rarityMap.set(id, 'common');
    }).then(() => {
      if (filters.rarity === 'all') return;
      clearTimeout(rarityTimer);
      rarityTimer = setTimeout(() => { if (filters.rarity !== 'all') renderDex(); }, 80);
    });
  }
}

function matches(entry) {
  /* 등급을 아직 모르는 항목은 등급 필터에서만 잠시 빠지고, 등급이 도착하면 다시 그려진다 */
  const key = rarityKeyOf(entry);
  if (filters.rarity !== 'all' && !key) return false;
  return dexMatches(entry, filters, key);
}

export function renderDex() {
  const st = state();
  if (!st) return;
  const all = st.pokemon.pokedex.slice().sort((a, b) => a.dexNo - b.dexNo);
  ensureRarities(all);
  const countEl = $sel('#dexCount');
  if (countEl) {
    const shiny = all.filter((e) => e.isShiny).length;
    countEl.textContent = `${all.length} / ${MAX_DEX}종 보유 · ✨ 이로치 ${shiny}`;
  }

  const grid = $sel('#dexGrid');
  const empty = $sel('#dexEmpty');
  if (!grid) return;

  const shown = all.filter(matches);

  if (!all.length) {
    grid.innerHTML = '';
    grid.hidden = true;
    if (empty) {
      empty.hidden = false;
      empty.innerHTML = '아직 도감이 비어 있어요.<br><span class="muted">오늘 루틴을 100% 채우면 첫 포켓몬이 등록돼요.</span>';
    }
    return;
  }
  grid.hidden = false;
  if (empty) empty.hidden = shown.length > 0;

  if (!shown.length) {
    grid.innerHTML = '';
    if (empty) {
      empty.hidden = false;
      empty.innerHTML = '조건에 맞는 포켓몬이 없어요.<br><span class="muted">필터나 검색어를 바꿔 보세요.</span>';
    }
    return;
  }

  grid.innerHTML = shown.map((e) => `
    <button type="button" class="dex-cell ${e.isShiny ? 'shiny' : ''}" data-entry="${e.id}" aria-label="${esc(e.name)} ${dexNoText(e.dexNo)} ${stageLabel(e)}">
      <span class="dex-top">
        <span class="no">${dexNoText(e.dexNo)}</span>
        ${stageTag(e)}
      </span>
      <img alt="${esc(e.name)}" loading="lazy" decoding="async" data-id="${e.finalId}" data-shiny="${e.isShiny ? 1 : 0}">
      <span class="nm">${esc(e.name)}</span>
      <span class="rar-badge" data-rar="${e.finalId}" title="등급" hidden>—</span>
      ${e.isShiny ? '<span class="st" aria-hidden="true">✨</span>' : ''}
      ${e.count > 1 ? `<span class="cnt" title="등록 ${e.count}회">×${e.count}</span>` : ''}
    </button>`).join('');

  $all('#dexGrid img').forEach((img) => {
    const id = Number(img.dataset.id);
    const shiny = img.dataset.shiny === '1';
    loadSprite(img, spriteChain(id, shiny), '');
  });

  $all('#dexGrid .rar-badge').forEach((badge) => {
    applyRarityBadge(badge, Number(badge.dataset.rar));
  });
}

function findEntry(id) {
  const st = state();
  return st.pokemon.pokedex.find((e) => e.id === id || e.key === id);
}

function stageTag(e) {
  const total = Number(e.stageCount) || 1;
  const stage = Number(e.stage) || 1;
  if (total < 2) return '';
  return `<span class="stg" title="${stage}/${total}단계">${stage}단계</span>`;
}

function stageLabel(e) {
  const total = Number(e.stageCount) || 1;
  const stage = Number(e.stage) || 1;
  return total < 2 ? '' : `${stage}/${total}단계`;
}

function openDexDetail(entry) {
  if (!entry) return;
  const obtained = entry.graduatedAt ? formatDay(entry.graduatedAt) : '—';
  const hatched = entry.hatchedAt ? formatDay(entry.hatchedAt) : '—';
  const registered = entry.firstSeenAt ? formatDay(entry.firstSeenAt) : (entry.graduatedAt ? formatDay(entry.graduatedAt) : '—');
  const chain = (entry.names && entry.names.length) ? entry.names : [entry.name];
  const total = Number(entry.stageCount) || Math.max(1, chain.length);
  const stage = Math.max(1, Math.min(total, Number(entry.stage) || Math.max(1, chain.indexOf(entry.name) + 1)));
  const stageText = total > 1 ? `${stage} / ${total}단계` : '단일 진화';

  const box = document.createElement('div');
  box.className = 'sheet-body';
  box.innerHTML = `
    <div class="detail-dex">
      <img id="dexDetailImg" alt="${esc(entry.name)}" decoding="async">
      <div class="detail-meta">
        <dl>
          <dt>도감</dt><dd>${dexNoText(entry.dexNo)}</dd>
          <dt>등급</dt><dd><span class="rar-badge" id="dexDetailRarity" title="등급" hidden>—</span></dd>
          <dt>단계</dt><dd>${stageText}</dd>
          <dt>세대</dt><dd>${entry.generation || generationOf(entry.speciesId)}세대</dd>
          <dt>성격</dt><dd>${esc(entry.nature || '—')}</dd>
          <dt>등록일</dt><dd>${registered}</dd>
          <dt>부화</dt><dd>${hatched}</dd>
          <dt>졸업</dt><dd>${obtained}</dd>
          <dt>기록</dt><dd>${entry.count > 1 ? `${entry.count}번 등록` : '첫 등록'}</dd>
        </dl>
        <div class="tag-line" id="dexDetailTypes"><span class="type-tag">타입 불러오는 중…</span></div>
      </div>
    </div>
    <div class="form-row">
      <span class="form-label">진화 라인</span>
      <div class="stage-line" style="justify-content:flex-start;font-size:.82rem">
        ${chain.map((n, i) => (i === stage - 1 ? `<b>${esc(n)}</b>` : `<span>${esc(n)}</span>`)).join(' <i>→</i> ')}
      </div>
    </div>
  `;

  const img = box.querySelector('#dexDetailImg');
  loadSprite(img, spriteChain(entry.finalId, entry.isShiny), entry.name);
  applyRarityBadge(box.querySelector('#dexDetailRarity'), entry.finalId || entry.speciesId);

  openSheet({
    title: `${entry.isShiny ? '✨ ' : ''}${entry.name}`,
    subtitle: `${entry.generation || generationOf(entry.speciesId)}세대 · ${dexNoText(entry.dexNo)}${total > 1 ? ` · ${stageText}` : ''}${entry.nature ? ` · ${esc(entry.nature)}` : ''}`,
    content: box,
    actions: [{ label: '닫기', kind: 'ghost' }],
  });

  pokemonInfo(entry.finalId || entry.speciesId).then((info) => {
    const host = box.querySelector('#dexDetailTypes');
    if (!host) return;
    const types = (info.types || []).map((t) => `<span class="type-tag ${t}">${TYPE_KO[t] || t}</span>`).join('');
    host.innerHTML = types || '<span class="type-tag">—</span>';
  }).catch(() => {
    const host = box.querySelector('#dexDetailTypes');
    if (host) host.innerHTML = '<span class="type-tag">타입 정보 없음</span>';
  });
}

function formatDay(key) {
  try {
    const d = keyToDate(key);
    return `${d.getFullYear()}.${String(d.getMonth() + 1).padStart(2, '0')}.${String(d.getDate()).padStart(2, '0')}`;
  } catch (e) { return key; }
}

export function bindDex() {
  const gen = $sel('#dexGen');
  if (gen) gen.addEventListener('change', () => { filters.gen = Number(gen.value) || 0; renderDex(); });
  const kind = $sel('#dexKind');
  if (kind) kind.addEventListener('change', () => { filters.kind = kind.value; renderDex(); });
  const rarityBox = $sel('#dexRarity');
  if (rarityBox) {
    rarityBox.addEventListener('click', (e) => {
      const chip = e.target.closest('[data-rarity]');
      if (!chip) return;
      const next = chip.dataset.rarity || 'all';
      if (filters.rarity === next) return;
      filters.rarity = next;
      $all('#dexRarity [data-rarity]').forEach((b) => {
        b.setAttribute('aria-pressed', String(b === chip));
      });
      renderDex();
    });
  }
  const q = $sel('#dexSearch');
  if (q) {
    let t = 0;
    q.addEventListener('input', () => {
      clearTimeout(t);
      t = setTimeout(() => { filters.q = q.value; renderDex(); }, 160);
    });
  }
  const grid = $sel('#dexGrid');
  if (grid) {
    grid.addEventListener('click', (e) => {
      const cell = e.target.closest('[data-entry]');
      if (!cell) return;
      openDexDetail(findEntry(cell.dataset.entry));
    });
  }
}

export { openDexDetail };
