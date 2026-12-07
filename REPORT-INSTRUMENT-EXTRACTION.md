# REPORT — Instrument Extraction (trading step 4)

## Verdict lines (quoted)

- BASE: b922efa verified / moved (state tip)
- CODE SHA: 20f7650c26e1095c58c083aea761beb256e4dff0
- REPORT SHA: this commit (parent = 20f7650c26e1095c58c083aea761beb256e4dff0; one-line correction of the REPORT SHA line — extraction evidence and verdicts unchanged)
- VERIFY: 300 run, 0 failures, 0 errors, SpotBugs 0 — BUILD SUCCESS
- VOCABULARY: 39 canonical symbols from /home/joshua/orbitalgo/config/symbols.json (sha 92f279cf895b45e3f85e48cccd234e07760967f36f55a42e8bc5ec0d4363aaec)
- ALIASES: 128 forms across 39 symbols; 0 ambiguous forms excluded
- FIXTURE GATE: precision 1.0000 (>= 0.90), recall 0.8485 (>= 0.70) over 200 labelled items
- BACKFILL: 28817 version-0 items to fill post-launch; expected bank re-bank wave ~971 clusters
- SPOT CHECK GATE: items carry instruments; bank payload shows them (operator check after relaunch)

## Base gate

- `git fetch origin && git rev-parse HEAD` == `git rev-parse origin/main` == `b922efa8a69c426595caaba6916dbfa690912c22` ("Merge dashboard-eastern-time: dashboard times in Eastern (America/Toronto)").
- `free -h` at job start: `Mem: 14Gi total, 7.5Gi used, 2.2Gi free, 1.1Gi shared, 6.7Gi buff/cache, 7.5Gi available; Swap: 15Gi total, 2.7Gi used`.
- Branch: `instrument-extraction`, cut from b922efa.

## Step 0 — survey (read-only)

### Vocabulary
- Source: `/home/joshua/orbitalgo/config/symbols.json` (present; `~/orbitalgo-core/config/symbols.json` absent).
- SHA-256: `92f279cf895b45e3f85e48cccd234e07760967f36f55a42e8bc5ec0d4363aaec`
- Count: 39. No XA* symbols. All uppercase CMC-style tickers.
- Full list (39): AUDCAD, AUDUSD, CADCHF, CADJPY, CADNOK, CADSEK, COPPER, CORN, EURCAD, EURUSD, FEEDBEEF, GASOLINE, GBPCAD, GBPUSD, GER40, GOLD, HEATOIL, JPN225, LEANHOGS, LIVEBEEF, LSGOIL, NDAQ100, NZDCAD, NZDUSD, PALLADIUM, PLATINUM, SILVER, SOYBEAN, SPX500, UK100, UKOIL, US2000, US30, USDCAD, USDCHF, USDJPY, USNATGAS, USOIL, WHEAT

### Sample (200 labelled fixture rows)
- 200 items sampled read-only from live DB (stratified: up to 10 most-recent per Trading source + 2 per enabled non-trading source, then topped to 200 with recent enabled general items). 187 before top-up, 200 final.
- Trading sources in sample (by category=Trading, 15 sources): Bank of England News (10), Bank of Japan News (10), Benzinga (10), Bloomberg Markets (10), CNBC Top News (10), ECB Press Releases (10), FXStreet News (10), ForexLive (10), Investing.com News (10), SNB News (10), Statistics Canada Economic Accounts (10), Statistics Canada Labour (10), Statistics Canada Prices/CPI (10), MarketPulse (6), RBA Media Releases (1). General slice: 50 items across enabled non-trading sources.
- Fixture item IDs recorded in `src/test/resources/instrument-fixture-200.json` (committed before wiring extractor to it).

