# Feedline Full System Audit (end-to-end)

- Date: 2026-12-21 (Mon Dec 21 2026 local environment)
- Audit branch: `system-audit-2026-12-21` (cut from `origin/main`)
- Auditor mode: READ-ONLY (no code/config/data changes; no fixes; no deletions)
- Scope: source + tests + docs + config + migrations; live runtime checks only where possible (none available)

## Verdict lines (required)

- `BASE: 556a158360e034151488fc895a49d13a9ed28a7d verified / moved (state tip)` (matches expected `556a158360e0`; `git fetch origin && git rev-parse origin/main`)
- `REPORT SHA: this commit (parent = 556a158360e034151488fc895a49d13a9ed28a7d)`
- `VERIFY: NOT RUN (mvn not installed on PATH; docker socket permission denied for Testcontainers) — BUILD NOT EXECUTED` (evidence: `mvn -v`/`which mvn` missing; `docker info` -> `permission denied while trying to connect to the docker API at unix:///var/run/docker.sock`; no `./mvnw`)
- `OVERALL GRADE: 86/100`
- `DEFECTS: blocker 0, major 4, minor 11`
- `LIVE CHECKS: none (source-only audit)` (no app on :8080: `curl http://localhost:8080/actuator/health` -> no response; `ss -ltnp` shows no 8080 listener; no docker access)

## Base gate / environment

- Base gate: PASS. `git fetch origin && git rev-parse origin/main` = `556a158360e034151488fc895a49d13a9ed28a7d` (expected `556a158360e0`).
- Branch: `system-audit-2026-12-21` created from `origin/main`, tracking origin/main.
- Working tree at audit start: clean (`git status --short --branch` => `## main...origin/main`).
- Resource envelope: no Ollama/model runs; no heavy suite executed (could not execute). One process at a time respected.
- `free -h` (captured at audit start):
  - Mem: total 22Gi, used 8.8Gi, free 349Mi, shared 1.6Gi, buff/cache 15Gi, available 13Gi
  - Swap: total 8.0Gi, used 8.0Ki, free 8.0Gi

## Evidence inventory (programmatic/source)

- Migrations present: V1,V2,V3,V4,V5,V6,V8,V9,V10,V11,V12,V13,V14,V15,V16,V17,V18,V19 (no V7) — `ls src/main/resources/db/migration` + `V*.sql` README note confirms V7 intentionally skipped.
- Configured sources in `application.yml`: 51 (`name:` count = 51). Categories mapping entries: 51 (`static/categories.json`). Trading/Official/General split in config comments and cadence classes present.
- Release-calendar officials: 7 (`static/release-calendar.json`: Fed, BoC, ECB, BoE, BoJ, SNB, RBA). All intervalDays 7 or 30 as configured.
- Instrument aliases: 39 symbols, 128 alias forms, 0 ambiguous forms in data (`static/instrument-aliases.json`, computed).
- Event-type rules: 5 types, 27 phrases, precedence `[RATE_DECISION, CENTRAL_BANK_MINUTES, GDP_RELEASE, EMPLOYMENT_DATA, MERGER_ACQUISITION]` (`static/event-type-rules.json`).
- Test inventory (static): 77 test classes, 398 `@Test` methods (`grep -R "@Test" src/test/java | wc -l` = 398; class count 77). No trivial `assertTrue(true)`/`assertEquals(true,true)` found. Historical reports claim 339 tests passing at v1.0.0 (`REPORT-POLLING-CADENCE.md` etc.); static annotation count differs from runtime count (parameterized/dynamic/naming) — cannot reconcile without running Maven.
- CI: `.github/workflows/ci.yml` runs `mvn clean verify` on push/PR to main with JDK 21 Temurin; actions SHA-pinned.
- Docker: `docker-compose.yml` binds Postgres/Kafka to `127.0.0.1`; feedline exposed on 8080; healthchecks gate readiness. `Dockerfile` multi-stage build runs `mvn -B -DskipTests package`.

## Module grades

