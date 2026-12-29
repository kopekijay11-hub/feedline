# REPORT-DASHBOARD-TOP-CLEANUP-2026-12-29

## Scope / constraints

- Frontend only; no backend/API/auth changes.
- Branch `dashboard-top-cleanup-2026-12-29` (from `origin/main` at `25ed380`). Fast-forward only; no merge. No tmux. No cleanup/deletions/discards/untracked removal. No `.env` read and no credentials printed.
- Environment: Neon / tower machine (EliteDesk), `/home/kopek/feedline`, containerized stack (`feedline-feedline-1`, `feedline-postgres-1`, `feedline-kafka-1`).

## Symptom (reported)

- Operator phone (from screenshot): the top of the dashboard was three stacked cards — the brand/search top bar, the health status banner (`#overall-status`), and the five pinned stat tiles (`#status-strip` tiles: Sources / Last poll / Outbox waiting / Outbox poisoned / System) — with dead space right on phone width.
- Target: one slim bar (single row on phone), one one-line health strip directly under the bar, and a full-width phone layout (tables scroll within their card, no horizontal scroll).

## Step 0 — source verification (no mismatch)

- Top bar markup: `index.html` `header.topbar#topbar` with `.brand` (F logo + `h1` "Feedline"), `.topbar-search` (global search input + Clear), `#topbar-health` health dot, `.view-switch` (Reader/Ops toggle). A `p.subtitle` read "Operations dashboard · works offline · no external dependencies" (removed from the bar).
- Health/stat markup: `#overall-status` status banner (`.status-banner`, `.status-main`, `#overall-status-text`, `#overall-status-detail`) and the five `.ss-tile` tiles built by `status.js` (Sources / Last poll / Outbox waiting / Outbox poisoned / System). `ops.js` kept the `.stats` cards inside the Ops view health panel (data preserved in Ops bottom).
- CSS breakpoints: `@media (max-width: 1100px)` stacked the top bar into a column; `@media (max-width: 700px)` re-ordered the top bar items into stacked rows (search full width, health dot, toggle on later lines).
- `fl-health` payload (dispatched by `updateOverallStatus()` in `ops.js`): `detail: {actuatorOk, total, up, needing, heartbeatStale, lastCompletedPollCycle}` (an `offline` flag was added frontend-side so the strip can also report offline). `fl-outbox` payload: `{pendingCount, publishedCount, poisonedCount}` or `null` when unavailable.
- Search + Reader/Ops wiring: global search (`#global-search`, 250 ms debounce, `#global-search-clear`, `#search-clear`, `#search-results`) and view switching (`view.js`, buttons `view-reader-btn`/`view-ops-btn`) — unchanged.

## Changes (BUILD)

1. One slim sticky bar, single row on phone (`index.html`, `ops.css`)
   - Dropped the "Operations dashboard · works offline · no external dependencies" subtitle from the bar (and its `.subtitle` CSS rule).
   - `.topbar` is now a slim bar: no card look (removed border/radius/background/box-shadow); still `position: sticky; top: 0; z-index: 40`.
   - Phone breakpoint (`@media (max-width: 700px)`): `.topbar { flex-wrap: nowrap; }` so the bar is a single row (F logo, "Feedline", health dot, search box, Reader/Ops toggle); `.topbar-search { flex: 1 1 0; }` so the search box flexes. Removed the column stacking at `1100px`.
2. One-line health strip directly under the bar (`index.html`, `status.js`, `ops.css`, `ops.js`)
   - Removed the `#overall-status` status banner section and the five `.ss-tile` stat cards from the top.
   - `#status-strip` now renders a single text line driven by the existing `fl-health` / `fl-outbox` events:
     - up: `● All sources healthy · 60/60 up · last poll 52s ago · SYSTEM UP`
     - degraded: `● N of M sources need attention · X/Y up · last poll … · SYSTEM UP` (plain English with counts)
     - down: `● Service health down · last poll — · SYSTEM DOWN`
     - offline: `● Offline — no network connection`
   - Outbox waiting/poisoned segments are appended only when the count is non-zero (`Outbox waiting: N`, `Outbox poisoned: N`).
   - The strip re-renders on every health/outbox event and on the existing 30 s tick (last poll age); `data-state` is set to `ok`/`degraded`/`down`/`loading`/`muted`.
   - Ops toggle alert badge behavior (`ops-alert-count`, mute) preserved.
   - Transient `banner()` messages (admin key saved/cleared, outbox replay/cleanup notices) now go to the strip and restore the health line via `window.refreshStatusStrip`.
3. Phone layout full-width, no horizontal scroll (`ops.css`)
   - `.grid` uses `grid-template-columns: minmax(0, 1fr)` and `.grid > * { min-width: 0; }` so table min-width (760px) no longer blows out the page; tables scroll within their `.table-wrap` (existing scroll-within-card choice).
