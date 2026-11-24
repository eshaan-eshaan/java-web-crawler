package com.eshaan.crawler.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eshaan.crawler.CrawlerParts;
import com.eshaan.crawler.TestProps;
import com.eshaan.crawler.TestSite;
import com.eshaan.crawler.config.CrawlerProperties;
import com.eshaan.crawler.politeness.CircuitBreaker;
import com.eshaan.crawler.service.FetchSkippedException.Reason;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The politeness and resilience rules of fetching one page: retries with backoff, permanent versus
 * transient errors, the circuit breaker, pacing, redirects and robots.txt - against a real
 * (in-process) website that misbehaves on purpose.
 */
class FetchServiceTests {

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

    private FetchService.FetchResult fetch(String path) throws Exception {
        return parts.fetch.fetch(site.url(path), () -> false);
    }

    private CircuitBreaker.State breakerState() {
        return parts.breakers.snapshot(LinkExtractorService.authorityOf(site.url("/"))).state();
    }

    // ---------------------------------------------------------------- retry and backoff

    @Test
    void aFlakyPageIsRetriedUntilItWorks() throws Exception {
        site.flaky("/p", 2, 503, "/next");

        FetchService.FetchResult r = fetch("/p");

        assertEquals(200, r.statusCode());
        assertEquals(3, r.attempts(), "two failures, then success");
        assertEquals(3, site.hits("/p"));
        assertTrue(r.body().contains("Page /p"));
    }

    @Test
    void whenEveryAttemptFailsTheLastErrorPageIsHandedBack() throws Exception {
        site.status("/down", 500);

        FetchService.FetchResult r = fetch("/down");

        assertEquals(500, r.statusCode());
        assertFalse(r.isSuccess());
        assertEquals(3, r.attempts(), "gave up after the maximum number of attempts");
        assertEquals(3, site.hits("/down"));
        assertNull(r.body());
    }

    @Test
    void permanentErrorsAreNeverRetried() throws Exception {
        site.status("/gone", 404).status("/private", 403).status("/teapot", 418);
        for (String path : List.of("/gone", "/private", "/teapot")) {
            FetchService.FetchResult r = fetch(path);
            assertEquals(1, r.attempts(), path + " must not be retried");
            assertEquals(1, site.hits(path), path);
        }
        assertEquals(CircuitBreaker.State.CLOSED, breakerState(), "a healthy host that says 404 is not a failing host");
        assertEquals(0, parts.breakers.snapshot(LinkExtractorService.authorityOf(site.url("/"))).consecutiveFailures());
    }

    @Test
    void theWaitBetweenRetriesGrowsExponentially() throws Exception {
        CrawlerProperties slowBackoff = TestProps.fast().withRetry(new CrawlerProperties.Retry(3, 100, 5_000));
        try (CrawlerParts p = new CrawlerParts(slowBackoff)) {
            site.flaky("/p", 2, 503);

            p.fetch.fetch(site.url("/p"), () -> false);

            List<Long> t = site.arrivalTimes("/p");
            long firstGapMs = (t.get(1) - t.get(0)) / 1_000_000;
            long secondGapMs = (t.get(2) - t.get(1)) / 1_000_000;
            assertTrue(firstGapMs >= 95 && firstGapMs < 400, "first pause is about the base (100 ms), was " + firstGapMs);
            assertTrue(secondGapMs >= 195 && secondGapMs < 600, "second pause doubles (200 ms), was " + secondGapMs);
            assertTrue(secondGapMs > firstGapMs);
        }
    }

