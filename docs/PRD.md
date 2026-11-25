# Product Requirements Document — Java Web Crawler

| | |
|---|---|
| **Project** | Concurrent Web Crawler & Content Extractor |
| **Course** | Advanced Java |
| **Version** | 1.1 |
| **Date** | 2026-09-09 (updated 2026-11-25) |
| **Owner** | Eshaan (sole developer) |
| **Status** | **Milestones 1–4 complete** (crawler, politeness & resilience, search, API, dashboard, deployment files). Milestone 5 (crawl graph, Watchtower) and 6 (stretch) are designed but not built — see §11 and `docs/DECISIONS.md`. |
| **Related** | `crawler-project-handoff.md` (engineering design spec), `README.md`, `docs/DECISIONS.md`, `docs/DEPLOY.md` |

---

## 1. Summary

A web crawler, written in Java 21, that starts from a set of seed URLs, follows
links to discover more pages, downloads each page, strips it down to clean
readable text, and stores everything in a relational database through Hibernate.
Results are exposed over a REST API and a small browser dashboard.

Two features lift it above a typical student crawler:

1. **Crawl graph** — a visual map of which page links to which, drawn in the browser.
2. **Watchtower** — pick one URL and have the system re-check it forever on a
   schedule, alerting (via webhook) only when the *meaningful* content changes.

It is deliberately **not** internet-scale. Target volume is hundreds to a few
thousand pages per crawl job. The value is in demonstrating real concurrency and
system design, not raw throughput.

---

## 2. Problem & motivation

Gathering structured information from websites by hand is slow and repetitive.
A crawler automates discovery + extraction, but a *correct* crawler is
surprisingly hard: it must be polite to servers, survive failures, avoid
visiting the same page twice, and know when it is actually finished even though
its workers keep adding new work.

For the course, the goal is to show mastery of:

- Java's modern concurrency model (virtual threads, `java.util.concurrent`)
- System design: queues, back-pressure, rate limiting, circuit breaking
- Persistence with an ORM
- Building and deploying a real Spring Boot service

Off-the-shelf libraries (crawler4j, StormCrawler) would hide exactly the
mechanics being assessed, so the frontier queue, deduplication, and politeness
logic are built directly.

---

## 3. Goals & non-goals

### Goals

- **G1** — Crawl a site concurrently from seed URLs, bounded by depth, page count, and domain scope.
- **G2** — Be a well-behaved bot: honour `robots.txt`, sitemaps, and `Crawl-delay`; rate-limit per domain.
- **G3** — Survive transient failures with retry/backoff; isolate bad domains with a circuit breaker.
- **G4** — Persist jobs, pages, links, and per-domain state durably (PostgreSQL in production).
- **G5** — Expose a REST API and a thin dashboard for starting jobs, checking status, and searching results.
- **G6** — Render a crawl graph (pages as nodes, links as edges) in the browser.
- **G7** — Detect meaningful content change on a watched URL and fire a webhook alert with a diff view.
- **G8** — Deploy to a public URL (Render or Railway) as a single Spring Boot fat jar.

### Non-goals (explicitly out of scope for v1)

- Distributed multi-instance crawling with a shared Redis/Kafka frontier.
- Headless-browser (Playwright) crawling as the primary fetch path.
- Auto-discovering a site's private JSON API from browser network traffic.
- LLM-based auto-tagging or classification of crawled pages.
- Real-time WebSocket streaming of the crawl graph (v1 graph is query-on-demand).
- Any integration with unrelated projects. This is standalone.

---

## 4. Users & use cases

| Persona | Description | Primary needs |
|---|---|---|
| **Operator** | The developer running crawls (also the demo driver) | Start a job, watch progress, search extracted text, view the graph |
| **Evaluator** | Course examiner reviewing the live deployment | Open a URL, try a crawl, see it work and read the results |
| **Watcher** | Someone monitoring a page for changes | Register a URL + interval + webhook, get alerted only on real changes, see what changed |

### Representative user stories

- As an **operator**, I submit `{seedUrls, maxDepth, maxPages, domainScope}` and get back a `jobId` immediately, so I can poll progress.
- As an **operator**, I search a completed job's pages for a phrase and get results ranked by relevance.
- As an **operator**, I open the crawl graph for a job and can see hub pages and dead ends at a glance.
- As a **watcher**, I register `https://example.com/pricing` on a 6-hour interval; when the price text changes I get a Discord message and can open a highlighted before/after diff.
- As an **evaluator**, I visit the deployed URL, start a small crawl of a public site, and see pages appear in the dashboard within seconds.

