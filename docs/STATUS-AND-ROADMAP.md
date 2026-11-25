# Engineering Status & Roadmap — Java Web Crawler

| | |
|---|---|
| **Report date** | 2026-09-18 · **updated 2026-11-25** (see the banner below) |
| **Project start** | 2026-09-03 · self-paced, no fixed submission date |
| **Repo state** | 2026-09-18: `main` @ `6515561`, 5 commits, ~1,800 lines of Java · **2026-11-25:** milestones 1–4 complete, 218 tests, deployable |
| **Milestone** | **4 of 6 complete.** Milestones 5 (crawl graph, Watchtower) and 6 (stretch) are designed, not built, by decision. |
| **Owner** | Eshaan (sole developer) |
| **Companion docs** | `README.md` · `docs/PRD.md` · `docs/DECISIONS.md` · `docs/DEPLOY.md` · `demo-site/README.md` · `swing-prototype/README.md` |

> ### Update 2026-11-25 — milestones 3 and 4 delivered
>
> The sections below are the **2026-09-18 report**, kept as written because the debug log and
> security analysis are part of the project's story. What changed since:
>
> | Milestone | Result |
> |---|---|
> | **2** Concurrency | ✅ done 2026-10-05 (and PostgreSQL-only, 2026-11-22) |
> | **3** Politeness & resilience | ✅ **done 2026-11-24** — robots.txt (RFC 9309 parser), per-host pacing, retry with backoff, circuit breaker, sitemap seeding, size/content-type guards. 108 new tests. |
> | **4** Content, API, search, dashboard, deploy | ✅ **done 2026-11-25** — boilerplate-stripping extractor, ranked PostgreSQL full-text search, full REST API with one error shape, API key, CSV report, browser dashboard, Dockerfile, Render blueprint, CI, Flyway migrations. |
> | **5** Graph + Watchtower | ⬜ not built (designed: `docs/DECISIONS.md` §11) |
> | **5 (part)** Page fingerprint, PRD FR-6 | ✅ **done 2026-11-25** — every page stores a 64-bit SimHash of its text (`fingerprint/SimHash`, 16 hex digits, also returned by `GET /pages/{id}`); measured behaviour in `docs/DECISIONS.md` §5.6 |
> | **6** Stretch | ⬜ not built |
>
> **Known-issue ledger (section 3.2) — closed since the report:** K4 (size/content-type guard), K6 (bad URLs are
> now rejected with a clear 400), K7 (search runs on real PostgreSQL), K8 (Flyway + `validate`), K9 (`PORT`),
> K10 (`@RestControllerAdvice`), K12 (extractor edge-case tests), K14 (`CrawlerProperties.defaults()`), K15
> (jobs left RUNNING by a crash are marked FAILED at start-up), K17 (non-HTML answers are recorded, never parsed).
> **Still open:** K16 — DNS rebinding (accepted and documented, `docs/DECISIONS.md` §8); K13 stays true by
> design (the Swing prototype shows simulated data).
>
> **Security table (section 4):** S1 SSRF ✅ guard on every hop incl. robots/sitemap fetches · S2 DoS ✅ caps, size
> limit, total-time watchdog · S3 politeness ✅ · S4 stored XSS ✅ text-only rendering + CSP + a test that guards the
> script · S5 open API ✅ API key (demo-grade) · S7 search injection ✅ `websearch_to_tsquery` + bound parameter ·
> S8 ✅ actuator limited to health/info · S9 ✅ Dependabot · S10 log injection ✅ URLs are normalised before logging.
> S6 (webhooks) does not apply: Watchtower is not built.

---

## 1. Status at a glance

