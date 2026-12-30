# REPORT-OTTAWA-LOCAL-2026-12-29

## Scope
Ottawa local news section (operator-approved 2026-12-29). Local Ottawa headlines in their own dashboard section (`Ottawa`), auto-updated via existing polling. No scraping, browser impersonation, or robots/paywall circumvention; blocked or failing sources stay out. No cleanup deletions, no git checkout discards, no untracked removal. Fast-forward only. No tmux. No `.env` read or credential output.

## Base / Toolchain Gate
- `git fetch origin`: OK.
- `origin/main` contains `2079e67` (389-test baseline): confirmed (`git merge-base --is-ancestor 2079e67 origin/main` = 0; `origin/main` @ `2079e67`).
- Branch: `ottawa-local-2026-12-29` from `origin/main`.
- Toolchain: `mvn -v` OK (Apache Maven 3.9.12, Java 21.0.13.1); `docker info` OK (Server 29.1.3).

## Step 0 — Source Verification
- **Category/tag mechanism**: `feed.sources[]` in `src/main/resources/application.yml`; category mapping in `src/main/resources/static/categories.json`; `SourceCategoryService` loads `static/categories.json` for clustering/cadence; `CategoryFeedService` & `CategoryFeedController` serve `/feed/{slug}.xml` and `/feed/index.opml`; `CategoriesPartitionTest` enforces 1:1 partition between `application.yml` sources and `categories.json`.
- **Cadence**: `PollCadence.intervalFor()` assigns `feed.cadence.general` (`300s`) to any mapped category other than `Trading` or `Official Releases` when no `fast-sources`, `release-calendar`, or `cadence-class` overrides it.
- **Section order**: `src/main/resources/static/index.html` (`#view-reader [data-panel]`), verified by `DashboardUxSeamTest#topBarComesFirstReaderPanelsStayInOrderOpsControlsComeLast`. Order updated to: `clusters` (Top Stories) -> `sports` -> `jobs` -> `ottawa` -> `importance` -> `items` (Explorer) -> `officials` -> `subscribe` -> `#ops-controls` (Ops).
- **Clustering inclusion rules**: `StoryClusterService` only excludes `"Jobs"` (`isJobItem` and `getClusters`). `"Ottawa"` stays in Top Stories clustering automatically (like `"Sports"`, unlike `"Jobs"`).

## Step 1 — Survey (Protocol v2)
Production UA: `Feedline/0.1 (+https://github.com/kopekijay11-hub/feedline)` (verified 2026-12-30T03:32:40Z). Robots.txt evaluated fail-closed (unfetchable/timeout => DENY).

| Candidate | Feed URL | Robots (fail-closed) | HTTP / Content-Type | Parses | Items/poll | >100 flag | Newest item (freshness) | Verdict |
|---|---|---|---|---|---:|---|---|---|
| CBC Ottawa | `https://www.cbc.ca/webfeed/rss/rss-canada-ottawa` | TimeoutError (fail-closed DENY) | TimeoutError | No | 0 | No | N/A | **REJECT** (robots/feed unreachable) |
| CTV Ottawa | `https://www.ctvnews.ca/arc/outboundfeeds/rss/category/ottawa/?outputType=xml` | 200 (ALLOW) | 200 `application/xml; charset=utf-8` | Yes (RSS) | 17 | No | `2026-12-30T02:10:49-04:00` (fresh) | **PASS** (admitted) |
| Ottawa Citizen | `https://ottawacitizen.com/feed/` | 200 (ALLOW) | 200 `text/html; charset=UTF-8` (redirects to `/`) | No (XML ParseError) | 0 | No | N/A | **REJECT** (not an XML feed) |
| Ottawa Sun | `https://ottawasun.com/feed/` | 200 (ALLOW) | 200 `application/rss+xml; charset=UTF-8` | Yes (RSS) | 10 | No | `2026-12-29T04:00:00-05:00` (18.5h, fresh) | **PASS** (admitted) |
| City of Ottawa news | `https://ottawa.ca/en/news.rss` | 200 (ALLOW) | 200 `application/rss+xml; charset=utf-8` | Yes (RSS) | 10 | No | `2026-12-29T10:00:29-05:00` (12.5h, fresh) | **PASS** (admitted) |
| Ottawa Police news | `https://www.ottawapolice.ca/en/news/rss` | 200 (ALLOW) | 200 `text/xml` | Yes (RSS) | 290 | **YES (290)** | `2026-12-30T00:00:00+00:00` (3.5h, fresh) | **PASS** (admitted; >100 flagged) |
| OC Transpo alerts | `https://www.octranspo.com/en/feeds/updates-en/` | 200 (ALLOW) | 200 `text/xml; charset=utf-8` | Yes (RSS) | 17 | No | `2026-12-29T22:11:00-05:00` (0.4h, fresh) | **PASS** (admitted) |
| Ottawa Business Journal | `https://obj.ca/feed/` | 200 (ALLOW) | 200 `application/rss+xml; charset=UTF-8` | Yes (RSS) | 20 | No | `2026-12-22T19:51:09+00:00` (175.7h, >7d) | **REJECT** (stale >7d threshold) |

