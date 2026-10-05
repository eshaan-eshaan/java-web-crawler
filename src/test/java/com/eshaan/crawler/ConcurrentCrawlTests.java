package com.eshaan.crawler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eshaan.crawler.dto.CrawlRequest;
import com.eshaan.crawler.entity.CrawlJob;
import com.eshaan.crawler.entity.CrawlStatus;
import com.eshaan.crawler.entity.DomainScope;
import com.eshaan.crawler.jdbc.PageJdbcDao;
import com.eshaan.crawler.jdbc.PageRow;
import com.eshaan.crawler.repository.CrawlJobRepository;
import com.eshaan.crawler.service.CrawlOrchestrator;
import com.eshaan.crawler.service.CrawlOrchestrator.CancelOutcome;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Milestone 2 acceptance tests: the concurrent engine against an in-process website. */
@CrawlerIntegrationTest
class ConcurrentCrawlTests {

    private static final Duration WAIT = Duration.ofSeconds(60);

    @Autowired
    CrawlOrchestrator orchestrator;

    @Autowired
    PageJdbcDao pageDao;

    @Autowired
    CrawlJobRepository jobRepository;

    /**
     * "/" plus /p1../p19 (20 pages) with cross-links and back-links (cycles), one dead link
     * (/missing -> 404) and one link to another site. Every request takes 40 ms so that
     * overlapping requests are easy to see.
     */
    private static TestSite twentyPageSite() throws IOException {
        TestSite site = new TestSite().latency(40);
        site.page("/", "/p1", "/p2", "/p3", "/missing", "http://other.invalid/elsewhere");
        for (int i = 1; i <= 19; i++) {
            List<String> links = new ArrayList<>();
            if (i < 19) {
                links.add("/p" + (i + 1));
            }
            if (i + 2 <= 19) {
                links.add("/p" + (i + 2));
            }
            links.add("/");
            site.page("/p" + i, links.toArray(String[]::new));
        }
        return site;
    }

    private CrawlJob crawl(TestSite site, int maxDepth, int maxPages) throws InterruptedException {
        CrawlJob job = orchestrator.startCrawl(
                new CrawlRequest(List.of(site.url("/")), maxDepth, maxPages, DomainScope.SAME_DOMAIN));
        return TestSite.awaitTerminal(jobRepository, job.getId(), WAIT);
    }

    @Test
    void crawlsAWholeSiteConcurrentlyAndStoresEveryPageExactlyOnce() throws Exception {
        try (TestSite site = twentyPageSite()) {
            CrawlJob job = crawl(site, 10, 1000);

            assertEquals(CrawlStatus.COMPLETED, job.getStatus());
            assertEquals(1, job.getErrorCount(), "only /missing (404) is an error");

            List<PageRow> pages = pageDao.findPages(job.getId(), 100, 0);
            Set<String> urls = new HashSet<>();
            pages.forEach(p -> urls.add(p.url()));

            Set<String> expected = new HashSet<>();
            expected.add(site.url("/"));
            expected.add(site.url("/missing"));
            for (int i = 1; i <= 19; i++) {
                expected.add(site.url("/p" + i));
            }
            assertEquals(21, pages.size());
            assertEquals(expected, urls, "every page found, none stored twice");

            // The HTTP server saw each page requested exactly once: dedup happened before fetching.
            assertEquals(21, site.totalRequests());
            for (int i = 1; i <= 19; i++) {
                assertEquals(1, site.hits("/p" + i), "/p" + i);
            }
            assertEquals(0, site.hits("/elsewhere"), "the other site was never contacted");

            assertTrue(site.peakConcurrency() >= 2,
                    "pages should be fetched in parallel, peak was " + site.peakConcurrency());

            // Links were persisted: the root page found 5 of them.
            long rootId = pageDao.findPages(job.getId(), 1, 0).get(0).id();
            assertEquals(5, pageDao.findLinkTargets(rootId).size());
            assertTrue(pageDao.countLinks(job.getId()) > 20);
        }
    }

    @Test
    void jobWaitsForASlowPageThatIsStillInFlight() throws Exception {
        // After /fast1 and /fast2 finish the queue is EMPTY - but /slow is still downloading and
        // is about to reveal /after-slow. The job must not finish until that page is fetched too.
        try (TestSite site = new TestSite()) {
            site.page("/", "/slow", "/fast1", "/fast2");
            site.slowPage("/slow", 1500, "/after-slow");
            site.page("/fast1");
            site.page("/fast2");
            site.page("/after-slow");

            long started = System.nanoTime();
            CrawlJob job = crawl(site, 5, 100);
            long elapsedMs = (System.nanoTime() - started) / 1_000_000;

            assertEquals(CrawlStatus.COMPLETED, job.getStatus());
            assertEquals(5, pageDao.countPages(job.getId()));
            assertEquals(1, site.hits("/after-slow"), "the page found by the slow page was crawled");
            assertTrue(elapsedMs >= 1400, "finished too early (" + elapsedMs + " ms) - did not wait for /slow");
        }
    }

