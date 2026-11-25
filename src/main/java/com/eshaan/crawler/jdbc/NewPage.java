package com.eshaan.crawler.jdbc;

import java.time.Instant;

/**
 * A page about to be inserted by {@link PageJdbcDao}. {@code title} and {@code cleanText} are null
 * for non-HTML and error responses; {@code contentType} is the media type the server reported
 * (null if it sent none). {@code contentFingerprint} is the
 * {@link com.eshaan.crawler.fingerprint.SimHash SimHash} of {@code cleanText} (null when there is no
 * text to fingerprint).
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
        String cleanText,
        String contentFingerprint) {
}
