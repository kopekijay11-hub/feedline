# Report — Publish-to-first-seen lag measurement (trading step 7)

## Verdict

```
BASE: c11927032336bbdad8009f1a4760f4e5a2670e18 verified
CODE SHA: e1472802912b14208244efd58ee699c832e11965
REPORT SHA: this commit (parent = e1472802912b14208244efd58ee699c832e11965)
VERIFY: 335 run, 0 failures, 0 errors, SpotBugs 0 — BUILD SUCCESS
LAG: median 13989s overall; slowest sources Bank of Canada Press Releases, RBA Media Releases, Federal Reserve Press Releases; cadence-bound 17, publisher-bound 19
SPOT CHECK GATE: GET /api/v1/sources/lag returns per-source table (operator check after relaunch)
```

Branch: `lag-measurement`, cut from `origin/main` (`c119270323`, the cluster-pass-window
merge on top of `33f5255eeb`). Measurement only: no cadence change, no polling change,
no scorecard change, no dashboard change.

## What shipped (code commit `e1472802912b14208244efd58ee699c832e11965`)

- `health/SourceLag` — record: `sourceName`, `itemCount`, `medianLagSeconds`,
  `p90LagSeconds`, `maxLagSeconds`, `nullPublishedCount`, `negativeLagCount`.
- `health/SourceLagService` — window in days, default 7, clamped to 1..30.
- `health/SourcesLagController` — `GET /api/v1/sources/lag?days=7`.
- `repository/SourceLagAggregate` + `ItemRepository.findSourceLagStats(cutoff)` — one
  deterministic SQL aggregate; no model.

Semantics of the surface:

- Window: items whose `fetched_at` (first seen) is at or after `now - days`. Sources with
  no item in the window are not listed; sources with items but no usable lag are listed
  with null lag values.
- Lag = `fetched_at - published_at` seconds. `itemCount` counts every item in the window.
- Null `published_at`: counted in `itemCount` and `nullPublishedCount`, contributes no lag.
- Negative lag (`published_at` after `fetched_at`): counted in `negativeLagCount` and
  excluded from median, p90 and max. Stated, not silently dropped.
- Sort: median lag descending, nulls last, then source name.
- `days` is a strict parameter (`bogus` → 400 problem+json). Non-integers → 400 via the
  existing type-mismatch handler; values outside 1..30 → 400 via the existing
  IllegalArgumentException handler. The service additionally clamps 1..30 for direct
  callers.

## Verify

`mvn clean verify` on the code commit: Tests run: 335, Failures: 0, Errors: 0,
Skipped: 0; SpotBugs BugInstance size 0, Error size 0 ("No errors/warnings found");
BUILD SUCCESS. Baseline at the tip was 331 (verified: surefire reports at
`fc1c67fe` show 331, and `git diff fc1c67fe c119270323` is empty). New tests: 4
(`SourceLagSeamTest`: percentiles on seeded items; null/negative counted and excluded;
window clamp 1..30; endpoint shape + sort order + invalid days refused).

Sanctioned test updates: none. No existing test was changed.

## Premise audit (Step 0, re-verified)

| Premise | Result |
|---|---|
| Item carries `publishedAt`/`fetchedAt` | Verified: `Item.java`; `fetchedAt` non-null, `publishedAt` nullable |
| 51 configured sources; daily / low-frequency-official; 60 s poll | Verified: 51 `- name:` entries in `application.yml`, `feed.poll-delay: "60000"`. Live DB has 52 rows: the 51 configured plus a disabled legacy `NZ Herald` (id 85, enabled=false), not in config |
| Scorecard surface exists | Verified: `SourcesScorecardController` at `GET /api/v1/sources/scorecard` |
| Suite baseline 331 at tip | Verified (331 reports at `fc1c67fe`; tip tree identical) |
| `publishedAt` nullability / future-dated items in live data | Verified: see distributions below |
| Existing per-source stats code to mirror | Verified: `SourceHealthService` + `SourceScorecardCalculator` + thin controller |

## Step 0 distributions (live DB, snapshot 2026-12-15 23:17 UTC)

Overall, trailing 7 days:

- 2041 items; 107 null `published_at` (5.2%); 194 negative lags (10.0% of 1934 non-null).
- Non-negative lag: median 13989 s (~3.9 h), p90 176994 s (~2.05 d), max 15636085 s (~181 d).
- Negative lags: all CTV News; published time runs ahead of first seen by median 13922 s
  (~3.9 h), max 14330 s, min 241 s. This looks like a timestamp/timezone defect in CTV's
  feed, not real future publication; counted and excluded from percentiles.

