# Weather Feels-Like Temperature Verification Report (2026-12-30)

- **BASE:** PASS — `origin/main` contains `049175d` (`413` tests); branch `weather-feels-like-2026-12-30` created from `origin/main`; Maven 3.9.12, Java 21.0.13.1, Docker 29.1.3.
- **CODE:** PASS — Commit `bacc0cd` adds `feelsLikeC` and `feelsLikeType` (`"Wind Chill"` / `"Humidex"`) to `WeatherService.WeatherCurrent`, parses ECCC `<b>Wind Chill:</b>` and `<b>Humidex:</b>` directly when present, computes MET Norway Wind Chill ($T \le 10^\circ\text{C}$, $V > 4.8\text{ km/h}$) and Humidex ($T \ge 20^\circ\text{C}$, $H \ge 25$, $H > T$) using Environment Canada's standard formulas when inputs are available, omits both (`null`) in mild or missing-input conditions without fabrication, and renders `Feels like <temp>°C (<type>)` under `.weather-temp` in `.weather-current` across Local, National detail, and World detail (`+134/-3` across 5 files).
- **REPORT:** PASS — `REPORT-WEATHER-FEELS-LIKE-2026-12-30.md` committed separately on `weather-feels-like-2026-12-30` with parent `bacc0cd`.
- **VERIFY:** PASS — `mvn clean verify` green (`415` tests, `0` failures, `0` errors, `0` skipped; SpotBugs `0` bugs, `0` errors); live `docker compose up -d --build` UP on localhost (`127.0.0.1:8080`) and Tailscale (`100.113.126.45:8080`); Ottawa feels-like (`-7.0°C`, `Wind Chill`) cross-checked against live ECCC Ottawa feed (`Temperature: -1.1°C`, `Wind Chill: -7`); CDP phone (`390x844`) verified `0` horizontal overflow across Local, National, and World tabs.

## 1. Source Verification (Step 0)

- **ECCC Atom Feeds (`weather.gc.ca/rss/weather/*.xml`):** Current Conditions `<summary>` includes `<b>Wind Chill:</b> -10<br/>` in cold conditions (e.g. `ottawa-atom-fixture.xml`) and `<b>Humidex:</b> <val><br/>` in warm conditions, and omits both in mild conditions.
- **MET Norway Locationforecast 2.0 (`compact`):** `properties.timeseries[0].data.instant.details` provides `air_temperature` (°C), `wind_speed` (m/s), and `relative_humidity` (%), with no explicit apparent-temperature field.

## 2. Changes Made (`bacc0cd`)

- **Backend (`src/main/java/ca/feedline/service/WeatherService.java`):**
  - Extended `WeatherCurrent` with nullable `Double feelsLikeC` and `String feelsLikeType` (preserving the 5-arg convenience constructor).
  - Added `WIND_CHILL` and `HUMIDEX` regex extraction in `parseEcccFeelsLike(...)` for ECCC feeds; returns `null` when absent.
  - Added `computeFeelsLike(...)` for MET Norway using Environment Canada's standard Wind Chill formula ($13.12 + 0.6215T - 11.37V^{0.16} + 0.3965TV^{0.16}$ for $T \le 10^\circ\text{C}$, $V > 4.8\text{ km/h}$) and ECCC Humidex formula ($T + 0.5555(e - 10.0)$ from Magnus dew point for $T \ge 20^\circ\text{C}$, $H \ge 25$, $H > T$); returns `null` in mild conditions or when inputs are missing.
- **Frontend (`src/main/resources/static/ops.js`, `src/main/resources/static/ops.css`):**
  - Updated `renderForecastDetailHtml` (shared by Local, National detail, and World detail) to render `<div class="weather-feels-like">Feels like <temp>°C (<type>)</div>` under `.weather-temp` only when `current.feelsLikeC != null`.
  - Styled `.weather-feels-like` and `.weather-feels-like-type` cleanly inside `.weather-current`.
- **Tests (`WeatherServiceTest.java`, `WeatherControllerTest.java`):**
  - Updated `recordedEcciFeedParsesIntoCurrentConditionsTodayAndNextDays` (ECCC cold `-10.0`, `"Wind Chill"`) and `worldMetNorwayFixtureParsesIntoCurrentAndDays` (MET Norway cold `-2.0`, `"Wind Chill"`).
  - Added `ecccWarmHumidexAndMildOmitWhenAbsent` (`+1`) and `metNorwayWarmHumidexAndMildOmitWhenAbsent` (`+1`) covering warm Humidex (`34.0` / `41.0`) and mild omit-when-absent (`null`).
  - Updated `WeatherControllerTest#weatherEndpointReturnsCachedPayloadWithTorontoTimestamp` to assert `$.current.feelsLikeC` and `$.current.feelsLikeType`.

## 3. Test Suite & Arithmetic

- **Baseline (`049175d`):** `413` tests
- **Added (`+2`):** `WeatherServiceTest#ecccWarmHumidexAndMildOmitWhenAbsent`, `WeatherServiceTest#metNorwayWarmHumidexAndMildOmitWhenAbsent`
- **Current (`mvn clean verify`):** `415` tests run, `0` failures, `0` errors, `0` skipped (`413 + 2 = 415`).
- **SpotBugs:** `BugInstance size is 0`, `Error size is 0`.

## 4. Live & CDP Verification

- **Health:**
  - `http://127.0.0.1:8080/actuator/health`: `{"status":"UP","groups":["liveness","readiness"]}`
  - `http://100.113.126.45:8080/actuator/health`: `{"status":"UP","groups":["liveness","readiness"]}`
- **Live Ottawa Cross-Check vs ECCC:**
  - `/api/v1/weather`: `temperatureC: -1.1`, `feelsLikeC: -7.0`, `feelsLikeType: "Wind Chill"`
  - Live ECCC feed (`45.4_-75.7_e.xml`): `Temperature: -1.1°C`, `Wind Chill: -7` (exact match)
  - `/api/v1/weather?area=newyork`: `temperatureC: 5.6`, `feelsLikeC: 2.0`, `feelsLikeType: "Wind Chill"`
- **CDP Phone (`390x844`):**
  - Local: `scrollWidth: 390`, `clientWidth: 390`, `overflow: false`, `"OTTAWA -1.1°C Feels like -7°C (Wind Chill) ..."`
  - National (Toronto at `4.7°C` mild): `scrollWidth: 390`, `clientWidth: 390`, `overflow: false`, `"TORONTO, ON 4.7°C Mostly Cloudy ..."` (omitted honestly)
  - World (New York): `scrollWidth: 390`, `clientWidth: 390`, `overflow: false`, `"NEW YORK, US 5.6°C Feels like 2°C (Wind Chill) ..."`
- **Host Memory (`free -h`):**
  ```text
                 total        used        free      shared  buff/cache   available
  Mem:            22Gi        11Gi       5.7Gi       2.4Gi       8.5Gi        11Gi
  Swap:          8.0Gi       2.5Gi       5.5Gi
  ```
- **Hold:** Branch `weather-feels-like-2026-12-30` pushed to `origin`; held without merging pending grading.
