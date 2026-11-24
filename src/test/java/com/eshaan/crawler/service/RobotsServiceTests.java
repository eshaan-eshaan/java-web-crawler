package com.eshaan.crawler.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.eshaan.crawler.CrawlerParts;
import com.eshaan.crawler.TestProps;
import com.eshaan.crawler.TestSite;
import com.eshaan.crawler.config.CrawlerProperties;
import com.eshaan.crawler.entity.DomainState;
import com.eshaan.crawler.service.RobotsService.Verdict;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** What each kind of robots.txt answer means, how long it is remembered, and where it is remembered. */
class RobotsServiceTests {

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

    private String authority() {
        return LinkExtractorService.authorityOf(site.url("/"));
    }

    @Test
    void aFoundFileIsObeyed() throws Exception {
        site.robots("User-agent: *\nDisallow: /private");
        assertEquals(Verdict.DISALLOWED, parts.robots.check(site.url("/private/x")));
        assertEquals(Verdict.ALLOWED, parts.robots.check(site.url("/public")));
    }

    @Test
    void aMissingFileMeansEverythingIsAllowedAndIsRememberedForNextTime() throws Exception {
        // the test site answers 404 for /robots.txt
        for (int i = 0; i < 5; i++) {
            assertEquals(Verdict.ALLOWED, parts.robots.check(site.url("/page" + i)));
        }
        assertEquals(1, site.hits("/robots.txt"), "the absence of a robots.txt is cached too");
    }

    @Test
    void anUnreadableFileMeansNothingIsAllowedUntilWeCanAskAgain() throws Exception {
        CrawlerProperties quickRetry = TestProps.fast().withPoliteness(
                new CrawlerProperties.Politeness(0, 30_000, true, 24, 1, true, 10, 2_000, 1_048_576));
        try (CrawlerParts p = new CrawlerParts(quickRetry)) {
            site.status("/robots.txt", 500);
            assertEquals(Verdict.UNAVAILABLE, p.robots.check(site.url("/page")), "cannot read the rules: assume the strictest");
            assertEquals(Verdict.UNAVAILABLE, p.robots.check(site.url("/other")));
            assertEquals(1, site.hits("/robots.txt"), "the failure is remembered for a moment, not retried on every URL");

            site.robots("User-agent: *\nDisallow: /private");   // the site recovers
            Thread.sleep(1_200);                                 // failure memory is 1 s in this test

            assertEquals(Verdict.ALLOWED, p.robots.check(site.url("/page")));
            assertEquals(Verdict.DISALLOWED, p.robots.check(site.url("/private")));
        }
    }

    @Test
    void aSiteThatCannotBeReachedAtAllCountsAsUnreadable() throws Exception {
        assertEquals(Verdict.UNAVAILABLE, parts.robots.check("http://127.0.0.1:1/page"));
    }

    @Test
    void theGuardStopsUsFromFetchingRobotsFromAPrivateAddress() throws Exception {
        site.robots("User-agent: *\nDisallow:");
        try (CrawlerParts guarded = new CrawlerParts(TestProps.fast(), new UrlGuard(false))) {
            assertEquals(Verdict.UNAVAILABLE, guarded.robots.check(site.url("/page")));
            assertEquals(0, site.hits("/robots.txt"), "never asked");
        }
    }

    @Test
    void turningRobotsOffMeansNoRequestsAndNoRestrictions() throws Exception {
        CrawlerProperties off = TestProps.fast().withPoliteness(
                new CrawlerProperties.Politeness(0, 30_000, false, 24, 60, true, 10, 2_000, 1_048_576));
        try (CrawlerParts p = new CrawlerParts(off)) {
            site.robots("User-agent: *\nDisallow: /");
            assertEquals(Verdict.ALLOWED, p.robots.check(site.url("/anything")));
            assertEquals(0, site.hits("/robots.txt"));
            assertTrue(p.robots.sitemapsFor(site.url("/")).isEmpty());
        }
    }

