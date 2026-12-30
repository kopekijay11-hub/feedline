# SW Auto-Update + Bank of Canada Feed-Date Investigation (2026-12-29)

- **Branch:** `sw-autoupdate-boc-2026-12-29`
- **Base:** `origin/main` (`3517ab7`)
- **Code Commit:** `e2aabc1` (`fix(pwa): auto-update service worker via build-stamped cache and network-first HTML`)

## Verdict Lines

- **BASE:** `3517ab7` (`origin/main`, 384 tests, CI green)
- **CODE:** `e2aabc1`
- **REPORT:** `REPORT-SW-BOC-2026-12-29.md` (this commit, parent `e2aabc1`)
- **VERIFY:** `mvn -B clean verify` green — 385 tests run (384 base + 1 new `serviceWorkerJsIsSyntacticallyValid` in `PwaStaticAssetsTest`), 0 failures, 0 errors, 0 skipped; SpotBugs 0 (`BugInstance size is 0`); live `docker compose up -d --build` UP on `http://localhost:8080/actuator/health` and Tailscale `http://100.113.126.45:8080/actuator/health`; CDP 390px dashboard loads (`innerWidth=390`, `scrollWidth=390`, `overflowPx=0`, `swControlled=true`, `swCaches=["feedline-app-shell-2026-12-30T02:38:59Z"]`, `itemCount=7`); `free -h`: 22Gi total, 9.9Gi used, 7.5Gi free, 12Gi available.
- **BOC:** (a) feed genuinely old-dated/sparse — `https://www.bankofcanada.ca/content_type/press-releases/feed/` returns HTTP 200 RSS 1.0 (`Last-Modified: Tue, 29 Dec 2026 19:29:59 GMT`) with 10 items spanning `2026-07-27T10:00:38+00:00` ("2027 schedule", ~155d old) through `2026-12-09T09:47:11+00:00` ("raises the policy rate by 25 basis points to 2¾%", 20d old), average ~13.5d/item with no new releases during the late-December holiday period. All 10 items in Postgres (`items` where `source_id = 8`) match `<dc:date>` to the exact second and were first ingested at `fetched_at = 2026-12-21 08:17:05.651185` (`lastNewItemAt` > 7d -> `contentFreshness=STALE`, score 75/B). Expected interval sanity: `release-calendar.json` specifies `intervalDays: 30` (consistent with 8 policy rate decisions/year + ad-hoc releases). No code change.

---

## Part 1 — Service Worker Auto-Update

### Step 0: Prior Cache Strategy
- `src/main/resources/static/sw.js` used a hardcoded `const CACHE_NAME = 'feedline-app-shell-v1';` that never changed across deploys.
- `APP_SHELL` (`/`, `/index.html`, `/manifest.json`, `/ops.css`, `/ops.js`, `/view.js`, `/subscribe.js`, `/status.js`, `/officials.js`, `/icon-192.png`, `/icon-512.png`) was served **cache-first**, so returning operators received stale HTML/JS/CSS until manually clearing site data.
- `src/main/resources/static/index.html` called `navigator.serviceWorker.register('/sw.js', { scope: '/' })` without `updateViaCache: 'none'` or `reg.update()`.

### Fix
- **Build-stamped cache name:** `pom.xml` configures `maven-resources-plugin` with `@` delimiters and filters only `static/sw.js`, replacing `@maven.build.timestamp@` on every Maven build (`CACHE_NAME = 'feedline-app-shell-@maven.build.timestamp@'`).
- **Lifecycle:** `install` pre-caches `APP_SHELL` with `cache: 'no-cache'` and calls `self.skipWaiting()`; `activate` deletes all caches where `key !== CACHE_NAME` and calls `self.clients.claim()`.
- **Fetch routing:**
  - `/api/*`: network-first, never cached; offline returns `503` + `x-offline: true` + `{"offline":true,"reason":"network-unavailable"}`.
  - HTML / navigation (`isHtmlOrNavigation`): **network-first** with cache fallback (and `offlineResponse()` if uncached).
  - Static app-shell assets (`APP_SHELL`): **stale-while-revalidate** (serves cached asset immediately while updating `CACHE_NAME` in the background via `event.waitUntil`).