---

## 5. Functional requirements

Priority: **M** = Must (v1), **S** = Should, **C** = Could (stretch).

### 5.1 Crawl engine

| ID | Requirement | Pri |
|---|---|---|
| FR-1 | Accept a crawl job with seed URLs, max depth, max pages, and domain scope (`SAME_DOMAIN` / `SUBDOMAINS` / `ANY`). | M |
| FR-2 | Fetch pages concurrently using a shared frontier queue; workers pull URLs and push newly discovered links back onto the same queue. | M |
| FR-3 | Extract outbound links from fetched HTML and enqueue those in scope and under the depth limit. | M |
| FR-4 | Never store the same URL twice within one job (deduplication). | M |
| FR-5 | Stop a job when `maxPages` is reached, when the frontier is empty **and** no fetch is in flight, or on explicit cancel. | M |
| FR-6 | Record, per page: URL, domain, fetch time, HTTP status, depth, clean text, content fingerprint. | M |
| FR-7 | Parse a site's `Sitemap:` XML when present and seed the frontier from it, prioritising recently-changed URLs via `lastmod`. | S |
| FR-8 | Optional Playwright fallback to fetch one JavaScript-rendered site. | C |

### 5.2 Politeness

| ID | Requirement | Pri |
|---|---|---|
| FR-9 | Fetch and cache `/robots.txt` per domain before crawling it. | M |
| FR-10 | Check `Disallow` rules before every fetch; skip disallowed URLs. | M |
| FR-11 | Rate-limit requests per domain (default configurable delay). | M |
| FR-12 | Honour `Crawl-delay` from `robots.txt` when present; it overrides the default. | M |
| FR-13 | Send a descriptive, identifiable `User-Agent`. | M |

### 5.3 Resilience

| ID | Requirement | Pri |
|---|---|---|
| FR-14 | Retry transient failures (timeouts, 5xx) with exponential backoff, capped at 3 attempts. | M |
| FR-15 | Do not retry permanent failures (404, robots disallow, malformed URL). | M |
| FR-16 | Circuit-break a domain that fails repeatedly: stop hitting it instead of retrying forever. | M |
| FR-17 | Isolate each worker task in try/catch so one bad page cannot kill the pool. | M |
| FR-18 | Count and expose per-job error totals. | M |

### 5.4 Persistence & API

| ID | Requirement | Pri |
|---|---|---|
| FR-19 | Persist all entities in **PostgreSQL only** — a Docker container for local development, a managed instance in production, a throwaway Testcontainers instance for tests (no H2; the same database everywhere). **Hybrid persistence:** Hibernate/JPA owns the schema and `CrawlJob`; plain **JDBC** (`PageJdbcDao`) owns the crawl hot path — pages and links, written in one transaction per page with batch inserts. | M |
| FR-20 | `POST /crawls` — start a job and return `jobId` immediately (the crawl runs in the background). Seeds must be public http(s) URLs. | M |
| FR-21 | `GET /crawls/{jobId}` — status: pages fetched, pages queued, pages in flight, error count. `POST /crawls/{jobId}/cancel` stops a running job. `GET /crawls/{jobId}/pages` lists crawled URLs (paged). | M |
| FR-22 | `GET /crawls/{jobId}/pages?query=` — full-text search over extracted content, ranked by relevance (Postgres `tsvector`/`tsquery`, not `LIKE`). | M |
| FR-23 | `GET /pages/{id}` — full clean text of one page. | M |
| FR-24 | `GET /crawls/{jobId}/graph` — nodes (pages) and edges (links) for the job, computed on demand from existing tables. | M |
| FR-25 | Expose `/actuator/health` for deployment health checks. | M |

### 5.5 Dashboard

| ID | Requirement | Pri |
|---|---|---|
| FR-26 | A browser dashboard (Thymeleaf or a single static HTML page calling the API) to start a job, see status, and search pages. | M |
| FR-27 | Render the crawl graph client-side with a force-directed layout (D3 / vis.js / Cytoscape). | M |
| FR-28 | Graph refreshes by re-querying after a job finishes (no live streaming in v1). | M |

### 5.6 Watchtower (adaptive change detection)

