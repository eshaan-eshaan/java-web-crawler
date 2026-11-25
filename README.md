# Java Web Crawler

A **concurrent web crawler and content extractor** written in Java 21 for an Advanced Java course.
Give it a web address and it follows the links, reads every page, keeps only the readable text
(no menus, footers or cookie banners), stores everything in PostgreSQL, and lets you **search the
text with ranked results** from a browser dashboard.

It is built to be a *good citizen* and to survive a messy internet: it obeys `robots.txt`, waits
between requests to the same site, retries only temporary failures, and stops hammering a site that keeps failing.

| | |
|---|---|
| **Built** | crawl engine (virtual threads), robots.txt + sitemaps, pacing, retry/backoff, circuit breaker, content extraction, a SimHash fingerprint of every page, PostgreSQL full-text search, REST API, CSV report, dashboard, Docker/Render/CI files |
| **Designed, not built** | crawl graph view and the "Watchtower" change detector (see [`docs/DECISIONS.md`](docs/DECISIONS.md) section 11) |
| **Tests** | 218 automated tests on a real PostgreSQL, a real in-process website and the real HTTP API |

## Try it in five minutes (nothing but Docker and Java needed)

```bash
docker compose up -d                 # PostgreSQL 16 in Docker (container crawler-db, port 5434)
./mvnw spring-boot:run               # the crawler + dashboard  ->  http://localhost:8080
```

(On Windows write `mvnw.cmd` instead of `./mvnw`.) Open <http://localhost:8080>, paste a web address
(for example `https://books.toscrape.com/`, a practice site made for crawlers), choose depth 1 and 20 pages,
press **Start crawl**, and watch the numbers move. Then search the finished crawl.

**No internet? Use the demo website.** [`demo-site/`](demo-site/README.md) is a pretend site that runs on your
computer and has something to show for every feature: a robots.txt that forbids a folder, a page only the sitemap
knows, a page that fails twice before working, a section that is always broken (watch the circuit breaker trip).

## What it does

```
 seed URLs
    |
    v
 Frontier (levels: all pages 1 click away, then 2, ...)       <- de-duplicated, one counter knows when it is empty
    |
    v   robots.txt allowed?  page budget left?               <- checked in order, by the dispatcher
 Virtual-thread worker per URL
    |   wait for this site's polite slot  ->  circuit breaker  ->  HTTP request (max 50 at once)
    |   retry temporary failures with growing pauses; never retry a 404
    v
 Extract text and links (boilerplate removed)
    |
    v   ONE database transaction: the page + all its links
 PostgreSQL  --  full-text search index kept up to date by the database itself
    |
    v
 REST API  +  browser dashboard  +  CSV report
```

* **Concurrent by design.** One Java 21 virtual thread per URL; a semaphore caps simultaneous requests; a single
  `pending = queued + in flight` counter decides when a crawl is truly finished (an empty queue is *not* enough,
  because a worker mid-download is about to add more links).
* **Polite.** robots.txt is parsed by hand (RFC 9309: groups, longest-match, wildcards, `Crawl-delay`, `Sitemap`) and cached;
  requests to one site are spaced out; sitemaps seed the crawl with the freshest pages first.
* **Resilient.** Exponential backoff with jitter for timeouts/5xx/429 (honouring `Retry-After`); a per-site circuit
  breaker (closed, open, half-open); one bad page can never crash the engine; a crawl can be cancelled at any moment.
* **Safe.** Refuses localhost and private networks (SSRF guard, on every redirect hop), size cap and total-time limit
  on every download, non-HTML files are never downloaded, API key for state-changing requests, strict
  Content-Security-Policy, crawled text only ever written as text. Details: [`docs/DECISIONS.md`](docs/DECISIONS.md) section 8.
* **Searchable.** PostgreSQL full-text search (stemming, stop words, title weighting, phrases, `OR`, `-exclude`) with
  highlighted snippets. Try `"fishing boats"`, `lighthouse -lamp`, `crab OR lobster`.

