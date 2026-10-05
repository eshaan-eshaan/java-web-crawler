package com.eshaan.crawler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.eshaan.crawler.dto.CrawlRequest;
import com.eshaan.crawler.entity.CrawlJob;
import com.eshaan.crawler.entity.CrawlStatus;
import com.eshaan.crawler.entity.DomainScope;
import com.eshaan.crawler.jdbc.PageJdbcDao;
import com.eshaan.crawler.jdbc.PageRow;
import com.eshaan.crawler.repository.CrawlJobRepository;
import com.eshaan.crawler.service.CrawlOrchestrator;
import com.eshaan.crawler.service.UrlRejectedException;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The single-page pipeline from milestone 1, now driven through the asynchronous engine. */
@CrawlerIntegrationTest
class CrawlPipelineTests {

    private static final Duration WAIT = Duration.ofSeconds(30);

    @Autowired
    CrawlOrchestrator orchestrator;

    @Autowired
    PageJdbcDao pageDao;

    @Autowired
    CrawlJobRepository jobRepository;

    @Test
    void startCrawlReturnsImmediatelyThenCompletes() throws Exception {
        try (TestSite site = new TestSite().slowPage("/", 400)) {
            long before = System.nanoTime();
            CrawlJob started = orchestrator.startCrawl(
                    new CrawlRequest(List.of(site.url("/")), 0, 10, DomainScope.SAME_DOMAIN));
            long returnedAfterMs = (System.nanoTime() - before) / 1_000_000;

            assertNotNull(started.getId());
            assertEquals(CrawlStatus.PENDING, started.getStatus());
            assertFalse(returnedAfterMs >= 400, "POST must not wait for the page to download");

            CrawlJob done = TestSite.awaitTerminal(jobRepository, started.getId(), WAIT);
            assertEquals(CrawlStatus.COMPLETED, done.getStatus());
            assertEquals(0, done.getErrorCount());
            assertEquals(1, pageDao.countPages(started.getId()));
        }
    }

    @Test
    void storesTheStatusDepthAndUrlOfTheSeed() throws Exception {
        try (TestSite site = new TestSite().page("/")) {
            CrawlJob job = orchestrator.startCrawl(
                    new CrawlRequest(List.of(site.url("/")), 0, 10, DomainScope.SAME_DOMAIN));
            TestSite.awaitTerminal(jobRepository, job.getId(), WAIT);

            List<PageRow> pages = pageDao.findPages(job.getId(), 10, 0);
            assertEquals(1, pages.size());
            assertEquals(site.url("/"), pages.get(0).url());
            assertEquals(200, pages.get(0).httpStatus());
            assertEquals(0, pages.get(0).depth());
        }
    }

    @Test
    void unreachableSeedProducesFailedJobWithNoPages() throws Exception {
        // Port 1 is reserved and never listening -> connection refused.
        CrawlJob job = orchestrator.startCrawl(
                new CrawlRequest(List.of("http://127.0.0.1:1/"), 0, 10, DomainScope.SAME_DOMAIN));

        CrawlJob done = TestSite.awaitTerminal(jobRepository, job.getId(), WAIT);

        assertEquals(CrawlStatus.FAILED, done.getStatus());
        assertEquals(1, done.getErrorCount());
        assertEquals(0, pageDao.countPages(job.getId()));
    }

    @Test
    void seedsThatAreNotHttpUrlsAreRejectedUpFront() {
        assertThrows(UrlRejectedException.class, () -> orchestrator.startCrawl(
                new CrawlRequest(List.of("file:///etc/passwd"), 0, 10, DomainScope.SAME_DOMAIN)));
        assertThrows(UrlRejectedException.class, () -> orchestrator.startCrawl(
                new CrawlRequest(List.of("not a url"), 0, 10, DomainScope.SAME_DOMAIN)));
    }
}
