# REPORT — Dashboard times in Eastern (America/Toronto)

## Base gate
- BASE: aaff064 verified
- `git fetch origin && git rev-parse HEAD == git rev-parse origin/main == aaff064a5c1e6ed24accdee6a9be5f2e07789655` ("Merge roster-survey: RBNZ/SEC EDGAR/FXEmpire survey (all REJECT)")
- main had not moved past aaff064 at work start.
- Branch: `dashboard-eastern-time` (cut from aaff064)

## Resource envelope
- One heavy process at a time (targeted test, then full `mvn clean verify` sequentially).
- `free -h` at work start:
```
               total        used        free      shared  buff/cache   available
Mem:            14Gi       7.2Gi       519Mi       1.0Gi       8.2Gi       7.8Gi
Swap:           15Gi       2.5Gi        13Gi
```

## Problem
Dashboard rendered every absolute time in UTC (`fmtTime` / `fmtClock` used `toISOString()` + `replace('Z',' UTC')`). Operator (Ottawa, America/Toronto) wants dashboard to read his time.

Rule honored: STORED and WIRE formats stay UTC (published_at/fetched_at in DB, ISO `Z` on the API). Only PRESENTATION changed. No backend change, no migration, no API change. Relative ages ("Xd ago" / "Xh ago" in status.js / officials.js) unchanged (timezone-independent). `nowIso()` unchanged (machine value).

## Patch (ops.js only)

### 1. Eastern formatter added directly above `fmtTime`
```js
  const OPERATOR_TIME_ZONE = 'America/Toronto';
  const easternFmt = new Intl.DateTimeFormat('en-CA', {
    timeZone: OPERATOR_TIME_ZONE,
    year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit',
    hour12: false, timeZoneName: 'short'
  });
  function fmtEastern(d) {
    return easternFmt.format(d).replace(',', '');
  }
```
- `timeZoneName: 'short'` renders EST in winter / EDT in summer automatically (Intl). No manual DST handling, no hardcoded offset.

### 2. `fmtTime` — only visible text changed; title tooltip keeps raw ISO
- First three lines unchanged.
- Last line changed to: `return \`<span class="mono" title="${esc(value instanceof Date ? value.toISOString() : value)}">${esc(fmtEastern(d))}</span>\`;`
- Call sites (health lastSuccessAt, items publishedAt/fetchedAt, clusters lastSeenAt, outbox poisonedAt/lastAttemptAt) unchanged — all flow through `fmtTime`.

### 3. `fmtClock` — same treatment
- Last line changed to: `return fmtEastern(dt);`
- Also updated the lone inline display rendering in `loadHealth()` (`Refreshing…` line) to use `fmtEastern(new Date())` instead of `nowIso().replace('T',' ').replace('Z',' UTC')`, so no UTC display rendering remains in ops.js.

### Step 0 — `fmtClock(` call-site list (no call-site edits; fix inside function)
```
111:  function fmtClock(d) {
395:        setPanelState('sources', 'ready', `Last updated ${fmtClock(now)}`);
400:        setPanelState('sources', 'stale', `Last updated ${fmtClock(state.panel.sources.lastUpdated)} — refresh failed`);
419:        setPanelState('health', 'stale', `Last updated ${fmtClock(state.panel.health.lastUpdated)} — refresh failed`);
421:          ? `Last updated ${fmtClock(state.panel.health.lastUpdated)} — refresh failed`
431:      setPanelState('health', 'ready', `Last updated ${fmtClock(now)}`);
432:      ui.healthUpdated.textContent = `Last updated ${fmtClock(now)}`;
683:        setPanelState('items', 'ready', `Last updated ${fmtClock(now)}`);
687:        setPanelState('items', 'stale', `Last updated ${fmtClock(state.panel.items.lastUpdated)} — refresh failed`);
732:        setPanelState('clusters', 'ready', `Last updated ${fmtClock(now)} — ${clusters.length} clusters`);
737:        setPanelState('clusters', 'stale', `Last updated ${fmtClock(state.panel.clusters.lastUpdated)} — refresh failed`);
858:        setPanelState('admin', 'ready', `Last updated ${fmtClock(now)}`);
866:        setPanelState('admin', 'stale', `Last updated ${fmtClock(state.panel.admin.lastUpdated)} — refresh failed`);
```
(Definition + 12 call sites; none edited.)

## Test
- `OpsDashboardSeamTest#dashboardTimesUseEastern` (new, +1): asserts served `/ops.js` contains `America/Toronto` and does NOT contain `replace('Z', ' UTC')`.
- No JS unit tests exist in this repo (no JS runner); behaviour coverage is the seam test + the operator's live click test.

## Verify

### Targeted
- `mvn -o -q -Dtest=OpsDashboardSeamTest test` — first run FAILED (1 failure): `dashboardTimesUseEastern` caught remaining `replace('Z', ' UTC')` at `ops.js:424` (`Refreshing… ${nowIso()...}` inline display). Fixed by switching that line to `fmtEastern(new Date())` (machine `nowIso()` unchanged). Re-ran: `Tests run: 12, Failures: 0, Errors: 0, Skipped: 0`.

### Full
- `mvn clean verify` — BUILD SUCCESS.
- Surefire: `Tests run: 286, Failures: 0, Errors: 0, Skipped: 0`
- SpotBugs: `BugInstance size is 0`, `Error size is 0`, `No errors/warnings found`
- `Total time: 05:19 min`, `Finished at: 2026-12-07T10:10:10-05:00`

## Delivery / click-test gate
- After merge + relaunch, operator click test confirms dashboard times read in Eastern (EST suffix in December) instead of UTC. No merge without grading. Branch to be pushed when report is written: `git push -u origin dashboard-eastern-time`.

## Verdict
- BASE: aaff064 verified
- CODE SHA: 3dfe2e1
- REPORT SHA: this commit (parent = 45cb927; one-line correction of the REPORT SHA line — code, tests, and verdicts unchanged)
- VERIFY: 286 run, 0 failures, 0 errors, SpotBugs 0 — BUILD SUCCESS
- TIMES: Eastern (EST/EDT via Intl, America/Toronto) — UTC display rendering removed
- CLICK TEST GATE: dashboard times read Eastern (operator check after relaunch)
