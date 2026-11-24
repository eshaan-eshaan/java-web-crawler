package com.eshaan.crawler.service;

import com.eshaan.crawler.entity.DomainState;
import com.eshaan.crawler.politeness.CircuitBreaker;
import com.eshaan.crawler.repository.DomainStateRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * Saves what the crawler learns about each host ({@link DomainState}): the robots.txt it fetched
 * and the state of the host's circuit breaker.
 *
 * <p>This is bookkeeping, never a reason to stop crawling: if the database hiccups, the problem
 * is logged and the crawl carries on with its in-memory state.
 *
 * <p>Writes to one host are serialised with a lock (striped, so unrelated hosts rarely wait for
 * each other). A {@link ReentrantLock} is used instead of {@code synchronized} because the
 * database call inside would otherwise pin the virtual thread to its carrier thread.
 */
@Service
public class DomainStateService {

    private static final Logger log = LoggerFactory.getLogger(DomainStateService.class);

    /** "Last fetched" is written at most this often per host - it changes on every request. */
    private static final long TOUCH_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(30);

    private static final int LOCK_STRIPES = 16;

    private final DomainStateRepository repository;
    private final ReentrantLock[] locks = new ReentrantLock[LOCK_STRIPES];
    private final ConcurrentHashMap<String, Long> lastTouchNanos = new ConcurrentHashMap<>();

    public DomainStateService(DomainStateRepository repository) {
        this.repository = repository;
        for (int i = 0; i < LOCK_STRIPES; i++) {
            locks[i] = new ReentrantLock();
        }
    }

    public Optional<DomainState> find(String domain) {
        try {
            return repository.findById(domain);
        } catch (RuntimeException e) {
            log.warn("could not read domain state for {}: {}", domain, e.toString());
            return Optional.empty();
        }
    }

    /** The most recently active hosts, newest first. */
    public List<DomainState> recent(int limit) {
        return repository.findAllByOrderByUpdatedAtDesc(PageRequest.of(0, limit));
    }

    /** Remembers the outcome of fetching a host's robots.txt. */
    public void saveRobots(String domain, String status, String robotsText, Double crawlDelaySeconds,
                           List<String> sitemaps) {
        update(domain, state -> {
            state.setRobotsFetchedAt(Instant.now());
            state.setRobotsStatus(status);
            state.setCachedRobotsRules(robotsText);
            state.setCrawlDelaySeconds(crawlDelaySeconds);
            state.setSitemapUrls(sitemaps.isEmpty() ? null : String.join("\n", sitemaps));
        });
    }

    /** Remembers a circuit-breaker state change. */
    public void saveBreaker(String domain, CircuitBreaker.Snapshot snapshot) {
        update(domain, state -> {
            state.setBreakerState(snapshot.state());
            state.setConsecutiveFailures(snapshot.consecutiveFailures());
            state.setBreakerOpenedAt(snapshot.state() == CircuitBreaker.State.CLOSED
                    ? null
                    : Instant.ofEpochMilli(snapshot.openedAtEpochMs()));
        });
    }

    /** Notes that the host was just fetched, but only writes to the database now and then. */
    public void touchFetched(String domain) {
        long now = System.nanoTime();
        Long last = lastTouchNanos.get(domain);
        if (last != null && now - last < TOUCH_INTERVAL_NANOS) {
            return;
        }
        lastTouchNanos.put(domain, now);
        update(domain, state -> state.setLastFetchedAt(Instant.now()));
    }

    /** Forgets everything (used by tests so one test's hosts cannot leak into the next). */
    public void deleteAll() {
        lastTouchNanos.clear();
        repository.deleteAllInBatch();
    }

    private void update(String domain, Consumer<DomainState> change) {
        ReentrantLock lock = locks[Math.floorMod(domain.hashCode(), LOCK_STRIPES)];
        lock.lock();
        try {
            DomainState state = repository.findById(domain).orElseGet(() -> new DomainState(domain));
            change.accept(state);
            state.touchUpdatedAt();
            repository.save(state);
        } catch (RuntimeException e) {
            log.warn("could not save domain state for {}: {}", domain, e.toString());
        } finally {
            lock.unlock();
        }
    }
}
