package com.eshaan.crawler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eshaan.crawler.dto.CrawlRequest;
import com.eshaan.crawler.entity.CrawlJob;
import com.eshaan.crawler.entity.CrawlStatus;
import com.eshaan.crawler.entity.DomainScope;
import com.eshaan.crawler.entity.DomainState;
import com.eshaan.crawler.jdbc.PageJdbcDao;
import com.eshaan.crawler.jdbc.PageRow;
import com.eshaan.crawler.politeness.CircuitBreaker;
import com.eshaan.crawler.repository.CrawlJobRepository;
import com.eshaan.crawler.service.CircuitBreakerService;
import com.eshaan.crawler.service.CrawlOrchestrator;
import com.eshaan.crawler.service.DomainStateService;
import com.eshaan.crawler.service.JobRecovery;
import com.eshaan.crawler.service.LinkExtractorService;
import com.eshaan.crawler.service.RateLimiterService;
import com.eshaan.crawler.service.RobotsService;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Milestone 3 acceptance tests: whole crawls (real engine, real PostgreSQL) against a website that
 * has robots.txt rules, sitemaps, flaky pages, dead pages and awkward files.
 */
@CrawlerIntegrationTest
class PolitenessCrawlTests {

    private static final Duration WAIT = Duration.ofSeconds(60);

    @Autowired CrawlOrchestrator orchestrator;
    @Autowired PageJdbcDao pageDao;
    @Autowired CrawlJobRepository jobRepository;
    @Autowired RobotsService robots;
    @Autowired CircuitBreakerService breakers;
    @Autowired RateLimiterService limiter;
    @Autowired DomainStateService domainStates;
    @Autowired JobRecovery recovery;
    @Autowired DataSource dataSource;
    @Autowired com.eshaan.crawler.repository.DomainStateRepository domainStateRepository;

    /** Ports can be reused between tests, so nothing learned about a host may outlive its test. */
    @BeforeEach
    @AfterEach
    void forgetEverythingAboutEveryHost() {
        robots.clearCache();
        breakers.reset();
        limiter.reset();
        domainStates.deleteAll();
    }

    private CrawlJob crawl(TestSite site, int maxDepth, int maxPages) throws InterruptedException {
        CrawlJob job = orchestrator.startCrawl(
                new CrawlRequest(List.of(site.url("/")), maxDepth, maxPages, DomainScope.SAME_DOMAIN));
        return TestSite.awaitTerminal(jobRepository, job.getId(), WAIT);
    }

    private Set<String> storedPaths(CrawlJob job, TestSite site) {
        String prefix = site.url("");
        Set<String> paths = new HashSet<>();
        for (PageRow row : pageDao.findPages(job.getId(), 1_000, 0)) {
            paths.add(row.url().substring(prefix.length()));
        }
        return paths;
    }

