base: 5b36f2a04e74643d9cf851f86ab155740d2fba02 == ls-remote 5b36f2a04e74643d9cf851f86ab155740d2fba02

## Verification
mvn clean verify on clean tree at committed branch tip; git status --short EMPTY before and after.
Surefire: Tests run: 243, Failures: 0, Errors: 0, Skipped: 0
SpotBugs: No bugs found.

## B1a — view switching
- Code commit: f63e69f (parent of this report commit).
- Applied as ordered: view.js added (localStorage key
  feedline.view; location.hash wins over storage, storage
  wins over the Reader default; replaceState on switch;
  hashchange honoured). index.html: health, sources and
  admin panels moved into #view-ops; Reader panel order is
  clusters, items, subscribe; alternate links fixed
  (Business & Markets and the duplicate World removed,
  Trading added); /view.js script tag added.
- Seam test: viewSwitchingAssetsPresent (asserts the /view.js reference and
  the feedline.view key).
- Verification (operator-run, clean tree at f63e69f, git
  status --short EMPTY before and after): Tests run: 244,
  Failures: 0, Errors: 0, Skipped: 0. SpotBugs: 0 bugs.

## B1b — subscribe popover

Code commit: 4cde478
Raw totals (operator-run verify, clean tree at 85c7cfc): Tests run: 245, Failures: 0, Errors: 0, Skipped: 0.
SpotBugs: 0 bugs.
git status EMPTY before/after: yes (after commit).
## B1d — top stories by recency
- code commit: 31530af
- tests: recencyBeatsSize, agencyCountBreaksTimeTie
- verify: Tests run: 246, Failures: 0, Errors: 0, Skipped: 0; BUILD SUCCESS
## B1c — category chips + explorer window

Code commit: dd9d37a
Base SHA: b45fa8a
mvn clean verify: BUILD SUCCESS; Tests run: 245, Failures: 0, Errors: 0, Skipped: 0

## B1b-fix — subscribe local note

Code commit: ff6d03c
Tests: 248, 0 failures, SpotBugs 0
## B1e — status strip

- **Code commit:** `76c0af51c0f8d9ad34a1e5838ab257d8873dc3e4` (`Add dashboard status strip and ops alert bridge`)
- **Bridge design:** `ops.js` remains the data owner inside its IIFE. Two small `CustomEvent` dispatches were added with no other behavior changes: `fl-health` is dispatched at the end of `updateOverallStatus()` with `actuatorOk`, `total`, `up`, `needing`, `heartbeatStale`, `lastCompletedPollCycle`; `fl-outbox` is dispatched after successful admin outbox stats load with `pendingCount`, `publishedCount`, `poisonedCount`, and dispatched as `detail: null` in the outbox-stats catch path (unavailable/unauthorized) so the strip can show unavailable state. `status.js` is a self-contained IIFE that listens for these events, renders into the existing empty `#status-strip`, and keeps its own local render state.
- **Five tiles:** Sources (`up/total up`, warn when needing attention), Last poll (`ageText(lastCompletedPollCycle)`, warn when heartbeat stale; refreshed every 30s from last health event), Outbox waiting (pending count), Outbox poisoned (poisoned count, bad when >0; `—` when outbox unavailable), System (`UP`/`DOWN`/`…` from actuator health).
- **Ops badge rule:** `#view-ops-btn` gets `has-alerts` and an `#ops-alert-count` badge when abnormal: any source needing attention, any poisoned outbox rows, actuator down, or stale heartbeat. Badge count is `needing + poisoned`; when abnormal with zero count it shows `!`.
- **Files:** new `src/main/resources/static/status.js`; `ops.js` 3 insertions only; `index.html` adds `<script src="/status.js" defer></script>` after `subscribe.js`; `ops.css` appended strip/badge styles; `OpsDashboardSeamTest.statusStripAssetsPresent` added.
- **Verification:** Targeted `mvn -Dtest=OpsDashboardSeamTest test` on clean committed tree: **BUILD SUCCESS — Tests run: 9, Failures: 0, Errors: 0, Skipped: 0**. Full `mvn clean verify` was started on the clean committed tree but did not complete in this environment within the available window; no active surefirebooter remained at inspection and no full-suite totals were produced. I am not claiming 255/0/0/0. The new seam test and existing seam tests in `OpsDashboardSeamTest` pass; SpotBugs/full-suite confirmation should come from CI or a completed local verify.
