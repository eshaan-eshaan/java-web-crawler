package com.eshaan.crawler.jsp.model;

/** One row in the list of pages of a crawl. */
public final class PageSummary {

    private final long id;
    private final int depth;
    private final int httpStatus;
    private final String title;
    private final String url;

    public PageSummary(long id, int depth, int httpStatus, String title, String url) {
        this.id = id;
        this.depth = depth;
        this.httpStatus = httpStatus;
        this.title = title;
        this.url = url;
    }

    public long getId() { return id; }
    public int getDepth() { return depth; }
    public int getHttpStatus() { return httpStatus; }
    public String getTitle() { return title; }
    public String getUrl() { return url; }
}
