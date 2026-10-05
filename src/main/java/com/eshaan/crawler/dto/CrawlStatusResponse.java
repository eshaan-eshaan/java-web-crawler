package com.eshaan.crawler.dto;

import com.eshaan.crawler.entity.CrawlStatus;

/**
 * Body of {@code GET /crawls/{jobId}}. {@code pagesQueued} and {@code inFlight} are live
 * while the job runs; the job is finished only when both are zero.
 */
public record CrawlStatusResponse(
        Long jobId,
        CrawlStatus status,
        long pagesFetched,
        int pagesQueued,
        int inFlight,
        int errorCount) {
}
