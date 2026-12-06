# Explorer Search Ranking — Implementation Report

- Base: `ae08b26df9a0cc6ca20560316d51a1c81d1da4f8` (`origin/main`, "Merge explorer-search-universal: universal Explorer search")
- Branch: `explorer-search-ranking`
- Code + tests commit: `a3346527bfbfdee8c9e75df7ee64ca7123150286`
- Report commit: this commit; parent = the code commit above

## What changed

1. `src/main/resources/static/ops.js` (`buildItemsQuery` only): search results are
   ranked by story size again, while the 7-day window stays suppressed for
   searches.
   - before: `if (state.topStories) params.set('sort', 'top');`
   - after:  `if (q || state.topStories) params.set('sort', 'top');`
   - window gating unchanged: `if (from && !q) ...`, `if (to && !q) ...`

2. `src/main/resources/static/search-topics.json`: three keys added; the
   existing six (`sports`, `weather`, `hockey`, `markets`, `politics`,
   `technology`) are untouched. `finances` is an alias of `finance` and has no
   trailing comma before the closing brace (valid JSON — verified with a parser).
   ```json
   "business": ["company", "companies", "corporate", "earnings", "economy", "economic", "employment", "inflation", "interest", "jobs", "merger", "trade", "unemployment"],
   "finance": ["banking", "banks", "bitcoin", "bonds", "crypto", "currency", "dollar", "investing", "investor", "investors", "loonie", "shares", "stocks"],
   "finances": ["banking", "banks", "bitcoin", "bonds", "crypto", "currency", "dollar", "investing", "investor", "investors", "loonie", "shares", "stocks"]
   ```

3. `src/test/java/ca/feedline/SearchQueryBuilderTest.java`: +2 tests
   `businessExpandsToTopicTerms` (economy, trade) and
   `financesExpandsToFinanceTerms` (banking, stocks).

4. `src/test/java/ca/feedline/ItemSearchIntegrationTest.java`: +2 tests plus a
   `search(q, sort)` overload and a `member(...)` helper (autowires
   `StoryClusterRepository`, `StoryClusterMemberRepository`).
   - `searchSportsRankedByClusterSizeThenRecency`: a 3-member cluster, a
     1-member cluster, and an unclustered item; `q=sports`, `sort=top` returns
     cluster-size descending then recency. Assertions: total 5,
     `items[0]` = newest 3-member item, `items[3]` = 1-member item,
     `items[4]` = unclustered item.
   - `searchBusinessAndFinancesExpand`: an "unemployment" story (no `business`
     token) is found by `business`; a "Banking" story (no `finance` token) is
     found by `finances`.

5. `src/test/java/ca/feedline/OpsDashboardSeamTest.java`: replaced
   `explorerSearchIgnoresWindowAndTopSort` with
   `explorerSearchIgnoresWindowButRanksMatches` (asserts both window lines and
   `if (q || state.topStories) params.set('sort', 'top');`), and updated the two
   stale sort assertions in `opsJsAddsSortTopWhenQueryPresent` and
   `topStoriesToggleSendsSortTopWithoutQuery` to the new line. Test count is
   unchanged.

## Ranked-order test evidence

`searchSportsRankedByClusterSizeThenRecency` seeded five matching items:

- cluster A (3 members): c1 (t+3), c2 (t+2), c3 (t+1)
- cluster B (1 member): m1 (t+0)
- unclustered: u1 (t-1)

With `q=sports` and `sort=top`, the page order is:
`c1, c2, c3, m1, u1` — cluster size 3 first, then the size-1 cluster, then the
unclustered item; within a cluster, newest first. The test asserts `items[0]`
contains "sports update one", `items[3]` contains "sports update four", and
`items[4]` contains "sports update five".

## Verification

Targeted (from the full run's surefire reports):

- SearchQueryBuilderTest: Tests run 6, Failures 0, Errors 0, Skipped 0
- ItemSearchIntegrationTest: Tests run 5, Failures 0, Errors 0, Skipped 0
- OpsDashboardSeamTest: Tests run 10, Failures 0, Errors 0, Skipped 0

Full `mvn clean verify` (exit 0):

- Tests run: 269, Failures: 0, Errors: 0, Skipped: 0
- SpotBugs: BugInstance size 0, Error size 0
- BUILD SUCCESS

## Memory at verification time (`free -h`)

```
               total        used        free      shared  buff/cache   available
Mem:            14Gi       9.0Gi       2.0Gi       1.1Gi       5.4Gi       6.0Gi
Swap:           15Gi       2.3Gi        13Gi
```

## Verdict

BASE: ae08b26 verified | CODE SHA: a3346527bfbfdee8c9e75df7ee64ca7123150286 | REPORT SHA: this commit (parent = CODE SHA; full SHA reported in handoff) | VERIFY: 269 run, 0 failures, 0 errors, SpotBugs 0 — BUILD SUCCESS

No merge performed; the branch is held for grading.
