package com.eshaan.crawler.jdbc;

import java.time.Instant;

/**
 * A page about to be inserted by {@link PageJdbcDao}. {@code title} and {@code cleanText} are null
 * for non-HTML and error responses; {@code contentType} is the media type the server reported
 * (null if it sent none).
 */
public record NewPage(
        long jobId,
        String url,
        String domain,
        Instant fetchedAt,
        int httpStatus,
        int depth,
        String contentType,
        String title,
        String cleanText) {
}