| # | Milestone | Status | Evidence |
|---|---|---|---|
| 1 | Core pipeline (single-threaded) | ✅ **Done** 2026-09-03 | `4e5bb54` — 3/3 tests green; live `POST /crawls` against example.com returned 201 + 1 page |
| — | Swing demo prototype (login, control panel, results + CSV) | ✅ Done 2026-09-09 | `6b7b5fb`, `6515561` — run end-to-end, screenshots taken |
| — | Documentation (README, PRD, explainer) | ✅ Done | `9297d14`, `b8849de` + two published pages |
| 2 | Concurrency (JDBC layer, frontier, virtual threads, termination) | ✅ **Done** 2026-10-05 | 36/36 tests green; live crawl of a 30-page site: 24 pages in 6 of 6 identical runs, `maxPages` exact, SSRF guard refuses localhost / metadata / LAN seeds |
| 3 | Politeness & resilience | ✅ **Done** 2026-11-24 | robots.txt, pacing, retry/backoff, circuit breaker, sitemap seeding; 144 tests green |
| 4 | Content, full API, search, dashboard, **deploy** | ✅ **Done** 2026-11-25 | ranked full-text search, REST API, dashboard, Docker/Render/CI files; all tests green |
| 5 | Crawl graph + Watchtower | ⬜ Not built | designed, see `docs/DECISIONS.md` §11 |
| 6 | Stretch (Playwright) | ⬜ Not built | documented limitation |

**Headline (2026-11-25):** milestones 1–4 are built and tested: the concurrent frontier, politeness and resilience, ranked search, the API and the dashboard all exist and are covered by automated tests, and the deployment files are ready. What remains is optional by decision — the two showcase features (crawl graph, Watchtower), designed but not built — plus the owner's own steps (GitHub repository, hosting account, filling in the poster). *(The 2026-09-18 headline read: "the plumbing is proven; everything that makes the project advanced is still ahead.")*

---

## 2. What exists today

### 2.1 Backend — Spring Boot 4.1.1 / Java 21 (`src/main/java/com/eshaan/crawler`)

| Layer | Files | Notes |
|---|---|---|
| Entities | `CrawlJob`, `Page`, `CrawlStatus`, `DomainScope` | `Page` has the `(crawl_job_id, url)` unique constraint reserved for M2 dedup; `contentFingerprint` column exists but is not populated until M5 |
| Repositories | `CrawlJobRepository`, `PageRepository` | derived queries `countByCrawlJob`, `existsByCrawlJobAndUrl` |
| Services | `FetchService` (JDK `HttpClient`), `ContentExtractorService` (JSoup), `CrawlOrchestrator` | orchestrator is thin; fetches seeds only, no link following (by design for M1) |
| API | `CrawlController` — `POST /crawls`, `GET /crawls/{id}` | validation via `@Valid`; 404 on unknown id; 400 on empty seeds |
| Config | `CrawlerProperties` (typed `crawler.*`), `HttpClientConfig` | PostgreSQL only (H2 removed 2026-11-22); connection via `JDBC_DATABASE_*` env vars, defaults = the local Docker container |
| Tests | `CrawlPipelineTests` ×2, `CrawlerApplicationTests` ×1 | hermetic — in-process `HttpServer`, no public network |

### 2.2 Swing prototype (`swing-prototype/`)

Three screens, pure JDK, no dependencies, ~900 lines: `LoginFrame` → `DashboardFrame` (form mirrors `POST /crawls`, jobs table, activity log) → `ResultsFrame` (crawled-URL table, live filter, **Download report (CSV)**). Not wired to the backend; job progress and pages are simulated. Demo credentials `admin` / `crawler123`.

### 2.3 Tooling

Temurin JDK 21.0.12 installed machine-wide; Maven wrapper committed (no system Maven needed); `java-web-crawler` builds a runnable fat jar (`target/crawler-0.0.1-SNAPSHOT.jar`, ~60 MB).

---

## 3. Debug report

### 3.1 Problems hit and fixed

