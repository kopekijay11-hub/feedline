# SPARSE_WINDOW scorecard deduction

Code commit: `d37b1fca7bdf27c5f082ab15797a54ae4f8d95ca`

## What changed

- Added `feed_fetch_windows` telemetry (migration `V16__fetch_windows.sql`,
  `FeedFetchWindow`, `FeedFetchWindowRepository`) recording the parsed feed
  document size for every successfully fetched and parsed 2xx document. Writes
  happen on their own transaction, best-effort, and never block ingestion.
- `FeedPollerService` records the window immediately after a successful parse,
  before any item is ingested, so `saved == 0` still records the observation.
  304s, ROBOTS denials, HTTP failures, and parse failures record nothing.
  Dependency is injected through an optional setter; constructors are unchanged.
- `SourceHealthService` exposes `maxFetchWindowSize7d` (max over the trailing
  7 days), `newItemInTrailing7d` from `FeedSource.lastNewItemAt`, and
  `lowFrequencyOfficial` from the source cadence class.
- `SourceScorecardCalculator` adds a 15-point `SPARSE_WINDOW` deduction when
  `maxFetchWindowSize7d != null && <= 2 && newItemInTrailing7d &&
  !lowFrequencyOfficial`. It is placed after `SKIPPED_ITEMS` and before the
  total, and does not affect the disabled / never-attempted early return.
- `FetchWindowCleanupService` purges telemetry older than 8 days (7-day
  observation window plus one-day margin), gated by
  `feed.fetch-window-cleanup.enabled` (default true).

## Expected probe behaviour

- MarketPulse: max window 2 with arrivals in the trailing 7 days, daily
  cadence, not low-frequency-official -> **SPARSE_WINDOW fires** (15 points).
- ForexLive: max window 25 -> **does not fire**.
- RBA: max window 1 and no new items in the trailing 7 days, and it is
  low-frequency-official -> **does not fire for two independent reasons**.

## Step 0 findings

- Entity and repository conventions were taken from `ClusterBankVersion`; the
  purge query follows `ItemRepository.deleteFetchedBefore` (`@Modifying`,
  `@Transactional`, `@Param`). `FetchWindowCleanupService` follows the
  `OutboxCleanupService` scheduled-purge shape.
- Construction-site search:
  - `new SourceHealthService(`: none.
  - `new SourceHealthDetail(`: `SourceHealthService.java:166`,
    `SourceScorecardCalculatorTest.java:20`, and
    `SourceScorecardCalculatorTest.java:155`.
  - `new FeedPollerService(`: `FeedPollerServiceTest.java:52,160,204`,
    `TwoPollerConcurrencyIntegrationTest.java:154,155,203`, and
    `SourceSeedingColdBootConcurrencyIntegrationTest.java:118,241`.
  - The two extra integration-test sites are expected and needed no edit: the
    constructor signature is unchanged because the window repository is set
    through an optional setter.
- Seam tests are safe: `SourceScorecardSeamTest` pins scorecard JSON field
  names and enumerates deductions with `EnumSet.allOf(...)`, so adding
  `SPARSE_WINDOW` does not break it; `SourceHealthSeamTest` asserts existing
  health fields, which the new fields do not alter. No seam assertion was
  rewritten.

## No source was dropped, disabled, or replaced

The rule is additive. It reads new telemetry and an existing source timestamp;
it does not remove any source, skip ingestion, or replace another deduction.

## Verification

- New tests: 9 total (4 calculator, 2 poller, 2 integration, 1 purge).
- `mvn clean verify`:
  - `Tests run: 282, Failures: 0, Errors: 0, Skipped: 0`
  - `BugInstance size is 0`
  - `BUILD SUCCESS`
- Test environment memory (`free -h`): total 14Gi, used 8.4Gi, free 3.0Gi,
  shared 870Mi, buff/cache 4.7Gi, available 6.6Gi; swap 15Gi total,
  3.2Gi used, 12Gi free.

Merge is intentionally held.
