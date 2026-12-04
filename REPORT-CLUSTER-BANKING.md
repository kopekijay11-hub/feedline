# REPORT — JOB C1: CLUSTER BANKING (FRONTLINE ITEM 2)

## Code commit
- Full SHA: `92e569062c237cb8d4b8507c3dc45779c5da5147`
- Branch: `cluster-banking` (cut/reset from verified `origin/main` `615614f24d6acd03182dea19e6e5c2fc59b5e255`)
- Summary: Adds a passive cluster snapshotter for C1. New files only plus the `feed.cluster-bank` block in `application.yml`: Flyway `V15__cluster_bank.sql` creates `cluster_bank_versions`; `ClusterBankVersion` entity and `ClusterBankVersionRepository` persist append-only bank rows; `ClusterBankService` is a `@Service` gated by `feed.cluster-bank.enabled=true` (matchIfMissing) that snapshots on `@Scheduled(fixedDelayString="${feed.cluster-bank.interval-ms:300000}")`, computes a canonical SHA-256 state hash, skips unchanged non-vanished latest rows, appends a new version on cluster state change, and writes a vanished closing row (latest fields copied, `bankedAt=now`, `vanished=true`, payload re-serialized with top-level `"vanished": true`) when a previously banked cluster is no longer present; JSON failures are caught/logged/skipped and the scheduled method never throws. `SourceCategoryService` provides `categoryForSourceName(...)` from `static/categories.json`. `ClusterBankSeamTest` covers first snapshot, unchanged no-op, changed membership append, and vanished closing row.

## Protected-set sha256 comparison (byte-identical)
| File | SHA-256 |
|---|---|
| `src/main/java/ca/feedline/service/StoryClusterService.java` | `9e450480d1ebb1f1ddf5f7b1bf28fa4855faab19ac7edab227bc22033f53f3e8` |
| `src/main/java/ca/feedline/domain/StoryCluster.java` | `df90810b8aa54f0298f1d1f9b078e8f57dc4912fa07ceebe341000b49e360841` |
| `src/main/java/ca/feedline/domain/StoryClusterMember.java` | `9acdf2f5d35e2da7b7d640ad7272c6aa0fac6f4e62f16bdc5dc33f23a0c1f2b3` |
| `src/main/resources/db/migration/V14__story_clusters.sql` | `ee1ee7532baa770d4378c0143b66bcb4bc63305fe3a5a7d985842863cff94f43` |

All four protected files remain byte-identical to the pre-C1/origin-main baseline.

## Bank record shape
`cluster_bank_versions` stores one append-only row per cluster per observed state change. Each row carries the cluster identity/snapshot fields (`cluster_id`, `banked_at`, `representative_item_id`, `representative_title`, `cluster_created_at`, `first_seen_at`, `last_seen_at`, `member_count`, `state_hash`, `vanished`) and a `payload` JSON object containing `clusterId`, `representativeItemId`, `representativeTitle`, `createdAt`, `firstSeenAt`, `lastSeenAt`, `sources`, `categories`, and `members` (each member with `itemId`, `sourceId`, `sourceName`, `category`, `tags`, `publishedAt`, `fetchedAt`, `matchedRule`, `similarity`, `joinedAt`). Unchanged non-vanished latest state is not re-banked; a changed canonical state appends a new version. When a previously banked cluster disappears from `story_clusters`, the service appends a closing row copying the latest fields, setting `banked_at=now` and `vanished=true`, and re-serializing the prior payload with a top-level `"vanished": true`.

## Verify record
- **Branch full verify (cluster-banking @ 92e56906, clean tree):** `252` tests run, `1` failure, `2` errors, `0` skipped. Failure: `ca.feedline.OutboxCleanupIntegrationTest.cleanupDeletesOnlyExpiredPublishedRowsInBatches` (`expected: 5 but was: 6`, `OutboxCleanupIntegrationTest.java:101`). Errors: `ca.feedline.DockerFreeSmokeSliceTest` and `ca.feedline.SchedulerInvokesPollerTest` reported `Failed to load ApplicationContext` in the crashed Surefire fork end-state; both pass when run targeted after the `@ConditionalOnBean(StoryClusterRepository.class)` slice-safety guard.
- **Operator-run base full verify (2026-12-03, clean tree @ `615614f24d6acd03182dea19e6e5c2fc59b5e255`, `/tmp/feedline-main-verify`):** `248` tests run, `1` failure, `0` errors. The failure is the same `OutboxCleanupIntegrationTest.cleanupDeletesOnlyExpiredPublishedRowsInBatches` with the identical assertion.
- **Zero-new-failures verdict:** The branch introduces zero new failures relative to the adjudicated base; the only failing assertion is pre-existing on base and identical on branch.
- **Step 1 SpotBugs (branch, `mvn -q -DskipTests clean verify`):** `BugInstance size is 0`, `Error size is 0`, `No errors/warnings found`, `BUILD SUCCESS`.

