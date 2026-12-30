# Weather — Local / National / World + Radar Report (2026-12-30)

## Verdict
- **BASE**: PASS — `origin/main` contains `4840ca2` (406 tests); branch `weather-local-national-world-2026-12-30` created from `origin/main`.
- **CODE**: PASS — commit `13c0480` on `weather-local-national-world-2026-12-30` (415 tests: 406 base + 9 new; SpotBugs 0 bugs).
- **REPORT**: PASS — `REPORT-WEATHER-LOCAL-NATIONAL-WORLD-2026-12-30.md` (parent = `13c0480`).
- **VERIFY**: PASS — `mvn clean verify` green (415/415), `docker compose up -d --build` UP on localhost and Tailscale (`100.113.126.45`), all 3 tabs + radar verified live, CDP 390px `overflow=false`.

---

## Step 0 — Source & Radar Survey Evidence

### 1. Local & National (Canada)
- **Source**: Environment and Climate Change Canada (ECCC) public coordinate Atom feeds (`https://weather.gc.ca/rss/weather/<lat>_<lon>_e.xml`).
- **robots.txt**: `https://weather.gc.ca/robots.txt` returns HTTP 200 and permits `/rss/weather/` (`Disallow` only `/cgi-bin/`, `/scripts/`, `/build/`, `/template/`, `/search/`, `/html/kiosk/`).
- **Terms / Attribution**: Open Government Licence – Canada / ECCC public feed; attributed as `Environment and Climate Change Canada (weather.gc.ca)`. No API key required; supports conditional GET (`ETag` / `Last-Modified`).
- **Verified Local Areas (4)**:
  - `ottawa` (`45.4_-75.7`, default) — HTTP 200 (`Ottawa - Weather - Environment Canada`)
  - `gatineau` (`45.5_-75.7`) — HTTP 200 (`Gatineau - Weather - Environment Canada`)
  - `kingston` (`44.2_-76.5`) — HTTP 200 (`Kingston - Weather - Environment Canada`)
  - `cornwall` (`45.0_-74.7`) — HTTP 200 (`Cornwall - Weather - Environment Canada`)
- **Verified National Cities (8)**:
  - `toronto` (`43.7_-79.4`), `montreal` (`45.5_-73.6`), `vancouver` (`49.3_-123.1`), `calgary` (`51.0_-114.1`), `edmonton` (`53.5_-113.5`), `winnipeg` (`49.9_-97.1`), `halifax` (`44.6_-63.6`), `stjohns` (`47.6_-52.7`) — all HTTP 200.

### 2. World
- **Rejected — Open-Meteo (`api.open-meteo.com`)**: `https://api.open-meteo.com/robots.txt` returns `User-agent: * / Disallow: /`. `FeedFetcher` enforces `robots.txt`, so Open-Meteo is not used.
- **Selected — MET Norway Locationforecast 2.0 (`api.met.no/weatherapi/locationforecast/2.0/compact`)**:
  - **robots.txt**: `https://api.met.no/robots.txt` returns HTTP 200 with `User-agent: * / Disallow:` (empty — explicitly permitted).
  - **Terms / Attribution**: No API key required; requires identifying `User-Agent` with contact URL (`Feedline/0.1 (+https://github.com/kopekijay11-hub/feedline)`), max 4 decimal places on `lat`/`lon`, server-side caching + conditional GET, and CC BY 4.0 attribution (`Weather data from MET Norway (CC BY 4.0)`).
- **Verified World Cities (6)**:
  - `newyork` (`40.7128,-74.0060`), `london` (`51.5074,-0.1278`), `paris` (`48.8566,2.3522`), `tokyo` (`35.6762,139.6503`), `sydney` (`-33.8688,151.2093`), `dubai` (`25.2048,55.2708`) — all HTTP 200.

