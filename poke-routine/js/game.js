// game.js — XP 계산, 부화/진화/졸업 진행, 오늘의 체크리스트 관리
import {
  dateKey, weekdayOf, addDays, nowHHMM, hhmmToMin, uid, clamp, round1, generationOf,
} from './util.js';
import { DEFAULT_ROUTINES } from './store.js';

export const GRADUATE_XP = 100;
export const THRESHOLDS = [30, 60, 85];
export const STAGE_KEYS = ['egg', 'hatched', 'evolved1', 'evolved2'];
export const BUDGET = { relaxed: 40, evolve: 100, fast: 200 };
export const SHINY_RATE = 1 / 32;

export const NATURES = [
  '명랑', '조심', '대담', '차분', '용감', '온순', '장난', '느긋', '수줍', '의젓',
  '총명', '쾌활', '성실', '냉정', '유순', '겁쟁이', '발랄', '고집', '덤벙', '애교',
  '무사태평', '혼란', '천진난만', '외강내유', '냉소',
];

export function growthBudget(state) {
  return BUDGET[state.settings.growthMode] || BUDGET.evolve;
}

export function goalCount(state, total) {
  const raw = Number(state.settings.dailyGoalCount) || 0;
  if (raw > 0) return Math.max(1, Math.min(Math.round(raw), Math.max(total, 1)));
  return Math.max(total, 1);
}

/** 오늘(또는 지정 날짜)의 XP·달성률 계산. 각 항목의 xpEarned/xpMax 도 함께 갱신한다. */
export function dayStats(state, key) {
  const log = state.dailyLogs[key] || null;
  const items = log ? log.items : [];
  const total = items.length;
  const budget = growthBudget(state);
  const goal = goalCount(state, total);
  const per = budget / goal;
  let done = 0, late = 0, pending = 0, missed = 0, earned = 0;
  for (const it of items) {
    let e = 0;
    if (it.status === 'done') { e = per; done += 1; }
    else if (it.status === 'late') { e = per * 0.7; late += 1; }
    else if (it.status === 'missed') { missed += 1; }
    else pending += 1;
    earned += e;
    it.xpMax = round1(per);
    it.xpEarned = round1(e);
  }
  const xpEarned = Math.min(budget, round1(earned));
  const ratio = total ? (done + late) / total : 0;
  const goalAchieved = xpEarned >= budget - 0.001;
  if (log) {
    log.goal = goal;
    log.goalAchieved = goalAchieved;
  }
  return {
    log, budget, goal, per, total, done, late, pending, missed, xpEarned, ratio,
    percent: budget ? Math.min(100, Math.round((xpEarned / budget) * 100)) : 0,
    goalAchieved,
  };
}

/** 달력/통계용 요약 — 상태를 건드리지 않는다. */
export function summarize(state, log) {
  if (!log || !Array.isArray(log.items) || !log.items.length) {
    return { total: 0, done: 0, ratio: 0, achieved: false, goalReached: false, hasData: false, xp: 0 };
  }
  const total = log.items.length;
  const budget = growthBudget(state);
  const per = budget / goalCount(state, total);
  let done = 0, earned = 0;
  for (const it of log.items) {
    if (it.status === 'done') { done += 1; earned += per; }
    else if (it.status === 'late') { done += 1; earned += per * 0.7; }
  }
  return {
    total, done,
    ratio: total ? done / total : 0,
    achieved: total > 0 && done >= total,
    goalReached: earned >= budget - 0.001,
    hasData: true,
    xp: Math.min(budget, round1(earned)),
  };
}

export function stageIndexFor(xp) {
  if (xp < THRESHOLDS[0]) return 0;
  if (xp < THRESHOLDS[1]) return 1;
  if (xp < THRESHOLDS[2]) return 2;
  return 3;
}

export function liveXp(p, key, dayXp) {
  if (!p) return 0;
  const base = Number(p.xpBase) || 0;
  const diff = p.xpBaseDate === key ? dayXp - (Number(p.xpBaseDayValue) || 0) : dayXp;
  return Math.max(0, base + diff);
}

