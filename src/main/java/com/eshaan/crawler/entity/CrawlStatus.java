package com.eshaan.crawler.entity;

/** Lifecycle of a {@link CrawlJob}. */
public enum CrawlStatus {
    PENDING,
    RUNNING,
    COMPLETED,
    FAILED
}
