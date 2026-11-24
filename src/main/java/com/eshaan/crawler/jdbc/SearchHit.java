package com.eshaan.crawler.jdbc;

import java.time.Instant;

/**
 * One result of a full-text search. {@code rank} says how well the page matches (higher is better);
 * {@code snippet} is a short excerpt of the page text in which every matching word is wrapped in
 * {@value PageJdbcDao#MARK_START} and {@value PageJdbcDao#MARK_END}. The markers are plain
 * characters, not HTML, so a page that contains markup can never turn a snippet into markup.
 */
public record SearchHit(long id, String url, String title, int httpStatus, int depth, Instant fetchedAt,
                        double rank, String snippet) {
}
