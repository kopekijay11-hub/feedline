# WORK ORDER REPORT — Sparse-window probe (MarketPulse keyhole + scorecard rule proposal)

Job: tower Neon — tower machine, launch directory `~/feedline`
Branch: `sparse-window-probe` (cut from `558f5ac`)
Date: 2026-12-06
Expected duration: ~2–2.5 hours, dominated by the probe interval (three live fetches 60 minutes apart). Actual wall-clock for the live leg: T0 `21:16:11Z` → T120 `23:16:11Z` (~2h00m), plus DB leg and report.

This job **probes, proposes a rule, and stops**. It implements no code and adds no deduction. The deduction lands in a follow-up order after the rule is approved.

## Verdict

- `BASE: 558f5ac verified`
    - `git rev-parse HEAD` = `git rev-parse origin/main` = `558f5ac099547ee283240e89428081d1ccdd062d` (`558f5ac`, "Merge feed-content-guard: refuse non-feed documents, record WRONG_CONTENT"). No move.
- `REPORT SHA: (this report commit; parent = base 558f5ac; no code commit this job)`
- `MARKETPULSE VERDICT: keyhole` — document window persistently **2 items** (T0/T60/T120 byte-identical, 14305 bytes, same newest GUID `…us-payrolls-fall-by-6000…`, pubDate `2026-12-04T15:25:00Z`); newest did not advance during the 2h probe (weekend lull), while DB history shows items arriving over days (6 since 2026-11-26, 4 in trailing 7d).
- `PROPOSED RULE: signal = per-fetch feed window size (entry count of the fetched document), threshold = max window ≤ 2 items over a trailing 7-day observation window while ≥ 1 new item was ingested in that window and cadence-class ≠ low-frequency-official; points = 15`
- `PREDICTED FIRE-LIST: MarketPulse (confirmed); RBA excluded (0 new items in trailing 7d, low-frequency-official); ForexLive excluded (window 25). Full list only computable once window size is persisted for all sources.`

## Resource envelope (final)

```
$ free -h
               total        used        free      shared  buff/cache   available
Mem:            14Gi       8.2Gi       576Mi       937Mi       7.2Gi       6.8Gi
Swap:           15Gi       3.2Gi        12Gi
```

One heavy process at a time was honored: the only sustained activity was the poller DB read plus three one-shot curl fetches spaced 60 minutes apart. No build or test suite was run (no code changes).

## Background confirmed from source (not assumed)

- `application.yml:327-328` — `MarketPulse` → `http://feeds.feedburner.com/oandamarketpulsefx` (confirmed, matches the order).
- `application.yml:322-323` — `ForexLive` → `https://forexlive.com/feed` (resolves/redirects to `https://investinglive.com/feed`; recorded as the effective URL in every sample).
- `application.yml:332-333` — `RBA Media Releases` → `https://www.rba.gov.au/rss/rss-cb-media-releases.xml`, `cadence-class: low-frequency-official`.
- Production User-Agent — `FeedFetcher.buildUserAgent()` at `src/main/java/ca/feedline/service/FeedFetcher.java:349` emits `Feedline/0.1 (+<feedline.user-agent-url>)`, with `feed.user-agent-url: https://github.com/kopekijay11-hub/feedline` (`application.yml:80`). Exact header used in every probe fetch:
  `Feedline/0.1 (+https://github.com/kopekijay11-hub/feedline)`
- Scorecard facts re-verified:
    - `ScorecardDeductionRule` (`src/main/java/ca/feedline/health/ScorecardDeductionRule.java`) is exactly `ROBOTS_BLOCKED, STATE, CONSECUTIVE_FAILURES, FRESHNESS, VALIDATORS_ABSENT, SUCCESS_STALE, SKIPPED_ITEMS`.
    - `SourceScorecardCalculator.score(SourceHealthDetail)` is a pure function of the detail (`SourceScorecardCalculator.java:11-79`).
    - `SourceHealthDetail` (`SourceHealthDetail.java:5-24`) carries **no** item-count or document/window-size field. `SUCCESS_STALE` is 15 points (`SourceScorecardCalculator.java:61`).
    - The poller does have the window in hand at poll time — `FeedPollerService.processSource` parses `List<SyndEntry> entries = parse(result.content())` (`FeedPollerService.java:596-598`) and then iterates it — but the entry count is never persisted. That is the gap the follow-up must close.