| # | Module | Grade | Evidence (source/test) | Key defects / risks | Strengths |
|---|---|---:|---|---|---|
| 1 | Ingestion pathway (poller, scheduler, cadence/precedence, robots, conditional GET, bookmark, backoff, feed-content guard, dedup/synthetic GUID) | 84 | `FeedPollerService` (claimDueSourcesWithStats, processSource, pollOnce fallback), `PollCadence` (precedence: fast-sources -> release-calendar official -> explicit cadence class -> category -> trading fallback), `FeedFetcher`/`FeedHttpClient`/`RobotsTxtParser`/`UrlSafety`, `FeedNormalizer`, `ItemIngestService`, `FeedSourceRepository`, tests: `FeedPollerServiceTest`, `PollingCadenceTest`, `RobotsTxtParserTest`, `FeedFetcherTest/StubServerTest/GzipTest`, `FeedNormalizerTest`, `GuidScopingIntegrationTest`, `FeedPollerDedupeIntegrationTest`, `SchedulerInvokesPollerTest` | MAJOR: synthetic GUID index is supported by `FeedNormalizer.guidFor(entry,index)` but ingest path calls `guidFor(entry)`/`normalize(... )` with no index (`ItemIngestService.ingest`, `FeedPollerService` uses normalizer.guidFor only for skip record); two no-GUID/no-link/same-title+published items in one fetch can collide (B-07 risk remains). MINOR: poller has complex dual path (claimed registry path + configured-source fallback) with many alias methods (`claimDue/claimSources/leaseDueSources/pollClaimedSources/claimAndPoll`) increasing maintenance surface. MINOR: `processSource`/fallback catch broad `Exception` (defensive but can mask bugs). MINOR: `FeedNormalizer.sanitize` strips tags via regex and decodes HTML entities (reasonable) but is not a full HTML sanitizer. | Per-source cadence precedence is explicit and tested; robots fail-closed (null/oversize/error => disallow); conditional GET validators saved only on successful ingest/304 success path; 429/5xx/network retries bounded; per-host interval; SSRF guard blocks loopback/private/resolved-rebind, redirect hops revalidated; claim uses DB `FOR UPDATE SKIP LOCKED`/atomic claim query; graceful shutdown releases leases; feed-content guard (`NotFeedDocumentException`) classified separately. |
| 2 | Normalization & storage (domain, migrations V1-V19 no V7, retention) | 90 | Domain `Item/FeedSource/OutboxEvent/StoryCluster*`; migrations V1-V19 present (no V7) with README rationale; `ItemRetentionService` (batch delete fetched_before, max batches, shutdown flag), `FetchWindowCleanupService`; repos use native batch deletes. Tests: `ItemRetentionIntegrationTest`, `OutboxCleanupIntegrationTest`, `FeedFetchWindowIntegrationTest`. | MINOR: `Item` stores derived fields as mutable strings/versions without DB-side enum/check beyond lengths/defaults (by design/simple). MINOR: `feed_sources.cadence*` fields are transient/in-memory only (source of truth is config) — can confuse operators. MINOR: retention/cleanup `MAX_BATCHES` cap means very large backlog drains gradually (safe, but operationally slow). | Clean Flyway history; V7 gap documented; dedupe enforced by DB unique `(source_id, guid)`; transactional outbox schema/indexes; retention is 90-day batched and leaves cluster bank untouched (V15 has no FK to clusters by design). |
| 3 | Extraction layer (instruments, event types, rules, backfill, versioning) | 88 | `InstrumentAliasService/InstrumentExtractionService` (word-boundary, case-insensitive, ambiguous excluded, version=1); `EventTypeRulesService/EventTypeClassificationService` (precedence, first-match, ambiguous excluded, version=1); backfill services bounded 500/batch, idempotent on version 0. Resources: 39 symbols/128 forms/0 ambiguous; 5 types/27 phrases. Tests: alias/rules/extraction/classification/backfill/labelled fixture tests present. | MINOR: fixture/labelled tests exist but pass/fail not runtime-verified here. MINOR: "26/39 symbol coverage (Dec 7 measure)" cannot be re-measured without DB (reported open). MINOR: extraction runs in ingest tx but classification errors would fail ingest only by exception path (acceptable fail-closed behavior) — no explicit metric. | Deterministic, no model; ambiguous aliases/phrases excluded with warning; versioned columns + backfill; precedence recorded and encoded. |
| 4 | Clustering & importance | 82 | `StoryClusterService` (window-bounded pass, Jaccard + wire-credit rule R2, cross-source only, merge by min cluster id, representative earliest fetched); `ImportanceScoreService` (event/official/breadth/instrument, no volume, decay buckets). Tests: `StoryClusterMatchingTest`, `StoryClusterPassLoggingTest`, `StoryClusterSeamTest`, `ListClustersOrderingTest`, `ImportanceScoreServiceTest`. | MAJOR: `performPass()` loads `items.findAll()` and `clusters.findAll()` into memory each pass then filters (`StoryClusterService:178,185,511`) — O(total items/clusters) per 5 min; will degrade as history grows even though matching is window-bounded. MINOR: matching compares every unclustered in-window item against every member of candidate clusters (quadratic worst case within window). MINOR: cluster API `listClusters` also scans all clusters then filters/sorts in memory. MINOR: bridge/merge behavior depends on in-memory order and DB reassignment; correctness relies on tests (not re-run). | Annotation-only (no delete/hide); cross-source constraint; window-bounded decision (2W match floor) documented in code; deterministic score/decay; importance versioned. |
| 5 | Cluster banking | 90 | `ClusterBankService` scheduled snapshot, state hash canonical string (includes ids/times/member ids/instruments/eventTypes/importanceScore), append-only insert only on hash change or vanished marker; no FK to clusters (V15). Tests: `ClusterBankSeamTest/WiringTest/SnapshotIntegrationTest/*IntegrationTest`. | MINOR: bank recomputes member signals by loading each item (`items.findById`) per member during snapshot (N+1 style) — acceptable at current scale but inefficient. MINOR: vanished detection scans all banked cluster ids and checks cluster existence one by one. | Append-only/auditable; survives item/cluster deletion by design; vanished rows preserve last payload; importance persisted onto cluster when changed. |
| 6 | API surface | 87 | Controllers: `ItemsController`, `ClustersController`, `SourcesHealthController`, `SourcesLagController`, `SourcesScorecardController`, `AdminOutboxController`, `CategoryFeedController`; `ApiExceptionHandler` ProblemDetail; `StrictParameterInterceptor` rejects unknown params on `/api/v1/**`; `WebConfig` registers interceptor. Tests: seam tests for items/clusters/admin/health/lag/scorecard/category/dashboard. | MINOR: `ItemQueryService` contains many overloaded `list(...)` variants and manual CSV parsing duplicated in controller/service; query uses string replacement to qualify columns (works but brittle). MINOR: `AdminOutboxController.cleanup`/replay endpoints return 200 with bodies but no explicit rate limiting (admin-token protected). MINOR: unknown-param enforcement depends on interceptor + controller parameter names; actuator not under /api/v1 (intended). | ProblemDetail on 400/404/401/409 paths; cursor/keyset pagination with cap; source/sourceId filters validated; sort validated (`importance|published|recent` clusters; `recent|top` items); admin token constant-time compare; category RSS/OPML with conditional GET/ETag. |
| 7 | Kafka outbox | 89 | `OutboxEvent` + V9/V10/V12 schema; `ItemIngestService` writes item+outbox in same REQUIRES_NEW tx; `OutboxRelayService` FOR UPDATE SKIP LOCKED publishable query, headers+key=`sourceId:guid`, at-least-once (publish then markPublished), retry/backoff, poison on permanent/auth/oversize/attempt exhaustion, replay resets; producer acks=all + idempotence (`application.yml`). Tests: `KafkaOutboxSeamTest`, `OutboxRelayServiceTest`, `OutboxInvariantTest`, `OutboxRelay*ConcurrencyTest`, `AdminOutboxSeamTest`. | MINOR: relay stops batch on transient failure (good) but processes sequentially; throughput limited by design. MINOR: outbox has duplicate delete methods in repo (`deletePublishedBefore*` variants) — dead/ confusing surface. MINOR: schemaVersion hardcoded to 1 (fine now). | Transactional outbox invariant; deterministic key/idempotent producer; no poison blocking; admin replay/cleanup guarded; published rows purged. |
| 8 | Dashboard | 86 | `static/index.html/ops.js/ops.css/status.js/officials.js/subscribe.js`; ops.js uses sort=recent/importance/published cluster endpoints; Eastern time formatter (`America/Toronto`), officials lane, subscribe/OPML, health/sources/admin panels. Tests: `OpsDashboardSeamTest`. | MINOR: dashboard behavior not live-verified (no running app). MINOR: ops.js is a large vanilla JS file (maintainability) but matches frontend-only scope. | No model in UI; three cluster sort modes wired; operator-facing labels/states; safe URL handling in rendering (`safeHttpUrl`/escaping). |
| 9 | Health & observability | 86 | `SourceHealthService/SourceHealthDetail`, `PollCycleHeartbeatIndicator`, `SourceLagService`, `SourceScorecardCalculator` (deductions incl. ROBOTS/STATE/FAILURES/FRESHNESS/VALIDATORS/SUCCESS_STALE/SKIPPED_ITEMS/SPARSE_WINDOW); controllers for health/lag/scorecard. Metrics: `FeedlineMetrics` + Micrometer counters/gauges/timer. Tests: health/lag/scorecard seam+calculator tests. | MINOR: duplicate `FeedlineMetrics` classes in `metrics` and `observability` packages extending service class (confusing, dead duplication surface). MINOR: source health aggregate builds by loading all sources and issuing per-source queries (`findMaxWindowSizeSince`/skip counts) — N+1-ish. MINOR: lag/scorecard endpoints are read-only but not cached. | Per-source state includes backoff/rate-limit/staleness/content freshness/interval; scorecard deductions explicit and explainable; lag SQL aggregates in DB; heartbeat isolated from disabled scheduling. |
| 10 | Test suite | 84 | 77 classes / 398 `@Test` annotations (static). Mix of unit, seam (`*SeamTest`), integration (`*IntegrationTest` with Testcontainers), fixture tests, concurrency tests. | MAJOR: Full suite not executed in this audit environment (mvn missing, docker socket denied) — pass/fail not re-verified here; report relies on source inventory + prior recorded runs. MINOR: static count (398 annotations / 77 classes) cannot be equated to "339 tests" runtime without execution; prior report shows 339 at 2026-12-14. MINOR: some broad exception catches in prod code make negative-path tests important (many exist, but not re-run). | Good seam coverage across API/admin/health/dashboard/kafka/clustering; concurrency/idempotency/outbox invariants present; fixture-based extraction/event tests present. |
| 11 | Config & sources | 88 | `application.yml` (51 sources, cadence classes, poll intervals, timeouts, caps, ssrf-allow-loopback=false default, admin key from env, DB password local default), `categories.json`, `release-calendar.json`, `docker-compose.yml`. | MINOR: plaintext local DB password in compose/app defaults (local-dev only; documented pattern) — acceptable but must never be promoted. MINOR: Benzinga admitted on probation with 14-day review term (`REPORT-TRADING-NEWS.md`) but no follow-up disposition report found; probation appears overdue (SOURCE-ONLY finding). MINOR: `feed.admin.api-key` has no default and is required by env (`${FEED_ADMIN_API_KEY}`) — good fail-closed posture, but app will fail to start without it (documented). | 51 sources configured with explicit cadence/precedence; localhost-bound infra ports; robots fail-closed; no secrets committed beyond local-dev defaults. |
| 12 | Docs & record | 83 | README, DECISIONS, HANDOFF, many REPORT-*.md, docs/rejected-sources.md, CI badge. | MINOR: README "339 tests" / reports are historical snapshots; cannot be revalidated by running tests here. MINOR: Benzinga probation follow-up not recorded as closed/removed (doc gap). MINOR: symbol coverage "26/39 (Dec 7 measure)" is stale by date and not re-measured. MINOR: docs volume is high; some statements (counts) are point-in-time. | Extensive decision/report trail; README includes measured-not-claimed table with source reports; DECISIONS records rationale/invariants. |

