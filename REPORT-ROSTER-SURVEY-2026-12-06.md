# Roster Survey — RBNZ, SEC EDGAR, FXEmpire (2026-12-06)

Read-only survey. Protocol-v2 applied. No source admitted. No config changed.

## Scope / gates

- Base gate: `git fetch origin && git rev-parse HEAD == git rev-parse origin/main == 4d8de5728310b72354b1cd4d4d2df793667caf36` ("Merge officials-lane: latest-release board with release calendar") — verified at job start.
- Branch: `roster-survey` (cut from `4d8de57`).
- Resource envelope: `free -h` at start — Mem total 14Gi, used 9.4Gi, free 1.2Gi, buff/cache 5.4Gi, available 5.6Gi; Swap total 15Gi, used 3.2Gi, free 12Gi. One heavy process at a time (sequential curl probes only; no browser/build/test).
- This job surveyed ONLY: RBNZ, SEC EDGAR (US SEC filings), FXEmpire. The Nov 25 ruled-out list was not re-surveyed.
- No implementation, no config change. Survey verdicts are not admissions.

## Protocol-v2 (applied to every fetch)

- Production UA for every fetch: `Feedline/0.1 (+https://github.com/kopekijay11-hub/feedline)`
- robots.txt checked for the production UA, fail-closed (404=allow; 403/unreadable=BLOCKED).
- Feed validity: HTTP 200 AND parses as RSS/Atom; document must start with `<?xml`, `<rss`, `<feed`, or `<rdf` after BOM strip (anything else = WRONG_CONTENT per feed-content-guard sniff rule).
- Freshness: newest item <= 7 days old under daily class (no low-frequency-official reclassification for a new candidate). Newest older => STALE.
- Items-per-poll recorded; >100/poll = FLAGGED (reported, not silently taken).
- No paywall/bot-wall circumvention. 403/unpassable = not worked around.
- SEC EDGAR special gate: test production UA as-is; if 403, report gate failure; do NOT change UA / add contact headers / register.

## Discovery / probe method

- Discovery: fetched candidate home/news/feeds pages with production UA; looked for RSS/Atom links; probed obvious own-site feed paths. No third-party aggregator feeds substituted.
- Probe: for each discovered feed candidate, fetched with production UA and recorded HTTP status, content-type, bytes, item count, newest/oldest pubDate+title, robots result. Fetched twice (~30 min apart: fetch 1 at 2026-12-07T01:23:54Z, fetch 2 at 2026-12-07T01:54:32Z UTC) for turnover check.
- Quality sample: newest 20 items inspected for stubs (summary empty or <140 chars, or link-only) and promoted (sponsored/partner/press-release-repost) markers. Evidence only, not a ruling.

## Evidence table

