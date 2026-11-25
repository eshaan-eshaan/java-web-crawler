package com.eshaan.crawler.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

/**
 * A single fetched page belonging to a {@link CrawlJob}.
 *
 * <p>The {@code (crawl_job_id, url)} unique constraint is the milestone-2 dedup
 * mechanism: the same URL is never stored twice within one job.
 */
@Entity
@Table(
        name = "page",
        uniqueConstraints = @UniqueConstraint(name = "uk_page_job_url", columnNames = {"crawl_job_id", "url"}),
        indexes = {
                @Index(name = "idx_page_job", columnList = "crawl_job_id"),
                @Index(name = "idx_page_domain", columnList = "domain")
        })
public class Page {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "crawl_job_id", nullable = false)
    private CrawlJob crawlJob;

    @Column(nullable = false, length = 2048)
    private String url;

    @Column(length = 255)
    private String domain;

    @Column(nullable = false)
    private Instant fetchedAt;

    @Column(nullable = false)
    private int httpStatus;

    @Column(nullable = false)
    private int depth;

    @Column(columnDefinition = "TEXT")
    private String cleanText;

    /** Media type the server reported, e.g. {@code text/html}; null if it sent none. */
    @Column(length = 100)
    private String contentType;

    /** The page's {@code <title>}; searched with extra weight. */
    @Column(length = 500)
    private String title;

    /**
     * {@link com.eshaan.crawler.fingerprint.SimHash SimHash} of {@link #cleanText} as 16 hex digits; filled
     * in when the page is saved (null for a page with no text).
     */
    @Column(length = 64)
    private String contentFingerprint;

    protected Page() {
        // for JPA
    }

    public Page(CrawlJob crawlJob, String url, String domain, Instant fetchedAt,
                int httpStatus, int depth, String cleanText) {
        this.crawlJob = crawlJob;
        this.url = url;
        this.domain = domain;
        this.fetchedAt = fetchedAt;
        this.httpStatus = httpStatus;
        this.depth = depth;
        this.cleanText = cleanText;
    }

    public Long getId() {
        return id;
    }

    public CrawlJob getCrawlJob() {
        return crawlJob;
    }

    public String getUrl() {
        return url;
    }

    public String getDomain() {
        return domain;
    }

    public Instant getFetchedAt() {
        return fetchedAt;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    public int getDepth() {
        return depth;
    }

    public String getCleanText() {
        return cleanText;
    }

    public String getContentType() {
        return contentType;
    }

    public String getTitle() {
        return title;
    }

    public String getContentFingerprint() {
        return contentFingerprint;
    }

    public void setContentFingerprint(String contentFingerprint) {
        this.contentFingerprint = contentFingerprint;
    }
}