export function stageVisual(p) {
  const idx = Math.max(0, STAGE_KEYS.indexOf(p.stage));
  const ids = Array.isArray(p.chainIds) && p.chainIds.length ? p.chainIds : (p.speciesId ? [p.speciesId] : []);
  const names = Array.isArray(p.names) && p.names.length
    ? p.names
    : (p.name && p.name !== '알' ? [p.name] : []);
  const lastIdx = Math.max(ids.length - 1, 0);
  const i = Math.min(Math.max(idx - 1, 0), lastIdx);
  return {
    stageIndex: idx,
    spriteId: ids[i] || p.speciesId || 0,
    name: idx === 0 ? '알' : (names[i] || p.name || '포켓몬'),
    chainNames: names.slice(0, 3),
    chainIds: ids.slice(0, 3),
    maxStage: Math.min(Math.max(ids.length, 1), 3),
  };
}

export function newEgg(state, opts = {}) {
  const xpBase = Math.max(0, Number(opts.xpBase) || 0);
  state.pokemon.counter = (Number(state.pokemon.counter) || 0) + 1;
  return {
    id: uid('pk'),
    stage: 'egg',
    speciesId: null,
    dexNo: 0,
    name: '알',
    chainIds: [],
    names: [],
    isShiny: false,
    nature: NATURES[Math.floor(Math.random() * NATURES.length)],
    xp: round1(xpBase),
    nextThreshold: GRADUATE_XP,
    hatchedAt: null,
    placedAt: new Date().toISOString(),
    xpBase,
    xpBaseDate: opts.xpBaseDate || null,
    xpBaseDayValue: Number(opts.xpBaseDayValue) || 0,
    pending: true,
  };
}

export function applyEggSpecies(p, line) {
  if (!p || !line) return;
  p.speciesId = line.baseId;
  p.dexNo = line.baseId;
  p.chainIds = line.chainIds.slice(0, 3);
  p.names = line.names.slice(0, 3);
  p.isShiny = !!line.isShiny;
  p.name = p.names[0] || '알';
  p.pending = false;
}

function snapshotForEvent(p, v) {
  return {
    name: v.name,
    spriteId: v.spriteId,
    isShiny: p.isShiny,
    nature: p.nature,
    dexNo: p.dexNo || p.speciesId || 0,
    stageIndex: v.stageIndex,
    chainNames: v.chainNames,
    generation: generationOf(p.speciesId || 0),
  };
}

export function addToPokedex(state, p) {
  const finalVisual = stageVisual({ ...p, stage: 'evolved2' });
  const entryKey = `${p.speciesId}${p.isShiny ? '-s' : ''}`;
  const now = state.meta.activeDate;
  const existing = state.pokemon.pokedex.find((e) => e.key === entryKey);
  if (existing) {
    existing.count = (Number(existing.count) || 1) + 1;
    existing.lastGraduatedAt = now;
    return existing;
  }
  const entry = {
    key: entryKey,
    id: uid('dx'),
    speciesId: p.speciesId,
    dexNo: p.dexNo || p.speciesId,
    name: finalVisual.name,
    finalId: finalVisual.spriteId || p.speciesId,
    isShiny: !!p.isShiny,
    nature: p.nature,
    generation: generationOf(p.speciesId || 0),
    hatchedAt: p.hatchedAt,
    graduatedAt: now,
    lastGraduatedAt: now,
    chainIds: (p.chainIds || []).slice(0, 3),
    names: (p.names || []).slice(0, 3),
    count: 1,
  };
  state.pokemon.pokedex.push(entry);
  return entry;
}

/** 오늘 XP를 반영해 단계 전환·졸업을 처리하고 연출용 이벤트 목록을 돌려준다. */
export function reconcileProgression(state) {
  const key = state.meta.activeDate;
  const stats = dayStats(state, key);
  const dayXp = stats.xpEarned;
  if (!state.pokemon.current) {
    state.pokemon.current = newEgg(state, { xpBaseDate: key, xpBaseDayValue: dayXp });
  }
  const events = [];
  let guard = 0;

  while (guard < 12) {
    guard += 1;
    const p = state.pokemon.current;
    if (!p) break;
    const xp = liveXp(p, key, dayXp);
    const graduating = xp >= GRADUATE_XP - 0.001;
    const idx = graduating ? 3 : stageIndexFor(xp);
    const cur = Math.max(0, STAGE_KEYS.indexOf(p.stage));
    p.xp = round1(xp);

    if (idx > cur) {
      for (let i = cur + 1; i <= idx; i += 1) {
        p.stage = STAGE_KEYS[i];
        if (i === 1 && !p.hatchedAt) p.hatchedAt = key;
        events.push({
          type: i === 1 ? 'hatch' : 'evolve',
          stageIndex: i,
          pokemon: snapshotForEvent(p, stageVisual(p)),
          xp: round1(xp),
        });
      }
    } else if (idx < cur) {
      p.stage = STAGE_KEYS[idx];
      if (idx === 0) p.hatchedAt = null;
    }

    if (graduating) {
      // 종 정보가 아직 도착하지 않은 알은 도감에 넣지 않는다(다음 갱신 때 처리)
      if (!p.speciesId) break;
      events.push({ type: 'graduate', pokemon: snapshotForEvent(p, stageVisual(p)), xp: GRADUATE_XP });
      addToPokedex(state, p);
      const leftover = Math.max(0, xp - GRADUATE_XP);
      state.pokemon.current = newEgg(state, { xpBase: leftover, xpBaseDate: key, xpBaseDayValue: dayXp });
      continue;
    }
    break;
  }

  const cur = state.pokemon.current;
  if (cur) cur.xp = round1(liveXp(cur, key, dayXp));
  return events;
}