    @Test
    void aServersRetryAfterIsHonouredUpToTheCeiling() throws Exception {
        CrawlerProperties patient = TestProps.fast().withRetry(new CrawlerProperties.Retry(3, 10, 3_000));
        try (CrawlerParts p = new CrawlerParts(patient)) {
            site.flaky("/busy", 1, 429, 1, "/x");       // "Retry-After: 1"
            long started = System.nanoTime();

            FetchService.FetchResult r = p.fetch.fetch(site.url("/busy"), () -> false);

            long elapsedMs = (System.nanoTime() - started) / 1_000_000;
            assertEquals(200, r.statusCode());
            assertTrue(elapsedMs >= 950, "waited the 1 s the server asked for, not just the 10 ms backoff (" + elapsedMs + " ms)");
        }

        // ...but a server cannot park us for an hour: the wait is capped (100 ms in the fast settings).
        site.flaky("/very-busy", 1, 503, 3600, "/x");
        long started = System.nanoTime();
        fetch("/very-busy");
        assertTrue((System.nanoTime() - started) / 1_000_000 < 2_000, "Retry-After: 3600 was capped");
    }

    @Test
    void connectionFailuresAreRetriedThenReported() {
        IOException e = assertThrows(IOException.class,
                () -> parts.fetch.fetch("http://127.0.0.1:1/x", () -> false));
        assertTrue(e instanceof java.net.ConnectException || e.getCause() instanceof java.net.ConnectException,
                "the real cause is reported: " + e);
        assertEquals(CircuitBreaker.State.OPEN,
                parts.breakers.snapshot("127.0.0.1:1").state(), "three failed attempts opened the circuit");
    }

    // ---------------------------------------------------------------- circuit breaker

    @Test
    void anOpenCircuitSkipsTheHostInstantlyWithoutSendingAnything() throws Exception {
        site.status("/down", 500).page("/other");
        fetch("/down");                                      // 3 failures: circuit opens
        assertEquals(CircuitBreaker.State.OPEN, breakerState());
        int hitsBefore = site.totalRequests();

        long started = System.nanoTime();
        FetchSkippedException skipped = assertThrows(FetchSkippedException.class, () -> fetch("/other"));

        assertEquals(Reason.CIRCUIT_OPEN, skipped.reason());
        assertEquals(hitsBefore, site.totalRequests(), "not a single request was sent");
        assertTrue((System.nanoTime() - started) / 1_000_000 < 200, "refusal is immediate");
    }

    @Test
    void theCircuitClosesAgainOnceTheHostRecovers() throws Exception {
        site.flaky("/p", 3, 500);                            // fails 3 times, then works
        fetch("/p");                                         // burns the 3 failures: circuit opens
        assertEquals(CircuitBreaker.State.OPEN, breakerState());

        Thread.sleep(350);                                   // cool-down is 300 ms in the fast settings

        FetchService.FetchResult r = fetch("/p");            // the single trial request
        assertEquals(200, r.statusCode());
        assertEquals(CircuitBreaker.State.CLOSED, breakerState());
    }

    @Test
    void aFailedTrialKeepsTheCircuitOpenAndSendsOnlyOneRequest() throws Exception {
        site.status("/down", 500);
        fetch("/down");
        assertEquals(3, site.hits("/down"));

        Thread.sleep(350);
        FetchService.FetchResult r = fetch("/down");         // trial fails

        assertEquals(500, r.statusCode());
        assertEquals(1, r.attempts(), "the failed trial re-opened the circuit, so no retries were sent");
        assertEquals(4, site.hits("/down"), "exactly one extra request reached the server");
        assertEquals(CircuitBreaker.State.OPEN, breakerState());
    }

    // ---------------------------------------------------------------- redirects and robots

    @Test
    void redirectsAreFollowed() throws Exception {
        site.redirect("/old", 301, "/new").page("/new");

        FetchService.FetchResult r = fetch("/old");

        assertEquals(200, r.statusCode());
        assertEquals(site.url("/old"), r.url(), "the requested URL is kept for de-duplication");
        assertEquals(site.url("/new"), r.finalUrl(), "relative links must resolve against where we ended up");
    }

    @Test
    void aRedirectLoopEndsInAnError() {
        site.redirect("/a", 302, "/b").redirect("/b", 302, "/a");
        IOException e = assertThrows(IOException.class, () -> fetch("/a"));
        assertTrue(e.getMessage().contains("too many redirects"));
    }

