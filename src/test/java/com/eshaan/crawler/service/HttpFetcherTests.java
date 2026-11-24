package com.eshaan.crawler.service;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eshaan.crawler.CrawlerParts;
import com.eshaan.crawler.TestProps;
import com.eshaan.crawler.TestSite;
import com.eshaan.crawler.config.CrawlerProperties;
import java.io.IOException;
import java.net.http.HttpTimeoutException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** One HTTP exchange and the safety rules around it: size cap, content-type guard, time limit, SSRF guard. */
class HttpFetcherTests {

    private TestSite site;
    private CrawlerParts parts;

    @BeforeEach
    void setUp() throws IOException {
        site = new TestSite();
        parts = new CrawlerParts(TestProps.fast());
    }

    @AfterEach
    void tearDown() {
        parts.close();
        site.close();
    }

    @Test
    void aBodyLargerThanTheCapIsCutOff() throws Exception {
        site.bigPage("/big", 100_000);
        HttpFetcher.Response r = parts.http.fetchOnce(site.url("/big"), true, 10_000);
        assertEquals(200, r.status());
        assertEquals(10_000, r.body().length);
        assertTrue(r.truncated());
    }

    @Test
    void aSmallBodyIsReturnedWhole() throws Exception {
        site.page("/small", "/x");
        HttpFetcher.Response r = parts.http.fetchOnce(site.url("/small"), true, 10_000);
        assertFalse(r.truncated());
        assertTrue(r.text().contains("Some readable text for /small"));
        assertEquals("text/html", r.contentType());
        assertEquals(StandardCharsets.UTF_8, r.charset());
    }

    @Test
    void aNonHtmlBodyIsNeverDownloadedForPages() throws Exception {
        site.bytes("/doc.pdf", "application/pdf", new byte[500_000]);
        HttpFetcher.Response r = parts.http.fetchOnce(site.url("/doc.pdf"), true, 1_000_000);
        assertEquals(200, r.status());
        assertEquals("application/pdf", r.contentType());
        assertTrue(r.bodySkipped());
        assertEquals(0, r.body().length, "the PDF bytes were not read");
    }

    @Test
    void machineFilesAreDownloadedWhateverTheirContentType() throws Exception {
        site.bytes("/data.bin", "application/octet-stream", new byte[]{1, 2, 3});
        HttpFetcher.Response r = parts.http.fetchOnce(site.url("/data.bin"), false, 1_000);
        assertFalse(r.bodySkipped());
        assertArrayEquals(new byte[]{1, 2, 3}, r.body());
    }

    @Test
    void errorAnswersAreNotDownloaded() throws Exception {
        site.status("/boom", 500);
        HttpFetcher.Response r = parts.http.fetchOnce(site.url("/boom"), true, 10_000);
        assertEquals(500, r.status());
        assertFalse(r.isSuccess());
        assertEquals(0, r.body().length);
    }

    @Test
    void redirectsAreReportedNotFollowedByASingleExchange() throws Exception {
        site.redirect("/old", 301, "/new").page("/new");
        HttpFetcher.Response r = parts.http.fetchOnce(site.url("/old"), true, 10_000);
        assertTrue(r.isRedirect());
        assertEquals("/new", r.location());
        assertEquals(0, site.hits("/new"));
    }

    @Test
    void followingRedirectsStopsAtTheFinalAnswerAndRefusesLoops() throws Exception {
        site.redirect("/a", 302, "/b").redirect("/b", 307, "/c").page("/c");
        HttpFetcher.Response r = parts.http.fetchFollowingRedirects(site.url("/a"), 10_000);
        assertEquals(200, r.status());
        assertEquals(site.url("/c"), r.url());

        site.redirect("/x", 302, "/y").redirect("/y", 302, "/x");
        assertThrows(IOException.class, () -> parts.http.fetchFollowingRedirects(site.url("/x"), 10_000));
    }

    @Test
    void aRedirectToANonHttpUrlIsRefused() {
        assertThrows(UrlRejectedException.class, () -> HttpFetcher.resolve("http://a.test/x", "ftp://evil.test/f"));
        assertThrows(UrlRejectedException.class, () -> HttpFetcher.resolve("http://a.test/x", "file:///etc/passwd"));
        assertEquals("http://a.test/other", HttpFetcher.resolve("http://a.test/dir/x", "/other#frag"));
        assertEquals("http://a.test/dir/rel", HttpFetcher.resolve("http://a.test/dir/x", "rel"));
    }

    @Test
    void aSlowDripServerIsCutOffByTheTotalTimeLimit() throws Exception {
        CrawlerProperties impatient = TestProps.fast().withFetch(
                new CrawlerProperties.Fetch(2_000, 2_000, 600, TestProps.AGENT, 5, 2_097_152));
        try (CrawlerParts impatientParts = new CrawlerParts(impatient)) {
            site.dripPage("/drip", 80, 100);            // 80 bytes, one every 100 ms = 8 seconds
            long started = System.nanoTime();

            assertThrows(HttpTimeoutException.class,
                    () -> impatientParts.http.fetchOnce(site.url("/drip"), true, 10_000));

            long elapsedMs = (System.nanoTime() - started) / 1_000_000;
            assertTrue(elapsedMs < 3_000, "gave up after the 600 ms limit, not after the full 8 s (" + elapsedMs + " ms)");
        }
    }

