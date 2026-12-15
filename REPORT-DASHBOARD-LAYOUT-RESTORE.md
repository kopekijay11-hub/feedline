# Report — Dashboard layout restore

Branch: `dashboard-layout-restore` (cut from origin/main `7ca56887f8b2`, held for grading, not merged).

BASE: 7ca56887f8b2 verified / moved (state tip)
CODE SHA: cf49784fb1b9247543836512548cbed887001ca2
REPORT SHA: this commit (parent = cf49784fb1b9247543836512548cbed887001ca2)
VERIFY: 330 run, 0 failures, 0 errors, SpotBugs 0 — BUILD SUCCESS
LAYOUT: Top Stories (restored, sort=recent) → Explorer → Official Releases → importance clustering → Most Published → Subscribe
BACKEND: sort=recent added; scorer/decay/banking untouched
CLICK TEST GATE: panel order as above, all three cluster panels populated, expansion works (operator check after relaunch)

## Base gate

- `git fetch origin && git rev-parse origin/main` → `7ca56887f8b2b5d74ac7de1d9164d71863bc21c5` (matches the order; origin/main has not moved).
- `~/feedline` HEAD was the importance-score branch tip before this job, as the order said; branch `dashboard-layout-restore` was cut from origin/main. Nothing was merged or pulled.
- No cleanup deletions, no discards, no untracked-file removal were performed.

## What was delivered

Backend (one sort option, nothing else):

- `StoryClusterService.SORT_RECENT = "recent"`; `sort=recent` orders by lastSeenAt desc, distinct-source count desc, memberCount desc, id desc (the exact pre-step-6 comparator). `importance` (default) and `published` branches untouched.
- `ClustersController.list` accepts importance / published / recent; the 400 ProblemDetail names all three. Default (null/blank) stays importance.

Dashboard (presentation only):

- `index.html` Reader view order: restored Top Stories (`clusters-*` ids, title "Top stories — same story, many sources", pre-step-6 help text, no Score column, colspan 5, summary `GET /api/v1/clusters?sinceHours=48&sort=recent`) → Explorer → Official Releases → new importance panel (`importance-*` ids, Score column, colspan 6, summary `GET /api/v1/clusters?sinceHours=48&sort=importance`) → Most Published (internals unchanged) → Subscribe. Health, Sources and Admin in the Ops view unchanged.
- `ops.js`: `loadClusters` fetches `sort=recent` and renders no score cell; new `loadImportance(auto)` fetches `sort=importance` into the importance panel with the score cell and colspan 6; `loadPublished` unchanged. `state.panel.importance` and the importance ui refs added. All three loaders are called at init, manual refresh and the 15 s auto-refresh. Member expansion uses the existing `toggleCluster(id, tbody)` generalization, so it works in all three panels (and uses each table's own column count for the member row).
- The items-panel "Top stories" toggle button is untouched.

Not touched: scorer, decay, columns, banking, payload, dedup, validators, outbox, clustering, retention, extraction, classification.

## Step 0 enumeration

Files read before editing: `index.html` (Reader panels in order), `ops.js` (`loadClusters`, `loadPublished`, panel state/ui wiring, toggle generalization), `StoryClusterService.listClusters`, `ClustersController.list`. All premise-audit rows matched source at 7ca56887f8b2 (panel order, ids/colspans, fetch URLs, comparators, controller validation); the pre-step-6 comparator and old title/help text were confirmed against dc542371af.

Tests found that assert panel titles/order/ids, sort values, or listClusters ordering:

- `OpsDashboardSeamTest`
  - `rootServesDashboardHtmlWithoutAdminToken` — panel titles present (not order).
  - `mostPublishedPanelAndImportanceAssetsPresent` — "Most published", `published-body`, `<th>Score</th>`, `sort=published`, `loadPublished`, `importanceScore`.
  - `topStoriesToggleSendsSortTopWithoutQuery`, `opsJsAddsSortTopWhenQueryPresent`, `explorerSearchIgnoresWindowButRanksMatches` — items-panel top-stories toggle / `sort=top` wiring (unaffected).
  - `officialsLaneAssetsPresent`, `subscribePopoverAssetsPresent`, `statusStripAssetsPresent`, `categoryChipsAndExplorerWindowUpdated`, `viewSwitchingAssetsPresent`, `staticAssetsArePublic`, `adminEndpointsRemainProtected`, `dashboardTimesUseEastern` (unaffected).
- `ListClustersOrderingTest`
  - `freshImportantStoryTopsStaleMoreImportantStory`, `highVolumeLowImportanceDoesNotTopFreshOfficialStory` — importance ordering.
  - `publishedSortOrdersByMemberCount` — published ordering.
  - `unrecognizedSortValueIsRefused` — the accepted-sort set in the 400 detail.
- `StoryClusterSeamTest`
  - `clustersApiSummaries` — default-sort payload fields.
  - `recencyBeatsSize`, `idBreaksTimeTie` — default (importance) ordering.
  - `apiUnknownQueryParam400AndSinceHoursCap`, `apiDetailMembersOrderedAndUnknown404` (unaffected).

## Test changes

New (1):

- `ListClustersOrderingTest.recentSortOrdersByLastSeenThenSourceCountThenMemberCountThenId` — one fixture exercises all four `recent` keys at once: lastSeenAt (fresh first, old last), distinct-source count (2 sources before 1 at equal time), member count (3 members before 2 at equal time and source count), id desc (41 before 40). Expected order `50, 31, 30, 20, 41, 40, 10` asserted exactly.

Sanctioned updates (minimal, in place):

- `OpsDashboardSeamTest.mostPublishedPanelAndImportanceAssetsPresent` — extended with: Reader panel order Top Stories → Explorer → Official Releases → importance → Most Published → Subscribe (by index in the served HTML); restored title "Top stories — same story, many sources"; ops.js contains `/api/v1/clusters?sinceHours=48&sort=recent` (in `loadClusters`, before the importance loader) and `/api/v1/clusters?sinceHours=48&sort=importance`; `importanceScore` is rendered inside `loadImportance`. The HTML response is decoded as UTF-8 in this test so the em dash in the title assertion is exact.
- `ListClustersOrderingTest.unrecognizedSortValueIsRefused` — detail assertion now also expects `recent`, since the accepted sort set has three values.

No other test was added, removed or rewritten. Suite arithmetic: 329 + 1 = 330.

## Verification

Targeted first (both green before the full run): `ListClustersOrderingTest` 5/0/0/0 and `OpsDashboardSeamTest` 13/0/0/0.

Full `mvn clean verify`:

```
Tests run: 330, Failures: 0, Errors: 0, Skipped: 0
spotbugs: BugInstance size is 0 / Error size is 0 / No errors/warnings found
BUILD SUCCESS
```

`free -h` at report time:

```
               total        used        free      shared  buff/cache   available
Mem:            14Gi        10Gi       1.3Gi       991Mi       4.1Gi       4.3Gi
Swap:           15Gi       930Mi        15Gi
```

## Delivery gate

- `CLICK TEST GATE: panel order as above, all three cluster panels populated, expansion works (operator check after relaunch)` — this is the operator's browser check; automated coverage for the same claims is in `OpsDashboardSeamTest.mostPublishedPanelAndImportanceAssetsPresent` (order, title, fetches, score rendering) and the shared `toggleCluster(id, tbody)` path used by all three panels.
- HOLD: no merge without grading.