export function normalizePokemonForNewDay(state, prevKey, newKey) {
  const p = state.pokemon.current;
  if (!p) return;
  const prevStats = dayStats(state, prevKey);
  const xp = liveXp(p, prevKey, prevStats.xpEarned);
  p.xpBase = Math.min(xp, GRADUATE_XP - 0.1);
  p.xpBaseDate = newKey;
  p.xpBaseDayValue = 0;
  p.xp = p.xpBase;
}

export function buildLog(state, key, carried = []) {
  const wd = weekdayOf(key);
  const items = state.routines
    .filter((r) => r.active && Array.isArray(r.days) && r.days.includes(wd))
    .map((r) => ({
      id: uid('it'),
      routineId: r.id,
      title: r.title,
      emoji: r.emoji,
      deadline: r.deadline || null,
      isAdHoc: false,
      carryOver: false,
      status: 'pending',
      completedAt: null,
      xpEarned: 0,
      xpMax: 0,
    }));
  for (const c of carried) {
    items.push({
      id: uid('it'),
      routineId: null,
      title: c.title,
      emoji: c.emoji || '📌',
      deadline: c.deadline || null,
      isAdHoc: true,
      carryOver: true,
      status: 'pending',
      completedAt: null,
      xpEarned: 0,
      xpMax: 0,
    });
  }
  return {
    date: key,
    items,
    goal: 0,
    goalAchieved: false,
    confirmed: false,
    createdAt: new Date().toISOString(),
  };
}

export function ensureTodayLog(state, key = state.meta.activeDate, carried = []) {
  if (!state.dailyLogs[key]) state.dailyLogs[key] = buildLog(state, key, carried);
  return state.dailyLogs[key];
}

export function finalizeLog(state, key) {
  const log = state.dailyLogs[key];
  if (!log || log.confirmed) return null;
  const before = dayStats(state, key);
  for (const it of log.items) if (it.status === 'pending') it.status = 'missed';
  const after = dayStats(state, key);
  log.goal = before.goal;
  log.goalAchieved = after.goalAchieved;
  log.confirmed = true;
  log.finalizedAt = new Date().toISOString();
  return log;
}

export function toggleItem(state, itemId) {
  const key = state.meta.activeDate;
  const log = state.dailyLogs[key];
  if (!log) return null;
  const it = log.items.find((i) => i.id === itemId);
  if (!it) return null;
  if (it.status === 'pending' || it.status === 'missed') {
    const now = nowHHMM();
    const deadline = it.deadline || '23:59';
    const late = hhmmToMin(now) > hhmmToMin(deadline);
    it.status = late ? 'late' : 'done';
    it.completedAt = now;
  } else {
    it.status = 'pending';
    it.completedAt = null;
  }
  return it;
}

export function addAdHoc(state, data) {
  const key = state.meta.activeDate;
  const log = ensureTodayLog(state, key);
  const item = {
    id: uid('it'),
    routineId: null,
    title: String(data.title || '').trim().slice(0, 80) || '할 일',
    emoji: data.emoji || '📌',
    deadline: data.deadline || null,
    isAdHoc: true,
    carryOver: !!data.carryOver,
    status: 'pending',
    completedAt: null,
    xpEarned: 0,
    xpMax: 0,
  };
  log.items.push(item);
  return item;
}

