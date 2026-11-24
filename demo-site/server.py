#!/usr/bin/env python3
"""
Harbour Town - a pretend website for demonstrating the crawler OFFLINE.

It behaves like a real small site, on purpose, so every feature of the crawler has something to chew on:

  * ordinary pages with menus, a sidebar, a cookie banner and a footer around the real text
    (the crawler's boilerplate remover should keep only the article)
  * robots.txt   - forbids /private/ and asks for a 1 second pause between requests
  * sitemap.xml  - lists a page that no link points to, with last-modified dates
  * /files/brochure.pdf        - not HTML: recorded, never downloaded or parsed
  * /old-harbour               - a redirect
  * /flaky                     - fails twice, then works (retry with backoff)
  * /slow                      - answers after 2 seconds
  * /broken/1 ... /broken/8    - always HTTP 500 (the circuit breaker should stop hammering them)

Every request is printed with a timestamp, so you can WATCH the crawler's pacing and politeness.

    python server.py            # http://127.0.0.1:8081/
    python server.py 9000       # another port

Then, in the dashboard (the crawler must be started with crawler.engine.allow-private-addresses=true,
because this site lives on localhost - the crawler normally refuses private addresses on purpose):
start a crawl from  http://127.0.0.1:8081/
"""
import html
import sys
import threading
import time
from datetime import datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HOST = "127.0.0.1"
PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8081

NAV = [("/", "Home"), ("/harbour.html", "The harbour"), ("/market.html", "Fish market"),
       ("/recipes/", "Recipes"), ("/history/", "History"), ("/visit.html", "Visit us"), ("/news/", "News")]

