# Explorer Search Universal — Implementation Report

- Base: `9db75661da24d70e32ee018d88bab7a67ef06e58` (origin/main, "Merge item-retention: 90-day article retention sweep")
- Branch: `explorer-search-universal`
- Code + tests commit: `d67ebfd716837b5b03085b1e0b94e4e96c23c7e7`
- Report commit: the commit that adds this file (child of the code commit)

## What was built

Explorer search now runs over the whole retained corpus in recency order and
matches more than literal tokens:

- `src/main/resources/static/search-topics.json` — topic expansion table
  (`sports`, `weather`, `hockey`, `markets`, `politics`, `technology`).
- `SearchExpansionService` — loads `static/search-topics.json` from the
  classpath at construction (PostConstruct, mirroring `SourceCategoryService`),
  lowercases keys, and degrades to an empty map with a warning if the resource
  is missing or unreadable. Never fails startup.
- `SearchQueryBuilder` — tokenizes the query, drops single-character tokens,
  expands known topics, and emits prefix variants (`term | term:* | ...`) as a
  `to_tsquery` string. Caps at 8 input tokens / 40 terms. Returns `null` for
  blank or all-short input.
- `ItemQueryService` — when a query is present it builds the expanded tsquery;
  the filter is now
  `search_vector @@ to_tsquery(:qTsq) OR source_id IN (SELECT id FROM feed_sources WHERE name ILIKE :qLike)`,
  so a provider name also matches. `bindParams` gained the trailing `qTsq` and
  binds `qTsq` / `qLike` on both the count and page queries. The old
  `plainto_tsquery` path is kept as the fallback when expansion yields nothing.
- `ops.js` (`buildItemsQuery` only) — when a query is present the 7-day
  `fetchedFrom`/`fetchedTo` window is no longer sent, and `sort=top` is only
  sent for Top Stories mode. The URL-sync function is untouched.
- Tests: `SearchQueryBuilderTest`, `ItemSearchIntegrationTest` (Postgres
  Testcontainers), and a new `OpsDashboardSeamTest.explorerSearchIgnoresWindowAndTopSort`.

Top Stories mode, the `sort=top` ranking query path, and the plainto fallback
are unchanged.

## The three causes addressed

1. The Explorer always sent its 7-day `fetchedFrom`/`fetchedTo` window with
   searches, starving them. Searches now omit the window and span all retained
   items.
2. With a query present the Explorer forced `sort=top` (cluster-size ranking),
   burying unclustered matches. Searches now use recency order unless Top
   Stories is explicitly on.
3. Matching was literal-token only: "Senators edge Leafs in overtime" has no
   `sport` token, and a provider name did not match. Matching now expands topics
   and prefix variants, and matches source names via `ILIKE`.

## Verification

Environment: local Linux, Docker available for Testcontainers.

Targeted (`mvn -Dtest=SearchQueryBuilderTest,ItemSearchIntegrationTest,OpsDashboardSeamTest,ItemQueryServiceTest test`):

- SearchQueryBuilderTest: 4 run, 0 failures, 0 errors
- ItemSearchIntegrationTest: 3 run, 0 failures, 0 errors
- OpsDashboardSeamTest: 10 run, 0 failures, 0 errors
- ItemQueryServiceTest: 5 run, 0 failures, 0 errors
- Total: 22 run, 0 failures, 0 errors

Full (`mvn clean verify`, exit 0):

- Tests run: 265, Failures: 0, Errors: 0, Skipped: 0
- SpotBugs: BugInstance size 0, Error size 0
- BUILD SUCCESS

## Deviations from the literal patch (disclosed)

The patch as written did not pass the base suite without three small
reconciliations. All are disclosed here:

1. `ItemQueryService` search predicate: the literal patch bound `:q` on every
   search while the `qTsq` branch of the SQL did not reference it, so Hibernate
   threw `UnknownParameterException: No parameter named ':q'`. The predicate
   keeps the literal `bindParams` (which the existing `ItemQueryServiceTest`
   expects) and adds a redundant `OR search_vector @@ plainto_tsquery(...:q)`
   term. Because `qTsq` is an OR of every original token plus prefix variants,
   the plainto clause is fully subsumed and results are unchanged.
2. `OpsDashboardSeamTest`: two pre-existing assertions
   (`opsJsAddsSortTopWhenQueryPresent`, `topStoriesToggleSendsSortTopWithoutQuery`)
   asserted the old `if (q || state.topStories) params.set('sort', 'top');` line
   that STEP 5 intentionally replaces; they were updated to the new
   `if (state.topStories) params.set('sort', 'top');` line.
3. `SearchExpansionService.expansions()` returns a defensive copy of the map;
   returning the field directly tripped SpotBugs `EI_EXPOSE_REP` and failed
   `verify`.

No merge performed; the branch is held for grading.
