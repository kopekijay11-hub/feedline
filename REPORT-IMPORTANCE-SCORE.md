# Report — Importance score (trading step 6)

CODE SHA: 79b683d867c4c207960a6fcd2d8e82546abdeb55
REPORT SHA: this commit (parent = 79b683d867c4c207960a6fcd2d8e82546abdeb55)

## Verdict lines

- BASE: dc542371af verified
- CODE SHA: 79b683d867c4c207960a6fcd2d8e82546abdeb55
- REPORT SHA: this commit (parent = 79b683d867c4c207960a6fcd2d8e82546abdeb55)
- VERIFY: 329 run, 0 failures, 0 errors, SpotBugs 0 — BUILD SUCCESS
- FORMULA: event 160/70/50/40/25 (rate/minutes/GDP/employment/M&A) + official 40 + breadth cap 18 + instruments cap 15; NO volume term
- DECAY: <2h 100%, 2–6h 75%, 6–12h 45%, 12–24h 20%, 24–48h 5%, ≥48h 0%; turnover check PASS (top now vs 6h ago vs 24h ago = 1034 vs 1111 vs 960)
- SECTIONS: Top Stories = importance+freshness with score shown; Most Published = memberCount ranking, own panel
- BACKFILL: 1163 clusters scored on first banking pass; expected bank re-bank wave ~1163 clusters
- CLICK TEST GATE: both panels render; Top Stories turns over through the day; Most Published ranked by reports (operator check after relaunch)

## Base gate

`git fetch origin && git rev-parse origin/main` returned `dc542371af6afcbd04371daee781b2b93e4df030`
("Merge event-types: deterministic per-item event classification + bank payload"). `~/feedline` HEAD
was the event-types branch tip, as the order said; nothing was merged or pulled. Branch
`importance-score` was cut from origin/main.

## Step 0 survey (read-only psql against the live `feedline` database)

The snapshot was taken from `feedline-postgres-1` (the compose database, Flyway head V18). The
service behind this volume last ran on 2026-12-08, so the data is a frozen snapshot: every cluster
is older than 48 h relative to today.

### Live counts

| Fact | Value |
|---|---|
| story_clusters | 1163 |
| story_cluster_members | 3289 |
| items | 33773 |
| cluster_bank_versions | 3678 rows, 1174 distinct cluster ids (11 vanished) |
| flyway head | V18 |

### Member count per cluster

min 2, max 30, avg 2.83, p50 2, p90 4, p99 12.
Distribution: 2:725, 3:261, 4:87, 5:27, 6:27, 7:11, 8:6, 9:2, 10:2, 11:2, 12:2, 13:3, 14:1,
16:2, 19:1, 20:1, 23:1, 25:1, 30:1.

### Distinct sources per cluster

min 2, max 21, avg 2.57, p50 2, p90 3. Every cluster has at least two sources (that is how
clustering works), so source count is not a differentiator in the tail.

### Publisher-family breadth (family = wire credit in the summary head, else source name)

min 1, max 21, avg 2.56, p50 2, p90 3, p99 9.
Distribution: 1:3, 2:828, 3:218, 4:55, 5:19, 6:16, 7:7, 8:3, 9:3, 11:4, 13:2, 15:1, 16:1,
17:1, 18:1, 21:1.
Family count was below source count in 13 clusters (1.12 %) — the reprint collapse does happen,
but it is rare on this snapshot, which is exactly why family breadth must be measured as
families and not as sources.

### Event-type mix across clustered items

| event_type | items | clusters |
|---|---|---|
| (none) | 3248 | 1153 |
| MERGER_ACQUISITION | 39 | 16 |
| EMPLOYMENT_DATA | 1 | 1 |
| GDP_RELEASE | 1 | 1 |

41 of 3289 clustered items (1.25 %) carry an event type; 18 of 1163 clusters (1.55 %) have any
event. No clustered item carried RATE_DECISION or CENTRAL_BANK_MINUTES on this snapshot.

### Official-source and instrument presence

- Clusters with an official-source member: 0 of 1163 (0.00 %). Official items do exist: 282
  items across the 7 release-calendar sources (BoJ 126, BoE 60, ECB 30, SNB 28, Fed 25, BoC 11,
  RBA 2), they simply do not co-cluster with another source on this snapshot.
- Clusters with any instrument-tagged member: 26 of 1163 (2.24 %). Distinct instruments per
  cluster: 0:1137, 1:16, 2:10 (never more than 2). 1225 items overall carry instruments.

### lastSeenAt age

All 1163 clusters are ≥48 h old: min 167.91 h, p50 281 h, p90 515.37 h, max 544.03 h.

## Decision table (applied in the scorer)

Weights are named constants in `ImportanceScoreService`, each tied to a survey fact.

