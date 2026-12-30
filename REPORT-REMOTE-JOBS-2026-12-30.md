# Remote & Canada Jobs Survey and Admission Report (2026-12-30)

- **BASE**: PASS — `origin/main` at `c5c7319` (397 tests); branch `remote-jobs-survey-2026-12-30` created from `origin/main`; Maven 3.9.12 / Java 21.0.13.1 / Docker 29.1.3 verified.
- **CODE**: PASS — commit `e20cd00` admits `Canada Job Bank Remote` (`tags: [REMOTE]`) and `Canada Job Bank Ottawa Remote` (`tags: [OTTAWA, REMOTE]`) at 300s cadence, maps both to `Jobs` in `categories.json` and `Remote` in `ops.js` (`JOB_FILTER_OF_SOURCE`), and leaves existing 5 Jobs sources untouched.
- **REPORT**: PASS — `REPORT-REMOTE-JOBS-2026-12-30.md` (parent `e20cd00`), survey table + live verification + `free -h` recorded below.
- **VERIFY**: PASS — `mvn clean verify` green (`398` tests = `397` base + `1` new test, 0 failures, 0 errors, 0 skipped; SpotBugs 0); live `docker compose up -d --build` UP on localhost (`200`) and Tailscale `100.113.126.45` (`200`); both new sources polling `UP`; Remote chip total `2616` across 4 sources.

---

## STEP 0 — Baseline Jobs Mapping (Verified from Source)

- `src/main/resources/application.yml` (5 existing Jobs sources, all 300s general cadence):
  - `We Work Remotely` (`https://weworkremotely.com/remote-jobs.rss`)
  - `Canada Job Bank` (`https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed`)
  - `Himalaya` (`https://himalayas.app/jobs/rss`)
  - `Canada Job Bank Ottawa` (`?mid=22409`, `tags: [OTTAWA]`)
  - `Canada Job Bank Software` (`?searchstring=software`, `tags: [SOFTWARE]`)
- `src/main/resources/static/categories.json`: all 5 mapped to `"Jobs"`.
- `src/main/resources/static/ops.js`: `JOB_FILTERS = ['All', 'Ottawa', 'Software', 'Remote']`, `JOB_FILTER_OF_SOURCE` mapped `'We Work Remotely'` and `'Himalaya'` to `'Remote'`.

---

## STEP 1 — Survey Protocol v2

Probed with production User-Agent `Feedline/0.1 (+https://github.com/kopekijay11-hub/feedline)`, fail-closed `robots.txt` check, 15s read timeout, and strict XML (RSS/Atom) parsing. LinkedIn and Indeed were excluded (forbidden).

