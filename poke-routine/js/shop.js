// shop.js — 코인 상점과 가방(아이템 구매·사용)
import { getState, refresh } from './context.js';
import * as game from './game.js';
import * as history from './history.js';
import {
  BAG_KEYS, makeBag, clampDexUnit, clampDexCoins,
  DEX_MILESTONE_UNIT_DEFAULT, DEX_MILESTONE_COINS_DEFAULT,
  DEX_MILESTONE_UNIT_MIN, DEX_MILESTONE_UNIT_MAX, DEX_MILESTONE_COINS_MAX,
} from './store.js';
import { esc } from './util.js';
import { openSheet, closeSheet, toast, confirmSheet } from './ui-kit.js';

/* ── 재화·아이템 정의 ───────────────────────────── */
/* 1 XP = 1 코인 — 실제 지급 계산은 game.grantRoutineCoins 가 하고, 여기서는 같은 값을 다시 내보낸다 */
export const COIN_PER_XP = game.COIN_PER_XP;
export const DAILY_GOAL_BONUS_COINS = 30;
export const DAILY_GOAL_BONUS_CANDY = 1;
export const CANDY_XP = 25;

/** 상점 진열 순서 = 판매 가격표 */
export const SHOP_ITEMS = [
  {
    id: 'candy', emoji: '🍬', name: '이상한 사탕', price: 60, qty: true,
    desc: '가방에서 쓰면 지금 키우는 포켓몬에게 +25 XP (부화·진화도 바로 돼요)',
  },
  {
    id: 'mint', emoji: '🌿', name: '성격 민트', price: 80, qty: true,
    desc: '부화한 포켓몬의 성격을 다른 성격으로 바꿔요 (알 상태에서는 쓸 수 없어요)',
  },
  {
    id: 'eggNormal', emoji: '🥚', name: '일반 알', price: 50, qty: true, egg: 'normal', tier: '',
    desc: '아무 포켓몬이나 나오는 새 알 · 가방에서 쓰면 지금 알/포켓몬이 새 알로 바뀌어요',
  },
  {
    id: 'eggGreat', emoji: '🥚', name: '고급 알', price: 150, qty: true, egg: 'great', tier: 'great',
    desc: '포획률 120 이하(희귀한 편)에서 나오는 알',
  },
  {
    id: 'eggRare', emoji: '🥚', name: '희귀 알', price: 300, qty: true, egg: 'rare', tier: 'rare',
    desc: '포획률 45 이하(스타터·준전설·전설)에서 나오는 알',
  },
  {
    id: 'charm', emoji: '✨', name: '빛나는 부적', price: 400, unique: true, charm: true,
    desc: '한 번 사면 영구 보유 · 이로치 부화 확률이 1/32 → 1/8로 올라요',
  },
];

export const ITEM_BY_ID = Object.fromEntries(SHOP_ITEMS.map((x) => [x.id, x]));

export function coinBalance(state) {
  return Math.max(0, Math.round(Number(state.coins) || 0));
}

export function bagCount(state, id) {
  if (!state.bag || typeof state.bag !== 'object') state.bag = makeBag();
  return Math.max(0, Math.round(Number(state.bag[id]) || 0));
}

export function bagTotal(state) {
  if (!state.bag) state.bag = makeBag();
  return BAG_KEYS.reduce((a, k) => a + bagCount(state, k), 0);
}

export function addBagItem(state, id, n) {
  if (!BAG_KEYS.includes(id)) return 0;
  if (!state.bag || typeof state.bag !== 'object') state.bag = makeBag();
  const next = Math.max(0, Math.min(999, (Number(state.bag[id]) || 0) + Math.round(Number(n) || 0)));
  state.bag[id] = next;
  return next;
}

