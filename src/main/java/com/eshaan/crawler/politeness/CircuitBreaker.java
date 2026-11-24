package com.eshaan.crawler.politeness;

import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * A circuit breaker for ONE host - the electrical fuse of the crawler.
 *
 * <p>If a host keeps failing, hammering it only wastes our time and makes its problem worse. The
 * breaker watches the results and, after enough failures in a row, "trips": further requests are
 * refused instantly instead of waiting for yet another timeout. After a cool-down, ONE trial
 * request is let through to see whether the host has recovered.
 *
 * <pre>
 *                 failures in a row >= threshold
 *      CLOSED ------------------------------------> OPEN
 *     (normal)                                    (refuse everything)
 *        ^                                            |
 *        | trial request succeeds                     | cool-down over
 *        |                                            v
 *        +------------------------------------- HALF_OPEN
 *                   trial fails -> back to OPEN   (one trial at a time)
 * </pre>
 *
 * <p>Hand-written to show the idea; the production alternative is the Resilience4j library.
 * Thread-safe: many worker threads share one breaker per host. The clock is injectable so the
 * tests can move time forward without sleeping.
 */
public final class CircuitBreaker {

    public enum State { CLOSED, OPEN, HALF_OPEN }

    /** A consistent view of the breaker, handed to the change listener and to status screens. */
    public record Snapshot(State state, int consecutiveFailures, long openedAtEpochMs) {
    }

    private final int failureThreshold;
    private final long openNanos;
    private final LongSupplier nanoClock;
    private final LongSupplier epochMillis;
    private final Consumer<Snapshot> onStateChange;
    private final ReentrantLock lock = new ReentrantLock();     // not synchronized: friendlier to virtual threads

    private State state = State.CLOSED;
    private int consecutiveFailures;
    private long openedAtNanos;
    private long openedAtEpochMs;
    private boolean probeInFlight;

    /**
     * @param onStateChange called (outside the lock) every time the state changes, e.g. to save it
     */
    public CircuitBreaker(int failureThreshold, long openMs, LongSupplier nanoClock,
                          LongSupplier epochMillis, Consumer<Snapshot> onStateChange) {
        if (failureThreshold < 1) {
            throw new IllegalArgumentException("failureThreshold must be >= 1");
        }
        this.failureThreshold = failureThreshold;
        this.openNanos = TimeUnit.MILLISECONDS.toNanos(openMs);
        this.nanoClock = nanoClock;
        this.epochMillis = epochMillis;
        this.onStateChange = onStateChange;
    }

    /**
     * Asks to send one request. Whoever gets a {@link Permit} MUST report exactly one outcome
     * ({@link Permit#success}, {@link Permit#failure} or {@link Permit#release}).
     *
     * @return the permit, or empty if the circuit is open (or its single trial is already running)
     */
    public Optional<Permit> tryAcquire() {
        Snapshot changed = null;
        Permit permit = null;
        lock.lock();
        try {
            switch (state) {
                case CLOSED -> permit = new Permit(false);
                case OPEN -> {
                    if (nanoClock.getAsLong() - openedAtNanos >= openNanos) {
                        state = State.HALF_OPEN;
                        probeInFlight = true;
                        permit = new Permit(true);
                        changed = snapshot();
                    }
                }
                case HALF_OPEN -> {
                    if (!probeInFlight) {
                        probeInFlight = true;
                        permit = new Permit(true);
                    }
                }
            }
        } finally {
            lock.unlock();
        }
        notifyChange(changed);
        return Optional.ofNullable(permit);
    }

    /**
     * Would {@link #tryAcquire} refuse right now? A look, not a claim: nothing changes. Lets a
     * caller skip a dead host instantly, before spending time waiting for a politeness slot.
     */
    public boolean wouldRefuse() {
        lock.lock();
        try {
            return switch (state) {
                case CLOSED -> false;
                case OPEN -> nanoClock.getAsLong() - openedAtNanos < openNanos;
                case HALF_OPEN -> probeInFlight;
            };
        } finally {
            lock.unlock();
        }
    }

    public Snapshot snapshot() {
        lock.lock();
        try {
            return new Snapshot(state, consecutiveFailures, openedAtEpochMs);
        } finally {
            lock.unlock();
        }
    }

    public State state() {
        return snapshot().state();
    }

    private void notifyChange(Snapshot snapshot) {
        if (snapshot != null && onStateChange != null) {
            onStateChange.accept(snapshot);
        }
    }

    /** Permission for one request; resolve it exactly once. */
    public final class Permit {

        private final boolean trial;
        private final AtomicBoolean resolved = new AtomicBoolean();

        private Permit(boolean trial) {
            this.trial = trial;
        }

        /** The request got a healthy answer from the host. */
        public void success() {
            if (!resolved.compareAndSet(false, true)) {
                return;
            }
            Snapshot changed = null;
            lock.lock();
            try {
                if (trial) {
                    probeInFlight = false;
                    state = State.CLOSED;
                    consecutiveFailures = 0;
                    changed = snapshot();
                } else if (state == State.CLOSED) {
                    consecutiveFailures = 0;                // a good answer ends the losing streak
                }                                           // a late answer while OPEN changes nothing
            } finally {
                lock.unlock();
            }
            notifyChange(changed);
        }

        /** The request failed in a way that says the host is unhealthy (timeout, 5xx, reset...). */
        public void failure() {
            if (!resolved.compareAndSet(false, true)) {
                return;
            }
            Snapshot changed = null;
            lock.lock();
            try {
                if (trial) {
                    probeInFlight = false;
                    trip();                                 // still sick: another full cool-down
                    changed = snapshot();
                } else if (state == State.CLOSED && ++consecutiveFailures >= failureThreshold) {
                    trip();
                    changed = snapshot();
                }
            } finally {
                lock.unlock();
            }
            notifyChange(changed);
        }

        /** The request never reached the host (e.g. the crawl was cancelled): no verdict either way. */
        public void release() {
            if (!resolved.compareAndSet(false, true)) {
                return;
            }
            if (trial) {
                lock.lock();
                try {
                    probeInFlight = false;                  // let the next caller run the trial
                } finally {
                    lock.unlock();
                }
            }
        }
    }

    /** Caller holds the lock. */
    private void trip() {
        state = State.OPEN;
        openedAtNanos = nanoClock.getAsLong();
        openedAtEpochMs = epochMillis.getAsLong();
    }
}
