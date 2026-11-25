package com.eshaan.crawler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eshaan.crawler.fingerprint.SimHash;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The HTTP API exactly as a client sees it: a real server on a random port, real filters, real JSON,
 * real PostgreSQL. This context has an API key, a low page cap and a low limit on concurrent crawls,
 * so those protections can be tested too.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "crawler.engine.allow-private-addresses=true",
        "crawler.politeness.default-delay-ms=0",
        "crawler.retry.base-backoff-ms=20",
        "crawler.retry.max-backoff-ms=200",
        "crawler.security.api-key=test-key-123",
        "crawler.engine.max-pages-cap=50",
        "crawler.engine.max-concurrent-jobs=3"
})
@Import(PostgresTestConfig.class)
class ApiTests {

    private static final String KEY = "test-key-123";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Value("${local.server.port}")
    int port;

    private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    // ------------------------------------------------------------------ tiny HTTP helpers

    private record Reply(int status, String body, java.net.http.HttpHeaders headers) {
        JsonNode json() {
            return JSON.readTree(body);
        }

        String header(String name) {
            return headers.firstValue(name).orElse(null);
        }
    }

    private Reply send(String method, String path, String body, String... headerPairs) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(20));
        for (int i = 0; i < headerPairs.length; i += 2) {
            request.header(headerPairs[i], headerPairs[i + 1]);
        }
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return new Reply(response.statusCode(), response.body(), response.headers());
    }

    private Reply get(String path) throws Exception {
        return send("GET", path, null);
    }

    private Reply post(String path, String body) throws Exception {
        return send("POST", path, body, "X-API-Key", KEY);
    }

    private static String crawlBody(String seed, int depth, int pages) {
        return "{\"seedUrls\":[\"" + seed + "\"],\"maxDepth\":" + depth + ",\"maxPages\":" + pages + "}";
    }

    private long startCrawl(String seed, int depth, int pages) throws Exception {
        Reply reply = post("/crawls", crawlBody(seed, depth, pages));
        assertEquals(201, reply.status(), reply.body());
        return reply.json().get("jobId").asLong();
    }

    private JsonNode awaitFinished(long jobId) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        while (System.nanoTime() < deadline) {
            JsonNode status = get("/crawls/" + jobId).json();
            if (Set.of("COMPLETED", "FAILED", "CANCELLED").contains(status.get("status").asText())) {
                return status;
            }
            Thread.sleep(40);
        }
        throw new AssertionError("job " + jobId + " did not finish");
    }

    /** Id of the newest job, or 0 if there is none yet. */
    private long newestJobId() throws Exception {
        JsonNode newest = get("/crawls?limit=1").json();
        return newest.size() == 0 ? 0 : newest.get(0).get("jobId").asLong();
    }

    private void assertErrorShape(Reply reply, int status, String path) {
        assertEquals(status, reply.status(), reply.body());
        assertTrue(reply.header("Content-Type").startsWith("application/json"), reply.header("Content-Type"));
        JsonNode error = reply.json();
        assertEquals(status, error.get("status").asInt());
        assertFalse(error.get("error").asText().isBlank());
        assertFalse(error.get("message").asText().isBlank());
        assertEquals(path, error.get("path").asText());
        assertNotNull(error.get("timestamp"));
        assertFalse(reply.body().contains("Exception") || reply.body().contains("at com.") || reply.body().contains("\tat "),
                "no stack traces or class names may leak: " + reply.body());
    }

    // ------------------------------------------------------------------ the API key

    @Test
    void startingACrawlNeedsTheApiKey() throws Exception {
        try (TestSite site = new TestSite().page("/")) {
            long newestBefore = newestJobId();

            Reply noKey = send("POST", "/crawls", crawlBody(site.url("/"), 0, 5));
            Reply wrongKey = send("POST", "/crawls", crawlBody(site.url("/"), 0, 5), "X-API-Key", "nope");

            assertErrorShape(noKey, 401, "/crawls");
            assertErrorShape(wrongKey, 401, "/crawls");
            assertNotNull(noKey.header("WWW-Authenticate"));
            assertEquals(newestBefore, newestJobId(), "a refused request starts nothing");
            assertEquals(0, site.totalRequests());

            Reply accepted = post("/crawls", crawlBody(site.url("/"), 0, 5));
            assertEquals(201, accepted.status());
            long id = accepted.json().get("jobId").asLong();
            assertEquals("/crawls/" + id, accepted.header("Location"));
            awaitFinished(id);
        }
    }

    @Test
    void cancellingAlsoNeedsTheKeyButReadingNeverDoes() throws Exception {
        assertErrorShape(send("POST", "/crawls/1/cancel", null), 401, "/crawls/1/cancel");
        assertEquals(200, get("/crawls").status());
        assertEquals(200, get("/domains").status());
        assertEquals("UP", get("/actuator/health").json().get("status").asText());
    }

    // ------------------------------------------------------------------ the dashboard and browser protections

    @Test
    void theDashboardIsServedWithStrictBrowserProtections() throws Exception {
        Reply page = get("/");
        assertEquals(200, page.status());
        assertTrue(page.header("Content-Type").startsWith("text/html"));
        assertTrue(page.body().contains("<title>Crawler dashboard</title>"));

        String csp = page.header("Content-Security-Policy");
        assertNotNull(csp);
        assertTrue(csp.contains("default-src 'none'") && csp.contains("script-src 'self'") && csp.contains("frame-ancestors 'none'"), csp);
        assertFalse(csp.contains("unsafe-inline") || csp.contains("unsafe-eval"), "inline code must stay blocked: " + csp);
        assertEquals("nosniff", page.header("X-Content-Type-Options"));
        assertEquals("DENY", page.header("X-Frame-Options"));
        assertEquals("no-referrer", page.header("Referrer-Policy"));

        assertEquals(200, get("/app.js").status());
        assertTrue(get("/app.js").header("Content-Type").contains("javascript"));
        assertEquals(200, get("/style.css").status());
        assertEquals(200, get("/favicon.svg").status());

        assertEquals("no-store", get("/crawls").header("Cache-Control"), "job status must never be served stale");
        assertNotNull(get("/crawls").header("Content-Security-Policy"), "API responses carry the headers too");
    }

    // ------------------------------------------------------------------ a whole crawl through the API

    @Test
    void aCrawlCanBeStartedWatchedSearchedReadAndExported() throws Exception {
        try (TestSite site = new TestSite()) {
            site.text("/", "text/html", "<html><head><title>Harbour guide</title></head><body><article><p>"
                    + "Welcome to the harbour, where fishing boats unload fresh mackerel every morning, and the market opens early. "
                    + "Visitors enjoy the old lighthouse, the quiet beach, and the friendly cafes along the water.</p>"
                    + "<a href=\"/boats\">boats</a> <a href=\"/weather\">weather</a></article></body></html>");
            site.text("/boats", "text/html", "<html><head><title>Fishing boats, big & small</title></head><body><article><p>"
                    + "The fishing fleet has forty boats, each painted in bright colours, and the oldest, a wooden trawler, "
                    + "has worked these waters for more than ninety years without ever missing a season.</p></article></body></html>");
            site.text("/weather", "text/html", "<html><head><title>=HYPERLINK(\"http://evil\")</title></head><body><article><p>"
                    + "Winter storms arrive suddenly in this region, so the harbour master posts warnings, and visitors are "
                    + "advised to check the forecast before planning a walk along the exposed sea wall.</p></article></body></html>");

            long id = startCrawl(site.url("/"), 1, 10);
            JsonNode done = awaitFinished(id);

            // status
            assertEquals("COMPLETED", done.get("status").asText());
            assertEquals(3, done.get("pagesFetched").asLong());
            assertEquals(0, done.get("errorCount").asInt());
            assertEquals(site.url("/"), done.get("seedUrls").get(0).asText());
            assertEquals(10, done.get("maxPages").asInt());
            assertNotNull(done.get("createdAt"));

            // the job list
            JsonNode list = get("/crawls?limit=5").json();
            assertEquals(id, list.get(0).get("jobId").asLong(), "newest first");

            // all pages, then a search
            JsonNode all = get("/crawls/" + id + "/pages").json();
            assertEquals(3, all.get("total").asInt());
            assertEquals(3, all.get("results").size());
            assertEquals("Harbour guide", all.get("results").get(0).get("title").asText());

            JsonNode search = get("/crawls/" + id + "/pages?query=mackerel").json();
            assertEquals(1, search.get("total").asInt());
            JsonNode hit = search.get("results").get(0);
            assertEquals(site.url("/"), hit.get("url").asText());
            assertTrue(hit.get("snippet").asText().contains("«mackerel»"), hit.get("snippet").asText());
            assertTrue(hit.get("rank").asDouble() > 0);

            JsonNode ranked = get("/crawls/" + id + "/pages?query=harbour").json();
            assertEquals(2, ranked.get("total").asInt(), "two pages mention the harbour");
            assertEquals(site.url("/"), ranked.get("results").get(0).get("url").asText(), "the page titled 'Harbour guide' ranks first");

            // one page in full
            long pageId = hit.get("id").asLong();
            JsonNode page = get("/pages/" + pageId).json();
            assertTrue(page.get("cleanText").asText().contains("fishing boats unload fresh mackerel"));
            assertEquals("Harbour guide", page.get("title").asText());
            assertEquals(2, page.get("linkCount").asInt());
            assertEquals(site.url("/boats"), page.get("links").get(0).asText());
            assertEquals("text/html", page.get("contentType").asText());

            // the crawler fingerprinted the text it stored (PRD FR-6)
            String fingerprint = page.get("contentFingerprint").asText();
            assertTrue(fingerprint.matches("[0-9a-f]{16}"), "16 hex digits expected, was: " + fingerprint);
            assertEquals(SimHash.fingerprint(page.get("cleanText").asText()), fingerprint,
                    "the stored fingerprint must be the SimHash of the stored text");

            // the CSV report
            Reply csv = get("/crawls/" + id + "/export.csv");
            assertEquals(200, csv.status());
            assertTrue(csv.header("Content-Type").startsWith("text/csv"));
            assertTrue(csv.header("Content-Disposition").contains("crawl-" + id + "-pages.csv"));
            String[] lines = csv.body().split("\r\n");
            assertEquals("﻿id,url,http_status,depth,fetched_at,title", lines[0]);
            assertEquals(4, lines.length, "header and three pages");
            assertTrue(csv.body().contains("\"Fishing boats, big & small\""), "a title with a comma is quoted");
            assertTrue(csv.body().contains("'=HYPERLINK"), "a title that looks like a formula is defused");
            assertFalse(csv.body().contains(",=HYPERLINK") || csv.body().contains(",\"=HYPERLINK"));

            // what the crawler learned about the site
            JsonNode domains = get("/domains").json();
            String authority = "127.0.0.1:" + site.url("/").split(":")[2].split("/")[0];
            boolean listed = false;
            for (JsonNode d : domains) {
                if (d.get("domain").asText().equals(authority)) {
                    listed = true;
                    assertEquals("NOT_FOUND", d.get("robotsStatus").asText());
                    assertEquals("CLOSED", d.get("breakerState").asText());
                }
            }
            assertTrue(listed, "the crawled host appears in /domains: " + domains);
        }
    }

    @Test
    void aRunningCrawlCanBeCancelled() throws Exception {
        try (TestSite site = new TestSite()) {
            site.slowPage("/", 800, "/a").page("/a");
            long id = startCrawl(site.url("/"), 2, 10);

            Reply cancel = post("/crawls/" + id + "/cancel", null);
            assertEquals(202, cancel.status());
            assertEquals("CANCELLING", cancel.json().get("result").asText());

            assertEquals("CANCELLED", awaitFinished(id).get("status").asText());
            assertErrorShape(post("/crawls/" + id + "/cancel", null), 409, "/crawls/" + id + "/cancel");
            assertErrorShape(post("/crawls/999999/cancel", null), 404, "/crawls/999999/cancel");
        }
    }

    // ------------------------------------------------------------------ limits of this server

    @Test
    void askingForMorePagesThanTheServerAllowsIsRefused() throws Exception {
        Reply reply = post("/crawls", crawlBody("http://example.test/", 1, 51));
        assertErrorShape(reply, 400, "/crawls");
        assertTrue(reply.json().get("message").asText().contains("at most 50"), reply.body());
    }

    @Test
    void tooManyCrawlsAtOnceAreRefusedWithARetryHint() throws Exception {
        try (TestSite site = new TestSite()) {
            site.slowPage("/", 2_500);
            List<Long> started = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                started.add(startCrawl(site.url("/"), 0, 5));
            }

            Reply fourth = post("/crawls", crawlBody(site.url("/"), 0, 5));

            assertErrorShape(fourth, 429, "/crawls");
            assertEquals("30", fourth.header("Retry-After"));
            for (long id : started) {
                post("/crawls/" + id + "/cancel", null);
                awaitFinished(id);
            }
            long fifth = startCrawl(site.url("/"), 0, 5);          // room again
            post("/crawls/" + fifth + "/cancel", null);
            awaitFinished(fifth);
        }
    }

    // ------------------------------------------------------------------ errors have one shape

    @Test
    void unknownThingsAreReportedAsJsonNotFoundErrors() throws Exception {
        assertErrorShape(get("/crawls/999999"), 404, "/crawls/999999");
        assertErrorShape(get("/crawls/999999/pages"), 404, "/crawls/999999/pages");
        assertErrorShape(get("/crawls/999999/export.csv"), 404, "/crawls/999999/export.csv");
        assertErrorShape(get("/pages/999999"), 404, "/pages/999999");
        assertErrorShape(get("/definitely/not/here"), 404, "/definitely/not/here");
    }

    @Test
    void badInputIsReportedAsA400WithAHelpfulMessage() throws Exception {
        Reply notANumber = get("/crawls/abc");
        assertErrorShape(notANumber, 400, "/crawls/abc");
        assertTrue(notANumber.json().get("message").asText().contains("wrong type"), notANumber.body());

        assertErrorShape(post("/crawls", "{ this is not json"), 400, "/crawls");
        assertErrorShape(post("/crawls", ""), 400, "/crawls");
        assertErrorShape(send("DELETE", "/crawls", null, "X-API-Key", KEY), 405, "/crawls");

        Reply invalid = post("/crawls", "{\"seedUrls\":[],\"maxDepth\":99,\"maxPages\":0}");
        assertErrorShape(invalid, 400, "/crawls");
        JsonNode fields = invalid.json().get("fieldErrors");
        assertNotNull(fields.get("seedUrls"), invalid.body());
        assertNotNull(fields.get("maxDepth"), invalid.body());
        assertNotNull(fields.get("maxPages"), invalid.body());

        Reply notHttp = post("/crawls", crawlBody("file:///etc/passwd", 0, 5));
        assertErrorShape(notHttp, 400, "/crawls");
        assertTrue(notHttp.json().get("message").asText().contains("http"), notHttp.body());
    }

    @Test
    void searchTextIsValidatedAndCannotInjectAnything() throws Exception {
        try (TestSite site = new TestSite().page("/")) {
            long id = startCrawl(site.url("/"), 0, 5);
            awaitFinished(id);
            String base = "/crawls/" + id + "/pages?query=";

            assertErrorShape(get(base + "a".repeat(201)), 400, "/crawls/" + id + "/pages");
            assertErrorShape(get(base + "bad%00text"), 400, "/crawls/" + id + "/pages");

            Reply injection = get(base + "%27%3B%20DROP%20TABLE%20page%3B%20--");
            assertEquals(200, injection.status());
            assertEquals(0, injection.json().get("total").asInt());
            assertEquals(1, get("/crawls/" + id + "/pages").json().get("total").asInt(), "the table is intact");

            assertEquals(200, get("/crawls/" + id + "/pages?limit=-5&offset=-9").status(), "silly paging values are clamped");
            assertEquals(200, get("/crawls?limit=0").status());
        }
    }
}