# path -> (title, [paragraphs], [paths linked from the end of the article])
PAGES = {
    "/": ("Welcome to Harbour Town", [
        "Harbour Town is a small fishing port on a rocky coast, home to about four thousand people, forty fishing boats, "
        "and one very stubborn lighthouse. Visitors come for the fresh seafood, the long beach, and the slow pace of life.",
        "This website is a pretend one. It exists so that a web crawler has something realistic to explore: pages that link "
        "to each other, pages that nobody links to, a page that fails now and then, and a section that keeps its doors shut.",
    ], ["/harbour.html", "/market.html", "/recipes/", "/history/", "/visit.html", "/news/"]),

    "/harbour.html": ("The harbour", [
        "The harbour was built in 1890 from granite carried down the coast by barge. Its two long arms enclose a basin "
        "where the fishing fleet ties up each evening, and where the first boats leave again before dawn.",
        "Every morning the catch is unloaded onto the quay: mackerel in silver heaps, boxes of crab and lobster, and now and "
        "then a conger eel as long as a child. The quay is open to anyone who wants to watch, as long as they keep clear of the winches.",
        "Boats are repaired in the old slipway at the northern arm, where three generations of the same family have worked "
        "on hulls, engines, and nets. Ask politely and they will show you the workshop.",
    ], ["/boats.html", "/lighthouse.html", "/weather.html", "/market.html"]),

    "/boats.html": ("The fishing fleet", [
        "Forty boats work out of Harbour Town. Most are small wooden trawlers painted in bright colours so that their owners "
        "can recognise them from the shore, and the oldest, a trawler named Margaret Ann, has not missed a fishing season in ninety years.",
        "The boats fish for mackerel in summer, for crab and lobster in spring and autumn, and for whatever the weather allows "
        "in winter. A good day's catch is shared between the crew according to rules that nobody has ever written down.",
    ], ["/harbour.html", "/market.html", "/old-harbour"]),

    "/lighthouse.html": ("The lighthouse", [
        "The lighthouse stands on a rock at the mouth of the harbour and has guided boats home since 1894. Its lamp was once "
        "lit with oil, then with gas, and since 1962 with electricity, but the glass lens is still the original one.",
        "Keepers lived in the tower until it was automated in 1988. Their logbooks, which record every storm, every rescue and "
        "every unusually quiet night, are kept in the harbour museum and can be read on request.",
    ], ["/harbour.html", "/history/", "/weather.html"]),

    "/weather.html": ("Weather and storms", [
        "Winter storms arrive suddenly on this coast, so the harbour master posts a warning on the quay whenever the wind is "
        "expected to pass force eight. Boats stay in port on those days and the whole town seems to hold its breath.",
        "Summer is mild, with long evenings and sea mist in the early morning that usually clears by ten. Visitors who plan to "
        "walk along the sea wall should check the forecast first, because waves can wash over it during a high tide.",
    ], ["/harbour.html", "/lighthouse.html", "/visit.html"]),

    "/market.html": ("The fish market", [
        "The fish market opens at six every morning beside the quay. Stalls sell mackerel, haddock, crab and lobster that were "
        "in the sea only hours earlier, and the prices are chalked on small boards that change as the morning goes on.",
        "Regulars know that the best crab is gone by eight, that the mackerel is cheapest just before closing, and that the "
        "stall at the far end will happily gut and fillet anything you buy from it, free of charge.",
    ], ["/recipes/", "/boats.html", "/news/", "/private/prices.html"]),

    "/recipes/": ("Recipes from the quay", [
        "These recipes come from the fishing families of Harbour Town. None of them uses more than six ingredients, because "
        "the fish is meant to be the main thing on the plate.",
    ], ["/recipes/fish-stew.html", "/recipes/crab-cakes.html", "/recipes/grilled-mackerel.html", "/market.html"]),

    "/recipes/fish-stew.html": ("Harbour fish stew", [
        "Fry an onion and two cloves of garlic in olive oil until soft, add a tin of chopped tomatoes and a glass of white wine, "
        "and simmer for ten minutes. Add chunks of haddock and a handful of mussels, cover the pan, and cook until the mussels open.",
        "Serve in deep bowls with crusty bread. The stew is better on the second day, which is why the fishermen's wives always "
        "make far too much of it.",
    ], ["/recipes/", "/market.html"]),

    "/recipes/crab-cakes.html": ("Crab cakes", [
        "Mix the white meat of one crab with breadcrumbs, a beaten egg, a spoonful of mustard, and plenty of black pepper. "
        "Shape the mixture into small cakes and chill them for an hour so that they hold together in the pan.",
        "Fry the cakes in butter for three minutes on each side until golden, and serve with lemon and a green salad. "
        "Never use more than one egg: the crab should be the only thing you can taste.",
    ], ["/recipes/", "/recipes/fish-stew.html"]),

    "/recipes/grilled-mackerel.html": ("Grilled mackerel", [
        "Mackerel needs almost nothing. Score the skin, rub it with salt and a little oil, and grill it close to the heat for "
        "four minutes on each side until the skin blisters and the flesh turns opaque.",
        "Serve with boiled potatoes and a sharp gooseberry sauce, the traditional partner that cuts through the richness of the fish.",
    ], ["/recipes/", "/market.html"]),

    "/history/": ("History of Harbour Town", [
        "Harbour Town began as a cluster of fishermen's cottages in the twelfth century and grew into a proper port only "
        "when the granite harbour was finished in 1890. The next hundred years brought railways, wars and a fish-canning boom.",
    ], ["/history/1890.html", "/history/1950.html", "/lighthouse.html"]),

    "/history/1890.html": ("1890: the harbour is built", [
        "Construction of the harbour took four years and two hundred workers. Granite was quarried further up the coast and "
        "brought down by barge, and the work stopped only for storms and for the funeral of the first master mason.",
        "When the harbour opened in the spring of 1890 the whole town gathered on the quay, and the first boat to enter, "
        "the Margaret Ann, was met with a cheer that, they say, could be heard in the next village.",
    ], ["/history/", "/harbour.html"]),

    "/history/1950.html": ("1950: the canning boom", [
        "After the war a fish-canning factory opened beside the harbour and, for twenty years, employed half the town. "
        "The smell of cooking mackerel drifted over the rooftops, and nobody who lived through it has ever forgotten it.",
        "The factory closed in 1971 when the shoals thinned and tastes changed. Its brick chimney still stands, and plans to turn "
        "the building into a museum have been discussed at every council meeting since.",
    ], ["/history/", "/news/"]),

    "/visit.html": ("Visiting Harbour Town", [
        "Trains from the city take about two hours and stop a ten-minute walk from the quay. There is a small car park behind "
        "the market, but it fills early on summer weekends, so the town council recommends arriving by train or bus.",
        "A printable leaflet with a map and opening times is available as a brochure. The tourist office, next to the market, "
        "is open every day except Christmas Day, and its staff know the tide tables by heart.",
    ], ["/files/brochure.pdf", "/weather.html", "/flaky", "/slow", "/broken/"]),

    "/news/": ("Harbour Town news", [
        "Local news from the harbour, the market and the town council. Older items are listed below; the newest are on top.",
    ], ["/news/2026-06.html", "/news/2026-09.html", "/market.html"]),

    "/news/2026-06.html": ("June 2026: record mackerel catch", [
        "The fleet landed more mackerel in a single week this June than in the whole of last summer, and the market ran out of "
        "ice twice. Fishermen put the surge down to warm water drifting in from the south.",
    ], ["/news/", "/boats.html"]),

    "/news/2026-09.html": ("September 2026: lighthouse lamp replaced", [
        "The lamp of the lighthouse was replaced this month with a modern LED unit that uses a tenth of the electricity. "
        "The original glass lens stays, so from the sea the light looks exactly as it has for a hundred and thirty years.",
    ], ["/news/", "/lighthouse.html"]),

    # Not linked from anywhere: only the sitemap knows about it.
    "/hidden/secret-garden.html": ("The secret garden", [
        "Behind the old canning factory there is a walled garden that no sign points to. It was planted in 1923 by the factory "
        "manager's wife, who grew roses, herbs and a pear tree that still gives fruit every autumn.",
        "The garden is open to anyone who finds it. Visitors are asked only to close the gate behind them, so that the "
        "neighbour's goats stay where they belong.",
    ], ["/"]),

    # Forbidden by robots.txt: a polite crawler never fetches these.
    "/private/staff.html": ("Staff only", ["Harbour staff contact list - not for crawlers."], ["/"]),
    "/private/prices.html": ("Wholesale prices", ["Wholesale price list - not for crawlers."], ["/"]),
}

