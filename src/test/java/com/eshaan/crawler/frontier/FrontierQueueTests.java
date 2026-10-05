package com.eshaan.crawler.frontier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * The termination rule (pending = queued + in-flight, a level is finished only at zero) and
 * the level-by-level behaviour, in isolation.
 */
class FrontierQueueTests {

    private static UrlTask task(String url, int depth) {
        return new UrlTask(url, depth, 1L);
    }

    @Test
    void aUrlIsOnlyAcceptedOnce() {
        FrontierQueue frontier = new FrontierQueue();

        assertTrue(frontier.offer(task("http://x/a", 0)));
        assertFalse(frontier.offer(task("http://x/a", 0)), "already seen");
        assertFalse(frontier.offer(task("http://x/a", 1)), "already seen, whatever the depth");
        assertEquals(1, frontier.queued());
    }

    @Test
    void closedFrontierRejectsNewUrlsButKeepsQueuedOnes() throws Exception {
        FrontierQueue frontier = new FrontierQueue();
        frontier.offer(task("http://x/a", 0));

        frontier.close();

        assertFalse(frontier.offer(task("http://x/b", 0)));
        assertEquals("http://x/a", frontier.take().url());
    }

    @Test
    void emptyQueueIsNotIdleWhileATaskIsStillRunning() throws Exception {
        FrontierQueue frontier = new FrontierQueue();
        frontier.offer(task("http://x/a", 0));

        assertFalse(frontier.awaitIdle(50, TimeUnit.MILLISECONDS), "one task is queued");

        frontier.take();                                    // queue is now EMPTY...
        assertEquals(0, frontier.queued());
        assertEquals(1, frontier.inFlight());
        assertFalse(frontier.awaitIdle(50, TimeUnit.MILLISECONDS), "...but the task is still running");

        frontier.done();                                    // task finished
        assertTrue(frontier.awaitIdle(50, TimeUnit.MILLISECONDS));
    }

    @Test
    void linksFoundOnALevelWaitForTheNextLevel() throws Exception {
        FrontierQueue frontier = new FrontierQueue();
        frontier.offer(task("http://x/seed", 0));
        frontier.take();

        assertTrue(frontier.offer(task("http://x/child", 1)));   // discovered while level 0 runs
        assertEquals(1, frontier.inFlight(), "the child is parked, not running");
        assertEquals(1, frontier.queued(), "but it is counted as waiting");

        frontier.done();                                    // level 0 finished
        assertTrue(frontier.awaitIdle(50, TimeUnit.MILLISECONDS));
        assertEquals(0, frontier.level());

        assertTrue(frontier.advanceLevel(), "level 1 starts");
        assertEquals(1, frontier.level());
        assertFalse(frontier.awaitIdle(50, TimeUnit.MILLISECONDS), "the child is now pending");
        assertEquals("http://x/child", frontier.take().url());
        frontier.done();
        assertTrue(frontier.awaitIdle(50, TimeUnit.MILLISECONDS));
        assertFalse(frontier.advanceLevel(), "nothing left to crawl");
    }

    @Test
    void advancingAClosedFrontierEndsTheCrawl() throws Exception {
        FrontierQueue frontier = new FrontierQueue();
        frontier.offer(task("http://x/seed", 0));
        frontier.take();
        frontier.offer(task("http://x/child", 1));
        frontier.done();

        frontier.close();                                   // e.g. maxPages reached

        assertFalse(frontier.advanceLevel());
    }

    @Test
    void awaitIdleWakesUpWhenTheLastTaskFinishes() throws Exception {
        FrontierQueue frontier = new FrontierQueue();
        frontier.offer(task("http://x/a", 0));
        frontier.take();

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            pool.execute(() -> {
                try {
                    Thread.sleep(150);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                frontier.done();
            });
            long start = System.nanoTime();
            assertTrue(frontier.awaitIdle(5, TimeUnit.SECONDS));
            assertTrue((System.nanoTime() - start) / 1_000_000 >= 100, "should have blocked until done()");
        }
    }

    /**
     * Many workers that are also producers: every task spawns three children down to depth 5.
     * Exactly 1+3+9+27+81+243 = 364 tasks must run, each once, strictly level by level, and
     * the crawl must end.
     */
    @Test
    void producersAndConsumersAreRaceFreeAndProcessLevelsInOrder() throws Exception {
        FrontierQueue frontier = new FrontierQueue();
        AtomicInteger processed = new AtomicInteger();
        List<Integer> depthsInTakeOrder = new CopyOnWriteArrayList<>();
        frontier.offer(task("r", 0));

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<Void> dispatcher = () -> {
                while (true) {
                    UrlTask t = frontier.take();
                    depthsInTakeOrder.add(t.depth());
                    pool.execute(() -> {
                        try {
                            processed.incrementAndGet();
                            if (t.depth() < 5) {
                                for (int i = 0; i < 3; i++) {
                                    frontier.offer(task(t.url() + "/" + i, t.depth() + 1));
                                }
                            }
                        } finally {
                            frontier.done();
                        }
                    });
                }
            };
            Future<Void> running = pool.submit(dispatcher);

            do {
                assertTrue(frontier.awaitIdle(30, TimeUnit.SECONDS), "a level never finished");
            } while (frontier.advanceLevel());
            running.cancel(true);
        }

        assertEquals(364, processed.get());
        assertEquals(depthsInTakeOrder.stream().sorted().toList(), depthsInTakeOrder,
                "a deeper task must never be taken before every shallower one has finished");
    }
}