By class (category map from `categories.json`; Official Releases → official, Trading →
trading, everything else → general):

```
class    | n    | null_pub | neg | median_s | p90_s   | max_s
official |    5 |        0 |   0 |   521991 |  541891 |  555159
trading  |  338 |      107 |   0 |    14172 |  399614 |  591189
general  | 1698 |        0 | 194 |    13750 |  134725 | 15636085
```

Important caveat, from the data: the app was **down from 2026-12-08 19:53 UTC to
2026-12-15 19:59 UTC** (168.1 h gap with zero items; earlier 7-day gaps exist too), so the
7-day window contains only the current ~3 h run plus the restart backlog. The first poll
after restart re-ingested items whose feeds still list them, which inflates lag for
low-volume sources. Evidence: all 5 Fed/BoC items in the window share one `fetched_at`
(2026-12-15 19:59:50) and their lags equal the time from publication to the restart
(Fed FOMC statement: published 2026-12-09 19:00, lag 145.0 h, downtime remaining after
publication 145.0 h). Publisher delay for those is therefore ≈ 0, bounded by one poll
interval; the 6-day official median is downtime, not cadence or publisher lateness.

Steady-state cut (items fetched ≥ 10 min after the run start, i.e. excluding the restart
backlog): 563 items, 94 null, 100 negative, median 294 s, p90 4530 s, max 11012392 s.
This is the cut used for the cadence-vs-publisher classification below.

## Per-source lag table (live, trailing 7 days)

This is the endpoint's output shape (`GET /api/v1/sources/lag?days=7`), sorted by median
lag descending, nulls last. Live snapshot; counts drift as the poller ingests.

```
source | items | null_pub | neg | median_s | p90_s | max_s
Bank of Canada Press Releases | 1 | 0 | 0 | 555159 | 555159 | 555159
RBA Media Releases | 1 | 0 | 0 | 483289 | 483289 | 483289
Federal Reserve Press Releases | 4 | 0 | 0 | 482841 | 521991 | 521991
Bank of Japan News | 22 | 0 | 0 | 477102 | 576172 | 591189
Bank of England News | 2 | 0 | 0 | 459015 | 520935 | 536415
Statistics Canada Economic Accounts | 5 | 0 | 0 | 455413 | 541813 | 541813
MarketPulse | 2 | 0 | 0 | 370741 | 373669 | 374401
SNB News | 12 | 0 | 0 | 364047 | 463317 | 473397
The Globe and Mail | 99 | 0 | 0 | 344372 | 518675 | 579535
ECB Press Releases | 4 | 0 | 0 | 291596 | 512816 | 527396
Statistics Canada Labour | 2 | 0 | 0 | 282618 | 489978 | 541818
Statistics Canada Prices/CPI | 2 | 0 | 0 | 239393 | 343073 | 368993
DW English | 58 | 0 | 0 | 219231 | 536691 | 643551
Amazon News | 6 | 0 | 0 | 111006 | 448248 | 450003
Washington Post | 17 | 0 | 0 | 89747 | 166805 | 172829
Africanews | 55 | 0 | 0 | 85024 | 125330 | 184425
Los Angeles Times | 73 | 0 | 0 | 59452 | 464404 | 15636085
Yonhap | 119 | 0 | 0 | 53997 | 128840 | 134778
Sky News | 14 | 0 | 0 | 38495 | 303707 | 482675
Tagesschau | 43 | 0 | 0 | 34041 | 92666 | 98618
BBC News World | 26 | 0 | 0 | 31173 | 73462 | 104580
France 24 English | 30 | 0 | 0 | 30566 | 81851 | 85627
Radio-Canada | 29 | 0 | 0 | 25716 | 82998 | 98978
South China Morning Post | 67 | 0 | 0 | 25484 | 37460 | 39623
NPR | 12 | 0 | 0 | 24312 | 35990 | 37775
The Guardian | 54 | 0 | 0 | 21608 | 181253 | 475302
Euronews | 58 | 0 | 0 | 21267 | 34127 | 38030
RTÉ News | 24 | 0 | 0 | 18937 | 43534 | 71955
Le Monde English | 20 | 0 | 0 | 17325 | 37905 | 71060
The Straits Times | 64 | 0 | 0 | 16978 | 36448 | 45033
CTV News | 212 | 0 | 194 | 16626 | 157739 | 10724017
ForexLive | 38 | 0 | 0 | 15956 | 41516 | 44104
Times of India | 60 | 0 | 0 | 15342 | 28896 | 247074
Yahoo News Top Stories | 23 | 0 | 0 | 14256 | 27296 | 36016
FXStreet News | 36 | 0 | 0 | 12479 | 23962 | 32714
Benzinga | 28 | 0 | 0 | 10222 | 19316 | 22734
Al Jazeera English | 35 | 0 | 0 | 9261 | 16223 | 17988
ANSA | 46 | 0 | 0 | 6611 | 94565 | 100902
AP via Flipboard | 48 | 0 | 0 | 6600 | 21031 | 24394
The Hindu | 77 | 0 | 0 | 6407 | 9514 | 10181
The Independent | 145 | 0 | 0 | 5947 | 12536 | 14587
New York Times | 23 | 0 | 0 | 5923 | 31924 | 68377
CNBC Top News | 39 | 0 | 0 | 5394 | 23785 | 38979
Bloomberg Markets | 38 | 0 | 0 | 3913 | 27266 | 78027
The Verge | 13 | 0 | 0 | 3596 | 10346 | 11632
ABC Australia | 39 | 0 | 0 | 1784 | 18340 | 31061
Sydney Morning Herald | 35 | 0 | 0 | 324 | 7219 | 8291
Anadolu Agency | 45 | 0 | 0 | 322 | 7536 | 9354
Global News | 28 | 0 | 0 | 103 | 2967 | 5811
Investing.com News | 107 | 107 | 0 |  |  | 
```

