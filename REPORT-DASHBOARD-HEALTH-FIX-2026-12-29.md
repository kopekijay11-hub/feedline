# REPORT-DASHBOARD-HEALTH-FIX-2026-12-29

## Scope / constraints

- Read-only diagnosis then minimal fix on branch `dashboard-health-fix-2026-12-29` (from `main` at `b847660`). No merge. No tmux. No cleanup/deletions/discards/untracked removal. No `.env` read and no credentials printed.
- Environment: Neon / tower machine (EliteDesk), `/home/kopek/feedline`, containerized stack already running (`feedline-feedline-1`, `feedline-postgres-1`, `feedline-kafka-1`).

## Symptom (reported)

- Operator phone: dashboard health panel stuck on "Checking service health..." (2026-12-29).
- Backend proven healthy: `curl localhost /actuator/health` UP; clusters API returns data; phone browser loads `/actuator/health` UP via Tailscale (`100.113.126.45:8080`); site data cleared; still stuck. Top Stories showed Empty.

## Step 0 — reproduce / trace (source of truth)

### Load-path endpoints (ops.js/status.js) in order

`index.html` loads (defer, in order): `/ops.js`, `/view.js`, `/subscribe.js`, `/status.js`, `/officials.js` (+ inline SW registration). `view.js`/`subscribe.js`/`status.js`/`officials.js` all pass `node --check`.

`ops.js` startup (end of file): `setDefaultWindow(); setAutoRefresh(true); apply*;` then async IIFE: `await loadCategories()` (`fetch('/categories.json')`) → `await loadHealth()` → `restoreFromUrl/renderSourcePicker/renderChips/renderSportsChips/updateOverallStatus()` → `loadItems/loadJobs/loadSports/loadClusters/loadImportance/loadPublished()` (fire-and-forget).

`loadHealth()` (drives the stuck banner) does `Promise.allSettled([loadActuator(), loadOutboxStats(), loadSources()])` then `updateOverallStatus()`:
- `loadActuator()` → `GET /actuator/health` (public).
- `loadOutboxStats()` → `GET /api/v1/admin/outbox/stats` (admin; 401 expected without key; handled — sets "Admin key required..." and does not fail health).
- `loadSources()` → `Promise.all([GET /api/v1/sources/health, GET /api/v1/sources/scorecard])` (public).

Cluster panel: `loadClusters()` → `GET /api/v1/clusters?sinceHours=48&sort=recent`.

### Endpoint proof (localhost and Tailscale, same results)

- `GET http://localhost:8080/actuator/health` -> `HTTP 200 {"status":"UP","groups":["liveness","readiness"]}`
- `GET http://localhost:8080/api/v1/sources/health` -> `HTTP 200` (`status:"UP"`, 60 sources, `heartbeatStale:false`, recent `lastCompletedPollCycle`).
- `GET http://localhost:8080/api/v1/sources/scorecard` -> `HTTP 200` (array, grades present).
- `GET http://localhost:8080/api/v1/clusters?sinceHours=48&sort=recent` -> `HTTP 200` (array, 98 clusters / populated members; representative titles present).
- `GET http://localhost:8080/categories.json` -> `HTTP 200`.
- `GET http://localhost:8080/api/v1/items?size=20` -> `HTTP 200` (`total=15702 items=20`).
- `GET http://100.113.126.45:8080/actuator/health` -> `200 UP`; `GET http://100.113.126.45:8080/api/v1/sources/health` -> `200` (60 sources, UP). (No credentials; public endpoints only.)

### Service-worker / CORS / mixed-content check

- `sw.js` is network-first for `/api/**` (never serves cached API data; offline -> 503 + `X-Offline` + `{offline:true}`) and cache-first only for the app shell. It does not intercept actuator/other non-`/api/` paths except pass-through. No mixed-content/CORS mechanism: dashboard is same-origin relative fetches (`/actuator/health`, `/api/v1/...`); served over the same Tailscale HTTP origin the page is loaded from.
- Docker logs during/after rebuild showed normal poll cycles and no request-path errors corresponding to the dashboard load; backend healthy.

## Root cause (named, with evidence)

**`src/main/resources/static/ops.js` had a syntax error (missing closing brace) so the browser aborted script parse before any dashboard init ran.**

- `node --check` on the served/deployed script (localhost and `http://100.113.126.45:8080/ops.js`) failed:
  - `SyntaxError: Unexpected token ')'` at `ops.js:1706` (`})();`).
- Structural evidence (brace/paren balance over the served file): `function leagueOfSource` (and the rest of the Sports helpers / every function after Jobs) was nested inside `loadJobs()` at depth 3 instead of top-level depth 2, and the parser reported `MISMATCH opened '{' at line 1 closed by ')' at line 1706` (unbalanced IIFE). The final `})();` therefore closed the wrong construct.
- Source diff evidence (commit `9b5b8d3 sports: add Sports lane...`, the introducing change): the Sports helpers were inserted immediately after `loadJobs()`'s `catch` block **without the closing `}` of `loadJobs()`**:
  - `      }` (closes the `catch`) followed directly by `  function leagueOfSource(...) {` (no `}` to close `loadJobs()`).