| ID | Requirement | Pri |
|---|---|---|
| FR-29 | `POST /watch` — register a `WatchTarget`: URL, check interval, notify webhook URL. | M |
| FR-30 | A scheduler re-fetches each `WatchTarget` on its interval. | M |
| FR-31 | Compute a SimHash fingerprint of the clean text and compare to the stored one; treat as "changed" only past a similarity threshold. | M |
| FR-32 | On a real change: save a new `PageSnapshot` and POST a notification to the configured webhook (Discord for the demo). | M |
| FR-33 | `GET /watch/{id}/history` — snapshot history and a highlighted old-vs-new text diff. | M |
| FR-34 | Use `lastmod` / observed change frequency to adapt the effective check interval. | S |

---

## 6. Non-functional requirements

### 6.1 Performance & scale

| Aspect | Target |
|---|---|
| Pages per crawl job | Up to ~5,000 (typical: hundreds to low thousands) |
| Concurrent in-flight HTTP requests | Bounded by a `Semaphore`, default 50, configurable |
| Threads | Virtual threads — one per fetch task; thread count is not the limiting resource |
| Per-domain request rate | Default 1 request / second, overridden by `Crawl-delay` |
| Job start latency | `POST /crawls` returns a `jobId` in < 200 ms; crawling proceeds asynchronously |
| Search latency | < 1 s for full-text search over a single job's pages at target volume |
| Storage | < 100 MB per large job (≈ 5,000 pages × ~10 KB clean text + link rows); fits a free-tier Postgres |

### 6.2 Reliability

- A single malformed page, timeout, or 5xx must not fail the job or crash a worker.
- A crash mid-crawl loses in-memory frontier state (accepted trade-off for v1; see §9). Persisted pages survive.
- The watchtower scheduler must keep running for days without leaking threads or memory.

### 6.3 Security & ethics

- Respect `robots.txt` and rate limits at all times; the crawler must be safe to point at real public sites.
- No crawling behind authentication; no form submission; `GET` only.
- Webhook URLs are user-supplied and called as-is; document that they are trusted input from the operator.
- No secrets in the repo. Database credentials and webhook config come from environment variables in production.

### 6.4 Portability & deployment

- Runs from a single `java -jar` fat jar; no external services required beyond a database.
- Local dev needs JDK 21 and Docker Desktop (the database is a PostgreSQL container started with `docker compose up -d`).
- Production: Render or Railway, with their managed PostgreSQL attached via `JDBC_DATABASE_URL`.
- Configuration via environment variables (`JDBC_DATABASE_URL`, `_USERNAME`, `_PASSWORD`, `PORT`); the defaults point at the local Docker database.

### 6.5 Observability

- Structured logs at each pipeline stage (fetch, extract, persist, job lifecycle).
- `/actuator/health` and `/actuator/info` exposed.
- Per-job counters: pages fetched, pages queued, errors.

### 6.6 Maintainability

- Package-by-feature layout under `com.eshaan.crawler` (config, controller, frontier, service, repository, entity, dto).
- `CrawlOrchestrator` stays thin — it coordinates, it never fetches or parses.
- Automated tests for each milestone; the pipeline is proven end-to-end before concurrency is added.

---

## 7. System architecture

```
        Seed URLs
            |
            v
   +--------------------+     new links found
   |  Frontier queue    |<--------------------------+
   |  (BlockingQueue,   |                           |
   |   dedup, rate-     |                           |
   |   limit gating)    |                           |
   +--------------------+                           |
            |                                       |
            v                                       |
   +--------------------+   fetch + parse            |
   |  Fetcher pool      |---------------------------->
   |  (virtual threads, |
   |   Semaphore cap)   |
   +--------------------+
            |
            v
   +--------------------+
   |  Persistence       |   Hibernate / Spring Data JPA
   |  PostgreSQL        |
   +--------------------+
            |
            v
   +--------------------+
   |  REST API +        |   Spring MVC + Thymeleaf / static HTML
   |  Dashboard + Graph |
   +--------------------+

   Watchtower runs alongside: WatchScheduler -> re-fetch -> SimHash compare
   -> on change: save PageSnapshot + POST webhook
```

**Components**

