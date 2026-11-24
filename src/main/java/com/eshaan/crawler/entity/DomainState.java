package com.eshaan.crawler.entity;

import com.eshaan.crawler.politeness.CircuitBreaker;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * What the crawler knows about one website (host): the robots.txt it fetched and the state of
 * that host's circuit breaker. One row per host, shared by every crawl job.
 *
 * <p>The values that change on every request (when the next request is allowed, failure
 * counters) are kept in memory; only things worth surviving a restart or showing on a dashboard
 * are written here.
 */
@Entity
@Table(name = "domain_state")
public class DomainState {

    /** Host, plus {@code :port} when the port is not the default one. */
    @Id
    @Column(length = 255)
    private String domain;

    private Instant lastFetchedAt;

    private Instant robotsFetchedAt;

    /** OK, NOT_FOUND (no robots.txt: everything allowed) or UNREACHABLE (fetch nothing for now). */
    @Column(length = 20)
    private String robotsStatus;

    /** The robots.txt text itself. */
    @Column(columnDefinition = "TEXT")
    private String cachedRobotsRules;

    private Double crawlDelaySeconds;

    /** The {@code Sitemap:} URLs, one per line. */
    @Column(columnDefinition = "TEXT")
    private String sitemapUrls;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CircuitBreaker.State breakerState = CircuitBreaker.State.CLOSED;

    @Column(nullable = false)
    private int consecutiveFailures;

    private Instant breakerOpenedAt;

    @Column(nullable = false)
    private Instant updatedAt = Instant.now();

    protected DomainState() {
        // for JPA
    }

    public DomainState(String domain) {
        this.domain = domain;
    }

    public String getDomain() {
        return domain;
    }

    public Instant getLastFetchedAt() {
        return lastFetchedAt;
    }

    public void setLastFetchedAt(Instant lastFetchedAt) {
        this.lastFetchedAt = lastFetchedAt;
    }

    public Instant getRobotsFetchedAt() {
        return robotsFetchedAt;
    }

    public void setRobotsFetchedAt(Instant robotsFetchedAt) {
        this.robotsFetchedAt = robotsFetchedAt;
    }

    public String getRobotsStatus() {
        return robotsStatus;
    }

    public void setRobotsStatus(String robotsStatus) {
        this.robotsStatus = robotsStatus;
    }

    public String getCachedRobotsRules() {
        return cachedRobotsRules;
    }

    public void setCachedRobotsRules(String cachedRobotsRules) {
        this.cachedRobotsRules = cachedRobotsRules;
    }

    public Double getCrawlDelaySeconds() {
        return crawlDelaySeconds;
    }

    public void setCrawlDelaySeconds(Double crawlDelaySeconds) {
        this.crawlDelaySeconds = crawlDelaySeconds;
    }

    public String getSitemapUrls() {
        return sitemapUrls;
    }

    public void setSitemapUrls(String sitemapUrls) {
        this.sitemapUrls = sitemapUrls;
    }

    public CircuitBreaker.State getBreakerState() {
        return breakerState;
    }

    public void setBreakerState(CircuitBreaker.State breakerState) {
        this.breakerState = breakerState;
    }

    public int getConsecutiveFailures() {
        return consecutiveFailures;
    }

    public void setConsecutiveFailures(int consecutiveFailures) {
        this.consecutiveFailures = consecutiveFailures;
    }

    public Instant getBreakerOpenedAt() {
        return breakerOpenedAt;
    }

    public void setBreakerOpenedAt(Instant breakerOpenedAt) {
        this.breakerOpenedAt = breakerOpenedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void touchUpdatedAt() {
        this.updatedAt = Instant.now();
    }
}
