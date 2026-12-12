/* 포켓루틴 서비스 워커 — 같은 출처 파일만 네트워크 우선으로 캐시 */
const CACHE = 'pokeroutine-v1';
const ASSETS = [
  './',
  './index.html',
  './css/app.css',
  './js/main.js',
  './js/ui.js',
  './js/dex.js',
  './js/settings.js',
  './js/game.js',
  './js/store.js',
  './js/api.js',
  './js/util.js',
  './js/ui-kit.js',
  './js/fx.js',
  './js/context.js',
  './manifest.json',
  './icon.svg',
  './icon-192.png',
];

self.addEventListener('install', (event) => {
  event.waitUntil((async () => {
    const cache = await caches.open(CACHE);
    await Promise.all(ASSETS.map(async (url) => {
      try {
        const res = await fetch(url, { cache: 'reload' });
        if (res && res.ok) await cache.put(url, res);
      } catch (e) { /* 일부 파일만 실패해도 설치를 계속한다 */ }
    }));
    self.skipWaiting();
  })());
});

self.addEventListener('activate', (event) => {
  event.waitUntil((async () => {
    const keys = await caches.keys();
    await Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k)));
    self.clients.claim();
  })());
});

async function networkFirst(request) {
  const cache = await caches.open(CACHE);
  try {
    // no-cache 로 보내 항상 서버에 재검증을 요청한다(업데이트가 즉시 반영되도록)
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

self.addEventListener('fetch', (event) => {
  const req = event.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  if (url.origin !== self.location.origin) return;
  event.respondWith(networkFirst(req));
});