## Overall grade

**Overall: 86/100 (weighted)**

| Module | Weight | Score | Weighted |
|---|---:|---:|---:|
| Ingestion pathway | 18% | 84 | 15.12 |
| Normalization & storage | 8% | 90 | 7.20 |
| Extraction layer | 8% | 88 | 7.04 |
| Clustering & importance | 14% | 82 | 11.48 |
| Cluster banking | 6% | 90 | 5.40 |
| API surface | 10% | 87 | 8.70 |
| Kafka outbox | 10% | 89 | 8.90 |
| Dashboard | 5% | 86 | 4.30 |
| Health & observability | 7% | 86 | 6.02 |
| Test suite | 8% | 84 | 6.72 |
| Config & sources | 3% | 88 | 2.64 |
| Docs & record | 3% | 83 | 2.49 |
| **Total** | **100%** |  | **86.01** |

Weight justification (one line each):
- Ingestion (18%): core value path; every downstream fact depends on correct, safe, deduped polling.
- Clustering/importance (14%): primary product signal; correctness and scaling affect user trust.
- API surface (10%): external contract for UI/consumers.
- Kafka outbox (10%): delivery integrity and replay semantics.
- Normalization/storage (8%): data integrity and migration safety.
- Extraction (8%): deterministic structured facts; versioned/backfillable.
- Test suite (8%): confidence gate (but not re-executed in this environment).
- Health/observability (7%): operator ability to detect/degrade safely.
- Cluster banking (6%): audit/history durability.
- Dashboard (5%): operator-facing, frontend-only.
- Config/sources (3%): operational correctness/risk.
- Docs/record (3%): traceability, not runtime behavior.

