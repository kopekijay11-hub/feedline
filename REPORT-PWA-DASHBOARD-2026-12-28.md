# REPORT-PWA-DASHBOARD-2026-12-28

PWA-wrap the Feedline dashboard for operator phone access (approved 2026-12-24, resent 2026-12-28).
Branch: `pwa-dashboard-2026-12-28` (fast-forward from `origin/main`).

## Scope (unchanged)
- Dashboard stays no-login; access via operator's private Tailscale network only.
- No public exposure, no auth changes, no backend API changes.
- No cleanup deletions, no `git checkout` discards, no removal of untracked files.

## Verdict lines

BASE: origin/main contains jobs-lane merge b033896 (345-test baseline). Toolchain gate passed: `mvn -v` (Maven 3.9.12, Java 21) and `docker info` (Docker 29.1.3, compose 2.40.3) both work with docker group active.

CODE SHA: a1ccc1c (commit "pwa: wrap dashboard for operator phone access"), parent = b033896 (origin/main).

REPORT SHA: this commit (parent = a1ccc1c).

VERIFY: `mvn clean verify` green — BUILD SUCCESS. Tests run: 350, Failures: 0, Errors: 0, Skipped: 0 (baseline 345 + 5 added PWA static-asset tests = 350). SpotBugs 0 findings (`failOnError=true`).
Live check (`docker compose up -d --build` on localhost:8080):
- `GET /manifest.json` → Content-Type: application/json (name "Feedline", short_name "Feedline", display standalone, theme_color #0b1117, icons 192/512)
- `GET /sw.js` → Content-Type: text/javascript (service worker registered in index.html)
- `GET /icon-192.png` → Content-Type: image/png
- `GET /icon-512.png` → Content-Type: image/png
- `GET /` (index.html) → Content-Type: text/html; references manifest link, theme-color meta (#0b1117), /sw.js, /ops.css, /ops.js
- `GET /actuator/health` → {"status":"UP",...}
- `GET /feed/jobs.xml` → returns RSS items (Jobs category UI intact)
- `free -h`: Mem total 22Gi

PWA: manifest/sw/icons served with correct content types; entry page references them; API network-first for /api/** (responses never cached as fresh); offline state visibly labelled (state-offline / "Offline — no network", never silently stale).

## Step 0 premise verification (from source, all matched)
- Dashboard static assets: `src/main/resources/static/` — entry page `index.html` + `ops.js` + `ops.css` + `view.js` + `subscribe.js` + `status.js` + `officials.js`.
- Served via Spring Boot default static resource handling (`/static` → welcome page `index.html`).
- No security config touches static resources (`AdminTokenFilter` covers only `/api/v1/admin/`).
- Viewport meta already present: `<meta name="viewport" content="width=device-width, initial-scale=1.0">`.
- No manifest or service worker previously existed.

## Build changes
1. `src/main/resources/static/manifest.json` — name "Feedline", short_name "Feedline", display standalone, theme/background #0b1117 (dashboard bg), icons 192x192 and 512x512 (deterministic, generated from brand colours #0b1117 / #59b3ff; no external assets, no CDN).
2. `src/main/resources/static/sw.js` — caches app shell (HTML/CSS/JS/icons/manifest) on install; network-first for `/api/**`, never caches API responses; on network failure returns 503 + `X-Offline: true` + `{"offline":true}` so the dashboard labels itself offline instead of serving stale data. Offline fallback = cached app shell.
3. `src/main/resources/static/index.html` — added `<meta name="theme-color" content="#0b1117">`, `<link rel="manifest" href="/manifest.json">`, and service worker registration (`navigator.serviceWorker.register('/sw.js')`).
4. `src/main/resources/static/ops.css` — added `.panel-state.state-offline` and `.status-banner.state-offline` styles (warn colour). CSS touched: ops.css only; no layout/panel changes beyond mobile width (existing media queries at 1100px/700px already prevent horizontal scroll and keep tap targets usable).
5. `src/main/resources/static/ops.js` — `fetchJson` detects the SW `x-offline` signal and throws `{offline:true}`; `state.offline` tracked; panels and the top status banner render an explicit "Offline — no network" label (never stale-as-live); `state-offline` panel state added.
6. `src/test/java/ca/feedline/PwaStaticAssetsTest.java` — 5 tests: manifest content type + Feedline name/short_name/display; service worker content type; icon-192 and icon-512 content types; entry page references manifest/theme-color/SW/CSS/JS. Suite arithmetic: 345 + 5 = 350.

## STOP conditions
None triggered: base/toolchain gate passed, Step 0 premises matched, verify green, no public exposure or auth added.

## Delivery gate (operator, after merge + relaunch)
Not performed in this branch (HOLD — no merge without grading). Remaining manual steps: install Tailscale on EliteDesk + phone, open http://<elitedesk-tailscale-name>:8080 on the phone, Add to Home Screen, confirm standalone launch + live data + offline labelling with airplane mode.

## Branch state
Branch `pwa-dashboard-2026-12-28` pushed; HOLD — no merge without grading.
