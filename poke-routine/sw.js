/* 포켓루틴 서비스 워커
   - 앱 셸(HTML/CSS/JS/아이콘/manifest): 네트워크 우선 + 캐시 폴백
   - PokéAPI · PokeAPI sprites(외부): 네트워크 우선 + 런타임 캐시 폴백
   - 자정에 앱을 열지 않아도 다음 실행 때 날짜가 넘어가므로, 셸은 오프라인에서도 뜬다. */
const VERSION = 'v38';
const SHELL_CACHE = `pokeroutine-shell-${VERSION}`;
const RUNTIME_CACHE = `pokeroutine-runtime-${VERSION}`;

const SHELL = [
  './',
  './index.html',
  './css/app.css',
  './js/main.js',
  './js/ui.js',
  './js/dex.js',
  './js/settings.js',
  './js/game.js',
  './js/store.js',
  './js/lock.js',
  './js/sync.js',
  './js/shop.js',
  './js/history.js',
  './js/api.js',
  './js/battle-data.js',
  './js/battle.js',
  './js/battle-ui.js',
  './js/util.js',
  './js/ui-kit.js',
  './js/fx.js',
  './js/context.js',
  './manifest.json',
  './icon.svg',
  './icon-maskable.svg',
  './icon-180.png',
  './icon-192.png',
  './icon-512.png',
];

const API_HOSTS = ['pokeapi.co', 'raw.githubusercontent.com'];
/* Google 로그인·Drive API 요청은 절대 캐시하지 않는다(항상 네트워크 직통) */
const NETWORK_ONLY_HOSTS = ['accounts.google.com', 'www.googleapis.com', 'oauth2.googleapis.com'];
const RUNTIME_MAX = 400;

self.addEventListener('install', (event) => {
  event.waitUntil((async () => {
    const cache = await caches.open(SHELL_CACHE);
    await Promise.all(SHELL.map(async (url) => {
      try {
        const res = await fetch(new Request(url, { cache: 'reload' }));
        if (res && res.ok) await cache.put(url, res);
      } catch (e) { /* 일부 파일만 실패해도 설치는 계속한다 */ }
    }));
    self.skipWaiting();
  })());
});

self.addEventListener('activate', (event) => {
  event.waitUntil((async () => {
    const keys = await caches.keys();
    await Promise.all(keys.filter((k) => k !== SHELL_CACHE && k !== RUNTIME_CACHE).map((k) => caches.delete(k)));
    self.clients.claim();
  })());
});

async function prune(cache, max) {
  try {
    const keys = await cache.keys();
    if (keys.length <= max) return;
    for (const key of keys.slice(0, keys.length - max)) await cache.delete(key);
  } catch (e) { /* noop */ }
}

async function networkFirstShell(request) {
  const cache = await caches.open(SHELL_CACHE);
  try {
    // no-cache: 항상 서버에 재검증을 요청해 업데이트가 바로 반영되게 한다
    const res = await fetch(request, { cache: 'no-cache' });
    if (res && res.status === 200 && res.type === 'basic') cache.put(request, res.clone());
    return res;
  } catch (e) {
    const hit = await cache.match(request, { ignoreSearch: true });
    if (hit) return hit;
    if (request.mode === 'navigate') {
      const shell = await cache.match('./index.html');
      if (shell) return shell;
    }
    throw e;
  }
}

async function networkFirstApi(request) {
  const cache = await caches.open(RUNTIME_CACHE);
  try {
    const res = await fetch(request);
    if (res && (res.ok || res.type === 'opaque')) {
      cache.put(request, res.clone()).then(() => prune(cache, RUNTIME_MAX)).catch(() => {});
    }
    return res;
  } catch (e) {
    const hit = await cache.match(request);
    if (hit) return hit;
    throw e;
  }
}

self.addEventListener('fetch', (event) => {
  const req = event.request;
  if (req.method !== 'GET') return;
  let url;
  try { url = new URL(req.url); } catch (e) { return; }

  if (url.origin === self.location.origin) {
    event.respondWith(networkFirstShell(req));
    return;
  }
  if (NETWORK_ONLY_HOSTS.includes(url.hostname)) {
    return; // respondWith 없음 → 브라우저 기본 네트워크로 그대로 나간다
  }
  if (API_HOSTS.includes(url.hostname)) {
    event.respondWith(networkFirstApi(req));
  }
});