/**
 * 오늘 루틴 XP와 같은 양(1 XP = 1 코인)을 코인으로 지급한다.
 * 하루 XP 상한이 없으므로 코인도 상한 없이 쌓인다 — 목표 개수를 넘겨 완료한 만큼 그대로.
 * log.coinsGranted 에 지금까지 준 몫을 남겨 체크 해제→재체크로 무한 파밍되지 않게 한다.
 * 예전 상한 코드로 100 XP(100 코인)까지만 받아 둔 세이브도, 앱을 열어 이 함수가 돌 때
 * target - already 만큼이 자동으로 채워져 소급 지급된다(예: 154 XP → +54 코인).
 * 하루 목표 100% 달성 시 보너스 코인 + 이상한 사탕 1개(하루 한 번).
 */
export function reconcileCoins(state) {
  const out = { gained: 0, bonus: 0, candy: 0 };
  if (!state || !state.meta || !state.dailyLogs) return out;
  const key = state.meta.activeDate;
  const log = key ? state.dailyLogs[key] : null;
  if (!log) return out;
  const stats = game.dayStats(state, key);
  /* 오늘 루틴 XP 정산(1 XP = 1 코인) — 체크할 때는 toggleItem 이 이미 지급하면서 기록까지 남기고,
     여기서 새로 늘어나는 몫은 성장 설정·항목 추가/삭제 같은 바깥 변화(또는 예전 세이브 소급)다. */
  const gained = game.grantRoutineCoins(state);
  if (gained > 0) {
    out.gained = gained;
    history.addHistory(state, {
      kind: 'coin_xp',
      name: '오늘 루틴 XP 정산',
      emoji: '🪙',
      qty: 1,
      xp: gained,
      coins: gained,
      source: 'routine',
      note: '루틴 설정·항목 변경 반영',
    });
  }
  /* 보너스 기준: 오늘 목표 개수를 다 채쳤거나(지각 포함) XP 예산을 채웠을 때 */
  const cleared = stats.total > 0 && (stats.done + stats.late) >= stats.goal;
  if ((cleared || stats.goalAchieved) && !log.goalBonusGranted) {
    state.coins = coinBalance(state) + DAILY_GOAL_BONUS_COINS;
    log.goalBonusGranted = true;
    addBagItem(state, 'candy', DAILY_GOAL_BONUS_CANDY);
    out.bonus = DAILY_GOAL_BONUS_COINS;
    out.candy = DAILY_GOAL_BONUS_CANDY;
    history.addItem(state, {
      kind: 'item_get',
      name: ITEM_BY_ID.candy.name,
      emoji: ITEM_BY_ID.candy.emoji,
      qty: DAILY_GOAL_BONUS_CANDY,
      coins: DAILY_GOAL_BONUS_COINS,
      itemId: 'candy',
      source: 'bonus',
      note: '하루 목표 100% 달성 보너스',
    });
  }
  return out;
}

/* ── 도감 마일스톤 보너스 ─────────────────────────
 * 도감(컬렉션)의 고유 포켓몬 등록 수(pokedex.length — 도감 화면·통계의 '도감 N종' 카운트와 같다.
 * 이로치는 별도 항목으로 한 마리씩 센다)가 단위(기본 10마리)에 도달할 때마다(10·20·30…)
 * 보너스 코인(기본 200)을 지급한다. 설정(단위·코인)은 부모님 잠금 영역에서만 바꿀 수 있다.
 * state.dexMilestone.reached 에 마지막으로 정산한 도감 수(단위 배수)를 두어 중복 지급을 막고,
 * 기존 세이브·단위 변경 때는 소급 폭주 없이 현재 이하 기준으로만 맞춘다. */
export function dexCount(state) {
  return state && state.pokemon && Array.isArray(state.pokemon.pokedex) ? state.pokemon.pokedex.length : 0;
}

export function dexMilestoneConfig(state) {
  const s = state && state.settings ? state.settings : {};
  return {
    unit: clampDexUnit(s.dexMilestoneUnit, DEX_MILESTONE_UNIT_DEFAULT),
    coins: clampDexCoins(s.dexMilestoneCoins, DEX_MILESTONE_COINS_DEFAULT),
  };
}

