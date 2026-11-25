package com.eshaan.crawler.dto;

import com.eshaan.crawler.jdbc.PageDetail;
import java.time.Instant;
import java.util.List;

/**
 * Body of {@code GET /pages/{id}}: everything stored about one page. {@code contentFingerprint} is the
 * page text's 64-bit SimHash as 16 hex digits ({@code null} for a page with no text). {@code links}
 * lists where its outgoing links point (at most 200 are returned; {@code linkCount} is the true number).
 */
public record PageDetailResponse(long id, long jobId, String url, String domain, String title, int httpStatus,
                                 int depth, String contentType, Instant fetchedAt, String cleanText,
                                 String contentFingerprint, int linkCount, List<String> links) {

    private static final int MAX_LINKS = 200;

    public static PageDetailResponse of(PageDetail page, List<String> links) {
        return new PageDetailResponse(page.id(), page.jobId(), page.url(), page.domain(), page.title(),
                page.httpStatus(), page.depth(), page.contentType(), page.fetchedAt(), page.cleanText(),
                page.contentFingerprint(), page.linkCount(),
                links.size() > MAX_LINKS ? links.subList(0, MAX_LINKS) : links);
    }
}
