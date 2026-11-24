package com.eshaan.crawler.politeness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class RobotsTxtTests {

    private static final String AGENT = "EshaanCrawler";

    private static RobotsRules rules(String robots) {
        return RobotsTxt.parse(robots).rulesFor(AGENT);
    }

    @Test
    void anEmptyOrMissingFileAllowsEverything() {
        assertTrue(rules("").isAllowed("/anything"));
        assertTrue(RobotsTxt.parse(null).rulesFor(AGENT).isAllowed("/anything"));
        assertTrue(RobotsRules.ALLOW_ALL.isAllowed("/x?y=1"));
    }

    @Test
    void anUnreachableFileMeansNothingMayBeFetched() {
        assertFalse(RobotsRules.DISALLOW_ALL.isAllowed("/"));
        assertFalse(RobotsRules.DISALLOW_ALL.isAllowed("/public/page"));
        assertTrue(RobotsRules.DISALLOW_ALL.isAllowed("/robots.txt"), "the rules file itself is always readable");
    }

    @Test
    void disallowBlocksAPathPrefix() {
        RobotsRules r = rules("User-agent: *\nDisallow: /private\n");
        assertFalse(r.isAllowed("/private"));
        assertFalse(r.isAllowed("/private/deep/page.html"));
        assertFalse(r.isAllowed("/private-but-longer"), "a plain pattern is a prefix match");
        assertTrue(r.isAllowed("/public"));
        assertTrue(r.isAllowed("/"));
    }

    @Test
    void anEmptyDisallowAllowsEverything() {
        assertTrue(rules("User-agent: *\nDisallow:\n").isAllowed("/whatever"));
    }

    @Test
    void theLongestMatchingRuleWins() {
        RobotsRules r = rules("""
                User-agent: *
                Disallow: /shop
                Allow: /shop/public
                Disallow: /shop/public/secret
                """);
        assertFalse(r.isAllowed("/shop/cart"));
        assertTrue(r.isAllowed("/shop/public/offers"));
        assertFalse(r.isAllowed("/shop/public/secret/x"));
    }

    @Test
    void allowWinsATieBetweenEquallySpecificRules() {
        RobotsRules r = rules("User-agent: *\nDisallow: /same\nAllow: /same\n");
        assertTrue(r.isAllowed("/same/page"));
    }

    @Test
    void wildcardsAndEndAnchorsAreSupported() {
        RobotsRules r = rules("""
                User-agent: *
                Disallow: /*.pdf$
                Disallow: /search?*sort=
                Disallow: /tmp*/cache
                """);
        assertFalse(r.isAllowed("/files/report.pdf"));
        assertTrue(r.isAllowed("/files/report.pdf.html"), "$ means the URL must END with .pdf");
        assertFalse(r.isAllowed("/search?q=a&sort=asc"));
        assertTrue(r.isAllowed("/search?q=a"));
        assertFalse(r.isAllowed("/tmp123/cache/x"));
        assertTrue(r.isAllowed("/tmp123/other"));
    }

    @Test
    void theQueryStringIsPartOfWhatIsMatched() {
        RobotsRules r = rules("User-agent: *\nDisallow: /page?secret=\n");
        assertFalse(r.isAllowed("/page?secret=1"));
        assertTrue(r.isAllowed("/page?public=1"));
        assertTrue(r.isAllowed("/page"));
    }

    @Test
    void aHostileWildcardPatternCannotMakeMatchingSlow() {
        // A regex built from this would take exponential time on the path below (ReDoS).
        String evil = "/" + "*a".repeat(40) + "*b";
        RobotsRules r = rules("User-agent: *\nDisallow: " + evil + "\n");
        String path = "/" + "a".repeat(2_000);
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> assertTrue(r.isAllowed(path)));
    }

    @Test
    void aSpecificGroupBeatsTheStarGroup() {
        RobotsRules r = rules("""
                User-agent: *
                Disallow: /

                User-agent: EshaanCrawler
                Disallow: /admin
                """);
        assertTrue(r.isAllowed("/public"), "our own group applies, not the strict * group");
        assertFalse(r.isAllowed("/admin/x"));
    }

    @Test
    void agentMatchingIsCaseInsensitiveAndAcceptsAPartOfOurName() {
        assertFalse(rules("user-agent: ESHAANCRAWLER\ndisallow: /x\n").isAllowed("/x"));
        assertFalse(rules("User-agent: eshaan\nDisallow: /x\n").isAllowed("/x"),
                "'eshaan' appears inside 'EshaanCrawler'");
        assertTrue(rules("User-agent: Googlebot\nDisallow: /x\n").isAllowed("/x"),
                "a rule for somebody else's crawler is not ours");
    }

    @Test
    void severalUserAgentLinesShareOneGroup() {
        String file = "User-agent: Googlebot\nUser-agent: EshaanCrawler\nUser-agent: Bingbot\nDisallow: /shared\n";
        assertFalse(rules(file).isAllowed("/shared"));
    }

    @Test
    void whenNoGroupMatchesEverythingIsAllowed() {
        assertTrue(rules("User-agent: Googlebot\nDisallow: /\n").isAllowed("/page"));
    }

    @Test
    void crawlDelayIsReadAsSecondsIncludingDecimals() {
        assertEquals(2.0, rules("User-agent: *\nCrawl-delay: 2\n").crawlDelaySeconds().orElseThrow());
        assertEquals(0.5, rules("User-agent: *\nCrawl-delay: 0.5\n").crawlDelaySeconds().orElseThrow());
        assertTrue(rules("User-agent: *\nCrawl-delay: soon\n").crawlDelaySeconds().isEmpty());
        assertTrue(rules("User-agent: *\nCrawl-delay: -3\n").crawlDelaySeconds().isEmpty());
        assertTrue(rules("User-agent: *\nDisallow: /x\n").crawlDelaySeconds().isEmpty());
    }

    @Test
    void crawlDelayComesFromTheGroupThatAppliesToUs() {
        RobotsRules r = rules("""
                User-agent: *
                Crawl-delay: 10

                User-agent: EshaanCrawler
                Crawl-delay: 1
                """);
        assertEquals(1.0, r.crawlDelaySeconds().orElseThrow());
    }

    @Test
    void sitemapLinesAreCollectedWhereverTheyAppear() {
        RobotsTxt txt = RobotsTxt.parse("""
                Sitemap: https://example.com/sitemap.xml
                User-agent: *
                Disallow: /x
                Sitemap: http://example.com/news-sitemap.xml
                Sitemap: not a url
                Sitemap: ftp://example.com/nope.xml
                """);
        assertEquals(List.of("https://example.com/sitemap.xml", "http://example.com/news-sitemap.xml"),
                txt.sitemaps());
    }

    @Test
    void sloppyRealWorldFormattingIsTolerated() {
        String file = "﻿# our robots file\r\n\r\n"
                + "  USER-AGENT :   *   # everyone\r\n"
                + "Disallow:   /secret   \r\n"
                + "Host: example.com\r\n"
                + "Clean-param: ref /articles/\r\n"
                + "this line is nonsense\r\n"
                + "Allow: /secret/open\r\n";
        RobotsRules r = rules(file);
        assertFalse(r.isAllowed("/secret/x"));
        assertTrue(r.isAllowed("/secret/open/page"));
        assertTrue(r.isAllowed("/other"));
    }

    @Test
    void rulesBeforeAnyUserAgentLineAreIgnored() {
        assertTrue(rules("Disallow: /\nUser-agent: Other\nDisallow: /x\n").isAllowed("/page"));
    }
}