4. Nothing else moves
   - Section order preserved: `header.topbar` -> `#status-strip` -> `#view-reader` (data-panel: clusters, items, jobs, sports, officials, importance, published, subscribe) -> `#view-ops` (health, sources, admin) -> `#search-results` -> `#ops-controls`.
   - Sortable headers, Jobs/Sports panels, global search behavior, Ops controls at bottom — unchanged.

## Seam / regression test

- Updated `DashboardUxSeamTest` (subtitle/overall-status removal, ordering topbar < status-strip < reader) and `OpsDashboardSeamTest` (css no longer contains `.ss-tile`).
- Added hermetic `DashboardTopCleanupSeamTest` (MOCK web environment, no DB, no network; node required for JS syntax/guard and the strip harness):
  - `topBarIsSingleSlimRowWithBrandSearchHealthDotAndViewToggle`
  - `topBarHasNoCardLookAndStripIsOneLine`
  - `phoneBreakpointKeepsTopBarSingleRow`
  - `healthStripRendersUpDegradedDownAndOutboxConditional` (node harness renders up/degraded/down lines and outbox conditional display)
  - `servedJsPassesNodeCheck` (node --check on `/ops.js`, `/status.js`, `/view.js`, `/subscribe.js`, `/officials.js`)
- Suite arithmetic vs 371: **376 tests** (371 + 5), 0 failures, 0 errors, 0 skipped.

## Verification

- `mvn clean verify`: **BUILD SUCCESS** — `Tests run: 376, Failures: 0, Errors: 0, Skipped: 0`; SpotBugs: `BugInstance size is 0`, `Error size is 0`, `No errors/warnings found` (0).
- `docker compose up -d --build`: image rebuilt; `feedline-feedline-1` recreated (postgres/kafka healthy).
- Live (localhost and Tailscale `http://100.113.126.45:8080`):
  - `GET /actuator/health` -> `200 {"status":"UP","groups":["liveness","readiness"]}` (same via Tailscale).
  - `GET /api/v1/sources/health` -> `200`, status UP, all sources UP, `heartbeatStale:false`, `lastCompletedPollCycle` set.
  - Served `/index.html`, `/ops.js`, `/status.js`, `/ops.css`, `/view.js`, `/subscribe.js`, `/officials.js` reachable; served JS passes `node --check`.
- CDP/browser proof at phone viewport (390×844 via `Emulation.setDeviceMetricsOverride`):
  - Top bar: `position:sticky; top:0px`; children `.brand`, `.topbar-search`, `#topbar-health`, `.view-switch` all inside the top bar box (single row), top bar height 64px.
  - Health strip: renders as a single text line (0 element children, no newline in text) with the spec format, e.g. `● All sources healthy · 60/60 up · last poll 30s ago · SYSTEM UP`; live degraded variant also observed: `● 2 of 60 sources need attention · 58/60 up · last poll 0s ago · SYSTEM UP`; `data-state` reflects ok/degraded.
  - No horizontal overflow: `scrollWidth 390 = clientWidth 390`.
  - Search: setting `#global-search` to `nba` and dispatching an `input` event (debounce) showed the search results view (56 result rows, category labels `Sports`/`News`); `#search-clear` restored the reader view.
  - Tables: panel width 366 at 390 viewport; table (min-width 760) contained by `.table-wrap` (`overflow:auto`) and scrolls within its card.
- Operator phone click test: not performed (delivery gate).

## Runtime / environment note

- `free -h`: `Mem: 22Gi total, 13Gi used, 3.0Gi free, 2.0Gi shared, 8.4Gi buff/cache, 8.7Gi available; Swap: 8.0Gi, 6.9Gi, 1.1Gi`.

## Verdict

- `BASE`: `25ed380` (`origin/main`) — 371-test baseline; frontend shape verified against source.
- `CODE`: `9d0a199` (`dashboard-top-cleanup-2026-12-29`) — slim sticky top bar (F logo, "Feedline", health dot, flexing search, Reader/Ops toggle; subtitle dropped), one-line health strip driven by fl-health/fl-outbox (up/degraded/down rendering, outbox segments conditional), five stat cards removed from the top, phone full-width (grid constrained, tables scroll within their card), +5 seam tests.
- `REPORT`: this document (`REPORT-DASHBOARD-TOP-CLEANUP-2026-12-29.md`), separate commit, parent = code commit.
- `VERIFY`: `mvn clean verify` BUILD SUCCESS (376 tests, 0 failures, 0 errors, 0 skipped; +5 vs 371); SpotBugs 0; docker rebuilt; live endpoints/health verified (localhost + Tailscale); CDP phone-viewport (390×844) proof: bar single row + sticky, strip one text line, no horizontal overflow, search works.
- HOLD — no merge without grading.