## End-to-end pathway trace (one item)

Source: RSS/Atom feed URL (configured in `application.yml`, registered by `SourceRegistryInitializer` into `feed_sources`) -> `FeedPollerService.pollOnce()` scheduled (`feed.poll-delay`, default 60s; `SchedulingConfig` pool).

1. **Poll claim/selection**: `pollOnce()` waits for seeding, uses `claimDueSourcesWithStats(now, firstCycle)` which loads sources and atomically claims due IDs via `FeedSourceRepository.claimByIds` (`FOR UPDATE SKIP LOCKED` / lease owner+until+last_attempt_at). Not-due sources are skipped (no fetch/health change). Fallback path exists for registry-claim failure (configured-source loop).
2. **Fetch**: `processSource()` -> `FeedFetcher.fetch(url, etag, lastModified)`. `UrlSafety` validates scheme/host/DNS/resolved IPs (fail-closed; loopback only if explicitly allowed). robots checked (`RobotsTxtParser`, cached, fail-closed). Per-host interval enforced. Conditional GET headers `If-None-Match`/`If-Modified-Since` sent. Redirects followed manually with per-hop robots+SSRF revalidation and DNS recheck. Retries for 5xx/network with exponential backoff; 429 handled with bounded Retry-After; 4xx not retried (except 429 path). Body size capped; gzip handled.
3. **Parse/guard**: `FeedPollerService.parse()` parses via Rome `SyndFeedInput`; non-feed content raises `NotFeedDocumentException` (`WRONG_CONTENT` classification). Parse failure recorded as `PARSE`.
4. **Normalize**: `FeedNormalizer.normalize()` strips tags/decodes entities/caps title/summary/link/guid; picks link/title/summary/published/updated; missing link -> default; missing guid -> synthetic SHA-256 of link OR title+published (+index only when passed). FetchedAt set.
5. **Dedup/store/extract/classify/outbox (atomic)**: `ItemIngestService.ingest()` runs in REQUIRES_NEW tx. Computes guid (no index) then checks `findBySourceIdAndGuid`; if absent saves item. Before save it sets `extractedInstruments` + `extractionVersion` (InstrumentExtractionService) and `eventType` + `eventTypeVersion` (EventTypeClassificationService). Saves item+flush, then saves outbox row (`OutboxEvent`) in same tx when outbox enabled. Duplicate DB constraint (`uq_items_source_guid`) classified as DUPLICATE and counted as non-stored/no-failure.
6. **Post-ingest poll bookkeeping**: On success, poller records fetch window (`feed_fetch_windows`), updates source ETag/Last-Modified only when no item skips; marks success/failure/backoff (`next_poll_at`, consecutive failures, last_error* sanitized). Lease released.
7. **Cluster**: scheduled `StoryClusterService.scheduledPass()` (5 min) loads window-bounded candidates (`now-48h` fetched items not already clustered, clusters with lastSeenAt >= now-2W). Cross-source only; matches by Jaccard >= 0.60 or wire-credit same and >=0.40; merges clusters (reassign members) and updates representative/first/last seen. Annotation only.
8. **Importance**: `ImportanceScoreService` base score from event/official/family breadth/instruments (no volume), versioned; decayed at read time for Top Stories ordering (`listClusters` computes decayed score).
9. **Bank**: `ClusterBankService.scheduledSnapshot()` (5 min) computes state hash per cluster; inserts new `cluster_bank_versions` row only on change; marks vanished clusters with payload carrying `vanished=true`.
10. **Expose**: REST (`/api/v1/items`, `/api/v1/clusters`, `/api/v1/sources/*`, category feeds, admin outbox) + dashboard (`ops.js` polls APIs; officials lane). Kafka relay publishes outbox rows to `feedline.items.ingested` with deterministic key/header, marks published after ack.

