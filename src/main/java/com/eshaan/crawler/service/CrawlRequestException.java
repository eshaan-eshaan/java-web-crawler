package com.eshaan.crawler.service;

/** A crawl request that is well-formed but not acceptable to this server (for example, asking for more pages than allowed). */
public class CrawlRequestException extends RuntimeException {

    public CrawlRequestException(String message) {
        super(message);
    }
}