| # | Area | Symptom | Root cause | Fix | Commit |
|---|---|---|---|---|---|
| D1 | Scaffold | Spring Initializr would not generate Spring Boot 3.x | 3.x reached end-of-life; Initializr only offers 4.0.x / 4.1.x | Target **Boot 4.1.1**; design unchanged; documented in PRD §10 | `4e5bb54` |
| D2 | Tests | `mvn test` ran 1 test, not 3 | Surefire only picks `*Test`/`*Tests`; my `CrawlPipelineIT` matched Failsafe's pattern | Renamed to `CrawlPipelineTests` | `4e5bb54` |
| D3 | Startup noise | Thymeleaf warned "Cannot find template location" | no `templates/` dir until M4 | `spring.thymeleaf.check-template-location=false` | `4e5bb54` |
| D4 | Swing | **Sign out quit the whole app** instead of returning to login | `dispose()` ran before the new frame existed → zero displayable windows → AWT event thread shut down | Create the next frame **before** disposing the current one (both directions) | `6b7b5fb` |
| D5 | Swing | Blue button rendered as a default grey Windows button | System look-and-feel repaints `JButton` and ignores `setBackground` | Custom `Theme.FlatButton` overriding `paintComponent` | `6b7b5fb` |
| D6 | Swing | `◂` / `▸` arrow glyphs drew as empty boxes | Segoe UI lacks those code points | Plain-text labels ("Back to control panel", "Open results") | `6515561` |
| D7 | Tooling | `java` not found in existing shells after install | winget set machine `PATH`/`JAVA_HOME`, but already-open shells keep the old environment | Re-read env from registry per shell; users open a fresh terminal | n/a |
| D8 | Tooling | Preview launcher started the wrong project (`sanket-web`) | `preview_start` reads the parent folder's `.claude/launch.json`, not the sub-project's | Added a `crawler` entry to the parent config | n/a |
| D9 | Swing | Typo `setФont` (Cyrillic Ф) in `LoginFrame` | keyboard/IME slip | Caught by compile, fixed before first commit | n/a |

### 3.2 Known issues and gaps

> **Update 2026-10-05 — Milestone 2 closed K1, K2, K3, K5 and K11** (async `POST /crawls`, live `pagesQueued`/`inFlight`, `@Max` caps, `UrlGuard`, `Link` table). The rows below are kept for history; the rest are still open.
>
> **Found and fixed during M2 (D10):** with a single free-running queue, `maxDepth` depended on thread timing — identical crawls stored 22, 23 or 24 pages, because a page's depth was the length of whichever path found it first. Fixed by crawling level by level (breadth-first), guarded by a regression test that fails against the old behaviour. Trade-off: a slow page delays the next level.
>
> **Update 2026-11-22 — H2 removed; PostgreSQL only.** K7 (search untestable on H2) and S8's H2-console exposure no longer exist. Tests start a throwaway PostgreSQL through Testcontainers, so they need Docker Desktop but never touch the development data in `crawler-db` (earlier test runs had left 19 junk jobs in it). All 36 tests pass on it.
>
> **New, open:** K15 — a job that is `RUNNING` when the app stops stays `RUNNING` in the database (the in-memory frontier is lost; a startup sweep should mark such jobs `FAILED`). K16 — `UrlGuard` resolves DNS separately from the HTTP client, so DNS rebinding can still slip a private address through; closing it means pinning the connection to the validated IP. K17 — non-HTML 2xx responses are stored as text until the M3 content-type check.

Ordered by how much they matter for the next milestones.

| # | Issue | Impact | Planned fix |
|---|---|---|---|
| K1 | **`POST /crawls` blocks** — `CrawlOrchestrator.startCrawl` fetches the seeds synchronously on the request thread | Violates PRD NFR "return a jobId in < 200 ms"; a slow site hangs the HTTP call | M2: save job → submit to executor → return immediately |
| K2 | `CrawlStatusResponse.pagesQueued` is hard-coded `0` | Status endpoint lies once a frontier exists | M2: read `FrontierQueue.size()` |
| K3 | No upper bound on `maxPages` / `maxDepth` (`@Min` only) | A client can request 5 000 000 pages | Add `@Max(5000)` / `@Max(10)` + config cap |
| K4 | `FetchService` reads every response as a `String` and never checks `Content-Type` or size | Binary/huge responses get parsed as HTML; a very large page can exhaust memory | M3: skip non-`text/html`; cap body at ~5 MB via a streaming body handler |
| K5 | URL scheme is not restricted (`http`, `https`, `file`, …) | See security §4 — SSRF surface | M2: allow only `http`/`https`; reject private/loopback ranges |
| K6 | Malformed seed URL fails deep inside the orchestrator (caught, counted as an error) | User gets a "FAILED" job instead of a 400 | Validate URL syntax in `CrawlRequest` (custom validator) |
| K7 | H2 `MODE=PostgreSQL` is an emulation; Postgres `tsvector`/`GIN` (M4) will not run on H2 | Full-text search can't be tested locally on H2 | M4: Testcontainers-Postgres for search tests, or a `LIKE` fallback behind the profile |
| K8 | `spring.jpa.hibernate.ddl-auto=update` in the `postgres` profile | Schema drift in production; no migration history | M4: introduce Flyway, switch to `validate` |
| K9 | No `server.port=${PORT:8080}` | Render/Railway inject `PORT`; the app would bind 8080 and fail their health check | M4 (deploy): one-line config change |
| K10 | No global exception handler | Unexpected errors return Spring's default JSON with stack-ish detail | M4: `@ControllerAdvice` → consistent `{error, message}` |
| K11 | `Link` entity from the PRD does not exist yet | Graph (M5) has no edges to read | M2: create it where links are first extracted |
| K12 | `ContentExtractorService` has no unit tests for edge cases (empty body, no `<body>`, huge inline scripts) | Regressions in M4's boilerplate work would go unnoticed | M4: add parameterised unit tests |
| K13 | Swing prototype shows fabricated results | Fine for a UI preview, must be stated in the demo; never mistaken for real output | Label already says "not connected to the crawler back end" |
| K14 | `CrawlerProperties` duplicates default values (compact constructor + `@DefaultValue`) | Two places to change | Tidy when touching config in M2 |