### 3. Radar
- **Rejected — RainViewer (`api.rainviewer.com`, `tilecache.rainviewer.com`)**: Both `robots.txt` files return `User-agent: * / Disallow: /`.
- **Rejected — ECCC GeoMet WMS (`geo.weather.gc.ca`)**: `robots.txt` returns `Disallow: *GetMap*`.
- **Selected — ECCC MSC Datamart (`https://dd.weather.gc.ca/today/radar/CAPPI/GIF/<STATION>/`)**:
  - **robots.txt**: Returns 404 (treated as `ALLOW_ALL` by `RobotsTxtParser`; ECCC MSC Open Data explicitly publishes Datamart for automated HTTPS retrieval under Open Government Licence – Canada).
  - **Cadence & Timestamps**: 6-minute frames (`YYYYMMDDHHmm_<STATION>_CAPPI_1.5_RAIN.gif` in UTC), formatted in `America/Toronto` (`"radar as of HH:MM"`).
  - **Verified Stations**: `CASFT` (Ottawa/Gatineau/Kingston/Cornwall), `CASKR` (Toronto), `CASBV` (Montreal), `CASAG` (Vancouver), `CASSM` (Calgary), `CASCV` (Edmonton), `CASWL` (Winnipeg), `CASGO` (Halifax), `CASHR` (St. John's).
  - **World Radar Scope**: No `robots.txt`-permitted no-key global radar source exists; the World tab states this scope honestly in the UI (`Radar coverage: ECCC radar covers Local and National (Canadian) areas; world radar is not shown.`).

---

## Implementation Summary
- **Backend**:
  - `FeedFetcher.java`: Added `BinaryFetchResult` and `fetchBytes(String url)` sharing `UrlSafety`, `robots.txt`, and per-host politeness for radar GIFs.
  - `WeatherService.java`: Allowlisted 18 areas across `local` (4), `national` (8), and `world` (6) with per-area cache, ECCC Atom parser, MET Norway Locationforecast 2.0 JSON parser, and ECCC Datamart radar cache (`RADAR_TTL = 5m`, `RADAR_STALE_AFTER = 20m`).
  - `WeatherController.java`: Strict allowlist binding (`unknown area/tier` -> HTTP `400`), `GET /api/v1/weather` (optional `area`, default `ottawa`), `GET /api/v1/weather/tier?tier=...`, `GET /api/v1/weather/radar?area=...`, `GET /api/v1/weather/radar/image?area=...` (503 if unavailable).
- **Frontend**:
  - `index.html`, `ops.js`, `ops.css`: `Local` / `National` / `World` tabs persisted in `localStorage` (`feedline.weather.tab`), local area switcher (`feedline.weather.localArea`), responsive city grids with alert badges and click-to-detail, radar card (`"radar as of HH:MM"` + attribution + honest unavailable), and phone-safe layout.

---

## Verification Results
- **Hermetic Test Suite (`mvn clean verify`)**:
  - `Tests run: 415, Failures: 0, Errors: 0, Skipped: 0` (base `406` + `9` new tests across `WeatherServiceTest`, `WeatherControllerTest`, `DashboardUxSeamTest`).
  - SpotBugs: `BugInstance size is 0`, `Error size is 0`.
- **Live Docker Compose (`docker compose up -d --build`)**:
  - `http://localhost:8080/actuator/health` -> `{"status":"UP","groups":["liveness","readiness"]}`
  - `http://100.113.126.45:8080/actuator/health` -> `{"status":"UP","groups":["liveness","readiness"]}`
  - Allowlist `400` checks: `area=mars` -> 400, `tier=galaxy` -> 400, `radar?area=newyork` -> 400.
  - Radar Ottawa (`CASFT`): `available: true`, `timestampTor: "02:48"`, `image/gif` (16153 bytes).
  - All 3 tiers live (`local` 4/4, `national` 8/8, `world` 6/6, all `stale=false`).
- **CDP 390px Phone-Width Check (Headless Chrome)**:
  - `local`: `scrollWidth=390, innerWidth=390, overflow=false`, `radarTs="radar as of 02:48"`
  - `national`: `scrollWidth=390, innerWidth=390, overflow=false`, `cardsCount=8`, `radarTs="radar as of 02:54"`
  - `world`: `scrollWidth=390, innerWidth=390, overflow=false`, `cardsCount=6`
- **Memory (`free -h`)**:
  - `Mem: 22Gi total, 9.7Gi used, 6.0Gi free, 9.0Gi buff/cache, 13Gi available` | `Swap: 8.0Gi total, 2.5Gi used, 5.5Gi free`.
