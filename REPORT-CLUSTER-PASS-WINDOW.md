# Cluster pass window pre-filter

## Verdicts

- `BASE: 33f5255eeb33433050a1b03124376915e91fd4fa verified` (dashboard-layout-restore merge on top of `7ca56887f8`)
- `CODE SHA: b6d333287cc9a100e17fc71b5f89e386eea8985f`
- `REPORT SHA: this commit (parent = b6d333287cc9a100e17fc71b5f89e386eea8985f)`
- `VERIFY: 331 run, 0 failures, 0 errors, SpotBugs 0 — BUILD SUCCESS`
- `WINDOW: matches() compares fetchedAt; pre-filter = subjects fetchedAt >= now-48h, cluster states lastSeenAt >= now-96h; items considered 32,060 → 1,586`
- `CLICK TEST GATE: cluster panels populate; pass completes with bounded count in log (operator check after relaunch)`

## Step 0 findings

### `matches()` semantics (source, `StoryClusterService.java:359-380`)

- The window check is `Duration.between(a.getFetchedAt(), b.getFetchedAt()).abs().compareTo(Duration.ofHours(windowHours)) > 0` → return false.
- It compares **`fetchedAt`**, not `publishedAt`.
- The comparison is absolute (symmetric) and inclusive: a pair exactly `windowHours` apart is still allowed (`> 0`, not `>= 0`).
- Before the window check, a null `source` on either item, or the same non-null source id, is rejected.
- `fetchedAt` is non-null by schema (`items.fetched_at nullable = false`), so the pre-filter may assume it.
- `windowHours` default is 48 (`FeedProperties.Cluster.getWindowHours()`, clamped to 48 when non-positive).

### Repositories

- `ItemRepository` had no windowed fetch (only source/guid lookups, a newest-by-source query, retention delete, and extraction/event backfill).
- `StoryClusterRepository` is a plain `JpaRepository` with no window query.

### Live DB counts (read-only, 2026-12-15)

| Metric | Value |
|---|---|
| items total | 35,359 |
| items fetched last 48 h | 1,586 |
| items fetched last 96 h | 1,586 |
| unclustered items total | 32,060 |
| unclustered items fetched last 48 h | 1,586 |
| story clusters total | 1,167 |
| clusters with lastSeenAt last 48 h | 0 |
| clusters with lastSeenAt last 96 h | 0 |
| cluster members total | 3,299 |
| max item fetchedAt | 2026-12-15 20:49 |
| max cluster lastSeenAt | 2026-12-08 19:53 |

The zero recent clusters are the incident signature: the pass never completed after the relaunch, so nothing was re-clustered and no cluster has a recent `lastSeenAt`. All 1,586 recent items are unclustered.

### Tests covering performPass / clustering

- `StoryClusterSeamTest` (seam, real entry point `scheduledPass()`)
- `StoryClusterPassLoggingTest` (start/completion log and items-considered count)
- `StoryClusterMatchingTest` (text helpers only)
- `ListClustersOrderingTest` (read side only)

## Step 1 derivation

Let `W = windowHours` and `now` be pass start.

1. `matches(x, y)` can only be true when `|x.fetchedAt − y.fetchedAt| <= W`.
2. A subject `x` can only take part in a new decision if it is fetched within the trailing window: `x.fetchedAt >= now − W`. Older items have already had every pass since ingestion to match.
3. A cluster can only gain a member from such an `x` if one of its members `m` satisfies `|x − m| <= W`, which requires `m >= x − W >= now − 2W`. `lastSeenAt` is the maximum member `fetchedAt`, so `lastSeenAt >= now − 2W` is exactly "the cluster has a member still matchable by an in-window item".
4. Pairwise matching among subjects is unchanged: every in-window subject is within `W` of every other, so their window checks are always satisfied, exactly as before.

Implementation (`StoryClusterService.performPass`): `cutoff = now − W`, `matchFloor = now − 2W`. The unclustered subject list keeps only `fetchedAt >= cutoff`; the state list keeps only `lastSeenAt >= matchFloor`. The full item map is still loaded because state member lists (which may contain members older than the window) feed representative/first-seen metadata and merge reassignment; the bound is applied in memory to the subject and state lists. `performPass` now returns the bounded subject count, so the existing completion log line reports the items actually considered.

## Pass size before / after

Using the live counts (avg members per cluster = 3,299 / 1,167 ≈ 2.83):

| | Subjects | States | `matches()` calls |
|---|---|---|---|
| before | 32,060 | 1,167 | ≈ 105.8M state×member + ≈ 513.9M pairwise ≈ 620M |
| after | 1,586 | 0 | ≈ 1.26M pairwise |

Items considered: **32,060 → 1,586**. With a healthy recent cluster set the state term is bounded by the in-window subject count as well.

## Consequence (intended trade)

- Clustering decisions for in-window items are unchanged: in-window pairs and any cluster with `lastSeenAt >= now − 2W` are compared exactly as before.
- Late formation of clusters among old items ends, and a match between an in-window item and an out-of-window **unclustered** item is no longer formed. Those old items had every pass since ingestion to match.

## Step 2 tests

- NEW: `StoryClusterSeamTest#windowPreFilterBoundsSubjectsAndClusters` seeds an in-window pair, an out-of-window pair, an existing in-window cluster, and an in-window joiner; runs the real `scheduledPass()`; asserts the pair forms a cluster, the joiner joins, the out-of-window items are never members, and the log reports `items considered: 3` (the in-window unclustered count).
- Sanctioned fixture-time updates (both relied on out-of-window items being considered):
  - `StoryClusterSeamTest`: `base` changed from `2026-01-01T12:00:00Z` to `Instant.now()`.
  - `StoryClusterPassLoggingTest`: seed time changed from `2026-11-25T00:00:00Z` to `Instant.now()`.
- Arithmetic: 330 baseline + 1 new = **331**; verify reports 331 run, 0 failures, 0 errors, 0 skipped.

## Verify

`mvn clean verify` → `Tests run: 331, Failures: 0, Errors: 0, Skipped: 0`, SpotBugs `BugInstance size is 0`, `BUILD SUCCESS`.

## Delivery gate

After merge and relaunch, the operator confirms the cluster panels populate and the log shows `Story cluster pass completed in … ms; items considered: <bounded count>`.

## Environment

`free -h` at report time:

```
               total        used        free      shared  buff/cache   available
Mem:            14Gi       8.8Gi       2.7Gi       1.0Gi       4.5Gi       6.2Gi
Swap:           15Gi       2.4Gi        13Gi
```

No cleanup deletions, no `git checkout` discards, and no removal of untracked files were performed.
