# Feedline

[![CI](https://github.com/kopekijay11-hub/feedline/actions/workflows/ci.yml/badge.svg)](https://github.com/kopekijay11-hub/feedline/actions)
![Java 21](https://img.shields.io/badge/Java-21-blue)
![Spring Boot 3](https://img.shields.io/badge/Spring%20Boot-3.3.5-brightgreen)

**v1.0.0 · 355 tests · system audit 86/100.**

Feedline is a deterministic news-ingestion service that turns 51 RSS/Atom sources into structured, timestamped facts - instruments, event types, story clusters with importance scores - with no model in the path.

## Screenshots

Captured headlessly from the live dashboard on 2026-12-15.

Top Stories and the Explorer:

![Top Stories and Explorer](docs/images/dashboard-top-stories-explorer.png)

Officials lane - the newest release from each central bank and official source:

![Officials lane](docs/images/dashboard-officials-lane.png)

Importance score and Most published sections:

![Importance score and Most published](docs/images/dashboard-importance-most-published.png)

## What it does

- **Ingestion.** A scheduled poller fetches 51 configured RSS/Atom sources (`src/main/resources/application.yml`) with robots.txt checks (1 h cache, fail closed), per-host politeness, conditional GET, redirects, retries, timeouts and body caps. Entries are normalized into an `Item` and stored idempotently.
- **Dedup.** Items are unique on `(source_id, guid)`. Items without a feed-provided GUID get a synthetic one: SHA-256 of link/title/published_at.
- **Clustering (annotation-only, cross-source).** Story clusters group items from different sources that look like the same story. A cluster annotates its items; it never hides or deletes them. Each cluster gets an importance score.
- **Instrument extraction (39-symbol vocabulary).** A deterministic word-boundary matcher over 39 canonical symbols and 128 alias forms (`instrument-aliases.json`); aliases that map to more than one symbol are excluded in code.
- **Event classification (5 types).** `RATE_DECISION`, `CENTRAL_BANK_MINUTES`, `GDP_RELEASE`, `EMPLOYMENT_DATA`, `MERGER_ACQUISITION`, evaluated in that recorded precedence with 27 trigger phrases; the first match wins.
- **Importance scoring + Most Published.** Importance combines the event band, official-source presence, publisher-family breadth and instruments, then decays with age. Top Stories ranks by importance and freshness with the score shown; Most Published ranks by article count in its own panel.
- **Officials lane.** Seven central-bank/official sources against a release calendar (expected interval 7-90 days per source); a card turns OVERDUE when its newest release is older than the expected interval.
- **Source scorecards + lag surface.** `GET /api/v1/sources/scorecard` grades each source from live health (100 minus deductions, bands A/B/C/D/F) and `GET /api/v1/sources/lag` reports publish-to-first-seen lag per source.
- **Per-class cadence.** Sources are polled on their own interval - 60 s for trading and release-calendar officials, 300 s for general, 3600 s for daily/low-frequency - instead of everything every 60 s.
- **Kafka transactional outbox.** Every newly stored item lands in `outbox_events` in the same database transaction and a separate relay publishes it to `feedline.items.ingested`.
- **Category RSS/OPML.** Merged RSS 2.0 feeds (one per category plus all items) and `/feed/index.opml` to import every subscription at once.
- **90-day retention with permanent cluster bank.** Items are swept after 90 days by default; `cluster_bank_versions` is append-only and deliberately untouched, so banked cluster snapshots survive item expiry.

## Measured, not claimed

Every figure below comes from a report in this repository.

| Measurement | Result | Source report |
|---|---|---|
| Instrument fixture precision / recall (200 labelled items) | 1.0000 / 0.8485 | [REPORT-INSTRUMENT-EXTRACTION.md](REPORT-INSTRUMENT-EXTRACTION.md) |
| Event-type fixture precision / recall (200 labelled items) | 0.9130 / 1.0000 | [REPORT-EVENT-TYPES.md](REPORT-EVENT-TYPES.md) |
| Test suite (`mvn clean verify`) | 355 tests, 0 failures, 0 errors, 0 skipped, SpotBugs 0 | [REPORT-POLLING-CADENCE.md](REPORT-POLLING-CADENCE.md) |
| Steady-state median publish-to-first-seen lag | 294 s (p90 4530 s) | [REPORT-LAG-MEASUREMENT.md](REPORT-LAG-MEASUREMENT.md) |
| Poll cadence | 60 s x 13 sources, 300 s x 34, 3600 s x 4; 3060 -> 1192 polls/hour | [REPORT-POLLING-CADENCE.md](REPORT-POLLING-CADENCE.md) |
| Clustered items carrying an event type (live snapshot) | 41 of 3289 (1.25%) | [REPORT-IMPORTANCE-SCORE.md](REPORT-IMPORTANCE-SCORE.md) |

The importance score is the event band (RATE_DECISION 160, CENTRAL_BANK_MINUTES 70, GDP_RELEASE 50, EMPLOYMENT_DATA 40, MERGER_ACQUISITION 25) plus 40 for an official-source member, a publisher-family breadth term capped at 18 and an instruments term capped at 15, decayed by age (<2 h 100%, 2-6 h 75%, 6-12 h 45%, 12-24 h 20%, 24-48 h 5%, >=48 h 0%). There is no volume term. Source: [REPORT-IMPORTANCE-SCORE.md](REPORT-IMPORTANCE-SCORE.md).

The 294 s lag is the steady-state cut (items fetched at least 10 minutes after the run start). The raw 7-day median was 13989 s because that window contains a 168 h service outage; the report states this caveat explicitly.

## Architecture

```
poll (per-class cadence)
  -> normalize (RSS/Atom)
  -> dedup on (source_id, guid)
  -> extract instruments + classify event type
  -> cluster into stories (cross-source, annotation-only)
  -> bank cluster snapshots (append-only, hashed)
  -> REST API + dashboard
  -> Kafka via transactional outbox
```

Delivery to Kafka is at-least-once: the relay publishes then marks the row published, so a crash between the Kafka ack and the state update can duplicate an event on the next relay pass; consumers must dedupe on the event key. Ordering is per-partition only - events sharing a key (`sourceId:guid`) keep their order, and no global ordering across the topic is claimed.

Stack: Java 21, Spring Boot 3.3.5, PostgreSQL 16, Flyway (V1-V19, V7 skipped), Kafka, Testcontainers for the integration tests.

## Quickstart

Prerequisites: Java 21, Maven 3.9+, Docker with the Compose plugin (v2), git, and free ports 8080, 5432, 9092.

1. Clone:

   ```bash
   git clone https://github.com/kopekijay11-hub/feedline.git
   cd feedline
   ```

2. Start the whole stack (PostgreSQL 16, single-node Kafka in KRaft mode, and Feedline; healthchecks gate readiness):

   ```bash
   docker compose up -d --build
   ```

3. How to know it worked - health endpoint:

   ```bash
   curl -s http://localhost:8080/actuator/health
   ```

   Expected output: `{"status":"UP"}` (or `{"status":"UP","groups":["liveness","readiness"]}` depending on detail). Readiness includes the database and the poll-cycle heartbeat:

   ```bash
   curl -s http://localhost:8080/actuator/health/readiness
   ```

4. Dashboard reachable at the served root path:

   ```bash
   curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8080/
   ```

   Expected: `200`. Open `http://localhost:8080/` in a browser.

5. First items visible (the scheduler cycle is 60 s and the first cycle after startup polls every source, so allow up to ~90 s):

   ```bash
   curl -s "http://localhost:8080/api/v1/items?size=5" | head -c 300
   ```

   Expected: a JSON object with an `items` array.

6. Stop:

   ```bash
   docker compose down
   ```

   To also remove the persisted database volume: `docker compose down -v`.

No paid services, no cloud, no API keys. Everything is open source.

## Honest limits

- Clustering is annotation-only: a cluster labels its items, it never hides or deletes them, and similarity grouping is a heuristic, not entity resolution.
- The importance top bands fire rarely in current data: on the measured snapshot 41 of 3289 clustered items (1.25%) carried any event type, and none carried RATE_DECISION or CENTRAL_BANK_MINUTES ([REPORT-IMPORTANCE-SCORE.md](REPORT-IMPORTANCE-SCORE.md)).
- No accounts and no reader mode (deferred).
- The dashboard has no login by design. Admin actions are token-gated (`FEED_ADMIN_API_KEY`), but the dashboard itself is public - do not expose it publicly as-is.
- Feedline is a news-ingestion service, not a trading system: it makes no claim of profitability, alpha, or trading performance.

## The dashboard

The dashboard is the static page served at the root path `http://localhost:8080/` (Spring Boot welcome page -> `static/index.html`), with no external dependencies and no build step.

Reader surfaces on the same page:

- Explorer: browse ingested items by category chip (World, Trading, Canada, and more), over a 7-day window at 50 items per page.
- Subscribe: clicking a feed name opens a popover with its RSS link (copy or open in an external reader) and a preview of its latest items - nothing downloads.
- Top Stories: the newest clustered stories ranked by importance and freshness, with the score shown.
- Most Published: the same clusters ranked by article count.
- Officials lane: one card per central-bank/official source with its newest release and age.

What each operations panel shows, in plain language:

- Overall health banner (top): "All sources healthy", "N of M sources need attention", "Service unreachable", "No sources registered", or "Polling heartbeat is stale".
- System & Outbox Health: is the service running, and are queued messages (the outbox) being delivered - pending, published, and poisoned counts.
- Feed Sources: are feeds being polled successfully; a source needs attention when degraded, backing off, or stale.
- Point-in-Time Items: search the ingested items by source, text, and fetched-at window; links open only when they use http or https.
- Outbox Controls: manual repair tools for poisoned messages (list, replay one, replay batch, cleanup).

Admin section: admin actions (outbox replay/cleanup) need `FEED_ADMIN_API_KEY` set on the server. Without it the admin API is closed by design and those calls return `401`. Public endpoints and ingestion are unaffected.

Setup (Docker Compose): `docker-compose.yml` passes `FEED_ADMIN_API_KEY` from the host environment or a gitignored `.env` file beside `docker-compose.yml`. On the server, generate or store the key in `~/.feedline-admin-key` (`chmod 600`), populate `.env` with restricted permissions, and start the stack:

```bash
umask 077
printf 'FEED_ADMIN_API_KEY=%s\n' "$(cat ~/.feedline-admin-key)" > .env
docker compose up -d --build
```

Rotation: replace `~/.feedline-admin-key` with the new key, regenerate `.env` using the same `umask 077` command above, and recreate the `feedline` container so it picks up the new environment (`docker compose up -d --force-recreate feedline`). Startup logs report only `Admin API key configured: yes` or `no` (never the key value).

## API

| Endpoint | Purpose |
|---|---|
| `GET /api/v1/items` | Page of items, newest first; `source` (one id), `sources` (comma-separated ids), `q`, `from`/`to` (published_at), `fetchedFrom`/`fetchedTo` (fetched_at), `cursor`, `size` (default/max from `feed.items.*`), `sort` (`recent` default or `top`). Keyset pagination on `(fetched_at, id)` with a `nextCursor`. |
| `GET /api/v1/items/{id}` | One item, or a RFC 7807 `problem+json` error. |
| `GET /api/v1/clusters` | Story clusters; `sinceHours` (default 48), `sort` (`recent`, `importance`, `published`). |
| `GET /api/v1/clusters/{id}` | One cluster with its members. |
| `GET /api/v1/sources/health` | Per-source fetch state, backoff/error state, and last successful poll. |
| `GET /api/v1/sources/scorecard` | Live per-source grade (A-F), score, and deductions. |
| `GET /api/v1/sources/lag` | Per-source publish-to-first-seen lag; `days` (default 7, clamped 1..30). |
| `GET /api/v1/admin/outbox/stats` | Admin-only: outbox counters. Requires `X-Admin-Token`. |
| `GET /api/v1/admin/outbox/poisoned` | Admin-only: list poisoned outbox rows (`page`, `size`, optional `topic`). Requires `X-Admin-Token`. |
| `POST /api/v1/admin/outbox/poisoned/{id}/replay` | Admin-only: replay one poisoned outbox row. Requires `X-Admin-Token`. |
| `POST /api/v1/admin/outbox/poisoned/replay-batch` | Admin-only: replay oldest poisoned rows (`topic`, `limit`). Requires `X-Admin-Token`. |
| `POST /api/v1/admin/outbox/cleanup` | Admin-only: run outbox cleanup. Requires `X-Admin-Token`. |
| `GET /actuator/health/readiness` | Readiness probe (`readinessState`, `db`, `pollCycleHeartbeat`). |
| `GET /actuator/health/liveness` | Liveness probe (`livenessState`). |
| `/swagger-ui.html`, `/v3/api-docs` | OpenAPI documentation. |

Unknown query parameters, malformed cursors, and bad ranges return `400 application/problem+json`.

## Configuration

Key environment variables:

| Variable | Purpose |
|---|---|
| `SPRING_DATASOURCE_URL` / `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` | PostgreSQL connection |
| `KAFKA_BOOTSTRAP_SERVERS` (or `SPRING_KAFKA_BOOTSTRAP_SERVERS`) | Kafka bootstrap servers |
| `FEED_ADMIN_API_KEY` | Admin API token for `/api/v1/admin/**` (required; closed by design when unset/blank) |
| `FEED_POLLER_WORKER_ID` | Stable poller worker identity for leases/diagnostics |
| `DB_POOL_MAX_SIZE`, `DB_POOL_MIN_IDLE` | HikariCP pool sizing |
| `FEED_ITEMS_DEFAULT_PAGE_SIZE`, `FEED_ITEMS_MAX_PAGE_SIZE`, `FEED_ITEMS_SEARCH_LANGUAGE` | Items query defaults/caps |
| `JAVA_TOOL_OPTIONS` | JVM flags (e.g. `-Xmx768m`) |

The 51 configured sources are listed in `src/main/resources/application.yml` - world and national news, markets and trading wires, technology, company news, and central-bank and official releases (the original seed set included BBC News World, The Verge, Bloomberg Markets, the Federal Reserve, and the Bank of Canada). Sources that were considered and refused are documented in [docs/rejected-sources.md](docs/rejected-sources.md). Per-class poll intervals live under `feed.cadence.*`; item retention is `feed.retention.item-retention` (default `90d`).

## Subscribe

Feedline republishes merged RSS 2.0 feeds, one per category plus an all-items feed:

- `/feed/all.xml`
- `/feed/world.xml`
- `/feed/trading.xml`
- `/feed/canada.xml`
- `/feed/united-states.xml`
- `/feed/europe.xml`
- `/feed/asia-pacific.xml`
- `/feed/technology.xml`
- `/feed/official-releases.xml`
- `/feed/company-news.xml`

Import every subscription at once with `/feed/index.opml`.

## Development

```bash
mvn clean verify
```

The full local gate: JDK `HttpServer`/MockWebServer wire tests, Testcontainers PostgreSQL and Kafka integration tests (all under Surefire), plus SpotBugs with `failOnError=true`. Current baseline: 355 tests, 0 failures/errors/skips, 0 SpotBugs findings ([REPORT-POLLING-CADENCE.md](REPORT-POLLING-CADENCE.md)).

Tests a reader should know exist:

- Outbox invariant by fault injection (`OutboxInvariantTest`): real Postgres + real Kafka across DB failure mid-ingest, broker down at relay time, and relay killed between Kafka ack and mark-published; asserts DB items equal distinct consumed event keys.
- Docker-free smoke slice (`DockerFreeSmokeSliceTest`): context boots with no Docker available, actuator health returns 200, `FeedPollerService` bean present.
- Route enumeration (`AdminRouteEnumerationTest`): every `/api/v1/admin/**` route x (no token, wrong token, burned default token) -> 401, including path variants.
- Labelled fixtures (`InstrumentLabelledFixtureTest`, `EventTypeLabelledFixtureTest`): the 200-item precision/recall gates reported above.

## Decisions

Design decisions, alternatives considered, and rationale: [DECISIONS.md](DECISIONS.md). The full-system audit and its completion report: [REPORT-AUDIT-COMPLETION.md](REPORT-AUDIT-COMPLETION.md). Further milestone reports are in the repository root (`REPORT-*.md`).

## License

See [LICENSE](LICENSE) - MIT License.