## STEP 1 — DB leg (read-only)

Connection: `docker compose exec postgres psql -U feedline -d feedline`. No writes, no deletes. DB clock at run time: `now() = 2026-12-06 21:15:27+00`.

### Query A — the three named sources

```sql
SELECT s.name,
       COUNT(i.id) FILTER (WHERE i.fetched_at >= TIMESTAMP '2026-11-26 00:00:00') AS ingested_since_1126,
       MAX(i.published_at) FILTER (WHERE i.fetched_at >= TIMESTAMP '2026-11-26 00:00:00') AS newest_published_since_1126,
       MAX(i.fetched_at)  FILTER (WHERE i.fetched_at >= TIMESTAMP '2026-11-26 00:00:00') AS newest_fetched_since_1126,
       COUNT(i.id) FILTER (WHERE i.fetched_at >= now() - INTERVAL '7 days') AS ingested_trailing_7d
FROM feed_sources s
LEFT JOIN items i ON i.source_id = s.id
WHERE s.name IN ('MarketPulse','ForexLive','RBA Media Releases')
GROUP BY s.id, s.name
ORDER BY s.name;
```

Output:

| name | ingested_since_1126 | newest_published_since_1126 | newest_fetched_since_1126 | ingested_trailing_7d |
|------|--------------------:|-----------------------------|---------------------------|---------------------:|
| ForexLive | 117 | 2026-12-06 08:08:23 | 2026-12-06 09:08:17.542341 | 68 |
| MarketPulse | 6 | 2026-12-04 15:25:00 | 2026-12-05 03:20:18.258203 | 4 |
| RBA Media Releases | 1 | 2026-11-05 23:45:00 | 2026-11-26 05:24:18.351376 | 0 |

Drift against the order's snapshot (expected; the order's numbers predate today): MarketPulse is now **6** since 2026-11-26 (was 5), newest pubDate **2026-12-04** (the earlier curl saw 2026-12-02), 4 in the trailing 7d. ForexLive is now **117** (was 107). RBA is still **1**.

### Query B — trailing-7-day ingested count for all configured sources

`feed_sources`: 52 rows, 51 enabled (NZ Herald disabled).

```sql
SELECT s.id, s.name, s.enabled,
       COUNT(i.id) FILTER (WHERE i.fetched_at >= now() - INTERVAL '7 days') AS ingested_7d,
       COUNT(i.id) FILTER (WHERE i.fetched_at >= TIMESTAMP '2026-11-26 00:00:00') AS ingested_since_1126
FROM feed_sources s
LEFT JOIN items i ON i.source_id = s.id
GROUP BY s.id, s.name, s.enabled
ORDER BY ingested_7d ASC, s.name ASC;
```

Output (ascending by 7-day ingest):

