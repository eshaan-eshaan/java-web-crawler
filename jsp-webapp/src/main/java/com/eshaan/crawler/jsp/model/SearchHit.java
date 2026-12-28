package com.eshaan.crawler.jsp.model;

/** One search result. In the snippet, matched words are wrapped in « and ». */
public final class SearchHit {

    private final long pageId;
    private final long jobId;
    private final String url;
    private final String title;
    private final String snippet;

    public SearchHit(long pageId, long jobId, String url, String title, String snippet) {
        this.pageId = pageId;
        this.jobId = jobId;
        this.url = url;
        this.title = title;
        this.snippet = snippet;
    }

    public long getPageId() { return pageId; }
    public long getJobId() { return jobId; }
    public String getUrl() { return url; }
    public String getTitle() { return title; }
    public String getSnippet() { return snippet; }
}
