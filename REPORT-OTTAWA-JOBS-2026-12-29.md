# Ottawa & Software Jobs Report — 2026-12-29

- **Branch:** `ottawa-jobs-2026-12-29`
- **Base:** `6c0e9ae5308d87163a95afe28d61e9b63abadb72` (`origin/main`, 377-test baseline)
- **Code Commit:** `e3f75d4c07a5ffb9e81c4a37b1d62fe5218f230b`
- **Host / Toolchain:** EliteDesk (`Linux 7.0.0-56-generic`), Apache Maven `3.9.12`, OpenJDK `21.0.13.1`, Docker `29.1.3`

## STEP 0 — Baseline Verification (from source)

- **Existing Jobs sources** ([application.yml](src/main/resources/application.yml), [categories.json](src/main/resources/static/categories.json)):
  - `We Work Remotely` (`https://weworkremotely.com/remote-jobs.rss`, `enabled: true`, category `Jobs`)
  - `Canada Job Bank` (`https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed`, `enabled: true`, category `Jobs`)
  - `Himalaya` (`https://himalayas.app/jobs/rss`, `enabled: true`, category `Jobs`)
- **Cadence** ([PollCadence.java](src/main/java/ca/feedline/service/PollCadence.java), [application.yml](src/main/resources/application.yml)): `Jobs` falls back to `feed.cadence.general` (`300s`).
- **Tagging mechanism (Sports pattern)** ([application.yml](src/main/resources/application.yml), [ops.js](src/main/resources/static/ops.js)):
  - `application.yml` declares `tags: [<TAG>]` on each source (e.g. `[NHL]`, `[NBA]`).
  - `ops.js` maps source names to filter chips (`SPORTS_LEAGUES`, `SPORTS_LEAGUE_OF_SOURCE`) and resolves matching source IDs from `state.lastSources` into `/api/v1/items?sources=<ids>&sort=recent&size=100`.
- **Items API filters** ([ItemsController.java](src/main/java/ca/feedline/web/ItemsController.java), [ItemQueryService.java](src/main/java/ca/feedline/service/ItemQueryService.java)): `source`, `sources` (comma-separated, max 50), `q`, `from`/`to`, `fetchedFrom`/`fetchedTo`, `cursor`, `size` (max 100), `sort` (`recent` / `top`), `category` (mutually exclusive with `source`/`sources`).

## STEP 1 — Candidate Survey (Protocol v2)

Production User-Agent: `Feedline/0.1 (+https://github.com/kopekijay11-hub/feedline)`