SITEMAP = [  # (path, last modified) - the freshest first is up to the crawler, not the file
    ("/hidden/secret-garden.html", "2026-11-01"), ("/news/2026-09.html", "2026-09-30"),
    ("/news/2026-06.html", "2026-06-30"), ("/harbour.html", "2026-03-15"), ("/market.html", "2026-02-01"),
    ("/recipes/fish-stew.html", "2025-11-20"), ("/history/1890.html", "2024-05-05"),
]

_counters = {"flaky": 0}
_lock = threading.Lock()
BROKEN = [f"/broken/{i}" for i in range(1, 9)]

# Pages whose BEHAVIOUR is special are kept out of PAGES: they are served by explicit code below.
FLAKY_PAGE = ("The page that sometimes fails", [
    "If you can read this, the crawler asked again after a failure and was rewarded. "
    "That is exactly what retry with backoff is for."], ["/visit.html"])
SLOW_PAGE = ("The slow page", [
    "This page takes two seconds to answer, so a crawler that waits politely still gets it."], ["/visit.html"])
BROKEN_INDEX = ("Section under repair", [
    "Every page in this section is broken on purpose: they all answer with a server error. "
    "A crawler that kept retrying them would waste its time, so its circuit breaker steps in."], BROKEN)


def render(content) -> str:
    title, paragraphs, links = content
    nav = "".join(f'<li><a href="{p}">{html.escape(t)}</a></li>' for p, t in NAV)
    body = "".join(f"<p>{html.escape(p)}</p>" for p in paragraphs)
    related = "".join(f'<li><a href="{p}">{html.escape(p)}</a></li>' for p in links)
    return f"""<!doctype html>
<html lang="en"><head><meta charset="utf-8"><title>{html.escape(title)} - Harbour Town</title></head>
<body>
<header><a href="/">Harbour Town</a><nav><ul>{nav}</ul></nav></header>
<div class="cookie-banner">We use cookies to make this site better. <button>Accept</button></div>
<main><article>
<h1>{html.escape(title)}</h1>
{body}
<h2>Related pages</h2><ul>{related}</ul>
</article>
<aside class="sidebar"><h3>Popular pages</h3><ul><li><a href="/market.html">Fish market</a></li><li><a href="/recipes/">Recipes</a></li><li><a href="/visit.html">Visit us</a></li></ul></aside>
</main>
<footer><p>&copy; 2026 Harbour Town Council. All rights reserved. <a href="/private/staff.html">Staff</a></p></footer>
</body></html>"""