---

## 4. Security notes and future vulnerabilities

A crawler is, by definition, a server that makes outbound requests to URLs supplied by users. That single fact drives most of this section. None of these are exploitable in a local demo; several become real the day the app has a public URL (M4).

| # | Threat | Where it enters | Severity once deployed | Mitigation (milestone) |
|---|---|---|---|---|
| S1 | **SSRF — crawl internal targets.** A seed of `http://localhost:8080/actuator`, `http://169.254.169.254/` (cloud metadata), `http://10.0.0.5/`, or a public hostname that DNS-resolves to a private IP makes the server fetch things only it can reach — and store the response. | `POST /crawls` seedUrls; redirects; M5 webhook URL | **High** | Allowlist `http`/`https`; resolve the host and reject loopback, link-local, RFC-1918 and ULA ranges; re-check on every redirect hop; same guard for `notifyWebhookUrl` (M2, M5) |
| S2 | **Self-inflicted DoS.** Unbounded `maxPages`, giant pages, slow-drip servers, redirect loops. | request parameters; remote servers | **High** | `@Max` caps; response-size cap; connect/read timeouts (have); redirect hop limit; `Semaphore` on in-flight requests; per-job time budget (M2–M3) |
| S3 | **Getting the deployment banned / behaving badly.** Crawling without robots or rate limits from a shared cloud IP. | any crawl | Medium (reputational, ethical) | M3 politeness is the fix; keep `SAME_DOMAIN` the default; identifiable `User-Agent` (have) |
| S4 | **Stored XSS via crawled text.** Clean text from arbitrary sites is rendered in the dashboard and diff view. | M4 dashboard, M5 diff view | Medium | Thymeleaf escapes by default; if using static HTML + `fetch()`, write with `textContent`, never `innerHTML`; diff output must escape then wrap in `<ins>/<del>` |
| S5 | **Unauthenticated mutating API.** Anyone with the URL can start crawls or register watches on the public instance. | `POST /crawls`, `POST /watch` | Medium | Simple shared API-key header via a filter for `POST`/`DELETE`; document as demo-grade; name Spring Security as the production route (M4) |
| S6 | **Webhook abuse.** `notifyWebhookUrl` is a server-side POST to a user-chosen URL. | M5 | Medium | Same SSRF guard as S1; optionally allowlist `discord.com/api/webhooks/`; never include secrets in the payload |
| S7 | **Search injection.** Building `tsquery` from user text. | M4 `?query=` | Medium | Use `websearch_to_tsquery(:q)` with a bound parameter; never concatenate |
| S8 | **H2 console / actuator exposure.** | `/actuator` (the H2 console was removed with H2) | Low | Actuator limited to `health,info` — keep it that way |
| S9 | **Dependency CVEs.** Boot 4.1.1, JSoup 1.21.1, Postgres driver, Hibernate 7. | build | Low–Medium over time | Enable Dependabot on GitHub; run `mvn org.owasp:dependency-check-maven:check` before the demo |
| S10 | **Log injection.** Raw URLs with `\n` in log lines. | logging | Low | Strip CR/LF from user-controlled strings before logging |
| S11 | **Demo credentials in source** (`LoginFrame`). | Swing prototype | Low (prototype only) | State it in the demo; do not reuse the pattern in the web app |

