# REPORT-SPORTS-LANE-2026-12-29

## Scope
Sports lane (operator-approved 2026-12-29, queued after fix bundle). League sports RSS headlines into Feedline under a new `Sports` category with a dashboard Sports section (league filter chips + keyword search). Sports news remains in story clustering (no clustering changes). RSS headlines/updates only — no live scores, no scraping, no browser impersonation, no paywall/robots circumvention. No cleanup deletions, no git checkout discards, no removal of untracked files. Fast-forward only. No tmux. No `.env` read/print.

## Base / Gate
- `git fetch origin`: OK.
- `origin/main` contains fix-bundle merge `7741bf3` (359-test baseline): confirmed (`7741bf3 report: fix bundle verdict (final)` on origin/main).
- Branch: `sports-lane-2026-12-29` from `origin/main`.
- Toolchain: `mvn -v` OK (Apache Maven 3.9.12, Java 21.0.13.1). `docker info` OK (Server 29.1.3, docker group active).

## Step 0 — Premises (verified from source)
- Source config / categories: `feed.sources[]` in `src/main/resources/application.yml`; category map in `src/main/resources/static/categories.json`; `CategoriesPartitionTest` enforces every configured source appears in exactly one category; `SourceRegistryInitializer` seeds/syncs configured sources.
- Cadence: `PollCadence.intervalFor()` — fast-sources/release-calendar officials keep trading (60s); explicit cadence class (daily/low-frequency-official -> 3600s); category fallback (Trading/Official Releases -> 60s, else general -> 300s); unmapped -> trading. `feed.cadence.general=300s`.
- Protocol v2 (as implemented): `FeedFetcher` uses production UA `Feedline/0.1 (+https://github.com/kopekijay11-hub/feedline)`, robots.txt checked (fail-closed: unfetchable/unknown rules -> disallowed), conditional GET, per-host interval, redirect/SSRF guards, bounded body, Rome parse (`NotFeedDocumentException` on non-feed). `FeedPollerService` records fetch window size / freshness; items upserted per source+guid.
- Jobs panel pattern (reused): `data-panel="jobs"` section after Explorer with keyword search + category items-API filter (`/api/v1/items?category=Jobs&sort=recent&size=100`), `loadJobs()`/auto-refresh/refresh hooks, America/Toronto times, plain labels, phone-width table layout.
- Dashboard section order (before): clusters -> items -> jobs -> officials -> importance -> published -> subscribe. Sports placement: after Jobs (structure allows).

No Step 0 mismatch.

## Step 1 — Survey (protocol v2, production UA)
Production UA: `Feedline/0.1 (+https://github.com/kopekijay11-hub/feedline)`. Verification method (2026-12-29): robots.txt fetched with production UA and evaluated fail-closed (unfetchable => disallow); feed fetched with production UA (redirects followed), HTTP/content-type recorded, RSS/XML parsed, item count and newest pubDate observed. No scraping/browser impersonation/paywall/robots circumvention.

