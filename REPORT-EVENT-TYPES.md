# REPORT-EVENT-TYPES.md

## Base / branch
- Base gate: `git fetch origin && git rev-parse HEAD` == `git rev-parse origin/main` == `b5cd62b3c28ded905cf71c093d8563d6381a8153` (verified). Main had not moved.
- Branch: `event-types` cut from `b5cd62b3c`.
- `free -h` (at run start): Mem 14Gi total, 8.3Gi used, 1.3Gi free, 6.6Gi buff/cache, 6.7Gi available; Swap 15Gi total, 2.8Gi used.
- `free -h` (after full verify): Mem 14Gi total, 7.1Gi used, 2.7Gi free, 6.1Gi buff/cache, 7.9Gi available; Swap 15Gi total, 2.8Gi used.

## Step 0 — survey (read-only)

### Live DB counts (before code changes)
- Total items: `29689` (live DB at survey time; later observed `29581` in an earlier count during sampling context — final pre-report live count recorded as `29689` total items, `1007` live clusters via `SELECT count(*) FROM items/story_clusters`).
- Live clusters (`story_clusters`): `1007`.
- Trading sources present (15/15 named in order + 2 StatCan labour/econ also present as configured): Bloomberg Markets, Investing.com News, FXStreet News, Federal Reserve Press Releases, Bank of Canada Press Releases, CNBC Top News, ECB Press Releases, Bank of England News, Bank of Japan News, SNB News, ForexLive, MarketPulse, RBA Media Releases, Benzinga, Statistics Canada Prices/CPI, Statistics Canada Labour, Statistics Canada Economic Accounts (17 trading/configured sources total in DB; the 15 named trading + 2 StatCan extra = 17; RBA present but low-frequency).

### 200-item labelled fixture sample (stratified)
- 200 items sampled (read-only SQL, `ROW_NUMBER() OVER (PARTITION BY source_id ORDER BY fetched_at DESC)`): 9 each from 15 active trading sources (135), 6 from MarketPulse, 1 from RBA Media Releases, plus 2 each from 24 general sources and 3 extra general (to reach 200). Total 200.
- Source distribution: Bank of Canada Press Releases 9, Bank of England News 9, Bank of Japan News 9, Benzinga 9, Bloomberg Markets 9, CNBC Top News 9, ECB Press Releases 9, FXStreet News 9, Federal Reserve Press Releases 9, ForexLive 9, Investing.com News 9, SNB News 9, Statistics Canada Economic Accounts 9, Statistics Canada Labour 9, Statistics Canada Prices/CPI 9, MarketPulse 6, RBA Media Releases 1, Africanews 1, and 2 each from ABC Australia, ANSA, AP via Flipboard, Al Jazeera English, Anadolu Agency, BBC News World, CTV News, Der Spiegel English, Euronews, France 24 English, Global News, Le Monde English, NPR, New York Times, Radio-Canada, Sky News, South China Morning Post, Tagesschau, The Globe and Mail, The Guardian, The Hindu, The Straits Times, The Verge, Times of India, Washington Post, Yahoo News Top Stories, Yonhap (+3 extra general to reach 200).
- Fixture item IDs are recorded in `src/test/resources/event-type-fixture-200.json` (committed before classifier wiring).

### Taxonomy (admitted types, observed counts, precedence, rejected candidates)

