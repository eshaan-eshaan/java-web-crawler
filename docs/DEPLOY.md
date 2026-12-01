# Deploying the crawler to a public URL

The project is ready to deploy: it ships a `Dockerfile` (a container image any host can run), a
`render.yaml` (one-click setup for Render) and reads its settings from environment variables. This
guide takes you from "code on my laptop" to "link I can open in front of the examiner".

> **You need to do the account steps yourself** (creating a GitHub and a Render account, pasting a
> secret). Everything else is already prepared in the repository.

---

## 1. Put the code on GitHub

```bash
# in the project folder, once
git remote add origin https://github.com/eshaan-eshaan/java-web-crawler.git
git push -u origin main
```

Create the empty repository on github.com first (no README, no .gitignore - the project has them).
Commits are already made with the right name and e-mail.

Once it is pushed, the **CI** workflow (`.github/workflows/ci.yml`) runs by itself on every push: it
builds the project on a clean machine and runs every test. A green tick on GitHub is good evidence
for the report. **Dependabot** (`.github/dependabot.yml`) will open pull requests when a library
has a newer or safer version.

---

## 2. Deploy on Render (recommended, about 10 minutes)

1. Sign in at <https://render.com> (with your GitHub account is easiest).
2. **New +  ->  Blueprint**, choose the repository. Render reads `render.yaml` and proposes:
   * a **web service** `java-web-crawler` (built from the `Dockerfile`), and
   * a **PostgreSQL database** `crawler-db`.
3. Click **Apply**. The first build takes a few minutes (Maven downloads the libraries).
4. When the service shows **Live**, open its URL. The dashboard appears; the green "Server healthy"
   badge means the app is up and the database is connected (the tables are created automatically by
   the Flyway migrations).
5. **Read the API key**: Render dashboard -> `java-web-crawler` -> *Environment* -> `CRAWLER_API_KEY`
   (Render generated it). In the crawler dashboard click **API key** and paste it. Starting and
   cancelling crawls needs it; reading and searching never does.
6. Start a first crawl, for example `https://books.toscrape.com/` (a practice site made for
   crawlers), depth 1, 20 pages.

### What the free plan means (check Render's current terms)
* The web service **sleeps after ~15 minutes without visitors**; the first request afterwards takes
  up to a minute while it wakes. Open the URL a couple of minutes before a demo.
* The free PostgreSQL database may **expire after a limited time**. Fine for a demo; for anything
  longer use a paid database or export the CSV reports you need.
* The server is small, so `render.yaml` sets conservative limits: at most **500 pages** per crawl,
  **3 crawls** at once, **20** simultaneous requests.

---

## 3. Railway (alternative)

1. <https://railway.app> -> **New Project -> Deploy from GitHub repo** (it detects the `Dockerfile`).
2. **+ New -> Database -> PostgreSQL**.
3. In the web service's *Variables* add:
   * `DATABASE_URL` = a *variable reference* to the Postgres plugin's connection URL
     (Railway's `${{Postgres.DATABASE_URL}}`)
   * `CRAWLER_API_KEY` = a long random string you choose
   * optionally the limits from the table below
4. *Settings -> Networking -> Generate Domain*.

Any host that runs Docker images works the same way (Fly.io, a VPS...): run the image, set
`DATABASE_URL` and `CRAWLER_API_KEY`.

---

## 4. Configuration reference (environment variables)

Nothing has to be set for local development. On a server, set these:

| Variable | Meaning | Default |
|---|---|---|
| `DATABASE_URL` | The database, in the `postgres://user:password@host:5432/dbname` form that hosting platforms provide. The app converts it for JDBC itself. | local Docker database |
| `JDBC_DATABASE_URL`, `JDBC_DATABASE_USERNAME`, `JDBC_DATABASE_PASSWORD` | The same thing in JDBC form. If `JDBC_DATABASE_URL` is set it wins over `DATABASE_URL`. | local Docker database |
| `CRAWLER_API_KEY` | **Set this on any public server.** Requests that change anything (start / cancel a crawl) must send it in an `X-API-Key` header. Empty = no protection (local use only). | empty |
| `CRAWLER_MAX_PAGES_CAP` | The biggest `maxPages` a request may ask for. | 5000 |
| `CRAWLER_MAX_CONCURRENT_JOBS` | Crawls allowed to run at the same time (more are refused with `429`). | 10 |
| `CRAWLER_ENGINE_MAX_IN_FLIGHT` | Simultaneous HTTP requests across all crawls. | 50 |
| `CRAWLER_POLITENESS_DEFAULT_DELAY_MS` | Minimum pause between two requests to the same site. | 1000 |
| `CRAWLER_FETCH_USER_AGENT` | How the crawler introduces itself to the sites it visits. **On a public server add your contact**, e.g. `EshaanCrawler/0.1 (+https://github.com/eshaan-eshaan/java-web-crawler)` - site owners read it in their logs. Keep the first word: robots.txt rules are matched against it. | `EshaanCrawler/0.1 (Advanced Java course project; respects robots.txt)` |
| `CRAWLER_LOG_LEVEL` | `INFO` or `DEBUG` (one log line per page). | INFO |
| `PORT` | Set by the hosting platform; the app listens on it. | 8080 |

Every `crawler.*` setting in `application.properties` can be overridden the same way: uppercase it
and replace dots and dashes with underscores (`crawler.breaker.open-ms` -> `CRAWLER_BREAKER_OPEN_MS`).

The crawler refuses to fetch localhost and private networks (SSRF protection). Keep it that way on a
public server. Only for local experiments, `CRAWLER_ENGINE_ALLOW_PRIVATE_ADDRESSES=true` lifts it.

---

## 5. After deploying: a short checklist

* `https://<your-url>/actuator/health` answers `{"status":"UP",...}`.
* A crawl **without** the API key is refused: the dashboard shows "This server asks for an API key".
* A crawl **with** the key runs, the numbers move, and search finds words from the crawled pages.
* `https://<your-url>/crawls/<id>/export.csv` downloads the report.

## 6. Rolling back and updating

* **Update:** `git push` - Render rebuilds and swaps the new version in when it is healthy.
* **Roll back:** in Render, *Deploys* -> pick an earlier deploy -> *Rollback*. Database migrations only
  ever *add* things (Flyway, forward-only), so an older version of the app keeps working with a newer schema.
* **Reset the demo data:** delete the old crawls you do not want to show; crawl results are plain rows
  in the `page` / `link` tables.

## 7. Running the image on your own computer

```bash
docker build -t java-web-crawler .
docker run --rm -p 8080:8080 \
  -e DATABASE_URL="postgres://crawler:crawler@host.docker.internal:5434/crawler" \
  -e CRAWLER_API_KEY=secret \
  java-web-crawler
```

(`host.docker.internal` lets the container reach the database that `docker compose up -d` started
on your machine.)
