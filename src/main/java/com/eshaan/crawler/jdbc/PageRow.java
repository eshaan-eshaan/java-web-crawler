package com.eshaan.crawler.jdbc;

import java.time.Instant;

/** One row of the {@code page} table as returned by {@link PageJdbcDao#findPages}. */
public record PageRow(long id, String url, String title, int httpStatus, int depth, Instant fetchedAt) {
}
