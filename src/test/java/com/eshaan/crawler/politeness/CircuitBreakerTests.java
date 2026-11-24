package com.eshaan.crawler.politeness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eshaan.crawler.politeness.CircuitBreaker.Permit;
import com.eshaan.crawler.politeness.CircuitBreaker.Snapshot;
import com.eshaan.crawler.politeness.CircuitBreaker.State;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The breaker's state machine, driven by a fake clock so no test ever sleeps. */
class CircuitBreakerTests {

    private static final int THRESHOLD = 3;
    private static final long OPEN_MS = 1_000;

    private final AtomicLong nanos = new AtomicLong();
    private final List<State> transitions = new ArrayList<>();
    private CircuitBreaker breaker;

    @BeforeEach
    void setUp() {
        breaker = new CircuitBreaker(THRESHOLD, OPEN_MS, nanos::get, () -> 0L,
                (Snapshot s) -> transitions.add(s.state()));
    }

    private void advance(long ms) {
        nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(ms));
    }

    private void fail(int times) {
        for (int i = 0; i < times; i++) {
            breaker.tryAcquire().orElseThrow().failure();
        }
    }

    @Test
    void startsClosedAndLetsRequestsThrough() {
        assertEquals(State.CLOSED, breaker.state());
        assertTrue(breaker.tryAcquire().isPresent());
    }

    @Test
    void opensAfterTheConfiguredNumberOfFailuresInARow() {
        fail(THRESHOLD - 1);
        assertEquals(State.CLOSED, breaker.state(), "not yet");
        fail(1);
        assertEquals(State.OPEN, breaker.state());
        assertEquals(List.of(State.OPEN), transitions);
    }

    @Test
    void aSuccessEndsTheLosingStreak() {
        fail(THRESHOLD - 1);
        breaker.tryAcquire().orElseThrow().success();
        fail(THRESHOLD - 1);
        assertEquals(State.CLOSED, breaker.state(), "failures must be IN A ROW; the success reset the count");
        assertEquals(THRESHOLD - 1, breaker.snapshot().consecutiveFailures());
    }

    @Test
    void anOpenCircuitRefusesEverythingUntilTheCoolDownEnds() {
        fail(THRESHOLD);
        assertTrue(breaker.tryAcquire().isEmpty());
        advance(OPEN_MS - 1);
        assertTrue(breaker.tryAcquire().isEmpty(), "one millisecond early");
        advance(1);
        assertTrue(breaker.tryAcquire().isPresent(), "cool-down over: one trial request is allowed");
        assertEquals(State.HALF_OPEN, breaker.state());
    }

    @Test
    void onlyOneTrialRequestRunsAtATime() {
        fail(THRESHOLD);
        advance(OPEN_MS);
        Optional<Permit> trial = breaker.tryAcquire();
        assertTrue(trial.isPresent());
        assertTrue(breaker.tryAcquire().isEmpty(), "the trial is still running: everyone else is refused");
        assertTrue(breaker.tryAcquire().isEmpty());
    }

    @Test
    void aSuccessfulTrialClosesTheCircuit() {
        fail(THRESHOLD);
        advance(OPEN_MS);
        breaker.tryAcquire().orElseThrow().success();
        assertEquals(State.CLOSED, breaker.state());
        assertEquals(0, breaker.snapshot().consecutiveFailures());
        assertTrue(breaker.tryAcquire().isPresent());
        assertEquals(List.of(State.OPEN, State.HALF_OPEN, State.CLOSED), transitions);
    }

    @Test
    void aFailedTrialReopensForAFullCoolDown() {
        fail(THRESHOLD);
        advance(OPEN_MS);
        breaker.tryAcquire().orElseThrow().failure();
        assertEquals(State.OPEN, breaker.state());
        advance(OPEN_MS - 1);
        assertTrue(breaker.tryAcquire().isEmpty(), "the cool-down restarted from the failed trial");
        advance(1);
        assertTrue(breaker.tryAcquire().isPresent());
    }

    @Test
    void aTrialThatNeverReachedTheHostLetsTheNextCallerTryInstead() {
        fail(THRESHOLD);
        advance(OPEN_MS);
        breaker.tryAcquire().orElseThrow().release();       // e.g. the crawl was cancelled first
        assertEquals(State.HALF_OPEN, breaker.state(), "no verdict: still waiting for a real trial");
        assertTrue(breaker.tryAcquire().isPresent());
    }

    @Test
    void aLateResultFromBeforeTheTripCannotCloseTheCircuit() {
        Permit slow = breaker.tryAcquire().orElseThrow();   // a request that is slow to come back
        fail(THRESHOLD);                                    // meanwhile the host is declared dead
        slow.success();
        assertEquals(State.OPEN, breaker.state(), "only the trial request may close an open circuit");
    }

    @Test
    void wouldRefuseIsALookNotAClaim() {
        assertFalse(breaker.wouldRefuse(), "closed: requests are welcome");
        fail(THRESHOLD);
        assertTrue(breaker.wouldRefuse(), "open and cooling down");
        assertEquals(State.OPEN, breaker.state());

        advance(OPEN_MS);
        assertFalse(breaker.wouldRefuse(), "cool-down over: a trial request would be let through");
        assertEquals(State.OPEN, breaker.state(), "looking must not start the trial");

        Optional<Permit> trial = breaker.tryAcquire();
        assertTrue(trial.isPresent());
        assertTrue(breaker.wouldRefuse(), "the trial is running: everyone else would be refused");
        trial.get().success();
        assertFalse(breaker.wouldRefuse());
    }

    @Test
    void aPermitCountsOnlyOnce() {
        Permit permit = breaker.tryAcquire().orElseThrow();
        for (int i = 0; i < 10; i++) {
            permit.failure();
        }
        assertEquals(1, breaker.snapshot().consecutiveFailures());
        assertFalse(breaker.state() == State.OPEN);
    }
}
