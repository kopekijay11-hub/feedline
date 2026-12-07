# Report — Officials lane + release calendar (trading step 2)

- `BASE: d2f44a7 verified` (HEAD == origin/main == `d2f44a759d9680fc36e651a34b64b8d8a679cbe1`)
- `CODE SHA: 9b51d38bc658c37792f9e4443cbba2528ac7d536`
- `REPORT SHA: this report commit` (parent = CODE SHA `9b51d38`; the commit SHA is reported in the handoff, per existing report convention)
- Branch: `officials-lane`, cut from `d2f44a7`
- `VERIFY: 285 run, 0 failures, 0 errors, 0 skipped, SpotBugs 0 — BUILD SUCCESS`
- `INTERVALS: Federal Reserve Press Releases=30 (default), Bank of Canada Press Releases=30 (default), ECB Press Releases=7 (clamp min), Bank of England News=7 (clamp min), Bank of Japan News=7 (clamp min), SNB News=7 (clamp min), RBA Media Releases=30 (default)`
- `CLICK TEST GATE: 7 cards, RBA OVERDUE` — operator check after merge + relaunch

## What this is

A frontend-only LATEST-RELEASE BOARD on the Reader dashboard. One card per
official source showing its newest release and age. A card turns **OVERDUE**
when its newest release is older than that source's expected interval in
`release-calendar.json`. No backend endpoint, no scorecard rule, no source
changes: the lane reads the existing items API and the existing health
endpoint.

The seven official sources (exact names, one card each, fixed order):

- Federal Reserve Press Releases
- Bank of Canada Press Releases
- ECB Press Releases
- Bank of England News
- Bank of Japan News
- SNB News
- RBA Media Releases

## STEP 0 — measurement (live DB, read-only)

Run against the live DB through the Postgres container (`docker exec ... psql`,
read-only SELECTs), window `published_at >= '2026-11-26'`:

| Source | n | newest published_at (UTC) | median gap (days) |
| --- | ---: | --- | ---: |
| Bank of Canada Press Releases | 1 | 2026-12-01 10:00:54 | — (no gap) |
| Bank of England News | 7 | 2026-12-04 12:00:00 | 0.624126 |
| Bank of Japan News | 29 | 2026-12-06 23:50:00 | 0.000000 |
| ECB Press Releases | 14 | 2026-12-04 13:00:00 | 0.250000 |
| Federal Reserve Press Releases | 2 | 2026-12-04 21:30:00 | 3.020833 (single gap) |
| RBA Media Releases | 0 | — (newest overall 2026-11-05 23:45:00) | — |
| SNB News | 4 | 2026-12-01 13:30:00 | 0.041667 |

### Derivation (rule applied to the numbers above)

`intervalDays = ceil(2 × median_gap_days)`, clamped to `[7, 90]`; a source
with fewer than 3 items in the window gets the stated default `30`.

| Source | n | 2 × median | ceil | clamp | interval | basis |
| --- | ---: | ---: | ---: | --- | ---: | --- |
| Federal Reserve Press Releases | 2 | 6.0417 | 7 | n/a | **30** | **DEFAULT** (n < 3) |
| Bank of Canada Press Releases | 1 | — | — | — | **30** | **DEFAULT** (n < 3) |
| ECB Press Releases | 14 | 0.5 | 1 | → 7 | **7** | **CLAMP min 7** |
| Bank of England News | 7 | 1.2482 | 2 | → 7 | **7** | **CLAMP min 7** |
| Bank of Japan News | 29 | 0.0 | 0 | → 7 | **7** | **CLAMP min 7** |
| SNB News | 4 | 0.0833 | 1 | → 7 | **7** | **CLAMP min 7** |
| RBA Media Releases | 0 | — | — | — | **30** | **DEFAULT** (n < 3) |

No source hit the 90-day ceiling. Four sources hit the 7-day floor (their real
intraday cadence is far denser than a weekly floor). Three sources use the
30-day default because they had fewer than 3 releases in the window
(Fed n=2, BoC n=1, RBA n=0).

Note on RBA: the newest item overall is `2026-11-05T23:45:00Z` (the
"2026-11-06" release referenced in the order). Against the 30-day default it
is ~31 days old at verification time and therefore renders OVERDUE, and the age
only grows by the operator's click test.

## Live-curl field confirmation

Resolved official source ids from `GET /api/v1/sources/health`, then queried
one item each:

- RBA → id `776`; Fed → id `8`.
- `GET /api/v1/items?sources=776&size=1&sort=recent` returns envelope
  `{ "items": [ ... ] }` with item fields `title`, `link`, `publishedAt`,
  `fetchedAt` (also `id`, `sourceId`, `guid`, `summary`, `clusterId`,
  `clusterSize`).

