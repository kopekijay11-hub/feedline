# WORK ORDER REPORT — Feed-content guard (refuse non-feed documents before parsing)

Job: tower Neon — tower machine, launch directory `~/feedline`
Branch: `feed-content-guard` (cut from `e8d45e0`)
Date: 2026-12-06

## Verdict

- `BASE: e8d45e0 verified / moved (state tip)`
    - Verified: `git rev-parse HEAD` = `git rev-parse origin/main` = `e8d45e07cb5f10c77dd5b90cc7bbd87e51c9f939` (no move).
- `CODE SHA: 8af6c0ac94eaf5865015efc9b41faf19120db133`
- `REPORT SHA: (this report commit; parent = CODE SHA 8af6c0ac94eaf5865015efc9b41faf19120db133)`
- `VERIFY: 273 run, 0 failures, 0 errors, SpotBugs 0 — BUILD SUCCESS`
- `VALIDATORS ON FAILURE: not advanced (FeedPollerService.processSource currentEtag/currentLastModified read at lines 558–559; only persisted at lines 648–649 inside the success path; recordFailure at lines 679–688 never writes etag/lastModified)`

## What changed

### STEP 1 — sniff before Rome (`FeedPollerService.parse`, lines 762–780)
After the null check and BOM strip, the content is left-trimmed with `stripLeading()` and sniffed. It passes through to Rome **unchanged** only when the trimmed content starts with one of these exact, case-sensitive prefixes:

- `<?xml`
- `<rss`
- `<feed`
- `<rdf`

Anything else throws the new checked exception `NotFeedDocumentException` (new file `src/main/java/ca/feedline/service/NotFeedDocumentException.java`, package `ca.feedline.service`, extends `Exception`, carries the message). Message shape:

```
not a feed document (starts with: <first 60 chars of trimmed content, whitespace-collapsed>)
```

`setAllowDoctypes(false)` is unchanged. A real RSS feed that carries a DOCTYPE after an XML declaration still reaches Rome and still fails there as `PARSE`; a document starting directly with `<!DOCTYPE` (no XML declaration) is intentionally classified `WRONG_CONTENT`.

### STEP 2 — poll loop records `WRONG_CONTENT` (`FeedPollerService.processSource`, lines 596–612)
A new `catch (NotFeedDocumentException e)` precedes the existing generic `catch (Exception e)`:

```java
try {
    entries = parse(result.content());
} catch (NotFeedDocumentException e) {
    log.error("Feed {} is not a feed document: {}", source.getUrl(), e.getMessage());
    recordFailure(source, "WRONG_CONTENT", "WRONG_CONTENT: " + e.getMessage(), null);
    if (metrics != null) {
        metrics.recordPollError();
    }
    return 0;
} catch (Exception e) {
    log.error("Failed to parse feed from {}: {}", source.getUrl(), e.getMessage());
    recordFailure(source, "PARSE", "PARSE: " + e.getMessage(), null);
    ...
}
```

The generic catch is unchanged.

## Findings required by the order

### No other parse call site
Repository search for `parse(`, `SyndFeedInput`, and `.build(` under `src/main` shows the only feed-content parse call is `FeedPollerService.java:598` (`entries = parse(result.content());`), whose only definition is `FeedPollerService.parse(...)` at line 762. `SyndFeedInput` is used nowhere else. (`RobotsTxtParser.parse` is a distinct robots-rules parser and does not parse feed content.) Rome therefore only sees feed bodies that passed the sniff.

### Validators are NOT advanced on the failure path
In `FeedPollerService.processSource(...)`:
- Current validators are read once: `currentEtag` / `currentLastModified` at lines 558–559.
- New validators are persisted only on the success path: `source.setEtag(result.newEtag())` / `source.setLastModified(result.newLastModified())` at lines 648–649, inside `if (skipped == 0)` after a successful parse and ingest, followed by `markSuccess(...)`.
- The `WRONG_CONTENT` catch at lines 599–606 returns `0` before reaching lines 648–649.
- `recordFailure(...)` (lines 679–688) writes only `consecutiveFailures`, `lastErrorClass`, `lastErrorAt`, `lastError`, `nextPollAt`; it never touches `etag`/`lastModified`.
- `markSuccess(...)` (lines 693–701) also does not write `etag`/`lastModified`.