export function removeItem(state, itemId) {
  const log = state.dailyLogs[state.meta.activeDate];
  if (!log) return false;
  const idx = log.items.findIndex((i) => i.id === itemId);
  if (idx < 0) return false;
  log.items.splice(idx, 1);
  return true;
}

export function syncRoutineToToday(state, routine) {
  const log = state.dailyLogs[state.meta.activeDate];
  if (!log || !routine) return;
  for (const it of log.items) {
    if (it.routineId === routine.id && it.status === 'pending') {
      it.title = routine.title;
      it.emoji = routine.emoji;
      it.deadline = routine.deadline || null;
    }
  }
}

export function addRoutine(state, data) {
  const r = {
    id: uid('rt'),
    title: String(data.title || '').trim().slice(0, 60) || '새 루틴',
    emoji: data.emoji || '✅',
    deadline: data.deadline || null,
    days: Array.isArray(data.days) && data.days.length ? Array.from(new Set(data.days)).sort((a, b) => a - b) : [0, 1, 2, 3, 4, 5, 6],
    active: data.active !== false,
    createdAt: new Date().toISOString(),
  };
  state.routines.push(r);
  const key = state.meta.activeDate;
  if (r.active && r.days.includes(weekdayOf(key))) {
    const log = ensureTodayLog(state, key);
    log.items.push({
      id: uid('it'), routineId: r.id, title: r.title, emoji: r.emoji, deadline: r.deadline || null,
      isAdHoc: false, carryOver: false, status: 'pending', completedAt: null, xpEarned: 0, xpMax: 0,
    });
  }
  return r;
}

export function updateRoutine(state, data) {
  const r = state.routines.find((x) => x.id === data.id);
  if (!r) return null;
  if (data.title !== undefined) r.title = String(data.title).trim().slice(0, 60) || r.title;
  if (data.emoji !== undefined) r.emoji = String(data.emoji).slice(0, 8) || r.emoji;
  if (data.deadline !== undefined) r.deadline = data.deadline || null;
  if (Array.isArray(data.days) && data.days.length) r.days = Array.from(new Set(data.days)).sort((a, b) => a - b);
  if (data.active !== undefined) r.active = !!data.active;
  syncRoutineToToday(state, r);
  return r;
}

export function deleteRoutine(state, id) {
  const i = state.routines.findIndex((r) => r.id === id);
  if (i < 0) return false;
  state.routines.splice(i, 1);
  const log = state.dailyLogs[state.meta.activeDate];
  if (log) {
    log.items = log.items.filter((it) => !(it.routineId === id && it.status === 'pending'));
  }
  return true;
}

export function streak(state) {
  let count = 0;
  let key = state.meta.activeDate;
  const today = key;
  for (let i = 0; i < 800; i += 1) {
    const log = state.dailyLogs[key];
    if (!log) break;
    const s = summarize(state, log);
    if (!s.achieved) {
      if (key === today) { key = addDays(key, -1); continue; }
      break;
    }
    count += 1;
    key = addDays(key, -1);
  }
  return count;
}

export function totalRecordedDays(state) {
  return Object.values(state.dailyLogs)
    .filter((l) => l.confirmed || l.items.some((i) => i.status !== 'pending'))
    .length;
}

export function nextThresholdFor(xp) {
  if (xp < THRESHOLDS[0]) return { at: THRESHOLDS[0], label: '부화' };
  if (xp < THRESHOLDS[1]) return { at: THRESHOLDS[1], label: '진화' };
  if (xp < THRESHOLDS[2]) return { at: THRESHOLDS[2], label: '진화' };
  return { at: GRADUATE_XP, label: '도감 등록' };
}

export function levelOf(xp) {
  return clamp(5 + Math.floor(xp / 5), 1, 25);
}