## The dashboard

Served at `/` by the application itself (plain HTML + CSS + JS, no build step, no CDN). Start and cancel crawls,
watch live progress and counters (pages stored, queued, errors, blocked by robots.txt, skipped because a site is failing,
retries), search, read any page's extracted text, download a CSV report, and see what the crawler learned about each
website. Works in light and dark, on phones, and with a keyboard.

## Configuration

Everything has a sensible default. The settings you may want, as environment variables (full list in
[`docs/DEPLOY.md`](docs/DEPLOY.md), every `crawler.*` property in `application.properties` can be overridden the same way):

| Variable | Meaning | Default |
|---|---|---|
| `DATABASE_URL` or `JDBC_DATABASE_URL` | the PostgreSQL database | the local Docker one |
| `CRAWLER_API_KEY` | required in an `X-API-Key` header to start/cancel crawls. **Set it on any public server.** | empty (open, local use) |
| `CRAWLER_MAX_PAGES_CAP`, `CRAWLER_MAX_CONCURRENT_JOBS` | limits of this server | 5000, 10 |
| `CRAWLER_POLITENESS_DEFAULT_DELAY_MS` | pause between two requests to the same site | 1000 |
| `CRAWLER_ENGINE_ALLOW_PRIVATE_ADDRESSES` | lets the crawler visit localhost (for the demo site only) | false |

## API

Reading is open; anything that changes state needs the API key when one is configured. Every error has one JSON shape:
`{"status":404,"error":"Not Found","message":"no crawl job 7","path":"/crawls/7","timestamp":"..."}`.

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/crawls` | Start a crawl: `{seedUrls, maxDepth (<=10), maxPages (<=5000), domainScope}`. Returns `201 {jobId}` at once; the crawl runs in the background. |
| `GET` | `/crawls?limit=` | The latest crawls with live counters. |
| `GET` | `/crawls/{id}` | One crawl: status, pages stored / queued / in flight, errors, robots-skipped, circuit-skipped, retries, sitemap URLs. |
| `POST` | `/crawls/{id}/cancel` | Stop a running crawl (`202`; `409` if it already finished). |
| `GET` | `/crawls/{id}/pages?query=&limit=&offset=` | The pages of a crawl, or a ranked full-text search with highlighted snippets. |
| `GET` | `/crawls/{id}/export.csv` | CSV report of every crawled URL. |
| `GET` | `/pages/{id}` | One page in full: clean text, title, status, links. |
| `GET` | `/domains` | What is known about each site: robots.txt, crawl-delay, circuit-breaker state. |
| `GET` | `/actuator/health` | Liveness / readiness. |

```bash
curl -X POST http://localhost:8080/crawls -H 'Content-Type: application/json' \
  -d '{"seedUrls":["https://books.toscrape.com/"],"maxDepth":1,"maxPages":20,"domainScope":"SAME_DOMAIN"}'
curl 'http://localhost:8080/crawls/1/pages?query=poetry'
```

## The database

PostgreSQL is the only database. The schema belongs to **Flyway migrations** (`src/main/resources/db/migration`),
and Hibernate runs in `validate` mode: it refuses to start if an entity no longer matches the schema.

| | |
|---|---|
| **Development** | the Docker container `crawler-db` (`docker-compose.yml`): database / user / password `crawler`, host port **5434**, bound to `127.0.0.1`. Data survives restarts; `docker compose down -v` deletes it. |
| **Tests** | a separate, temporary PostgreSQL container started by Testcontainers - empty at the start of every run, removed at the end, never touching development data. |
| **Production** | any managed PostgreSQL: set `DATABASE_URL` (the `postgres://user:password@host/db` form that hosting platforms provide). |

```bash
docker exec crawler-db psql -U crawler -d crawler -c "select id, url, title from page limit 5;"
```

## Tests

