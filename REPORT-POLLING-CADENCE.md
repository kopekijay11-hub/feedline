# Report — Per-class polling cadence (trading step 8)

## Verdict

```
BASE: 3df72a240926a91a87062caf4594c87a31bddd7c verified
CODE SHA: ec6f21aea7acb347a16357bae80596b31318d279
REPORT SHA: this commit (parent = ec6f21aea7acb347a16357bae80596b31318d279)
VERIFY: 339 run, 0 failures, 0 errors, SpotBugs 0 — BUILD SUCCESS
CADENCE: 60s 13 sources, 300s 34, 3600s 4; polls/hour 3060 → 1192 (derived)
SPOT CHECK GATE: health UP, trading fresh, skipped-not-due in cycle log (operator check after relaunch)
```

Branch `polling-cadence`, cut from `origin/main` = `3df72a2409` (the lag-measurement
merge on top of `c119270323`). No source added or removed; no robots/User-Agent
change; backoff behaviour unchanged.

## Precedence ruling (operator amendment)

The order's class-vs-category overlap was put to the operator before
implementing. Ruling:

- Cadence class wins over category, **except** these stay at the trading
  interval (60 s) regardless of class:
  1. all seven release-calendar officials (Fed, BoC, ECB, BoE, BoJ, SNB, RBA);
  2. ForexLive and Benzinga (live trading wires whose class does not reflect
     their publish rate).
- Everything else follows the order as written.

The operator's expected counts were `60s 13, 300s 34, 3600s 4` and
`3060 → 1192` polls/hour. The Step 0 table below produces exactly those
numbers, so no STOP was needed.

## What shipped (code commit `ec6f21aea7acb347a16357bae80596b31318d279`)

- `config/FeedProperties`:
  - new `Cadence` block (`feed.cadence.*`): `trading`, `general`, `daily`,
    `low-frequency-official`, `release-calendar-official`, `fast-sources`;
    intervals are clamped positive, design values are the defaults.
  - `Source.cadenceClass` now starts unset instead of `"daily"`, and
    `Source.hasDeclaredCadenceClass()` distinguishes a declared class from the
    default. `getCadenceClass()` still resolves to `"daily"` when unset, so the
    content-freshness behaviour (7 d vs 35 d) is unchanged.
- `service/PollCadence` (new): resolves a source's interval by the ruling's
  precedence and decides due-ness (`lastAttempt == null`, first cycle, or
  `now − lastAttempt >= interval`).
- `service/ReleaseCalendarService` (new): server-side membership of
  `static/release-calendar.json` (the seven officials), mirroring
  `SourceCategoryService`.
- `repository/FeedSourceRepository.claimByIds` (new native query): atomically
  leases exactly the ids judged due, with the same
  `FOR UPDATE SKIP LOCKED` + lease/backoff guards as the existing claim. The
  existing `claimDueSourcesAtomic`, `findClaimable` and `claimLease` remain in
  place (no cleanup deletion).
- `service/FeedPollerService`:
  - `claimDueSourcesWithStats(now, firstCycle)`: snapshot the registry
    (`findAll`), skip disabled/leased/backed-off rows, split due vs not-due by
    `PollCadence`, then claim the due ids atomically. Not-due rows get no
    lease, no `last_attempt_at` stamp and no health change.
  - One-shot `startupCatchUp` flag: the first cycle after startup polls
    everything (catch-up), later cycles honour cadence.
  - Backoff still wins when longer: `next_poll_at` is checked before cadence
    in both the claim path and the configured-sources fallback.
  - Every cycle logs `N sources polled, M skipped (not due), K items saved`.
  - `PollCadence` is injected through an optional setter, so direct
    constructions (unit tests, the two-poller harness) keep the old
    poll-everything behaviour.

### Design consequence: health staleness interval

`SourceHealthService.healthFor` computes staleness as "two poll intervals". It
now uses the source's own cadence interval (and reports that interval as
`pollIntervalSeconds`) instead of the global 60 s. The state machine
(UNKNOWN/UP/DEGRADED/BACKOFF/DISABLED) is unchanged; only the interval it is
measured against is per-source. Without this, a 300 s or 3600 s source would be
DEGRADED for most of every cycle and the "health UP" delivery gate could never
pass. This is stated here because it is a change outside the poller itself.

## Step 0 findings (re-verified at `3df72a2409`)

| Premise | Result |
|---|---|
| Poll delay currently global: `feed.poll-delay 60000` | Verified: `application.yml` `poll-delay: "60000"`, consumed by `@Scheduled(fixedDelayString = "${feed.poll-delay:60s}")` |
| Cadence classes `daily` / `low-frequency-official` exist in config | Verified: 10 sources declare `daily`, RBA declares `low-frequency-official` |
| Category map in `static/categories.json`; Official Releases = Fed + BoC only | Verified: 51 entries, only Federal Reserve and Bank of Canada map to Official Releases |
| Seven officials named in `static/release-calendar.json` | Verified: Fed, BoC, ECB, BoE, BoJ, SNB, RBA |
| Suite baseline 335 green at the lag-measurement tip | Verified from the tip's surefire reports: 335 run, 0 failures, 0 errors, 0 skipped |
| Scheduler mechanics: how poll cycles select due sources | Verified from source: `pollOnce()` runs every `poll-delay`; the lease path (`claimDueSourcesAtomic`) selected enabled, unleased/unexpired, non-backed-off rows and stamped `last_attempt_at`; an empty result fell through to the configured-sources loop |
| Per-source last-poll state available for due checks | Verified: `feed_sources.last_attempt_at` (persisted), `next_poll_at` (backoff), `lease_owner`/`lease_until` |