So a non-feed document leaves the stored validators untouched, and there is no suppression needed in the guard.

## Tests

`src/test/java/ca/feedline/service/FeedPollerServiceTest.java`
- Sanctioned update: `soft404HtmlErrorPage_recordsFailureWithoutAdvancingValidatorsOrStoringItems` assertion changed from `PARSE` to `WRONG_CONTENT` (its etag/lastModified/`verifyNoInteractions` assertions unchanged).
- Added 4 tests (suite now 273 total):
  - `htmlIndexPage_isRejectedAsNotFeedDocument` — France 24-shaped `<!DOCTYPE html>…` throws `NotFeedDocumentException`.
  - `rssWithDoctypeAfterXmlDeclaration_passesGuardButFailsInRome` — `<?xml …?><!DOCTYPE rss …>` is not `NotFeedDocumentException`; it passes the sniff and fails in Rome.
  - `minimalValidRssAndAtomBothParseEntries` — minimal RSS 2.0 and minimal Atom both parse to one entry each.
  - `france24HtmlIndexPage_recordsWrongContentWithoutAdvancingValidatorsOrStoringItems` — poll-level: returns 0, `lastErrorClass` is `WRONG_CONTENT`, etag/lastModified stay old, `verifyNoInteractions(itemIngest, skipRecorder)`.

Deviations from the literal order (approved by operator, 2026-12-06):
1. `src/test/java/ca/feedline/SourceHealthSeamTest.java:323` (`parseFailureDoesNotAdvanceLastSuccessHttp`) served `<not-xml` and asserted the health JSON contained `"PARSE"`. Under this reclassification `<not-xml` is a non-feed document (`WRONG_CONTENT`), so that one assertion was changed to `"WRONG_CONTENT"`. Its `"DEGRADED"` assertion and its purpose (a failure does not advance `lastSuccess`) are untouched. This is the same sanctioned reclassification as the soft-404 test.
2. The order text said "add 4 tests calling `parse()` directly … plus one poll-level test" (which reads as 5 methods, total 274) against a four-bullet (a)–(d) list and an expected total of 273. The RSS and Atom checks were consolidated into a single `parse()` test, giving 4 new methods and a suite total of 273, matching the stated expectation.

## Verify output

Targeted (`mvn -Dtest=FeedPollerServiceTest test`):
```
Tests run: 14, Failures: 0, Errors: 0, Skipped: 0 -- in ca.feedline.service.FeedPollerServiceTest
```

Sanctioned seam test after update:
```
Tests run: 18, Failures: 0, Errors: 0, Skipped: 0 -- in ca.feedline.SourceHealthSeamTest
```

Full (`mvn clean verify`):
```
Tests run: 273, Failures: 0, Errors: 0, Skipped: 0
Done SpotBugs Analysis....
BugInstance size is 0
BUILD SUCCESS
Total time:  05:10 min
```

## Resource envelope

One heavy process at a time (only `mvn clean verify` was run as the heavy step). Final `free -h`:

```
               total        used        free      shared  buff/cache   available
Mem:            14Gi       7.8Gi       2.3Gi       670Mi       5.8Gi       7.2Gi
Swap:           15Gi       3.3Gi        12Gi
```

## Scope statement

This change **reclassifies** the France 24 failure: an HTML index page (for example the one reached via the `…/en/rss` → `…/en/rss-feeds` 301) is now recorded as `WRONG_CONTENT` instead of `PARSE`, so a later cycle that reaches a good edge can recover the source instead of it sitting `DEGRADED` under a wrong label. This change does **NOT** by itself restore France 24; the source will only recover once an edge serves an actual feed document.
