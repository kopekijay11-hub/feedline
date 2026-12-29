# REPORT-JOBS-SECTION-2026-12-28

Branch: `jobs-section-2026-12-28` (created from `origin/main`, fast-forward only; no merge, HOLD pending grading).
Machine: tower Neon / EliteDesk. Workdir: ~/feedline.

## BASE

- `git fetch origin` OK. `origin/main` contains PWA merge `3fa3ba0` (350-test baseline).
- Toolchain gate: `mvn -v` OK; `docker info` OK (docker group active). No `.env` files read; no credentials printed.
- Baseline arithmetic confirmed before code changes: `mvn -B clean test` on `3fa3ba0` -> 350 tests, 0 failures, 0 errors, 0 skipped.

### Step 0 (premises verified from source; no mismatch)

- `StoryClusterService.performPass` (src/main/java/ca/feedline/service/StoryClusterService.java:154) selects in-window unclustered items (`fetchedAt >= now - windowHours`, not already clustered) as clustering subjects, matches them against in-window existing clusters by title/wire Jaccard, and writes clusters/members. Thresholds (0.60/0.40), windows (48h subject / 2W cluster), and sorts are untouched.
- Category per source is resolved from `static/categories.json` via `SourceCategoryService` (source name -> category); "Jobs" covers weworkremotely.com, jobbank.gc.ca, himalayas.app.
- Dashboard panel order in `index.html`: Top Stories (clusters) -> Explorer (items) -> Officials -> Importance -> Published -> Subscribe. Explorer search submits `/api/v1/items` with `q`/sources/fetched window/size; `sort=top` when `q` or top stories.
- Items API has NO category parameter. Step 0 proved none exists -> additive `category` query parameter only (source-category filter resolved from `categories.json`; mutually exclusive with `source`/`sources`). No new backend.

## BUILD (exact scope)

1. Clustering exclusion: Jobs-category source items are excluded from clustering subjects and from joining existing clusters (StoryClusterService, via source-name -> category resolution, no lazy-proxy initialization outside a transaction). Existing job clusters in DB/bank are left untouched (no deletion, no bank rewrite); they are not surfaced in news sections and age out of the 48h window. News clustering behavior otherwise byte-identical.
2. Jobs dashboard section: new panel placed after Explorer, before Officials (`index.html` `data-panel="jobs"`), listing latest job postings newest-first (`/api/v1/items?category=Jobs&sort=recent&size=100`) with title, source, time (America/Toronto presentation via `fmtTime`), and link; a search box filters postings by keyword (`q`); plain-English labels ("Job openings", "Latest job postings", "Search jobs (keyword)", "Posted", "Link"). Reuses existing items API/search machinery; no new backend.
3. Top Stories / Most Published / importance use `listClusters`, which excludes clusters containing any Jobs-category member; after a fresh clustering pass they show zero job postings.

## TESTS

- Clustering exclusion: job item + matching news item do not cluster; job items never appear in clusters; existing job cluster left in DB untouched and hidden from news sections; job items never join an existing news cluster.
- Jobs section/API: `/api/v1/items?category=Jobs` returns postings; keyword filter (`q`) narrows results; category cannot be combined with `source`/`sources` (400); unfiltered endpoint unchanged.
- Suite arithmetic: baseline 350 -> `mvn -B clean test` 355 tests, 0 failures, 0 errors, 0 skipped (+5 new: 4 clustering exclusion + 1 dashboard placement). Hermetic (no live feeds; Testcontainers Postgres).

## VERIFY

- `mvn -B clean verify` green: 355 tests run, 0 failures, 0 errors, 0 skipped. SpotBugs: 0 bugs (`target/spotbugs.xml` 0 BugInstance).
- `docker compose up -d --build`; `/actuator/health` -> `{"status":"UP",...}`.
- Awaited clustering pass: log `Story cluster pass completed in 13308 ms; items considered: 1817`.
- Top Stories `/api/v1/clusters?sinceHours=48&sort=recent`: 42 clusters, 0 touching Jobs-category sources (news-only).
- Jobs section `/api/v1/items?category=Jobs&size=5`: 682 postings total, newest-first (title, source, time America/Toronto, link); dashboard panel present (`data-panel="jobs"`, `async function loadJobs`, `category=Jobs`, `sort=recent`); search box filters by keyword.
- `/feed/jobs.xml` still returns items (RSS channel with job item entries).
- `free -h`: Mem 22Gi total, 2.7Gi free, 10Gi available; Swap 8.0Gi total, 1.6Gi free.

## VERDICT

- BASE: origin/main = 3fa3ba0 (PWA merge); 350-test baseline confirmed.
- CODE SHA: e2b4980 (parent = 3fa3ba0).
- REPORT SHA: this commit (parent = e2b4980).
- VERIFY: `mvn clean verify` green; SpotBugs 0; compose health UP; clustering pass completed; Top Stories news-only (0 job clusters); Jobs section lists postings; /feed/jobs.xml returns items.
- JOBS-SECTION: clustering excludes Jobs; Top Stories news-only; Jobs panel live.