### Where an item can be dropped / duplicated / silently swallowed (by design?)

| Hop | Drop/duplicate/swallow risk | By design? | Evidence |
|---|---|---|---|
| Robots/SSRF/URL validation | Fetch refused (robots disallowed / unsafe URL) -> no item | Yes (safety/politeness) | `FeedFetcher.checkRobotsAllowed`, `UrlSafety`, `processSource` records ROBOTS/NETWORK |
| Not due / backoff / lease held | Source skipped, no fetch | Yes (cadence/backoff/lease) | `claimDueSourcesWithStats`, `pollOnce` fallback checks `nextPollAt`/`isDue` |
| 304 Not Modified | No parse/store | Yes (conditional GET) | `processSource` marks success on 304 |
| HTTP 4xx/5xx/network after retries | No store; failure recorded | Yes (bounded retry) | `FeedFetcher.fetchWithRetry` |
| Not a feed / parse error | All entries skipped for that poll | Yes (classified WRONG_CONTENT/PARSE) | `parse()` throws `NotFeedDocumentException`; processSource catches |
| Per-item ingest failure | Item skipped, skip recorded, poll continues | Yes (isolation) | `ItemIngestFailure` caught per entry; `IngestSkipRecorder` |
| Duplicate guid | Not stored (counted duplicate) | Yes (idempotent dedupe) | DB unique + precheck + SQLState 23505 handling |
| Synthetic GUID collision (no real GUID, no link, same title+published, same poll) | Distinct item may be treated as duplicate / overwrite risk avoided by unique but second lost | **Not intended; risk OPEN (B-07)** | `FeedNormalizer.guidFor()`/syntheticGuid uses index only when passed; ingest path does not pass index |
| Validators not advanced when skips occur | Re-fetch repeats; dedupe protects | Yes (bookmark invariant) | `skipped == 0` guard before saving etag/lastModified |
| Clustering | Item remains unclustered until matched/window pass; no suppression | Yes (annotation-only) | `StoryClusterService` never deletes items |
| Outbox relay crash after Kafka ack before DB mark | Duplicate Kafka delivery | Yes (at-least-once, documented) | `OutboxRelayService.publishPending()` send then `markPublished` |
| Cleanup/retention | Old items/outbox rows deleted | Yes (bounded retention) | `ItemRetentionService`, `OutboxCleanupService` |

