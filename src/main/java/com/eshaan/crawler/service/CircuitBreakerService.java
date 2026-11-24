package com.eshaan.crawler.service;

import com.eshaan.crawler.config.CrawlerProperties;
import com.eshaan.crawler.politeness.CircuitBreaker;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

/**
 * One {@link CircuitBreaker} per host, shared by every crawl job: if a site is down for one job it
 * is down for all of them. A breaker is created the first time a host is requested, and each
 * state change is saved in {@code domain_state} so a dashboard can show which sites are tripped.
 */
@Service
public class CircuitBreakerService {

    private final ConcurrentHashMap<String, CircuitBreaker> breakers = new ConcurrentHashMap<>();
    private final CrawlerProperties.Breaker settings;
    private final DomainStateService domainStates;

    public CircuitBreakerService(CrawlerProperties properties, DomainStateService domainStates) {
        this.settings = properties.breaker();
        this.domainStates = domainStates;
    }

    /** Asks to send one request to {@code host}; empty means the circuit is open. */
    public Optional<CircuitBreaker.Permit> tryAcquire(String host) {
        return breakerFor(host).tryAcquire();
    }

    /** True if a request to {@code host} would be refused right now (a look, not a claim). */
    public boolean wouldRefuse(String host) {
        return breakerFor(host).wouldRefuse();
    }

    public CircuitBreaker.Snapshot snapshot(String host) {
        return breakerFor(host).snapshot();
    }

    /** Forgets every breaker (used by tests so one test's hosts cannot leak into the next). */
    public void reset() {
        breakers.clear();
    }

    private CircuitBreaker breakerFor(String host) {
        return breakers.computeIfAbsent(host, h -> new CircuitBreaker(
                settings.failureThreshold(),
                settings.openMs(),
                System::nanoTime,
                System::currentTimeMillis,
                snapshot -> domainStates.saveBreaker(h, snapshot)));
    }
}
