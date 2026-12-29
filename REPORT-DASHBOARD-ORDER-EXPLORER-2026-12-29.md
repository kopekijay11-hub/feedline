# REPORT-DASHBOARD-ORDER-EXPLORER-2026-12-29.md

## Scope / constraints

- Frontend only; no backend/API/auth changes; all functionality preserved.
- Branch `dashboard-order-explorer-2026-12-29` from `origin/main` (at `bee8165`, the dashboard-top-cleanup merge, 376-test baseline). Fast-forward only; no merge. No tmux. No cleanup deletions/discards/untracked removal. No `.env` read and no credentials printed.
- Environment: Neon / tower machine (EliteDesk), `/home/kopek/feedline`, containerized stack (`feedline-feedline-1`, `feedline-postgres-1`, `feedline-kafka-1`).

## Base gate

- `git fetch origin`: `bee8165` ("report: dashboard top cleanup verdict (2026-12-29)") IS an ancestor of `origin/main` — 376-test baseline confirmed.
- Toolchain gate: `mvn -v` (Apache Maven 3.9.12, Java 21) + `docker info` (Docker 29.1.3, server running) — both green.

## Step 0 — source verification (no mismatch)

Current section order in `src/main/resources/static/index.html` (reader view,
`#view-reader`):
1. `clusters` — Top stories — same story, many sources
2. `items` — Explorer — Point-in-Time Items
3. `jobs` — Job openings
4. `sports` — Latest sports
5. `officials` — Latest official releases
6. `importance` — Story clustering — importance score
7. `published` — Most published — ranked by articles
8. `subscribe` — RSS feeds

Explorer markup: `<select id="filter-sources" name="sources" multiple size="8" class="source-picker">` (index.html:96), populated by `renderSourcePicker()`/`syncPicker()` in ops.js (category optgroups, source options, selected-state sync, change handler that reloads items). Category chips in `#category-chips` (ops.js `renderChips()`).

Explorer root cause (whited-out SOURCES box from operator screenshot):
`ops.css:195-198` `.source-picker` set only `width: 100%; min-height: 160px;` — no `background`, `border`, or `color`. The `<select multiple>` therefore used the browser UA default form control: solid WHITE background with dark text, on the dark-themed panel (`--bg-panel: #121b24`) — rendering as a blank white rectangle. The source chips (`.chip`: `#f3f6fa`/`#1f2937`) were also off-theme.

## Build (exact scope)

1. Section order (`index.html`): Top Stories first, Sports directly under Top Stories, Job Openings (Jobs) directly under Sports, then existing middle sections (importance, Most published), Explorer moved down toward the bottom directly above Official Releases; Subscribe unchanged at the bottom. Nothing else reorders.

   Final reader-view order (`data-panel` sequence):
   `clusters` (Top Stories) → `sports` (Sports) → `jobs` (Jobs) → `importance` → `published` → `items` (Explorer) → `officials` (Official Releases) → `subscribe` (Subscribe).

2. Explorer fix + restyle (`ops.css`):
   - `.source-picker`: added `border: 1px solid var(--line-strong); border-radius: 9px; background: #0d1620; color: var(--text);` — replaces the UA white box with a dark-themed list matching inputs.
   - `.source-picker option`: `background: #0d1620; color: var(--text); padding: 6px 8px;`.
   - `.source-picker option:checked`: `background: var(--accent); color: #071018; font-weight: 600;` — selected state clear.
   - `.chip`: `border: 1px solid var(--line-strong); background: #162231; color: var(--text);`. `.chip.active`: `background: var(--accent); color: #071018; border-color: var(--accent);` — dark theme, selected state clear.
   - Phone width: `width: 100%` (full-width), `.grid` `minmax(0, 1fr)` constraint already in place — no overflow.
   - Explorer search/filter (q, fetchedFrom/fetchedTo, size, category chips, source picker, Top stories toggle, pager) preserved exactly — no JS changes.

3. Preserved: slim top bar + global search, one-line health strip, sortable headers, league chips, keyword searches, Ops controls at bottom. No backend/API/auth changes.