## Failure pathways (source-traced)

| Failure | What happens (source) | Operator sees | Auto recovery |
|---|---|---|---|
| Source down / DNS / timeout | `FeedFetcher` retries bounded; returns failure; poller `recordFailure` increments consecutiveFailures, sets backoff `next_poll_at` (exponential, capped; Retry-After honored), records last_error_class/error_at | Source health DEGRADED/BACKOFF, scorecard deductions, lastError sanitized | Yes: next poll after backoff/lease window; success clears failures |
| HTTP 429/503 | Fetcher marks backoffRequested / retry-after; poller records HTTP_429/503 and schedules backoff | BACKOFF/rate-limited state, metrics poll_rate_limited | Yes |
| robots 403/ disallow / robots fetch failure | robots fail-closed -> `robotsDisallowed` result; poller records `ROBOTS` and does not ingest | `lastErrorClass=ROBOTS`, scorecard 100 deduction (blocked) | Only when robots allows/fetch succeeds later |
| HTML instead of feed (wrong content) | `NotFeedDocumentException` -> WRONG_CONTENT failure recorded | lastErrorClass WRONG_CONTENT, degraded health | Yes if source serves feed later |
| DB down/unavailable at startup | Spring/Flyway/JPA fail startup or health readiness fails; poller claim path catches and may fallback/log | App unhealthy/not ready (source-only; not observed live) | Depends on orchestrator restart; migrations validated on migrate |
| DB error during ingest | REQUIRES_NEW tx rolls back; duplicate classified; other exceptions recorded as INGEST_ERROR/DATA_INTEGRITY and skip recorded | skipped item count/ingest metrics/logs | Next poll retries; dedupe prevents duplicate insert |
| Kafka down | Outbox row remains pending; relay logs failure, schedules retry with backoff, batch stops on transient failure | outbox pending grows, oldest pending age rises, metrics retry_scheduled | Yes when Kafka returns (at-least-once) |
| Kafka permanent error (auth/invalid topic/oversize/serialization) | Event marked poisoned/quarantined | poisoned count/metrics/admin outbox list | Manual replay via admin endpoint after fix |
| Cluster pass error | `scheduledSnapshot/scheduledPass` catches/logs per bank/scheduled wrapper; next scheduled run continues | logs; clusters may lag | Yes next run |
| Backfill interruption | batch-based, version check (`version 0` only), idempotent; next scheduled run continues | backfill progress delayed | Yes |
| Lease held / crashed worker | lease_until prevents claim until expiry; shutdown hook releases owned leases | source may appear temporarily not polled | Yes on lease expiry or clean shutdown |