| id | name | enabled | ingested_7d | ingested_since_1126 |
|---:|------|:-------:|------------:|--------------------:|
| 85 | NZ Herald | f | 0 | 0 |
| 776 | RBA Media Releases | t | 0 | 1 |
| 9 | Bank of Canada Press Releases | t | 1 | 1 |
| 74 | Der Spiegel English | t | 1 | 1 |
| 8 | Federal Reserve Press Releases | t | 2 | 2 |
| 779 | Statistics Canada Labour | t | 2 | 32 |
| 775 | MarketPulse | t | 4 | 6 |
| 773 | SNB News | t | 4 | 25 |
| 778 | Statistics Canada Prices/CPI | t | 5 | 68 |
| 771 | Bank of England News | t | 6 | 59 |
| 780 | Statistics Canada Economic Accounts | t | 7 | 48 |
| 89 | Amazon News | t | 11 | 11 |
| 770 | ECB Press Releases | t | 13 | 29 |
| 772 | Bank of Japan News | t | 24 | 116 |
| 63 | Washington Post | t | 34 | 38 |
| 2 | The Verge | t | 48 | 62 |
| 68 | Sky News | t | 54 | 72 |
| 64 | NPR | t | 55 | 67 |
| 774 | ForexLive | t | 68 | 117 |
| 777 | Benzinga | t | 84 | 121 |
| 73 | Le Monde English | t | 87 | 108 |
| 83 | Africanews | t | 94 | 118 |
| 72 | Radio-Canada | t | 100 | 118 |
| 3 | Yahoo News Top Stories | t | 109 | 133 |
| 10 | CNBC Top News | t | 126 | 153 |
| 75 | Tagesschau | t | 126 | 161 |
| 71 | Global News | t | 135 | 175 |
| 69 | The Globe and Mail | t | 136 | 154 |
| 62 | New York Times | t | 146 | 178 |
| 1 | BBC News World | t | 149 | 206 |
| 146 | DW English | t | 150 | 185 |
| 65 | France 24 English | t | 151 | 195 |
| 84 | RTÉ News | t | 180 | 238 |
| 67 | Euronews | t | 184 | 269 |
| 81 | Yonhap | t | 195 | 289 |
| 87 | Los Angeles Times | t | 216 | 258 |
| 5 | Bloomberg Markets | t | 220 | 315 |
| 7 | FXStreet News | t | 220 | 363 |
| 61 | The Guardian | t | 225 | 293 |
| 76 | ANSA | t | 233 | 296 |
| 80 | The Straits Times | t | 243 | 331 |
| 60 | Al Jazeera English | t | 276 | 364 |
| 66 | ABC Australia | t | 278 | 367 |
| 79 | South China Morning Post | t | 307 | 408 |
| 59 | AP via Flipboard | t | 326 | 407 |
| 82 | Anadolu Agency | t | 386 | 530 |
| 86 | Sydney Morning Herald | t | 386 | 513 |
| 78 | Times of India | t | 792 | 1014 |
| 70 | CTV News | t | 858 | 1129 |
| 88 | The Independent | t | 939 | 1334 |
| 6 | Investing.com News | t | 989 | 1319 |
| 77 | The Hindu | t | 1127 | 1485 |

### Reading the distribution

- Low-volume, legitimately: the bottom of the table is exactly where official / central-bank / slow-publisher sources live — RBA (0), Bank of Canada (1), Der Spiegel (1), Federal Reserve (2), Statistics Canada Labour (2). None of these is a high-frequency wire, so a small number is expected.
- Suspicious-for-its-kind: **MarketPulse (4 / 7d)** is the odd one. It is tagged `cadence-class: daily` (a daily FX wire, `application.yml:330`), sits in the same low tier as official releases, and (below) is the only one of the three live feeds that presents a fixed 2-item keyhole while it does ingest new items. ForexLive (68/7d, also `daily` FX) is the healthy contrast.
- The DB counts say how many items landed; they say nothing about the size of the feed's window. Window size is only visible on the wire, which is why STEP 2 exists.

## STEP 2 — live leg (three fetches, 60 minutes apart)

Method (scratch only, not committed). Each sample is a fresh fetch with the production UA, `curl -sL -A '<UA>' --max-time 30`, saved to `/tmp/sparse-probe/<feed>_<label>.xml`; HTTP code and `size_download` from curl `-w`; item count and newest item parsed from the saved document (RSS 2.0 `<item>/<pubDate>/<guid>`, RSS 1.0/RDF `<item rdf:about>/<dc:date>`, Atom `<entry>/<updated>/<id>`). Each sample appended to `/tmp/sparse-probe/probe.log`.

Time base: `T0 = 2026-12-06T21:16:11Z` (epoch `1796591771`); T60 = `22:16:11Z`; T120 = `23:16:11Z`. A tmux session (`sparse-probe`) slept to each target and fired the fetch, so the interval was exact and survived session loss.