    @Test
    void robotsTxtIsAppliedToRedirectTargets() {
        site.robots("User-agent: *\nDisallow: /secret").redirect("/innocent", 302, "/secret/page").page("/secret/page");

        FetchSkippedException skipped = assertThrows(FetchSkippedException.class, () -> fetch("/innocent"));

        assertEquals(Reason.ROBOTS, skipped.reason());
        assertEquals(0, site.hits("/secret/page"), "the forbidden target was never requested");
    }

    @Test
    void aNonHtmlAnswerIsReportedWithoutItsBody() throws Exception {
        site.bytes("/doc.pdf", "application/pdf", new byte[200_000]);

        FetchService.FetchResult r = fetch("/doc.pdf");

        assertTrue(r.isSuccess());
        assertTrue(r.bodySkipped());
        assertNull(r.body());
        assertEquals("application/pdf", r.contentType());
    }

    // ---------------------------------------------------------------- pacing

    @Test
    void crawlDelayInRobotsTxtSpacesOutRequestsToTheSameHost() throws Exception {
        site.robots("User-agent: *\nCrawl-delay: 0.3");
        for (String p : List.of("/a", "/b", "/c", "/d")) {
            site.page(p);
        }
        ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
        List<Future<?>> all = new ArrayList<>();
        for (String p : List.of("/a", "/b", "/c", "/d")) {
            all.add(pool.submit(() -> fetch(p)));            // four workers ask at the very same moment
        }
        for (Future<?> f : all) {
            f.get();
        }
        pool.shutdown();

        List<Long> times = site.arrivalTimes("/a", "/b", "/c", "/d");
        assertEquals(4, times.size());
        for (int i = 1; i < times.size(); i++) {
            long gapMs = (times.get(i) - times.get(i - 1)) / 1_000_000;
            assertTrue(gapMs >= 250, "requests " + (i - 1) + " and " + i + " were only " + gapMs + " ms apart");
        }
    }

    @Test
    void robotsTxtIsFetchedOnlyOnceNoMatterHowManyWorkersArriveTogether() throws Exception {
        site.robots("User-agent: *\nDisallow: /nothing");
        ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
        List<Future<?>> all = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            String path = "/p" + i;
            site.page(path);
            all.add(pool.submit(() -> parts.robots.check(site.url(path))));
        }
        for (Future<?> f : all) {
            f.get();
        }
        pool.shutdown();

        assertEquals(1, site.hits("/robots.txt"), "one fetch, nineteen workers waited for its answer");
    }

    @Test
    void cancellingWakesAWorkerThatIsWaitingForItsSlot() throws Exception {
        site.robots("User-agent: *\nCrawl-delay: 10");
        site.page("/first").page("/second");
        AtomicBoolean stopped = new AtomicBoolean();
        fetch("/first");                                     // takes the host's slot; the next one must wait ~10 s

        new Thread(() -> {
            try {
                Thread.sleep(300);
            } catch (InterruptedException ignored) {
                // test is ending
            }
            stopped.set(true);
        }).start();
        long started = System.nanoTime();

        FetchSkippedException skipped = assertThrows(FetchSkippedException.class,
                () -> parts.fetch.fetch(site.url("/second"), stopped::get));

        assertEquals(Reason.STOPPED, skipped.reason());
        assertTrue((System.nanoTime() - started) / 1_000_000 < 1_500, "woke up soon after the cancel, not after 10 s");
        assertEquals(0, site.hits("/second"));
    }

    @Test
    void aSitesCrawlDelayIsCappedSoItCannotStallUsForever() throws Exception {
        CrawlerProperties capped = TestProps.fast().withPoliteness(
                new CrawlerProperties.Politeness(0, 500, true, 24, 60, true, 10, 2_000, 1_048_576));
        try (CrawlerParts p = new CrawlerParts(capped)) {
            site.robots("User-agent: *\nCrawl-delay: 86400").page("/a");
            assertEquals(500, p.robots.effectiveDelayMs(site.url("/a")));
        }
    }
}