## Known open items (verified, not assumed)

1. **B-07 synthetic GUID collision assumption** — CONFIRMED OPEN (SOURCE-ONLY). `FeedNormalizer.syntheticGuid(...)` includes `|index:` only when `index >= 0` and `guidFor/normalize` accept index (`FeedNormalizer.java:119-187`). `ItemIngestService.ingest()` calls `normalizer.guidFor(entry)` and `normalizer.normalize(entry, managedSource, fetchedAt)` with no index (`ItemIngestService.java:88-106`). Therefore dedupe is weaker for entries lacking real GUID/link uniqueness where title+published collide within a source/poll.
2. **Benzinga probation (overdue?)** — OPEN/OVERDUE (DOC/SOURCE-ONLY). `REPORT-TRADING-NEWS.md` states: “Benzinga admitted ON PROBATION ... reviewed after 14 days of live polling; failure removes it by normal config route.” No follow-up disposition report found in repo (`grep Benzinga REPORT-* docs/* DECISIONS.md`). Current config still includes Benzinga (`application.yml` sources and fast-sources). No live scorecard/fresh-sample evidence available in this audit.
3. **Symbol coverage 26/39 (Dec 7 measure) — re-measure if DB reachable** — NOT RE-MEASURED. DB/app not running and no DB access attempted; no live data. README cites Dec 7 measurement in report context; this audit cannot confirm current coverage.
4. **CTV negative lags** — CONFIRMED BY PRIOR MEASURED REPORT, NOT RE-MEASURED LIVE. `REPORT-LAG-MEASUREMENT.md` shows CTV News: 212 items, 194 negative lag count, median/p90/max lag values and states “looks like a timestamp/timezone defect in CTV's feed” (report lines around 68-75, 135, 188). No code fix present; source remains configured.
5. **Investing.com null timestamps** — CONFIRMED BY PRIOR MEASURED REPORT, NOT RE-MEASURED LIVE. `REPORT-LAG-MEASUREMENT.md` shows Investing.com News: 107 items, 107 null published_at, lag aggregates blank (unmeasurable). No code fix present.

## Defect list (by severity)

### Blocker
- None found in source audit.

### Major
1. **M1 — Full verify not runnable in this audit environment (verification gap).** `mvn` missing; `docker` socket permission denied; Testcontainers required. Required suite not executed. Impact: cannot confirm 339-test green status on this machine/tip. Evidence: shell outputs (`mvn` not found, `docker info` permission denied). *Not a code defect; operational/audit constraint.*
2. **M2 — Clustering pass is full-scan in memory.** `StoryClusterService.performPass()` loads `items.findAll()` and `clusters.findAll()` and `listClusters()` also loads all clusters (`StoryClusterService.java:178,185,511`). Impact: memory/time growth with retained history; 5-min schedule may overlap/lag on larger datasets.
3. **M3 — B-07 synthetic GUID collision path remains in ingest.** No index passed on ingest guid normalization (`ItemIngestService.java`), while normalizer supports index. Impact: possible missed distinct items when feed omits GUID/link and title+published collide. Violates “never silently drop” expectation in edge case.
4. **M4 — Benzinga probation disposition missing/overdue.** Probation required 14-day review; no closure record found; source still active/fast-tracked. Impact: unreviewed source-quality risk can degrade signal/scorecards.