| Candidate | League | Feed URL | Robots (fetch/allow) | HTTP | Content-Type | Parses (RSS/XML) | Items/poll (observed) | >100/poll | Newest pubDate (freshness) | Verdict | Reason |
|---|---|---|---|---:|---|---|---:|---|---|---|---|
| CBC Sports | General/Canada sports | https://www.cbc.ca/sports/cmlink/rss-sports | NOFETCH / FAIL-CLOSED | n/a | n/a | no | n/a | n/a | n/a | REJECT | robots.txt not fetchable with production UA (fail-closed) |
| TSN | General/Canada sports | https://www.tsn.ca/rss/ | FETCHABLE / ALLOW (UA=*) | 404 | text/html | no | 0 | no | n/a | REJECT | HTTP 404; not a feed document |
| Sportsnet | General/Canada sports | https://www.sportsnet.ca/feed/ (resolved from /rss/) | FETCHABLE / ALLOW (UA=*) | 200 | text/xml | yes | 65 | no | Fri, 28 Aug 2026 00:37:42 EDT (stale, >7d) | REJECT | stale (newest item ~4 months old; beyond 7d freshness) |
| BBC Sport | Soccer | https://feeds.bbci.co.uk/sport/rss.xml | FETCHABLE / ALLOW (UA=*) | 200 | text/xml | yes | 81 | no | Mon, 28 Dec 2026 23:10:35 GMT (fresh) | PASS (admitted) | protocol v2 PASS |
| ESPN NHL | NHL | https://www.espn.com/espn/rss/nhl/news | FETCHABLE / ALLOW (UA=*; bot-only Disallow:/ groups do not apply to Feedline UA) | 200 | text/xml | yes | 11 | no | Mon, 28 Dec 2026 23:53:46 EST (fresh) | PASS (admitted) | protocol v2 PASS; NHL source passes |
| ESPN NBA | NBA | https://www.espn.com/espn/rss/nba/news | FETCHABLE / ALLOW (UA=*) | 200 | text/xml | yes | 14 | no | Mon, 28 Dec 2026 23:09:36 EST (fresh) | PASS (admitted) | protocol v2 PASS |
| ESPN NFL | NFL | https://www.espn.com/espn/rss/nfl/news | FETCHABLE / ALLOW (UA=*) | 200 | text/xml | yes | 20 | no | Mon, 28 Dec 2026 23:41:35 EST (fresh) | PASS (admitted) | protocol v2 PASS |
| ESPN MLB | MLB | https://www.espn.com/espn/rss/mlb/news | FETCHABLE / ALLOW (UA=*) | 200 | text/xml | yes | 20 | no | Mon, 28 Dec 2026 07:58:21 EST (fresh) | PASS (admitted) | protocol v2 PASS |
| ESPN Golf | PGA/Golf | https://www.espn.com/espn/rss/golf/news | FETCHABLE / ALLOW (UA=*) | 200 | text/xml | yes | 19 | no | Wed, 23 Dec 2026 23:11:49 EST (fresh, within 7d) | PASS (admitted) | protocol v2 PASS |
| ESPN Soccer | Soccer | https://www.espn.com/espn/rss/soccer/news | FETCHABLE / ALLOW (UA=*) | 200 | text/xml | yes | 17 | no | Mon, 28 Dec 2026 12:07:21 EST (fresh) | PASS (not admitted) | protocol v2 PASS; not admitted to avoid duplicate soccer source (BBC Sport covers soccer) |

Stop-condition check: >=4 protocol-v2 PASS (8 PASS) and NHL source PASS (ESPN NHL). No stop condition triggered.

## Step 2 — Admit (protocol-v2 PASS only, additive)
Admitted 6 sources / 6 leagues under new `Sports` category (additive only; no existing source/category removed):
- `ESPN NHL` (NHL, tag `NHL`) https://www.espn.com/espn/rss/nhl/news
- `ESPN NBA` (NBA, tag `NBA`) https://www.espn.com/espn/rss/nba/news
- `ESPN NFL` (NFL, tag `NFL`) https://www.espn.com/espn/rss/nfl/news
- `ESPN MLB` (MLB, tag `MLB`) https://www.espn.com/espn/rss/mlb/news
- `ESPN Golf` (PGA/Golf, tag `GOLF`) https://www.espn.com/espn/rss/golf/news
- `BBC Sport` (Soccer, tag `SOCCER`) https://feeds.bbci.co.uk/sport/rss.xml

Cadence choice (stated): **general cadence class (300s)** via Sports category fallback (`PollCadence` maps non-Trading/Official-Releases categories to `feed.cadence.general=300s`). No per-source cadence class declared; evidence (headline/update feeds, 11-81 items/poll, no live-score/tick requirement) does not justify trading (60s).

