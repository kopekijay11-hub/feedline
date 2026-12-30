# Admin Key Wiring Report (2026-12-30)

## Verdict

- `BASE: PASS` — Branched `admin-key-wiring-2026-12-30` from `origin/main` (`ca10420`, 415 baseline tests).
- `CODE: PASS` — Wired `FEED_ADMIN_API_KEY` via `docker-compose.yml` and gitignored `.env`, added empty default in `application.yml`, added burned-token rejection and `yes`/`no` startup log in `AdminTokenFilter`, documented setup/rotation in `README.md`, and added `AdminKeyWiringSeamTest` (commit `798679a`).
- `REPORT: PASS` — Separate report commit on `admin-key-wiring-2026-12-30` with parent `798679a`; no key value recorded.
- `VERIFY: PASS` — `mvn clean verify` passed (420/420 tests, SpotBugs 0); plain `docker compose up -d --build` passed all live checks.

## Environment & Toolchain

- Branch: `admin-key-wiring-2026-12-30` (base `origin/main` `ca10420`, code commit `798679a`)
- Maven: `Apache Maven 3.9.12`, Java `21.0.13.1`
- Docker: `29.1.3`
- Host memory (`free -h`): `22Gi` total, `10Gi` used, `6.8Gi` free, `12Gi` available; swap `8.0Gi` total, `2.5Gi` used, `5.5Gi` free

## Root Cause & Implementation

`docker-compose.yml` previously passed only `SPRING_DATASOURCE_URL` and `KAFKA_BOOTSTRAP_SERVERS` to the `feedline` service, leaving `FEED_ADMIN_API_KEY` unset (`container-len=0`, admin HTTP `401`) even though `~/.feedline-admin-key` existed on the host.

Changes in commit `798679a`:
1. **Compose & `.env` wiring (`docker-compose.yml`, `.gitignore`)**: Added `FEED_ADMIN_API_KEY: ${FEED_ADMIN_API_KEY:-}` to `services.feedline.environment` and added `.env` to `.gitignore`. Choice: gitignored `.env` beside `docker-compose.yml` (loaded automatically by Docker Compose on every `up` without an env prefix, and overridable by shell env). Populated `.env` with `umask 077` from `~/.feedline-admin-key` (`-rw-------`, `git check-ignore -v .env` -> `.gitignore:15:.env`).
2. **Application config (`src/main/resources/application.yml`)**: Changed `feed.admin.api-key` from `${FEED_ADMIN_API_KEY}` to `${FEED_ADMIN_API_KEY:}` so an unset variable resolves to an empty string rather than a literal placeholder.
3. **Admin filter (`src/main/java/ca/feedline/web/AdminTokenFilter.java`)**: Added `isKeyConfigured()` which rejects blank keys and the burned dev token `feedline-admin-dev-token` even if configured, and added `@PostConstruct` startup log `Admin API key configured: yes` or `no` (never logging the key value).
4. **Documentation (`README.md`)**: Added setup (`.env` via `umask 077` from `~/.feedline-admin-key`) and rotation instructions under the Admin section.
5. **Hermetic tests (`src/test/java/ca/feedline/AdminKeyWiringSeamTest.java`)**: 5 new unit/seam tests verifying `docker-compose.yml` passthrough, `.gitignore` `.env` entry, `application.yml` empty default, burned-token rejection, and `yes`/`no` startup logging without leaking the key.

## Test & Verification Results

### Maven (`mvn clean verify`)
- Suite arithmetic: `415` (`origin/main`) `+ 5` (`AdminKeyWiringSeamTest`) `= 420` tests.
- Result: `Tests run: 420, Failures: 0, Errors: 0, Skipped: 0`.
- SpotBugs: `BugInstance size is 0`, `Error size is 0`.

### Live Docker Compose (`docker compose up -d --build`, no env prefix)
- Startup log: `Admin API key configured: yes`
- Key length parity: host `~/.feedline-admin-key` `17` bytes (`wc -c` and stripped), container `FEED_ADMIN_API_KEY` `17` bytes.
- Admin endpoint `GET /api/v1/admin/outbox/stats`:
  - File key (`X-Admin-Token`): HTTP `200`
  - Wrong key: HTTP `401`
  - Burned dev token: HTTP `401`
- Health endpoints:
  - `http://localhost:8080/actuator/health`: `{"status":"UP","groups":["liveness","readiness"]}`
  - `http://100.113.126.45:8080/actuator/health` (Tailscale): `{"status":"UP","groups":["liveness","readiness"]}`
- `git status --short`: clean working tree (`.env` ignored).
