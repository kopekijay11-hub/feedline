# Item Retention Report (branch `item-retention`)

## Base
- `origin/main` / local `main` HEAD verified before work: `e4bb24293b431f2723c1c9df3b6771b81db0df4e`
- Branch cut from that commit: `item-retention`
- Code commit (parent of this report commit): `df9892efa2b305160b460a0623f8f25640ed2749` ("Add 90-day item retention sweep")

## What was built
- `FeedProperties.Retention` (`feed.retention.*`): `enabled` (default `true`), `itemRetention` (default `90d`), `batchSize` (default `500`, clamped 1..1000), `cron` (default `0 30 3 * * *`). Wired via `getRetention()`/`setRetention()` and a `retention` field on `FeedProperties`.
- `application.yml`: `feed.retention` block added after outbox cleanup (`enabled: true`, `item-retention: 90d`, `batch-size: 500`, `cron: "0 30 3 * * *"`).
- `ItemRepository.deleteFetchedBefore(cutoff, batchSize)`: native `@Modifying` batched delete (`SELECT id ... WHERE fetched_at < :cutoff ORDER BY fetched_at, id LIMIT :batchSize`). Annotated `@Transactional` so each repository call runs in its own transaction (matches the "independent batch commits" requirement; the service itself has no `@Transactional` methods).
- `ItemRetentionService` (new): mirrors `OutboxCleanupService` shape but with no `@Transactional` methods. `@ConditionalOnProperty(feed.retention.enabled, matchIfMissing=true)`, `@PreDestroy` shutdown flag, `@Scheduled` cron, `runRetention()` loops batched deletes (MAX_BATCHES=1000, stops when a batch deletes < batchSize), logs total. Cutoff = `clock.instant() - itemRetention`; injected `Clock` defaults to `Clock.systemUTC()` when null.
- Slice-test exclusions (C1-fix pattern): added `feed.retention.enabled=false` alongside `feed.cluster-bank.enabled=false` in `DockerFreeSmokeSliceTest` and `SchedulerInvokesPollerTest` so the repository-backed service is switched off in JPA-excluded slices.

## Cascade / data-safety behavior (V14 schema)
- Deleting an `items` row cascades to `story_cluster_members` (`item_id REFERENCES items ON DELETE CASCADE`).
- If the deleted item is a cluster's `representative_item_id`, the `story_clusters` row is deleted (`representative_item_id REFERENCES items ON DELETE CASCADE`), which in turn cascades to that cluster's remaining `story_cluster_members`.
- `cluster_bank_versions` has no FK to items/clusters and is untouched (permanent record). The integration test confirms the representative-expiry case: item+cluster+members gone, unrelated/fresh item remains.

## Verification
- Targeted: `mvn -Dtest=ItemRetentionIntegrationTest,DockerFreeSmokeSliceTest,SchedulerInvokesPollerTest test` — **BUILD SUCCESS**, `Tests run: 4, Failures: 0, Errors: 0, Skipped: 0` (ItemRetentionIntegrationTest 2, SchedulerInvokesPollerTest 1, DockerFreeSmokeSliceTest 1).
- Full: `mvn clean verify` (clean committed tree) — **BUILD SUCCESS**. `Tests run: 257, Failures: 0, Errors: 0, Skipped: 0`. SpotBugs: `BugInstance size is 0`, `Error size is 0`, `No errors/warnings found`. (Surefire noted "going to kill self fork JVM" after clean exit; build completed SUCCESS.)

## Notes
- The only deviation from the written patch: added `@Transactional` on `ItemRepository.deleteFetchedBefore` (and its import). Without it Spring Data raised `InvalidDataAccessApiUsageException: Executing an update/delete query` because the service intentionally has no `@Transactional` (so there was no surrounding transaction). This preserves the stated "each batched repository delete runs in its own transaction" property. No other anchors required improvisation.
- Test clock is fixed (`Clock.fixed(2026-12-01T00:00:00Z, UTC)`, `@Primary` test config) per the OutboxCleanup flake lesson.