    @Test
    void ourOwnGroupBeatsTheStarGroup() throws Exception {
        site.robots("User-agent: *\nDisallow: /\n\nUser-agent: EshaanCrawler\nDisallow: /admin\n");
        assertEquals(Verdict.ALLOWED, parts.robots.check(site.url("/blog")));
        assertEquals(Verdict.DISALLOWED, parts.robots.check(site.url("/admin")));
    }

    @Test
    void theSitesCrawlDelayRaisesOurPaceButNeverLowersIt() throws Exception {
        CrawlerProperties base = TestProps.fast().withPoliteness(
                new CrawlerProperties.Politeness(100, 5_000, true, 24, 60, true, 10, 2_000, 1_048_576));
        try (CrawlerParts p = new CrawlerParts(base)) {
            site.robots("User-agent: *\nCrawl-delay: 2");
            assertEquals(2_000, p.robots.effectiveDelayMs(site.url("/a")), "the site asked for more than our default");

            site.robots("User-agent: *\nCrawl-delay: 0.01");
            p.robots.clearCache();
            assertEquals(100, p.robots.effectiveDelayMs(site.url("/a")), "never faster than our own default");

            site.robots("User-agent: *\nCrawl-delay: 9999");
            p.robots.clearCache();
            assertEquals(5_000, p.robots.effectiveDelayMs(site.url("/a")), "capped by the ceiling");
        }
    }

    @Test
    void sitemapLinesAreExposed() throws Exception {
        site.robots("User-agent: *\nDisallow: /x\nSitemap: " + site.url("/sitemap.xml") + "\n");
        assertEquals(List.of(site.url("/sitemap.xml")), parts.robots.sitemapsFor(site.url("/")));
    }

    @Test
    void whatWasFetchedIsSavedForNextTime() throws Exception {
        site.robots("User-agent: *\nCrawl-delay: 0.5\nDisallow: /private\nSitemap: " + site.url("/s.xml") + "\n");

        parts.robots.check(site.url("/page"));

        ArgumentCaptor<DomainState> saved = ArgumentCaptor.forClass(DomainState.class);
        verify(parts.domainStateRepository).save(saved.capture());
        DomainState state = saved.getValue();
        assertEquals(authority(), state.getDomain());
        assertEquals("OK", state.getRobotsStatus());
        assertEquals(0.5, state.getCrawlDelaySeconds());
        assertTrue(state.getCachedRobotsRules().contains("Disallow: /private"));
        assertEquals(site.url("/s.xml"), state.getSitemapUrls());
        assertNotNull(state.getRobotsFetchedAt());
    }

    @Test
    void aFreshSavedCopyIsUsedWithoutAskingTheWebsiteAgain() throws Exception {
        // As after a restart: the database already holds yesterday's robots.txt for this site.
        DomainState stored = new DomainState(authority());
        stored.setRobotsStatus("OK");
        stored.setRobotsFetchedAt(Instant.now().minusSeconds(3_600));
        stored.setCachedRobotsRules("User-agent: *\nDisallow: /from-the-database");
        when(parts.domainStateRepository.findById(authority())).thenReturn(Optional.of(stored));

        assertEquals(Verdict.DISALLOWED, parts.robots.check(site.url("/from-the-database/x")));
        assertEquals(0, site.hits("/robots.txt"), "no network request was needed");
    }

    @Test
    void aStaleSavedCopyIsReplaced() throws Exception {
        DomainState stored = new DomainState(authority());
        stored.setRobotsStatus("OK");
        stored.setRobotsFetchedAt(Instant.now().minusSeconds(48 * 3_600));     // older than the 24 h lifetime
        stored.setCachedRobotsRules("User-agent: *\nDisallow: /old-rule");
        when(parts.domainStateRepository.findById(any())).thenReturn(Optional.of(stored));
        site.robots("User-agent: *\nDisallow: /new-rule");

        assertEquals(Verdict.ALLOWED, parts.robots.check(site.url("/old-rule")));
        assertEquals(Verdict.DISALLOWED, parts.robots.check(site.url("/new-rule")));
        assertEquals(1, site.hits("/robots.txt"));
    }
}
