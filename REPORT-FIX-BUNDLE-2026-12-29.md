# Feedline Fix Bundle — 2026-12-29

Branch: fix-bundle-2026-12-29 (received tip ad3af99: header HTML scaffolding ad5ac44 + report; graded NOT mergeable).
BASE: 07ad3a2 (355-test baseline), ancestor of this branch.

## CODE SHAs (commit order)
- Part 1 — Sortable headers: 84785c5
- Part 2 — Audit minors: b0f18ae
- Part 3 — Dashboard increments: 8d915da
- Last code SHA (parent of this report): 8d915da

## REPORT SHA
- This commit (parent = 8d915da).

## Per-part verdicts

PART 1 — SORTABLE HEADERS: DONE
- Top Stories (and Most Published via the same pattern) cluster headers clickable, Task-Manager style.
- click Reports = most first, click again = fewest first; visible ▲/▼ arrow; default server order unchanged on load; phone width works (existing responsive table-wrap CSS unchanged).
- Proven by test + live check, not scaffolding: OpsDashboardSeamTest asset assertions pass (sort URLs present, sort=recent before loadImportance, importanceScore between loadImportance and loadPublished, sortable data-sort="importanceScore" markup); served dashboard HTML contains the sortable headers and arrows; JS handlers wired (onSortableHeaderClick, clusterSort, defaultSortDir, sortClusters, renderClusterTable).
- CODE: 84785c5. VERIFY: mvn clean verify green, SpotBugs 0.

PART 2 — AUDIT MINORS: DONE
- FeedPollerService dead aliases removed: claimDue, claimSources, leaseDueSources, pollClaimedSources, claimAndPoll, clearLease(FeedSource), clearLease(Long). releaseLeaseQuietly failures now logged with source context (was fully swallowed).
- ItemQueryService: duplicated CSV source parsing consolidated into parseSources(); page-query item-column qualification consolidated into qualifyPageWhere() (replaces two inline replace chains); SQL remains parameterized via setParameter; all public list() signatures retained (ItemsController unchanged).
- ClusterBankService: item lookups batched via items.findAllById per cluster (was findById per member — N+1).
- SourceHealthService: max-window/skip-count/skip-sum batched into per-source maps for aggregate() and scorecards(); new batched repository queries findMaxWindowSizesSince, countBySourceIdGrouped, sumOccurrencesBySourceIdGrouped.
- Admin ops: in-memory fixed-window rate limit (AdminRateLimiter + AdminRateLimitFilter, keyed by client address) beyond token auth; AdminTokenFilter ordered first so 401 still takes precedence over 429.
- README: measured numbers refreshed to current suite (355 tests).
- Default DB credentials: documented as local-dev only in README (no fail-fast seam added, because fail-fast would break Testcontainers which use the same local defaults).
- Upstream items (Investing.com null published_at, CTV negative lags): documented only, no code change.
- CODE: b0f18ae. VERIFY: mvn clean verify green, SpotBugs 0.

PART 3 — DASHBOARD INCREMENTS: DONE
- show-all scroll fix: scroll position preserved when expanding cluster members (preserveScroll in toggleCluster/toggleItemCluster).
- keyboard shortcuts wired, inert scaffold removed (no dead scaffold left; removed unused __fl/fl_view): ? help, r refresh, p pause/resume, m mute/unmute, d density, s status stream, Escape close/help.
- pause + dashboard-local mute: Pause/Resume auto-refresh button; Mute alerts silences the ops badge and status-strip alert states in this tab only (localStorage).
- streams and density toggles: Status stream on/off; Density comfortable/compact (localStorage).
- Plain-English labels; phone width preserved (topbar controls wrap; existing media queries unchanged).
- CODE: 8d915da. VERIFY: mvn clean verify green, SpotBugs 0.

No part was dropped or presented as scaffolding as done.

## SUITE ARITHMETIC
- BASE 07ad3a2: 355 tests, 0 failures.
- This bundle: 359 tests (355 baseline + 4 new AdminRateLimiter unit tests), 0 failures, 0 errors, SpotBugs 0.

## VERIFY
- mvn clean verify: GREEN — 359 tests, 0 failures/errors/skips, SpotBugs 0.
- Live: docker compose up -d --build; containers healthy (postgres, kafka, feedline).
- http://localhost:8080/actuator/health -> 200 {"status":"UP"}.
- Top Stories: sortable headers + arrows present in served dashboard HTML; bidirectional sort wiring live in ops.js.
- Jobs panel intact ("Job openings"); http://localhost:8080/feed/jobs.xml -> 200 RSS with items.
- free -h: Mem 22Gi total / 14Gi used / 8.6Gi available; Swap 8Gi total / 6.4Gi used.

HOLD — no merge without grading.
