package com.eshaan.crawler.jsp.model;

import java.net.URI;
import java.util.Date;

/** JavaBean for one crawl job. JSP pages read it through its getters. */
public final class CrawlJob {

    private final long id;
    private final Date createdAt;
    private final String status;
    private final int maxDepth;
    private final int maxPages;
    private final String domainScope;
    private final int errorCount;
    private final int robotsSkipped;
    private final int circuitSkipped;
    private final int retryCount;
    private final int sitemapUrls;
    private final int pageCount;
    private final String seedUrl;

    public CrawlJob(long id, Date createdAt, String status, int maxDepth, int maxPages, String domainScope,
                    int errorCount, int robotsSkipped, int circuitSkipped, int retryCount, int sitemapUrls,
                    int pageCount, String seedUrl) {
        this.id = id;
        this.createdAt = createdAt;
        this.status = status;
        this.maxDepth = maxDepth;
        this.maxPages = maxPages;
        this.domainScope = domainScope;
        this.errorCount = errorCount;
        this.robotsSkipped = robotsSkipped;
        this.circuitSkipped = circuitSkipped;
        this.retryCount = retryCount;
        this.sitemapUrls = sitemapUrls;
        this.pageCount = pageCount;
        this.seedUrl = seedUrl;
    }

    /** Only the host of the start address, for example "127.0.0.1:8081". */
    public String getSite() {
        try {
            String host = seedUrl == null ? null : URI.create(seedUrl).getRawAuthority();
            return host == null ? "-" : host;
        } catch (IllegalArgumentException e) {
            return "-";
        }
    }

    public long getId() { return id; }
    public Date getCreatedAt() { return createdAt; }
    public String getStatus() { return status; }
    public int getMaxDepth() { return maxDepth; }
    public int getMaxPages() { return maxPages; }
    public String getDomainScope() { return domainScope; }
    public int getErrorCount() { return errorCount; }
    public int getRobotsSkipped() { return robotsSkipped; }
    public int getCircuitSkipped() { return circuitSkipped; }
    public int getRetryCount() { return retryCount; }
    public int getSitemapUrls() { return sitemapUrls; }
    public int getPageCount() { return pageCount; }
}