## Tests — seam tests

- Updated `DashboardUxSeamTest.topBarComesFirstReaderPanelsStayInOrderOpsControlsComeLast` order assertion to the new order (Top Stories < Sports < Jobs < importance < published < Explorer < Official Releases < Subscribe; Ops controls last).
- Updated `OpsDashboardSeamTest`: `mostPublishedPanelAndImportanceAssetsPresent`, `jobsPanelIsBeforeExplorerBeforeOfficials`, `sportsPanelIsBetweenTopStoriesAndJobs` assertions match the new order.
- Added `DashboardUxSeamTest.explorerSourcesBoxIsThemedNotWhiteBox`: `.source-picker` block has explicit background/color/border (no white/UA-default regression), non-white background, themed text, `.source-picker option:checked` selected-state rule, `.chip`/`.chip.active` dark theming.
- served-JS syntax guard: `servedJsPassesNodeCheck` (`node --check` on ops.js, status.js, view.js, subscribe.js, officials.js) — green.

Suite arithmetic vs 376: **377 tests** (376 baseline + 1 new Explorer sources themed test), **Failures: 0, Errors: 0, Skipped: 0**. Hermetic seam tests (MOCK web environment, no DB, no network).

## Verify

- `mvn clean verify`: **BUILD SUCCESS** — `Tests run: 377, Failures: 0, Errors: 0, Skipped: 0`; SpotBugs: `BugInstance size is 0`, `Error size is 0` — **0**.
- `docker compose up -d --build`: `feedline-feedline-1` recreated with the new image; postgres/kafka healthy.
- Live (localhost and Tailscale `http://100.113.126.45:8080`):
  - `GET /actuator/health` -> `200 {"status":"UP","groups":["liveness","readiness"]}` (same via Tailscale).
  - Served `/index.html`, `/ops.css`, `/ops.js` reachable with 200.
- CDP proof at phone viewport (390×844 via `Emulation.setDeviceMetricsOverride`, headless Chrome):
  - Reader panel order at 390px: clusters, sports, jobs, importance, published, items, officials, subscribe — Top Stories < Sports < Jobs < Explorer < Official Releases ✓.
  - Explorer sources box: `SELECT multiple`, 60 options (non-empty), `background: rgb(13, 22, 32)` (dark, NOT white), `color: rgb(230, 237, 243)`, `1px solid rgb(53, 80, 107)` border, width `328px` (full-width at phone) ✓.
  - Selected option gets accent background `rgb(89, 179, 255)` ✓.
  - No horizontal overflow: `scrollWidth 390 = clientWidth 390` ✓.
  - Global search: `nba` -> search results view with result rows ✓.
- Operator phone click test: delivery gate (not repeated here).
- `free -h`: `Mem: 22Gi total, 7.9Gi used, 10Gi free, 699Mi shared, 5.3Gi buff/cache, 14Gi available; Swap: 8.0Gi total, 0B used, 8.0Gi free`.

## Commits

- `16249bb` (CODE): dashboard section order + Explorer dark-theme fix — parent `bee8165` (`origin/main`).
- This document (REPORT): separate commit, parent = `16249bb`.

## Verdict

- `BASE`: `bee8165` (`origin/main`) — 376-test baseline, verified against source.
- `CODE`: `16249bb` (`dashboard-order-explorer-2026-12-29`) — reordered reader sections (Top Stories → Sports → Jobs → importance → published → Explorer → Official Releases → Subscribe), Explorer SOURCES box dark-themed (no white-box regression), selected state clear, phone full-width no overflow, Explorer search/filter preserved, seam tests updated (+1), all functionality preserved.
- `REPORT`: this document, separate commit, parent = code commit.
- `VERIFY`: `mvn clean verify` BUILD SUCCESS (377 tests, 0 failures, 0 errors, 0 skipped; 376 + 1); SpotBugs 0; docker rebuilt; health UP on localhost and Tailscale 100.113.126.45; CDP phone-viewport (390×844) proof: order correct, Explorer sources visible and themed, no horizontal overflow, search works.
- HOLD — no merge without grading.
