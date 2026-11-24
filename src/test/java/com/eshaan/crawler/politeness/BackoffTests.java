package com.eshaan.crawler.politeness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;

class BackoffTests {

    /** A "random" source that always answers the same number, so jitter is predictable. */
    private static RandomGenerator fixed(double value) {
        return new RandomGenerator() {
            @Override
            public long nextLong() {
                return 0;
            }

            @Override
            public double nextDouble() {
                return value;
            }
        };
    }

    @Test
    void thePauseDoublesAfterEveryFailure() {
        RandomGenerator noJitter = fixed(0);
        assertEquals(500, Backoff.delayMs(1, 500, 60_000, 0, noJitter));
        assertEquals(1_000, Backoff.delayMs(2, 500, 60_000, 0, noJitter));
        assertEquals(2_000, Backoff.delayMs(3, 500, 60_000, 0, noJitter));
        assertEquals(4_000, Backoff.delayMs(4, 500, 60_000, 0, noJitter));
    }

    @Test
    void thePauseNeverExceedsTheCap() {
        assertEquals(10_000, Backoff.delayMs(10, 500, 10_000, 0, fixed(0)));
        assertEquals(10_000, Backoff.delayMs(500, 500, 10_000, 0, fixed(0)), "huge attempt numbers cannot overflow");
    }

    @Test
    void jitterAddsAtMostTheGivenFractionOnTop() {
        // second failure: pause is 1000 ms, so 25% jitter adds between 0 and 250 ms
        assertEquals(1_000, Backoff.delayMs(2, 500, 60_000, 0.25, fixed(0.0)));
        assertEquals(1_250, Backoff.delayMs(2, 500, 60_000, 0.25, fixed(1.0)));
        long inBetween = Backoff.delayMs(2, 500, 60_000, 0.25, fixed(0.4));
        assertTrue(inBetween > 1_000 && inBetween < 1_250, "jitter stays within +25%, was " + inBetween);
    }

    @Test
    void attemptsStartAtOne() {
        assertThrows(IllegalArgumentException.class, () -> Backoff.delayMs(0, 500, 1_000, 0, fixed(0)));
    }
}