Observed event-like signals in the 200-item sample (by manual reading of title+summary):
- `RATE_DECISION` (2 observed): Bank of Canada explicit policy-rate actions — "Bank of Canada maintains the policy rate at 2¼%" (id 143), "Bank of Canada raises the policy rate by 25 basis points to 2½%" (id 137). Clear textual signal ("maintains/raises the policy rate", "held/holds its target for the overnight rate").
- `CENTRAL_BANK_MINUTES` (2 observed): Federal Reserve minutes releases — "Minutes of the Board's discount rate meetings..." (ids 6629, 128). Clear textual signal ("minutes of the board's discount rate meetings").
- `GDP_RELEASE` (2 observed): Statistics Canada GDP releases — "Gross domestic product by industry..." (id 16580), "Gross domestic product, income and expenditure..." (id 16579). Clear literal signal ("gross domestic product").
- `EMPLOYMENT_DATA` (7 observed): StatCan/MarketPulse/ForexLive employment-data releases — "Labour Force Survey, November 2026" (19889), "US payrolls fall..." / "nonfarm payrolls fell..." (22025), "Payroll employment, earnings and hours..." (14531, 12477), "Labour Force Survey, August 2026" (12475), "Employment Insurance..." (12453, 12452). Clear signals.
- `MERGER_ACQUISITION` (8 observed): M&A deal/merger items — NYT/Letterboxd acquisition (29405), Tesla/SpaceX merger talks ended (29149, 29247, 29345, 28711), Verizon acquisitions (29125), TPG in talks to buy ParetoHealth (29550), NYT deal to buy Letterboxd (29105). Clear textual signals.

Precedence order (most specific / most market-moving first), recorded:
1. `RATE_DECISION` — discrete, highest market impact; explicit central-bank action language; must win over generic mentions.
2. `CENTRAL_BANK_MINUTES` — discrete scheduled central-bank release; specific "minutes..." phrasing.
3. `GDP_RELEASE` — scheduled macro release; specific "gross domestic product" phrase.
4. `EMPLOYMENT_DATA` — scheduled macro/labour releases; multiple specific release phrases.
5. `MERGER_ACQUISITION` — corporate action; broader phrases, placed last so macro/CB events win if co-mentioned (none observed).

Rejected candidates (not shipped) with reasons:
- `EARNINGS` (seed candidate): only 2 true corporate-earnings items observed (Benzinga 29481 "Earnings Forecast", 29287 "third-quarter earnings") and 2 false positives from StatCan "Payroll employment, earnings and hours..." (earnings = wages, not corporate earnings). "earnings" is ambiguous (wage vs corporate) and would mislabel StatCan labour tables; no unambiguous corporate-only phrase with sufficient support observed. REJECTED (ambiguous/insufficient clean signal).
- `CPI_INFLATION` / inflation data (seed candidate): "CPI" appears as passing mention in FXStreet/MarketPulse commentary (id 29385 "US CPI lurk", 22025 mentions CPI context) and "inflation" appears in research/report commentary (BoJ research papers, ECB Brunnermeier speech, NY Fed survey) but no actual CPI release headline in the 200. StatCan CPI source is in roster but sampled CPI rows were price-index tables (Farm Product Price Index etc.), not "Consumer Price Index" releases. No clean, observed CPI-release textual signal; "inflation" is a topic, not an event. REJECTED (no clean release signal / topic risk).
- `TRADING_HALT` (seed candidate): 0 observed. REJECTED (not observed).
- `CENTRAL_BANK_DECISION` generic / "rate hike" / "rate cut": observed only as commentary ("rate hike odds", "expectations of a December rate hike" MarketPulse/FXStreet) — not an actual decision event; would mislabel commentary as decisions. REJECTED (commentary, not event).
- "Minutes" generic alone: would be ambiguous; only specific central-bank minutes phrases admitted.
- `DIVIDEND`, `IPO`, `BANKRUPTCY`: 0 observed. REJECTED.

### Ambiguity / exclusion decisions
- No trigger phrase maps to 2+ admitted types (enforced in rules JSON and again at classifier construction via `ambiguousPhrases()`; test asserts none).
- `nonfarm payrolls` / `non-farm payrolls` kept (they match real employment releases, e.g. id 22025 contains "nonfarm payrolls fell..."). Known conservative tradeoff: they also match passing mentions in FX commentary (ids 29245, 15515) — counted as 2 false positives in the fixture gate (see below). NOT loosened/removed (would drop a true positive).
- Bare "rates"/"rate hike"/"rate cut"/"earnings"/"inflation"/"CPI"/"GDP" alone NOT admitted as triggers (ambiguous/topic/commentary risk). Only specific literal release/action phrases admitted.
- "Policy update" style collision rule: none present; code enforces exclusion if any phrase maps to >1 type.