Report/viva framing: "The crawler's attack surface is *outbound*: I treat every user URL as untrusted, block private address space, cap what I fetch, and escape what I display."

---

## 5. Roadmap — implementation plan by milestone

Each step lists the file(s) it touches and the test that proves it. Effort is calendar days for one developer working part-time.

### Milestone 2 — Concurrency  (≈ 6 days)  ← **next**

Goal: many pages fetched at once, links followed, job terminates correctly.

1. **`frontier/UrlTask`** — `record UrlTask(String url, int depth, long jobId)`.
2. **`frontier/FrontierQueue`** — `LinkedBlockingQueue<UrlTask>` + `AtomicInteger inFlight` + a `ConcurrentHashMap.newKeySet()` of seen URLs (fast in-memory dedup; the DB unique constraint stays as the backstop). Expose `offer`, `take`, `markDone`, `size`, and `awaitIdle()` built on a `ReentrantLock`/`Condition` (or `Phaser`): idle ⇔ `queue.isEmpty() && inFlight == 0`.
3. **`config/ExecutorConfig`** — beans: `Executors.newVirtualThreadPerTaskExecutor()` and `new Semaphore(crawler.maxInFlight)` (default 50).
4. **`service/LinkExtractorService`** — JSoup `a[href]` → `abs:href`; normalise (drop `#fragment`, lower-case host, strip default port, trailing-slash rule); filter by `DomainScope`; drop non-http(s).
5. **Make `startCrawl` asynchronous** (fixes K1): save `CrawlJob` → `executor.submit(() -> runJob(job))` → return the id immediately.
6. **Worker loop** (`runJob`): for each seed `frontier.offer`; spawn N workers that `take()` → `semaphore.acquire()` → fetch → extract text → save `Page` (catch `DataIntegrityViolationException` as "already seen") → extract links → for each in-scope link under `maxDepth` and while `pagesFetched < maxPages`: `frontier.offer` → `semaphore.release()` → `frontier.markDone()`.
7. **`entity/Link` + `LinkRepository`** (fixes K11) — persist `(sourcePageId, targetUrl, discoveredAt)` as links are found; the graph reads this in M5.
8. **Termination & cancel** — job flips to `COMPLETED` when `awaitIdle()` returns or `maxPages` is hit; add `CANCELLED` status and `POST /crawls/{id}/cancel`.
9. **Real `pagesQueued`** in `GET /crawls/{id}` (fixes K2). Add `@Max` caps (fixes K3) and http/https-only + private-range check (fixes K5).
10. **Tests** — in-process `HttpServer` serving a 20-page site with cross-links and a dead link: assert every page stored once, links persisted, job terminates; a "slow page" test with a 2 s handler proving `awaitIdle()` waits for in-flight work; a `maxPages=5` cap test; a scope test (external link not followed).

Deliverable: a multi-page site crawled concurrently with correct termination — the core of the viva story.

### Milestone 3 — Politeness & resilience  (≈ 6 days)

