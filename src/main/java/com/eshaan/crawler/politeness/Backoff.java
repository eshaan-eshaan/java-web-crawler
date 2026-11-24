package com.eshaan.crawler.politeness;

import java.util.random.RandomGenerator;

/**
 * Exponential backoff: the pause before retry number {@code n} doubles each time
 * ({@code base, 2*base, 4*base, ...}) up to a ceiling, plus a little random "jitter".
 *
 * <p>Why double? A struggling server needs breathing room that grows with the problem. Why
 * jitter? If a hundred workers all failed at the same moment, identical pauses would make them
 * all retry at the same moment again; a random extra spreads them out.
 */
public final class Backoff {

    private Backoff() {
    }

    /**
     * @param failedAttempts how many attempts have failed so far (1 after the first failure)
     * @param baseMs         pause after the first failure
     * @param capMs          the pause never exceeds this (before jitter)
     * @param jitterFraction extra random pause as a fraction of the pause itself (0.25 = up to +25%)
     */
    public static long delayMs(int failedAttempts, long baseMs, long capMs,
                               double jitterFraction, RandomGenerator random) {
        if (failedAttempts < 1) {
            throw new IllegalArgumentException("failedAttempts must be >= 1, was " + failedAttempts);
        }
        long pause = baseMs;
        for (int i = 1; i < failedAttempts && pause < capMs; i++) {
            pause = pause > Long.MAX_VALUE / 2 ? Long.MAX_VALUE : pause * 2;
        }
        pause = Math.min(pause, capMs);
        long jitter = jitterFraction <= 0 ? 0 : (long) (random.nextDouble() * jitterFraction * pause);
        return pause + jitter;
    }
}