- Effect: browser hits parse error on `ops.js` load -> none of the ops IIFE executes -> no `loadHealth()/loadClusters()/loadItems()` -> `updateOverallStatus()` never runs. The health banner remains the static initial markup `"Checking service health…"` / `"Loading sources and health checks…"`, and Top Stories/items remain their empty/loading placeholders. This exactly matches "health panel stuck on Checking service health..." + "Top Stories showed Empty" while all backend endpoints are UP.

Not the cause: backend health (UP), endpoint reachability (200 locally + via Tailscale), CORS/mixed-content (same-origin), or service-worker API caching (network-first; and failure occurred before fetches).

## Fix (minimal)

- `src/main/resources/static/ops.js`: restore the missing `}` that closes `async function loadJobs()` before `function leagueOfSource(...)` (2-line structural fix; no behavior change to logic).

## Seam / regression test

- `PwaStaticAssetsTest#opsJsIsSyntacticallyValid`: serves `/ops.js` via MockMvc and asserts `node --check` exits 0 (would have caught the parse break on the served asset).
- `OpsDashboardSeamTest#opsJsDeclaresFunctionsAtTopLevel`: asserts `loadJobs`/`loadSports`/sports helpers/`loadClusters` are declared in top-level order and that the sports helpers are not nested inside `loadJobs` (structural guard against the exact regression).
- Harness proof of the load path reaching UP state (stubbed endpoints, mirrors real fetch/DOM contract): Node `vm` execution of the fixed `ops.js` with stubbed `/actuator/health` UP + `/api/v1/sources/health` (1 source UP) + clusters/items/categories returned:
  - `OVERALL=All sources healthy`
  - `DETAIL=1 source polling normally.`
  - `ACTUATOR=<span class="badge up">UP</span>`
  - `SOURCES_STATE=Last updated ...` / `CLUSTERS_STATE=Last updated ... — 1 clusters`

## Verification

- Targeted (before full): `PwaStaticAssetsTest` + `OpsDashboardSeamTest` = 22 tests, 0 failures, 0 errors (`mvn -o -pl . -Dtest=... test`, BUILD SUCCESS).
- `mvn clean verify` (full): **BUILD SUCCESS** — `Tests run: 364, Failures: 0, Errors: 0, Skipped: 0` (80 surefire report suites). Suite arithmetic vs 362 stated: +2 tests (the two new seam/guard tests added here); 0 failures/errors/skips.
- SpotBugs: `BugInstance size is 0`, `Error size is 0`, `No errors/warnings found` (spotbugs:check during verify) — **0**.
- `docker compose up -d --build`: rebuilt image + recreated `feedline-feedline-1` (postgres/kafka healthy). Post-rebuild: `curl http://localhost:8080/actuator/health` -> `200 {"status":"UP"...}`; `curl http://localhost:8080/api/v1/sources/health` -> `200` (60 sources, UP). Served `http://localhost:8080/ops.js` and `http://100.113.126.45:8080/ops.js` both contain the fixed closing brace and pass `node --check` (exit 0). Live Tailscale actuator UP and sources endpoint 200 confirmed.
- "Real browser context" not available on this host session; load-path proven by (a) every load-path endpoint 200 on localhost + Tailscale, (b) served JS syntax-valid (`node --check`) on both origins, (c) VM harness executes the fixed script to "All sources healthy" with clusters populated. Health UP, clusters populated, Sports section present in served markup.

## Runtime / environment note

- `free -h`: `Mem: 22Gi total, 11Gi used, 3.9Gi free, 1.3Gi shared, 9.0Gi buff/cache, 11Gi available; Swap: 8.0Gi total, 6.3Gi used, 1.7Gi free`.
- A `mvn clean verify` run in this session was observed hanging at the compiler step with no surefire progress (killed; no code changes); a subsequent clean verify completed BUILD SUCCESS (04:22) as recorded above. SpotBugs also confirmed clean in isolation.

## Verdict

- `BASE`: `b847660` (`main`) — reproduced broken served `ops.js` (syntax error) while backend endpoints healthy.
- `CODE`: `b874038` (`dashboard-health-fix-2026-12-29`) — restore missing `loadJobs()` closing brace in `ops.js` + 2 seam/guard tests.
- `REPORT`: this document (`REPORT-DASHBOARD-HEALTH-FIX-2026-12-29.md`), separate commit, parent = code commit.
- `VERIFY`: `mvn clean verify` BUILD SUCCESS (364 tests, 0 failures, 0 errors, 0 skipped; +2 vs 362 stated); SpotBugs 0; docker rebuilt and live endpoints/served JS verified (localhost + Tailscale). HOLD — no merge without grading.