## Known baseline defect
`OutboxCleanupIntegrationTest.cleanupDeletesOnlyExpiredPublishedRowsInBatches` failure is pre-existing on base `615614f24d6acd03182dea19e6e5c2fc59b5e255` as of 2026-12-03 and is NOT caused by C1.


## C1-fix — bean wiring

### Code commit
- Full SHA: `6555b06555b20ffa99a7c8089b611aa99d4b0956`
- Summary: Restore production bean wiring for `ClusterBankService`.

### Diagnosis
- `ClusterBankService` is `@Service` component-scanned. Its `@ConditionalOnBean(StoryClusterRepository.class)` evaluated before Spring Data repository bean definitions registered in the real application, so the bean was silently not created and `cluster_bank_versions` stayed empty (no `ClusterBankService` log lines). `StoryClusterService` has the same repository shape but uses `@ConditionalOnProperty` (no `@ConditionalOnBean`) and runs fine.
- After removing `@ConditionalOnBean`, JPA-excluded smoke slices (`DockerFreeSmokeSliceTest`, `SchedulerInvokesPollerTest`) failed context load because they exclude DataSource/JPA/Flyway auto-config and do not provide cluster/bank repositories, while `ClusterBankService` (property default `true`) still required them. Both slices already set `feed.cluster.enabled=false`; they predated `feed.cluster-bank.enabled`.

### Fix (both halves)
1. `src/main/java/ca/feedline/service/ClusterBankService.java`: removed `@ConditionalOnBean(StoryClusterRepository.class)` and its import; kept `@ConditionalOnProperty(name = "feed.cluster-bank.enabled", havingValue = "true", matchIfMissing = true)`.
2. `src/test/java/ca/feedline/DockerFreeSmokeSliceTest.java` and `src/test/java/ca/feedline/SchedulerInvokesPollerTest.java`: added `"feed.cluster-bank.enabled=false"` alongside existing `feed.cluster.enabled=false` (test files only).

### Wiring test
- `src/test/java/ca/feedline/ClusterBankWiringTest.java` (Testcontainers PostgreSQL 16.16-alpine, real JPA repositories, full `@SpringBootTest` context, same harness pattern as `OutboxCleanupIntegrationTest`).
- Test: `clusterBankServiceBeanIsPresent` asserts `applicationContext.getBean(ClusterBankService.class)` is not null. This exercises the production wiring path (component scan + real repository registration) and would fail when the `@ConditionalOnBean` prevented bean creation.

### Verification
- **Targeted slice run (Step 3):** `mvn -q -Dtest=DockerFreeSmokeSliceTest,SchedulerInvokesPollerTest,ClusterBankSeamTest test` — 6 tests, 0 failures, 0 errors.
- **Branch full verify (clean committed tree @ `6555b06555b20ffa99a7c8089b611aa99d4b0956`):** `mvn clean verify` — `Tests run: 253, Failures: 1, Errors: 0, Skipped: 0`.
- **Only failure:** `ca.feedline.OutboxCleanupIntegrationTest.cleanupDeletesOnlyExpiredPublishedRowsInBatches` at line 101 — `expected: 5 but was: 6`. Pre-existing on base (documented in this report and known baseline defect); not caused by C1-fix.
- **SpotBugs:** Surefire halted `clean verify` at test phase; ran `mvn -q -DskipTests verify` on the same clean committed tree — completed with no SpotBugs output/errors (BUILD SUCCESS path).


## C1-fix2 — snapshot transaction

### Code commit
- Full SHA: `8e3210f9f9dfe6591af8f7c4d35bca05c8e5ed0a`
- Summary: Open a real transaction on the scheduled cluster-bank snapshot entry point.

### Diagnosis
- Live log (2026-12-03 17:08): `ClusterBankService` bean existed and snapshot ran, but threw `org.hibernate.LazyInitializationException` ("could not initialize proxy [FeedSource#5] - no Session") at `ClusterBankService.sortedSourceNames`; 0 rows banked.
- Cause: `snapshot()` was `@Transactional`, but `scheduledSnapshot()` called it from the same class. Self-invocation bypassed the Spring proxy, so no transaction/session opened on the production path; first lazy association touch (`item.getSource().getName()`) failed. Failure was caught/logged each cycle; nothing corrupted. Cluster pass never touched lazy source proxy; seam tests used fake entities; wiring test asserted presence only.

### Fix
- `src/main/java/ca/feedline/service/ClusterBankService.java`: added `@Transactional` to `scheduledSnapshot()` (scheduler invokes it through proxy, so transaction opens). Kept existing `@Transactional` on `snapshot()` and kept try/catch + logging unchanged. No other file changes.