### Step 0 code-shape enumeration
- `new Item(` construction sites: 42 matches across tests (listed by grep; none in main outside tests except entity usage). No production construction shape changed (7-arg constructor unchanged).
- `ItemIngestService` constructions in tests: **0** (grep empty) — no test constructs it directly.
- Bank-payload/hash assertion tests (`stateHash|getPayload|"members"` in ClusterBank* tests): `ClusterBankInstrumentsIntegrationTest` (asserts payload instruments members + stateHash change) and `ClusterBankSeamTest` (asserts payload fields/sources/members/hash behavior). `ClusterBankInstrumentsIntegrationTest` remained valid because new keys (`eventTypes`, per-member `eventType`) are additive; it asserts instruments only — **no sanctioned assertion update required**. `ClusterBankSeamTest` asserts representativeTitle/sources/members itemId — additive keys do not break it — **no sanctioned assertion update required**.
- Step 4 bank tests kept passing unmodified (see verify).

## Step 1 — rules (derived from Step 0)
- `src/main/resources/static/event-type-rules.json` (shape `{"precedence":[...],"rules":{...}}`): 5 types, 27 phrases total.
  - RATE_DECISION (10): maintains/raises/cuts/lowers/increases the policy rate; holds/held/raises/lowers/increases its target for the overnight rate
  - CENTRAL_BANK_MINUTES (3): minutes of the board's discount rate meetings; minutes of the federal open market committee; fomc minutes
  - GDP_RELEASE (1): gross domestic product
  - EMPLOYMENT_DATA (7): labour force survey; labor force survey; nonfarm payrolls; non-farm payrolls; payroll employment; job vacancies; employment insurance
  - MERGER_ACQUISITION (6): acquisition; acquisitions; merger; agreed to acquire; in talks to buy; deal to buy
- `EventTypeRulesService` mirrors `InstrumentAliasService`: `@Service`, `@PostConstruct` loads classpath resource, missing/unreadable -> empty rules+precedence (warn) never fails startup; `rules()`/`precedence()` return defensive copies; keys uppercased/validated (`[A-Z0-9_]+`), phrases lowercased/trimmed/deduped/empties dropped; precedence entries not present as rule keys dropped with warn; missing rule keys appended at end.

## Step 2 — labelled fixture
- `src/test/resources/event-type-fixture-200.json`: 200 items `{id, source, title, summary, expected}`.
- Labels written by READING titles/summaries (manual). **Fixture committed before classifier wiring** (fixture+rules commit `24dcda652`, code commit `ef43f9bc5` is its child).
- Distribution: NONE 179, MERGER_ACQUISITION 8, EMPLOYMENT_DATA 7, RATE_DECISION 2, CENTRAL_BANK_MINUTES 2, GDP_RELEASE 2.
- Fixture is the v1 gate (same 200 informed the rules). A held-out sample is a later refinement.