## Step-8 input: cadence-bound vs publisher-bound

Rule used (stated, not hidden): from the steady-state cut, median lag ≤ 300 s (about two
poll intervals at `feed.poll-delay: 60000`) → **cadence-bound** (faster polling is a
material share of the lag); median > 300 s → **publisher-bound** (the item was already old
when the feed listed it; faster polling buys little); no usable lag → **unmeasurable**.
Faster polling can save at most about one poll interval per item, so it only matters where
the median is near that interval.

Counts over the 37 sources with steady-state items: **17 cadence-bound, 19
publisher-bound, 1 unmeasurable** (`Investing.com News`: every item has a null
`published_at`).

- Cadence-bound (median ≤ 300 s): The Verge 26, South China Morning Post 60, Global News
  71, Sydney Morning Herald 72, Benzinga 78, Tagesschau 91, The Independent 125, The
  Straits Times 140, Euronews 152, Anadolu Agency 175, The Globe and Mail 184, Yonhap 228,
  ABC Australia 246, Amazon News 270, ANSA 272, France 24 English 280, CNBC Top News 294.
- Publisher-bound (median > 300 s): CTV News 22045 (plus 100 negative), Sky News 7829, DW
  English 6915, The Hindu 3422, Yahoo News Top Stories 3333, Los Angeles Times 2880,
  Africanews 2265, FXStreet News 2092, NPR 2043, AP via Flipboard 1880, New York Times
  1612, ForexLive 1606, Radio-Canada 1588, Times of India 997, Al Jazeera English 661, Le
  Monde English 484, Bloomberg Markets 457, The Guardian 446, RTÉ News 392.
- Backlog-only in this window (no steady-state items, 13 sources: Fed, BoC, ECB, BoJ,
  BoE, SNB, RBA, MarketPulse, the three StatCan slices, Washington Post, BBC News
  World). Their 7-day numbers are downtime-dominated (see caveat); for Fed/BoC the backlog
  arithmetic shows publisher delay ≈ 0, so do not read their medians as publisher
  lateness.

Reading for step 8: the clearest win from a shorter poll interval is the 17
cadence-bound sources, whose lag is tens to a few hundred seconds and mostly poll wait.
The 19 publisher-bound sources (trading: FXStreet, ForexLive, Bloomberg, Benzinga; plus
CTV's broken timestamps) will not improve much: for them the feed itself is late, so a
per-class cadence change should not be justified by their numbers. Official sources need a
fresh measurement after a week of uptime before any cadence decision; the current 6-day
official median is 168 h of downtime.

## Delivery gate

After merge and relaunch, operator confirms `GET /api/v1/sources/lag` returns the
per-source table. HOLD — no merge without grading. Branch pushed as `lag-measurement`.

## Environment

`free -h` (after the verify build):

```
               total        used        free      shared  buff/cache   available
Mem:            14Gi       8.9Gi       2.9Gi       1.0Gi       4.4Gi       6.1Gi
Swap:           15Gi       2.9Gi        13Gi
```