| Signal | Value | Survey fact that set it |
|---|---|---|
| RATE_DECISION | 160 | 41/3289 clustered items have an event; the rate band is set above the maximum possible non-rate base (70+40+18+15 = 143) so an official rate decision is unambiguously the top band |
| CENTRAL_BANK_MINUTES | 70 | step-5 precedence: below rate, above GDP |
| GDP_RELEASE | 50 | step-5 precedence |
| EMPLOYMENT_DATA | 40 | step-5 precedence |
| MERGER_ACQUISITION | 25 | step-5 precedence, lowest band |
| official source present | +40 | 0/1163 clusters had an official member while 282 official items exist: strong but not dominant |
| breadth | 6·isqrt(f−1), cap 18 | p50 2, p90 3, p99 9, max 21: diminishing returns with integer sqrt; the cap binds at 10 families (p99) |
| instruments | 5 each, cap 3 | at most 2 distinct instruments per live cluster; the cap keeps a tag-heavy story from drowning the event band |
| member count | **not an input** | operator decision 1 (the record does not even carry it) |

Decay buckets (percent of base by age in whole hours since lastSeenAt):

| Age | Percent |
|---|---|
| <2 h | 100 |
| 2–6 h | 75 |
| 6–12 h | 45 |
| 12–24 h | 20 |
| 24–48 h | 5 |
| ≥48 h | 0 |

Reasoning: the snapshot's absolute ages are frozen at 168–544 h, so they cannot calibrate the
first hours directly; what they do show is that lastSeenAt spreads over days and that the bulk of
stories are low-base, so decay has to cut fast enough that a fresh story beats a day-old important
one. With these buckets a story is full-weight for 2 h, down to 45 % by 6 h, 20 % by 12 h, 5 % by
24 h and gone by 48 h: several turnovers a day, and yesterday's top cannot stay on top unless it is
still developing (a new member moves lastSeenAt forward and the age resets).

## Turnover acceptance check

Ordering the live clusters by decayed score at three instants, same base scores, decay only.
At literal "now" every cluster is ≥168 h old, so every decayed score is 0 and the ordering falls
back to lastSeenAt/id: no turnover is possible from a frozen snapshot. The meaningful check is
anchored at the snapshot's last-live instant (max lastSeenAt = 2026-12-08 19:24:59 UTC), counting
only clusters that existed at each instant:

Top 5 at now (last live):

1. 1034 (18) UK social media ban for under-16s set for May 2027
2. 1130 (9) Alexandria Ocasio-Cortez announces run for US Senate in 2028
3. 1070 (9) A far-right party could govern a German state for the first …
4. 1027 (9) Murderer escapes Belgian prison by 'swapping places with tee…
5. 1164 (8) Iran declares Dec 9 a public holiday to conserve fuel

Top 5 at now − 6 h:

1. 1111 (16) Pakistan airstrike on Afghanistan security post kills 3 …
2. 964 (13) Tesla and SpaceX call off merger talks after failing …
3. 1079 (12) New York Times sues Musk's SpaceXSI for copyright infri…
4. 931 (12) Kennedy Center Honors move across town on Monday as the…
5. 1075 (11) Asian stocks are mixed after Nvidia and other AI stocks

Top 5 at now − 24 h:

1. 960 (37) SpaceX, Tesla end merger talks in major setback for Elo…
2. 1016 (31) Tesla tumbles as Musk's SpaceX merger plan falls apart
3. 1015 (31) New Carlyle-backed firm Avenrock expands Alberta presen…
4. 974 (27) New York Times Co. to Buy Letterboxd for $330 Million
5. 990 (23) Tesla, SpaceX call off merger talks over valuation dead…

The top story is different at all three instants (1034 → 1111 → 960): **PASS**. The merger story
(base 31–37 from an event type plus broad coverage) tops the list when it is fresh and fades once
it is a day old, while fresh low-base stories take over in between.

## Top 20 live clusters by decayed score (last-live instant, titles for eyeballing)

1. 1034 (18) UK social media ban for under-16s set for May 2027
2. 1130 (9) Alexandria Ocasio-Cortez announces run for US Senate in 2028
3. 1070 (9) A far-right party could govern a German state for the first …
4. 1027 (9) Murderer escapes Belgian prison by 'swapping places with tee…
5. 1164 (8) Iran declares Dec 9 a public holiday to conserve fuel
6. 1111 (7) Pakistan airstrike on Afghanistan security post kills 3 …
7. 1180 (6) ChatGPT helped Canada school shooter avoid detection …
8. 1175 (6) Singer James Taylor's Massachusetts home destroyed in fire
9. 1179 (6) Anthropic bars use of Claude to develop encryption-breaking …
10. 1178 (6) Fort Hood shooter Nidal Hasan's remains sent to family …
11. 1177 (6) Executive tied to Megaspeed charged with conspiring …
12. 1176 (6) US accuses executive of diverting Nvidia chips to Chin…
13. 1170 (6) Comic book icon Frank Miller, creator of 'Sin City' …
14. 1120 (6) Germany's AfD becomes first far-right party to lead …
15. 1174 (6) Utah judge throws out murder case against man who …
16. 1173 (6) In Syria, joyful crowds mark 2 years since Assad's f…
17. 1172 (6) Ulrich Siegmund at 36 is the face of the German far-…
18. 1171 (6) Ethiopian athletics mourns steeplechase medalist Fre…
19. 1127 (6) New York Rep. Ocasio-Cortez announces 2028 campaign …
20. 1074 (6) Supreme Court will consider deportations of people …