```bash
./mvnw test          # needs Docker Desktop running (PostgreSQL starts itself); about 3 minutes
```

The tests crawl a real website that runs inside the test JVM (so none touch the internet) and that misbehaves on purpose:
fails twice then works, redirects, serves the wrong content type, a huge body, a body one byte at a time. Time-dependent
logic (circuit breaker, pacing) takes an injectable clock so tests move time by hand. What they cover is listed in
[`docs/DECISIONS.md`](docs/DECISIONS.md) section 10.

## Deploy

A `Dockerfile`, a Render blueprint (`render.yaml`) and a CI workflow are included; step by step in
[`docs/DEPLOY.md`](docs/DEPLOY.md). Creating the GitHub/Render accounts and pasting the secret are the only manual steps.

## Project layout

```
src/main/java/com/eshaan/crawler
 |- controller/   REST endpoints, one error shape
 |- service/      CrawlOrchestrator (job lifecycle), PageProcessor, FetchService (retry/pacing/breaker),
 |                HttpFetcher (one safe HTTP exchange), RobotsService, RateLimiterService, SitemapService,
 |                ContentExtractorService, LinkExtractorService, UrlGuard (SSRF), JobRecovery
 |- frontier/     FrontierQueue (levels + termination counter), CrawlRun
 |- politeness/   RobotsTxt, RobotsRules, CircuitBreaker, Backoff, SitemapParser  (pure logic, no Spring)
 |- jdbc/         PageJdbcDao  (plain JDBC: transactions, batching, search)
 |- entity/ repository/ dto/ config/ security/
src/main/resources/db/migration     V1..V3 Flyway migrations
src/main/resources/static           the dashboard
src/test/java                       218 tests
demo-site/       a pretend website for offline demos
swing-prototype/ the first UI mock-up (simulated data) shown to the teacher
docs/            PRD, DECISIONS (why this, not that), DEPLOY, STATUS-AND-ROADMAP, poster
scripts/         fix-docker-startup.ps1
```

## Documents

* [`docs/DECISIONS.md`](docs/DECISIONS.md) - every design choice, the rejected alternative, and the honest limits. **Read this before the viva.**
* [`docs/PRD.md`](docs/PRD.md) - requirements, data model, API, milestones.
* [`docs/DEPLOY.md`](docs/DEPLOY.md) - from laptop to a public URL.
* [`docs/STATUS-AND-ROADMAP.md`](docs/STATUS-AND-ROADMAP.md) - debug log, security notes, status.
* [`docs/poster/`](docs/poster) - the editable A1 project poster.

## Troubleshooting

* **"Docker Desktop encountered an unexpected error ... The file cannot be accessed by the system"** (Windows): leftover
  socket files from an abrupt shutdown. Run `powershell -ExecutionPolicy Bypass -File scripts\fix-docker-startup.ps1 -StartDocker`.
  It renames two folders; nothing is deleted. Never click "Reset to factory defaults" - that erases all your Docker data.
* **The app cannot connect to the database:** is Docker Desktop running and `docker compose up -d` done? (`docker ps` should list `crawler-db`.)
* **"This server asks for an API key":** paste the key into the dashboard's *API key* box (or unset `CRAWLER_API_KEY` for local use).
* **A crawl of `http://localhost...` is refused:** on purpose (SSRF protection). For the demo site only, start the app with
  `--crawler.engine.allow-private-addresses=true`.

## Tech stack

Java 21 (virtual threads) · Spring Boot 4.1 · Spring Data JPA / Hibernate 7 + plain JDBC · PostgreSQL 16 · Flyway · JSoup ·
JDK `HttpClient` · Maven (wrapper committed) · JUnit 5, Testcontainers, Mockito.

> The spec named Spring Boot 3.x; 3.x is past end-of-life and start.spring.io no longer generates it, so the project
> targets Boot 4.x. The design is unchanged - only some starter artifact names differ.
