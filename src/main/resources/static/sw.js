// Feedline PWA service worker.
// - App shell (HTML/CSS/JS/icons/manifest) is cached on install for fast repeat loads.
// - API responses under /api/** are NEVER cached as fresh data: network-first only.
//   When the network is unavailable, an offline signal (503 + X-Offline header + {offline:true})
//   is returned so the dashboard can label itself offline instead of presenting stale data as live.
// Cache name is versioned; bump it to invalidate the app shell.
const CACHE_NAME = 'feedline-app-shell-v1';

const APP_SHELL = [
  '/',
  '/index.html',
  '/manifest.json',
  '/ops.css',
  '/ops.js',
  '/view.js',
  '/subscribe.js',
  '/status.js',
  '/officials.js',
  '/icon-192.png',
  '/icon-512.png',
];

function offlineResponse() {
  return new Response(JSON.stringify({ offline: true, reason: 'network-unavailable' }), {
    status: 503,
    statusText: 'Service Unavailable',
    headers: {
      'content-type': 'application/json',
      'x-offline': 'true',
      'cache-control': 'no-store',
    },
  });
}

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE_NAME).then((cache) => cache.addAll(APP_SHELL)).then(() => self.skipWaiting())
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(keys.filter((key) => key !== CACHE_NAME).map((key) => caches.delete(key)))
    ).then(() => self.clients.claim())
  );
});

self.addEventListener('fetch', (event) => {
  const url = new URL(event.request.url);

  // API: network-first, never cached as fresh data. Offline -> offline signal, never stale.
  if (url.pathname.startsWith('/api/')) {
    event.respondWith(
      fetch(event.request).catch(() => offlineResponse())
    );
    return;
  }

  // App shell: cache-first for fast repeat loads; fall back to cached shell page offline.
  if (APP_SHELL.includes(url.pathname)) {
    event.respondWith(
      caches.match(event.request).then((cached) => {
        if (cached) return cached;
        return fetch(event.request).catch(() => caches.match('/index.html'));
      })
    );
    return;
  }

  // Everything else (feeds, actuator, etc.): network-first, not cached by the SW.
  event.respondWith(fetch(event.request));
});
