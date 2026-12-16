# REPORT — Recognition pass: README, repo metadata, tagged release draft

## Verdict lines (quoted)

- `BASE: c184a2c098 verified`
- `README SHA: cabccc14990a8aabfbb20792999c20d0938ed493`
- `REPORT SHA: this commit (parent = cabccc14990a8aabfbb20792999c20d0938ed493)`
- `SCREENSHOTS: captured 3 / placeholders 0 (operator shot list in report)`
- `METADATA: description set; topics java, postgresql, rss, spring-boot, kafka, docker, deterministic, market-data, news-aggregation, nlp-free`
- `RELEASE: v1.0.0 notes drafted; tag commands in report, NOT executed`

## Base gate

`git fetch origin && git rev-parse origin/main` returned
`c184a2c098b42b88aafcef8315f3918e7871f77e`
("Merge polling-cadence: per-class polling cadence, trading step 8"), whose first parent
chain contains `3df72a2409` (the lag-measurement merge). The base gate passed and branch
`recognition-pass` was cut from it. No STOP condition triggered.

## Step 0 — evidence table

Each figure was read from its report before being written into the README; none was
invented. The report file named is the source of record.

| Fact | Value | Verified in |
|---|---|---|
| Test suite | 339 tests, 0 failures/errors/skips, SpotBugs 0 | REPORT-POLLING-CADENCE.md (VERIFY) |
| Configured sources | 51 | REPORT-POLLING-CADENCE.md (Step 0 table), REPORT-LAG-MEASUREMENT.md (premise audit); `application.yml` has 51 `- name:` entries |
| Instrument fixture | precision 1.0000, recall 0.8485 (tp=28, fp=0, fn=5, 200 labelled items) | REPORT-INSTRUMENT-EXTRACTION.md |
| Event-type fixture | precision 0.9130, recall 1.0000 (tp=21, fp=2, fn=0, 200 labelled items) | REPORT-EVENT-TYPES.md |
| Importance formula bands | event 160/70/50/40/25 (rate/minutes/GDP/employment/M&A) + official 40 + breadth cap 18 + instruments cap 15; decay 100/75/45/20/5/0 % | REPORT-IMPORTANCE-SCORE.md |
| Steady-state median lag | 294 s (p90 4530 s) | REPORT-LAG-MEASUREMENT.md |
| Cadence counts | 60 s: 13 sources; 300 s: 34; 3600 s: 4; 3060 -> 1192 polls/hour | REPORT-POLLING-CADENCE.md |
| Cluster banking | append-only snapshots, canonical SHA-256 state hash, permanent (no FK to items) | REPORT-CLUSTER-BANKING.md, REPORT-ITEM-RETENTION.md |
| Scorecards | `GET /api/v1/sources/scorecard`, 100 - deductions, bands A/B/C/D/F | REPORT-SOURCE-SCORECARDS.md |
| Officials lane | 7 official sources, release-calendar intervals 7-90 days | REPORT-OFFICIALS-LANE.md |
| 90-day retention | `feed.retention.item-retention: 90d` default; cluster bank untouched | REPORT-ITEM-RETENTION.md; `application.yml` |
| Category RSS/OPML | 10 feed URLs, OPML with 10 outlines | REPORT-CATEGORY-FEEDS.md |

No mismatch with the order's list was found. The old README was stale in four places,
now corrected: 40 -> 51 sources, 248 -> 339 tests, robots.txt TTL 24 h -> 1 h
(`application.yml` `feed.robots.cache-ttl: 1h`), Flyway V1-V13 -> V1-V19 (V7 skipped;
18 migration SQL files under `src/main/resources/db/migration/`).

## Step 1 — README

Commit: `cabccc14990a8aabfbb20792999c20d0938ed493`
("Overhaul README with measured numbers and dashboard screenshots").

Structure written exactly as ordered: title + one-line pitch, screenshot section, "What it
does", "Measured, not claimed" (every row cites its report), architecture text sketch
(poll -> normalize -> dedup -> extract/classify -> cluster -> bank -> API/Kafka) with the
Java 21 / Spring Boot 3.3.5 / PostgreSQL / Flyway / Testcontainers stack, Quickstart
(re-verified against the live stack: dashboard and actuator both return 200 on
localhost:8080; docker compose stack up), and "Honest limits" (annotation-only
clustering, rare top importance bands, no accounts/reader mode, no dashboard login by
design, no profitability/alpha/trading-performance claim). Reference sections (API,
Configuration, Subscribe, Development, Decisions, License) were kept and corrected.