## Top 10 by member count (Most Published)

1. 577 (30 reports, 16 families) The Army's plans for Fort Hood shooter Nidal Hasan's firing …
2. 46 (25) Nvidia board reinstates Jensen Huang as CEO
3. 401 (23) Andy Taylor, former Duran Duran guitarist, dies aged 65
4. 755 (20) Trump names US ambassador to UN Mike Waltz as next White Hou…
5. 840 (19) Search for missing MH370 plane resumes, families say
6. 1034 (16) UK social media ban for under-16s set for May 2027
7. 832 (16) Middle East live: Israel says it killed Hamas military chief
8. 693 (14) Ex-Trump adviser John Bolton jailed for mishandling classifi…
9. 1070 (13) A far-right party could govern a German state for the first …
10. 893 (13) F-16 went down after 'incorrect targeting' by US aircraft ne…

Note that the most-published cluster (30 reports) is not in the Top Stories top 20: volume lives in
its own section, as decided.

## Expected post-launch effects

- First banking pass: all 1163 live clusters are scored and written (importance_version 0 → 1,
  importance_score set), because the snapshot is transactional and backfills in place. No separate
  backfill service.
- One-time re-bank wave: the canonical hash gains `|<score>`, so the first snapshot after deploy
  writes one new ClusterBankVersion per live cluster, ~1163 rows. It is the same shape as the
  step-4/5 waves and is not a defect.
- The 11 banked-but-vanished clusters get no new row (the vanished path reuses the stored payload).

## Sanctioned test updates

- `StoryClusterSeamTest#agencyCountBreaksTimeTie` → renamed `idBreaksTimeTie`; it asserted the old
  ordering tie-break (sourceNames size). It now asserts the new tie-break (id descending) for two
  clusters with equal decayed score and equal lastSeenAt. It was the only pre-existing test that
  failed on this branch.
- No other existing test needed a change: no test constructed the DTOs directly, none asserted an
  exact bank hash or an exact payload key set, and the ops dashboard seam tests only asserted the
  items-panel "Top stories" button, which is a different surface and was not touched.
- `ClusterBankSeamTest` keeps compiling because the 7-arg `ClusterBankService` constructor was
  retained (the scorer is null there → score 0, version unchanged, payload still written).

## New tests (15 → 329 total = 314 + 15)

- `ImportanceScoreServiceTest` (8): official rate decision top band; wire reprints collapse;
  breadth monotonic and capped; member count does not change the score; event precedence;
  decay monotonic with 6 h/24 h materially below fresh; no-signal floor; VERSION == 1.
- `ClusterBankImportanceIntegrationTest` (2): payload carries importanceScore and the cluster row
  is written; state hash changes when the score changes and a no-op re-snapshot banks nothing.
- `ListClustersOrderingTest` (4): fresh important tops stale more-important; high volume does not
  top a fresh official story; sort=published orders by member count; unrecognized sort is a 400
  ProblemDetail ("Invalid sort").
- `OpsDashboardSeamTest#mostPublishedPanelAndImportanceAssetsPresent` (1): index.html has the Most
  Published panel and the Score column; ops.js fetches sort=published, calls loadPublished and
  renders importanceScore.

No labelled-fixture gate for this step: the score is not an extractor. It combines already measured
signals and there is no per-item label to score precision/recall against. Validation is the
invariant tests above plus the turnover check and the eyeball lists in this report.

## Verify output

Targeted (each 0 failures before the full run):

- `ImportanceScoreServiceTest` — Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
- `ListClustersOrderingTest` — Tests run: 4, Failures: 0, Errors: 0, Skipped: 0
- `ClusterBankImportanceIntegrationTest` + `OpsDashboardSeamTest` — Tests run: 15, Failures: 0, Errors: 0, Skipped: 0
- `StoryClusterSeamTest` — Tests run: 17, Failures: 0, Errors: 0, Skipped: 0 (1 failure before the sanctioned update)

Full:

```
[INFO] Tests run: 329, Failures: 0, Errors: 0, Skipped: 0
[INFO] Done SpotBugs Analysis....
[INFO] BugInstance size is 0
[INFO] BUILD SUCCESS
```

Resource envelope (`free -h` at the end of the run):

```
               total        used        free      shared  buff/cache   available
Mem:            14Gi       7.8Gi       3.0Gi       906Mi       5.2Gi       7.1Gi
Swap:           15Gi       483Mi        15Gi
```

## Delivery gate

HOLD — no merge without grading. After merge and relaunch, the operator click test must confirm:
Top Stories leads with fresh important stories with scores showing; the top story turns over
through the day; the Most Published section renders ranked by reports with working member
expansion.
