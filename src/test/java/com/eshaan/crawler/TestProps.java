package com.eshaan.crawler;

import com.eshaan.crawler.config.CrawlerProperties;
import com.eshaan.crawler.config.CrawlerProperties.Breaker;
import com.eshaan.crawler.config.CrawlerProperties.Engine;
import com.eshaan.crawler.config.CrawlerProperties.Fetch;
import com.eshaan.crawler.config.CrawlerProperties.Politeness;
import com.eshaan.crawler.config.CrawlerProperties.Retry;

/**
 * Settings for tests that build the crawler's parts by hand (no Spring): small timeouts, no
 * default pause between requests, quick backoff, and a breaker that trips after 3 failures and
 * cools down in 300 ms. Private addresses are allowed because the test website is on 127.0.0.1.
 */
public final class TestProps {

    public static final String AGENT = "EshaanCrawler/0.1 (test)";

    private TestProps() {
    }

    public static CrawlerProperties fast() {
        return new CrawlerProperties(
                new Fetch(2_000, 2_000, 5_000, AGENT, 5, 2_097_152),
                new Engine(50, 200, 60, 500, true, 300_000, 5_000, 10),
                new Politeness(0, 30_000, true, 24, 60, true, 10, 2_000, 1_048_576),
                new Retry(3, 10, 100),
                new Breaker(3, 300),
                new CrawlerProperties.Security(""));
    }
}
