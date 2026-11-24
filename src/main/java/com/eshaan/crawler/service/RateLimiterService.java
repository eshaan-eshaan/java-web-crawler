package com.eshaan.crawler.service;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import org.springframework.stereotype.Service;

/**
 * Per-host pacing: never two requests to the same host closer together than the host's delay.
 *
 * <h2>How: numbered tickets, not a queue</h2>
 * For every host we remember {@code nextSlot}, the earliest moment the next request may start.
 * A worker that wants to fetch grabs the current {@code nextSlot} as <em>its</em> slot and moves
 * {@code nextSlot} one delay further, atomically. Then it simply sleeps until its slot arrives.
 * Fifty workers asking at once get slots now, +1 s, +2 s ... +49 s - in order, without a shared
 * queue, a lock, or a scheduler thread.
 *
 * <p>Sleeping is cheap here because every worker is a virtual thread, and the worker holds no
 * HTTP permit while it sleeps (see {@code ExecutorConfig}).
 */
@Service
public class RateLimiterService {

    /** How often a sleeping worker looks up to see whether its crawl was cancelled. */
    private static final long WAKE_EVERY_MS = 200;

    private final ConcurrentHashMap<String, AtomicLong> nextSlot = new ConcurrentHashMap<>();
    private final LongSupplier nanoClock;

    public RateLimiterService() {
        this(System::nanoTime);
    }

    /** For tests: a clock they can move by hand. */
    RateLimiterService(LongSupplier nanoClock) {
        this.nanoClock = nanoClock;
    }

    /**
     * Claims the next slot for {@code host} without waiting for it.
     *
     * @return how many nanoseconds from now the claimed slot starts (0 if it is free right now)
     */
    public long reserveNanos(String host, long delayMs) {
        long delayNanos = TimeUnit.MILLISECONDS.toNanos(Math.max(0, delayMs));
        AtomicLong next = nextSlot.computeIfAbsent(host, h -> new AtomicLong(nanoClock.getAsLong()));
        while (true) {
            long now = nanoClock.getAsLong();
            long current = next.get();
            long slot = current - now > 0 ? current : now;      // later of "now" and "the next free slot"
            if (next.compareAndSet(current, slot + delayNanos)) {
                return slot - now;
            }
        }
    }

    /**
     * Claims a slot and sleeps until it arrives.
     *
     * @param stopped checked while sleeping so that cancelling a crawl does not leave workers
     *                asleep for minutes
     * @return true when the slot has arrived and the request may go ahead; false if the crawl was
     *         stopped while waiting
     */
    public boolean awaitSlot(String host, long delayMs, BooleanSupplier stopped) throws InterruptedException {
        long remaining = reserveNanos(host, delayMs);
        while (remaining > 0) {
            if (stopped.getAsBoolean()) {
                return false;
            }
            long chunk = Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(WAKE_EVERY_MS));
            TimeUnit.NANOSECONDS.sleep(chunk);
            remaining -= chunk;
        }
        return !stopped.getAsBoolean();
    }

    /** Forgets every host (used by tests). */
    public void reset() {
        nextSlot.clear();
    }
}