/** 지금 도감 수에서 이미 지나온 단위(예: 도감 27마리·단위 10 → 20) */
export function dexMilestoneFloor(count, unit) {
  const u = Math.max(1, Math.round(Number(unit) || DEX_MILESTONE_UNIT_DEFAULT));
  const c = Math.max(0, Math.floor(Number(count) || 0));
  return Math.floor(c / u) * u;
}

/** 다음 보너스까지 받을 단위(예: 도감 27마리·단위 10 → 30) */
export function nextDexMilestone(count, unit) {
  const u = Math.max(1, Math.round(Number(unit) || DEX_MILESTONE_UNIT_DEFAULT));
  const c = Math.max(0, Math.floor(Number(count) || 0));
  return (Math.floor(c / u) + 1) * u;
}

/** 기준점을 현재 도감 수 이하로 다시 맞춘다(지급 없음) — 기존 세이브 마이그레이션·단위/코인 설정 변경 때 */
export function rebaseDexMilestone(state) {
  if (!state) return 0;
  if (!state.dexMilestone || typeof state.dexMilestone !== 'object') state.dexMilestone = { reached: 0 };
  const { unit } = dexMilestoneConfig(state);
  const base = dexMilestoneFloor(dexCount(state), unit);
  state.dexMilestone.reached = base;
  return base;
}

/**
 * 도감이 늘어 새 단위 구간을 넘었으면 그만큼 보너스 코인을 지급하고 기록에 남긴다.
 * · reached 는 반드시 현재 단위의 배수여야 한다 — 아니면(다른 기기에서 단위가 바뀐 세이브 등)
 *   소급 폭주 없이 현재 기준으로 맞추기만 한다.
 * · 코인이 0이면 꺼진 설정 — 지급하지 않고 기준만 앞으로 옮긴다.
 * @returns {{granted:number, coins:number, milestones:number[], count:number}}
 */
export function reconcileDexMilestone(state) {
  const out = { granted: 0, coins: 0, milestones: [], count: 0 };
  if (!state || !state.pokemon || !Array.isArray(state.pokemon.pokedex)) return out;
  const { unit, coins } = dexMilestoneConfig(state);
  const count = state.pokemon.pokedex.length;
  out.count = count;
  out.coins = coins;
  const current = dexMilestoneFloor(count, unit);
  if (!state.dexMilestone || typeof state.dexMilestone !== 'object') state.dexMilestone = { reached: current };
  let reached = Math.max(0, Math.round(Number(state.dexMilestone.reached) || 0));
  if (reached % unit !== 0 || reached > current) reached = current;
  if (current > reached) {
    const steps = Math.round((current - reached) / unit);
    for (let i = 1; i <= steps; i += 1) {
      const milestone = reached + unit * i;
      if (coins > 0) {
        state.coins = coinBalance(state) + coins;
        out.granted += coins;
        out.milestones.push(milestone);
        history.addItem(state, {
          kind: 'item_get',
          name: `도감 ${milestone}마리 달성 보너스`,
          emoji: '🏅',
          qty: 1,
          coins,
          itemId: null,
          source: 'dex_milestone',
          note: `도감 ${milestone}마리 달성`,
        });
      }
    }
    reached = current;
  }
  state.dexMilestone.reached = reached;
  return out;
}

/**
 * 도감 마일스톤 알림 문구 — 코인이 실제로 지급된 단위마다 한 줄씩(오름차순).
 * 예: ['🎉 도감 10마리 달성! +200 🪙'] · 한 번에 여러 단위를 건너뛰면 ['🎉 도감 10마리 달성! +200 🪙', '🎉 도감 20마리 달성! +200 🪙']
 * 안드로이드 Shop.kt 의 dexMilestoneMessages 와 같은 규칙·같은 문구를 쓴다.
 */
export function dexMilestoneMessages(res) {
  if (!res || !Array.isArray(res.milestones) || !res.milestones.length) return [];
  const coins = Math.round(Number(res.coins) || 0);
  if (!(coins > 0)) return [];
  return res.milestones
    .map((m) => Math.round(Number(m) || 0))
    .filter((m) => m > 0)
    .sort((a, b) => a - b)
    .map((m) => `🎉 도감 ${m}마리 달성! +${coins} 🪙`);
}

