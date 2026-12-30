# Job Tracker Report (2026-12-29)

- **BASE:** `PASS` — `origin/main` at `cea9961` (392 baseline tests); branch `job-tracker-2026-12-29` created from `origin/main`. Toolchain: Maven 3.9.12, Java 21.0.13.1, Docker 29.1.3.
- **CODE:** `PASS` — commit `7bb21d3` (`src/main/resources/static/index.html`, `src/main/resources/static/ops.css`, `src/main/resources/static/ops.js`, `src/test/java/ca/feedline/JobTrackerSeamTest.java`).
- **REPORT:** `PASS` — `REPORT-JOB-TRACKER-2026-12-29.md` (separate commit, parent `7bb21d3`).
- **VERIFY:** `PASS` — `mvn clean verify` green (397 tests: 392 baseline + 5 new in `JobTrackerSeamTest`, 0 failures/errors/skipped; SpotBugs 0); live `docker compose up -d --build` UP on `http://localhost:8080/actuator/health` and Tailscale `http://100.113.126.45:8080/actuator/health`; CDP 390px mark Applied + reload persistence + no horizontal overflow (`scrollWidth=390 <= innerWidth=390`).

## Summary of Implementation

- **Stable item identity (`jobItemKey`)**: Uses `guid` scoped by `sourceId` (`guid:<sourceId>:<guid>`) when present, falling back to `link:<link>`, then `id:<id>`.
- **Persistence (`localStorage` key `fl_job_tracker`)**: Stores `{ key, state, title, source, link, summary, publishedAt, markedAt }` per tracked posting; toggling the active state clears the entry. `Show skipped` preference is persisted under `fl_jobs_show_skipped`.
- **Per-posting controls & badges**: Added a `Track` column in `#jobs-body` with `Saved`, `Applied`, and `Skip` toggle buttons (`aria-pressed`, `.active`), plus inline state badges (`Saved`, `Applied`, `Skipped`).
- **Filter chips & expired-posting retention**: `#jobs-chips` adds `Saved (N)` and `Applied (N)` views rendered directly from persisted `localStorage` snapshots (with keyword search support and honest empty states), so tracked postings remain visible after expiring from `/api/v1/items`.
- **Skip hiding**: `Skip` hides postings from `All`, `Ottawa`, `Software`, and `Remote` default views; the `#jobs-show-skipped` checkbox (`Show skipped (N)`) reveals them on demand. `Saved` and `Applied` postings remain visible in default views with their badge.

## Verification Details

- **Suite arithmetic**: 392 (origin/main `cea9961`) + 5 (`JobTrackerSeamTest`: DOM/CSS controls, mark/clear/switch + snapshot persistence, Saved/Applied views + counts + expired retention + empty states, Skip hiding + Show skipped toggle, `node --check` on `ops.js`) = **397** total tests passing (`mvn clean verify`).
- **SpotBugs**: 0 bugs, 0 errors.
- **Live stack**: `docker compose up -d --build` — `feedline`, `postgres`, `kafka` running; `/actuator/health` returned `{"status":"UP","groups":["liveness","readiness"]}` on `localhost:8080` and `100.113.126.45:8080`.
- **CDP 390px**: Marked `"receptionist"` (`guid:155:https://www.jobbank.gc.ca/jobsearch/jobSearchRSSfeed?id=3753130`) as `Applied`, verified `Applied (1)` chip count and `localStorage` snapshot, reloaded page, verified `Applied` state persisted and `scrollWidth === 390 === innerWidth` across default and `Applied` views.
- **Host memory (`free -h`)**: `Mem: 22Gi total, 5.7Gi used, 14Gi free, 17Gi available; Swap: 8.0Gi total, 3.5Gi used, 4.5Gi free`.
- **Delivery gate**: Operator click test pending on branch `job-tracker-2026-12-29` (HOLD — no merge without grading).