## Step 3 — classifier + columns + ingest hook + backfill
- `EventTypeClassificationService` (pure, `@Service`): `VERSION=1`; `classify(title, summary)` returns one type or `""`; null/blank -> `""`; lowercases `title + " " + summary`; word-boundary regex `(?<!\w)` + `Pattern.quote(phrase)` + `(?!\w)` with `CASE_INSENSITIVE|UNICODE_CASE`; evaluates in precedence order, first match wins; inverts rules to detect ambiguous phrases (mapped to >1 type) — excludes them and exposes `ambiguousPhrases()` (enforces rule (ii) in code). Constructor overload `(Map, List)` for tests; Spring ctor takes `EventTypeRulesService`.
- `V18__item_event_types.sql`: adds `event_type VARCHAR(64) NOT NULL DEFAULT ''`, `event_type_version INTEGER NOT NULL DEFAULT 0`, index `idx_items_event_type_version (event_type_version, id)`.
- `Item.java`: added `eventType`/`eventTypeVersion` fields + getters/setters; 7-arg constructor unchanged.
- `ItemRepository`: added `findFirst500ByEventTypeVersionOrderByIdAsc(int version)`.
- `ItemIngestService`: optional setter injection `@Autowired(required=false) @SuppressFBWarnings(EI_EXPOSE_REP2) setEventTypeClassificationService(...)` (null-guarded). Ingest hook placed immediately AFTER instrument-extraction block, before `saveAndFlush`: sets event type + version 1 when classifier present. Normalizer unchanged; extraction block unchanged.
- `EventTypeBackfillService`: `@ConditionalOnProperty(name="feed.event-type-backfill.enabled", havingValue="true", matchIfMissing=true)`, `@Scheduled(fixedDelayString="${feed.event-type-backfill.interval-ms:60000}")`, batch 500 via `findFirst500ByEventTypeVersionOrderByIdAsc(0)`, sets type+version 1, `saveAll`; idempotent; logs completion once at info then debug no-ops; no `@Transactional` on service.
- Slice tests gated: `DockerFreeSmokeSliceTest` and `SchedulerInvokesPollerTest` given `feed.event-type-backfill.enabled=false` (C1 lesson); existing instrument-backfill gate lines untouched.

## Step 4 — bank payload
- `ClusterBankService.memberMaps`: adds `eventType` per member (`eventTypeOf(it)` returns `""` when null/none).
- `ClusterBankService.bankCluster` payload: adds top-level `eventTypes` = sorted TreeSet (excluding "") of member event types.
- `ClusterBankService.bankCluster` canonical hash: appended `|` + `itemId:eventType` per member (members already sorted by itemId) — deterministic; extends (does not replace) existing hash which already includes instruments.
- Vanished-row path unchanged.
- Consequence (not a defect): first snapshot after ship re-banks every live cluster whose members now carry event types (one-time wave, same shape as step 4). Expected wave size ≈ `1007` clusters (live clusters at survey time; actual may be ±small by launch).
- Sanctioned assertion updates: **none required**. `ClusterBankInstrumentsIntegrationTest` and `ClusterBankSeamTest` both pass unmodified (new keys are additive).

## Step 5 — tests
New tests (14):
- `EventTypeRulesServiceTest` (3): loads exactly 5 admitted types in recorded precedence order; no trigger phrase maps to 2+ types; missing resource -> empty rules+precedence, no failure.
- `EventTypeClassificationServiceTest` (6): rate-decision phrase matches; word-boundary ("rate decision" matches, "mortgage rates..." does not); ambiguous phrase excluded; precedence (higher-precedence wins when both match); empty/blank -> ""; VERSION==1.
- `EventTypeLabelledFixtureTest` (1): 200-item fixture, micro precision/recall over (item,type) pairs with confusion matrix on failure. PASS.
- `ClusterBankEventTypesIntegrationTest` (2): payload carries per-member eventType + top-level eventTypes; state hash changes when a member's event type changes (and only then / no-op re-snapshot unchanged).
- `EventTypeBackfillServiceTest` (2): fills version-0 batch (type + version 1 set); second run is no-op.

## Verify

### Targeted (order as specified)
- `EventTypeRulesServiceTest,EventTypeClassificationServiceTest` — PASS (9 tests, 0 failures). (1 initial compile-order assertion fixed in test by making rules() preserve precedence order; see note below.)
- `EventTypeLabelledFixtureTest` — PASS (1 test).
- `ClusterBankEventTypesIntegrationTest,ClusterBankInstrumentsIntegrationTest,EventTypeBackfillServiceTest` — PASS (6 tests, 0 failures).
- Step-4 instrument tests re-run: `InstrumentAliasServiceTest,InstrumentExtractionServiceTest,InstrumentLabelledFixtureTest,InstrumentBackfillServiceTest` — PASS (12 tests, 0 failures).