## Step 3 — Sports Section
- Dashboard panel `data-panel="sports"` placed after Jobs and before Officials (order now: clusters, items, jobs, sports, officials, importance, published, subscribe).
- Latest sports items newest-first; league filter chips (All + NHL/NBA/NFL/MLB/Golf/Soccer); keyword search box; America/Toronto times (`fmtTime`/existing Eastern formatter); plain-English labels; phone-width intact (existing responsive panel/table styles).
- Reuses Jobs panel machinery pattern: dedicated `loadSports()`/`buildSportsQuery()`/`renderSportsChips()`, `sort=recent&size=100`, league chip scopes to source IDs (All scopes to all sports source IDs), keyword `q` filter, auto-refresh + refresh hook, panel state.
- `/feed/sports.xml` link added to dashboard head + Subscribe panel; category RSS/OPML served by existing category feed path (`/feed/{category}.xml` resolves `sports`).

## Tests (hermetic, no live feeds)
- `SportsCategoryConfigTest`: admitted sports sources configured, enabled, tagged by league, mapped to `Sports`, no explicit cadence class.
- `CategoryFeedSeamTest#sportsCategoryFeedRendersAdmittedSportSources`: `/feed/sports.xml` renders Sports items + OPML contains sports feed.
- `OpsDashboardSeamTest#sportsPanelIsBetweenJobsAndOfficials`: panel placement after Jobs, league chips/search elements present, `/feed/sports.xml` links present, ops.js sports loader/chips/query wiring present.
- Suite arithmetic vs 359 baseline: 359 + 1 (SportsCategoryConfigTest) + 1 (CategoryFeedSeamTest sports) + 1 (OpsDashboardSeamTest sports) = 362 tests.

## Verify
- `mvn clean verify`: **BUILD SUCCESS** — Tests run: 362, Failures: 0, Errors: 0, Skipped: 0. SpotBugs: 0 bugs, 0 errors (`No errors/warnings found`).
- Live (`docker compose up -d --build`): stack up/healthy; `/actuator/health` = `UP`.
- Sports sources polling (live): ESPN NHL UP (lastSuccess 2026-12-29T08:11:23.942701Z, max7d=11), ESPN NBA UP (08:11:29.377757Z, 14), ESPN NFL UP (08:11:32.004921Z, 20), ESPN MLB UP (08:11:11.975601Z, 20), ESPN Golf UP (08:11:24.975351Z, 19), BBC Sport UP (08:11:29.563369Z, 81) — all pollIntervalSeconds=300.
- `/feed/sports.xml`: returns items (HTTP 200, `Feedline — Sports`, 50 items in feed).
- Sports section data path live: `/api/v1/items` sources-scoped (all 6 sports source IDs) total 165; NHL chip (ESPN NHL source) total 11; keyword `q=NHL` across sports sources returns NHL-matching items. (Dashboard JS wired to same query shape.)
- `free -h`: Mem total 22Gi, used 13Gi, free 2.6Gi, buff/cache 8.2Gi, available 9.1Gi; Swap total 8.0Gi, used 6.3Gi, free 1.7Gi.

## Verdict lines
- BASE: `origin/main` @ `7741bf3` (fix-bundle merge, 359-test baseline) — branch `sports-lane-2026-12-29`
- CODE SHA: `9b5b8d3cbd75b704f7e2d690abef2fd8a8ee6ca7`
- REPORT SHA: this commit (parent = `9b5b8d3cbd75b704f7e2d690abef2fd8a8ee6ca7`)
- VERIFY: `mvn clean verify` BUILD SUCCESS (362 tests, 0 failures, 0 errors; SpotBugs 0). Live stack UP; 6/6 sports sources UP polling; `/feed/sports.xml` returns items; Sports section data path + NHL chip filter verified.
- SPORTS: 6 sources admitted across 6 leagues (NHL, NBA, NFL, MLB, PGA/Golf, Soccer); section live.
