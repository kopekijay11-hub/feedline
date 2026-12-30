# Ottawa Weather Panel Report (2026-12-30)

## Verdicts
- BASE: PASS (`origin/main` at `c9c6647`, 398 tests; branch `ottawa-weather-2026-12-30`)
- CODE: PASS (commit `6cffd6e`, `mvn clean verify` 406/406 green, SpotBugs 0)
- REPORT: PASS (`REPORT-OTTAWA-WEATHER-2026-12-30.md`, parent `6cffd6e`)
- VERIFY: PASS (live `docker compose`, localhost + Tailscale `/actuator/health` UP, `/api/v1/weather` cross-checked vs live ECCC feed, CDP 390px 0px overflow)

## Step 0: Ottawa Sources Decision & Weather Source Survey

### Ottawa Sources Decision
- **Decision: KEEP** Ottawa local news sources (`CTV Ottawa`, `Ottawa Sun`, `City of Ottawa`, `Ottawa Police`, `OC Transpo`) polling, clustering, and `/feed/ottawa.xml`.
- Only the dashboard panel (`data-panel="ottawa"`) was replaced with `data-panel="weather"`.

### Weather Source Survey (No-Key, No-Scraping)
1. **Environment and Climate Change Canada (ECCC) — Ottawa Public Atom Feed** (Selected)
   - URL: `https://weather.gc.ca/rss/weather/45.4_-75.7_e.xml`
   - `robots.txt` (`https://weather.gc.ca/robots.txt`): HTTP `200 OK`; disallows `/cgi-bin/`, `/scripts/`, `/build/`, `/template/`, `/search/`, `/html/kiosk/`. `/rss/weather/` is permitted.
   - Behaviour with `Feedline/0.1` User-Agent: HTTP `200 OK`, `Content-Type: text/xml; charset=utf-8`, `Cache-Control: max-age=60,must-revalidate`, supports `ETag` and `Last-Modified` conditional GET, no API key required.
   - Data fields: Current conditions (temperature °C, condition, observed-at timestamp/station, wind, humidity), Today + multi-day forecast (high/low °C, condition, POP %), and official `Warnings and Watches`.
2. **Open-Meteo Forecast API** (Evaluated, Not Selected)
   - URL: `https://api.open-meteo.com/v1/forecast?latitude=45.4215&longitude=-75.6972&...&timezone=America%2FToronto`
   - Behaviour: HTTP `200 OK`, JSON, no API key, `X-RateLimit-Limit: 600.0`.
   - Data fields: Current temperature, WMO weather code, wind speed, relative humidity, daily high/low, precipitation probability.
   - Reason not selected: Does not include official ECCC weather warnings/watches.

## Implementation Summary
- **Server-side fetch & cache**: [`WeatherService`](src/main/java/ca/feedline/service/WeatherService.java) fetches `feed.weather.source-url` (`https://weather.gc.ca/rss/weather/45.4_-75.7_e.xml`) via the shared polite `FeedFetcher` (honouring `robots.txt` and conditional GET `ETag`/`Last-Modified`) on a `@Scheduled` cadence (`feed.weather.refresh: PT15M`, 15 minutes).
- **Stale/unavailable handling**: On 304 Not Modified, `lastContactedAt` is refreshed. On fetch/parse failure, the last good payload is retained with `lastError` and marked `stale: true` once `feed.weather.stale-after` (`45m`) is exceeded; when no prior payload exists, fields remain null/empty and `stale: true` (never fabricated).
- **API & UI**: [`WeatherController`](src/main/java/ca/feedline/web/WeatherController.java) exposes `GET /api/v1/weather`. [`index.html`](src/main/resources/static/index.html), [`ops.js`](src/main/resources/static/ops.js), and [`ops.css`](src/main/resources/static/ops.css) render `data-panel="weather"` directly after `jobs` and before `importance`, displaying active alerts prominently when present, current conditions, today + 3 next days (4 days total), and `America/Toronto` updated-at timestamps.

## Tests & Suite Arithmetic
- Base suite (`c9c6647`): **398** tests.
- Added hermetic tests (recorded fixture `src/test/resources/weather/ottawa-atom-fixture.xml`, mocked `FeedFetcher` / `WeatherService`, no live network or DB):
  - `WeatherServiceTest`: **+6** tests (recorded ECCC feed parse, active warning prominence, fetch failure retains last good, failure with no last good never fabricates, `stale-after` expiry, 304 Not Modified).
  - `WeatherControllerTest`: **+2** tests (cached payload with `America/Toronto` timestamp, honest stale/absent response).
  - `DashboardUxSeamTest`: updated panel order (`jobs` -> `weather` -> `importance`) and weather panel seam assertions while preserving `/feed/ottawa.xml`.
- Suite total: `398 + 8 = 406` tests (`Tests run: 406, Failures: 0, Errors: 0, Skipped: 0`).
- SpotBugs: `BugInstance size is 0`, `Error size is 0`.

## Live Verification (`2026-12-30T07:29Z` / `2:29 a.m. EST`)
- `docker compose up -d --build`: `feedline`, `postgres`, `kafka` running.
- Health checks:
  - `http://localhost:8080/actuator/health`: `{"status":"UP","groups":["liveness","readiness"]}`
  - `http://100.113.126.45:8080/actuator/health` (Tailscale): `{"status":"UP","groups":["liveness","readiness"]}`
- Cross-check (`/api/v1/weather` vs live ECCC Atom feed `https://weather.gc.ca/rss/weather/45.4_-75.7_e.xml`):
  - **Source (`weather.gc.ca`)**: Feed updated `2026-12-30T07:15:26Z`; Warnings: `No watches or warnings in effect, Ottawa`; Current: `Mostly Cloudy, -3.6°C` (observed 2:00 AM EST); Forecasts: `Wednesday: A mix of sun and cloud. High minus 1.` / `Wednesday night: Clear. Low minus 9.`, `Thursday: Sunny. High minus 2.` (Low minus 9), `Friday: Chance of flurries. High minus 3. POP 40%` (Low minus 7), `Saturday: Sunny. High minus 4.` (Low minus 11).
  - **API (`/api/v1/weather`)**: `stale: false`, `updatedAt: "Wed Dec 30, 2026, 2:29 a.m. EST"`, `current: { condition: "Mostly Cloudy", temperatureC: -3.6, observedAt: "Ottawa Macdonald-Cartier Int'l Airport 2:00 AM EST Wednesday 30 December 2026", wind: "NW 23 km/h gust 37 km/h", humidity: "58 %" }`, `today: { day: "Wednesday", highC: -1, lowC: -9, condition: "A mix of sun and cloud" }`, `nextDays: [Thursday -2/-9 Sunny, Friday -3/-7 Chance of flurries 40%, Saturday -4/-11 Sunny]`, `dayCount: 4`, `alerts: []`.
- CDP 390px viewport check (`http://localhost:8080/`):
  - `innerWidth: 390`, `scrollWidth: 390`, `overflowPx: 0` (no horizontal overflow), `panelWidth: 366`.
- Host memory (`free -h`):
  - `Mem: 22Gi total, 11Gi used, 2.6Gi free, 1.5Gi shared, 10Gi buff/cache, 11Gi available`
  - `Swap: 8.0Gi total, 2.8Gi used, 5.2Gi free`
