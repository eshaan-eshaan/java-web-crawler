# Design decisions: why this, and not that

Every non-obvious choice in the project, with the reason and the alternative that was rejected.
The viva will ask "why did you do it this way?" - the answers are here. Each entry names the code
that implements it.

Contents: [1 Concurrency](#1-concurrency) · [2 Politeness](#2-politeness) · [3 Resilience](#3-resilience) ·
[4 Fetching safely](#4-fetching-safely) · [5 Data and search](#5-data-and-search) · [6 Content extraction](#6-content-extraction) ·
[7 API and dashboard](#7-api-and-dashboard) · [8 Security](#8-security) · [9 Deployment](#9-deployment) ·
[10 Testing](#10-testing) · [11 Not built, and why](#11-not-built-and-why) · [12 Honest limits](#12-honest-limits)

---

## 1. Concurrency

### 1.1 Virtual threads, not a thread pool
*Code: `config/ExecutorConfig`, `service/CrawlOrchestrator`*

A crawler spends nearly all its time **waiting** for the network. A classic pool of, say, 50 platform
threads would be 50 sleepers; to wait on more connections you must tune the pool size, and every
extra thread costs about a megabyte of stack. Java 21 **virtual threads** are so cheap that the engine
simply starts one per URL (`Executors.newVirtualThreadPerTaskExecutor()`); the JVM parks them while
they wait. The "how many at once?" question moves from *thread count* to an explicit, honest limit.

*Rejected:* a fixed `ThreadPoolExecutor` (needs tuning, hides the real limit), reactive/WebFlux (a
different programming model for no benefit at this scale; the code would be harder to read and to explain).

*Care taken on virtual threads:* never block while holding a `synchronized` monitor (in Java 21 that
pins the carrier thread) - the project uses `ReentrantLock` and keeps monitors out of anything that waits.

### 1.2 Two semaphores, not one
*Code: `ExecutorConfig`, `service/HttpFetcher`, `CrawlOrchestrator.dispatch`*

* `httpPermits` (default 50): how many HTTP requests may be **on the wire** at once, across all crawls.
  A permit is held only during the actual exchange.
* `workerPermits` (default 200): how many URLs may be **in progress** at once, including ones waiting
  for their politeness slot or a retry pause.

Why not one? If the permit were held for the whole task, a polite crawl of one site (one request per
second) would sit on dozens of permits while *sleeping*, starving every other crawl of connections. Splitting
them means sleeping costs nothing but a parked virtual thread. The second cap stops a level with thousands
of URLs from parking thousands of threads.

### 1.3 Knowing when a crawl is finished
*Code: `frontier/FrontierQueue`*

The hard problem: workers are both consumers and producers. A worker mid-download is about to add ten
more URLs, so "the queue is empty" does **not** mean "done".

Two separate numbers ("queue size" and "in flight") leave a gap: between a worker taking a URL off the
queue and incrementing its in-flight counter, both read zero. The fix is **one counter,
`pending = queued + in flight`**: incremented *before* a URL enters the queue, decremented only *after* it
is completely finished. It can only reach zero when nothing is queued and nothing is running. An
`awaitIdle` on a `Condition` lets the job thread sleep until then.

### 1.4 Level-by-level (breadth-first) crawling
*Code: `FrontierQueue.advanceLevel`, regression test `depthIsTheShortestPathNoMatterWhichPagesFinishFirst`*

A real bug found by running the crawler: with one free-running queue, a page's "depth" was the length of
whichever path happened to discover it first (thread timing). Identical crawls stored 22, 23 or 24 pages.
Crawling in **levels** (everything 1 click away, then everything 2 clicks away, ...) makes depth the true
shortest path and results reproducible. Inside a level everything is parallel. The cost: one slow page delays
the start of the next level. A test that fails against the old behaviour guards it.

### 1.5 The page budget is handed out in order, by one thread
*Code: `service/PageProcessor.admit`, `CrawlRun.reserveSlot`*

`maxPages` is allocated by the dispatcher, in frontier order, *before* a worker starts (robots.txt is checked
at the same moment). If every worker raced for the budget, which pages made the cut would depend on thread
timing - and "freshest sitemap pages first" could not be promised. Doing it in order also means a URL that
robots.txt forbids is turned away **before** it takes a place, so it never uses up the budget.

---

## 2. Politeness

### 2.1 robots.txt: hand-written parser following RFC 9309
*Code: `politeness/RobotsTxt`, `RobotsRules`, `service/RobotsService`*

Hand-written (the production alternative is the `crawler-commons` library) so the mechanics are visible and testable:

* **Groups**: consecutive `User-agent` lines share a group; our group is chosen by the longest agent name
  that appears inside ours (`EshaanCrawler`), else `*`.
* **Longest match wins**; `Allow` wins a tie; no match = allowed. Supports `*` and a trailing `$`.
* **Matching is a small loop, not a regex.** Patterns come from strangers; a regex built from them can
  take exponential time (ReDoS). A test feeds a hostile pattern and demands an answer within 2 seconds.
* **What a missing/broken file means:** 404 (and other 4xx) = no rules, everything allowed.
  5xx / timeout / network error = *unreadable*, so assume the strictest answer (fetch nothing) and ask
  again after a minute. Better to skip a crawl than to ignore a rule we failed to read. A seed whose
  robots.txt cannot be read makes the job **FAILED** (we could not find out whether crawling is allowed);
  a seed the owner forbids is **COMPLETED with 0 pages** and "blocked by robots.txt: 1" (an outcome, not a failure).
* **Fetched once per host** even when 50 workers arrive together (single-flight cache via `CompletableFuture`),
  remembered 24 h in memory and in `domain_state`, so a restart does not refetch every site.

### 2.2 Crawl-delay raises our pace, never lowers it
*Code: `RobotsService.effectiveDelayMs`*

The default pause between requests to one host is 1 second. If the site asks for more (`Crawl-delay: 5`)
we obey, up to a ceiling (30 s) so a site cannot stall us for a day. If it asks for *less*, we keep our own
default: being at least as polite as promised costs nothing. (The handoff said Crawl-delay "overrides" the
default; this is the conservative reading of it.)

### 2.3 Pacing with numbered slots, not a queue
*Code: `service/RateLimiterService`*

For each host we remember `nextSlot`, the earliest moment its next request may start. A worker takes the
current `nextSlot` as *its* slot and pushes `nextSlot` one delay further - one atomic compare-and-set.
Fifty workers asking at once receive slots now, +1 s, +2 s, ... in order, then each simply sleeps until its
own slot. No shared queue, no lock, no scheduler thread; sleeping is free on virtual threads. Sleeping wakes
every 200 ms to notice a cancel.

*Rejected:* a `DelayQueue`/scheduler per host (more moving parts), or per-host back-queues as in the Mercator
crawler (the "right" design for multi-site crawling at scale, but it would change the frontier's termination logic for
no benefit at this size).

---

## 3. Resilience

### 3.1 Retry only what can recover
*Code: `service/FetchService`, `politeness/Backoff`*

* **Transient** (retry): connection failures, timeouts, HTTP 408/429/500/502/503/504.
* **Permanent** (never retry): 404, 403, 410, any other 4xx; a bad certificate. The page really is not there.
* Up to 3 attempts, pause = `500 ms x 2^n` plus up to 25% **jitter** (so a hundred failures do not all retry in the same instant), capped.
* A server's `Retry-After` is honoured but capped at 10 s: a server cannot park a worker for an hour.

### 3.2 A circuit breaker per host
*Code: `politeness/CircuitBreaker`, `service/CircuitBreakerService`*

After 5 failed requests **in a row** the host's circuit *opens*: its URLs are skipped instantly instead of
each waiting for another timeout. After 30 s one **trial** request is let through (*half-open*): success
closes the circuit, failure re-opens it. Details that matter:

* A 404 is a *healthy* host answering - it does not count against it; only unhealthy answers do.
* Only the trial request may close an open circuit - a slow answer from before the trip cannot.
* The breaker is consulted **twice**: a cheap look before queueing for a pacing slot (a dead host is skipped
  at once, not after waiting its turn) and the real permit *after* the wait (the circuit may have tripped while asleep).
* The state machine takes an injectable clock, so its tests move time by hand and never sleep.
* Hand-written to show the idea; Resilience4j is the production library. State changes are saved in `domain_state`.

### 3.3 One bad page cannot hurt the crawl
Every worker task catches everything and always marks itself finished; a crash on one page increments the
error counter and the engine carries on. After a restart, jobs left "RUNNING" by a crash are marked
FAILED (`service/JobRecovery`) - the in-memory frontier is gone, so they could never finish. (This assumes a single instance; several instances would need a per-job heartbeat.)

---

## 4. Fetching safely

*Code: `service/HttpFetcher`*

| Danger | Defence |
|---|---|
| A server sends gigabytes | The body is streamed and **cut off at 2 MiB** (`crawler.fetch.max-body-bytes`). 2 MiB x 50 simultaneous requests is a 100 MB worst case; the 5 MB first suggested would have been 250 MB on a 400 MB heap. |
| A "page" that is a 500 MB video | **Content-type guard:** if the server says it is not HTML the body is never downloaded; the page is recorded with its type and no text. |
| A server that dribbles a body one byte a minute | The JDK request timeout only covers the wait for the first bytes. A **watchdog** closes the connection when the whole exchange exceeds 30 s. |
| A redirect to an internal address | Redirects are followed by our own code, **every hop** re-checked by `UrlGuard` (and robots.txt). |
| A zip bomb as a gzipped sitemap | Compressed size capped; decompression stops at 2x the cap and the file is refused. |

*Why the JDK `HttpClient`:* the project requirement (no third-party HTTP library), and it is good enough.

---

## 5. Data and search

### 5.1 PostgreSQL only
*Code: `docker-compose.yml`, `PostgresTestConfig`*

One database everywhere (Docker locally, managed in production, a throwaway container in tests) removes "works
on H2, breaks on Postgres" and is what makes real full-text search possible. The price is that Docker Desktop is
needed to run the app and the tests. An embedded H2 was used for the first two milestones and removed.

### 5.2 Hybrid persistence: JDBC where it matters, JPA elsewhere
*Code: `jdbc/PageJdbcDao`, `entity/*`*

The hot path (save a page and all its links; search) is plain **JDBC**: one explicit transaction
(`setAutoCommit(false)`, `commit`, `rollback`), batched link inserts, `SQLState 23505` to recognise a
duplicate row as "already seen" rather than an error, bound parameters everywhere. This is the course's JDBC
material made real. Job rows and the rarely-written `domain_state` use JPA, where object mapping is the better fit.
`JdbcTemplate` would be the production-friendly middle road.

### 5.3 The schema belongs to Flyway, and Hibernate only checks it
*Code: `src/main/resources/db/migration/V1..V3`, `application.properties`*

Numbered, forward-only SQL migrations create the tables; Hibernate runs with `ddl-auto=validate`, which
**refuses to start** if an entity no longer matches the schema. Every environment (laptop, tests, production)
runs the same SQL, and every test run proves the migrations apply to an empty database *and* that the entities still match them.
`V1` is the schema Hibernate created in milestone 2; an existing development database is adopted as "already at V1"
(`baseline-on-migrate`), so no data was lost in the switch.

### 5.4 Search in the database
*Code: `V3__title_and_full_text_search.sql`, `PageJdbcDao.search`*

PostgreSQL's built-in full-text search: a **generated `tsvector` column** (words reduced to stems - "running" and
"runs" both become "run" - stop words dropped, positions kept; title words weighted above body words) behind a
**GIN index**, queried with `websearch_to_tsquery` and ranked with `ts_rank_cd` (rewards matching words that sit close together).
`websearch_to_tsquery` understands what people type - plain words, `"exact phrases"`, `OR`, `-excluded` - and *never raises a
syntax error*, so no search text can break the query; it also only ever travels as a bound parameter.

*Rejected:* `LIKE '%word%'` (no ranking, no stemming, scans every row), Elasticsearch/Lucene (another service to run for
a few thousand pages).

*Snippets:* matches are marked with the plain characters `«` and `»`, not HTML tags. The page text is untrusted; the
dashboard turns the markers into `<mark>` elements itself and writes everything else as text. A page containing
`<script>` therefore cannot turn a search result into markup.

### 5.5 Everything is capped
Extracted text is cut at a paragraph after 300,000 characters (also keeps a single `tsvector` far below PostgreSQL's 1 MB limit);
links per page 500; search text 200 characters; result pages 200 rows; CSV export 10,000 rows.

### 5.6 A fingerprint of every page (SimHash)
*Code: `fingerprint/SimHash`, called by `PageProcessor`; stored in `page.content_fingerprint` (PRD FR-6)*

Every stored page carries a 64-bit **SimHash** of its text, as 16 hex digits. A page with no text gets `NULL`, so empty
pages never look like duplicates of each other.

*Why not an ordinary hash?* SHA-256 of a text changes completely when one character does, so it can only answer
"identical or not". With SimHash two fingerprints are compared by counting the bits in which they differ: a few bits
means "nearly the same page", about 32 of 64 means "unrelated". How many bits move, measured on a 150-word sample page and
on the real text of the page from the live-site check in section 6:

| Change to the page | sample page | real page |
|---|---|---|
| same words, other capitals / spacing / punctuation | 0 | 0 |
| a "last updated" stamp added | 3 | 2 |
| a stamp and an advert line added | 7 | 5 |
| one word replaced | 3 | 5 |
| one paragraph rewritten (a third of the page) | 18 | - |
| unrelated text | 34 | 31 |

An ordinary hash moves about half of its bits whatever the change (SHA-256 on the real page: 47-55%).

*How:* lower-case words, then windows of 3 words ("shingles", so a little word order counts), then a 64-bit hash of each
(FNV-1a plus the murmur3 finaliser); every shingle votes +1 or -1 on each of the 64 bits and the majority decides each bit.
About 100 lines, written by hand to show the mechanism. A test pins one known value, because changing the recipe would make
every stored fingerprint incomparable with the new ones.

*Honest limit:* SimHash says **how much** changed, not **whether it matters**. On pages this short a timestamp and an advert
(5-7 bits) move as many bits as one replaced word (3-5 bits), so no single threshold separates them. A Watchtower built on it
would need a threshold per watched page (0 = alert on any change); an ordinary hash beside it answers "did anything change
at all?". Pages stored before this was added (older test crawls) simply have no fingerprint.

---

## 6. Content extraction

*Code: `service/ContentExtractorService`*

A readability-style heuristic, in four steps: **remove** what is never content (scripts, forms, nav, header, footer, aside, hidden
elements, and anything whose class/id looks like furniture - `cookie-banner`, `share-buttons` - *unless* the same name also says
"content", as Mozilla's Readability does); **find the main block** (`<article>`/`<main>` if declared, else score blocks by the prose
inside them: long paragraphs, commas, little link text); **write paragraphs** (blank line between blocks, link-only fragments dropped,
a heading with nothing under it dropped); **never return nothing** (fall back to the plain body text).

*A real-world check (2026-11-25):* pointing the crawler at a modern Next.js site (a component-library page) exposed a
genuine bug. The page came back as one 2,700-character blob of menu text instead of its article. Cause: React
"streaming" pages ship the real content inside `<div hidden id="S:0">` and move it into place with a tiny script, and the
extractor's rule "drop everything marked `hidden`" threw away the whole page. A browser runs the script, so people never
notice; a crawler that does not run scripts must read the content where it sits. Fix: segments with a React streaming id
(`S:<number>`) are un-hidden before cleaning; ordinary hidden blocks stay hidden (both cases are tested). The same page
now yields 83 clean paragraphs. Lesson: test on real sites, not only on pages you wrote yourself.

The same crawl also met a limit that no extractor can fix: the other nine pages it fetched from that site (home page,
docs) are drawn entirely in the browser. For those the server sends a `<body>` that is only empty
`<template data-dgst="BAILOUT_TO_CLIENT_SIDE_RENDERING">` markers (about 450 characters of markup, no paragraph, no link; the
real content exists only as script data). They are stored with 0 characters and 0 links, which is the correct answer for a
crawler that does not run JavaScript, and the clearest real example of why a Playwright fallback exists.

*Honest limit:* it is a heuristic. It will occasionally keep a stray caption or lose a short sidebar note. And anything a
page draws with JavaScript *after* loading (for example the interactive demo on that same page) is invisible to it - the
documented reason a headless-browser fallback (Playwright) would be the next step. Boilerpipe or Readability4J are
the library alternatives; writing it directly shows the idea. The tests use pages shaped like real ones (news article with menu,
cookie banner, sidebar, footer; div-soup with no semantic tags; a megabyte of inline script; unclosed tags).

---

## 7. API and dashboard

### 7.1 One error shape, honest status codes
*Code: `controller/ApiExceptionHandler`*

Every failure returns `{status, error, message, path, timestamp, fieldErrors?}`: 400 bad input or refused URL, 401 missing key,
404 unknown, 405 wrong method, 409 cancel on a finished job, 429 too many crawls running (with `Retry-After`). The catch-all
returns "something went wrong (reference ab12cd34)" and logs the stack trace under that reference: internals never reach the caller.

### 7.2 A static page, not a framework
*Code: `src/main/resources/static`*

One HTML file, one stylesheet, one script, **no build step, no CDN, no external fonts.** One deployment target, nothing to compile or
break, and it works offline in the demo. The script builds every element with a helper that cannot parse markup; a test fails if
the script ever uses `innerHTML` and its relatives. Colour, spacing and type are CSS variables; the dark theme only redefines the variables;
it works from phone width up, respects reduced-motion, and every control is reachable and labelled for keyboard and screen readers.

*Rejected:* React/Vue (a second build pipeline for a screen that is not where the marks are), Thymeleaf (server-rendered pages would
need the crawled text escaped on the server; with `textContent` on the client the safe path is the default).

---

## 8. Security

A crawler is a server that makes requests to addresses chosen by strangers, and stores text written by strangers. That is the whole threat model.

| Threat | Defence | Code |
|---|---|---|
| **SSRF** - make the server fetch `localhost`, `169.254.169.254` (cloud metadata), the LAN | http/https only; host must not resolve to loopback/private/link-local/multicast; re-checked on every redirect hop and on robots/sitemap fetches | `UrlGuard`, `HttpFetcher` |
| DNS rebinding (hostile DNS answers differently the second time) | **Accepted risk**, documented. Closing it needs the HTTP client to connect to the exact address that was validated, which the JDK client cannot do. | `UrlGuard` Javadoc |
| Self-inflicted DoS | page cap, depth cap, body-size cap, total-time watchdog, redirect-hop limit, concurrency caps, per-job time budget | engine, `HttpFetcher` |
| Getting the server banned | robots.txt, per-host pacing, identifiable User-Agent, same-site default | politeness classes |
| **Stored XSS** via crawled text | text is only ever written as text nodes; matches marked with `«»` not tags; a strict **Content-Security-Policy** (own scripts only, no inline code, no framing) as a second, independent layer | `app.js`, `SecurityHeadersFilter`, `DashboardTests` |
| **CSV injection** - a title like `=HYPERLINK(...)` runs when the report is opened in Excel | cells starting with `= + - @` get a leading `'` | `CsvExport` |
| Unauthenticated "start a crawl" on a public URL | shared secret in `X-API-Key` for every state-changing request, compared in constant time; limits on pages and concurrent crawls | `ApiKeyFilter` |
| SQL injection / search injection | prepared statements with bound parameters everywhere; `websearch_to_tsquery` cannot raise syntax errors | `PageJdbcDao` |
| ReDoS via hostile robots.txt patterns | hand-written matcher, timing-tested | `RobotsRules` |
| XXE / entity bombs in a sitemap | JSoup's XML parser does not process DTDs or external entities (a test feeds it a bomb) | `SitemapParser` |
| Leaking internals in errors | one error shape, no stack traces, reference ids | `ApiExceptionHandler` |
| Password in the database URL leaking to logs | `DATABASE_URL` is converted without ever printing it | `DatabaseUrlEnvironmentPostProcessor` |

The API key is deliberately simple, demo-grade protection (one shared secret). The production answer is real authentication - Spring Security with users or tokens.
There are no cookies, so CSRF does not apply; no CORS headers are sent, so other websites cannot call the API from a browser.

---

## 9. Deployment

* **Docker, two stages** (`Dockerfile`): compile with the JDK, run with a JRE as an unprivileged user; `MaxRAMPercentage=65` and
  `ExitOnOutOfMemoryError` so a small host is not exhausted and a sick process is replaced, not left limping.
* **`DATABASE_URL` just works** (`DatabaseUrlEnvironmentPostProcessor`): hosting platforms hand over `postgres://user:pw@host/db`; JDBC wants a different shape. The app converts it itself, so deploying means wiring up one variable.
* **`render.yaml`** describes the service *and* its database in one file (a Render "Blueprint"); `docs/DEPLOY.md` is the step-by-step.
* **CI** (`.github/workflows/ci.yml`) builds and tests from scratch on every push; **Dependabot** watches the libraries.
* **Single instance**: the frontier lives in memory and `JobRecovery` assumes no other instance shares the database. Scaling out is the first item in section 12.

---

## 10. Testing

* **Real PostgreSQL**, not a fake: a throwaway container per test run (Testcontainers) - so the migrations, `validate`, JDBC, full-text search and the generated column are all exercised for real.
* **A real website, in the test JVM** (`TestSite`): serves pages and robots.txt/sitemaps and misbehaves on purpose (fails twice then works, redirects, wrong content type, huge body, one byte per 100 ms). No test touches the internet.
* **Time is injectable** in the pure logic (circuit breaker, rate limiter), so tests move the clock by hand and never sleep for correctness.
* **Concurrency is asserted, not hoped for**: peak simultaneous requests, exactly-once fetching under 20 racing workers, the in-flight cap with 8 requests and 2 permits, the "slow page still in flight" case that breaks naive termination detection, and a regression test for the nondeterministic-depth bug.
* **The real API over real HTTP** (`ApiTests`): API key, error shapes, limits, a whole crawl -> search -> read -> CSV round trip.
* Rule: a test must be able to fail. Where a result depends on timing, the assertion has a tolerance and a message that says what was measured.

---

## 11. Not built, and why

Milestones 5 and 6 were left out on purpose (scope was set to milestones 1-4). They are designed, and the groundwork exists:

| Feature | Design | What already exists |
|---|---|---|
| **Crawl graph** | `GET /crawls/{id}/graph` returns pages as nodes and `link` rows as edges (capped at 500 nodes, highest in-degree first); drawn client-side with Cytoscape.js, coloured by depth. | Every edge is stored in `link` during the crawl. |
| **Watchtower** | A `WatchTarget` (one URL, an interval) rechecked by a scheduler; the page text is fingerprinted with **SimHash** (a hash where *similar texts get similar bits*, so cosmetic changes - a rotating ad, a timestamp - stay below the alert threshold, unlike a plain hash - though on short pages that margin is thin, see section 5.6); a real change saves a `PageSnapshot`, posts to a Discord webhook (behind the same SSRF guard) and shows an old-vs-new diff. Interval halves on change and doubles on quiet. | Every page already stores its SimHash (section 5.6); the fetch/extract pipeline; the SSRF guard. |
| Playwright for JS-rendered sites | One headless browser context per page fights the concurrency model and burns memory; kept as a documented single-site fallback. | The fetcher is behind one class, so a second implementation could be added for chosen hosts. |
| Bloom-filter dedup, Redis/Kafka frontier | The "how would this scale?" answers: dedup off the single-DB unique constraint onto a distributed structure; a shared frontier across instances. | `FrontierQueue` and the unique constraint are the two pieces that would be replaced. |

*Prior art to cite:* `crawler4j`, `StormCrawler`, Apache Nutch (crawlers) and `changedetection.io` (the Watchtower idea). **"Why not just use crawler4j?"** - the frontier, de-duplication, politeness and failure handling are the substance of the course project; they are built directly to show the mechanics. Java 21 virtual threads are also a genuine differentiator: those libraries predate them.

---

## 12. Honest limits

* **Scale:** hundreds to a few thousand pages per crawl, not the internet. One instance, in-memory frontier, one database.
* A crawl **cannot resume** after a restart (the frontier is memory); it is marked FAILED and can be started again.
* **JavaScript-rendered pages** show only what the server sent; JSoup does not run scripts.
* **Politeness is per host, not per IP**: two hostnames on one machine are paced separately.
* **DNS rebinding** remains possible (see section 8).
* The content extractor is a **heuristic**; the search is **English-stemmed** (other languages are matched but not stemmed).
* A level of the crawl waits for its slowest page before the next level begins.
* One crowded polite site can occupy the shared worker slots and delay other sites' URLs in the same crawl (the fix would be per-host back-queues).

Knowing the ceiling of what was built is worth more than pretending there is not one.