| Candidate | Probe URL(s) | `robots.txt` (UA: Feedline) | Parse / HTTP / Content-Type | Freshness | Items/Poll | >100 | Verdict |
|---|---|---|---|---|---|---|---|
| **Canada Job Bank Remote** | `https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed?fskl=15141` | HTTP 200 (`User-agent: * / Disallow:`) → **ALLOW** | HTTP 200, `application/atom+xml;charset=UTF-8`, valid Atom | `2026-12-28T07:00:00Z` to `2026-12-29T11:28:00Z` | 6 | No | **PASS** |
| **Canada Job Bank Ottawa + Remote** | `https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed?mid=22409&fskl=15141` | HTTP 200 (`User-agent: * / Disallow:`) → **ALLOW** | HTTP 200, `application/atom+xml;charset=UTF-8`, valid Atom | `2026-12-29T06:00:00Z` to `2026-12-29T11:28:00Z` | 5 | No | **PASS** |
| **Wellfound** | `https://wellfound.com/jobs.rss`, `/jobs` | HTTP 200 | `/jobs.rss` HTTP 404; `/jobs` HTML has no RSS/Atom `<link>` | — | — | — | **REJECT** |
| **Built In (Canada/Toronto)** | `https://builtin.com/jobs/remote/feed`, `builtintoronto.com/jobs/remote` | HTTP 200 | `/jobs/remote/feed` returns `text/html` (192 KB); no RSS/Atom `<link>` | — | — | — | **REJECT** |
| **Workopolis remote** | `https://www.workopolis.com/rss`, `/jobsearch/remote-jobs` | HTTP 200 (`Disallow: /serp?`) | `/rss` HTTP 404; `/jobsearch/remote-jobs` HTTP 403 | — | — | — | **REJECT** |
| **Eluta** | `https://www.eluta.ca/rss?` | HTTP 200 (`Disallow: /rss?`) → **DISALLOW** | Blocked by `robots.txt` fail-closed | — | — | — | **REJECT** |
| **CareerJet Canada** | `https://www.careerjet.ca/search/rss?s=remote&l=Canada`, `/remote-jobs` | HTTP 200 | `/search/rss` HTTP 404; `/remote-jobs` HTML has no RSS/Atom `<link>` | — | — | — | **REJECT** |
| **Jooble Canada** | `https://ca.jooble.org/rss?ukw=remote` | HTTP 200 | HTTP 403 Forbidden | — | — | — | **REJECT** |
| **Remote.co** | `https://remote.co/remote-jobs/feed/` | Read timeout (10s) → **DISALLOW** | Read timeout (15s) | — | — | — | **REJECT** |
| **FlexJobs** | `https://www.flexjobs.com/rss/` | Read timeout (10s) → **DISALLOW** | Read timeout (15s); paywalled board | — | — | — | **REJECT** |
| **Canadian tech boards (BetaKit, Techvibes)** | `https://betakit.com/jobs/feed/`, `betakit.com/tag/jobs/feed/`, `techvibes.com/jobs/feed/` | HTTP 200 | `/jobs/feed/` returns HTML; `betakit.com/tag/jobs/feed/` is tech news articles (150 items `>100`), not job listings; `techvibes.com/jobs/feed/` returns HTML (562 KB) | — | — | Yes (150 on BetaKit news) | **REJECT** |
| **GC Jobs remote** | `https://emploisfp-psjobs.cfp-psc.gc.ca`, `canada.ca/.../government.html` | `cfp-psc.gc.ca` timeout (10s) → **DISALLOW**; `canada.ca` HTTP 200 | `canada.ca` HTML has no RSS/Atom `<link>` | — | — | — | **REJECT** |

---

## STEP 2 & STEP 3 — Admission & Remote Chip Verification

Admitted the 2 passing sources in `application.yml`, `categories.json` (`"Jobs"`), and `ops.js` (`JOB_FILTER_OF_SOURCE` → `'Remote'`):

| Source Name | ID (Live) | URL | Tags | Cadence | Live State | Items (Live) |
|---|---|---|---|---|---|---|
| `Canada Job Bank Remote` | 4962 | `https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed?fskl=15141` | `[REMOTE]` | 300s | `UP` (`2026-12-30T05:37:32Z`) | 6 |
| `Canada Job Bank Ottawa Remote` | 4963 | `https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed?mid=22409&fskl=15141` | `[OTTAWA, REMOTE]` | 300s | `UP` (`2026-12-30T05:37:33Z`) | 5 |
| `Himalaya` | 156 | `https://himalayas.app/jobs/rss` | — | 300s | `UP` (`2026-12-30T05:36:15Z`) | 2480 |
| `We Work Remotely` | 154 | `https://weworkremotely.com/remote-jobs.rss` | — | 300s | `UP` (`2026-12-30T05:36:30Z`) | 125 |

- **Remote chip total**: `2616` (`6 + 5 + 2480 + 125 = 2616`), verified via `/api/v1/items?sources=154,156,4962,4963&size=100`.

---

## Tests, SpotBugs & Live Host Verification

- **Hermetic suite (`mvn clean verify`)**:
  - `Tests run: 398, Failures: 0, Errors: 0, Skipped: 0` (baseline `397` + `1` new test `JobsCategoryConfigTest#remoteJobSourcesHaveExpectedTagsAndGeneralCadence`; also extended `JobsCategoryConfigTest#admittedJobSourcesAreConfiguredAndMappedToJobsCategory`, `OpsDashboardSeamTest`, and `PollingCadenceTest`).
  - SpotBugs: `BugInstance size is 0`, `Error size is 0`.
- **Live (`docker compose up -d --build`)**:
  - `http://localhost:8080/actuator/health` → `200 {"status":"UP","groups":["liveness","readiness"]}`
  - `http://100.113.126.45:8080/actuator/health` (Tailscale) → `200 {"status":"UP","groups":["liveness","readiness"]}`
- **Host memory (`free -h`)**:
  ```text
                 total        used        free      shared  buff/cache   available
  Mem:            22Gi       7.4Gi        12Gi       657Mi       3.7Gi        15Gi
  Swap:          8.0Gi       3.2Gi       4.8Gi
  ```