    /** One raw row of the page table: {content_type, clean_text, http_status}. */
    private String[] pageRow(CrawlJob job, String url) throws SQLException {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT content_type, clean_text, http_status FROM page WHERE crawl_job_id = ? AND url = ?")) {
            ps.setLong(1, job.getId());
            ps.setString(2, url);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "no stored page for " + url);
                return new String[]{rs.getString(1), rs.getString(2), String.valueOf(rs.getInt(3))};
            }
        }
    }

    // ------------------------------------------------------------------ robots.txt

    @Test
    void forbiddenPagesAreNeverRequestedAndDoNotUseUpThePageBudget() throws Exception {
        try (TestSite site = new TestSite()) {
            site.robots("User-agent: *\nDisallow: /private");
            // the forbidden links come FIRST, so they would take the budget if they were allowed to
            site.page("/", "/private/x", "/private/y", "/a", "/b");
            site.page("/a").page("/b").page("/private/x").page("/private/y");

            CrawlJob job = crawl(site, 2, 3);

            assertEquals(CrawlStatus.COMPLETED, job.getStatus());
            assertEquals(Set.of("/", "/a", "/b"), storedPaths(job, site), "the budget of 3 went to allowed pages");
            assertEquals(0, site.hits("/private/x"));
            assertEquals(0, site.hits("/private/y"));
            assertEquals(2, job.getRobotsSkipped());
            assertEquals(0, job.getErrorCount());
        }
    }

    @Test
    void aSeedThatRobotsForbidsEndsAsCompletedWithNothingStoredAndSaysWhy() throws Exception {
        try (TestSite site = new TestSite()) {
            site.robots("User-agent: *\nDisallow: /");
            site.page("/");

            CrawlJob job = crawl(site, 1, 10);

            assertEquals(CrawlStatus.COMPLETED, job.getStatus(), "the owner said no: that is an outcome, not a failure");
            assertEquals(0, pageDao.countPages(job.getId()));
            assertEquals(1, job.getRobotsSkipped());
            assertEquals(0, site.hits("/"));
        }
    }

    @Test
    void anUnreadableRobotsTxtMeansNothingIsCrawledAndTheJobFails() throws Exception {
        try (TestSite site = new TestSite()) {
            site.status("/robots.txt", 500);
            site.page("/");

            CrawlJob job = crawl(site, 1, 10);

            assertEquals(CrawlStatus.FAILED, job.getStatus(), "we could not find out whether crawling is allowed");
            assertEquals(0, pageDao.countPages(job.getId()));
            assertEquals(1, job.getErrorCount());
            assertEquals(0, site.hits("/"), "nothing was fetched without knowing the rules");
        }
    }

    @Test
    void theCrawlerIntroducesItselfWithAnIdentifiableUserAgent() throws Exception {
        try (TestSite site = new TestSite()) {
            site.page("/");
            crawl(site, 0, 5);
            assertTrue(site.userAgents().stream().allMatch(ua -> ua.startsWith("EshaanCrawler/")),
                    "agents seen: " + site.userAgents());
            assertFalse(site.userAgents().isEmpty());
        }
    }

    // ------------------------------------------------------------------ pacing

    @Test
    void crawlDelayInRobotsTxtSpacesOutARealCrawlAndIsRemembered() throws Exception {
        try (TestSite site = new TestSite()) {
            site.robots("User-agent: *\nCrawl-delay: 0.3");
            site.page("/", "/a", "/b", "/c");
            site.page("/a").page("/b").page("/c");

            long started = System.nanoTime();
            CrawlJob job = crawl(site, 1, 10);
            long elapsedMs = (System.nanoTime() - started) / 1_000_000;

            assertEquals(4, pageDao.countPages(job.getId()));
            List<Long> times = new ArrayList<>(site.arrivalTimes("/", "/a", "/b", "/c"));
            Collections.sort(times);
            for (int i = 1; i < times.size(); i++) {
                long gapMs = (times.get(i) - times.get(i - 1)) / 1_000_000;
                assertTrue(gapMs >= 250, "page requests " + (i - 1) + " and " + i + " were only " + gapMs + " ms apart");
            }
            assertTrue(elapsedMs >= 850, "4 pages at 0.3 s apart cannot take less than ~0.9 s (took " + elapsedMs + " ms)");
            assertEquals(1, site.hits("/robots.txt"), "the rules were fetched once for the whole crawl");

            DomainState saved = domainStates.find(LinkExtractorService.authorityOf(site.url("/"))).orElseThrow();
            assertEquals("OK", saved.getRobotsStatus());
            assertEquals(0.3, saved.getCrawlDelaySeconds());
            assertTrue(saved.getCachedRobotsRules().contains("Crawl-delay"));
            assertNotNull(saved.getRobotsFetchedAt());
            assertNotNull(saved.getLastFetchedAt(), "the host's last-fetched time was recorded");
        }
    }

    @Test
    void cancellingAJobThatIsWaitingForItsPoliteSlotStopsItPromptly() throws Exception {
        try (TestSite site = new TestSite()) {
            site.robots("User-agent: *\nCrawl-delay: 5");
            site.page("/", "/a", "/b", "/c", "/d", "/e");
            for (String p : List.of("/a", "/b", "/c", "/d", "/e")) {
                site.page(p);
            }
            CrawlJob job = orchestrator.startCrawl(
                    new CrawlRequest(List.of(site.url("/")), 1, 100, DomainScope.SAME_DOMAIN));
            Thread.sleep(600);          // the seed is done; the five links are now queuing for slots 5 s apart
            long cancelledAt = System.nanoTime();
            orchestrator.cancel(job.getId());

            CrawlJob done = TestSite.awaitTerminal(jobRepository, job.getId(), Duration.ofSeconds(10));

            assertEquals(CrawlStatus.CANCELLED, done.getStatus());
            assertTrue((System.nanoTime() - cancelledAt) / 1_000_000 < 3_000, "did not sit out the 25 seconds of waiting");
            assertEquals(1, pageDao.countPages(job.getId()), "only the seed was fetched");
        }
    }

    // ------------------------------------------------------------------ retries and the breaker

    @Test
    void transientFailuresAreRetriedAndTheEventualPageIsStoredAsASuccess() throws Exception {
        try (TestSite site = new TestSite()) {
            site.page("/", "/flaky", "/solid");
            site.flaky("/flaky", 2, 503, "/after-flaky");
            site.page("/solid").page("/after-flaky");

            CrawlJob job = crawl(site, 3, 100);

            assertEquals(CrawlStatus.COMPLETED, job.getStatus());
            assertEquals(Set.of("/", "/flaky", "/solid", "/after-flaky"), storedPaths(job, site));
            assertEquals("200", pageRow(job, site.url("/flaky"))[2], "stored with the final, successful status");
            assertEquals(3, site.hits("/flaky"), "two failures and the success");
            assertEquals(2, job.getRetryCount());
            assertEquals(0, job.getErrorCount(), "a page that needed retries but worked is not an error");
        }
    }

    @Test
    void aDeadHostIsNotHammeredAndItsBreakerStateIsSaved() throws Exception {
        try (TestSite site = new TestSite()) {
            List<String> dead = new ArrayList<>();
            for (int i = 1; i <= 10; i++) {
                dead.add("/dead" + i);
                site.status("/dead" + i, 500);
            }
            site.page("/", dead.toArray(String[]::new));

            CrawlJob job = crawl(site, 1, 100);

            int deadRequests = dead.stream().mapToInt(site::hits).sum();
            assertEquals(CrawlStatus.COMPLETED, job.getStatus(), "the seed itself was fine");
            assertTrue(deadRequests < 20,
                    "without a breaker, 10 pages x 3 attempts = 30 requests; with it only " + deadRequests);
            assertEquals(10, job.getErrorCount() + job.getCircuitSkipped(),
                    "every dead page is accounted for, either as an error or as skipped by the breaker");

            DomainState saved = domainStates.find(LinkExtractorService.authorityOf(site.url("/"))).orElseThrow();
            assertNotEquals(CircuitBreaker.State.CLOSED, saved.getBreakerState(), "the trip was saved");
            assertNotNull(saved.getBreakerOpenedAt());
        }
    }

    // ------------------------------------------------------------------ awkward files

    @Test
    void nonHtmlFilesAreRecordedButNotDownloadedOrParsed() throws Exception {
        try (TestSite site = new TestSite()) {
            site.page("/", "/report.pdf");
            site.bytes("/report.pdf", "application/pdf", new byte[300_000]);

            CrawlJob job = crawl(site, 1, 10);

            assertEquals(CrawlStatus.COMPLETED, job.getStatus());
            assertEquals(0, job.getErrorCount(), "a PDF is not an error");
            String[] pdf = pageRow(job, site.url("/report.pdf"));
            assertEquals("application/pdf", pdf[0]);
            assertNull(pdf[1], "no text was extracted from it");
            assertEquals("200", pdf[2]);
            assertEquals("text/html", pageRow(job, site.url("/"))[0]);
        }
    }

    @Test
    void oversizedPagesAreCutOffAtTheSizeCap() throws Exception {
        try (TestSite site = new TestSite()) {
            site.page("/", "/huge");
            site.bigPage("/huge", 3_000_000);

            CrawlJob job = crawl(site, 1, 10);

            assertEquals(CrawlStatus.COMPLETED, job.getStatus());
            assertEquals(0, job.getErrorCount());
            String text = pageRow(job, site.url("/huge"))[1];
            assertNotNull(text);
            assertTrue(!text.isEmpty() && text.length() < 2_097_152, "text length " + text.length() + " is within the 2 MiB cap");
        }
    }

    // ------------------------------------------------------------------ sitemaps

    @Test
    void sitemapPagesAreCrawledFreshestFirstWhenTheBudgetIsTight() throws Exception {
        try (TestSite site = new TestSite()) {
            site.robots("User-agent: *\nDisallow:\nSitemap: " + site.url("/sitemap.xml"));
            site.sitemap("/sitemap.xml",
                    site.url("/s1"), "2026-01-01", site.url("/s2"), "2026-02-01", site.url("/s3"), "2026-03-01",
                    site.url("/s4"), "2026-04-01", site.url("/s5"), "2026-05-01");
            site.page("/");                      // no link leads anywhere: the sitemap is the only way in
            for (int i = 1; i <= 5; i++) {
                site.page("/s" + i);
            }

            CrawlJob job = crawl(site, 1, 3);    // the seed plus the two freshest

            assertEquals(Set.of("/", "/s5", "/s4"), storedPaths(job, site));
            assertEquals(5, job.getSitemapUrls());
            assertEquals(0, site.hits("/s1") + site.hits("/s2") + site.hits("/s3"));
        }
    }

    @Test
    void pagesFoundThroughASitemapAreNotFetchedAgainWhenALinkAlsoPointsAtThem() throws Exception {
        try (TestSite site = new TestSite()) {
            site.robots("User-agent: *\nDisallow:\nSitemap: " + site.url("/sitemap.xml"));
            site.sitemap("/sitemap.xml", site.url("/a"), "2026-01-01", site.url("/hidden"), "2026-02-01",
                    "http://other.invalid/elsewhere", "2026-03-01");
            site.page("/", "/a");
            site.page("/a").page("/hidden");

            CrawlJob job = crawl(site, 2, 100);

            assertEquals(Set.of("/", "/a", "/hidden"), storedPaths(job, site), "/hidden has no link, only a sitemap entry");
            assertEquals(1, site.hits("/a"), "listed twice, fetched once");
            assertEquals(2, job.getSitemapUrls(), "the other site's entry is out of scope and was ignored");
        }
    }

    @Test
    void aDepthZeroCrawlNeverReadsSitemaps() throws Exception {
        try (TestSite site = new TestSite()) {
            site.robots("User-agent: *\nDisallow:\nSitemap: " + site.url("/sitemap.xml"));
            site.sitemap("/sitemap.xml", site.url("/a"), "2026-01-01");
            site.page("/").page("/a");

            CrawlJob job = crawl(site, 0, 100);

            assertEquals(Set.of("/"), storedPaths(job, site));
            assertEquals(0, site.hits("/sitemap.xml"));
        }
    }

    // ------------------------------------------------------------------ restart recovery

    @Test
    void aCircuitSavedAsOpenIsClosedAgainOnTheNextStartBecauseMemoryStartsFresh() {
        DomainState failing = new DomainState("dead.test");
        failing.setBreakerState(CircuitBreaker.State.OPEN);
        failing.setConsecutiveFailures(5);
        failing.setBreakerOpenedAt(java.time.Instant.now());
        domainStateRepository.save(failing);
        domainStateRepository.save(new DomainState("healthy.test"));

        int changed = recovery.resetStaleBreakers();

        assertEquals(1, changed, "only the host that was not closed is touched");
        DomainState after = domainStateRepository.findById("dead.test").orElseThrow();
        assertEquals(CircuitBreaker.State.CLOSED, after.getBreakerState());
        assertEquals(0, after.getConsecutiveFailures());
        assertNull(after.getBreakerOpenedAt());
        assertEquals(0, recovery.resetStaleBreakers(), "nothing left to reset the second time");
    }

    @Test
    void jobsLeftRunningByACrashAreMarkedFailedOnTheNextStart() {
        CrawlJob running = jobRepository.save(new CrawlJob(List.of("http://a.test/"), 1, 1, DomainScope.SAME_DOMAIN));
        running.setStatus(CrawlStatus.RUNNING);
        running = jobRepository.save(running);
        CrawlJob pending = jobRepository.save(new CrawlJob(List.of("http://b.test/"), 1, 1, DomainScope.SAME_DOMAIN));
        CrawlJob finished = jobRepository.save(new CrawlJob(List.of("http://c.test/"), 1, 1, DomainScope.SAME_DOMAIN));
        finished.setStatus(CrawlStatus.COMPLETED);
        finished = jobRepository.save(finished);

        int changed = recovery.recoverOrphanedJobs();

        assertTrue(changed >= 2);
        assertEquals(CrawlStatus.FAILED, jobRepository.findById(running.getId()).orElseThrow().getStatus());
        assertEquals(CrawlStatus.FAILED, jobRepository.findById(pending.getId()).orElseThrow().getStatus());
        assertEquals(CrawlStatus.COMPLETED, jobRepository.findById(finished.getId()).orElseThrow().getStatus(),
                "a finished job is left alone");
    }
}
