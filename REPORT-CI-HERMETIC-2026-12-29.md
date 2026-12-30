# Report: Hermetic Dashboard Seam & Static Asset Tests (2026-12-29)

- **Branch:** `ci-hermetic-seam-tests-2026-12-29` (from `origin/main` `813cf67`)
- **Code Commit:** `b129560`

## Verdicts

- **BASE:** PASS — `origin/main` contains `813cf67` (384-test baseline); Apache Maven `3.9.12`, Java `21.0.13.1`, Docker `29.1.3` verified.
- **CODE:** PASS — Fixed all 4 non-hermetic `@SpringBootTest` test classes that lacked `@Testcontainers`/`PostgreSQLContainer` and datasource/JPA exclusions:
  - `src/test/java/ca/feedline/DashboardUxSeamTest.java` (converted to `ClassPathResource("static/...")` without Spring context)
  - `src/test/java/ca/feedline/DashboardTopCleanupSeamTest.java` (converted to `ClassPathResource("static/...")` without Spring context)
  - `src/test/java/ca/feedline/SavedSearchesSeamTest.java` (converted to `ClassPathResource("static/...")` without Spring context)
  - `src/test/java/ca/feedline/PwaStaticAssetsTest.java` (converted from `@SpringBootTest` to `@WebMvcTest(controllers = PwaStaticAssetsTest.NoopController.class)` slice, preserving all `MockMvc` HTTP status and `Content-Type` assertions)
  - Zero assertions weakened or removed; no Postgres service added to CI.
- **REPORT:** PASS — `REPORT-CI-HERMETIC-2026-12-29.md` committed separately with parent `b129560`.
- **VERIFY:** PASS — `mvn clean verify` green with `feedline-postgres-1` stopped (`127.0.0.1:5432` verified `PORT_REFUSED`): `Tests run: 384, Failures: 0, Errors: 0, Skipped: 0`, SpotBugs `BugInstance size is 0`, `Error size is 0`; `feedline-postgres-1` restored afterward.
- **CI:** expected green on merge (operator confirms from Actions).

## Step 0 Verification

- **CI workflow (`.github/workflows/ci.yml`):**
  - Runs `mvn clean verify` on `ubuntu-latest` with JDK 21 (`temurin`) and no Postgres service container.
- **Test classes booting Spring context without `@Testcontainers`/`PostgreSQLContainer`:**
  - `DockerFreeSmokeSliceTest.java` and `SchedulerInvokesPollerTest.java`: already hermetic via `spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration,org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration,org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration` + `@MockBean` repositories + stub `PlatformTransactionManager`.
  - `AdminTokenConfiguredTest.java`, `AdminTokenDefaultTest.java`, `AdminRouteEnumerationTest.java`: already hermetic via `@WebMvcTest(AdminOutboxController.class)`.
  - **Defective (4 classes):** `DashboardUxSeamTest.java` (8 tests), `DashboardTopCleanupSeamTest.java` (5 tests), `PwaStaticAssetsTest.java` (6 tests), and `SavedSearchesSeamTest.java` (5 tests). All 4 used `@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)` with `spring.flyway.enabled=false` and `spring.jpa.hibernate.ddl-auto=none`, which still initializes `DataSource` + JPA `EntityManagerFactory` against `jdbc:postgresql://localhost:5432/feedline` (`src/main/resources/application.yml`), causing `PSQLException: Connection to localhost:5432 refused` when no local Postgres is running. (Before `813cf67`, the first 3 classes accounted for `8 + 5 + 6 = 19` CI errors out of 379 tests.)

## Fix & Route Choice

- **Static-resource assertions without Spring context (`DashboardUxSeamTest`, `DashboardTopCleanupSeamTest`, `SavedSearchesSeamTest`):**
  - These tests only read `/index.html`, `/ops.css`, `/ops.js`, `/status.js`, `/view.js`, `/subscribe.js`, and `/officials.js` to run DOM/CSS/JS assertions and Node syntax/harness checks. Reading directly via `org.springframework.core.io.ClassPathResource("static/...")` eliminates the Spring context, database dependency, and `@MockBean` maintenance while keeping every assertion identical.
- **`@WebMvcTest` slice (`PwaStaticAssetsTest`):**
  - `PwaStaticAssetsTest` explicitly asserts HTTP `200 OK` and `Content-Type` headers (`application/json`, `application/javascript`, `image/png`, `text/html`) via `MockMvc`. Switching to `@WebMvcTest(controllers = PwaStaticAssetsTest.NoopController.class)` with a `FeedProperties` `@Bean` (matching the existing `@WebMvcTest` pattern in `AdminTokenConfiguredTest`) tests real Spring MVC static-resource serving without JPA or a database.

## Hermetic Proof & Suite Arithmetic

- **Method:** Stopped `feedline-postgres-1` (`docker stop feedline-postgres-1`), confirmed `127.0.0.1:5432` returned `PORT_REFUSED`, ran `mvn clean verify`, then restarted `feedline-postgres-1` (`docker start feedline-postgres-1`).
- **Suite arithmetic vs 384:**
  - Baseline (`origin/main` `813cf67`): `384` tests
  - Removed: `0`
  - Added: `0`
  - Final: `Tests run: 384, Failures: 0, Errors: 0, Skipped: 0` (24/24 across the 4 updated classes: `DashboardUxSeamTest` 8, `PwaStaticAssetsTest` 6, `DashboardTopCleanupSeamTest` 5, `SavedSearchesSeamTest` 5)
- **SpotBugs:** `BugInstance size is 0`, `Error size is 0`, `No errors/warnings found`.
