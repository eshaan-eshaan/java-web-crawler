package com.eshaan.crawler.dto;

import com.eshaan.crawler.entity.CrawlStatus;

/** Body of {@code GET /crawls/{jobId}}. */
public record CrawlStatusResponse(
        Long jobId,
        CrawlStatus status,
        long pagesFetched,
        int pagesQueued,
        int errorCount) {
}
