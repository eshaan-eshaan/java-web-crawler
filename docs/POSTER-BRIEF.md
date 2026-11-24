# Poster brief — Java Web Crawler

Brief for the Claude Design canvas. Draft v1 · facts verified 2026-11-22 against commit `b5cc969`.

**Run it** (Claude Code, typed by you — the design skill cannot be started by the assistant):

```
/design Create the poster described in D:\Coding\PROJECTS\java-web-crawler\docs\POSTER-BRIEF.md
```

**Layout reference:** a photo of another team's course poster (A-series landscape, three columns).
Copy its *structure* only — never its text, names, logo, colours or project content. The
structure is spelled out in §2, so this brief works without the photo.

**Built version (2026-11-22, updated 2026-11-25):** `docs/poster/poster.html` (editable page — click any text),
`poster-A1.pdf` (print-ready, 841 × 594 mm) and `poster-preview.png`. If this brief and the poster ever
differ, the built poster wins.

> **2026-11-25 update:** milestones 3 and 4 are built, so the poster now shows *Politeness & Resilience* and
> the *Web Dashboard* as **BUILT** (solid); only the crawl graph and Watchtower remain *planned* (stated in the
> footnote). The engine mini-diagram's fourth box is now "robots.txt · page budget" (admission by the dispatcher),
> the stack tile "HikariCP" became "Flyway", and the outcome bullets read 200 tests. The tables below describe the
> original (milestone 2) content; use the poster for the current wording.

---

## 1. Deliverable

- **One artboard**, A-series landscape (ratio 1.414 : 1). Design at **2400 × 1695 px** and treat it
  as A1 (841 × 594 mm): 1 px ≈ 1 pt, and it scales cleanly down to A2 / A3.
- **Everything is real, individually editable text.** No text baked into images. Icons are vector.
- The user fills the placeholders in §6, tweaks wording in the canvas, then exports PNG / PDF.
- Light theme only (it is printed).

## 2. Layout — structure to copy

```
┌──────────────────────────────────────────────────────────────────────────────┐
│ [logo panel] │ JAVA WEB CRAWLER · subtitle · course line · team line   ////// │  ≈13 %
├──────────────┴───────────────────────────────────────────────────────────────┤
│ LEFT 28 %            │ CENTER 44 %                │ RIGHT 28 %               │
│ Problem Statement    │ System Architecture        │ Core Modules             │
│ Objectives           │ Methodology / Workflow (7) │ Technology Stack (4 × 3) │
│ Real-World Apps      │ Crawl Engine Logic         │ Implementation Highlights│
│ SDG Relevance (3)    │                            │ Challenges & Future Scope│
├──────────────────────────────────────────────────────────────────────────────┤
│ Conclusion (navy bar)                         │ GitHub link                  │  ≈7 %
└──────────────────────────────────────────────────────────────────────────────┘
```

| Part | Spec |
|---|---|
| Margins / gutters | 32 px outer margin, 20 px between columns and between cards |
| Columns | left 640, centre 1016, right 640 px (≈ 1,260 px tall); **column bottoms aligned** |
| Header banner | ≈ 242 px, `navy-deep`, text centred; at its right end a few thin diagonal bands in `blue` (decoration only) |
| Logo panel | white rounded panel at the banner's left (400 px) holding a dashed placeholder box `[University logo]` |
| Footer bar | ≈ 88 px, `navy-deep`, 8 px `teal-bright` accent bar on its left edge; GitHub block 800 px wide |
| Card heights | cards size to their content and share any leftover height equally, so every column ends on the same line |

## 3. Visual system (from UI/UX Pro Max)

The skill's design-system run returned *Exaggerated Minimalism* (a landing-page style that lists
text-heavy pages under "avoid"), so it was **not** used. Its *Data-Dense Dashboard* style result fits a
dense poster; palette and fonts below come from the same design-system output.

### 3.1 Colour tokens (all text pairs ≥ 4.5 : 1, verified)

| Token | Hex | Use | Contrast |
|---|---|---|---|
| `navy` | `#1E3A5F` | card header bars, bullets, numbered badges | white on it **11.5 : 1** |
| `navy-deep` | `#142A47` | title banner, footer bar | white on it **14.5 : 1** |
| `teal` | `#0F766E` | icons, icon badges, "built" accents | on white **5.5 : 1** |
| `teal-line` | `#2A9D8F` | diagram box borders (non-text) | on white **3.3 : 1** |
| `teal-tint` | `#E3F3F1` | diagram box fill | navy on it **10.1 : 1** |
| `teal-bright` | `#14B8A6` | decorative accent only — never for text | — |
| `blue` | `#2563EB` | header stripes, link text | on white **5.2 : 1** |
| `gold` | `#A16207` | "PLANNED" tags | on white **4.9 : 1** |
| `gold-tint` | `#FBF1DA` | key-insight ribbon fill | navy on it **10.2 : 1** |
| `ink` | `#0F172A` | body text | on white **17.9 : 1** |
| `ink-2` | `#475569` | secondary text, code labels | on white 7.6 · on `muted` 6.5 |
| `muted` | `#E9EEF5` | tech-stack tiles, workflow boxes | — |
| `bg` / `card` | `#F8FAFC` / `#FFFFFF` | poster background / card fill | — |
| `border` | `#CBD5E1` | card outline (decorative) | — |
| SDG tints | `#FBE4E7` · `#FDE8D8` · `#DCEBF5` | SDG 4 · 9 · 16 tiles, navy text 9.5 : 1 | — |

