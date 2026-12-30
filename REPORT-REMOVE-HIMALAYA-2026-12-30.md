# Remove Himalaya Job Source Report (2026-12-30)

## Verdicts

- **BASE:** PASS — `origin/main` at `90f98d3` (398 tests); branch `remove-himalaya-2026-12-30` created from `origin/main`; Maven 3.9.12 (Java 21.0.13.1) and Docker 29.1.3 verified.
- **CODE:** PASS — code commit `98fbd63` removes Himalaya from `application.yml`, `categories.json`, and `ops.js` `JOB_FILTER_OF_SOURCE`, disables unconfigured DB sources on startup in `SourceRegistryInitializer`, and updates all referencing tests.
- **REPORT:** PASS — `REPORT-REMOVE-HIMALAYA-2026-12-30.md` committed separately with parent `98fbd63`.
- **VERIFY:** PASS — `mvn clean verify` green (`398` tests, `0` failures, `0` errors, `0` skipped, SpotBugs `0` bugs); live Docker Compose stack healthy on localhost and Tailscale (`100.113.126.45`); `0` active Himalaya sources; Remote chip total `136`; CDP 390px no horizontal overflow.

## Step 0: Source & Stored-Item Inventory

- `src/main/resources/application.yml`: contained `Himalaya` (`https://himalayas.app/jobs/rss`, `enabled: true`).
- `src/main/resources/static/categories.json`: contained `"Himalaya":"Jobs"`.
- `src/main/resources/static/ops.js`: `JOB_FILTER_OF_SOURCE` contained `'Himalaya': 'Remote'`.
- Tests referencing Himalaya:
  - `src/test/java/ca/feedline/JobsCategoryConfigTest.java`
  - `src/test/java/ca/feedline/OpsDashboardSeamTest.java`
  - `src/test/java/ca/feedline/service/PollingCadenceTest.java`
  - `src/test/java/ca/feedline/StoryClusterSeamTest.java`
  - `src/test/java/ca/feedline/JobTrackerSeamTest.java`
- Unrelated references left untouched: `src/test/resources/fixtures/bbc-world-rss.xml` ("eastern Himalayas" mountain range in BBC fixture) and historical `REPORT-*.md` files.
- **Stored items handling:** No DB rows were manually deleted. `ItemRetentionService` (`feed.retention.item-retention: 90d`) will age out stored Himalaya items automatically. Because `SourceRegistryInitializer` previously did not disable `feed_sources` rows removed from `application.yml`, `SourceRegistryInitializer` was updated to set `enabled = false` on startup for any `feed_sources` row whose URL is no longer in `feed.sources`, stopping future polling of `https://himalayas.app/jobs/rss` (`id=156` now `DISABLED`).
- **Tracker snapshots:** Existing `localStorage` (`fl_job_tracker`) snapshots of Himalaya postings remain viewable in `Saved` and `Applied` (verified by `JobTrackerSeamTest#savedAndAppliedViewsRenderFromLocalStorageSnapshotsEvenWhenExpired`).

## Build & Test Changes (`98fbd63`)

- `src/main/resources/application.yml`: removed `Himalaya` source entry.
- `src/main/resources/static/categories.json`: removed `"Himalaya":"Jobs"`.
- `src/main/resources/static/ops.js`: removed `'Himalaya': 'Remote'` from `JOB_FILTER_OF_SOURCE`. Remote chip now maps `We Work Remotely`, `Canada Job Bank Remote`, and `Canada Job Bank Ottawa Remote`.
- `src/main/java/ca/feedline/config/SourceRegistryInitializer.java`: added startup sync to disable any enabled `feed_sources` row whose URL is absent from `feed.sources`.
- `src/test/java/ca/feedline/JobsCategoryConfigTest.java`: removed `Himalaya` from admitted list and added negative assertions (`doesNotContain("Himalaya")`, `doesNotContainKey("Himalaya")`).
- `src/test/java/ca/feedline/OpsDashboardSeamTest.java`: replaced `'Himalaya': 'Remote'` assertion with `doesNotContain("'Himalaya'")`.
- `src/test/java/ca/feedline/service/PollingCadenceTest.java`: removed `Himalaya` cadence assertion.
- `src/test/java/ca/feedline/StoryClusterSeamTest.java`: switched `job3` test fixture source from `Himalaya` to `Canada Job Bank Remote`.
- `src/test/java/ca/feedline/JobTrackerSeamTest.java`: updated `skipHidesFromDefaultViewsAndShowSkippedToggleReveals` mock source from `Himalaya` to `We Work Remotely`; retained `Himalaya` in `savedAndAppliedViewsRenderFromLocalStorageSnapshotsEvenWhenExpired` to verify `localStorage` snapshot backward compatibility.

### Suite Arithmetic

- Base (`90f98d3`): `398` tests.
- Current (`98fbd63`): `398` tests (`0` added, `0` removed; existing tests updated in-place), `0` failures, `0` errors, `0` skipped.
- SpotBugs (`spotbugs:4.8.6.0:check`): `0` bugs, `0` errors.

## Live Verification

- `docker compose up -d --build`: rebuilt and started `feedline-feedline-1` alongside `feedline-postgres-1` and `feedline-kafka-1`.
- Localhost health (`http://localhost:8080/actuator/health`): `{"status": "UP", "groups": ["liveness", "readiness"]}`.
- Tailscale health (`http://100.113.126.45:8080/actuator/health`): `{"status":"UP","groups":["liveness","readiness"]}`.
- Sources list (`/api/v1/sources/health`): `68` active sources (`69` total DB rows; `Himalaya` `id=156` is `state: "DISABLED"`, `0` active Himalaya sources; `SourceRegistryInitializer` logged `Disabled unconfigured feed source https://himalayas.app/jobs/rss (id=156)`).
- Remote chip counts (`/api/v1/items`):
  - `We Work Remotely` (`id=154`, `UP`): `125`
  - `Canada Job Bank Remote` (`id=4962`, `UP`): `6`
  - `Canada Job Bank Ottawa Remote` (`id=4963`, `UP`): `5`
  - **Remote chip total** (`sources=154,4962,4963`): `136`
  - Jobs category total (`category=Jobs`): `2005`
- CDP 390px check (`http://localhost:8080/`, `390x844`, Jobs tab -> Remote chip):
  - Summary: `136 job postings total — showing 100 — filter “Remote” — newest first`
  - `hasHimalayaText`: `false`
  - `scrollWidth`: `390`, `innerWidth`: `390`, `overflow`: `false`
- Host memory (`free -h`):
  - `Mem`: `22Gi` total, `8.0Gi` used, `7.6Gi` free, `935Mi` shared, `8.5Gi` buff/cache, `14Gi` available
  - `Swap`: `8.0Gi` total, `3.0Gi` used, `5.0Gi` free