/** 부모님 설정 — 단위·코인을 바꾸고 기준점을 현재 도감 수 이하로 맞춘다(소급 지급 없음) */
export function setDexMilestoneSettings(state, opts = {}) {
  if (!state) return { unit: DEX_MILESTONE_UNIT_DEFAULT, coins: DEX_MILESTONE_COINS_DEFAULT };
  if (!state.settings || typeof state.settings !== 'object') state.settings = {};
  if (opts.unit !== undefined) state.settings.dexMilestoneUnit = clampDexUnit(opts.unit, state.settings.dexMilestoneUnit || DEX_MILESTONE_UNIT_DEFAULT);
  if (opts.coins !== undefined) state.settings.dexMilestoneCoins = clampDexCoins(opts.coins, state.settings.dexMilestoneCoins ?? DEX_MILESTONE_COINS_DEFAULT);
  rebaseDexMilestone(state);
  return dexMilestoneConfig(state);
}

/* ── 구매 ───────────────────────────────────────── */
export function buyItem(state, id, qty = 1) {
  const item = ITEM_BY_ID[id];
  if (!item) return { ok: false, reason: 'unknown' };
  if (item.unique && state.shinyCharm) return { ok: false, reason: 'owned' };
  const n = item.unique ? 1 : Math.max(1, Math.min(99, Math.round(Number(qty) || 1)));
  const cost = item.price * n;
  const coins = coinBalance(state);
  if (coins < cost) return { ok: false, reason: 'coins', cost, coins };
  state.coins = coins - cost;
  if (item.unique) state.shinyCharm = true;
  else addBagItem(state, item.id, n);
  history.addItem(state, {
    kind: 'item_get',
    name: item.name,
    emoji: item.emoji,
    qty: n,
    coins: -cost,
    itemId: item.id,
    source: 'shop',
    note: '상점에서 구매',
  });
  return { ok: true, item, count: n, cost, coins: state.coins };
}

/* ── 되팔기 ─────────────────────────────────────── */
/**
 * 가방 아이템 되팔기 — 구매가를 100% 그대로 코인으로 돌려받는다.
 * 빛나는 부적은 가방이 아니라 보유 플래그(state.shinyCharm)라서, 팔면 그 플래그를 끈다.
 * @returns {{ok:boolean, reason?:string, item?:object, count?:number, refund?:number}}
 */
export function sellItem(state, id, n = 1) {
  const item = ITEM_BY_ID[id];
  if (!item) return { ok: false, reason: 'unknown' };
  if (item.unique) {
    if (!state.shinyCharm) return { ok: false, reason: 'empty' };
    state.shinyCharm = false;
    state.coins = coinBalance(state) + item.price;
    history.addItem(state, {
      kind: 'item_sell',
      name: item.name,
      emoji: item.emoji,
      qty: 1,
      coins: item.price,
      itemId: item.id,
      source: 'sell',
      note: '되팔기',
    });
    return { ok: true, item, count: 1, refund: item.price };
  }
  const have = bagCount(state, id);
  if (have < 1) return { ok: false, reason: 'empty' };
  const count = Math.max(1, Math.min(Math.round(Number(n) || 1), have));
  const refund = item.price * count;
  addBagItem(state, id, -count);
  state.coins = coinBalance(state) + refund;
  history.addItem(state, {
    kind: 'item_sell',
    name: item.name,
    emoji: item.emoji,
    qty: count,
    coins: refund,
    itemId: item.id,
    source: 'sell',
    note: '되팔기',
  });
  return { ok: true, item, count, refund };
}

