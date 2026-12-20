// fx.js — 효과음과 이벤트 연출(부화/진화/졸업)
import { $sel, sleep } from './util.js';
import { loadSprite, dexNoText } from './ui-kit.js';
import { spriteChain } from './api.js';

/* ── 오디오 ─────────────────────────────────────── */
let ctx = null;

export function unlockAudio() {
  if (!ctx) {
    try {
      const AC = window.AudioContext || window.webkitAudioContext;
      if (AC) ctx = new AC();
    } catch (e) { ctx = null; }
  }
  if (ctx && ctx.state === 'suspended') {
    ctx.resume().catch(() => {});
  }
}

function tone(freq, start, dur, type = 'sine', vol = 0.05) {
  if (!ctx) return;
  try {
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = type;
    osc.frequency.value = freq;
    const t0 = ctx.currentTime + start;
    gain.gain.setValueAtTime(0.0001, t0);
    gain.gain.linearRampToValueAtTime(vol, t0 + 0.015);
    gain.gain.exponentialRampToValueAtTime(0.0001, t0 + dur);
    osc.connect(gain);
    gain.connect(ctx.destination);
    osc.start(t0);
    osc.stop(t0 + dur + 0.03);
  } catch (e) { /* noop */ }
}

export const sfx = {
  check(on) { if (!on) return; tone(880, 0, 0.12, 'triangle', 0.045); tone(1320, 0.06, 0.15, 'triangle', 0.035); },
  uncheck(on) { if (!on) return; tone(420, 0, 0.1, 'sine', 0.035); },
  hatch(on) { if (!on) return; [523, 659, 784, 1046].forEach((f, i) => tone(f, i * 0.085, 0.32, 'sine', 0.05)); },
  evolve(on) { if (!on) return; [392, 523, 659, 880].forEach((f, i) => tone(f, i * 0.07, 0.34, 'triangle', 0.05)); },
  graduate(on) { if (!on) return; [523, 659, 784, 1046, 1318].forEach((f, i) => tone(f, i * 0.1, 0.5, 'sine', 0.055)); tone(261, 0, 0.7, 'sine', 0.03); },
  error(on) { if (!on) return; tone(220, 0, 0.16, 'square', 0.035); },
};

/* ── 연출 큐 ────────────────────────────────────── */
const queue = [];
let playing = false;
const idleWaiters = [];

export function playEvents(events, opts = {}) {
  if (!Array.isArray(events) || !events.length) return;
  const sound = opts.sound !== false;
  for (const ev of events) queue.push({ ev, sound });
  if (!playing) drain();
}

/** v1.6.4 — 부화·진화·졸업 연출이 (큐에 남은 것까지) 모두 끝났는지 */
export function eventsBusy() {
  return playing || queue.length > 0;
}

/**
 * v1.6.4 — 연출이 끝난 뒤에 한 번 실행한다(연출이 없으면 바로).
 * 도감 마일스톤 축하 배너가 부화·진화·졸업 연출에 가리지 않고 그 다음에 뜨도록 쓴다.
 * 연출이 오래 걸려도 maxWait 뒤에는 반드시 실행한다.
 */
export function afterEvents(fn, maxWait = 9000) {
  if (typeof fn !== 'function') return;
  if (!eventsBusy()) { fn(); return; }
  const waiter = { fn, timer: 0 };
  waiter.timer = setTimeout(() => {
    const i = idleWaiters.indexOf(waiter);
    if (i >= 0) idleWaiters.splice(i, 1);
    try { fn(); } catch (e) { console.warn(e); }
  }, maxWait);
  idleWaiters.push(waiter);
}

function flushIdleWaiters() {
  if (eventsBusy()) return;
  const list = idleWaiters.splice(0);
  for (const w of list) {
    clearTimeout(w.timer);
    try { w.fn(); } catch (e) { console.warn(e); }
  }
}

async function drain() {
  playing = true;
  while (queue.length) {
    const item = queue.shift();
    try { await showEvent(item.ev, item.sound); } catch (e) { console.warn(e); }
  }
  playing = false;
  flushIdleWaiters();
}