- **Registration (`index.html`):** `navigator.serviceWorker.register('/sw.js', { scope: '/', updateViaCache: 'none' }).then((reg) => { reg.update().catch(() => {}); })`.
- **Tests (`PwaStaticAssetsTest`):** Added versioned cache-name assertions (ensuring `@maven.build.timestamp@` is filtered), strategy marker assertions (`skipWaiting()`, `clients.claim()`, `caches.delete(`, `isHtmlOrNavigation`, `updateViaCache: 'none'`, `reg.update()`), and `serviceWorkerJsIsSyntacticallyValid` (`node --check`).

### Two-Deploy Proof (Headless Chrome CDP Simulation)
- Served `src/main/resources/static/` via a local Node HTTP server simulating two deploys:
  - **V1** (`DEPLOY_V1`, `sw.js` stamped `20261229-000001`): `index.html` rendered `DEPLOY_V1`, SW controlled page, `caches.keys()` = `["feedline-app-shell-20261229-000001"]`.
  - **V2** (`DEPLOY_V2`, `sw.js` stamped `20261229-000002`): single `Page.reload` without clearing site data immediately rendered `DEPLOY_V2`; `reg.update()` fetched `/sw.js` (`20261229-000002`), activated via `skipWaiting()` + `clients.claim()`, and deleted the v1 cache (`caches.keys()` = `["feedline-app-shell-20261229-000002"]`).
  - **Offline:** Stopped the origin server and reloaded; cached `DEPLOY_V2` shell loaded and `/api/ping` returned `503` with `x-offline: true` and `{"offline":true,"reason":"network-unavailable"}`.

---

## Part 2 — Bank of Canada Feed-Date Investigation

- **Feed URL:** `https://www.bankofcanada.ca/content_type/press-releases/feed/`
- **Raw fetch (production UA `Feedline/0.1 (+https://github.com/kopekijay11-hub/feedline)`):**
  - HTTP `200 OK`, `Content-Type: application/rss+xml; charset=UTF-8`, `Last-Modified: Tue, 29 Dec 2026 19:29:59 GMT`, RSS 1.0 (`<rdf:RDF>`), channel `<dc:date>2026-12-29T19:29:59+00:00</dc:date>`.
  - Contains 10 `<item>` elements:
    1. `2026-12-09T09:47:11+00:00` — Bank of Canada raises the policy rate by 25 basis points to 2¾%
    2. `2026-12-01T10:00:54+00:00` — Bank of Canada announces finalists for the twelfth annual Governor’s Challenge
    3. `2026-11-16T10:00:04+00:00` — Bank of Canada Governor Tiff Macklem to step down in June 2027
    4. `2026-11-05T16:00:19+00:00` — Joint Statement of the Government of Canada and the Bank of Canada on the Renewal of the Monetary Policy Framework
    5. `2026-10-28T09:47:20+00:00` — Bank of Canada raises the policy rate by 25 basis points to 2½%
    6. `2026-09-10T11:00:09+00:00` — Bank of Canada Board launches process to fill external Deputy Governor position
    7. `2026-09-03T13:20:16+00:00` — Bank of Canada unveils new vertical $20 bank note
    8. `2026-09-02T09:47:53+00:00` — Bank of Canada maintains the policy rate at 2¼%
    9. `2026-07-31T09:30:53+00:00` — G7 2026 Cross-Border Coordination Exercise (CBCE)
    10. `2026-07-27T10:00:38+00:00` — Bank of Canada publishes its 2027 schedule for policy interest rate announcements and other major publications
- **Database comparison (`items` where `source_id = 8`, read-only):**
  - All 10 rows (`id` 130–139) have `published_at` matching `<dc:date>` to the exact second (`2026-12-09 09:47:11` through `2026-07-27 10:00:38`) and `fetched_at = 2026-12-21 08:17:05.651185`.
  - No date-parsing defect; no wrong/stale URL.