    @Test
    void privateAddressesAreRefusedWhenTheGuardIsOn() throws Exception {
        site.page("/");
        try (CrawlerParts guarded = new CrawlerParts(TestProps.fast(), new UrlGuard(false))) {
            assertThrows(UrlRejectedException.class, () -> guarded.http.fetchOnce(site.url("/"), true, 1_000));
            assertEquals(0, site.totalRequests(), "no request was sent");
        }
    }

    @Test
    void aPermitIsReleasedAfterSuccessAndAfterFailure() throws Exception {
        site.page("/ok");
        int permits = parts.httpPermits.availablePermits();

        parts.http.fetchOnce(site.url("/ok"), true, 10_000);
        assertEquals(permits, parts.httpPermits.availablePermits(), "released after a good answer");

        assertThrows(IOException.class, () -> parts.http.fetchOnce("http://127.0.0.1:1/", true, 10_000));
        assertEquals(permits, parts.httpPermits.availablePermits(), "released after a connection failure");
    }

    @Test
    void neverMoreRequestsInFlightThanThePermitsAllow() throws Exception {
        CrawlerProperties capped = TestProps.fast().withEngine(new CrawlerProperties.Engine(2, 200, 60, 500, true, 300_000, 5_000, 10));
        try (CrawlerParts cappedParts = new CrawlerParts(capped)) {
            site.latency(150);
            site.page("/p");
            ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
            List<Future<?>> all = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                all.add(pool.submit(() -> cappedParts.http.fetchOnce(site.url("/p"), true, 10_000)));
            }
            for (Future<?> f : all) {
                f.get();
            }
            pool.shutdown();
            assertEquals(2, site.peakConcurrency(), "8 requests wanted to go at once, but only 2 permits exist");
        }
    }

    @Test
    void theCrawlerIntroducesItself() throws Exception {
        site.page("/hello");
        parts.http.fetchOnce(site.url("/hello"), true, 1_000);
        assertEquals(java.util.Set.of(TestProps.AGENT), site.userAgents());
    }

    // ---- small pure helpers -------------------------------------------------

    @Test
    void retryAfterIsReadAsSecondsOrAsADate() {
        Instant now = Instant.parse("2026-06-01T12:00:00Z");
        assertEquals(Duration.ofSeconds(120), HttpFetcher.parseRetryAfter("120", now));
        assertEquals(Duration.ofSeconds(30), HttpFetcher.parseRetryAfter("Mon, 01 Jun 2026 12:00:30 GMT", now));
        assertEquals(Duration.ZERO, HttpFetcher.parseRetryAfter("Mon, 01 Jun 2026 11:00:00 GMT", now), "a past date means now");
        assertEquals(Duration.ZERO, HttpFetcher.parseRetryAfter("-5", now));
        assertNull(HttpFetcher.parseRetryAfter("soon", now));
        assertNull(HttpFetcher.parseRetryAfter(null, now));
    }

    @Test
    void textUsesTheDeclaredCharsetThenTheMetaTagThenUtf8() {
        byte[] latin1 = "café".getBytes(StandardCharsets.ISO_8859_1);
        assertEquals("café", HttpFetcher.decode(latin1, Charset.forName("ISO-8859-1")), "declared charset wins");

        byte[] withMeta = "<html><head><meta charset=\"windows-1252\"></head>café</html>"
                .getBytes(Charset.forName("windows-1252"));
        assertTrue(HttpFetcher.decode(withMeta, null).endsWith("café</html>"), "falls back to <meta charset>");

        assertEquals("café", HttpFetcher.decode("café".getBytes(StandardCharsets.UTF_8), null), "UTF-8 by default");
        assertEquals("hi", HttpFetcher.decode("﻿hi".getBytes(StandardCharsets.UTF_8), null), "a byte-order mark is dropped");
        assertEquals("", HttpFetcher.decode(new byte[0], null));
    }

    @Test
    void contentTypeHeadersAreSplitIntoMediaTypeAndCharset() {
        assertEquals("text/html", HttpFetcher.mediaType("Text/HTML; charset=UTF-8"));
        assertNull(HttpFetcher.mediaType(null));
        assertEquals(StandardCharsets.UTF_8, HttpFetcher.charsetOf("text/html; charset=\"utf-8\""));
        assertNull(HttpFetcher.charsetOf("text/html"));
        assertNull(HttpFetcher.charsetOf("text/html; charset=no-such-charset"));
        assertTrue(HttpFetcher.isHtml("application/xhtml+xml"));
        assertFalse(HttpFetcher.isHtml("application/json"));
    }
}
