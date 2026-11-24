package com.eshaan.crawler.dto;

import com.eshaan.crawler.entity.CrawlStatus;

/**
 * Body of {@code GET /crawls/{jobId}}. {@code pagesQueued} and {@code inFlight} are live while the
 * job runs; the job is finished only when both are zero. {@code inFlight} counts every URL being
 * worked on, including those waiting for their politeness slot or a retry pause.
 *
 * <p>The last four numbers explain why a crawl stored fewer pages than the links it found:
 * {@code robotsSkipped} URLs robots.txt forbade, {@code circuitSkipped} URLs skipped because the
 * host kept failing, {@code retries} extra attempts made, {@code sitemapUrls} pages found through
 * sitemaps rather than links.
 */
public record CrawlStatusResponse(
        Long jobId,
        CrawlStatus status,
        long pagesFetched,
        int pagesQueued,
        int inFlight,
        int errorCount,
        int robotsSkipped,
        int circuitSkipped,
        int retries,
        int sitemapUrls) {
}