/* ── 가방 사용 ──────────────────────────────────── */
/** 🍬 이상한 사탕 — 현재 포켓몬에게 +25 XP (부화·진화·졸업은 다음 reconcileProgression에서 처리) */
export function useCandy(state) {
  if (bagCount(state, 'candy') < 1) return { ok: false, reason: 'empty' };
  if (!state.pokemon || !state.pokemon.current) return { ok: false, reason: 'no-pokemon' };
  addBagItem(state, 'candy', -1);
  const granted = game.grantXp(state, CANDY_XP);
  history.addItem(state, {
    kind: 'item_use',
    name: ITEM_BY_ID.candy.name,
    emoji: ITEM_BY_ID.candy.emoji,
    qty: 1,
    xp: granted,
    itemId: 'candy',
    source: 'use',
    note: '지금 포켓몬에게 XP',
  });
  return { ok: true, granted };
}

/** 🌿 성격 민트 — 부화한 포켓몬의 성격을 25종 중 다른 성격으로 바꾼다 */
export function useMint(state) {
  if (bagCount(state, 'mint') < 1) return { ok: false, reason: 'empty' };
  const p = state.pokemon && state.pokemon.current;
  if (!p || p.stage === 'egg' || !p.speciesId) return { ok: false, reason: 'egg' };
  const pool = game.NATURES.filter((n) => n !== p.nature);
  if (!pool.length) return { ok: false, reason: 'egg' };
  addBagItem(state, 'mint', -1);
  const from = p.nature;
  const to = pool[Math.floor(Math.random() * pool.length)];
  p.nature = to;
  history.addItem(state, {
    kind: 'item_use',
    name: ITEM_BY_ID.mint.name,
    emoji: ITEM_BY_ID.mint.emoji,
    qty: 1,
    itemId: 'mint',
    source: 'use',
    note: `성격 ${from} → ${to}`,
  });
  return { ok: true, from, to };
}

/**
 * 🥚 등급별 알 — 가방의 알을 하나 써서 지금 알/포켓몬을 새 알로 교체한다.
 * (이미 도감에 등록된 진화 단계는 도감에 그대로 남는다.)
 */
export function useEgg(state, id) {
  const item = ITEM_BY_ID[id];
  if (!item || !item.egg) return { ok: false, reason: 'unknown' };
  if (bagCount(state, id) < 1) return { ok: false, reason: 'empty' };
  const key = state.meta.activeDate;
  const stats = game.dayStats(state, key);
  const prev = state.pokemon.current;
  addBagItem(state, id, -1);
  const egg = game.newEgg(state, {
    xpBaseDate: key,
    xpBaseDayValue: stats.xpEarned,
    eggTier: item.egg,
  });
  state.pokemon.current = egg;
  history.addItem(state, {
    kind: 'item_use',
    name: item.name,
    emoji: item.emoji,
    qty: 1,
    itemId: item.id,
    source: 'use',
    note: prev ? `${prev.stage === 'egg' ? '알' : (prev.name || '포켓몬')} → 새 알` : '새 알로 교체',
  });
  return {
    ok: true,
    tier: item.egg,
    prevName: prev ? (prev.stage === 'egg' ? '알' : (prev.name || '포켓몬')) : null,
    prevStage: prev ? prev.stage : null,
  };
}

/* ── 화면 ───────────────────────────────────────── */
/** 받침 유무에 맞는 조사를 고른다(리아코를 / 고래왕을, 고급 알을 / 민트를) */
function josa(word, withBatchim, withoutBatchim) {
  const s = String(word || '').trim();
  if (!s) return withoutBatchim;
  const code = s.charCodeAt(s.length - 1);
  if (code < 0xac00 || code > 0xd7a3) return withoutBatchim;
  return ((code - 0xac00) % 28) ? withBatchim : withoutBatchim;
}

const view = { tab: 'shop', qty: {} };

function qtyOf(id) {
  return Math.max(1, Math.min(99, Math.round(Number(view.qty[id]) || 1)));
}

/**
 * 상점 '빛나는 부적' 카드·보유 섹션에 보여 줄 이로치 천장 한 줄.
 * 예: 부적 보유 '보유 중 · 천장 3 / 12 · 다음 알 12.5%' · 미보유 '천장 3 / 40 · 다음 알 3.1%'
 * 하드 천장 직전(확률 100%)이면 '다음 알 100% 확정!'. 확률·상수는 game.shinyPityInfo 를 그대로 쓴다.
 */
