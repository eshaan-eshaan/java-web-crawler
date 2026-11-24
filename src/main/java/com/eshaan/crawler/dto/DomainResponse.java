package com.eshaan.crawler.dto;

import com.eshaan.crawler.entity.DomainState;
import com.eshaan.crawler.politeness.CircuitBreaker;
import java.time.Instant;

/**
 * Body item of {@code GET /domains}: what the crawler currently knows about one website - the
 * outcome of its robots.txt, the pace it was asked to keep, and whether its circuit breaker is
 * tripped.
 */
public record DomainResponse(String domain, String robotsStatus, Double crawlDelaySeconds, int sitemapCount,
                             CircuitBreaker.State breakerState, int consecutiveFailures, Instant breakerOpenedAt,
                             Instant lastFetchedAt, Instant robotsFetchedAt) {

    public static DomainResponse of(DomainState state) {
        String sitemaps = state.getSitemapUrls();
        int sitemapCount = sitemaps == null || sitemaps.isBlank() ? 0 : sitemaps.split("\n").length;
        return new DomainResponse(state.getDomain(), state.getRobotsStatus(), state.getCrawlDelaySeconds(),
                sitemapCount, state.getBreakerState(), state.getConsecutiveFailures(), state.getBreakerOpenedAt(),
                state.getLastFetchedAt(), state.getRobotsFetchedAt());
    }
}
