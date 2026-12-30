# Report: Saved Searches + New-Since-Last-Visit (2026-12-29)

- **Branch:** `saved-searches-2026-12-29` (from `origin/main` `627dc75`)
- **Code Commit:** `41e51ba`

## Verdicts

- **BASE:** PASS — `origin/main` contains `627dc75` (`remove-most-published-2026-12-29` merge, 379-test baseline, 0 removed); Maven 3.9.12 / Java 21.0.13.1 / Docker 29.1.3 verified.
- **CODE:** PASS — Frontend + browser `localStorage` only (`fl_saved_searches`); no backend/API/auth changes. Added `"Save this search"` button in global search results, saved pin chips under the top bar with confirm-free undo removal, `fetchedFrom` + `seenIds` (capped at 200 per pin) new-since-last-visit badge counts, `NEW` item highlighting on pin open followed by mark-seen, and honest `"couldn't check"` / `"offline"` states.
- **REPORT:** PASS — `REPORT-SAVED-SEARCHES-2026-12-29.md` committed separately with parent `41e51ba`.
- **VERIFY:** PASS — `mvn clean verify` green (384/384 tests, 0 failures/errors/skipped, SpotBugs 0 bugs/0 errors); live `docker compose up -d --build` healthy on `localhost` and Tailscale (`100.113.126.45`); 390px CDP check verified saving `"Senators"`, baseline `0` badge, live new-count badge (`100`), `NEW` highlighting on open, mark-seen reset to `0`, preserved section order, and zero horizontal overflow. **Operator click test is the delivery gate.**

## Step 0 Verification

- **Global search & Items API (`src/main/java/ca/feedline/web/ItemsController.java`, `src/main/java/ca/feedline/service/ItemQueryService.java`, `src/main/resources/static/ops.js`):**
  - `GET /api/v1/items` supports `q` (full-text search over title + summary), `category` (additive source-category filter), `from`/`to` (`published_at`, excluding null `published_at`), `fetchedFrom`/`fetchedTo` (`Instant`, `fetched_at >= :fetchedFrom`), `cursor`, `size` (max 100), `sort` (`recent` or `top`), and `source`/`sources`.
  - Global search (`runGlobalSearch(query)`) queries `/api/v1/items?q=<query>&size=100` and renders results in `#search-results`. No backend changes were needed because `q` + `fetchedFrom` + `size=100` + item `id`/`fetchedAt` provide exact new-since-last-visit tracking.
- **`localStorage` & PWA offline patterns (`src/main/resources/static/ops.js`, `src/main/resources/static/sw.js`):**
  - Existing preferences use `readLocal(key, fallback)` / `writeLocal(key, value)` (`fl_muted`, `fl_density`, `fl_streams`). Saved searches follow the same pattern under `fl_saved_searches`.
  - `sw.js` returns `503` + `X-Offline: true` when offline; `fetchJson()` throws `{ offline: true, ... }` and sets `state.offline = true`.
- **Top bar layout:**
  - `<header class="topbar" id="topbar">` is a slim single-row bar (`flex-wrap: nowrap` at `<=700px`), followed by `#status-strip` and `#view-reader`. `#saved-searches-bar` sits directly under `</header>` and above `#status-strip`, keeping `topbar < statusStrip < reader` intact.

## Build Changes

- `src/main/resources/static/index.html`:
  - Added `#saved-searches-bar` (`#saved-searches-chips`, `#saved-searches-undo`) directly under `</header>`.
  - Added `#save-search-btn` (`"Save this search"`) in `#search-results` `.filter-actions`.
- `src/main/resources/static/ops.css`:
  - Added `.saved-searches-bar`, `.saved-searches-chips`, `.saved-pin`, `.saved-pin-btn`, `.saved-pin-label`, `.saved-pin-badge` (`new`/`zero`/`checking`/`error`/`offline`), `.saved-pin-remove`, `.saved-searches-undo`, `.search-result-new`, and `.search-new-badge`.
- `src/main/resources/static/ops.js`:
  - Added `SAVED_SEARCHES_KEY = 'fl_saved_searches'` and `SAVED_SEARCH_MAX_SEEN_IDS = 200` (seen IDs per pin capped at 200).
  - First save baselines `lastSeenAt` (max `fetchedAt`/`publishedAt` of current results or now) and `seenIds` from current search results, setting badge to `0` (no fake flood).
  - Remove pin via `×` uses **confirm-free undo** (removes immediately from `localStorage` and shows a 6-second inline `"Undo"` pill).
  - `checkSavedSearch(pin)` queries `/api/v1/items?q=<query>&size=100&fetchedFrom=<lastSeenAt>`, counts unseen items, and sets badge to count (`new`), `0` (`zero`), `offline` (`offline`), or `couldn't check` (`error`, never `0` as fact).
  - Opening a pin highlights unseen items with `search-result-new` + `NEW` badge, then marks items seen and resets the badge to `0`.

## Test Suite & Arithmetic

- **Baseline:** 379 tests (`origin/main` `627dc75`)
- **Removed:** 0
- **Added:** 5 hermetic seam tests in `src/test/java/ca/feedline/SavedSearchesSeamTest.java`:
  - `savedSearchesBarAndSaveButtonPresentUnderTopBar`
  - `saveRemoveUndoAndSeenIdsCapInLocalStorage`
  - `badgeCountLogicHandlesNewSeenNoneErrorAndOffline`
  - `openingPinHighlightsNewItemsAndMarksSeen`
  - `servedOpsJsPassesNodeSyntaxCheck`
- **Final Count:** 384 tests run, 0 failures, 0 errors, 0 skipped.

## Verification Output

- `mvn clean verify`: `Tests run: 384, Failures: 0, Errors: 0, Skipped: 0`; SpotBugs `BugInstance size is 0`, `Error size is 0`.
- Live stack (`docker compose up -d --build`):
  - `http://localhost:8080/actuator/health` -> `{"status":"UP","groups":["liveness","readiness"]}`
  - `http://100.113.126.45:8080/actuator/health` -> `{"status":"UP","groups":["liveness","readiness"]}`
- Headless Chrome CDP at 390x844 (`http://localhost:8080/`):
  - Initial panels: `["clusters", "sports", "jobs", "importance", "items", "officials", "subscribe"]`, `#ops-controls` after reader (`opsAfterReader: true`), `scrollWidth: 390`, `innerWidth: 390`.
  - Searched `"Senators"` (`198 results for “Senators”`), clicked `"Save this search"` -> chip rendered `"Senators"` with badge `"0"` (`zero`), button changed to `"Saved"`, `scrollWidth: 390`.
  - Backdated `lastSeenAt` + cleared `seenIds` in `localStorage` and reloaded -> badge updated to `"100"` (`new`), `scrollWidth: 390`.
  - Clicked `"Senators"` pin -> search results opened with `100` `NEW` badges, pin badge reset to `"0"` (`zero`), `scrollWidth: 390`, console errors `0`, exceptions `0`.
- Host memory (`free -h`): `Mem: 22Gi total, 8.8Gi used, 6.8Gi free, 8.4Gi buff/cache, 13Gi available; Swap: 8.0Gi total, 0B used, 8.0Gi free`.