| Component | Responsibility |
|---|---|
| `CrawlController` / `WatchController` | HTTP surface; validation; no business logic |
| `CrawlOrchestrator` | Job lifecycle; wires frontier + services; thin coordinator |
| `FrontierQueue` | Shared queue of `UrlTask(url, depth, jobId)`; in-flight tracking; dedup |
| `FetchService` | HTTP GET via `java.net.http.HttpClient`; retry/backoff |
| `RobotsService` | Fetch, cache, and evaluate `robots.txt` + sitemap |
| `RateLimiterService` | Per-domain pacing |
| `LinkExtractorService` | Pull outbound links from HTML (JSoup) |
| `ContentExtractorService` | Strip boilerplate, keep clean text (JSoup) |
| `fingerprint/SimHash` (planned as `FingerprintService`) | **Built** (FR-6): 64-bit SimHash of the clean text, stored with every page; using it for change detection is M5 |
| `WatchSchedulerService` | Re-check `WatchTarget`s on interval; fire webhooks |
| `*Repository` | Spring Data JPA persistence |

**Concurrency model**

- Fetching is I/O-bound, so the fetcher pool uses **virtual threads**
  (`Executors.newVirtualThreadPerTaskExecutor()`), which need Java 21.
- A `Semaphore` caps total in-flight requests independently of thread count.
- Workers are both consumers and producers of the frontier, so "queue empty" ≠
  "job done". Termination is detected by tracking **queue size and an atomic
  in-flight counter together** (via `Phaser` or an atomic counter + condition
  variable); the job completes only when both reach zero.

---

## 8. Data model

| Entity | Fields | Notes |
|---|---|---|
| **CrawlJob** | id, seedUrls, maxDepth, maxPages, domainScope, status, errorCount, robotsSkipped, circuitSkipped, retryCount, sitemapUrls, createdAt | One per crawl request; the counters explain why fewer pages were stored than links seen |
| **Page** | id, crawlJobId (FK), url, domain, fetchedAt, httpStatus, depth, contentType, title, cleanText, contentFingerprint, *searchVector* | Unique on `(crawlJobId, url)` — the dedup mechanism. `searchVector` is a `tsvector` that PostgreSQL maintains itself (generated column + GIN index) |
| **Link** | id, sourcePageId (FK), targetUrl, discoveredAt | Edges for the crawl graph |
| **DomainState** | domain (PK), lastFetchedAt, robotsFetchedAt, robotsStatus, cachedRobotsRules, crawlDelaySeconds, sitemapUrls, breakerState, consecutiveFailures, breakerOpenedAt, updatedAt | Per-host politeness memory: the robots.txt that was fetched and the state of the host's circuit breaker |
| **WatchTarget** | id, url, checkIntervalSeconds, lastFingerprint, lastCheckedAt, notifyWebhookUrl | One watched URL, checked forever |
| **PageSnapshot** | id, watchTargetId (FK), capturedAt, contentText, fingerprint | Fetch history for one watched URL; feeds the diff view and adaptive recrawl |

Relationships: `CrawlJob 1—* Page`, `Page 1—* Link`, `WatchTarget 1—* PageSnapshot`.

---

## 9. API specification (v1)

Built (Milestones 1–4). Every error has one shape: `{status, error, message, path, timestamp, fieldErrors?}`.
Anything that changes state needs the `X-API-Key` header when the server has a key configured.

| Method | Path | Request | Response |
|---|---|---|---|
| `POST` | `/crawls` | `{seedUrls[], maxDepth ≤10, maxPages ≤5000, domainScope}` | `201 {jobId, status}` + `Location` · `400` bad input / refused URL · `401` no key · `429` too many crawls running |
| `GET` | `/crawls?limit=` | — | the latest crawls, newest first, with live counters |
| `GET` | `/crawls/{jobId}` | — | `{jobId, status, seedUrls, maxDepth, maxPages, domainScope, createdAt, pagesFetched, pagesQueued, inFlight, errorCount, robotsSkipped, circuitSkipped, retries, sitemapUrls}` |
| `POST` | `/crawls/{jobId}/cancel` | — | `202 {jobId, result}` · `409` if not running · `404` if unknown |
| `GET` | `/crawls/{jobId}/pages?query=&limit=&offset=` | optional full-text query: plain words, `"phrases"`, `OR`, `-excluded` | `{query, total, limit, offset, results:[{id, url, title, httpStatus, depth, fetchedAt, rank?, snippet?}]}` — best match first; snippets mark matches with `«…»` |
| `GET` | `/crawls/{jobId}/export.csv` | — | CSV report of every crawled URL (UTF-8, formula-injection safe) |
| `GET` | `/pages/{id}` | — | `{id, jobId, url, domain, title, httpStatus, depth, contentType, fetchedAt, cleanText, linkCount, links[]}` |
| `GET` | `/domains?limit=` | — | what is known about each site: robots.txt outcome, crawl-delay, sitemaps, circuit-breaker state |
| `GET` | `/actuator/health` | — | `{status:"UP"}` |
| `GET` | `/` | — | the dashboard (static HTML + JS, no build step) |