All expected fields — `title`, `link`, `publishedAt` (with `fetchedAt` fallback)
— match the order. **No substitution was needed.**

## Files

New:

- `src/main/resources/static/release-calendar.json` — exactly the 7 official
  names, each with the derived `intervalDays` and a short `note`.
- `src/main/resources/static/officials.js` — self-contained IIFE (status.js
  style: `var`, no framework, DOM APIs + `textContent` only). Fetches its own
  calendar + health, then one items request per source; refreshes every 60 s.
  Behaviour contracts: 7 cards in fixed order; calendar/health failure shows
  the error div and leaves the lane loading (no stale partial board); a single
  source's items failure degrades only that card; a source missing from health
  renders "Not configured" (no crash).

Changed:

- `src/main/resources/static/index.html` — officials panel inserted between the
  clusters panel and the items panel; `/officials.js` script tag after
  `/status.js`.
- `src/main/resources/static/ops.css` — lane styles appended.

### ops.css tokens reused (from the Step 0 read)

- Background: the `.panel` gradient `linear-gradient(180deg, rgba(18,27,36,0.98),
  rgba(15,22,30,0.98))` (built on the `--bg-panel` `#121b24` panel token).
- Border: `var(--line)`.
- Radius: `var(--radius)`.
- Shadow: `var(--shadow)`.
- Overdue/warn treatment: `var(--warn)` badge background/border with the
  status-strip warn accent border `rgba(255,191,71,0.35)`. No new colour tokens.

`.official-badge` is `display:none` unless the card carries
`data-state="warn"`; `.officials-grid` is
`repeat(auto-fill, minmax(220px, 1fr))`.

## Tests

New `src/test/java/ca/feedline/ReleaseCalendarTest.java` (mirrors
`CategoriesPartitionTest`, 2 methods):

1. `calendarCoversExactlyTheOfficialSources` — keys are exactly the 7 names.
2. `everyIntervalIsIntegerInRangeAndHasNote` — every `intervalDays` is an
   `Integer` in `[7, 90]` and every entry has a non-blank `note`.

`OpsDashboardSeamTest` +1 (mirrors `statusStripAssetsPresent`):
`officialsLaneAssetsPresent` — index.html has the officials section,
`#officials-body`, and the `officials.js` tag; `/release-calendar.json` is
served as a static resource; `officials.js` and the css carry the expected
hooks.

There is no JS runner in this repo, so lane behaviour (fetch wiring, overdue
math, degrade paths) is covered by the seam test plus the operator's live click
test — stated here so nobody claims more.

## Verify output

Targeted (`mvn -B -Dtest=ReleaseCalendarTest,OpsDashboardSeamTest test`):

```
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0 -- in ca.feedline.ReleaseCalendarTest
[INFO] Tests run: 11, Failures: 0, Errors: 0, Skipped: 0 -- in ca.feedline.OpsDashboardSeamTest
[INFO] Tests run: 13, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

Full (`mvn -B clean verify`), baseline 282 at d2f44a7 → expected 285:

```
[INFO] Tests run: 285, Failures: 0, Errors: 0, Skipped: 0
[INFO] Done SpotBugs Analysis....
[INFO] BugInstance size is 0
[INFO] BUILD SUCCESS
[INFO] Total time:  05:01 min
```

(Surefire logged its usual "kill self fork JVM" message after `System.exit(0)`
on the real-Kafka test; the suite still reported 285/0/0/0 and the build
succeeded.)

## Resource envelope

One heavy process at a time: the targeted run and the full `clean verify` were
run sequentially, never concurrently. The live app and its poller were already
running throughout; no second build was launched while one was active.

`free -h` at report time:

```
               total        used        free      shared  buff/cache   available
Mem:            14Gi       8.4Gi       2.9Gi       872Mi       4.7Gi       6.5Gi
Swap:           15Gi       3.2Gi        12Gi
```

## Delivery gate

HOLD — no merge without grading. After merge + relaunch, the operator's click
test on the Reader view confirms **7 cards** with **RBA showing OVERDUE**.

## Verdict

- `BASE: d2f44a7 verified`
- `CODE SHA: 9b51d38bc658c37792f9e4443cbba2528ac7d536`
- `REPORT SHA: this report commit` (parent = code SHA; full SHA in handoff)
- `VERIFY: 285 run, 0 failures, 0 errors, 0 skipped, SpotBugs 0 — BUILD SUCCESS`
- `INTERVALS: Federal Reserve Press Releases=30 (default), Bank of Canada Press Releases=30 (default), ECB Press Releases=7 (clamp min), Bank of England News=7 (clamp min), Bank of Japan News=7 (clamp min), SNB News=7 (clamp min), RBA Media Releases=30 (default)`
- `CLICK TEST GATE: 7 cards, RBA OVERDUE` (operator check after relaunch)
