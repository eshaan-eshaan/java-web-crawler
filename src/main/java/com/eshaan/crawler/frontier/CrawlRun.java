package com.eshaan.crawler.frontier;

import com.eshaan.crawler.entity.DomainScope;
import com.eshaan.crawler.service.LinkExtractorService;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Everything that exists only while one crawl job is running: its frontier, its limits, and
 * the counters shared by all of its worker threads. Thread-safe.
 */
public final class CrawlRun {

    /** Why a run was told to stop early. */
    public enum StopReason { NONE, CANCELLED, TIMED_OUT }

    private final long jobId;
    private final int maxDepth;
    private final int maxPages;
    private final DomainScope scope;
    private final Set<String> seedHosts;
    private final FrontierQueue frontier = new FrontierQueue();

    private final AtomicInteger reservedSlots = new AtomicInteger();
    private final AtomicInteger errors = new AtomicInteger();
    private final AtomicInteger robotsSkipped = new AtomicInteger();
    private final AtomicInteger circuitSkipped = new AtomicInteger();
    private final AtomicInteger retries = new AtomicInteger();
    private final AtomicInteger sitemapUrls = new AtomicInteger();
    private final AtomicReference<StopReason> stopReason = new AtomicReference<>(StopReason.NONE);

    public CrawlRun(long jobId, int maxDepth, int maxPages, DomainScope scope, Set<String> seedHosts) {
        this.jobId = jobId;
        this.maxDepth = maxDepth;
        this.maxPages = maxPages;
        this.scope = scope;
        this.seedHosts = Set.copyOf(seedHosts);
    }

    public long jobId() {
        return jobId;
    }

    public int maxDepth() {
        return maxDepth;
    }

    public FrontierQueue frontier() {
        return frontier;
    }

    /**
     * Claims one of the {@code maxPages} page slots before a URL is fetched, so the limit holds
     * exactly even when many workers race. Once the last slot is taken the frontier is closed.
     *
     * @return false if every slot is already taken
     */
    public boolean reserveSlot() {
        while (true) {
            int current = reservedSlots.get();
            if (current >= maxPages) {
                frontier.close();
                return false;
            }
            if (reservedSlots.compareAndSet(current, current + 1)) {
                if (current + 1 >= maxPages) {
                    frontier.close();
                }
                return true;
            }
        }
    }

    public boolean inScope(String url) {
        return LinkExtractorService.inScope(url, seedHosts, scope);
    }

    // ------------------------------------------------------------------ tallies

    public void recordError() {
        errors.incrementAndGet();
    }

    public int errors() {
        return errors.get();
    }

    /** A URL robots.txt did not let us fetch. */
    public void recordRobotsSkip() {
        robotsSkipped.incrementAndGet();
    }

    public int robotsSkipped() {
        return robotsSkipped.get();
    }

    /** A URL skipped because its host's circuit breaker was open. */
    public void recordCircuitSkip() {
        circuitSkipped.incrementAndGet();
    }

    public int circuitSkipped() {
        return circuitSkipped.get();
    }

    /** Extra attempts made after transient failures. */
    public void addRetries(int extraAttempts) {
        if (extraAttempts > 0) {
            retries.addAndGet(extraAttempts);
        }
    }

    public int retries() {
        return retries.get();
    }

    public void addSitemapUrls(int count) {
        sitemapUrls.addAndGet(count);
    }

    public int sitemapUrls() {
        return sitemapUrls.get();
    }

    // ------------------------------------------------------------------ stopping

    /** Asks the run to stop; the first reason given wins. Running fetches finish, queued ones are skipped. */
    public void stop(StopReason reason) {
        stopReason.compareAndSet(StopReason.NONE, reason);
    }

    public StopReason stopReason() {
        return stopReason.get();
    }

    public boolean isStopped() {
        return stopReason.get() != StopReason.NONE;
    }
}
