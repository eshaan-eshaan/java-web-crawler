package com.eshaan.crawler.frontier;

/** One unit of crawl work: fetch {@code url}, which sits {@code depth} clicks from a seed. */
public record UrlTask(String url, int depth, long jobId) {
}
