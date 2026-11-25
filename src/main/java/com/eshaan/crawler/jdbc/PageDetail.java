package com.eshaan.crawler.jdbc;

import java.time.Instant;

/** Everything stored about one page, as returned by {@link PageJdbcDao#findPage}. */
public record PageDetail(long id, long jobId, String url, String domain, String title, int httpStatus, int depth,
                         String contentType, Instant fetchedAt, String cleanText, String contentFingerprint,
                         int linkCount) {
}
