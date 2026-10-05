package com.eshaan.crawler.dto;

import com.eshaan.crawler.entity.DomainScope;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Body of {@code POST /crawls}. {@code maxDepth}, {@code maxPages} and
 * {@code domainScope} are optional and fall back to sensible defaults. The upper bounds
 * stop anyone (including a typo) from requesting an unbounded crawl.
 */
public record CrawlRequest(
        @NotEmpty @Size(max = 50) List<@NotBlank String> seedUrls,
        @Min(0) @Max(10) Integer maxDepth,
        @Min(1) @Max(5000) Integer maxPages,
        DomainScope domainScope) {

    public CrawlRequest {
        if (maxDepth == null) {
            maxDepth = 2;
        }
        if (maxPages == null) {
            maxPages = 100;
        }
        if (domainScope == null) {
            domainScope = DomainScope.SAME_DOMAIN;
        }
    }
}