| Candidate | Feed URL (canonical candidate) | Discovery path | Fetch 1 HTTP / CT / bytes | Fetch 2 HTTP / CT / bytes | Sniff (feed-content-guard rule) | Items in doc | Newest item (pubDate / title) | Oldest item | Turnover (newest GUID advanced?) | robots.txt (prod UA) | >100/poll |
|---|---|---|---|---|---:|---:|---|---|---|---|---|
| RBNZ | `https://www.rbnz.govt.nz/feeds/news` | Probed own-site feed paths; `/feeds/news` returned 200 RSS and channel self-link is `https://www.rbnz.govt.nz/feeds/news` (title "Reserve Bank of New Zealand News Releases"). Human-facing pages (`/`, `/news`, `/hub/news`, `/news-and-events`, `/sitemap.xml`) returned 403 Cloudflare challenge to the production UA, so no HTML discovery page could be read; feed URL confirmed by own-site 200 response + self-referential channel link. | 200 / `text/xml; charset=utf-8` / 105049 | 200 / `text/xml; charset=utf-8` / 105049 | PASS (`<?xml`/`<rss` start) | 200 | 2026-11-25T00:00:00+13:00 / "Payments system modernisation crucial for global connection" (GUID `{D4FC356F-0B8D-4C3A-82A1-59BF6CB00C18}`) | 2024-04-02T00:00:00+13:00 | NO (same GUID/title) | 200 `text/plain` — allows `/` for `*` (also contains Cloudflare-managed Content-Signal; no Disallow for our UA). | FLAGGED (200 > 100) |
| SEC EDGAR (US SEC filings) — EDGAR atom endpoint | `https://www.sec.gov/cgi-bin/browse-edgar?action=getcurrent&CIK=&type=&company=&dateb=&owner=include&start=0&count=40&output=atom` | SEC's documented EDGAR current-filings Atom endpoint (browse-edgar `output=atom`), per SEC EDGAR access pattern; SEC `/about/rss-feeds` discovery page itself returned 403 to production UA. | 403 / `text/html` / 4818 (SEC "Request Rate Threshold Exceeded" / Privacy and Security Policy page) | not re-fetched (gate failure) | N/A (no feed document returned) | N/A | N/A | N/A | N/A | 403 / `text/html` / 1924 — unreadable (SEC rate-threshold HTML, not a robots policy). Fail-closed => BLOCKED. | N/A |
| SEC (non-candidate evidence) — press releases RSS | `https://www.sec.gov/news/pressreleases.rss` | Found by own-site path probe; `/about/rss-feeds` discovery page returned 403 to production UA so link could not be confirmed via HTML discovery page. This is SEC press releases, NOT EDGAR filings. | 200 / `application/rss+xml; charset=utf-8` / 18464 | 200 / `application/rss+xml; charset=utf-8` / 18464 | PASS (`<?xml`/`<rss` start) | 25 | 2026-12-04T08:55:00-05:00 / "SEC Charges Nasdaq for Failure to Comply With Listing Rule in Its Review of Microcap IPO Applications" (GUID `e09e6854-984e-4e50-80c9-19bc7775864e`) | 2026-09-30T14:30:01-04:00 | NO (same GUID/title) | 403 (same unreadable SEC block page) => BLOCKED (fail-closed). | OK (25) |
| FXEmpire — `/feed` (obvious path) | `https://www.fxempire.com/feed` | Path probe on own site (`/feed`); homepage HTML contained no `rss`/`atom`/`feed` link. | 301 -> `https://www.fxempire.com` then 200 / `text/html` / 76541 (gzip HTML, S3/CloudFront) | not re-fetched as feed (not a feed) | FAIL (bytes begin with gzip magic `1f 8b 08 00`; decompressed content is HTML, not RSS/Atom) — WRONG_CONTENT by feed-content-guard sniff rule | N/A | N/A | N/A | N/A | 200 — allows `/` for `*` (sitemap declared); no Disallow for our UA. | N/A |
| FXEmpire — API RSS candidate | `https://www.fxempire.com/api/v1/en/articles/rss/news` | Found only by own-site path probe; NOT linked from homepage HTML (no rss/atom/feed links found). Discovery is weak (undocumented/path-probed, not an HTML-linked canonical feed). | 200 / `application/rss+xml; charset=utf-8` / 22398 | 200 / `application/rss+xml; charset=utf-8` / 22398 | PASS (`<?xml`/`<rss` start) | 20 | 2026-11-16T09:25:45+00:00 / "Global Broker Elev8 Enables AI Assistants for Trading Analytics" (GUID `https://www.fxempire.com/news/article/global-broker-elev8-enables-ai-assistants-for-trading-analytics-1644790`) | 2025-12-12T10:36:08+00:00 | NO (same GUID/title) | 200 — allows `/` for `*`. | OK (20) |

## Quality sample (newest 20 items, evidence only)

| Candidate / feed | Sample size | Stubs (desc empty or <140 chars / link-only) | Promoted (sponsored/partner/press-release-repost markers) | Notes |
|---|---:|---:|---:|---|
| RBNZ `/feeds/news` | 20 | 5 | 0 | Items are official RBNZ news/announcements (OCR, FSR, appointments, enforcement). Descriptions present but several are short (114-139 chars) so counted as stubs by the <140-char rule; content is substantive/official. |
| SEC press releases RSS | 20 | 0 | 0 | Official SEC newsroom press releases; full descriptive summaries. (Not EDGAR filings.) |
| FXEmpire API RSS | 20 | 5 | 1 | Mixed market/news content; includes a partner-style Q&A piece (counted by keyword/marker heuristic as promoted=1) and several very old items relative to a "news" feed (oldest in sample 2025-12-12; newest 2026-11-16). |

(Stub/promoted counts produced by a small local parse of the fetched XML using the stated heuristic: stub = stripped description length < 140 or empty; promoted = case-insensitive match of `sponsored|partner|advertis` in title+description.)

## Per-candidate verdicts