class Handler(BaseHTTPRequestHandler):
    server_version = "HarbourTown/1.0"

    def log_message(self, fmt, *args):      # one clear line per request, with a millisecond clock
        stamp = datetime.now().strftime("%H:%M:%S.%f")[:-3]
        who = (self.headers.get("User-Agent") or "-").split(" ")[0]
        print(f"[{stamp}] {self.command:4} {self.path:34} -> {args[1] if len(args) > 1 else '-'}   {who}", flush=True)

    def send(self, status, body=b"", ctype="text/html; charset=utf-8", headers=None):
        self.send_response(status)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        for key, value in (headers or {}).items():
            self.send_header(key, value)
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def page(self, content, status=200):
        self.send(status, render(content).encode("utf-8"))

    def do_HEAD(self):
        self.do_GET()

    def do_GET(self):
        path = self.path.split("?", 1)[0]
        if path in PAGES:
            return self.page(PAGES[path])
        if path == "/robots.txt":
            host = self.headers.get("Host", f"{HOST}:{PORT}")
            text = f"User-agent: *\nDisallow: /private/\nCrawl-delay: 1\n\nSitemap: http://{host}/sitemap.xml\n"
            return self.send(200, text.encode(), "text/plain; charset=utf-8")
        if path == "/sitemap.xml":
            host = self.headers.get("Host", f"{HOST}:{PORT}")
            urls = "".join(f"<url><loc>http://{host}{p}</loc><lastmod>{d}</lastmod></url>" for p, d in SITEMAP)
            xml = ('<?xml version="1.0" encoding="UTF-8"?>'
                   f'<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">{urls}</urlset>')
            return self.send(200, xml.encode(), "application/xml")
        if path == "/files/brochure.pdf":
            return self.send(200, b"%PDF-1.4\n" + b"Harbour Town visitor brochure (not really a PDF).\n" * 40, "application/pdf")
        if path == "/old-harbour":
            return self.send(301, b"", headers={"Location": "/harbour.html"})
        if path == "/flaky":
            with _lock:
                _counters["flaky"] += 1
                attempt = _counters["flaky"]
            if attempt % 3 != 0:            # fail, fail, succeed, fail, fail, succeed ...
                return self.send(503, b"<html><body>Please try again in a moment.</body></html>", headers={"Retry-After": "1"})
            return self.page(FLAKY_PAGE)
        if path == "/slow":
            time.sleep(2)
            return self.page(SLOW_PAGE)
        if path == "/broken/":
            return self.page(BROKEN_INDEX)
        if path in BROKEN:
            return self.send(500, b"<html><body>Internal Server Error</body></html>")
        return self.send(404, b"<html><body><h1>Not found</h1></body></html>")


def main():
    server = ThreadingHTTPServer((HOST, PORT), Handler)
    print(f"Harbour Town demo site on http://{HOST}:{PORT}/   (Ctrl+C to stop)", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nstopped")


if __name__ == "__main__":
    main()
