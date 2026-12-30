// Feedline PWA service worker.
// - Cache name is build-stamped per deploy via Maven resource filtering (@maven.build.timestamp@)
//   so every build invalidates prior app-shell caches automatically.
// - API responses under /api/** are NEVER cached as fresh data: network-first only.
//   When the network is unavailable, an offline signal (503 + X-Offline header + {offline:true})
//   is returned so the dashboard can label itself offline instead of presenting stale data as live.
// - HTML / navigation requests use network-first with cache fallback so new deploys appear on
//   the first reload without manual site-data clearing, while offline still falls back cleanly.
// - Static app-shell assets (CSS/JS/JSON/icons/manifest) use stale-while-revalidate.
const CACHE_NAME = 'feedline-app-shell-@maven.build.timestamp@';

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

function isHtmlOrNavigation(request, url) {
  return (
    request.mode === 'navigate' ||
    url.pathname === '/' ||
    url.pathname === '/index.html' ||
    url.pathname.endsWith('.html')
  );
}

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches
      .open(CACHE_NAME)
      .then((cache) => cache.addAll(APP_SHELL.map((path) => new Request(path, { cache: 'no-cache' }))))
      .then(() => self.skipWaiting())
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches
      .keys()
      .then((keys) =>
        Promise.all(keys.filter((key) => key !== CACHE_NAME).map((key) => caches.delete(key)))
      )
      .then(() => self.clients.claim())
  );
});

self.addEventListener('fetch', (event) => {
  const url = new URL(event.request.url);

  // API: network-first, never cached as fresh data. Offline -> offline signal, never stale.
  if (url.pathname.startsWith('/api/')) {
    event.respondWith(fetch(event.request).catch(() => offlineResponse()));
    return;
  }

  // HTML / navigation: network-first with cache fallback so deploys take effect on reload.
  if (isHtmlOrNavigation(event.request, url)) {
    event.respondWith(
      fetch(event.request)
        .then((res) => {
          if (res && res.ok) {
            const clone = res.clone();
            event.waitUntil(
              caches.open(CACHE_NAME).then((cache) => cache.put(event.request, clone)).catch(() => {})
            );
          }
          return res;
        })
        .catch(() =>
          caches.match(event.request).then((cached) => cached || caches.match('/index.html') || offlineResponse())
        )
    );
    return;
  }

  // Static app-shell assets: stale-while-revalidate.
  if (APP_SHELL.includes(url.pathname)) {
    event.respondWith(
      caches.open(CACHE_NAME).then((cache) =>
        cache.match(event.request).then((cached) => {
          const networkUpdate = fetch(event.request).then((res) => {
            if (res && res.ok) {
              cache.put(event.request, res.clone());
            }
            return res;
          });
          event.waitUntil(networkUpdate.catch(() => {}));
          return cached || networkUpdate.catch(() => offlineResponse());
        })
      )
    );
    return;
  }

  // Everything else (feeds, actuator, etc.): network-first, not cached by the SW.
  event.respondWith(fetch(event.request));
});
