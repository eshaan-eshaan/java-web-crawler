package com.eshaan.crawler.dto;

import java.util.List;

/**
 * Body of {@code GET /crawls/{jobId}/pages}: one slice of a job's pages - either all of them (no
 * query) or the ones matching a search, best match first. {@code total} is the size of the whole
 * result so a client can page through it.
 */
public record PageListResponse(String query, long total, int limit, int offset, List<PageHit> results) {
}
