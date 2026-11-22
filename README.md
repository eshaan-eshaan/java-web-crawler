# Java Web Crawler

A concurrent web crawler and content extractor built for an Advanced Java course.
It discovers pages by following links, extracts clean text, stores everything
through Hibernate, and exposes results through a REST API and a small dashboard.

Two features push it past a typical student crawler:

- **Crawl graph** – pages as nodes, links as edges, rendered client-side.
- **Watchtower** – adaptive change detection on a single URL using SimHash
  fingerprinting, with webhook alerts and a diff view.

## Tech stack

| Concern      | Choice                                             |
|--------------|----------------------------------------------------|
| Language     | Java 21 (virtual threads)                          |
| Framework    | Spring Boot 4.1.x, Spring Data JPA / Hibernate     |
| HTTP fetch   | JDK `java.net.http.HttpClient` (no 3rd-party HTTP) |
| HTML parsing | JSoup                                              |
| Database     | PostgreSQL (Docker locally · managed in prod)      |
| Build        | Maven (wrapper committed – no local Maven needed)  |

> The spec named Spring Boot 3.x; 3.x is past end-of-life and start.spring.io no
> longer generates it, so the project targets Boot 4.x. The design (package
> layout, entities, API) is unchanged – only some starter artifact names differ.

## Prerequisites

- JDK 21 on `PATH` (or `JAVA_HOME` set). Verify with `java -version`.
- **Docker Desktop, running.** PostgreSQL is the only database: the app connects to it, and the
  tests start their own throwaway copy of it.

## Run

```bash
docker compose up -d            # start PostgreSQL 16 (container crawler-db, localhost:5434)
./mvnw spring-boot:run          # the app, http://localhost:8080
./mvnw test                     # the tests (each run starts its own temporary PostgreSQL)
docker compose stop             # stop the database, data is kept
```

On Windows use `mvnw.cmd` instead of `./mvnw`.

## The database

| | |
|---|---|
| **Development** | the Docker container `crawler-db` from `docker-compose.yml`: database / user / password `crawler`, host port **5434** (chosen so it never clashes with other local Postgres containers), bound to `127.0.0.1` only. Data lives in a Docker volume and survives restarts; `docker compose down -v` deletes it. |
| **Tests** | a separate, temporary PostgreSQL container started by Testcontainers (`PostgresTestConfig`). It is empty at the start of every run and removed at the end, so tests never touch the development data. |
| **Production** | a managed PostgreSQL (Render / Railway). Set `JDBC_DATABASE_URL`, `JDBC_DATABASE_USERNAME` and `JDBC_DATABASE_PASSWORD`; no code changes. |

Look inside the development database:

```bash
docker exec crawler-db psql -U crawler -d crawler -c "select count(*) from page;"
```

## API (implemented so far)

| Method | Path                | Purpose                                  |
|--------|---------------------|------------------------------------------|
| `POST` | `/crawls`           | Start a crawl (runs in the background). Body: `seedUrls`, `maxDepth` (≤10), `maxPages` (≤5000), `domainScope`. Returns `jobId` at once. Seeds pointing at localhost / private networks are rejected (400). |
| `GET`  | `/crawls/{jobId}`   | Live status: pages fetched / queued / in flight, error count. A job is finished when queued and in-flight are both 0. |
| `POST` | `/crawls/{jobId}/cancel` | Stop a running crawl (`202`; `409` if it already finished). |
| `GET`  | `/crawls/{jobId}/pages?limit=&offset=` | The URLs crawled so far (read with plain JDBC). |
| `GET`  | `/actuator/health`  | Liveness / readiness.                    |

Example:

```bash
curl -X POST http://localhost:8080/crawls \
  -H 'Content-Type: application/json' \
  -d '{"seedUrls":["https://example.com/"],"maxDepth":0,"maxPages":10,"domainScope":"SAME_DOMAIN"}'
```

## Build order

1. **Core pipeline** – prove seed → fetch → clean text → persist, single-threaded. ✅
2. **Concurrency** – JDBC data layer, frontier queue, virtual-thread workers, link following level by level, termination detection, dedup, SSRF guard. ✅
3. Politeness & resilience – per-domain rate limiter, robots.txt + sitemap, retry/backoff, circuit breaker.
4. Content & API – boilerplate stripping, full REST surface, Postgres full-text search, dashboard.
5. Special features – crawl graph endpoint + rendering; SimHash fingerprinting, snapshots, watch scheduler, webhook, diff view.
6. Stretch – Playwright fallback for one JS-heavy site.