1. **`service/RobotsService`** — fetch `/{scheme}://{host}/robots.txt` once per host; hand-rolled parser for `User-agent`, `Allow`, `Disallow`, `Crawl-delay`, `Sitemap` (hand-rolled deliberately, to show the mechanics; name `crawler-commons` as the library alternative in the report). Cache in memory with a 24 h TTL and mirror into `DomainState`.
2. **`entity/DomainState` + repository** — `domain (PK)`, `lastFetchedAt`, `cachedRobotsRules`, `crawlDelaySeconds`, plus circuit-breaker fields.
3. **`service/RateLimiterService`** — per-domain "next allowed time"; worker sleeps until its slot (fine on virtual threads); `Crawl-delay` overrides the default 1 req/s.
4. **Sitemap seeding** — parse `<urlset>`/`<sitemapindex>` with JSoup's XML parser; order by `lastmod` desc; offer to the frontier ahead of link discovery.
5. **Retry with backoff** in `FetchService` — transient = `IOException`, timeout, 5xx, 429; permanent = 4xx (except 429), robots-disallowed, bad scheme. Exponential `base × 2^attempt` + jitter, cap 3 attempts.
6. **Circuit breaker per domain** — closed → open after N consecutive failures → half-open after cooldown; hand-rolled state machine in `DomainState` (name Resilience4j as the production alternative).
7. **Content-Type and size guard** (fixes K4) — skip non-HTML; stream and cap at 5 MB.
8. **Tests** — robots `Disallow: /private` respected; `Crawl-delay: 2` observed (timing assertion with tolerance); a handler that fails 3× then succeeds proves retry; a handler that always 500s trips the breaker and later half-opens.

### Milestone 4 — Content, API, search, dashboard, deploy  (≈ 7 days)

1. **Boilerplate stripping** — text-density heuristic per block (Readability-style): score `<p>`/`<article>`/`<main>` by link-text ratio and length; keep title + headings; fall back to body text.
2. **Flyway** (fixes K8) — `V1__init.sql` for the schema; `ddl-auto=validate` in `postgres`.
3. **Full-text search** — Postgres generated `tsvector` column on `page.clean_text` + GIN index (Flyway `V2`); `GET /crawls/{id}/pages?query=` via `websearch_to_tsquery` + `ts_rank`, paginated. Search tests run on Testcontainers Postgres (K7 is moot now that H2 is gone).
4. **`GET /pages/{id}`**, **`@ControllerAdvice`** error shape (fixes K10), **API-key filter** on mutating endpoints (S5).
5. **Dashboard** — one static `index.html` + `fetch()` (decision: no Thymeleaf layer): start form, jobs table with 2 s polling, search box, page viewer. All rendering via `textContent` (S4).
6. **Deploy** — `server.port=${PORT:8080}` (fixes K9); `SPRING_PROFILES_ACTIVE=postgres`; `JDBC_DATABASE_URL` from the host's Postgres add-on; build command `./mvnw -DskipTests package`, start `java -Xmx400m -jar target/*.jar`. Verify `/actuator/health` from the public URL. If the host sleeps idle instances, add an external 10-minute pinger before the demo.
7. **Tests** — search ranking test on Postgres; controller tests for 400/401/404 shapes.

Deliverable: the **live URL** — the one hard requirement for the demo.

### Milestone 5 — Crawl graph & Watchtower  (≈ 8 days)

1. **`GET /crawls/{id}/graph`** — nodes from `Page`, edges from `Link`; cap at 500 nodes (highest in-degree first) with a `truncated: true` flag.
2. **Client render** — Cytoscape.js (decision: best default layout for a few hundred nodes); colour by depth; click a node → open `/pages/{id}`.
3. **`service/FingerprintService`** — 64-bit SimHash: tokenise clean text into word shingles, hash each with `MurmurHash3`-style 64-bit, accumulate weighted bit vector, threshold to bits; similarity = 1 − Hamming/64. **Built early, 2026-11-25** (PRD FR-6) as `fingerprint/SimHash`: 3-word shingles, FNV-1a + murmur3 finaliser, stored with every page.
4. **`entity/WatchTarget`, `entity/PageSnapshot`** + repositories + `POST /watch`.
5. **`service/WatchSchedulerService`** — one `ScheduledExecutorService` backed by a virtual-thread factory; per-target next-run; adaptive interval (halve on change, double on no-change, clamp to [15 min, 24 h]).
6. **Change detection** — fetch → fingerprint → compare to `lastFingerprint`; if similarity < threshold (config, default 0.92): save `PageSnapshot`, POST a Discord embed to `notifyWebhookUrl` (behind the S1/S6 guard).
7. **`GET /watch/{id}/history`** — snapshots + word-level diffs (`java-diff-utils`, or a hand-rolled LCS if time allows) rendered as escaped HTML with `<ins>`/`<del>`.
8. **Tests** — SimHash: identical → 1.0, unrelated → < 0.6; scheduler fires and records a snapshot on a served page that changes between calls; webhook call captured by the in-process server. *(The first draft also expected "one-word change → > 0.95". Measured on ~150-word pages that does not hold: one replaced word moves 3–5 of 64 bits (similarity 0.92–0.95) and a timestamp plus an advert 5–7 bits (0.89–0.92), so the default threshold of 0.92 in step 6 cannot tell them apart — decide it per watch; see `docs/DECISIONS.md` §5.6.)*

