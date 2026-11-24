package com.eshaan.crawler.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Typed view of the {@code crawler.*} configuration keys. Every value has a default,
 * so the application starts with no {@code crawler.*} properties at all.
 */
@ConfigurationProperties(prefix = "crawler")
public record CrawlerProperties(
        @DefaultValue Fetch fetch,
        @DefaultValue Engine engine,
        @DefaultValue Politeness politeness,
        @DefaultValue Retry retry,
        @DefaultValue Breaker breaker,
        @DefaultValue Security security) {

    /** All defaults, for code (mostly tests) that builds the settings by hand instead of binding them. */
    public static CrawlerProperties defaults() {
        return new CrawlerProperties(
                new Fetch(10_000, 15_000, 30_000,
                        "EshaanCrawler/0.1 (Advanced Java course project; respects robots.txt)", 5, 2_097_152),
                new Engine(50, 200, 1_800, 500, false, 300_000, 5_000, 10),
                new Politeness(1_000, 30_000, true, 24, 60, true, 10, 2_000, 10_485_760),
                new Retry(3, 500, 10_000),
                new Breaker(5, 30_000),
                new Security(""));
    }

    public CrawlerProperties withFetch(Fetch fetch) {
        return new CrawlerProperties(fetch, engine, politeness, retry, breaker, security);
    }

    public CrawlerProperties withEngine(Engine engine) {
        return new CrawlerProperties(fetch, engine, politeness, retry, breaker, security);
    }

    public CrawlerProperties withPoliteness(Politeness politeness) {
        return new CrawlerProperties(fetch, engine, politeness, retry, breaker, security);
    }

    public CrawlerProperties withRetry(Retry retry) {
        return new CrawlerProperties(fetch, engine, politeness, retry, breaker, security);
    }

    public CrawlerProperties withBreaker(Breaker breaker) {
        return new CrawlerProperties(fetch, engine, politeness, retry, breaker, security);
    }

    public CrawlerProperties withSecurity(Security security) {
        return new CrawlerProperties(fetch, engine, politeness, retry, breaker, security);
    }

    /** How a single page is downloaded. */
    public record Fetch(
            @DefaultValue("10000") int connectTimeoutMs,
            /** Time allowed for the server to start answering. */
            @DefaultValue("15000") int requestTimeoutMs,
            /** Hard limit for the whole exchange including the body: stops slow-drip servers. */
            @DefaultValue("30000") int totalTimeoutMs,
            @DefaultValue("EshaanCrawler/0.1 (Advanced Java course project; respects robots.txt)")
            String userAgent,
            @DefaultValue("5") int maxRedirects,
            /** Bodies larger than this are cut off (a crawler must not trust the server's size). */
            @DefaultValue("2097152") int maxBodyBytes) {
    }

    /** How the concurrent crawl engine behaves. */
    public record Engine(
            /** Hard cap on simultaneous HTTP requests across all running jobs. */
            @DefaultValue("50") int maxInFlight,
            /**
             * Cap on URLs being worked on at once (including ones waiting for their politeness
             * slot). Bounds how many virtual threads a huge level can park.
             */
            @DefaultValue("200") int maxWorkers,
            /** A job still running after this long is stopped. */
            @DefaultValue("1800") int jobMaxSeconds,
            /** Outgoing links remembered per page (protects against link-farm pages). */
            @DefaultValue("500") int maxLinksPerPage,
            /** Let the crawler fetch loopback / private addresses. Off in production (SSRF guard). */
            @DefaultValue("false") boolean allowPrivateAddresses,
            /** Extracted text kept per page; longer text is cut at a paragraph (also keeps the search index small). */
            @DefaultValue("300000") int maxTextChars,
            /** Highest {@code maxPages} a crawl request may ask for on this server (the request limit is 5000). */
            @DefaultValue("5000") int maxPagesCap,
            /** How many crawls may run at the same time before new ones are refused. */
            @DefaultValue("10") int maxConcurrentJobs) {
    }

    /** Protection for the API when it is reachable from the internet. */
    public record Security(
            /** If set, every request that changes anything must carry it in the {@code X-API-Key} header. */
            @DefaultValue("") String apiKey) {
    }

    /** Good-citizen behaviour: robots.txt, pacing and sitemaps. */
    public record Politeness(
            /** Minimum gap between two requests to the same host. */
            @DefaultValue("1000") long defaultDelayMs,
            /** A site's own {@code Crawl-delay} is honoured, but never beyond this. */
            @DefaultValue("30000") long maxCrawlDelayMs,
            /** Obey robots.txt. Turn off only for your own test sites. */
            @DefaultValue("true") boolean respectRobots,
            @DefaultValue("24") int robotsTtlHours,
            /** How long "robots.txt could not be fetched" is remembered before asking again. */
            @DefaultValue("60") int robotsFailureTtlSeconds,
            /** Seed the frontier from the sitemaps listed in robots.txt. */
            @DefaultValue("true") boolean useSitemaps,
            @DefaultValue("10") int sitemapMaxFiles,
            /** Sitemap URLs offered to the frontier per seed host (freshest first). */
            @DefaultValue("2000") int sitemapMaxUrls,
            @DefaultValue("10485760") int sitemapMaxBytes) {
    }

    /** Retry with exponential backoff for transient failures. */
    public record Retry(
            @DefaultValue("3") int maxAttempts,
            @DefaultValue("500") long baseBackoffMs,
            /** Upper bound for one backoff pause, and for a server's {@code Retry-After}. */
            @DefaultValue("10000") long maxBackoffMs) {
    }

    /** Per-host circuit breaker. */
    public record Breaker(
            /** Consecutive failed requests that open the circuit. */
            @DefaultValue("5") int failureThreshold,
            /** How long an open circuit refuses requests before allowing one trial request. */
            @DefaultValue("30000") long openMs) {
    }
}
