# Swing prototype UI

A small **Java Swing** front-end for the demo: a **login screen**, a **crawl
control panel**, and a **results screen** with report export. It's here to show
the interface early — it does **not** talk to the crawler back end, so the crawl
results it displays are simulated.

> The shipped interface for the project is the browser dashboard served by the
> Spring Boot app (see the PRD). This Swing app is a throwaway preview only.

## Run

Needs JDK 21 on the `PATH` (`java -version` should print 21).

```bash
# Windows
run.bat

# macOS / Linux
./run.sh
```

Or by hand from this folder:

```bash
javac -d out src/com/eshaan/crawler/ui/*.java
java -cp out com.eshaan.crawler.ui.CrawlerUiApp
```

## Demo login

| Field | Value |
|---|---|
| Username | `admin` |
| Password | `crawler123` |

Wrong credentials show an inline error; correct ones open the control panel.

## What each screen shows

**Login** — branded header, username / password, show-password toggle, inline
validation. Enter submits.

**Control panel** — the left form mirrors `POST /crawls` (seed URLs, max depth,
max pages, domain scope). Pressing **Start crawl** adds a row to the jobs table
and animates its page count to completion, writing to the activity log. **Sign
out** returns to the login screen. Double-click a job (or select it and press
**Open results**) to go to the results screen.

**Results** — the crawled URLs for one job: a sortable table (URL, HTTP status,
depth, title, fetched-at), a live **Filter by URL** box, and **Download report
(CSV)**, which saves the URL list through a normal Save dialog. **Back to control
panel** returns.

## Files

| File | Role |
|---|---|
| `CrawlerUiApp.java` | entry point |
| `LoginFrame.java` | sign-in screen |
| `DashboardFrame.java` | crawl control panel |
| `ResultsFrame.java` | per-job results table + CSV export |
| `Job.java` | in-memory job/page data, fake-page generator, CSV writer |
| `Theme.java` | shared colours, fonts, the flat button |
