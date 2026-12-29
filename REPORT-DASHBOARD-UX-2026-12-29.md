# REPORT-DASHBOARD-UX-2026-12-29

## Scope / constraints

- Frontend only; no backend/API/auth changes.
- Read-only diagnosis then reshape on branch `dashboard-ux-2026-12-29` (from `origin/main` at `b83fb9a`). No merge. No tmux. No cleanup/deletions/discards/untracked removal. No `.env` read and no credentials printed.
- Environment: Neon / tower machine (EliteDesk), `/home/kopek/feedline`, containerized stack (`feedline-feedline-1`, `feedline-postgres-1`, `feedline-kafka-1`).

## Symptom (reported)

- Operator phone: the Ops control panel (admin key, Use/Clear, auto-refresh, Refresh now, Pause auto-refresh, Mute alerts, Density, Status stream) sat in the sticky top bar, so the first phone screen was eaten.
- No global search across all items (news + jobs + sports); the only search boxes were the per-section ones (Explorer, Jobs, Sports).
- No top-bar health dot; health visibility depended only on the status banner / status strip.

## Step 0 — source verification (no mismatch; all existing machinery reused)

- `index.html` section order (unchanged relative order): `header.topbar` -> `#overall-status` -> `#status-strip` -> `#view-reader` (`data-panel`: clusters, items, jobs, sports, officials, importance, published, subscribe) -> `#view-ops` (health, sources, admin) -> scripts (`/ops.js`, `/view.js`, `/subscribe.js`, `/status.js`, `/officials.js`, inline SW registration).
- `ops.js` startup (end of file): `setDefaultWindow(); setAutoRefresh(true); applyDensity(); applyMute(); toggleStreams();` then async IIFE: `await loadCategories()` -> `await loadHealth()` -> `restoreFromUrl/renderSourcePicker/renderChips/renderSportsChips/updateOverallStatus()` -> `loadItems/loadJobs/loadSports/loadClusters/loadImportance/loadPublished()` (fire-and-forget).
- Existing search machinery: Explorer `q` (`if (q) params.set('q', q)` in `buildItemsQuery`), Jobs keyword (`buildJobsQuery` sets `q`), Sports keyword (`buildSportsQuery` sets `q`), all via the items API `q` param (full-text over title+summary). Reader/Ops toggle: view.js (hash -> localStorage `feedline.view` -> Reader; buttons `view-reader-btn`/`view-ops-btn`). Health events: `updateOverallStatus()` dispatches `CustomEvent('fl-health', {detail:{actuatorOk,total,up,needing,heartbeatStale,lastCompletedPollCycle}})`.
- No mismatch; no backend changes needed for the global search (the existing items API `q` param already searches all items).

## Changes (BUILD)

1. Sticky top bar (`index.html`, `ops.js`, `ops.css`)
   - Slim top bar (`<header class="topbar" id="topbar">`) with the Feedline name/logo (`h1` "Feedline"), the global search box, the health dot, and the Reader/Ops toggle.
   - Global search box: `<input id="global-search">` with plain-English placeholder `Search news, jobs, sports…` plus a `Clear` button (`#global-search-clear`).
   - Health dot: `<span id="topbar-health" class="health-dot" data-state="checking">`, colored by `data-state` (green `up`, amber `degraded`, red `down`, grey `checking`). Driven by the existing `fl-health` events via a `window` listener (`renderTopBarHealth()`), never silently stale.
   - `.topbar` is now `position: sticky; top: 0; z-index: 40` with `flex-wrap: wrap`; the search input has `min-width: 0` and the top bar wraps on phone width (no horizontal scroll).
2. Global search (one box, all items, existing items API)
   - Typing in `#global-search` (250 ms debounce; Enter also triggers) calls `runGlobalSearch(query)`, which builds `/api/v1/items?q=<query>&size=100` (existing items API `q` param; default newest-first ordering) and shows a results view (`#search-results`, `data-view="search"`).
   - The results view replaces the dashboard (the reader/ops views are hidden while a query is active) and renders each result with a category label (`News`/`Jobs`/`Sports`) derived from the item's source category; newest-first from the API ordering.
   - Clear buttons (`#global-search-clear` and `#search-clear`) return to the normal dashboard.
3. Ops controls to the bottom (`index.html`, `ops.css`)
   - The admin key input, Use Key, Clear, auto-refresh, Refresh now, Pause auto-refresh, Mute alerts, Density, Status stream were moved verbatim out of the top bar into `#ops-controls`, placed after the Subscribe (reader) and Health/Sources/Admin (ops) sections.
   - All handlers/listeners in `ops.js` are unchanged (same ids: `admin-key`, `save-key`, `clear-key`, `auto-refresh`, `refresh-all`, `pause-btn`, `mute-btn`, `density-btn`, `streams-btn`).