### Code / test enumeration
- `new Item(` construction sites: none in production code; `Item` constructed in tests and in normalizer/service paths (no constructor change required; 7-arg ctor unchanged).
- `ItemIngestService` constructions in tests: none found by grep (`new ItemIngestService(`) — all tests use Spring wiring / existing mocks; the new optional setter injection (`@Autowired(required=false) setInstrumentExtractionService`) keeps hand-built/wired contexts safe (null-guarded).
- Bank payload / state-hash assertions: `ClusterBankSnapshotIntegrationTest` asserts payload contains source names (`Alpha Wire`/`Beta Wire`) — unaffected (payload still contains them; new `instruments` key added). `ClusterBankSeamTest` asserts `members.itemId` and sources/categories content — unaffected. `FeedlineLifecycleE2ETest` reads payload for outbox/admin checks — unaffected. No existing test asserted exact payload JSON or exact state-hash string values; no sanctioned hash-literal rewrites needed.
- Live counts (read-only psql): items=28817, story_clusters=971, cluster_bank_versions=1310.

### Read (exact current text reviewed before edits)
- `domain/Item.java`, `service/ItemIngestService.java` (ingest hook point before `saveAndFlush`), `service/ClusterBankService.java` (`bankCluster`/`memberMaps`/hash), `resources/db/migration/V16__fetch_windows.sql`, `service/SearchExpansionService.java` (resource-loader pattern), `service/FetchWindowCleanupService.java` (scheduled-service pattern), `repository/ItemRepository.java`, `config/FeedProperties.java`.

## Step 1 — alias map

- New `src/main/resources/static/instrument-aliases.json`: flat map, 39 canonical keys (exactly the vocabulary), values = admitted lowercase surface forms. Total 128 forms.
- New `InstrumentAliasService` (`@Service`, mirrors `SearchExpansionService`): `@PostConstruct` loads classpath resource; missing resource => warn + empty map, never fails startup; `aliases()` returns defensive copy. Keys normalized to uppercase canonical; non-canonical keys skipped with warn; values lowercased/trimmed/deduped/empties dropped.
- Decision table (applied to survey; recorded):
  - (i) standard English names / observed-safe forms admitted: gold/silver/copper/corn/wheat/soybean(s)/palladium/platinum/gasoline/rbob gasoline/rbob/heating oil/natural gas/natgas/nat gas/henry hub/wti/wti crude/us crude/brent/brent crude/uk crude/gasoil/low sulfur gasoil/low sulphur gasoil/S&P 500/S&P500/SP500/US500/SPX/DJIA/Dow30/Dow 30/Russell 2000/Russell2000/Nasdaq 100/Nasdaq100/Nasdaq-100/NDX/US100/FTSE 100/FTSE100/FTSE/DAX/DAX 40/DAX40/DE40/Nikkei/Nikkei 225/Nikkei225/JP225/feeder cattle/live cattle/lean hogs.
  - (ii) collision rule: no alias maps to 2+ symbols. Collision check at authoring: none (128 forms, 0 collisions). Code also enforces at construction (`ambiguousAliases()` excludes any alias mapping to 2+ symbols).
  - (iii) ticker-code forms: bare code + `/` and `-` separators for all 14 FX pairs (e.g. EURUSD, EUR/USD, EUR-USD). Bare codes for all non-FX symbols included.
  - (iv) legacy XA* admitted ONLY as surface forms mapping to canonical: XAUUSD/XAU/USD/XAU-USD -> GOLD; XAGUSD/XAG/USD/XAG-USD -> SILVER; XPDUSD/XPD/USD/XPD-USD -> PALLADIUM; XPTUSD/XPT/USD/XPT-USD -> PLATINUM. No XA* key stored.
  - (v) excluded-ambiguous generic words (not admitted): `oil` (collides USOIL/UKOIL/LSGOIL/HEATOIL sense; also generic), `dollar` (generic), `gas` (generic/natural gas ambiguity), `dow` (generic word), `dow jones` (excluded after survey: appears as company-name substring "S&P Dow Jones Indices" in Benzinga item 28550 — would false-positive US30; observed as index-name "Dow" also appears but bare Dow excluded; conservative), `nasdaq` bare (excluded: common in ticker prefixes `NASDAQ:` and exchange-name prose; NDAQ100 still tagged via nasdaq 100/nasdaq100/nasdaq-100/ndx/us100). `golden` is not an alias and is prevented by word-boundary matching.