function sparkleHtml(n = 10) {
  let html = '';
  for (let i = 0; i < n; i += 1) {
    const angle = (Math.PI * 2 * i) / n + Math.random() * 0.4;
    const r = 34 + Math.random() * 34;
    const x = 50 + Math.cos(angle) * r;
    const y = 50 + Math.sin(angle) * r;
    html += `<i style="left:${x}%;top:${y}%;animation-delay:${(Math.random() * 0.9).toFixed(2)}s"></i>`;
  }
  return `<span class="sparkles">${html}</span>`;
}

function confettiHtml(n = 44) {
  const colors = ['#FBBF24', '#34D399', '#60A5FA', '#F472B6', '#F87171', '#A78BFA', '#FDE68A'];
  let html = '';
  for (let i = 0; i < n; i += 1) {
    const left = Math.random() * 100;
    const delay = (Math.random() * 0.5).toFixed(2);
    const dur = (1.4 + Math.random() * 1.3).toFixed(2);
    const color = colors[Math.floor(Math.random() * colors.length)];
    const w = 6 + Math.random() * 6;
    html += `<i style="left:${left.toFixed(1)}%;background:${color};width:${w.toFixed(0)}px;height:${(w * 1.5).toFixed(0)}px;animation-delay:${delay}s;animation-duration:${dur}s"></i>`;
  }
  return `<span class="confetti">${html}</span>`;
}

function kickerFor(ev) {
  if (ev.type === 'hatch') return ev.pokemon.isShiny ? '✨ 이로치 부화!' : '알이 부화했어요!';
  if (ev.type === 'graduate') return '🎓 도감에 등록됐어요!';
  if (ev.pokemon.stageIndex >= 3) return '💫 마지막 진화!';
  return '⚡ 진화했어요!';
}

function showEvent(ev, sound) {
  return new Promise((resolve) => {
    const layer = $sel('#eventLayer');
    if (!layer) { resolve(); return; }
    const p = ev.pokemon || {};
    const urls = spriteChain(p.spriteId, p.isShiny);
    const isGrad = ev.type === 'graduate';
    const chainText = (p.chainNames || []).length > 1
      ? `<p class="event-sub">${(p.chainNames || []).map((n) => String(n)).join(' → ')}</p>`
      : '';

    layer.innerHTML = `
      <div class="event-card">
        <p class="event-kicker">${kickerFor(ev)}</p>
        <div class="event-sprite">
          <span class="halo"></span>
          <img alt="${p.name || ''}" decoding="async">
          ${isGrad ? '<span class="stamp">⭐</span>' : ''}
          ${p.isShiny ? sparkleHtml(12) : ''}
        </div>
        <h3 class="event-name">${p.name || '포켓몬'}${p.isShiny ? ' <span aria-hidden="true">✨</span>' : ''}</h3>
        ${chainText}
        <p class="event-sub">${p.nature || ''} · ${p.generation || 1}세대 · ${dexNoText(p.dexNo)}</p>
        <p class="event-hint">화면을 누르면 넘어가요</p>
        ${isGrad ? confettiHtml() : ''}
      </div>`;
    layer.hidden = false;

    const img = layer.querySelector('.event-sprite img');
    loadSprite(img, urls, p.name || '');
    if (p.isShiny) img.style.filter = 'drop-shadow(0 0 18px rgba(255,215,90,.9))';
    if (isGrad) img.style.transform = 'scale(.92)';

    sfx[ev.type === 'hatch' ? 'hatch' : ev.type === 'graduate' ? 'graduate' : 'evolve'](sound);

    let finished = false;
    const done = () => {
      if (finished) return;
      finished = true;
      layer.hidden = true;
      layer.innerHTML = '';
      layer.removeEventListener('click', done);
      resolve();
    };
    layer.addEventListener('click', done);

    const wait = ev.type === 'hatch' ? 2100 : ev.type === 'graduate' ? 2800 : 2000;
    const guard = setTimeout(done, wait + 2600);
    const startWhenReady = () => setTimeout(() => { clearTimeout(guard); done(); }, wait);
    if (img && !(img.complete && img.naturalWidth)) {
      const t = setTimeout(startWhenReady, 2200);
      img.addEventListener('load', () => { clearTimeout(t); startWhenReady(); }, { once: true });
      img.addEventListener('error', () => { clearTimeout(t); startWhenReady(); }, { once: true });
    } else {
      startWhenReady();
    }
  });
}

export async function flashCheck(el) {
  if (!el) return;
  el.classList.add('jump');
  await sleep(560);
  el.classList.remove('jump');
}