```bash
UA='Feedline/0.1 (+https://github.com/kopekijay11-hub/feedline)'
curl -sL -A "$UA" --max-time 30 -o <feed>_<label>.xml \
     -w '%{http_code}|%{size_download}|%{url_effective}' <url>
```

### Live table

| feed | sample (UTC) | HTTP | bytes | items in doc | newest pubDate (UTC) | newest guid |
|------|--------------|:----:|------:|-------------:|----------------------|-------------|
| MarketPulse | T0 21:16:11 | 200 | 14305 | 2 | 2026-12-04T15:25:00Z | `…/markets/us-payrolls-fall-by-6000-in-november-weakening-the-case-for-rapid-fed-hikes/` |
| MarketPulse | T60 22:16:11 | 200 | 14305 | 2 | 2026-12-04T15:25:00Z | same |
| MarketPulse | T120 23:16:11 | 200 | 14305 | 2 | 2026-12-04T15:25:00Z | same |
| ForexLive | T0 21:16:11 | 200 | 179552 | 25 | 2026-12-06T08:08:23Z | `…/cryptocurrency/bitcoin-outlook-btc-crashes-towards-40k-…/` |
| ForexLive | T60 22:16:11 | 200 | 178773 | 25 | 2026-12-06T21:55:45Z | `…/central-banks/all-35-economists-see-the-rba-holding-at-4-85-…/` |
| ForexLive | T120 23:16:11 | 200 | 162778 | 25 | 2026-12-06T22:34:15Z | `…/cryptocurrency/nsa-weighs-clearances-for-ai-code-breaking-work-…/` |
| RBA Media Releases | T0 21:16:11 | 200 | 2205 | 1 | 2026-11-05T23:45:00Z | `https://www.rba.gov.au/media-releases/2026/mr-26-31.html` |
| RBA Media Releases | T60 22:16:11 | 200 | 2205 | 1 | 2026-11-05T23:45:00Z | same |
| RBA Media Releases | T120 23:16:11 | 200 | 2205 | 1 | 2026-11-05T23:45:00Z | same |

Supporting byte-identity (sha256 of the raw documents):

```
90eba59eb44887f8533f63c5057ea670bafd8cb14e1cb24b551865b1da17bf72  marketpulse_T0.xml / T60 / T120   (identical)
8f8ad56f1b22eaebb92a936f450a2b3d6239e3f7d07ccb0cb38854846929c6e4  rba_T0.xml / T60 / T120          (identical)
f3e37dee… / 027f6a6a… / 32b1c66b…                                  forexlive_T0 / T60 / T120        (all differ)
```

All nine fetches returned HTTP 200; no network/DNS failures; the three feeds' effective URLs were as configured (ForexLive redirects to `investinglive.com/feed`).

## Verdict on MarketPulse

- **Keyhole — yes.** The document is persistently tiny: exactly **2 items / 14305 bytes** on all three samples (byte-identical sha256). The window is not growing to hold more history.
- **Turning over — not observed during the probe.** Newest pubDate (`2026-12-04T15:25:00Z`) and GUID were unchanged across all three samples. No publication happened during the 2-hour Sunday-evening window, so live turnover is simply not visible here.
- **Stale — not in the DB sense.** The newest item is ~2 days old, but the DB shows new items landing over the period: **6 since 2026-11-26**, newest fetched **2026-12-05 03:20:18Z**, **4 in the trailing 7 days**. The earlier curl's single item (pubDate 2026-12-02) has since been joined by the 2026-12-04 item and the window stayed at 2 — i.e. one new item in, one old item out, window unchanged. That is the keyhole: a fixed 2-slot window on a source that does emit new items.
- The `MARKETPULSE VERDICT` is therefore **keyhole** (window ≤ 2, persistently), supported by the DB leg for turnover over days, and explicitly **not** "normal-window". The keyhole hypothesis is **not** dead: no sample carried 10+ items.

## Control comparison (same samples)