Designed, not built (Milestone 5):

| Method | Path | Request | Response |
|---|---|---|---|
| `GET` | `/crawls/{jobId}/graph` | — | `{nodes:[{id,url,domain}], edges:[{source,target}]}` |
| `POST` | `/watch` | `{url, checkIntervalSeconds, notifyWebhookUrl}` | `201 {watchId}` |
| `GET` | `/watch/{id}/history` | — | `{snapshots:[...], diffs:[{from,to,htmlDiff}]}` |

---

## 10. Key technical decisions

| Decision | Choice | Rationale / when to revisit |
|---|---|---|
| Concurrency | Virtual threads, not a fixed platform-thread pool | I/O-bound work; removes the artificial thread ceiling. Rate limiter does the real pacing. |
| In-flight cap | `Semaphore` on total concurrent requests | Cheap threads ≠ safe to open unlimited connections |
| Termination | Track queue size + atomic in-flight count; done when both are 0 | The single hardest part of the concurrency design |
| Database | **PostgreSQL only** (Docker locally, managed in production, Testcontainers in tests) | Decided 2026-11-22: one database everywhere removes "works on H2, breaks on Postgres" surprises and unlocks Postgres full-text search (`tsvector`) in M4. Cost: Docker Desktop is required to run the app and the tests. An embedded H2 was used in M1–M2 and removed. |
| Persistence | **Hybrid:** JPA for the schema and `CrawlJob`; raw **JDBC** for pages + links | JDBC gives explicit transactions, batch inserts and SQLState-based duplicate detection on the hot path, and shows the JDBC API directly. JPA stays where object mapping is the better fit. Spring's `JdbcTemplate` is the production-friendly alternative. |
| Crawl order | **Level-by-level (breadth-first)**: all pages 1 click away, then 2, … parallel inside a level | A free-running queue made depth timing-dependent (identical crawls returned 22–24 pages). Levels make `maxDepth` the true shortest path and results reproducible; cost: a slow page delays the next level. |
| Termination | One counter, `pending = queued + in-flight`, finished at zero | Two separate numbers leave a gap between "taken off the queue" and "marked in flight". |
| SSRF guard | `UrlGuard`: http/https only, block loopback/private/link-local/metadata addresses, re-checked on every redirect hop | A crawler fetches user-supplied URLs; without it the server can be aimed at internal services. Residual risk: DNS rebinding (see `UrlGuard` Javadoc). |
| Frontier storage | In-memory `BlockingQueue` | Move to a DB-backed queue only if crash-resumability becomes a requirement |
| Dedup | Database unique constraint on `(jobId, url)` | Simple and correct. A Bloom filter is the "how would this scale" answer, not built for v1 |
| Fetching | JSoup + JDK `HttpClient` first | Playwright only as a documented single-site fallback; it fights the concurrency model |
| Change detection | SimHash + similarity threshold | Plain hashing alerts on every ad rotation and timestamp; SimHash catches *meaningful* change |
| Webhook | Discord webhook for the demo | One POST, no auth setup; email named as the production alternative |
| Web framework | Spring Boot | Raw Servlet/JSP only if an evaluator specifically requires it |
| Spring Boot version | **4.1.x** | Spec named 3.x, but 3.x is end-of-life and Spring Initializr no longer generates it. Design (package layout, entities, API) is unchanged; only some starter artifact names differ (`spring-boot-starter-webmvc`, split `*-test` starters). |
| Graph updates | Query-on-demand after each crawl | WebSocket live streaming is an explicit v2 upgrade |

---

## 11. Milestones & acceptance criteria

