# Officials Card Latest-Item Selection Fix (2026-12-29)

## Verdict

- **BASE:** `origin/main` @ `9c196eb` (385 tests); branch `officials-latest-fix-2026-12-29` created fast-forward from `origin/main`
- **CODE:** `284fa9b` (`fix(officials): select newest item by published_at via sort=published`)
- **REPORT:** `HEAD` (this commit, parent = `284fa9b`)
- **VERIFY:** `mvn clean verify` **389/389 PASS** (385 baseline + 3 `ItemsPublishedSortSeamTest` + 1 `OfficialsJsSeamTest`), SpotBugs **0** bugs/errors; live stack `UP` on `localhost:8080` and Tailscale `100.113.126.45:8080`; BoC card displays `2026-12-09` rate item (`20d ago`, no `OVERDUE`); CDP `390px` viewport `scrollWidth=390` (`overflow=false`)

## Step 0 — Source Verification

1. **`officials.js` item query (`src/main/resources/static/officials.js`):**
   - Previously queried `/api/v1/items?sources=<id>&size=1&sort=recent` for each of the 7 official sources in `SOURCES`.
2. **Items API sort semantics (`src/main/java/ca/feedline/service/ItemQueryService.java`):**
   - `sort=recent` (and default `sort=null`) orders by `ORDER BY i.fetched_at DESC, i.id DESC LIMIT :limit`.
   - `sort=top` orders by `ORDER BY COALESCE(cs.cnt, 1) DESC, i.fetched_at DESC, i.id DESC LIMIT :limit`.
   - When multiple items from a feed are ingested in the same poll (`fetched_at = 2026-12-21`), `sort=recent` breaks ties by `id DESC`, selecting whichever item was inserted last rather than the newest `published_at`.
3. **`OVERDUE` computation (`src/main/resources/static/officials.js`):**
   - `when = item.publishedAt || item.fetchedAt`
   - `age = ageDays(when)`
   - Marks `data-state="warn"` and appends `OVERDUE` when `age != null && entry && age > entry.intervalDays` (from `/release-calendar.json`).

## Fix Summary

- **Additive API sort (`ItemQueryService`, `ItemsController`):**
  - Added `sort=published` (`SortMode.PUBLISHED`) ordering by `ORDER BY i.published_at DESC NULLS LAST, i.fetched_at DESC, i.id DESC LIMIT :limit`.
  - **Null `published_at` rule:** items with non-null `published_at` rank ahead of undated items (`NULLS LAST`); when all items for a source have `published_at = null`, ordering falls back to `fetched_at DESC, id DESC`.
  - Keyset cursor pagination for `sort=published` encodes `pub|<publishedAt or empty>|<fetchedAt>|<id>`, and rejects cross-mode cursors with `400 problem+json`.
  - `sort=recent` (default) and `sort=top` remain unchanged (no breaking change).
- **Frontend (`officials.js`, `index.html`, `OpsDashboardSeamTest.java`):**
  - Updated `officials.js` to query `/api/v1/items?sources=<id>&size=1&sort=published` for all 7 official sources, so both the displayed item and the `OVERDUE` badge are computed from the newest item by `published_at`.
  - Updated the Officials panel summary label in `index.html` to `sort=published`, and narrowed the legacy "Most published" clusters-panel absence check in `OpsDashboardSeamTest` to `clusters?sinceHours=48&sort=published`.

## Hermetic Tests Added (+4 = 389 total)

- `src/test/java/ca/feedline/ItemsPublishedSortSeamTest.java` (3 tests, Testcontainers Postgres + MockMvc):
  - `sortPublished_sameFetchedAt_picksMaxPublishedAndNullsLast` (verifies `sort=recent` vs `sort=published` and `NULLS LAST`)
  - `sortPublished_cursorPagination_walksAllPagesWithoutSkipOrDuplicate`
  - `sortPublished_allNullPublishedAt_fallsBackToFetchedAtDesc`
- `src/test/java/ca/feedline/OfficialsJsSeamTest.java` (1 test, Node.js DOM/fetch stub):
  - `officialsJsQueriesPublishedSortForAll7AndComputesOverdueFromSelectedItem` (verifies all 7 officials query `sort=published&size=1`, BoC 20d item is not `OVERDUE`, `OVERDUE` boundary around `intervalDays`, and `null` `publishedAt` fallback to `fetchedAt`)

## Verification Evidence

- **Maven:** `mvn clean verify` -> `Tests run: 389, Failures: 0, Errors: 0, Skipped: 0`; SpotBugs `BugInstance size is 0`, `Error size is 0`.
- **Live Stack (`docker compose up -d --build`):**
  - `http://localhost:8080/actuator/health` -> `{"status":"UP","groups":["liveness","readiness"]}`
  - `http://100.113.126.45:8080/actuator/health` -> `{"status":"UP","groups":["liveness","readiness"]}`
  - All 7 officials checked via `/api/v1/items?sources=<id>&size=1&sort=published`:
    - `Bank of Canada Press Releases` (`id=8`): `publishedAt=2026-12-09T09:47:11Z` — *Bank of Canada raises the policy rate by 25 basis points to 2¾%* (previously `sort=recent` returned `2026-07-27T10:00:38Z`).
    - `SNB News` (`id=44`): `publishedAt=2026-12-28T09:00:00Z` — *2026-12-28 - Data portal - Important monetary policy data, 28 December 2026* (previously `sort=recent` returned `2026-12-27T23:00:00Z`).
    - Fed (`id=7`), ECB (`id=41`), BoE (`id=42`), BoJ (`id=43`), RBA (`id=47`): all match their newest `published_at` item.
- **CDP 390px Viewport (`google-chrome --headless=new` at `390x844`):**
  - `innerWidth=390`, `scrollWidth=390`, `overflow=false`
  - `officialsState="Live"`, 7 cards rendered; BoC card shows *Bank of Canada raises the policy rate by 25 basis points to 2¾%*, `20d ago`, `badge=null`, `data-state=null` (no `OVERDUE`).
- **Host Memory (`free -h`):** `22Gi` total, `6.1Gi` used, `7.5Gi` free, `16Gi` available (`Swap: 8.0Gi` total, `3.3Gi` used, `4.7Gi` free).