| Candidate | URL | Robots (fail-closed) | HTTP / Parse | Freshness | Items/Poll | >100/poll | Verdict |
|---|---|---|---|---|---|---|---|
| Canada Job Bank Ottawa (`mid=22409`) | `https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed?mid=22409` | HTTP 200, allowed | HTTP 200 Atom XML, valid | `2026-12-29T13:00:00Z` | 50 | No | **PASS** (admitted) |
| Canada Job Bank Software | `https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed?searchstring=software` | HTTP 200, allowed | HTTP 200 Atom XML, valid | `2026-12-29T11:00:00Z` | 6 | No | **PASS** (admitted) |
| Canada Job Bank Ottawa+Software | `...?mid=22409&searchstring=software` | HTTP 200, allowed | HTTP 200 Atom XML, valid | — | 0 | No | **SKIP** (0 items) |
| Canada Job Bank (`locationstring=Ottawa,ON`) | `...?locationstring=Ottawa%2C+ON` | HTTP 200, allowed | HTTP 200 Atom XML | `2026-12-29T13:49:00Z` | 100 | No | **FAIL** (location filter ignored; returned Brossard/Surrey/Calgary) |
| Canada Job Bank (`searchstring=Ottawa`) | `...?searchstring=Ottawa` | HTTP 200, allowed | HTTP 200 Atom XML | — | 0 | No | **FAIL** (0 items) |
| City of Ottawa (`ottawa.ca`) | `https://ottawa.ca/en/city-hall/jobs-city/rss.xml` | HTTP 200, allowed | HTTP 404 | — | — | — | **FAIL** (no public jobs RSS) |
| CharityVillage | `https://charityvillage.com/rss` | HTTP 200, allowed | HTTP 404 | — | — | — | **FAIL** (no public jobs RSS) |
| Workopolis | `https://www.workopolis.com/rss` | HTTP 200, allowed | HTTP 404 | — | — | — | **FAIL** (no public jobs RSS) |
| OttawaJobs (`ottawajobs.ca`) | `https://ottawajobs.ca/feed` | HTTP 404 (fail-closed) | — | — | — | — | **FAIL** (robots.txt 404) |
| GC Jobs (`emploisfp-psjobs.cfp-psc.gc.ca`) | `https://emploisfp-psjobs.cfp-psc.gc.ca/...` | Timeout (fail-closed) | — | — | — | — | **FAIL** (no public RSS; robots timeout) |
| Reddit `r/ottawajobs` | `https://www.reddit.com/r/ottawajobs/.rss` | HTTP 200, **Disallowed** | — | — | — | — | **FAIL** (robots disallowed) |
| Jobicy Software / General | `https://jobicy.com/jobs-rss-feed?query=software%20engineer` | HTTP 200, allowed | HTTP 200 `text/html`, XML parse error | — | — | — | **FAIL** (HTML, not RSS/XML) |
| Remotive Software | `https://remotive.com/feed/software-development` | HTTP 200, allowed | HTTP 404 | — | — | — | **FAIL** (404) |
| WWR Programming | `https://weworkremotely.com/categories/remote-programming-jobs.rss` | HTTP 200, allowed | HTTP 200 RSS, valid | `2026-12-01` | 25 | No | **SKIP** (subset of existing `We Work Remotely` `remote-jobs.rss`) |
| Python.org Jobs | `https://www.python.org/jobs/feed/rss/` | HTTP 200, allowed | HTTP 200 RSS, valid | `pubDate` missing (`None`) | 20 | No | **SKIP** (missing `pubDate`) |

## STEP 2 & STEP 3 — Admission & Jobs Panel

- **Admitted sources** (additive; existing 3 job sources untouched):
  - `Canada Job Bank Ottawa` (`https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed?mid=22409`, `tags: [OTTAWA]`, category `Jobs`, cadence `300s`)
  - `Canada Job Bank Software` (`https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed?searchstring=software`, `tags: [SOFTWARE]`, category `Jobs`, cadence `300s`)
- **Jobs panel filter chips** (`All` / `Ottawa` / `Software` / `Remote`, default `All` newest-first, keyword search preserved, `America/Toronto` times, phone-width `.chips` flex-wrap):
  - `All` -> `category=Jobs` (all 5 Jobs sources, including `Canada Job Bank` general)
  - `Ottawa` -> `Canada Job Bank Ottawa` (`OTTAWA`)
  - `Software` -> `Canada Job Bank Software` (`SOFTWARE`)
  - `Remote` -> `We Work Remotely`, `Himalaya`

## Verification

- **Hermetic suite (`mvn clean verify`):**
  - `Tests run: 379, Failures: 0, Errors: 0, Skipped: 0` (377 baseline + 2 new tests in `JobsCategoryConfigTest` and `OpsDashboardSeamTest`, plus extended `CategoryFeedSeamTest#jobsCategoryFeedRendersAdmittedJobSources`)
  - SpotBugs: `BugInstance size is 0`, `Error size is 0`
- **Live Docker Compose (`docker compose up -d --build`):**
  - `/actuator/health`: `{"status":"UP","groups":["liveness","readiness"]}`
  - All 5 Jobs sources polling `state=UP` (`lastError=None`)
  - `/feed/jobs.xml`: `50` items
  - Ottawa chip (`sources=3199`): `total=50`, `showing=50`, newest: `quality assurance officer`
  - Software chip (`sources=3200`): `total=6`, `showing=6`, newest: `director of technology`
  - `free -h`: `22Gi` total, `8.0Gi` used, `9.8Gi` free, `14Gi` available

## Verdicts

- `BASE: PASS (6c0e9ae)`
- `CODE: PASS (e3f75d4)`
- `REPORT: PASS (REPORT-OTTAWA-JOBS-2026-12-29.md)`
- `VERIFY: PASS (379/379 tests, SpotBugs 0, live UP)`
- `JOBS: 2 sources admitted, chips live`
