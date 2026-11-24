package com.eshaan.crawler.dto;

import com.eshaan.crawler.jdbc.PageRow;
import com.eshaan.crawler.jdbc.SearchHit;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

/**
 * One page in a result list. {@code rank} and {@code snippet} only exist for search results: the
 * snippet is a text excerpt in which matching words are wrapped in the plain characters
 * {@code «} and {@code »} (never HTML), for the client to highlight safely.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PageHit(long id, String url, String title, int httpStatus, int depth, Instant fetchedAt,
                      Double rank, String snippet) {

    public static PageHit of(PageRow row) {
        return new PageHit(row.id(), row.url(), row.title(), row.httpStatus(), row.depth(), row.fetchedAt(), null, null);
    }

    public static PageHit of(SearchHit hit) {
        return new PageHit(hit.id(), hit.url(), hit.title(), hit.httpStatus(), hit.depth(), hit.fetchedAt(),
                hit.rank(), hit.snippet());
    }
}
