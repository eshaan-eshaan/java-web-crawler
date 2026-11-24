package com.eshaan.crawler.service;

/** The server is already running as many crawls as it allows; try again when one has finished. */
public class TooManyCrawlsException extends RuntimeException {

    public TooManyCrawlsException(int limit) {
        super("this server runs at most " + limit + " crawls at the same time; wait for one to finish and try again");
    }
}