/* ── 기본 체크리스트 5개 적용 ───────────────────── */
export function applyDefaultRoutines(state) {
  const key = state.meta.activeDate;
  const log = state.dailyLogs[key] || null;
  const adHoc = log ? log.items.filter((i) => i.isAdHoc) : [];
  const prevByTitle = new Map();
  if (log) {
    for (const it of log.items) if (!it.isAdHoc) prevByTitle.set(it.title, it);
  }
  state.routines = DEFAULT_ROUTINES.map((r) => ({
    id: uid('rt'),
    title: r.title,
    emoji: r.emoji,
    deadline: r.deadline || null,
    days: r.days.slice(),
    active: true,
    createdAt: new Date().toISOString(),
  }));
  const wd = weekdayOf(key);
  const items = [];
  for (const r of state.routines) {
    if (!r.active || !r.days.includes(wd)) continue;
    const prev = prevByTitle.get(r.title);
    const keep = prev && ['done', 'late', 'missed'].includes(prev.status);
    items.push({
      id: uid('it'),
      routineId: r.id,
      title: r.title,
      emoji: r.emoji,
      deadline: r.deadline || null,
      isAdHoc: false,
      carryOver: false,
      status: keep ? prev.status : 'pending',
      completedAt: keep ? (prev.completedAt || null) : null,
      retro: keep ? !!prev.retro : false,
      xpEarned: 0,
      xpMax: 0,
    });
  }
  if (log) {
    log.items = items.concat(adHoc);
  } else if (items.length) {
    state.dailyLogs[key] = {
      date: key, items, goal: 0, goalAchieved: false, confirmed: false,
      createdAt: new Date().toISOString(),
    };
  }
  dayStats(state, key);
  return state.routines.length;
}

/* ── 과거 기록 소급 적용(부모님 전용) ───────────── */
const RETRO_STATUSES = ['pending', 'done', 'late'];

/** 과거 날짜의 항목 상태를 바꾼다. 완료 시각은 알 수 없으므로 retro 표시로 남긴다. */
export function setRetroStatus(state, key, itemId, status) {
  const log = state.dailyLogs[key];
  if (!log || !RETRO_STATUSES.includes(status)) return null;
  const it = log.items.find((i) => i.id === itemId);
  if (!it) return null;
  it.status = status;
  it.retro = true;
  it.completedAt = null;
  log.editedAt = new Date().toISOString();
  return it;
}

/** 과거 날짜 전체를 완료(true) 또는 미완료(false)로 한 번에 채운다. */
export function setRetroAll(state, key, complete) {
  if (!state.dailyLogs[key]) state.dailyLogs[key] = buildLog(state, key, []);
  const log = state.dailyLogs[key];
  if (!log.items.length) return null;
  for (const it of log.items) {
    it.status = complete ? 'done' : 'pending';
    it.retro = true;
    it.completedAt = null;
  }
  log.editedAt = new Date().toISOString();
  return log;
}

/** 히스토리만 다시 계산해 기록 확정 상태를 유지한다(오늘 날짜는 확정하지 않는다). */
export function refreshRetroLog(state, key) {
  const log = state.dailyLogs[key];
  if (!log) return null;
  dayStats(state, key);
  if (key < state.meta.activeDate) log.confirmed = true;
  return log;
}

/** 과거 기록에서 늘어난 XP를 현재 포켓몬에게 실제로 지급한다(중복 지급 방지는 차분 계산). */
export function grantXp(state, delta) {
  const add = round1(Number(delta) || 0);
  if (!(add > 0)) return 0;
  const key = state.meta.activeDate;
  const stats = dayStats(state, key);
  if (!state.pokemon.current) {
    state.pokemon.current = newEgg(state, { xpBaseDate: key, xpBaseDayValue: stats.xpEarned });
  }
  const p = state.pokemon.current;
  const before = liveXp(p, key, stats.xpEarned);
  const next = Math.max(0, round1(before + add));
  p.xpBase = next;
  p.xpBaseDate = key;
  p.xpBaseDayValue = stats.xpEarned;
  p.xp = next;
  return round1(next - before);
}

/**
 * 과거 기록 소급으로 얻은 XP를 현재 포켓몬에게 지급한다.
 * log.xpGranted(이 날짜에서 지금까지 지급한 누적 XP)와 비교해 차분만 준다.
 * 완료를 잠갔다 다시 켜도 이미 준 몫은 다시 주지 않는다(중복 지급 방지).
 */
export function creditRetroXp(state, key, afterXp) {
  const log = state.dailyLogs[key];
  if (!log) return 0;
  const already = Number(log.xpGranted) || 0;
  const delta = round1((Number(afterXp) || 0) - already);
  if (!(delta > 0)) return 0;
  const granted = grantXp(state, delta);
  log.xpGranted = round1(already + granted);
  return granted;
}

export function todayKey() { return dateKey(); }

export function remainingToGoal(state) {
  const s = dayStats(state, state.meta.activeDate);
  return Math.max(0, s.goal - s.done - s.late);
}
