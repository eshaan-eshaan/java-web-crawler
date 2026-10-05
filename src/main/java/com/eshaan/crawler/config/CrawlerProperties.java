package com.eshaan.crawler.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Typed view of the {@code crawler.*} configuration keys. Every value has a default,
 * so the application starts with no {@code crawler.*} properties at all.
 */
@ConfigurationProperties(prefix = "crawler")
public record CrawlerProperties(@DefaultValue Fetch fetch, @DefaultValue Engine engine) {

    /** How a single page is downloaded. */
    public record Fetch(
            @DefaultValue("10000") int connectTimeoutMs,
            @DefaultValue("15000") int requestTimeoutMs,
            @DefaultValue("EshaanCrawler/0.1 (Advanced Java project; +https://github.com/eshaan)")
            String userAgent,
            @DefaultValue("5") int maxRedirects) {
    }

    /** How the concurrent crawl engine behaves. */
    public record Engine(
            /** Hard cap on simultaneous HTTP requests across all running jobs. */
            @DefaultValue("50") int maxInFlight,
            /** A job still running after this long is stopped. */
            @DefaultValue("600") int jobMaxSeconds,
            /** Outgoing links remembered per page (protects against link-farm pages). */
            @DefaultValue("500") int maxLinksPerPage,
            /** Let the crawler fetch loopback / private addresses. Off in production (SSRF guard). */
            @DefaultValue("false") boolean allowPrivateAddresses) {
    }
}
