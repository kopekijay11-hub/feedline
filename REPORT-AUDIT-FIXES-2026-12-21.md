# Audit fixes (2026-12-21)

Closes system-audit majors M3 and M2 and minors 1, 2 and 10. M1 (host
toolchain) and M4 (Benzinga disposition) are operator items and are not part
of this job.

## Verdicts

- `BASE: 22d5ce36411289cc5887629195df543bc5fcd979 verified`
- `CODE SHA: afb70a81469286d0cda3149563588f16f3bd0e1e`
- `REPORT SHA: this commit (parent = afb70a81469286d0cda3149563588f16f3bd0e1e)`
- `VERIFY: 342 run, 0 failures, 0 errors, SpotBugs 0 — BUILD SUCCESS`
- `FINDINGS CLOSED: M3 B-07, M2 cluster bounding, minors 1/2/10`
- `SPOT CHECK GATE: health UP, cluster panels populate (operator check after relaunch)`

Branch: `audit-fixes-2026-12-21`, cut from `origin/main` at
`22d5ce36411289cc5887629195df543bc5fcd979` (the system-audit merge on top of
`556a158`).

Toolchain note: `mvn -v` worked; `docker info` failed in the launch shell
because the existing `docker` group membership was not active in that session.
The operator approved running the build under `sg docker`, under which
Testcontainers (PostgreSQL and Kafka) ran normally. No toolchain was installed,
wrapped, or skipped.

## Verify

`mvn clean verify` under `sg docker`:

```
Tests run: 342, Failures: 0, Errors: 0, Skipped: 0
BugInstance size is 0
BUILD SUCCESS
```

Suite arithmetic: 339 baseline green (confirmed before changes) + 3 new tests
= 342.

Resource envelope (`free -h` at report time): 22Gi total, 3.3Gi free,
15Gi available, swap 8.0Gi (34Mi used).

## Findings closed

### M3 / B-07 — synthetic GUID collision

Premise confirmed: `FeedNormalizer.guidFor(entry, index)` existed
(`FeedNormalizer.java:114`) while ingest called the no-index forms
(`ItemIngestService.java:102,110`; `FeedPollerService` used
`normalizer.guidFor(entry)` only for skip records).

Fix:
- `ItemIngestService.ingest(source, entry, fetchedAt)` now delegates to a new
  `ingest(source, entry, fetchedAt, index)` overload; the overload calls
  `normalizer.guidFor(entry, index)` and `normalizer.normalize(entry, source,
  fetchedAt, index)`. A negative index keeps the historic
  position-independent behaviour for direct callers.
- `FeedPollerService.processSource` iterates entries with their index, passes
  it to ingest, and uses the indexed GUID when recording skip failures.

Evidence: `PerItemIngestIsolationTest#samePollWithoutGuidOrLink_bothStored_andRepollDedupes`
serves two entries with no GUID/link, identical title and pubDate: both are
stored as distinct items, and re-polling the same fetch adds zero. Existing
dedupe tests (`GuidScopingIntegrationTest`, `FeedPollerDedupeIntegrationTest`)
remain green, so same-entry re-poll dedupe is unchanged.

### M2 — clustering pass full scans

Premise confirmed: `performPass()` loaded `items.findAll()` (line 178) and
`clusters.findAll()` (line 185); `listClusters()` loaded `clusters.findAll()`
(line 511). The cluster-pass-window fix already bounded subjects to
`fetchedAt >= now − W` and states to `lastSeenAt >= now − 2W` in memory, while
keeping all member items of in-window states for representative/first-seen
metadata.

Fix:
- `ItemRepository.findByFetchedAtGreaterThanEqual(cutoff)` replaces
  `items.findAll()` for subjects.
- `StoryClusterRepository.findByLastSeenAtGreaterThanEqual(cutoff)` replaces
  `clusters.findAll()` in `performPass()` (`matchFloor = now − 2W`) and in
  `listClusters()` (`sinceHours` cutoff).
- Member items of in-window states are fetched by their id set with
  `items.findAllById(...)` instead of a full scan. No threshold, formula or
  ordering changed; the existing in-memory guards are retained.

Evidence: all existing `StoryClusterSeamTest` tests pass, and
`StoryClusterSeamTest#sqlBoundedPassMatchesInMemoryOutcomeOnMixedAgeDataset`
seeds a mixed-age dataset (in-window pair, a cluster last seen between W and
2W with an out-of-window member, a 60h/59h pair between W and 2W, and a
cluster older than 2W) and asserts the pass outcome is identical before and
after the ignorable rows are added, that the 72h-old member stays
representative/first-seen, and that the stale rows are untouched.

### Minor 1 — duplicate FeedlineMetrics shims

Only `ca.feedline.service.FeedlineMetrics` is referenced (injection points,
configuration and tests). The `ca.feedline.metrics` and
`ca.feedline.observability` shims were both unwired and were removed; the
wired service implementation was kept.

### Minor 2 — duplicate outbox delete methods

`OutboxCleanupService` calls `deletePublishedBefore` (`OutboxCleanupService.java:83`),
which was kept. The five duplicates (`deletePublishedBeforeCutoff`,
`deletePublishedBeforeBatch`, `deletePublishedBatch`, `deleteExpiredPublished`,
`deleteOldPublished`) were removed. The cleanup path stays covered by
`OutboxCleanupServiceTest` and `OutboxCleanupIntegrationTest`.

### Minor 10 — silent resource fallback

`SourceCategoryService` and `ReleaseCalendarService` now log an
operator-visible WARN when their classpath resource is missing or unreadable;
the empty fallback is otherwise unchanged. No existing health-indicator
pattern covers resource loads, so no health signal was added.
`ResourceLoadWarningTest#missingOrUnreadableResourcesLogWarnAndFallBackToEmpty`
covers both services and both failure modes.

## Sanctioned updates

- `PerItemIngestIsolationTest`: normalizer spy stubs moved to the 4-arg
  `normalize(..., index)` overload (6 stubs).
- `FeedPollerServiceTest`: `itemIngest.ingest` stubs moved to the 4-arg
  overload (3 stubs).
- `StoryClusterPassLoggingTest`: repository stubs moved from `findAll()` to
  `findByFetchedAtGreaterThanEqual` / `findByLastSeenAtGreaterThanEqual`.
- `ListClustersOrderingTest`: `StoryClusterRepository` stub moved from
  `findAll()` to `findByLastSeenAtGreaterThanEqual` with the cutoff filter.
- `ReleaseCalendarService.officialSources()` returns an immutable copy
  (`Set.copyOf`); the logging change made SpotBugs report `EI_EXPOSE_REP` on
  the field-returning getter, and the accessor has no callers.

## Delivery gate

After merge and relaunch, the operator confirms health is UP and the cluster
panels populate.
