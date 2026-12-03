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