    @Test
    void stopsExactlyAtMaxPages() throws Exception {
        try (TestSite site = twentyPageSite()) {
            CrawlJob job = crawl(site, 10, 5);

            assertEquals(CrawlStatus.COMPLETED, job.getStatus());
            assertEquals(5, pageDao.countPages(job.getId()));
            assertEquals(5, site.totalRequests(), "no request beyond the limit");
        }
    }

    @Test
    void linksToOtherSitesAreStoredButNotFollowed() throws Exception {
        try (TestSite site = new TestSite()) {
            site.page("/", "/a", "http://other.invalid/x");
            site.page("/a");

            CrawlJob job = crawl(site, 5, 100);

            assertEquals(CrawlStatus.COMPLETED, job.getStatus());
            assertEquals(0, job.getErrorCount());
            assertEquals(2, pageDao.countPages(job.getId()), "root and /a only");
            assertEquals(2, site.totalRequests());

            long rootId = pageDao.findPages(job.getId(), 1, 0).get(0).id();
            assertTrue(pageDao.findLinkTargets(rootId).contains("http://other.invalid/x"),
                    "the external link is recorded as an edge");
        }
    }

    @Test
    void maxDepthLimitsHowFarTheCrawlGoes() throws Exception {
        try (TestSite site = new TestSite()) {
            site.page("/", "/d1");
            site.page("/d1", "/d2");
            site.page("/d2", "/d3");
            site.page("/d3");

            CrawlJob job = crawl(site, 2, 100);

            List<PageRow> pages = pageDao.findPages(job.getId(), 10, 0);
            assertEquals(3, pages.size());
            assertEquals(List.of(0, 1, 2), pages.stream().map(PageRow::depth).sorted().toList());
            assertEquals(0, site.hits("/d3"), "depth 3 is beyond maxDepth=2");
        }
    }

    /**
     * Regression test for a bug found in live testing: with one free-running queue, a page's depth
     * was the length of whichever path happened to discover it first, so identical crawls stored
     * 22, 23 or 24 pages. Levels make depth the true shortest path. Random per-request delays make
     * pages finish in a different order every time, which is what used to break it.
     */
    @Test
    void depthIsTheShortestPathNoMatterWhichPagesFinishFirst() throws Exception {
        Map<String, List<String>> graph = new HashMap<>();
        graph.put("/", List.of("/p1", "/p2", "/p3", "/p4", "/p5"));
        for (int i = 1; i <= 30; i++) {
            List<String> links = new ArrayList<>();
            if (i + 1 <= 30) {
                links.add("/p" + (i + 1));
            }
            if (i + 2 <= 30) {
                links.add("/p" + (i + 2));
            }
            links.add("/");
            graph.put("/p" + i, links);
        }
        Map<String, Integer> expected = shortestDepths(graph, "/", 10);
        assertEquals(24, expected.size(), "sanity: '/' plus p1..p23 are within 10 clicks");

        try (TestSite site = new TestSite().jitter(30)) {
            graph.forEach((path, links) -> site.page(path, links.toArray(String[]::new)));
            String prefix = site.url("");

            for (int run = 1; run <= 3; run++) {
                CrawlJob job = crawl(site, 10, 1000);

                Map<String, Integer> actual = new HashMap<>();
                for (PageRow page : pageDao.findPages(job.getId(), 100, 0)) {
                    actual.put(page.url().substring(prefix.length()), page.depth());
                }
                assertEquals(expected, actual, "run " + run + ": same pages at the same depths every time");
            }
        }
    }

    /** Breadth-first search: shortest click distance from {@code start}, up to {@code maxDepth}. */
    private static Map<String, Integer> shortestDepths(Map<String, List<String>> graph, String start, int maxDepth) {
        Map<String, Integer> depth = new HashMap<>();
        Deque<String> queue = new ArrayDeque<>();
        depth.put(start, 0);
        queue.add(start);
        while (!queue.isEmpty()) {
            String page = queue.poll();
            if (depth.get(page) >= maxDepth) {
                continue;
            }
            for (String next : graph.getOrDefault(page, List.of())) {
                if (depth.putIfAbsent(next, depth.get(page) + 1) == null) {
                    queue.add(next);
                }
            }
        }
        return depth;
    }

    @Test
    void cancelStopsARunningJob() throws Exception {
        try (TestSite site = new TestSite()) {
            site.slowPage("/", 700, "/a", "/b");
            site.page("/a");
            site.page("/b");

            CrawlJob job = orchestrator.startCrawl(
                    new CrawlRequest(List.of(site.url("/")), 5, 100, DomainScope.SAME_DOMAIN));
            assertEquals(CancelOutcome.CANCELLING, orchestrator.cancel(job.getId()));

            CrawlJob done = TestSite.awaitTerminal(jobRepository, job.getId(), WAIT);

            assertEquals(CrawlStatus.CANCELLED, done.getStatus());
            assertEquals(0, site.hits("/a"));
            assertEquals(0, site.hits("/b"));
            assertEquals(CancelOutcome.NOT_RUNNING, orchestrator.cancel(job.getId()));
            assertEquals(CancelOutcome.NOT_FOUND, orchestrator.cancel(999_999L));
            assertFalse(orchestrator.status(job.getId()).isEmpty());
        }
    }
}