### Minor
1. Duplicate `FeedlineMetrics` classes in `ca.feedline.metrics` and `ca.feedline.observability` (same shim) plus service implementation — confusing ownership.
2. `OutboxEventRepository` contains multiple duplicate deletePublishedBefore* methods (dead surface).
3. `FeedPollerService` has many alias/legacy methods and dual poll pathways (claimed + fallback) — complexity/maintenance risk.
4. `ItemQueryService` has many overloads and manual CSV source parsing duplicated with controller; JPQL/native SQL assembled by string replacement.
5. N+1-ish patterns in cluster bank (per-member item lookups) and health aggregate (per-source window/skip queries).
6. `fetchWindow`/skip recording catches and swallows exceptions (observable by absence only in some cases).
7. `AdminOutboxController`/admin ops have no rate limiting beyond token auth (acceptable for local/trusted ops, but worth noting).
8. README/test-count claims are point-in-time and not revalidated here.
9. Local default DB credentials in config/compose (dev-only).
10. `SourceCategoryService`/`ReleaseCalendarService` silently fall back to empty on missing/unreadable resources (safe fail-closed for cadence? release calendar fallback means official not treated as official) — should be operator-visible.
11. Investing.com null published_at and CTV negative lags remain unresolved upstream-data defects (tracked by report, not fixed).

## Recommendations (ranked by value, no standing-ruling changes)

| Rank | Recommendation | Effort | Value / buys | Ruling impact |
|---:|---|---:|---|---|
| 1 | Add/restore a runnable build+test path on audit hosts (install Maven or add Maven wrapper) and run `mvn clean verify` on this tip; capture verdict. | Small | Restores required verification gate; confirms 339-test claim on target machine. | None |
| 2 | Fix B-07 by passing entry index through ingest/normalize/guidFor (or include stable per-entry disambiguator) and add a regression test for same-title/no-guid/no-link same-poll entries. | Small | Prevents silent duplicate-drop edge case without weakening dedupe. | None (preserves dedupe) |
| 3 | Bound cluster pass query to window in SQL/repo (fetch only in-window items and relevant cluster members) instead of `findAll()`. | Medium | Limits memory/CPU growth; keeps 5-min pass stable as data grows. | None |
| 4 | Close Benzinga probation with a measured 20-item/scorecard review report and keep/remove by normal config route. | Small | Removes overdue governance risk; keeps source roster evidence-based. | None |
| 5 | Remove duplicate `FeedlineMetrics` shim classes / consolidate to one package. | Small | Reduces confusion and accidental wiring drift. | None |
| 6 | Deduplicate `OutboxEventRepository` delete methods and add a small test for cleanup method used by service. | Small | Smaller surface, less ambiguity. | None |
| 7 | Add a small operator-visible warning/metric when release-calendar/categories resources fail to load (currently silent empty). | Small | Makes config/resource regressions visible. | None |
| 8 | Consider indexing/SQL aggregate for cluster list/health N+1 paths if source/item counts grow. | Medium | Lower dashboard/API latency. | None |
| 9 | Document/automate DB access for lag/coverage re-measurement (read-only) on live host. | Small | Makes open measurement items verifiable. | None |

No recommendation above loosens annotation-only clustering, no-model-in-path, robots fail-closed, or no-paywall-circumvention rulings.

## Verify / live-check evidence

- `mvn -v` / `which mvn`: not found.
- `./mvnw`: not present.
- `docker info`: permission denied for `/var/run/docker.sock` (cannot run Testcontainers/Maven container).
- App checks: `curl http://localhost:8080/actuator/health` no response; `ss -ltnp` shows no :8080 listener.
- Live checks performed: none (source-only audit).

## Audit conclusion

Feedline’s source shows a disciplined, deterministic design with strong safety defaults (SSRF/robots fail-closed, dedupe constraint, transactional outbox, versioned derived fields, bounded retries/backoff, append-only cluster bank). The main risks are verification gap on this host (cannot run required suite), clustering full-scan scaling, the unresolved B-07 synthetic-GUID index-not-used edge case, and an overdue Benzinga probation disposition. No blockers found in code paths reviewed; live runtime behavior not re-verified here.