export function shinyPityLine(state) {
  const info = game.shinyPityInfo(state);
  const next = info.guaranteed ? '다음 알 100% 확정!' : `다음 알 ${(info.rate * 100).toFixed(1)}%`;
  return `${info.hasCharm ? '보유 중 · ' : ''}천장 ${info.progress} / ${info.cap} · ${next}`;
}

function itemRow(item, st) {
  const owned = item.unique && st.shinyCharm;
  const bag = item.unique ? 0 : bagCount(st, item.id);
  const q = qtyOf(item.id);
  const total = item.price * (item.unique ? 1 : q);
  const afford = coinBalance(st) >= total;
  /* 빛나는 부적 카드에는 현재 천장 진행도와 다음 알 확률을 한 줄로 표시한다 */
  const pity = item.unique ? `<p class="hint pity-line" data-pity="shop">${esc(shinyPityLine(st))}</p>` : '';
  return `<div class="shop-item${item.tier ? ` tier-${item.tier}` : ''}" data-item="${item.id}">
    <span class="shop-ico" aria-hidden="true">${item.emoji}</span>
    <div class="shop-main">
      <div class="shop-name">${esc(item.name)}${bag ? ` <span class="bag-badge">가방 ${bag}</span>` : ''}</div>
      <p class="hint">${esc(item.desc)}</p>
      ${pity}
    </div>
    <div class="shop-buy">
      ${item.unique
    ? (owned
      ? '<span class="owned-tag">보유 중</span>'
      : `<button type="button" class="btn primary small" data-buy="${item.id}">${item.price} 🪙</button>`)
    : `<div class="qty-pick" role="group" aria-label="${esc(item.name)} 수량">
          <button type="button" data-q="${item.id}" data-d="-1" aria-label="수량 줄이기">−</button>
          <span>${q}</span>
          <button type="button" data-q="${item.id}" data-d="1" aria-label="수량 늘리기">+</button>
        </div>
        <button type="button" class="btn primary small${afford ? '' : ' is-poor'}" data-buy="${item.id}" title="${afford ? '' : '코인이 부족해요'}">${total} 🪙</button>`}
    </div>
  </div>`;
}

function bagRow(item, st) {
  const n = bagCount(st, item.id);
  return `<div class="shop-item${item.tier ? ` tier-${item.tier}` : ''}" data-item="${item.id}">
    <span class="shop-ico" aria-hidden="true">${item.emoji}</span>
    <div class="shop-main">
      <div class="shop-name">${esc(item.name)} <b class="bag-qty">×${n}</b></div>
      <p class="hint">${esc(item.desc)}</p>
    </div>
    <div class="shop-buy">
      <button type="button" class="btn small" data-use="${item.id}"${n > 0 ? '' : ' disabled'}>사용</button>
      <button type="button" class="btn small ghost" data-sell="${item.id}"${n > 0 ? '' : ' disabled'}>되팔기 (+${item.price} 🪙)</button>
    </div>
  </div>`;
}

function bagHTML(st) {
  const rows = SHOP_ITEMS
    .filter((it) => !it.unique)
    .filter((it) => bagCount(st, it.id) > 0)
    .map((it) => bagRow(it, st));
  const charm = `<div class="shop-item${st.shinyCharm ? ' owned' : ''}" data-item="charm">
    <span class="shop-ico" aria-hidden="true">✨</span>
    <div class="shop-main">
      <div class="shop-name">빛나는 부적</div>
      <p class="hint pity-line" data-pity="bag">${esc(st.shinyCharm ? shinyPityLine(st) : `아직 없어요 · ${shinyPityLine(st)}`)}</p>
    </div>
    <div class="shop-buy">${st.shinyCharm ? `<button type="button" class="btn small ghost" data-sell="charm">되팔기 (+400 🪙)</button>` : '<span class="muted" style="font-size:.78rem">미보유</span>'}</div>
  </div>`;
  const empty = rows.length === 0
    ? '<p class="empty" style="padding:14px 4px">가방이 비어 있어요.<br><span class="muted">상점에서 사탕·민트·알을 사 보세요.</span></p>'
    : '';
  return rows.join('') + empty + charm;
}

