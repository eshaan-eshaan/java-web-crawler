package com.eshaan.crawler;

import com.eshaan.crawler.entity.CrawlJob;
import com.eshaan.crawler.repository.CrawlJobRepository;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A tiny website served from inside the test JVM, so crawler tests never touch the internet.
 *
 * <p>Besides serving pages it keeps score: how many times each path was requested (to prove no
 * page is fetched twice), when each request arrived (to prove pacing), and the highest number of
 * requests served at the same moment (to prove pages really are fetched in parallel). It can also
 * misbehave on purpose - fail a few times before succeeding, redirect, answer with the wrong
 * content type, send a huge body, or dribble a body out slowly - so that resilience features can be
 * tested for real.
 *
 * <p>{@link #totalRequests()} deliberately does not count {@code /robots.txt}: a polite crawler
 * asks for it, and tests about pages should not have to know that. Use {@link #hits} for it.
 */
public final class TestSite implements AutoCloseable {

    /** One answer the site can give. */
    private record Response(int status, String contentType, byte[] body, Map<String, String> headers,
                            long delayMs, long dripDelayMs) {
    }

    /** Decides the answer for the n-th request (1-based) to a path. */
    @FunctionalInterface
    private interface Route {
        Response respond(int hitNumber);
    }

    /** When a request arrived. */
    public record Arrival(String path, long nanoTime) {
    }

    private final HttpServer server;
    private final ExecutorService serverThreads = Executors.newCachedThreadPool();
    private final Map<String, Route> routes = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> hits = new ConcurrentHashMap<>();
    private final List<Arrival> arrivals = new CopyOnWriteArrayList<>();
    private final Set<String> userAgents = ConcurrentHashMap.newKeySet();
    private final AtomicInteger current = new AtomicInteger();
    private final AtomicInteger peak = new AtomicInteger();
    private final AtomicInteger total = new AtomicInteger();
    private volatile long baseLatencyMs;
    private volatile long jitterMs;

    public TestSite() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(serverThreads);          // many requests served at once
        server.createContext("/", this::handle);
        server.start();
    }

    // ------------------------------------------------------------------ addresses

    /** Full URL for a path on this site. */
    public String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    public String host() {
        return "127.0.0.1";
    }

    // ------------------------------------------------------------------ ordinary pages

    /** A normal HTML page that links to {@code hrefs}. */
    public TestSite page(String path, String... hrefs) {
        return respondWith(path, hit -> html(200, html(path, hrefs), 0));
    }

    /** An HTML page that takes {@code delayMs} to answer. */
    public TestSite slowPage(String path, long delayMs, String... hrefs) {
        return respondWith(path, hit -> html(200, html(path, hrefs), delayMs));
    }

    /** Every request takes at least this long (makes overlapping requests easy to observe). */
    public TestSite latency(long ms) {
        this.baseLatencyMs = ms;
        return this;
    }

    /** Adds a random 0..maxMs delay to every request, so pages finish in an unpredictable order. */
    public TestSite jitter(long maxMs) {
        this.jitterMs = maxMs;
        return this;
    }

    // ------------------------------------------------------------------ robots.txt and sitemaps

    /** Serves this text as {@code /robots.txt}. */
    public TestSite robots(String text) {
        return text("/robots.txt", "text/plain", text);
    }

    /** Serves a sitemap listing {@code urls} (pairs of loc, lastmod; lastmod may be null) at {@code path}. */
    public TestSite sitemap(String path, String... locAndLastmodPairs) {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n");
        for (int i = 0; i < locAndLastmodPairs.length; i += 2) {
            xml.append("<url><loc>").append(locAndLastmodPairs[i]).append("</loc>");
            if (locAndLastmodPairs[i + 1] != null) {
                xml.append("<lastmod>").append(locAndLastmodPairs[i + 1]).append("</lastmod>");
            }
            xml.append("</url>\n");
        }
        return text(path, "application/xml", xml.append("</urlset>").toString());
    }

    // ------------------------------------------------------------------ arbitrary answers

    /** Any text answer with any content type. */
    public TestSite text(String path, String contentType, String body) {
        return bytes(path, contentType, body.getBytes(StandardCharsets.UTF_8));
    }

    public TestSite bytes(String path, String contentType, byte[] body) {
        return respondWith(path, hit -> new Response(200, contentType, body, Map.of(), 0, 0));
    }

    /** Always answers with this status (and a small HTML body). */
    public TestSite status(String path, int status) {
        return respondWith(path, hit -> html(status, "<html><body>status " + status + "</body></html>", 0));
    }

    /** Answers {@code failures} times with {@code failStatus}, then behaves like a normal page. */
    public TestSite flaky(String path, int failures, int failStatus, String... hrefs) {
        return flaky(path, failures, failStatus, -1, hrefs);
    }

    /** Like {@link #flaky(String, int, int, String...)} but the failures carry a {@code Retry-After} header. */
    public TestSite flaky(String path, int failures, int failStatus, int retryAfterSeconds, String... hrefs) {
        return respondWith(path, hit -> {
            if (hit <= failures) {
                Map<String, String> headers = retryAfterSeconds >= 0
                        ? Map.of("Retry-After", String.valueOf(retryAfterSeconds)) : Map.of();
                return new Response(failStatus, "text/html", "<html><body>try later</body></html>".getBytes(StandardCharsets.UTF_8),
                        headers, 0, 0);
            }
            return html(200, html(path, hrefs), 0);
        });
    }

    public TestSite redirect(String path, int status, String location) {
        return respondWith(path, hit -> new Response(status, "text/html", new byte[0],
                Map.of("Location", location), 0, 0));
    }

    /** An HTML page of roughly {@code approxBytes} bytes. */
    public TestSite bigPage(String path, int approxBytes) {
        return respondWith(path, hit -> {
            StringBuilder sb = new StringBuilder("<html><head><title>big</title></head><body>");
            while (sb.length() < approxBytes) {
                sb.append("<p>lorem ipsum dolor sit amet consectetur</p>");
            }
            return html(200, sb.append("</body></html>").toString(), 0);
        });
    }

    /**
     * A 200 page whose body arrives one byte every {@code dripMs} milliseconds - a "slow-drip"
     * server that would hold a worker for ever without a total time limit.
     */
    public TestSite dripPage(String path, int bodyBytes, long dripMs) {
        return respondWith(path, hit -> new Response(200, "text/html",
                ("<html><body>" + "x".repeat(Math.max(0, bodyBytes - 26)) + "</body></html>").getBytes(StandardCharsets.UTF_8),
                Map.of(), 0, dripMs));
    }

    private TestSite respondWith(String path, Route route) {
        routes.put(path, route);
        return this;
    }

    // ------------------------------------------------------------------ the scoreboard

    /** How many times {@code path} was requested. */
    public int hits(String path) {
        AtomicInteger n = hits.get(path);
        return n == null ? 0 : n.get();
    }

    /** Requests for anything except {@code /robots.txt}. */
    public int totalRequests() {
        return total.get();
    }

    /** Most requests that were being served simultaneously. */
    public int peakConcurrency() {
        return peak.get();
    }

    /** Every request in the order it arrived (robots.txt included). */
    public List<Arrival> arrivals() {
        return Collections.unmodifiableList(new ArrayList<>(arrivals));
    }

    /** Arrival times (nanoTime) of requests for the given paths, in order. */
    public List<Long> arrivalTimes(String... paths) {
        Set<String> wanted = Set.of(paths);
        List<Long> times = new ArrayList<>();
        for (Arrival a : arrivals) {
            if (wanted.contains(a.path())) {
                times.add(a.nanoTime());
            }
        }
        return times;
    }

    /** The distinct User-Agent header values the site was called with. */
    public Set<String> userAgents() {
        return Set.copyOf(userAgents);
    }

    // ------------------------------------------------------------------ serving

    private static Response html(int status, String body, long delayMs) {
        return new Response(status, "text/html; charset=utf-8", body.getBytes(StandardCharsets.UTF_8), Map.of(), delayMs, 0);
    }

    private static String html(String title, String... hrefs) {
        StringBuilder sb = new StringBuilder("<html><head><title>").append(title).append("</title></head><body>")
                .append("<h1>Page ").append(title).append("</h1><p>Some readable text for ").append(title).append(".</p>");
        for (String href : hrefs) {
            sb.append("<a href=\"").append(href).append("\">link</a> ");
        }
        return sb.append("</body></html>").toString();
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        boolean isRobots = path.equals("/robots.txt");
        int now = current.incrementAndGet();
        peak.accumulateAndGet(now, Math::max);
        if (!isRobots) {
            total.incrementAndGet();
        }
        int hitNumber = hits.computeIfAbsent(path, k -> new AtomicInteger()).incrementAndGet();
        arrivals.add(new Arrival(path, System.nanoTime()));
        String userAgent = exchange.getRequestHeaders().getFirst("User-Agent");
        if (userAgent != null) {
            userAgents.add(userAgent);
        }
        try {
            Route route = routes.get(path);
            Response response = route == null
                    ? html(404, "<html><body>not found</body></html>", 0)
                    : route.respond(hitNumber);

            long delay = baseLatencyMs + response.delayMs()
                    + (jitterMs > 0 ? ThreadLocalRandom.current().nextLong(jitterMs + 1) : 0);
            if (delay > 0) {
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }

            if (response.contentType() != null) {
                exchange.getResponseHeaders().add("Content-Type", response.contentType());
            }
            response.headers().forEach((k, v) -> exchange.getResponseHeaders().add(k, v));
            byte[] body = response.body();
            exchange.sendResponseHeaders(response.status(), body.length == 0 ? -1 : body.length);
            if (body.length > 0) {
                try (OutputStream out = exchange.getResponseBody()) {
                    if (response.dripDelayMs() > 0) {
                        for (byte b : body) {
                            out.write(b);
                            out.flush();
                            try {
                                Thread.sleep(response.dripDelayMs());
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                return;
                            }
                        }
                    } else {
                        out.write(body);
                    }
                } catch (IOException clientWentAway) {
                    // the crawler gave up on a slow download: expected in the slow-drip test
                }
            }
        } finally {
            current.decrementAndGet();
            exchange.close();
        }
    }

    @Override
    public void close() {
        server.stop(0);
        serverThreads.shutdownNow();
    }

    /** Polls until the job reaches COMPLETED, FAILED or CANCELLED. */
    public static CrawlJob awaitTerminal(CrawlJobRepository repository, long jobId, Duration timeout)
            throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            CrawlJob job = repository.findById(jobId).orElseThrow();
            if (job.getStatus().isTerminal()) {
                return job;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("job " + jobId + " did not finish within " + timeout);
    }
}
