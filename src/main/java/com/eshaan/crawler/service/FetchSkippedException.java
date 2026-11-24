package com.eshaan.crawler.service;

/**
 * A URL was deliberately NOT fetched. This is not a failure of the page or of the site - the crawler
 * chose to hold back - so it is counted separately from errors.
 */
public class FetchSkippedException extends RuntimeException {

    public enum Reason {
        /** robots.txt forbids it (or could not be read, so nothing is allowed). */
        ROBOTS,
        /** The host has failed repeatedly; its circuit breaker is open. */
        CIRCUIT_OPEN,
        /** The crawl was cancelled or ran out of time while the URL was waiting. */
        STOPPED
    }

    private final Reason reason;

    public FetchSkippedException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