### 3.2 Typography — one scale, sizes in px on the 2400-px artboard

| Role | Font | Size / weight |
|---|---|---|
| Poster title | Crimson Pro | 98 · 700 · uppercase · +0.03 em, white |
| Subtitle | Crimson Pro | 40 · 600, white |
| Header info lines | Atkinson Hyperlegible | 22 · 400, white 95 % |
| Card title (in navy bar) | Atkinson Hyperlegible | 29 · 700, white |
| Body / bullets | Atkinson Hyperlegible | **19.5** · 400 · line-height 1.38 |
| Diagram labels | Atkinson Hyperlegible | 22 · 700 |
| Captions, tile labels | Atkinson Hyperlegible | 18 · 400/700 |
| Code tokens (endpoints, class names) | IBM Plex Mono | 18 · 500 |
| Conclusion statement | Crimson Pro | 30 · 500, white |

Minimum text size **18 px** (≈ 18 pt at A1). Scale: 18 · 19.5 · 22 · 29 · 40 · 98.
Fonts: `https://fonts.googleapis.com/css2?family=Atkinson+Hyperlegible:wght@400;700&family=Crimson+Pro:wght@400;500;600;700&family=IBM+Plex+Mono:wght@400;500&display=swap`

### 3.3 Card anatomy, spacing, shape

- Spacing: card padding 14 / 20, bullet gap 7, gutter 20 (tightened from the first draft to fit the copy).
- **Card:** `card` fill, 1.5 px `border`, radius 14. **Header bar:** `navy`, 58 px tall, with a
  42-px circular **icon badge** (`teal-tint` fill, 25-px `teal` icon) at the left and the title beside it.
- **Bullets:** 9-px `navy` dot, 24-px indent, 7-px gap between bullets; `text-wrap: pretty` avoids one-word last lines.
- **Diagram box:** `teal-tint` fill, 2 px `teal-line` border, radius 10, label `navy` bold.
- **Arrows:** `navy`, 2.5 px, filled heads. **Workflow step:** `muted` box with a 40-px `navy` numbered circle
  overlapping its top edge. **Tech tile:** `muted`, radius 12, 34-px `navy` icon above an 18-px label.
- No shadows, no gradients except the banner's flat diagonal bands.

### 3.4 Icons

One set only: **Lucide** (stroke 1.75, 24-px grid), no emoji. Do **not** draw Java / Spring / Docker /
PostgreSQL logos (brand-asset rules) — use the generic glyph plus the text label.

| Where | Icon |
|---|---|
| Problem · Objectives · Applications · SDG | `target` · `gauge` · `globe` · `leaf` |
| Architecture · Methodology · Engine Logic | `layers` · `workflow` · `cpu` |
| Core Modules · Tech Stack · Highlights · Future | `layout-grid` · `code-xml` · `chart-column` · `rocket` |
| Tech tiles | Java `coffee` · Swing `app-window` · JDBC `plug` · PostgreSQL `database` · Spring Boot `sprout` · HikariCP `waypoints` · JSoup `file-code` · HttpClient `arrow-left-right` · Docker `container` · Hibernate/JPA `table-properties` · JUnit 5 `flask-conical` · Testcontainers `package-check` |
| Engine-logic outputs | worker `cpu` · semaphore `gauge` · seen-set `shield-check` |

### 3.5 Built vs Planned — never colour alone

| State | Box | Tag |
|---|---|---|
| **Built** | solid 2 px border | pill `BUILT` with a check icon, `navy` |
| **Planned** | **dashed** 2 px border, white fill | pill `PLANNED` with a clock icon, `gold` text |

The legend `Solid = built · Dashed = planned` sits at the right of the Architecture card's header bar.

---

## 4. Copy deck — final text (do not paraphrase; budgets are in §7)

### 4.1 Header

| Element | Text |
|---|---|
| Title | `JAVA WEB CRAWLER` |
| Subtitle | `Concurrent Web Crawler & Content Extractor` |
| Line 1 | `Advanced Java Project • [University / College name] • B.Tech [Branch], Semester [N] • AY 2026-27` |
| Line 2 | `Team: Eshaan [Surname] ([Roll No.]) • [Teammate 2] ([Roll No.]) • [Teammate 3] ([Roll No.])   |   Guide: [Faculty name]` |