### Milestone 6 — Stretch (only if 1–5 are done)

Playwright fallback for one JS-rendered site; WebSocket graph streaming; Bloom-filter dedup — the last two are report material ("how it would scale") even if unbuilt.

### Cross-cutting (do alongside M2)

- **Push to GitHub** and enable Actions: `./mvnw -B test` on every push (identity `eshaan1311@gmail.com` is already configured locally).
- Dependabot + OWASP dependency check (S9).
- `docs/` gets a `DECISIONS.md` capturing each "why this and not that" as they happen — the viva will ask.

---

## 6. Sequence and pacing

There is no fixed submission date; the project runs at the developer's own pace. What is fixed is the **order** and the **gate**: milestones go 2 → 3 → 4 → 5 (→ 6), and none starts until the previous one's tests are green. Effort estimates in §5 are guidance for planning a week, not commitments.

| Step | What | Gate to move on |
|---|---|---|
| 1 | **M2** Concurrency · push to GitHub + CI | 20-page site crawled concurrently, terminates, no duplicates |
| 2 | **Deploy the empty app** (the M4 deploy sub-step, pulled forward) | `/actuator/health` answers on a public URL |
| 3 | **M3** Politeness & resilience | robots respected, crawl-delay observed, breaker trips |
| 4 | **M4** Content, search, dashboard — on the live URL | ranked search works on Postgres; dashboard drives a crawl |
| 5 | **M5** Graph, then Watchtower | graph renders; a served page change fires the webhook |
| 6 | **M6** Stretch | only if everything above is done and you still want to |

Two pieces of pacing advice that hold regardless of dates:

- **Deploy the empty app early** (step 2, right after M2). Every later milestone lands on it, and deployment surprises — ports, memory limits, DB URLs — are the classic last-minute failure. Finding them with an empty app costs an afternoon; finding them the night before a demo costs the demo.
- **If scope ever needs to shrink**, the natural line is after M4 + the graph: Watchtower reduces to "SimHash + snapshot + webhook, demonstrated", with the diff view and adaptive interval described as designed-not-built. Nothing below that line should be cut.

---

## 7. Test strategy

| Level | Now | Target by M5 |
|---|---|---|
| Unit | 0 | `ContentExtractor`, `LinkExtractor` normalisation, `RobotsService` parser, `FingerprintService`, backoff schedule, URL guard — ~25 tests |
| Integration (Spring context, in-process `HttpServer`) | 3 | crawl-a-site, termination race, maxPages cap, scope filter, robots respected, breaker trips, watch fires — ~12 tests |
| Search (Testcontainers Postgres) | 0 | ranking + query safety — 3 tests |
| Manual / demo checklist | — | owned by teammate 2 (see §10) |

Rules: no test touches the public internet; every milestone ends green; CI blocks merges on red.

---

## 8. Deployment plan (M4)

| Item | Decision / action |
|---|---|
| Host | Render or Railway — pick when deploying the empty app (§6 step 2) based on free-tier idle behaviour at that time; Railway if it keeps the instance warm, Render + pinger otherwise |
| Artifact | fat jar; build `./mvnw -DskipTests package`; start `java -Xmx400m -jar target/crawler-0.0.1-SNAPSHOT.jar` |
| Config | `SPRING_PROFILES_ACTIVE=postgres`, `JDBC_DATABASE_URL/_USERNAME/_PASSWORD` from the DB add-on, `PORT` honoured via `server.port=${PORT:8080}`, `CRAWLER_API_KEY` |
| Health | `/actuator/health` as the platform health check |
| Demo safety | `maxPages` server cap 500 on the public instance; `SAME_DOMAIN` default; demo against a known small site (e.g. `books.toscrape.com`) |
| Rollback | redeploy previous commit; DB migrations are forward-only (Flyway), keep them additive |