- Conservative exclusions recorded (no tag beats a wrong tag): `dow jones` (company-name collision risk, seen in sample id 28550), bare `nasdaq`/`dow`/`oil`/`dollar`/`gas`.

## Step 2 — labelled fixture

- `src/test/resources/instrument-fixture-200.json`: 200 items `{id, source, title, summary, expected:[canonical symbols sorted]}`.
- Labels written by reading each title+summary manually (not by running extractor, not copied from tool output). Fixture committed before wiring extractor to it.
- 17 items carry >=1 label; 33 labelled (item,instrument) pairs total; 183 items correctly empty.
- This fixture is the v1 gate (same 200 informed alias design) — stated here; a held-out sample is a later refinement.

## Step 3 — extractor + columns + ingest hook + backfill

- New `InstrumentExtractionService` (pure deterministic matcher, Spring `@Service`; `@Autowired` constructor takes `InstrumentAliasService`, overload takes `Map<String,List<String>>` for tests).
  - `VERSION = 1`.
  - `extract(String title, String summary)` returns sorted deduped canonical symbols; null/blank => empty list.
  - Lowercases `title + " " + summary`; compiles each alias once as `(?<!\w)` + `Pattern.quote(form)` + `(?!\w)` with `CASE_INSENSITIVE | UNICODE_CASE`.
  - Inverts alias map to alias->symbol at construction; any alias mapping to 2+ symbols excluded from matcher and exposed via `ambiguousAliases()` (code enforces rule ii).
- V17 migration `V17__item_instruments.sql` (exact shape): adds `extracted_instruments TEXT NOT NULL DEFAULT ''`, `extraction_version INTEGER NOT NULL DEFAULT 0`, index `idx_items_extraction_version (extraction_version, id)`.
- `Item.java`: added `extractedInstruments` (TEXT, not null, default "") + `extractionVersion` (INTEGER, not null, default 0) with getters/setters; 7-arg constructor unchanged.
- `ItemRepository`: added `findFirst500ByExtractionVersionOrderByIdAsc(int version)`.
- `ItemIngestService`: optional setter injection `@Autowired(required=false) @SuppressFBWarnings(EI_EXPOSE_REP2) setInstrumentExtractionService` (null-guarded; hand-built test services unaffected). In `ingest()`, immediately before `items.saveAndFlush(item)` and after duplicate check: sets instruments + version when extractor present. Normalizer unchanged.
- New `InstrumentBackfillService` (`@Service`, `@ConditionalOnProperty(name="feed.instrument-backfill.enabled", havingValue="true", matchIfMissing=true)`, `@Scheduled(fixedDelayString="${feed.instrument-backfill.interval-ms:60000}")`): batches of 500 via `findFirst500ByExtractionVersionOrderByIdAsc(0)`, sets instruments+version, `saveAll`; no `@Transactional` on service (repository tx per batch). Idempotent. Logs completion once at info, then debug no-ops.
- Slice tests updated: `DockerFreeSmokeSliceTest` and `SchedulerInvokesPollerTest` get `feed.instrument-backfill.enabled=false` (C1-fix lesson).

## Step 4 — bank payload

- `ClusterBankService.memberMaps`: adds `instruments` per member (`instrumentsListOf(item)` -> parse CSV, empty => `List.of()`; already sorted by construction).
- `ClusterBankService.bankCluster` payload: adds top-level `instruments` = sorted union (TreeSet) of member instruments.
- `ClusterBankService.bankCluster` canonical hash: appended `|` + `itemId:instrumentsCsv` per member (members already sorted by itemId) — deterministic.
- Vanished-row path unchanged (reuses stored payload).
- Sanctioned assertion updates: **none required**. Existing bank tests assert subset/contains behavior and were not rewritten; the new keys are additive and the hash is computed by production code.