### 4.2 Left column

**Problem Statement**
- Useful web data is scattered over thousands of pages; manual collection is slow.
- One-page-at-a-time crawlers idle on the network and can't tell when work is done.
- Careless crawlers revisit pages, loop forever, or reach private networks (SSRF).
- A concurrent, bounded, safe crawler with reliable storage is needed.

**Objectives**
- Crawl concurrently from seed URLs within depth, page and domain limits.
- Detect completion correctly while workers keep adding new links.
- Store pages and links atomically in PostgreSQL with JDBC transactions.
- Block unsafe URLs now; add robots.txt, rate limits and retries next.

**Real-World Applications**
- Search indexes and research datasets built from public websites.
- Tracking prices, news and policy pages for real content changes.
- Site audits: structure, broken links, SEO and accessibility checks.
- Gathering open course material and documentation for offline study.

**SDG Relevance** (three tiles: bold "SDG n" over the goal name)
- `SDG 4` Quality Education
- `SDG 9` Industry, Innovation & Infrastructure
- `SDG 16` Peace, Justice & Strong Institutions

### 4.3 Centre column

**System Architecture** — layered diagram, see §5.1.
Footnote: `Swing is the earlier GUI stage (simulated data); the web dashboard, graph and Watchtower are planned.`

**Methodology / Workflow** — seven numbered steps, see §5.2.

**Crawl Engine Logic** — mini diagram (§5.3) plus six bullets:
- `pending = queued + in-flight`: counted before a task is queued, retired only after it finishes.
- Links wait for the next level: breadth-first, so depth = shortest path.
- Seen-set and DB key `(job, url)` stop any page being stored twice.
- A Semaphore caps live requests; virtual threads make waiting cheap.
- `maxPages`, cancel and a time budget end a job cleanly.

Ribbon (`gold-tint`, navy bold): `Completion is detected by one counter, not by an empty queue.`

### 4.4 Right column

**Core Modules**
- REST API & validation
- Crawl orchestration & job lifecycle
- Frontier queue & concurrency
- Fetching, parsing & URL safety
- JDBC persistence (PostgreSQL)

**Technology Stack** — 4 × 3 tiles, in this order:
`Java 21` · `Swing` · `JDBC` · `PostgreSQL 16` / `Spring Boot 4.1.1` · `HikariCP` · `JSoup` · `HttpClient` / `Docker` · `Hibernate / JPA` · `JUnit 5` · `Testcontainers`

**Implementation Highlights / Outcomes**
- Virtual-thread engine, 50-request in-flight cap.
- Reproducible crawls: same 24 pages in 6 of 6 runs.
- Atomic JDBC saves: page + links commit or roll back.
- SSRF guard blocks localhost and private addresses.
- 36 tests; integration runs on throwaway PostgreSQL.

(An "API codes: 201 · 202 · 400 · 404 · 409" line was dropped from the built poster for space; add it back if there is room.)

**Challenges & Future Scope**
- Challenge: knowing when a crawl is finished while workers keep adding new links.
- Challenge: depth varied with thread timing; fixed with breadth-first levels.
- Next: robots.txt, rate limits, retries, dashboard.
- Future: Watchtower alerts and a distributed frontier.

### 4.5 Bottom bar

| Element | Text |
|---|---|
| Conclusion (left) | `Conclusion:` **Java Web Crawler turns core Advanced Java ideas — JDBC transactions, concurrency and REST — into a working, safe, tested crawler ready to grow into a polite, searchable, change-watching platform.** |
| GitHub (right) | `GitHub: github.com/[your-username]/java-web-crawler` · sub-line `Scientific poster summary of the Java Web Crawler project.` |

---

## 5. Diagram specs

### 5.1 System architecture (top → bottom, arrows point down unless noted)

| # | Node (bold) + sub-label (mono, `ink-2`) | State |
|---|---|---|
| 1a | **Java Swing Desktop Prototype** · login · control panel · results + CSV | Built, solid |
| 1b | **Web Dashboard + Graph** · search · link-graph view | Planned, dashed |
| 2 | **Spring Boot 4.1.1 REST API** · Bean Validation · 5 endpoints · async job start | Built |
| 3 | **Java 21 Crawl Engine** · CrawlOrchestrator · FrontierQueue · Virtual-Thread Workers · PageProcessor · UrlGuard | Built |
| 3a | beside node 3, two-way arrow labelled `HttpClient + JSoup`: **Public Websites** · HTTP / HTTPS | Built |
| 3b | full-width strip under the engine row: **Politeness & Resilience** · robots.txt · rate limiter · retry · circuit breaker | Planned, dashed |
| 4 | **JDBC Data Layer · HikariCP** · PageJdbcDao: transactions · batch inserts · SQLState | Built |
| 5 | **PostgreSQL 16 (Docker)** · jobs · pages · links — Hibernate creates the schema | Built |