function renderShop(wrap) {
  const st = getState();
  if (!st) return;
  const coins = wrap.querySelector('#shopCoins');
  if (coins) coins.textContent = `🪙 ${coinBalance(st)}`;
  wrap.querySelectorAll('[data-tab]').forEach((b) => {
    const on = b.dataset.tab === view.tab;
    b.classList.toggle('active', on);
    b.setAttribute('aria-selected', on ? 'true' : 'false');
  });
  const body = wrap.querySelector('#shopBody');
  if (!body) return;
  if (view.tab === 'bag') body.innerHTML = bagHTML(st);
  else {
    body.innerHTML = SHOP_ITEMS.map((it) => itemRow(it, st)).join('')
      + '<p class="hint shop-foot">코인은 루틴을 체크할 때 얻는 XP와 똑같이 쌓이고, 하루 목표를 100% 채우면 보너스 +30 🪙 와 🍬 이상한 사탕 1개를 더 받아요.</p>';
  }
  wrap.dataset.rendered = '1';
}

async function onShopClick(e) {
  const st = getState();
  if (!st) return;
  const buyBtn = e.target.closest('[data-buy]');
  if (buyBtn) {
    const id = buyBtn.dataset.buy;
    const res = buyItem(st, id, qtyOf(id));
    if (!res.ok) {
      if (res.reason === 'coins') toast(`코인이 부족해요 (필요 ${res.cost} 🪙 · 보유 ${res.coins} 🪙)`, { kind: 'warn' });
      else if (res.reason === 'owned') toast('빛나는 부적은 이미 보유하고 있어요', { kind: 'info' });
      return;
    }
    view.qty[id] = 1;
    refresh();
    const wrap = document.querySelector('.shop-wrap');
    if (wrap) renderShop(wrap);
    toast(`🛒 ${res.item.name} ${res.count}개를 샀어요 (−${res.cost} 🪙)`, { kind: 'ok' });
    return;
  }

  const qBtn = e.target.closest('[data-q]');
  if (qBtn) {
    const id = qBtn.dataset.q;
    view.qty[id] = qtyOf(id) + (Number(qBtn.dataset.d) || 0);
    const wrap = document.querySelector('.shop-wrap');
    if (wrap) renderShop(wrap);
    return;
  }

  const sellBtn = e.target.closest('[data-sell]');
  if (sellBtn) {
    const id = sellBtn.dataset.sell;
    const item = ITEM_BY_ID[id];
    if (!item) return;
    const have = item.unique ? (st.shinyCharm ? 1 : 0) : bagCount(st, id);
    if (have < 1) { toast('가방에 그 아이템이 없어요', { kind: 'warn' }); return; }
    const ok = await confirmSheet({
      title: `${item.name}${josa(item.name, '을', '를')} 되팔까요?`,
      message: `가방에서 1개를 팔고 <b>${item.price} 🪙</b>를 돌려받아요(구매가 100% 환불).`,
      confirmText: `되팔기 (+${item.price} 🪙)`,
    });
    if (!ok) { setTimeout(() => openShop('bag'), 90); return; }
    const res = sellItem(st, id);
    if (!res.ok) { toast('가방에 그 아이템이 없어요', { kind: 'warn' }); return; }
    refresh();
    toast(`💰 ${res.item.name} ${res.count}개를 팔아 +${res.refund} 🪙 받았어요`, { kind: 'ok' });
    setTimeout(() => openShop('bag'), 90);
    return;
  }

  const useBtn = e.target.closest('[data-use]');
  if (!useBtn) return;
  const id = useBtn.dataset.use;
  const item = ITEM_BY_ID[id];
  if (!item) return;

  if (id === 'candy') {
    const res = useCandy(st);
    if (!res.ok) { toast('가방에 이상한 사탕이 없어요', { kind: 'warn' }); return; }
    refresh();
    const wrap = document.querySelector('.shop-wrap');
    if (wrap) renderShop(wrap);
    toast(`🍬 이상한 사탕 사용! +${Math.round(res.granted)} XP`, { kind: 'ok' });
    return;
  }

  if (id === 'mint') {
    const res = useMint(st);
    if (!res.ok) {
      toast(res.reason === 'egg'
        ? '알 상태에서는 성격을 바꿀 수 없어요. 부화한 뒤에 사용해 주세요.'
        : '가방에 성격 민트가 없어요', { kind: 'warn', ms: 3200 });
      return;
    }
    refresh();
    const wrap = document.querySelector('.shop-wrap');
    if (wrap) renderShop(wrap);
    toast(`🌿 성격이 ${res.from} → ${res.to}(으)로 바뀌었어요`, { kind: 'ok' });
    return;
  }

  if (item.egg) {
    const cur = st.pokemon.current;
    const curName = cur ? (cur.stage === 'egg' ? '알' : (cur.name || '포켓몬')) : null;
    const ok = await confirmSheet({
      title: `${item.name}${josa(item.name, '을', '를')} 쓸까요?`,
      message: `${curName ? `지금 키우는 ${curName}${josa(curName, '을', '를')} 버리고 ` : ''}새 ${item.name}${josa(item.name, '을', '를')} 받습니다.${cur && cur.stage !== 'egg' ? ' <b>지금까지 쌓은 XP는 사라지고</b>, 이미 도감에 등록된 진화형은 그대로 남아요.' : ' 알에 쌓인 XP는 사라져요.'}`,
      confirmText: '새 알로 바꾸기',
    });
    /* 취소하면 가방으로 돌아온다(알은 그대로 보관) — 확인 시트가 닫힌 뒤에 다시 연다 */
    if (!ok) { setTimeout(() => openShop('bag'), 90); return; }
    const res = useEgg(st, id);
    if (!res.ok) { toast('가방에 그 알이 없어요', { kind: 'warn' }); return; }
    refresh();
    const wrap = document.querySelector('.shop-wrap');
    if (wrap) renderShop(wrap);
    toast(`${item.emoji} ${item.name}${josa(item.name, '이', '가')} 도착했어요! 곧 종이 정해져요`, { kind: 'ok', ms: 3200 });
    closeSheet();
  }
}

