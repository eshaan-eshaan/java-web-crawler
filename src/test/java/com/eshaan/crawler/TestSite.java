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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A tiny website served from inside the test JVM, so crawler tests never touch the internet.
 *
 * <p>It also keeps score: how many times each path was requested (to prove no page is fetched
 * twice) and the highest number of requests that were being served at the same moment (to
 * prove pages really are fetched in parallel).
 */
final class TestSite implements AutoCloseable {

    private record Route(int status, String body, long delayMs) {
    }

    private final HttpServer server;
    private final ExecutorService serverThreads = Executors.newCachedThreadPool();
    private final Map<String, Route> routes = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> hits = new ConcurrentHashMap<>();
    private final AtomicInteger current = new AtomicInteger();
    private final AtomicInteger peak = new AtomicInteger();
    private final AtomicInteger total = new AtomicInteger();
    private volatile long baseLatencyMs;
    private volatile long jitterMs;

    TestSite() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(serverThreads);          // many requests served at once
        server.createContext("/", this::handle);
        server.start();
    }

    /** Full URL for a path on this site. */
    String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    String host() {
        return "127.0.0.1";
    }

    /** A normal HTML page that links to {@code hrefs}. */
    TestSite page(String path, String... hrefs) {
        return route(path, 200, html(path, hrefs), 0);
    }

    /** An HTML page that takes {@code delayMs} to answer. */
    TestSite slowPage(String path, long delayMs, String... hrefs) {
        return route(path, 200, html(path, hrefs), delayMs);
    }

    /** Every request takes at least this long (makes overlapping requests easy to observe). */
    TestSite latency(long ms) {
        this.baseLatencyMs = ms;
        return this;
    }

    /** Adds a random 0..maxMs delay to every request, so pages finish in an unpredictable order. */
    TestSite jitter(long maxMs) {
        this.jitterMs = maxMs;
        return this;
    }

    private TestSite route(String path, int status, String body, long delayMs) {
        routes.put(path, new Route(status, body, delayMs));
        return this;
    }

    int hits(String path) {
        AtomicInteger n = hits.get(path);
        return n == null ? 0 : n.get();
    }

    int totalRequests() {
        return total.get();
    }

    /** Most requests that were being served simultaneously. */
    int peakConcurrency() {
        return peak.get();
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
        int now = current.incrementAndGet();
        peak.accumulateAndGet(now, Math::max);
        total.incrementAndGet();
        hits.computeIfAbsent(path, k -> new AtomicInteger()).incrementAndGet();
        try {
            Route route = routes.get(path);
            long delay = baseLatencyMs + (route == null ? 0 : route.delayMs())
                    + (jitterMs > 0 ? ThreadLocalRandom.current().nextLong(jitterMs + 1) : 0);
            if (delay > 0) {
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            int status = route == null ? 404 : route.status();
            String body = route == null ? "<html><body>not found</body></html>" : route.body();
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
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
    static CrawlJob awaitTerminal(CrawlJobRepository repository, long jobId, Duration timeout)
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
