package com.eshaan.crawler.jdbc;

import java.time.Instant;

/** A page about to be inserted by {@link PageJdbcDao}. {@code cleanText} is null for non-HTML / error responses. */
public record NewPage(
        long jobId,
        String url,
        String domain,
        Instant fetchedAt,
        int httpStatus,
        int depth,
        String cleanText) {
}