The scheduler can express per-source due times without restructuring: the due
set is computed from the persisted `last_attempt_at` and the existing lease
claim is reused with an id filter.

## Step 0 source → interval table

Config values: trading/release-calendar-official 60 s, general 300 s,
daily/low-frequency-official 3600 s, fast-sources = ForexLive, Benzinga.
All 51 configured sources are listed; counts are `13 / 34 / 4`.

### 60 s (13)

| Source | Category | Declared class |
|---|---|---|
| Bloomberg Markets | Trading | — |
| Investing.com News | Trading | — |
| FXStreet News | Trading | — |
| Federal Reserve Press Releases | Official Releases | — |
| Bank of Canada Press Releases | Official Releases | — |
| CNBC Top News | Trading | — |
| ECB Press Releases | Trading | daily (calendar exception) |
| Bank of England News | Trading | daily (calendar exception) |
| Bank of Japan News | Trading | daily (calendar exception) |
| SNB News | Trading | daily (calendar exception) |
| ForexLive | Trading | daily (fast-source exception) |
| RBA Media Releases | Trading | low-frequency-official (calendar exception) |
| Benzinga | Trading | daily (fast-source exception) |

### 300 s (34)

BBC News World, AP via Flipboard, Al Jazeera English, The Guardian,
Euronews, France 24 English, Africanews, Anadolu Agency, DW English,
Yahoo News Top Stories (World); The Globe and Mail, CTV News, Global News,
Radio-Canada (Canada); New York Times, Washington Post, NPR, Los Angeles Times
(United States); Sky News, The Independent, Le Monde English, Der Spiegel
English, Tagesschau, ANSA, RTÉ News (Europe); ABC Australia, Sydney Morning
Herald, The Hindu, Times of India, South China Morning Post, The Straits Times,
Yonhap (Asia-Pacific); The Verge (Technology); Amazon News (Company News).

### 3600 s (4)

| Source | Category | Declared class |
|---|---|---|
| MarketPulse | Trading | daily |
| Statistics Canada Prices/CPI | Trading | daily |
| Statistics Canada Labour | Trading | daily |
| Statistics Canada Economic Accounts | Trading | daily |

## Expected load (derived)

- Before: 51 sources polled every 60 s cycle = 51 × 60 = **3060 polls/hour**.
- After: 13 × 60 + 34 × 12 + 4 × 1 = 780 + 408 + 4 = **1192 polls/hour**
  (a 3600 s source is polled once an hour, a 300 s source every fifth cycle).
- The scheduler cycle itself is unchanged at 60 s (`feed.poll-delay`).

## Tests

Four new tests in `service/PollingCadenceTest` (suite 335 → 339):

1. `generalSourceSkippedBefore300SecondsAndPolledAfter` — World source is not
   due at 299 s and is due at 301 s.
2. `tradingSourcePolledAt60Seconds` — Trading source is not due at 59 s, due at
   61 s; ForexLive stays 60 s despite its `daily` class.
3. `releaseCalendarOfficialStays60SecondsDespiteLowFrequencyClass` — RBA is
   60 s with `low-frequency-official`; MarketPulse (daily, no exception) is
   3600 s.
4. `startupCatchUpMakesEverySourceDueOnFirstCycle` — a source attempted 1 s ago
   is due with the first-cycle flag and not due without it.

Sanctioned updates (existing tests): one line in `SchedulerInvokesPollerTest`
adds `feed.cadence.trading=100ms`. Its 200 ms scheduler cycle otherwise sees its
single stub source skipped for 60 s after the startup cycle, and the test's
"fetch happened" wait times out. No assertion changed.

## Verify output

`mvn clean verify` on the code commit:

```
Tests run: 339, Failures: 0, Errors: 0, Skipped: 0
BugInstance size is 0
Error size is 0
No errors/warnings found
BUILD SUCCESS
```

Surefire logged its usual "kill self fork JVM" message on the real-Kafka test;
the suite still reported 339/0/0/0 and the build succeeded.

## Resource envelope

One heavy process at a time: targeted runs and the full `mvn clean verify`
were run sequentially, never concurrently.

`free -h` after the verify build:

```
               total        used        free      shared  buff/cache   available
Mem:            14Gi       8.3Gi       4.5Gi       812Mi       3.3Gi       6.7Gi
Swap:           15Gi       4.3Gi        11Gi
```

## Delivery gate

HOLD — no merge without grading. After merge + relaunch, the operator confirms:
health UP, trading sources still fresh, and the cycle log shows
`N sources polled, M skipped (not due)`.

Branch pushed as `polling-cadence`.