### RBNZ
- Feed found on own site: YES (`https://www.rbnz.govt.nz/feeds/news`, own-site 200, channel self-link matches). Human HTML pages were Cloudflare-challenged to the production UA, but the feed endpoint itself was reachable and self-identifying.
- robots.txt: 200, allows `/` for `*` (production UA). PASS.
- Feed validity: 200 + RSS sniff PASS.
- Freshness: newest 2026-11-25T00:00:00+13:00 (12 days old at survey time 2026-12-07) — **STALE** for daily class (>7 days). No low-frequency-official reclassification available to a new candidate in this survey.
- Volume: 200 items in document — **FLAGGED** (>100/poll).
- Turnover: none observed over 30-minute window.
- Recommended class/category if ever reconsidered: official central-bank news (RBNZ) — but only after freshness/volume are re-evaluated under an explicit operator ruling; not admissible on this evidence.

Verdict: **REJECT (STALE + FLAGGED volume).** Newest item is 12 days old (>7-day daily freshness gate) and feed exposes 200 items (>100/poll). No config change.

### SEC EDGAR (US SEC filings)
- EDGAR atom endpoint (`browse-edgar ... output=atom`): HTTP 403 with SEC "Automated access to our sites must comply with SEC.gov's Privacy and Security Policy" / "Request Rate Threshold Exceeded" page. Production UA was used as-is.
- `https://www.sec.gov/robots.txt`: HTTP 403 with same SEC rate-threshold/block HTML (not a robots policy) — unreadable. Fail-closed => BLOCKED.
- `https://www.sec.gov/about/rss-feeds` (discovery page): HTTP 403 to production UA.
- SEC press releases RSS (`/news/pressreleases.rss`) does return 200+valid RSS and is fresh, but it is **not EDGAR filings** (different product) and its robots.txt is unreadable/blocked fail-closed; discovery page also blocked. Reported as evidence only, not as the candidate.
- No UA change, no contact header, no registration attempted.

Verdict: **REJECT (gate failure — SEC blocks production UA / robots unreadable fail-closed).** EDGAR filings endpoint returns 403 to the production UA; robots.txt is 403/unreadable (fail-closed BLOCKED). The named candidate (SEC EDGAR filings) cannot be admitted under protocol-v2 as-is.

### FXEmpire
- `/feed`: 301 to homepage, returns gzip HTML (`content-type: text/html`, starts with gzip magic / HTML body) — WRONG_CONTENT by sniff rule. Not a feed.
- `/api/v1/en/articles/rss/news`: 200 RSS, sniff PASS, robots 200 allows. BUT discovery is weak (path probe only; no RSS/atom/feed link found in homepage HTML). Newest item 2026-11-16T09:25:45+00:00 (21 days old at survey time) — **STALE** (>7 days). Oldest 2025-12-12; 5/20 stubs, 1/20 promoted-marker hit; feed reads like a low-volume syndication endpoint, not a fresh news feed.
- Turnover: none observed over 30-minute window.

Verdict: **REJECT (STALE; obvious /feed is WRONG_CONTENT; API RSS not HTML-discoverable).** The only valid RSS found is stale (21 days) and was not linked from the site's HTML. No config change.

## Stop-condition check

- Base gate: passed (no move past 4d8de57).
- Ambiguous canonical feed: none. RBNZ has one clear feed endpoint; SEC EDGAR candidate endpoint is unambiguous but blocked; FXEmpire has no canonical HTML-linked feed (the only valid RSS was path-probed and stale — reported, not guessed as canonical).
- No step required an out-of-scope decision.

## Verdict lines (required)

BASE: 4d8de57 verified / moved (state tip)
REPORT SHA: this commit (parent = e6bf12e4; one-line correction of the REPORT SHA line — survey evidence and verdicts unchanged)
RBNZ: REJECT — official feed found (`/feeds/news`, 200+RSS, robots allows) but STALE (newest 2026-11-25, 12d old > 7d daily gate) and FLAGGED volume (200 items/poll); no turnover in 30m.
SEC EDGAR: REJECT — EDGAR current-filings atom endpoint 403 to production UA; robots.txt 403/unreadable (fail-closed BLOCKED); /about/rss-feeds discovery page 403; no UA/header/registration changes attempted.
FXEMPIRE: REJECT — `/feed` is WRONG_CONTENT (301->gzip HTML, sniff fail); only valid RSS (`/api/v1/en/articles/rss/news`, path-probed, not HTML-linked) is STALE (newest 2026-11-16, 21d old > 7d) with no 30m turnover.
NOTHING ADMITTED — NO CONFIG CHANGED