Nodes 1a and 1b sit side by side and both feed node 2. Everything else is a single vertical stack.
**Label every arrow:** `REST · JSON` (1 → 2), `starts job` (2 → 3), `HttpClient + JSoup` (3 ↔ 3a),
`JDBC` (3 → 4), `SQL` (4 → 5).

### 5.2 Workflow — seven boxes in one row (numbered circles 1–7, small chevrons between)

1. User submits seeds, depth and page limit
2. API validates; UrlGuard checks every URL
3. Frontier queues URLs; skips repeats
4. Virtual threads fetch pages in parallel
5. JSoup extracts text and new links
6. One JDBC transaction saves page + links
7. Job ends when nothing is queued or running

### 5.3 Engine-logic mini diagram (left third of the card, bullets on the right two thirds)

A vertical chain of five boxes, each with its icon, in the order the code runs them:
`Seed URLs` → `Seen-set (+ DB key)` → `Frontier · BFS levels` → `Semaphore · max 50` → `Virtual-thread worker`
(the last one filled `teal`). A `teal` return arrow runs up the right side from the worker back into the
Seen-set box, labelled `new links` — this loop is the producer–consumer mechanism the whole design rests on.

---

## 6. Placeholders — keep as visible, editable text; **do not invent values**

| Placeholder | Fill with |
|---|---|
| `[University / College name]`, `[Branch]`, `[N]` | your institution, branch, semester (`AY 2026-27` assumed — change if wrong) |
| `Eshaan [Surname]`, `[Teammate 2]`, `[Teammate 3]`, `[Roll No.]` | team names and roll numbers |
| `[Faculty name]` | guide |
| `[University logo]` | drop the logo into the dashed box |
| `github.com/[your-username]/java-web-crawler` | the repo URL — **the repo has no remote yet** (not pushed as of 2026-11-22) |

## 7. Fit budget and overflow rules

- Column content height ≈ **1,260 px** (1695 − 32 − 242 − 20 − 20 − 88 − 32).
- At 19.5 px a left/right column line holds ≈ 55 characters, the centre ≈ 90.
- If a card overflows: 1) drop lines marked *optional*, 2) reduce body 19.5 → 19 px, 3) tighten card padding.
  **Never below 18 px; never cut a workflow step; never change a fact.** (The built poster has ≈ 20 px to spare
  in the centre column — it is the tightest.)

## 8. Acceptance checklist

- [ ] One artboard, ratio 1.414 : 1; column bottoms and footer aligned; 24-px gutters.
- [ ] All text is live, editable text; icons are Lucide vectors; no emoji; no tech-brand logos.
- [ ] Every text pair meets ≥ 4.5 : 1 (use the §3.1 tokens); nothing smaller than 18 px.
- [ ] Built vs Planned readable without colour (solid vs dashed + tag text + legend).
- [ ] No placeholder invented or silently filled; none left unlabelled.
- [ ] Nothing from the reference poster reused (text, names, logo, colours, project facts).
- [ ] Every claim matches §9.

## 9. Fact sources — re-verify before printing

| Claim on the poster | Where it comes from |
|---|---|
| 36 tests; integration on throwaway PostgreSQL | `./mvnw test` → 36 run, 0 failed (needs Docker Desktop); `PostgresTestConfig` (Testcontainers) |
| Same 24 pages in 6 of 6 runs | six identical live crawls of the 30-page local test site on 2026-10-05; guarded by `ConcurrentCrawlTests.depthIsTheShortestPathNoMatterWhichPagesFinishFirst` |
| 50 in-flight cap | `crawler.engine.max-in-flight=50` in `application.properties` |
| 5 endpoints, async start, 201 / 202 / 400 / 404 / 409 | `CrawlController` (`POST /crawls`, `GET /crawls/{id}`, `POST …/cancel`, `GET …/pages`) + `/actuator/health` |
| Atomic JDBC save, batch, SQLState | `PageJdbcDao` and `PageJdbcDaoTests` |
| SSRF guard | `UrlGuard`, `UrlGuardTests` |
| Level-by-level BFS, one pending counter | `FrontierQueue` Javadoc, `FrontierQueueTests` |
| Swing prototype uses simulated data | `swing-prototype/README.md` |
| Everything marked Planned | `docs/PRD.md` §11, milestones 3–6 |

**Keep it honest:** when a milestone ships, move its items from *Planned* to *Built* here and on the poster.
Facts above: 10 commits · 27 backend + 10 test + 6 Swing Java files · ≈ 3,900 lines of Java (2026-11-22).
