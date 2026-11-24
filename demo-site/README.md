# Harbour Town - a demo website for the crawler

A tiny pretend website that runs on your own computer, so the crawler can be demonstrated **without
internet** and with every feature having something to show. The crawler's own safety rule (it refuses
to visit localhost) has to be lifted for this, on purpose.

## Run it (two terminals)

**Terminal 1 - the demo website** (needs Python 3):

```bash
demo-site\run.bat          # Windows        (or:  python demo-site/server.py)
./demo-site/run.sh         # Linux / macOS
```

It prints one line per request, with a millisecond clock - watch it while the crawler runs.

**Terminal 2 - the crawler**, allowed to visit localhost:

```bash
docker compose up -d
./mvnw spring-boot:run -Dspring-boot.run.arguments=--crawler.engine.allow-private-addresses=true
```

Open <http://localhost:8080>, start a crawl from `http://127.0.0.1:8081/` with depth 3, 40 pages.

## What each part of the site demonstrates

| On the site | What the crawler shows |
|---|---|
| Every page has a menu, sidebar, cookie banner and footer | The **content extractor** keeps only the article text. Open a page in the dashboard to see it. |
| `/robots.txt` forbids `/private/` | Those pages are **never requested** (the "Blocked by robots.txt" counter; see the server log). |
| `/robots.txt` asks for `Crawl-delay: 1` | Requests arrive **one second apart** in the server log. |
| `/sitemap.xml` lists `/hidden/secret-garden.html` | A page **no link points to** is still found, and the freshest pages are crawled first. |
| `/files/brochure.pdf` | Recorded, but the PDF is **not downloaded or parsed**. |
| `/old-harbour` | A **redirect** is followed. |
| `/flaky` fails twice, then works | **Retry with backoff**: the "Retries" counter goes up, the page is stored. |
| `/slow` takes 2 seconds | A slow page does not stall the others, and the crawl still finishes correctly. |
| `/broken/1` ... `/broken/8` always fail | The **circuit breaker** opens: later pages of the site are skipped instead of hammered ("Skipped: site failing"; the Websites table shows "Stopped (failing)"). |

Try searching the finished crawl for `mackerel`, `"fishing boats"`, `lighthouse -lamp`, `crab OR lobster`.

## Stop

Ctrl+C in each terminal. `docker compose stop` stops the database (data is kept).