| # | Milestone | Acceptance criteria | Status |
|---|---|---|---|
| 1 | **Core pipeline** | Spring Boot skeleton; `CrawlJob` + `Page` entities; single-threaded fetch of a seed URL with JSoup; clean text saved to DB; end-to-end test green. | ✅ Done (2026-09-03) |
| 2 | **Concurrency** | Frontier queue; virtual-thread executor; link extraction feeding the frontier; in-flight-count termination detection; DB-constraint dedup; `Semaphore` cap. Test: a small multi-page site is fully crawled and terminates cleanly. | ✅ Done (2026-10-05) |
| 3 | **Politeness & resilience** | Per-domain rate limiter; `robots.txt` fetch/cache/check; sitemap parsing with `lastmod` ordering; retry/backoff; per-domain circuit breaker. Test: disallowed paths skipped; a flaky domain trips the breaker. | ✅ Done (2026-11-24) — 108 new tests, incl. robots parser, backoff, breaker state machine, pacing, sitemap ordering |
| 4 | **Content & API** | Boilerplate-stripping extraction; full REST surface; Postgres full-text search on the pages endpoint; dashboard. Test: search returns ranked results. | ✅ Done (2026-11-25) — extractor, ranked search, CSV, error shape, API key, dashboard, Dockerfile/Render/CI |
| 5 | **Special features** | Graph endpoint + client-side render; `FingerprintService` (SimHash); `PageSnapshot`; `WatchTarget`; scheduler; webhook; diff view. Test: a simulated content change fires the webhook and produces a diff. | ⬜ Not built — designed (see §5.6, §9). The `link` table already stores every edge the graph needs, and the SimHash of every page is already stored (FR-6, built 2026-11-25). |
| 6 | **Stretch** | Playwright fallback for one JS-heavy site. Only if 1–5 are done with time to spare. | ⬜ Not built — documented as a known limitation |

**Whole-project "done" (as scoped on 2026-11-24: milestones 1–4):** a deployable
service (Docker image, Render blueprint, CI) with a dashboard; a live crawl of a
site completes politely, survives failures, and can be searched with ranked
results and exported. The report explains the concurrency design and the known
scaling ceiling. The crawl graph and Watchtower remain as documented future work.

---

## 12. Risks & mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| Termination detection race conditions | Job hangs or ends early | Build it early (milestone 2), test with deliberate delays, prefer `Phaser` over hand-rolled locks |
| Solo developer, 4–5 week window alongside other work | Scope slip | Strict milestone order; stretch items are genuinely optional; non-goals stay non-goals |
| Free-tier host sleeps / limited resources | Demo failure | Keep memory modest; test the deployed jar early, not the night before |
| Crawling a hostile or huge site during the demo | Rate-limit bans, runaway job | `maxPages` hard cap; `SAME_DOMAIN` default; demo against a known small site |
| SimHash threshold poorly tuned | Watchtower spams or stays silent | Make the threshold configurable; test against a page with only cosmetic changes |
| Spring Boot 4 is newer, fewer tutorials | Time lost on version-specific issues | Design is version-independent; note the deviation in the report; pin exact versions |

---

## 13. Out of scope / future work

Everything in §3 non-goals, plus the stated scaling path for the report:

- A Redis- or Kafka-backed shared frontier across multiple crawler instances.
- Moving deduplication off the single-DB unique constraint onto a distributed structure (e.g. a partitioned Bloom filter).
- Live WebSocket streaming of the crawl graph.
- Email / Slack notification channels for the watchtower.
- Quartz instead of `ScheduledExecutorService` for durable, clustered scheduling.

Prior art to cite: `changedetection.io` (watchtower), `crawler4j` / `StormCrawler` (crawler). The point of building the mechanics directly is to demonstrate understanding, not to hide it behind a framework.

---

## 14. Team & responsibilities

| Member | Role |
|---|---|
| Eshaan | All design and implementation |
| Teammate 2 | Documentation and the written report; test cases |
| Teammate 3 | Demo script and slides, rehearsed against likely viva questions |

Non-coding members are briefed on a small set of concrete facts each; anything
deeper is routed back to the developer rather than improvised.

---

## 15. Open questions

- Deploy target: Render or Railway? (Both offer free attached Postgres — decide before milestone 4.)
- Dashboard: Thymeleaf server-rendered, or one static HTML page calling the API? (Leaning static + `fetch()` — one deployable, no template layer.)
- Graph library: D3, vis.js, or Cytoscape.js? (Decide at milestone 5 based on which handles a few hundred nodes most smoothly.)
- Full-text search: rely on Postgres `tsvector` only, or add a `GIN` index migration? (Index needed at target volume — confirm in milestone 4.)
