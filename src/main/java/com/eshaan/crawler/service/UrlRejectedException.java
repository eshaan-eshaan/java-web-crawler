package com.eshaan.crawler.service;

/** A URL the crawler refuses to fetch (bad scheme, no host, or a private/internal address). */
public class UrlRejectedException extends RuntimeException {

    public UrlRejectedException(String message) {
        super(message);
    }
}
