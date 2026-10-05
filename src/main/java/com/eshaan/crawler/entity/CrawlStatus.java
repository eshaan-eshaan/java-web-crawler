package com.eshaan.crawler.entity;

/** Lifecycle of a {@link CrawlJob}. */
public enum CrawlStatus {
    PENDING,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED;

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED || this == CANCELLED;
    }
}
