package com.eshaan.crawler;

import static org.mockito.Mockito.mock;

import com.eshaan.crawler.config.CrawlerProperties;
import com.eshaan.crawler.repository.DomainStateRepository;
import com.eshaan.crawler.service.CircuitBreakerService;
import com.eshaan.crawler.service.DomainStateService;
import com.eshaan.crawler.service.FetchService;
import com.eshaan.crawler.service.HttpFetcher;
import com.eshaan.crawler.service.RateLimiterService;
import com.eshaan.crawler.service.RobotsService;
import com.eshaan.crawler.service.SitemapService;
import com.eshaan.crawler.service.UrlGuard;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Semaphore;

/**
 * The real fetching components wired together by hand - no Spring, no database - so their
 * behaviour can be tested quickly and precisely. Only the {@code domain_state} repository is
 * replaced by a Mockito mock (which, by default, remembers nothing), so every {@code CrawlerParts}
 * starts with a clean slate.
 */
public final class CrawlerParts implements AutoCloseable {

    public final CrawlerProperties properties;
    public final Semaphore httpPermits;
    public final DomainStateRepository domainStateRepository = mock(DomainStateRepository.class);
    public final DomainStateService domainStates;
    public final HttpFetcher http;
    public final RobotsService robots;
    public final RateLimiterService limiter = new RateLimiterService();
    public final CircuitBreakerService breakers;
    public final FetchService fetch;
    public final SitemapService sitemaps;
    private final ScheduledThreadPoolExecutor watchdog;

    /** Private addresses allowed, because the test website lives on 127.0.0.1. */
    public CrawlerParts(CrawlerProperties properties) {
        this(properties, new UrlGuard(true));
    }

    public CrawlerParts(CrawlerProperties properties, UrlGuard guard) {
        this.properties = properties;
        this.httpPermits = new Semaphore(properties.engine().maxInFlight(), true);
        this.watchdog = new ScheduledThreadPoolExecutor(1, runnable -> {
            Thread thread = new Thread(runnable, "test-fetch-watchdog");
            thread.setDaemon(true);
            return thread;
        });
        watchdog.setRemoveOnCancelPolicy(true);

        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.fetch().connectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.domainStates = new DomainStateService(domainStateRepository);
        this.http = new HttpFetcher(client, properties, guard, httpPermits, watchdog);
        this.robots = new RobotsService(http, domainStates, properties);
        this.breakers = new CircuitBreakerService(properties, domainStates);
        this.fetch = new FetchService(http, robots, limiter, breakers, domainStates, properties);
        this.sitemaps = new SitemapService(http, robots, properties);
    }

    @Override
    public void close() {
        watchdog.shutdownNow();
    }
}