---

## 9. Risk register (updated)

| Risk | Change since PRD | Status |
|---|---|---|
| Termination-detection race | unchanged — M2 builds and tests it first | Open, mitigated by test plan |
| Schedule (solo, part-time) | **Reframed** — no fixed deadline, so the risk is drift and scope creep rather than a cliff | Open — mitigated by the fixed order and test gates in §6 |
| Free-tier host sleeps | unchanged | Open — decide host when deploying the empty app; pinger fallback |
| Runaway/hostile crawl in demo | unchanged | Mitigated by caps (M2) + known demo site |
| SimHash threshold tuning | unchanged | Open — configurable, tests in M5 |
| Spring Boot 4 novelty | **Better** — build, tests, run all fine; no 4.x-specific issue hit | Closed |
| SSRF on public URL | **New** (was implicit) | Open — guard scheduled for M2 |

---

## 10. Team — next steps

| Member | Now | After M2 |
|---|---|---|
| Eshaan | M2 | Deploy the empty app, then M3 |
| Teammate 2 (docs/tests) | Turn §3 debug log into a "problems & solutions" report section; draft manual test cases for M2 (20-page site scenarios) | Report chapters: introduction, architecture (reuse the explainer diagrams), problems faced |
| Teammate 3 (demo/slides) | Storyboard the demo: login → control panel → results → CSV (Swing) and `POST /crawls` → live dashboard (web) | Slide deck v1; rehearse §4 answer and the "why not crawler4j / changedetection.io" answers |

Brief them with facts, not improvisation: five commits, three tests, Boot 4 deviation and why, the termination-detection idea, and the scale ceiling (thousands of pages, not the internet).

---

## 11. Open decisions

1. **Host** — Render vs Railway. *When deploying the empty app, after M2.*
2. **Dashboard** — static HTML + `fetch()` (leaning) vs Thymeleaf. *M4 start.*
3. **Graph library** — Cytoscape.js (leaning) vs vis.js. *M5 start.*
4. **Diff library** — `java-diff-utils` vs hand-rolled LCS (more to explain, more risk). *M5.*
5. **Auth on the public instance** — API key (leaning) vs none-with-caps. *M4.*

---

## 12. Appendix

### A. Commands

```bash
# run tests
./mvnw test

# start the database, then the backend -> http://localhost:8080/actuator/health
docker compose up -d
./mvnw spring-boot:run

# build the fat jar
./mvnw -DskipTests package

# Swing prototype
cd swing-prototype && ./run.sh        # or run.bat on Windows

# folder tree (Windows)
tree /F /A
```

### B. Commit log

```
6515561  2026-09-09  Swing prototype: add results screen with CSV report export
6b7b5fb  2026-09-09  Add Swing prototype UI: login + crawl control panel
b8849de  2026-09-09  Add PRD: goals, functional + non-functional requirements, milestones, risks
9297d14  2026-09-03  Add README: stack, run commands, API, build order
4e5bb54  2026-09-03  Milestone 1: end-to-end crawl pipeline (single-threaded)
```

### C. File map

```
java-web-crawler/
├── pom.xml · mvnw · mvnw.cmd · README.md
├── docs/            PRD.md · STATUS-AND-ROADMAP.md (this file)
├── src/main/java/com/eshaan/crawler/
│   ├── CrawlerApplication.java
│   ├── config/      CrawlerProperties · HttpClientConfig
│   ├── controller/  CrawlController
│   ├── dto/         CrawlRequest · CrawlStatusResponse
│   ├── entity/      CrawlJob · Page · CrawlStatus · DomainScope
│   ├── repository/  CrawlJobRepository · PageRepository
│   └── service/     FetchService · ContentExtractorService · CrawlOrchestrator
├── src/main/resources/   application.properties · application-postgres.properties
├── src/test/java/…/      CrawlPipelineTests · CrawlerApplicationTests
└── swing-prototype/
    ├── run.bat · run.sh · README.md
    └── src/com/eshaan/crawler/ui/
        CrawlerUiApp · LoginFrame · DashboardFrame · ResultsFrame · Job · Theme
```
