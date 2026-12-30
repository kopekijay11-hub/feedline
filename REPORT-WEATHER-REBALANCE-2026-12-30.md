# Weather Strip Rebalance Report (2026-12-30)

- **Branch:** `weather-rebalance-2026-12-30`
- **Base:** `origin/main` (`ae7eea8`)
- **Code commit:** `a5e1dd5` (`ui(weather): rebalance weather strip with predominant current card`)
- **Scope:** Frontend CSS/layout rebalance and hermetic seam test only; data/tabs/National/World grids unchanged.

## Verdict
- BASE: PASS (`origin/main` = `ae7eea8`, 420 baseline tests; Maven 3.9.12, Java 21.0.13.1, Docker 29.1.3)
- CODE: PASS (`src/main/resources/static/ops.css`, `src/test/java/ca/feedline/DashboardUxSeamTest.java`; 420 + 1 = 421 tests)
- REPORT: PASS (`REPORT-WEATHER-REBALANCE-2026-12-30.md` on separate commit, parent = `a5e1dd5`)
- VERIFY: PASS (`mvn clean verify` 421/421 green, SpotBugs 0; `docker compose up -d --build` UP on localhost + Tailscale; CDP desktop + 390px verified with 0 overflow)

## Changes
1. **`src/main/resources/static/ops.css`**
   - Rebalanced `.weather-strip-row` flex proportions: `.weather-current` uses `flex: 2 1 0; min-width: 260px;` and `.weather-days` uses `flex: 3 1 0;` (with `.weather-day` at `flex: 1 1 0; min-width: 84px;`), giving the current/today card ~2x the width of each forecast day card (`Thu`/`Fri`/`Sat`).
   - Structured `.weather-current` as a 2-column CSS grid (`minmax(0, auto) minmax(0, 1fr)`, `column-gap: 16px`, `row-gap: 3px`) so location spans the header row, large temperature (`34px`) and feels-like (`13px`) sit in column 1, and condition (`13px`) + wind/humidity details (`12px`) sit cleanly in column 2 without bunching or increasing strip height.
   - Kept `.weather-day` compact (`padding: 6px 8px`, `gap: 2px`, `.weather-day .weather-condition` `11.5px`).
   - Updated `@media (max-width: 700px)` so `.weather-current` spans `100%` (`min-width: 0`) and `.weather-days` wraps cleanly into a 2-column grid (`grid-template-columns: repeat(2, minmax(0, 1fr))`, `overflow-x: visible`) with zero horizontal overflow at `390px`.
   - Left `.weather-grid` and `.weather-city-card` (National/World grids) unchanged.
2. **`src/test/java/ca/feedline/DashboardUxSeamTest.java`**
   - Added `weatherStripRebalanceProportionsAndMobileWrapCss` to verify desktop flex proportions, grid layout, typography, 2-column mobile wrap, and intact National/World grid selectors.

## Verification

### Maven & SpotBugs
- Command: `mvn clean verify`
- Result: `Tests run: 421, Failures: 0, Errors: 0, Skipped: 0` (420 baseline + 1 new seam test = 421)
- SpotBugs: `BugInstance size is 0`, `Error size is 0`

### Live Stack & Health
- Command: `docker compose up -d --build`
- `http://localhost:8080/actuator/health`: `{"status":"UP","groups":["liveness","readiness"]}`
- `http://100.113.126.45:8080/actuator/health`: `{"status":"UP","groups":["liveness","readiness"]}`

### Headless Chrome CDP Measurements
Measured against live `http://localhost:8080/` (3 live ECCC forecast day cards: Thursday, Friday, Saturday):
- **Desktop `1440x900`:**
  - `docScrollWidth`: `1425` (`pageOverflowPx`: `-15`, no horizontal overflow)
  - `.weather-strip` height: `174.9px` (`.weather-strip-row`: `96.4px`)
  - `.weather-current` width: `556.8px` × `96.4px`
  - Each `.weather-day` width: `258.1px` × `96.4px`
  - Current-to-day width ratio: **`2.16x`**
  - `.weather-days` `scrollWidth === clientWidth` (`790 === 790`)
  - Fonts: `.weather-temp` `34px`, `.weather-feels-like` `13px`, `.weather-condition` `13px`, `.weather-details` `12px`
- **Desktop `1280x800`:**
  - `docScrollWidth`: `1265` (`pageOverflowPx`: `-15`, no horizontal overflow)
  - `.weather-strip` height: `174.9px` (`.weather-strip-row`: `96.4px`)
  - `.weather-current` width: `492.8px` × `96.4px`
  - Each `.weather-day` width: `226.1px` × `96.4px`
  - Current-to-day width ratio: **`2.18x`**
- **Mobile `390x844`:**
  - `docScrollWidth`: `390` (`pageOverflowPx`: `0`, no horizontal overflow)
  - `.weather-current`: `336px` × `96.4px`
  - `.weather-days`: `336px` × `160.1px` (`scrollWidth === clientWidth`: `336 === 336`), 2-column wrap (`165px` per day card)
- **National & World tabs (`1440x900`):**
  - National: `8` `.weather-city-card` items, `pageOverflowPx`: `-15`
  - World: `6` `.weather-city-card` items, `pageOverflowPx`: `-15`

### Host Memory (`free -h`)
```text
               total        used        free      shared  buff/cache   available
Mem:            22Gi       9.6Gi       6.6Gi       2.0Gi       9.0Gi        13Gi
Swap:          8.0Gi       2.5Gi       5.5Gi
```

### Delivery Gate
- Branch `weather-rebalance-2026-12-30` pushed to `origin`; held for operator photo retest and grading (no merge).
