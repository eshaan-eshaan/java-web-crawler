package com.eshaan.crawler.dto;

import com.eshaan.crawler.entity.CrawlStatus;
import com.eshaan.crawler.entity.DomainScope;
import java.time.Instant;
import java.util.List;

/**
 * Body of {@code GET /crawls/{jobId}} (and the items of {@code GET /crawls}). {@code pagesQueued}
 * and {@code inFlight} are live while the job runs; the job is finished only when both are zero.
 * {@code inFlight} counts every URL being worked on, including those waiting for their politeness
 * slot or a retry pause.
 *
 * <p>The last four counters explain why a crawl stored fewer pages than the links it found:
 * {@code robotsSkipped} URLs robots.txt forbade, {@code circuitSkipped} URLs skipped because the
 * host kept failing, {@code retries} extra attempts made, {@code sitemapUrls} pages found through
 * sitemaps rather than links.
 */
public record CrawlStatusResponse(
        Long jobId,
        CrawlStatus status,
        List<String> seedUrls,
        int maxDepth,
        int maxPages,
        DomainScope domainScope,
        Instant createdAt,
        long pagesFetched,
        int pagesQueued,
        int inFlight,
        int errorCount,
        int robotsSkipped,
        int circuitSkipped,
        int retries,
        int sitemapUrls) {
}
