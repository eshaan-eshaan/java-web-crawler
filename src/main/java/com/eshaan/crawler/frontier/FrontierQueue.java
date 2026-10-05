package com.eshaan.crawler.frontier;

import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The shared to-do list of URLs for ONE crawl job, plus the bookkeeping needed to know
 * when the job is truly finished.
 *
 * <h2>Why "queue is empty" is not "job is done"</h2>
 * Workers are both consumers and producers: a worker that is halfway through downloading a
 * page is about to add that page's links. So an empty queue can be followed by more work.
 *
 * <h2>The rule: one counter, {@code pending = queued + in-flight}</h2>
 * <ul>
 *   <li>{@link #offer} increments {@code pending} <em>before</em> the task enters the queue;</li>
 *   <li>{@link #done} decrements it only <em>after</em> a task is completely finished.</li>
 * </ul>
 * {@code pending} can only be 0 when nothing is queued and nothing is running.
 *
 * <p>Tracking "queue empty" and "in-flight count" as two separate numbers would leave a gap:
 * between a worker taking a task off the queue and incrementing its in-flight counter, both
 * would read "nothing left" and the work would look finished too early. One counter has no gap.
 *
 * <h2>Crawling in levels</h2>
 * The frontier is processed one <em>level</em> at a time: all pages 1 click from a seed, then
 * all pages 2 clicks away, and so on. Inside a level everything runs in parallel; links found
 * on a level-{@code d} page are parked in a "next level" buffer until the whole level is
 * finished ({@link #awaitIdle}), then {@link #advanceLevel} releases them.
 *
 * <p>This is breadth-first search, and it matters for correctness: every URL is first seen at
 * its <em>shortest</em> distance from a seed, so {@code maxDepth} means exactly what it says and
 * the same crawl always produces the same pages. With one free-running queue a page could be
 * first discovered along a longer path (whichever thread was faster) and be recorded too deep -
 * identical crawls then returned different results. The price is that a slow page delays the
 * start of the next level.
 */
public final class FrontierQueue {

    /** Tasks of the level currently being processed. */
    private final BlockingQueue<UrlTask> queue = new LinkedBlockingQueue<>();

    /** Tasks discovered during this level; released by {@link #advanceLevel}. */
    private final Queue<UrlTask> nextLevel = new ConcurrentLinkedQueue<>();

    /** Every URL ever accepted for this job: fast in-memory dedup (the DB constraint is the backstop). */
    private final Set<String> seen = ConcurrentHashMap.newKeySet();

    /** Tasks of the current level that are queued plus tasks currently being processed. */
    private final AtomicInteger pending = new AtomicInteger();

    private final ReentrantLock idleLock = new ReentrantLock();
    private final Condition idle = idleLock.newCondition();

    private volatile int level;
    private volatile boolean closed;

    /**
     * Accepts a task unless its URL was already seen or the frontier is closed. A task at the
     * current level is queued for processing now; a deeper one is parked for the next level.
     *
     * @return true if the task was accepted
     */
    public boolean offer(UrlTask task) {
        if (closed || !seen.add(task.url())) {
            return false;
        }
        if (task.depth() <= level) {
            pending.incrementAndGet();      // count it BEFORE it becomes visible to consumers
            queue.add(task);
        } else {
            nextLevel.add(task);
        }
        return true;
    }

    /** Blocks until a task is available. */
    public UrlTask take() throws InterruptedException {
        return queue.take();
    }

    /** Marks one previously taken task as completely finished. Call exactly once per taken task. */
    public void done() {
        if (pending.decrementAndGet() == 0) {
            idleLock.lock();
            try {
                idle.signalAll();
            } finally {
                idleLock.unlock();
            }
        }
    }

    /**
     * Waits until the current level has nothing queued and nothing running.
     *
     * @return true if the level finished, false if the timeout elapsed first
     */
    public boolean awaitIdle(long timeout, TimeUnit unit) throws InterruptedException {
        long nanos = unit.toNanos(timeout);
        idleLock.lock();
        try {
            while (pending.get() > 0) {
                if (nanos <= 0) {
                    return false;
                }
                nanos = idle.awaitNanos(nanos);
            }
            return true;
        } finally {
            idleLock.unlock();
        }
    }

    /**
     * Starts the next level by releasing everything discovered during the one that just
     * finished. Call only after {@link #awaitIdle} returned true.
     *
     * @return false if there is nothing left to crawl (or the frontier was closed)
     */
    public boolean advanceLevel() {
        if (closed) {
            nextLevel.clear();
            return false;
        }
        List<UrlTask> batch = new ArrayList<>();
        for (UrlTask task = nextLevel.poll(); task != null; task = nextLevel.poll()) {
            batch.add(task);
        }
        if (batch.isEmpty()) {
            return false;
        }
        level++;
        pending.addAndGet(batch.size());
        queue.addAll(batch);
        return true;
    }

    /** Stop accepting new URLs (used once {@code maxPages} is reached). Queued tasks still drain. */
    public void close() {
        closed = true;
    }

    public boolean isClosed() {
        return closed;
    }

    /** Depth of the level currently being processed (0 = the seeds). */
    public int level() {
        return level;
    }

    /** URLs discovered but not yet fetched: this level's queue plus the parked next level. */
    public int queued() {
        return queue.size() + nextLevel.size();
    }

    /** Tasks taken off the queue and not yet finished. */
    public int inFlight() {
        return Math.max(0, pending.get() - queue.size());
    }
}
