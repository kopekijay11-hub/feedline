# REPORT-JOBS-LANE-2026-12-28

Jobs lane Phase 1 — public job-board RSS sources into Feedline under a new Jobs category. Read-only ingestion only: no user postings, no accounts, no public exposure changes.

## Base
Branch: jobs-lane-2026-12-28
BASE: origin/main a29fd14658380c168f296ad8c1472463342145a6

## Step 0 — premises verified from source
- Source config format + location: sources declared under `feed.sources:` in `src/main/resources/application.yml` (each source: name, url, enabled; optional cadence-class, tags). Category mapping declared in `src/main/resources/static/categories.json` (source name -> category name).
- Cadence classes (PollCadence): trading 60s, general 300s, daily 3600s, low-frequency-official 3600s, release-calendar-official 60s; fast-sources (ForexLive, Benzinga) and release-calendar-official sources pinned to trading interval; explicit cadence-class wins; otherwise category fallback (Trading/Official Releases -> trading, otherwise general). Jobs category resolves to the general class (300s) for all admitted sources; no source evidence justified a different class.
- Source verification protocol v2 as implemented: production UA `Feedline/0.1 (+https://github.com/kopekijay11-hub/feedline)` on every fetch; robots.txt fail-closed (404 = allow; 403/unreadable = BLOCKED); feed validity = HTTP 200 AND parses as RSS/Atom after sniffing document start (`<?xml`, `<rss`, `<feed`, `<rdf`); freshness = newest item within content-freshness-threshold (7d default; low-frequency-official 35d); items-per-poll recorded (fetch window size); >100/poll = FLAGGED (reported).
- Category RSS/OPML generation path: `CategoryFeedController` serves GET /feed/{slug}.xml (/feed/jobs.xml), /feed/all.xml, /feed/index.opml; categories built from `categories.json`; source ids resolved from feed source repository by source name.
- Schema: no change required (`feed_sources` carries no category column; category is data-driven from categories.json).

## Step 1 — survey (protocol v2 applied to every candidate; production UA fetch + robots fail-closed + feed parse + freshness <= 7d + items-per-poll + >100/poll flag)

| Candidate | Feed URL | Robots | Fetch | Items | Newest item | >100/poll | Turnover (2 fetches) | Verdict |
|---|---|---|---|---|---|---|---|---|
| We Work Remotely | https://weworkremotely.com/remote-jobs.rss | 200 allows / | 200 application/rss+xml 914288 B | 100 | 2026-12-28T19:00:15Z | no | identical | PASS |
| RemoteOK | https://remoteok.com/remote-jobs.rss | 200 allows / | 410 Gone | 0 | n/a | n/a | n/a | FAIL (feed gone) |
| Remotive | https://remotive.com/remote-jobs/feed | 200 allows / | 200 application/rss+xml 193079 B | 10 | 2026-12-17T08:53:56Z | no | n/a | FAIL (STALE: 11d > 7d) |
| Jobicy | https://jobicy.com/jobs/feed | BLOCKED: Disallow: / | 200 application/rss+xml 1897233 B | 200 | 2026-12-28T18:16:56Z | yes | n/a | FAIL (ROBOTS blocked) |
| Working Nomads | none found (JSON API only) | n/a | n/a | n/a | n/a | n/a | n/a | FAIL (no feed) |
| Canada Job Bank | https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed | 200 allows / (Disallow: empty) | 200 application/atom+xml 56806 B | 100 | 2026-12-28T16:24:50Z | no | identical | PASS |
| Himalaya | https://himalayas.app/jobs/rss | 200 allows / | 200 application/rss+xml 766919 B | 100 | 2026-12-28T21:19:10Z | no | identical | PASS |

## Step 2 — admit (protocol-v2 PASS only; additive seeding)
Admitted (3): We Work Remotely, Canada Job Bank, Himalaya.
- application.yml: +3 sources under feed.sources (enabled: true, no cadence-class -> general class 300s via Jobs category).
- categories.json: +3 mappings to category "Jobs".
- index.html: Jobs alternate link + feed-row button. ops.js: CATEGORY_ORDER + 'Jobs'.
- Dockerfile: fixed stale jar copy path (feedline-1.0.0.jar) so docker compose rebuild works.
Rejected (4): RemoteOK (feed gone HTTP 410), Remotive (stale, newest item 11 days old > 7d gate), Jobicy (robots Disallow: / -> fail-closed BLOCKED), Working Nomads (no RSS/Atom feed found; only JSON API). None required circumvention.

Cadence choice: general class (300s) for all admitted sources — Jobs category is neither Trading nor Official Releases, so PollCadence falls back to the general interval; no source evidence justified otherwise.

## Step 3 — tests
- JobsCategoryConfigTest (new): the three job sources are configured and mapped to "Jobs"; "Jobs" category present.
- CategoryFeedSeamTest.jobsCategoryFeedRendersAdmittedJobSources: /feed/jobs.xml 200, "Feedline — Jobs", item rendered, /feed/index.opml contains /feed/jobs.xml.
- PollingCadenceTest.jobsCategorySourcesUseGeneralInterval: each job source resolves to the general interval (300s).

## Verify
- mvn clean verify: 345 run, 0 failures, 0 errors, SpotBugs 0 — BUILD SUCCESS.
- Live check: docker compose up -d (rebuild); actuator /actuator/health UP; Jobs sources polling; /feed/jobs.xml returns 50 items (cap) including job-board items; /feed/index.opml contains /feed/jobs.xml.
- free -h: Mem 22Gi total, 11Gi used, 3.9Gi free, 11Gi available; Swap 8.0Gi total, 6.1Gi used, 1.9Gi free.

## Verdict lines
BASE: origin/main a29fd14658380c168f296ad8c1472463342145a6
CODE SHA: 92ef2458eea24038dd7ac56dd75bc71071a032f2
REPORT SHA: this commit (parent = 92ef2458eea24038dd7ac56dd75bc71071a032f2)
VERIFY: 345 run, 0 failures, 0 errors, SpotBugs 0 — BUILD SUCCESS
JOBS: 3 sources admitted, category live, items ingesting

## Stop conditions
None triggered: base/toolchain gate OK; Step 0 premises match; >=3 candidates passed protocol v2; verify green; no candidate required circumvention.
