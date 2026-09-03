package com.eshaan.crawler.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Typed view of the {@code crawler.*} configuration keys.
 */
@ConfigurationProperties(prefix = "crawler")
public record CrawlerProperties(Fetch fetch) {

    public CrawlerProperties {
        if (fetch == null) {
            fetch = new Fetch(10_000, 15_000, defaultUserAgent());
        }
    }

    public record Fetch(
            @DefaultValue("10000") int connectTimeoutMs,
            @DefaultValue("15000") int requestTimeoutMs,
            @DefaultValue("EshaanCrawler/0.1 (Advanced Java project; +https://github.com/eshaan)")
            String userAgent) {
    }

    private static String defaultUserAgent() {
        return "EshaanCrawler/0.1 (Advanced Java project; +https://github.com/eshaan)";
    }
}