export function openShop(tab = 'shop') {
  view.tab = tab === 'bag' ? 'bag' : 'shop';
  view.qty = {};
  const wrap = document.createElement('div');
  wrap.className = 'shop-wrap';
  wrap.innerHTML = `
    <div class="shop-head-row">
      <span class="shop-balance">내 코인 <b id="shopCoins">🪙 0</b></span>
      <span class="sub">1 XP = 1 🪙</span>
    </div>
    <div class="shop-tabs" role="tablist" aria-label="상점과 가방">
      <button type="button" role="tab" data-tab="shop" aria-selected="true">🛒 상점</button>
      <button type="button" role="tab" data-tab="bag" aria-selected="false">🎒 가방</button>
    </div>
    <div class="shop-body" id="shopBody"></div>
  `;
  wrap.querySelector('.shop-tabs').addEventListener('click', (e) => {
    const b = e.target.closest('[data-tab]');
    if (!b) return;
    view.tab = b.dataset.tab === 'bag' ? 'bag' : 'shop';
    renderShop(wrap);
  });
  wrap.querySelector('#shopBody').addEventListener('click', (e) => { onShopClick(e); });
  renderShop(wrap);
  openSheet({
    title: '🛒 상점 · 🎒 가방',
    subtitle: '루틴을 체크하면 XP와 같은 양의 코인이 쌓여요. 부모님 잠금 없이 서은이가 직접 사고 쓸 수 있어요.',
    content: wrap,
    actions: [{ label: '닫기', kind: 'ghost' }],
  });
  return wrap;
}
