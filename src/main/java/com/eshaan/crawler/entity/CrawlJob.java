package com.eshaan.crawler.entity;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * One crawl request: a set of seed URLs plus the limits that bound the crawl.
 * A job owns many {@link Page} rows.
 */
@Entity
@Table(name = "crawl_job")
public class CrawlJob {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "crawl_job_seed_url", joinColumns = @JoinColumn(name = "crawl_job_id"))
    @Column(name = "url", nullable = false, length = 2048)
    private List<String> seedUrls = new ArrayList<>();

    @Column(nullable = false)
    private int maxDepth;

    @Column(nullable = false)
    private int maxPages;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DomainScope domainScope = DomainScope.SAME_DOMAIN;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CrawlStatus status = CrawlStatus.PENDING;

    @Column(nullable = false)
    private int errorCount = 0;

    /** URLs robots.txt did not let us fetch (also counts hosts whose robots.txt was unreachable). */
    @Column(nullable = false)
    private int robotsSkipped = 0;

    /** URLs skipped because their host's circuit breaker was open. */
    @Column(nullable = false)
    private int circuitSkipped = 0;

    /** Extra attempts made after transient failures (a page that needed 3 attempts adds 2). */
    @Column(nullable = false)
    private int retryCount = 0;

    /** URLs put on the frontier from sitemaps rather than discovered through links. */
    @Column(nullable = false)
    private int sitemapUrls = 0;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected CrawlJob() {
        // for JPA
    }

    public CrawlJob(List<String> seedUrls, int maxDepth, int maxPages, DomainScope domainScope) {
        this.seedUrls = new ArrayList<>(seedUrls);
        this.maxDepth = maxDepth;
        this.maxPages = maxPages;
        this.domainScope = domainScope;
    }

    @PrePersist
    void onCreate() {
        this.createdAt = Instant.now();
    }

    public void setErrorCount(int errorCount) {
        this.errorCount = errorCount;
    }

    public Long getId() {
        return id;
    }

    public List<String> getSeedUrls() {
        return seedUrls;
    }

    public int getMaxDepth() {
        return maxDepth;
    }

    public int getMaxPages() {
        return maxPages;
    }

    public DomainScope getDomainScope() {
        return domainScope;
    }

    public CrawlStatus getStatus() {
        return status;
    }

    public void setStatus(CrawlStatus status) {
        this.status = status;
    }

    public int getErrorCount() {
        return errorCount;
    }

    public int getRobotsSkipped() {
        return robotsSkipped;
    }

    public int getCircuitSkipped() {
        return circuitSkipped;
    }

    public int getRetryCount() {
        return retryCount;
    }

    public int getSitemapUrls() {
        return sitemapUrls;
    }

    /** Stores the final tallies of a finished run. */
    public void setRunCounters(int errors, int robotsSkipped, int circuitSkipped, int retryCount, int sitemapUrls) {
        this.errorCount = errors;
        this.robotsSkipped = robotsSkipped;
        this.circuitSkipped = circuitSkipped;
        this.retryCount = retryCount;
        this.sitemapUrls = sitemapUrls;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
