# Report: Remove Most Published Section (2026-12-29)

- **Branch:** `remove-most-published-2026-12-29` (from `origin/main`, ancestor `4d71a2c` verified)
- **Code Commit:** `52aa841`

## Verdicts

- **BASE:** PASS — `origin/main` contains `4d71a2c` (379-test baseline); Maven 3.9.12 / Java 21.0.13.1 / Docker 29.1.3 verified.
- **CODE:** PASS — Removed Most Published panel, `loadPublished()` and its `sort=published` call, and associated dead state/DOM bindings from `index.html` and `ops.js`. Top Stories sortable headers and `importance` panel remain independent and intact. Backend `sort=published` parameter on `/api/v1/clusters` left untouched as a public API option.
- **REPORT:** PASS — `REPORT-REMOVE-MOST-PUBLISHED-2026-12-29.md` committed separately with parent `52aa841`.
- **VERIFY:** PASS — `mvn clean verify` green (379/379 tests, 0 failures/errors/skipped, SpotBugs 0 bugs/0 errors); live `docker compose up -d --build` healthy on localhost and Tailscale (`100.113.126.45`); 390px CDP check verified panel absence, section order, bidirectional sortable headers, and zero horizontal overflow.

## Step 0 Verification

- `src/main/resources/static/index.html`: `data-panel="published"` ("Most published — ranked by articles") sat between `data-panel="importance"` and `data-panel="items"`.
- `src/main/resources/static/ops.js`: `loadPublished()` fetched `/api/v1/clusters?sinceHours=48&sort=published` and was invoked on initial load, `refreshAll`, and the 15s auto-refresh interval. `renderClusterTable`, `updateSortArrows`, and `onSortableHeaderClick` were shared across `clusters`, `importance`, and `published`, with `loadClusters` and `loadImportance` operating independently.
- `src/main/resources/static/ops.css`: No CSS rules referenced `published`, `importance`, or `clusters`.
- Backend (`ClustersController`, `StoryClusterService.SORT_PUBLISHED`): `sort=published` is a documented query parameter on `/api/v1/clusters`; left intact so the API remains backwards-compatible.

## Build Changes

- `src/main/resources/static/index.html`: Removed `<section ... data-panel="published">` (`-31` lines). Section order is now `Top Stories` (`clusters`) -> `Sports` (`sports`) -> `Jobs` (`jobs`) -> `importance` -> `Explorer` (`items`) -> `Official Releases` (`officials`) -> `Subscribe` (`subscribe`) -> `Ops bottom` (`ops-controls`).
- `src/main/resources/static/ops.js`: Removed `state.panel.published`, `state.clusterSort.published`, `state.lastClusters.published`, `ui.published*` bindings, `loadPublished()`, all three `loadPublished(...)` call sites, and `'published'` branches in `renderClusterTable`, `updateSortArrows`, and `onSortableHeaderClick`.

## Test Suite & Arithmetic

- **Baseline:** 379 tests
- **Removed:** 0
- **Added:** 0
- **Updated:**
  - `OpsDashboardSeamTest.mostPublishedPanelAndImportanceAssetsPresent` -> `OpsDashboardSeamTest.importanceAssetsPresentAndMostPublishedAbsent` (asserts Most Published HTML/JS absent, updated panel order, `importanceScore` present)
  - `DashboardUxSeamTest.topBarComesFirstReaderPanelsStayInOrderOpsControlsComeLast` (asserts `data-panel="published"` absent and `importance` precedes `items`)
  - `DashboardUxSeamTest.servedOpsJsPassesNodeCheck` (unchanged, green)
- **Final Count:** 379 tests run, 0 failures, 0 errors, 0 skipped.

## Verification Output

- `mvn clean verify`: `Tests run: 379, Failures: 0, Errors: 0, Skipped: 0`; SpotBugs `BugInstance size is 0`, `Error size is 0`.
- Live stack (`docker compose up -d --build`):
  - `http://localhost:8080/actuator/health` -> `{"status":"UP","groups":["liveness","readiness"]}`
  - `http://100.113.126.45:8080/actuator/health` -> `{"status":"UP","groups":["liveness","readiness"]}`
- Headless Chrome CDP at 390x844 (`http://localhost:8080/`):
  - Panels in `#view-reader`: `["clusters", "sports", "jobs", "importance", "items", "officials", "subscribe"]`, followed by `#ops-controls` (`opsAfterReader: true`).
  - `[data-panel="published"]` count: `0`; `"Most published"` text present: `false`.
  - `[data-panel="clusters"] th.sortable[data-sort="memberCount"]` toggled `null` -> `descending` (`▼`) -> `ascending` (`▲`).
  - `scrollWidth`: `390`, `innerWidth`: `390` (`overflow: false`).
  - Console errors / uncaught exceptions: `0`.
- Host memory (`free -h`): `Mem: 22Gi total, 8.5Gi used, 9.2Gi free, 6.2Gi buff/cache, 14Gi available; Swap: 8.0Gi total, 0B used, 8.0Gi free`.