5 candidates passed (>=2 required); stop condition not triggered.

## Step 2 — Admitted Sources & Category
- Added `Ottawa` category in `src/main/resources/static/categories.json` (used by `SourceCategoryService` and `CategoryFeedService`).
- Admitted 5 passing sources in `src/main/resources/application.yml` (`enabled: true`, no explicit `cadence-class` -> `300s` general cadence via `PollCadence`):
  - `CTV Ottawa` (`https://www.ctvnews.ca/arc/outboundfeeds/rss/category/ottawa/?outputType=xml`)
  - `Ottawa Sun` (`https://ottawasun.com/feed/`)
  - `City of Ottawa` (`https://ottawa.ca/en/news.rss`)
  - `Ottawa Police` (`https://www.ottawapolice.ca/en/news/rss`)
  - `OC Transpo` (`https://www.octranspo.com/en/feeds/updates-en/`)
- Top Stories clustering: unchanged (`Ottawa` remains included in `StoryClusterService`).

## Step 3 — Ottawa Section
- Added `data-panel="ottawa"` in `src/main/resources/static/index.html` after `jobs` and before `importance` (order: Top Stories -> Sports -> Jobs -> Ottawa -> importance -> Explorer -> Officials -> Subscribe -> Ops).
- Added keyword search (`#ottawa-form`, `#ottawa-q`, `#ottawa-reset`), newest-first sorting (`category=Ottawa&sort=recent&size=100`), `America/Toronto` timestamps (`fmtTime`), `/feed/ottawa.xml` head link + Subscribe button, and `loadOttawa()` / auto-refresh / refresh-all wiring in `src/main/resources/static/ops.js`.

## Tests (Hermetic)
- `OttawaCategoryConfigTest`: verifies 5 admitted sources configured, enabled, mapped to `Ottawa`, `300s` general cadence fallback, and rejected sources absent.
- `CategoryFeedSeamTest#ottawaCategoryFeedRendersAdmittedOttawaSources`: verifies `/feed/ottawa.xml` and `/feed/index.opml`.
- `DashboardUxSeamTest`: updated panel order assertion (`jobs < ottawa < importance`) and added `ottawaPanelSearchAndFeedLinksPresent`.
- Suite arithmetic: `389` (baseline) + `3` = **`392`** tests.

## Verification
- `mvn clean verify`: **BUILD SUCCESS** — `Tests run: 392, Failures: 0, Errors: 0, Skipped: 0`; SpotBugs: `BugInstance size is 0`, `Error size is 0`.
- Live stack (`docker compose up -d --build`):
  - Localhost health (`http://localhost:8080/actuator/health`): `{"status":"UP","groups":["liveness","readiness"]}`
  - Tailscale health (`http://100.113.126.45:8080/actuator/health`): `{"status":"UP","groups":["liveness","readiness"]}`
  - Live Ottawa sources (`pollIntervalSeconds: 300`): `CTV Ottawa` UP (17), `City of Ottawa` UP (10), `Ottawa Police` UP (290), `OC Transpo` UP (17); `Ottawa Sun` DEGRADED on initial cycle.
  - `/feed/ottawa.xml`: HTTP 200, **50 items**.
  - Ottawa panel count + newest title (`/api/v1/items?category=Ottawa&sort=recent&size=100` & live DOM): **333 Ottawa headlines total — showing 100 — newest first**; newest title: `20 Rideau : Cancelled trip`.
  - CDP 390px (`google-chrome --headless=new`, `390x844`): `innerWidth=390`, `docScrollWidth=390`, `bodyScrollWidth=390`, `overflowX=false`; `panelsOrder=["clusters","sports","jobs","ottawa","importance","items","officials","subscribe"]`.
- `free -h`: Mem `22Gi` total, `6.4Gi` used, `7.4Gi` free, `16Gi` available; Swap `8.0Gi` total, `3.3Gi` used, `4.7Gi` free.

## Verdicts
- BASE: PASS (`origin/main` @ `2079e67`, 389 tests; branch `ottawa-local-2026-12-29`)
- CODE: `a88e1877f0a6f94cc3012ce1b210e86d28dae90b`
- REPORT: this commit (parent = `a88e1877f0a6f94cc3012ce1b210e86d28dae90b`)
- VERIFY: PASS (`mvn clean verify` 392/392 green, SpotBugs 0; live health UP localhost + Tailscale; `/feed/ottawa.xml` 50 items; Ottawa panel 333 total / newest `20 Rideau : Cancelled trip`; CDP 390px 0 overflow)