- **ForexLive** — healthy wire. Window also happens to be capped at **25 items**, but it turns over: the newest pubDate advanced across every sample (`08:08:23Z` → `21:55:45Z` → `22:34:15Z`) and the newest GUID changed each time, at 68 items/7d. A bounded window is fine when items actually flow through it.
- **RBA Media Releases** — legitimately sparse official. Also a tiny window (**1 item**, 2205 bytes, byte-identical across samples), but the newest pubDate (`2026-11-05T23:45:00Z`) and GUID never move, **0 new items in the trailing 7 days**, and its `cadence-class` is `low-frequency-official`. Its feed lists many releases; it just publishes rarely, so a near-empty window is expected and not a fault.
- **Why the rule fires on MarketPulse and not RBA:** both have a tiny window, so *window size alone cannot separate them*. The discriminator is **new items still arriving** (and the cadence class). MarketPulse added 4 items in the trailing 7 days while its window stayed at 2 — the sliver is hiding fresh content. RBA added **0** in 7 days and is explicitly low-frequency-official — its sliver is the whole story. ForexLive never qualifies: window 25, well above the threshold.

## PROPOSED RULE

State exactly:

- **Signal:** per-fetch **feed window size** = the number of entries in the fetched document (`List<SyndEntry> entries` right after `parse(result.content())`, or equivalently the `<item>`/`<entry>` count in the body). This is the quantity the implementation will have to **persist per source** — `SourceHealthDetail` has no such field today and the poller currently discards `entries.size()`. The rule should evaluate the **maximum** window size seen over a trailing observation window (proposed 7 days), not a single sample, so a momentary small fetch does not trigger it.
- **Threshold:** `max(document window size) <= 2 items` over the trailing 7 days, **and** `>= 1 new item ingested` in the same 7 days, **and** `cadence-class != low-frequency-official`.
    - Derivation from the probe: MarketPulse max = **2** on every sample (the tightest bound that covers all observed MarketPulse documents); ForexLive = 25 (excluded); RBA = 1 (would pass the size test, excluded by the "new items arriving" and cadence clauses). Do not pre-fix a larger number without new evidence; if a future probe sees MarketPulse at 3, revisit the bound.
- **Points:** **15**, the same weight as `SUCCESS_STALE` (`SourceScorecardCalculator.java:61`). Reasoning: this is a content-integrity defect comparable to a stale success — the source is reachable and producing items but the poller can only ever see a sliver of them — and it should dock the score meaningfully without the 25/40/100 penalties reserved for stale-content, degraded, or blocked sources.
- **Predicted fire-list:** **MarketPulse** (confirmed: window ≤ 2 with fresh items). **RBA** excluded (0 new items/7d, low-frequency-official). **ForexLive** excluded (window 25). Other low-volume sources in the DB leg (Bank of Canada 1, Der Spiegel 1, Federal Reserve 2, Statistics Canada Labour 2, SNB 4, Statistics Canada CPI 5, Bank of England 6, Statistics Canada Economic Accounts 7) **cannot be classified from ingest counts alone** — ingestion count is not a proxy for window size, and several may legitimately have normal windows with low publish cadence. **Caveat:** the full fire-list can only be computed once the per-fetch window size is persisted for all sources; STEP 2 only measured the three named feeds.

## Scope boundary

This job **implements nothing**. No file under `src/` was changed; there is no code commit. The `SourceScorecardCalculator`/`SourceHealthDetail`/`ScorecardDeductionRule` code is untouched. The deduction (`ScorecardDeductionRule` member + `SourceHealthDetail` field + poller persistence of the window size + calculator branch + tests) lands in a **follow-up order after this rule is approved**.

## Verification

No code changes, so no suite run is required. Branch state before push:

```
$ git status --porcelain
$ git log --oneline -2
<report sha> Add sparse-window probe report
558f5ac Merge feed-content-guard: refuse non-feed documents, record WRONG_CONTENT
```

Exactly one commit (this report) on top of `558f5ac`; working tree otherwise clean. The probe XML and `probe.log` live only in `/tmp/sparse-probe` and are deliberately **not** committed.

## HOLD

HOLD — no merge without grading. Pushed as `sparse-window-probe`. STOP after the report commit; awaiting rule approval and a follow-up implementation order.
