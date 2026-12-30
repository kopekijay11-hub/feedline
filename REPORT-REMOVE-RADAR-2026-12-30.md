# Remove Weather Radar Verification Report (2026-12-30)

- **BASE:** PASS — `origin/main` is `eb10838` (415 tests); branch `remove-radar-2026-12-30` created from `origin/main`; Maven 3.9.12, Java 21.0.13.1, Docker 29.1.3.
- **CODE:** PASS — Commit `8362a0a` removes radar UI card/CSS/fetches, `/api/v1/weather/radar` + `/api/v1/weather/radar/image` endpoints, `WeatherService` radar cache/fetch/DTOs, `FeedFetcher.fetchBytes`/`BinaryFetchResult`, and radar tests/fixture (`+48/-495` across 10 files). Local/National/World tabs, alerts, forecasts, and sticky top bar unchanged.
- **REPORT:** PASS — `REPORT-REMOVE-RADAR-2026-12-30.md` committed separately on `remove-radar-2026-12-30` with parent `8362a0a`.
- **VERIFY:** PASS — `mvn clean verify` green (`412` tests, `0` failures, `0` errors, `0` skipped; SpotBugs `0` bugs, `0` errors); live `docker compose up -d --build` UP on localhost and Tailscale (`100.113.126.45:8080`), radar endpoints return `404`, CDP 390px shows all 3 weather tabs rendering with `0` radar cards/text/requests and `0` horizontal overflow.

## 1. Changes Made (`8362a0a`)

- **UI (`src/main/resources/static/index.html`, `ops.css`, `ops.js`):**
  - Updated weather panel help text in `index.html` to remove "and radar".
  - Removed `.weather-radar-card`, `.weather-radar-head`, `.weather-radar-ts`, and `.weather-radar-img` from `ops.css`.
  - Removed `renderRadarHtml`, `radar` parameters in `renderForecastDetailHtml`/`renderWeather`/`renderWeatherTier`, `radarScope` attribution suffix, and `/api/v1/weather/radar` fetches in `ops.js`.
- **Backend (`WeatherController.java`, `WeatherService.java`, `FeedFetcher.java`):**
  - Removed `GET /api/v1/weather/radar` and `GET /api/v1/weather/radar/image` from `WeatherController.java`.
  - Removed `RADAR_*` constants, `radarCaches`, `radarStation` from `WeatherArea`/`AreaSummary`, `radarScope` from `TierWeatherResponse`, `hasRadar`, `radar`, `radarImage`, `refreshRadarStation`, `ensureRadar`, `toRadarResponse`, `findLatestRadarFile`, `RadarCache`, `RadarFile`, `RadarResponse`, and `RadarImage` from `WeatherService.java`.
  - Removed `BinaryFetchResult` and `fetchBytes` from `FeedFetcher.java`.
- **Tests & Fixtures:**
  - Deleted `src/test/resources/weather/eccc-radar-index-fixture.html`.
  - Removed radar tests in `WeatherServiceTest.java` and `WeatherControllerTest.java`; updated `DashboardUxSeamTest.java` to assert absence of radar seams.

## 2. Grep Proof (No Dangling Radar References)

Command:
```bash
grep -rniE "radar|fetchBytes|BinaryFetchResult|CAPPI|CASFT" --exclude-dir=.git --exclude-dir=target --exclude='.env*' --exclude='*.md' .
```
Output (only negative assertions in `DashboardUxSeamTest.java`):
```text
./src/test/java/ca/feedline/DashboardUxSeamTest.java:104:    void weatherPanelHasLocalNationalWorldTabsAndLocalStorageWithoutRadar() throws Exception {
./src/test/java/ca/feedline/DashboardUxSeamTest.java:109:        assertThat(html).doesNotContain("radar");
./src/test/java/ca/feedline/DashboardUxSeamTest.java:115:        assertThat(js).doesNotContain("/api/v1/weather/radar");
./src/test/java/ca/feedline/DashboardUxSeamTest.java:116:        assertThat(js).doesNotContain("weather-radar");
./src/test/java/ca/feedline/DashboardUxSeamTest.java:121:        assertThat(css).doesNotContain(".weather-radar");
```

## 3. Test Suite & Arithmetic

- **Baseline (`eb10838`):** `415` tests
- **Removed radar tests (`-3`):**
  1. `WeatherServiceTest#radarParsesLatestFrameTimestampInTorontoAndUnavailableHonestly`
  2. `WeatherControllerTest#radarEndpointReturnsMetadataAndRejectsWorldOrUnknownWith400`
  3. `WeatherControllerTest#radarImageEndpointServesGifAnd503WhenUnavailable`
- **Current (`mvn clean verify`):** `412` tests run, `0` failures, `0` errors, `0` skipped (`415 - 3 = 412`).
- **SpotBugs:** `BugInstance size is 0`, `Error size is 0`.

## 4. Live & CDP 390px Verification

- **Docker Compose:** `docker compose up -d --build` succeeded (`feedline`, `kafka`, `postgres` running).
- **Health:**
  - `http://localhost:8080/actuator/health` -> `{"status":"UP","groups":["liveness","readiness"]}`
  - `http://100.113.126.45:8080/actuator/health` -> `{"status":"UP","groups":["liveness","readiness"]}`
- **Radar endpoints:**
  - `GET /api/v1/weather/radar?area=ottawa` -> `HTTP 404`
  - `GET /api/v1/weather/radar/image?area=ottawa` -> `HTTP 404`
- **CDP 390x844 mobile viewport (`http://localhost:8080/`):**
  - `local`: `scrollWidth=390` (`overflow=false`), `radarCards=0`, `hasRadarText=false`, `hasWeatherContent=true`, `areaButtons=4`
  - `national`: `scrollWidth=390` (`overflow=false`), `radarCards=0`, `hasRadarText=false`, `hasWeatherContent=true`, `cityCards=8`
  - `world`: `scrollWidth=390` (`overflow=false`), `radarCards=0`, `hasRadarText=false`, `hasWeatherContent=true`, `cityCards=6`
  - Network requests matching `radar`: `[]`
- **Memory (`free -h`):**
  - `Mem: 22Gi total, 10Gi used, 6.9Gi free, 2.2Gi shared, 8.0Gi buff/cache, 12Gi available`
  - `Swap: 8.0Gi total, 2.5Gi used, 5.5Gi free`