4. Nothing else moves
   - Top Stories / Explorer / Jobs / Sports / Officials / importance / Most Published order preserved (asserted by seam test); sortable headers untouched.
   - Health summary cards (the `.stats` cards in the Ops view) kept with the Ops view (choice); the top-bar health dot added for glanceability near the bar.

## Seam / regression test

- New hermetic `DashboardUxSeamTest` (MOCK web environment, no DB, no network): 7 tests.
  - `topBarIsSlimWithGlobalSearchHealthDotAndViewToggle`
  - `topBarComesFirstReaderPanelsStayInOrderOpsControlsComeLast`
  - `globalSearchBoxAndResultsViewPresent`
  - `globalSearchWiringReachesItemsApiWithCategoryLabels`
  - `topBarHealthDotDrivenByFlHealthEvents`
  - `opsControlsAreAtBottomWithHandlersIntact`
  - `servedOpsJsPassesNodeCheck`
- Existing guards (OpsDashboardSeamTest, PwaStaticAssetsTest) still pass.

## Verification

- `mvn clean verify` (full): **BUILD SUCCESS** — `Tests run: 371, Failures: 0, Errors: 0, Skipped: 0`.
- Suite arithmetic vs 364 stated: +7 tests (DashboardUxSeamTest); 0 failures/errors/skips.
- SpotBugs: `BugInstance size is 0`, `Error size is 0`, `No errors/warnings found` (spotbugs:check during verify) — **0**.
- `docker compose up -d --build`: image rebuilt; `feedline-feedline-1` recreated (postgres/kafka healthy).
- Live (localhost and Tailscale `http://100.113.126.45:8080`):
  - `GET /actuator/health` -> `200 {"status":"UP","groups":["liveness","readiness"]}` (same via Tailscale).
  - `GET /api/v1/sources/health` -> `200` (status UP, all sources UP, `heartbeatStale:false`).
  - Load-path endpoints all 200: `/index.html`, `/ops.js`, `/ops.css`, `/view.js`, `/status.js`, `/subscribe.js`, `/officials.js`, `/api/v1/items`, `/api/v1/items?q=market`, `/api/v1/sources/health`.
  - Served `/ops.js` passes `node --check` (exit 0) on both origins.
  - Served `index.html` contains the new top bar, global search box (placeholder `Search news, jobs, sports…`), top-bar health dot, search results view, and the ops controls at the bottom (below the Subscribe and Admin sections).
- Interaction proof (headless Chromium via CDP against the served app):
  - Top bar computed style: `position:sticky; top:0px; z-index:40`.
  - `#topbar-health` reached `data-state="up"` (green) after the health events; initial markup is `data-state="checking"` (grey).
  - Setting `#global-search` to `nba` and dispatching an `input` event (250 ms debounce) showed the search results view, hid the reader/ops views, and rendered result rows with category labels (`search-cat-Sports`, `search-cat-News`), count `52 results for “nba”`. Setting the query to `remotely` produced `search-cat-Jobs` rows.
  - Clicking `#search-clear` returned to the normal dashboard (search view hidden, reader view visible again).
  - DOM order verified: topbar < `#overall-status` < `#status-strip` < `#view-reader` < `#view-ops` < `#search-results` < `#ops-controls`; ops controls after the `data-panel="subscribe"` and `data-panel="admin"` sections.

## Runtime / environment note

- `free -h`: `Mem: 22Gi total, 12Gi used, 3.1Gi free, 1.5Gi shared, 8.9Gi buff/cache, 10Gi available; Swap: 8.0Gi total, 6.5Gi used, 1.5Gi free`.

## Verdict

- `BASE`: `b83fb9a` (`origin/main`) — 364-test baseline; frontend shape verified against source.
- `CODE`: `ed1769d` (`dashboard-ux-2026-12-29`) — slim sticky top bar (brand, global search, health dot, Reader/Ops toggle), global search across all items via the items API with News/Jobs/Sports labels, ops controls moved to the bottom, +7 seam tests.
- `REPORT`: this document (`REPORT-DASHBOARD-UX-2026-12-29.md`), separate commit, parent = code commit.
- `VERIFY`: `mvn clean verify` BUILD SUCCESS (371 tests, 0 failures, 0 errors, 0 skipped; +7 vs 364 stated); SpotBugs 0; docker rebuilt and live endpoints/served JS verified (localhost + Tailscale). HOLD — no merge without grading.