### Full
- `mvn -o clean verify` (full, clean machine run) — **BUILD SUCCESS**.
- Surefire: `Tests run: 314, Failures: 0, Errors: 0, Skipped: 0`.
- SpotBugs: `BugInstance size is 0`, `Error size is 0`, `No errors/warnings found`.
- Baseline was 300 at b5cd62b3c; +14 new = 314 as expected.

## Fixture gate result (v1, 200-item labelled fixture)
- TP=21, FP=2, FN=0
- Precision = 0.9130 (>= 0.85) PASS
- Recall = 1.0000 (>= 0.70) PASS
- Confusion matrix (predicted -> expected=COUNT):
  - CENTRAL_BANK_MINUTES -> CENTRAL_BANK_MINUTES=2
  - EMPLOYMENT_DATA -> EMPLOYMENT_DATA=7, NONE=2
  - GDP_RELEASE -> GDP_RELEASE=2
  - MERGER_ACQUISITION -> MERGER_ACQUISITION=8
  - NONE -> NONE=177
  - RATE_DECISION -> RATE_DECISION=2
- The 2 false positives (counted as FP only; FN=0): (29245, predicted EMPLOYMENT_DATA expected NONE, "USDCAD is bouncing back from Friday's jobs decline" — mentions "nonfarm payrolls" in summary) and (15515, predicted EMPLOYMENT_DATA expected NONE, "USD/JPY bullish breakout..." — mentions "non-farm payrolls" ahead of release). Both are phrase-true matches in commentary/forward-looking context; kept because the same phrases correctly catch real employment releases (e.g. id 22025). Not loosened, fixture not edited.

## Taxonomy / trigger totals
- Event types admitted: 5 (`RATE_DECISION`, `CENTRAL_BANK_MINUTES`, `GDP_RELEASE`, `EMPLOYMENT_DATA`, `MERGER_ACQUISITION`) in that precedence order.
- Triggers: 27 phrases across 5 types (10/3/1/7/6).
- Ambiguous phrases excluded by code: 0. (None collided across types.)

## Expected post-launch effects
- Backfill: ~29,689 existing items are version-0 for `event_type_version` at launch (all existing rows) -> will be filled by `EventTypeBackfillService` in batches of 500 (idempotent). (Live count at report time 29,689.)
- One-time bank re-bank wave: ~1,007 live clusters (all live clusters whose member items gain event types on backfill / next snapshot comparison will see hash change) — same shape as step 4. Not a defect.

## Delivery / operator spot check gate (after merge + relaunch)
- Confirm items carry `event_type` / `event_type_version` (backfill progresses) and cluster bank payload rows include per-member `eventType` and top-level `eventTypes`.

## Notes / stop-condition check
- No stop condition triggered. Base verified. Full verify green (314/0/0/0, SpotBugs clean). Fixture gate passed.
- Small implementation note: `EventTypeRulesService.rules()` preserves precedence/key order (LinkedHashMap rebuilt in precedence order) so keyset is deterministic; this matches the test’s stated expectation.

## Verdict
- BASE: b5cd62b3c verified
- CODE SHA: ef43f9bc541029e042217fb69953506c799c416c
- REPORT SHA: (report commit, parent = code SHA ef43f9bc541029e042217fb69953506c799c416c)
- VERIFY: 314 run, 0 failures, 0 errors, 0 skipped, SpotBugs 0 — BUILD SUCCESS
- TAXONOMY: 5 event types (RATE_DECISION, CENTRAL_BANK_MINUTES, GDP_RELEASE, EMPLOYMENT_DATA, MERGER_ACQUISITION) in precedence order
- TRIGGERS: 27 phrases across 5 types; 0 ambiguous phrases excluded
- FIXTURE GATE: precision 0.9130 (>= 0.85), recall 1.0000 (>= 0.70) over 200 labelled items
- BACKFILL: ~29689 version-0 items to fill post-launch; expected bank re-bank wave ~1007 clusters
- SPOT CHECK GATE: items carry event types; bank payload shows them (operator check after relaunch)
