package com.eshaan.crawler.jsp.model;

import java.util.Date;

/** Everything shown on the page view. */
public final class PageDetail {

    private final long id;
    private final long jobId;
    private final String url;
    private final String title;
    private final int httpStatus;
    private final int depth;
    private final String contentType;
    private final Date fetchedAt;
    private final String text;
    private final int textLength;
    private final int linkCount;

    public PageDetail(long id, long jobId, String url, String title, int httpStatus, int depth,
                      String contentType, Date fetchedAt, String text, int textLength, int linkCount) {
        this.id = id;
        this.jobId = jobId;
        this.url = url;
        this.title = title;
        this.httpStatus = httpStatus;
        this.depth = depth;
        this.contentType = contentType;
        this.fetchedAt = fetchedAt;
        this.text = text;
        this.textLength = textLength;
        this.linkCount = linkCount;
    }

    public long getId() { return id; }
    public long getJobId() { return jobId; }
    public String getUrl() { return url; }
    public String getTitle() { return title; }
    public int getHttpStatus() { return httpStatus; }
    public int getDepth() { return depth; }
    public String getContentType() { return contentType; }
    public Date getFetchedAt() { return fetchedAt; }
    public String getText() { return text; }
    public int getTextLength() { return textLength; }
    public int getLinkCount() { return linkCount; }
}