Link check: all 16 relative links/image paths in the README resolve in the repo tree.

## Step 2 — screenshots

Headless capture worked on the tower, so no placeholders were needed.

Tooling found: Firefox (snap) + geckodriver (`/snap/bin/geckodriver`) + Python 3/Pillow;
no Chromium, no wkhtmltoimage. The live dashboard at `http://localhost:8080/` returned
HTTP 200. A geckodriver WebDriver session (headless Firefox, profile root under the home
directory because of snap confinement) loaded the page, measured the panel rectangles,
and captured a full-page screenshot (1440 x 4328); each section was then cropped.

Captured under `docs/images/`:

- `docs/images/dashboard-top-stories-explorer.png` (Top stories + Explorer panels)
- `docs/images/dashboard-officials-lane.png` (Officials lane)
- `docs/images/dashboard-importance-most-published.png` (Importance score + Most Published)

Content presence was confirmed mechanically (non-empty panel heights, and the live APIs
`/api/v1/clusters?sort=recent|importance|published`, `/api/v1/items`, and an officials
source query all returned data). Operator shot list: none required; eyeballing the three
files above is optional polish, not a gap.

## Step 3 — metadata

- Description set exactly: "Deterministic news ingestion: 51 sources → instruments, event types, story clusters with importance scores. No model in the path. Java 21 / Spring Boot."
- Topics added: `news-aggregation`, `deterministic`, `market-data`, `nlp-free`. Pre-existing topics `java`, `postgresql`, `rss`, `spring-boot`, `kafka`, `docker` were kept (the order specified a topic set to ensure, not a removal list).
- gh rejected nothing. Final topics: `java, postgresql, rss, spring-boot, kafka, docker, deterministic, market-data, news-aggregation, nlp-free`.

## Step 3b — release (drafted, NOT executed)

No tag or release was created in this job. After grading and merging `recognition-pass`,
the operator runs:

```bash
git fetch origin
git checkout main
git pull --ff-only origin main

# save the notes below, then:
git tag -a v1.0.0 -m "Feedline v1.0.0"
git push origin v1.0.0
gh release create v1.0.0 --title "Feedline v1.0.0" --notes-file /tmp/feedline-v1.0.0-notes.md
```

### Drafted release notes (`/tmp/feedline-v1.0.0-notes.md`)

```markdown
# Feedline v1.0.0

Feedline 1.0: the trading build-out is complete. A deterministic news-ingestion
service (no model anywhere in the path) that turns 51 RSS/Atom sources into
structured, timestamped facts.

## Highlights
- Instrument extraction over a 39-symbol vocabulary.
- Event classification across 5 types with a recorded precedence.
- Cross-source story clustering (annotation-only) with importance scoring and a
  Most Published view.
- Permanent cluster bank, source scorecards, publish-to-first-seen lag surface,
  officials lane, per-class polling cadence.
- Kafka transactional outbox, category RSS/OPML feeds, 90-day item retention with
  the permanent cluster bank.

## Measured, not claimed
- Instrument fixture: precision 1.0000 / recall 0.8485 (200 labelled items).
- Event-type fixture: precision 0.9130 / recall 1.0000 (200 labelled items).
- Test suite: 339 tests, 0 failures/errors/skips; SpotBugs 0.
- Steady-state median publish-to-first-seen lag: 294 s (p90 4530 s).
- Poll cadence: 60 s x 13 sources, 300 s x 34, 3600 s x 4 (3060 -> 1192 polls/hour).
- Full table and source reports in the README, "Measured, not claimed".

## Honest limits
- Clustering is annotation-only: it labels items and never hides or deletes them.
- Importance top bands fire rarely in current data (41 of 3289 clustered items
  carried an event type on the measured snapshot).
- No accounts or reader mode (deferred).
- The dashboard has no login by design; do not expose it publicly as-is.
- No claim of profitability, alpha, or trading performance.
```

## Verify

- No code change in this job: suite untouched, no verify run required. The only changes are `README.md`, three PNGs under `docs/images/`, and this report.
- README renders and every relative link/image path resolves (16/16 checked).
- Every number in the README traces to a report cited next to it in the same table.

## Resource envelope

One heavy process at a time: a single headless Firefox capture session, no build. `free -h` at report time:

```
               total        used        free      shared  buff/cache   available
Mem:            14Gi       8.6Gi       2.6Gi       782Mi       4.7Gi       6.4Gi
Swap:           15Gi       3.9Gi        12Gi
```

## Delivery gate

HOLD - no merge, no tag, no release without grading. Branch `recognition-pass` pushed to origin.