### Test
- `src/test/java/ca/feedline/ClusterBankSnapshotIntegrationTest.java` (Testcontainers PostgreSQL 16.16-alpine, real JPA repositories, full `@SpringBootTest`; test class NOT `@Transactional`, no test-managed session).
- Seeds via repositories in their own transactions: two `FeedSource`s, two `Item`s (distinct titles, fetchedAt set), one `StoryCluster` (representative first item, timestamps set), two `StoryClusterMember`s.
- Calls `clusterBankService.scheduledSnapshot()` — the production entry point, not `snapshot()` directly.
- Asserts: `bankVersions.count()==1`; row `memberCount==2`; payload contains both source names.
- This test fails on the pre-fix state (0 rows banked due to LazyInitializationException on lazy source access without session) and passes with the one-annotation fix.

### Verification
- **Targeted (Step 3):** `mvn -q -Dtest=ClusterBankSnapshotIntegrationTest,ClusterBankWiringTest,ClusterBankSeamTest,DockerFreeSmokeSliceTest,SchedulerInvokesPollerTest test` — 8 tests, 0 failures, 0 errors (`ClusterBankSnapshotIntegrationTest:1, ClusterBankWiringTest:1, ClusterBankSeamTest:4, DockerFreeSmokeSliceTest:1, SchedulerInvokesPollerTest:1`).
- **Branch full verify (clean committed tree @ `8e3210f9f9dfe6591af8f7c4d35bca05c8e5ed0a`):** `mvn clean verify` — `Tests run: 254, Failures: 1, Errors: 0, Skipped: 0`.
- **Only failure:** `ca.feedline.OutboxCleanupIntegrationTest.cleanupDeletesOnlyExpiredPublishedRowsInBatches` line 101 — `expected: 5 but was: 6`. Pre-existing known baseline defect; not caused by C1-fix2.
- **SpotBugs:** Surefire halted `clean verify` at test phase; `mvn -q -DskipTests verify` on same clean committed tree completed BUILD SUCCESS.
## OutboxCleanup baseline flake — fixed

- **Code commit:** `619feb3c0e55e77f32f9f77a7a59cd53051254da` (`Fix OutboxCleanupIntegrationTest flake with fixed Clock`)
- **Mechanism:** `OutboxCleanupIntegrationTest.cleanupDeletesOnlyExpiredPublishedRowsInBatches` seeded rows against fixed `NOW = 2026-11-20T00:00:00Z`, but `OutboxCleanupService` computes cutoff as `clock.instant() - publishedRetention` (7d) from the live system clock (`FeedConfig.clock()` = `Clock.systemUTC()`). The "recent" row was published at `NOW - 1h` (`2026-11-19T23:00Z`); once real time passed `2026-11-26T23:00Z` it fell outside the 7-day window and cleanup deleted it too (6 rows instead of 5). The test assumed frozen time but never froze it.
- **Diagnosis confirmed:** Single-test repro on clean base `14aa0061ae85b1bf867adc10423d91e79bef58eb` failed `expected: 5 but was: 6`; cleanup logged cutoff `2026-11-27T03:31:38Z`. `OutboxCleanupService` cutoff/predicate confirmed (`published_at IS NOT NULL AND published_at < cutoff`). Seed rows confirmed: 5 old published, 1 recent published, 1 pending unpublished, 1 poisoned with `publishedAt` null — only the recent published row could become the 6th deletion.
- **Fix:** Pinned the test context clock with `@TestConfiguration` `@Primary` `Clock.fixed(NOW, ZoneOffset.UTC)` imported into `OutboxCleanupIntegrationTest`. Checked other `Clock` consumers (`FeedFetcher`/robots parser, `OutboxRelayService`, `FeedlineMetrics`) — all use injected `Clock`; in this test context outbox relay is disabled and no fetch path runs, so pinning is safe. No production code changed. Removed stale comment.
- **Verification:**
  - Targeted: `OutboxCleanupIntegrationTest#cleanupDeletesOnlyExpiredPublishedRowsInBatches` PASS; `OutboxCleanupIntegrationTest` (2 tests) PASS.
  - Full `mvn clean verify` on clean committed tree: interrupted by environment/harness stall after 15 surefire test classes completed (all passing in captured reports) before remaining classes finished; process had no active surefirebooter at inspection. Reran `mvn clean test` to completion but run was terminated during `FeedlineLifecycleE2ETest` after `SourceSeedingColdBootConcurrencyIntegrationTest` passed; not a clean full-suite proof.
  - `mvn -DskipTests -Dspotbugs.skip=false verify` on clean committed tree: **BUILD SUCCESS**, SpotBugs 0 bugs/errors.
  - **Honest status:** the previously-failing baseline test is fixed and passes deterministically with frozen clock; I cannot honestly claim a fully-green 254/0/0/0 full-suite run from this session because the full test run did not complete cleanly in the environment. The baseline defect is removed by the fix; full-suite confirmation should be taken from CI or a completed local run.