## Step 5 — tests (14 new)

- `InstrumentAliasServiceTest` (3): loads exactly the 39 canonical keys; no XA* key + XAUUSD/XAGUSD present as GOLD/SILVER surface forms; missing resource -> empty map, no failure.
- `InstrumentExtractionServiceTest` (6): word-boundary ("gold" matches, "golden" not); ambiguous form excluded (oil maps to 2 symbols => excluded, "brent" still tags UKOIL); ticker form (EUR/USD, XAU/USD); case-insensitive; empty/blank => empty; `VERSION == 1`.
- `InstrumentLabelledFixtureTest` (1): loads 200-item fixture, computes MICRO precision/recall over (item,instrument) pairs; gate `precision >= 0.90 AND recall >= 0.70`; on failure message lists false positives/negatives per symbol.
- `ClusterBankInstrumentsIntegrationTest` (2): bank payload carries per-member instruments + top-level union; state hash changes when member instruments change and no-op when unchanged.
- `InstrumentBackfillServiceTest` (2): fills version-0 batch (instruments+version set); second run is no-op.

## Fixture metrics (observed)

- tp=28, fp=0, fn=5
- precision=1.000000 (28/28)
- recall=0.848485 (28/33)
- False positives: none
- False negatives (expected; bare index names intentionally not aliased to avoid ticker-prefix/company-name false positives): [(28596, 'NDAQ100', "As Musk's Merger Dream Crumbles, Bezos Builds A $140 Billion Space Challenger"), (28596, 'US30', "As Musk's Merger Dream Crumbles, Bezos Builds A $140 Billion Space Challenger"), (28300, 'NDAQ100', 'Morning Kickstart | “It’s a different time…” Trump wants a rate cut, Anthropic wants AI to slow down'), (28300, 'US30', 'Morning Kickstart | “It’s a different time…” Trump wants a rate cut, Anthropic wants AI to slow down'), (28299, 'NDAQ100', 'Tesla rout adds to Nasdaq pain as SpaceX calls off merger talks')]
- Confusion summary: no false positives. All 5 FNs are bare "Nasdaq"/"Dow" index mentions where only company/ticker-prefixed or ambiguous bare forms appeared; bare `nasdaq` and `dow`/`dow jones` were deliberately excluded per conservative collision/false-positive rule. All commodity/FX/ticker-form mentions in scope were extracted correctly.

## Verify

Targeted (each 0 failures before full run):
- `InstrumentAliasServiceTest,InstrumentExtractionServiceTest` — 9 tests, 0 failures.
- `InstrumentLabelledFixtureTest` — 1 test, 0 failures (precision 1.0000, recall 0.8485).
- `ClusterBankInstrumentsIntegrationTest,InstrumentBackfillServiceTest` — 4 tests, 0 failures.

Full:
- `mvn clean verify` — `Tests run: 300, Failures: 0, Errors: 0, Skipped: 0` (65 test classes, surefire). SpotBugs: `BugInstance size is 0`, `No errors/warnings found`. `BUILD SUCCESS`.

## Backfill / re-bank wave (expected post-launch)

- Items total (live DB, read-only): 28817. All are version 0 before first backfill tick => **28817 version-0 items to fill** (bounded 500/batch, 60s interval, ~58 minutes to drain at steady state).
- Story clusters (live DB): 971. First bank snapshot after deploy will see every live cluster's member instruments change from empty-default (pre-V17 rows) to extracted values as backfill fills, so the expected one-time bank re-bank wave is **~971 clusters** (same C1 first-run shape). Subsequent snapshots insert only on real state change.

## Spot-check gate (operator, after merge + relaunch)

- Confirm `items.extracted_instruments` / `extraction_version` populate for recent rows (backfill progress) and for newly ingested items.
- Confirm `cluster_bank_versions.payload` includes top-level `instruments` and per-member `instruments` after a snapshot.
- No API/endpoint changes in this step.



<!-- n:6825 -->
