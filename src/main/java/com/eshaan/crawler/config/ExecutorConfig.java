package com.eshaan.crawler.config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Semaphore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The concurrency primitives of the crawl engine.
 *
 * <p>Fetching is almost pure waiting on the network, so each URL gets its own Java 21
 * <em>virtual thread</em> - they are cheap enough to create one per URL. But cheap threads
 * do not make unlimited simultaneous connections safe, so two {@link Semaphore}s put ceilings on
 * the work:
 * <ul>
 *   <li>{@code httpPermits} - how many HTTP requests may be on the wire at once. A request holds a
 *       permit only while it is actually being sent and received, never while it sleeps for its
 *       politeness slot or a retry pause, so a slow, polite crawl of one site cannot starve the
 *       others of connections.</li>
 *   <li>{@code workerPermits} - how many URLs may be "in progress" at once, including the ones
 *       waiting their turn. It stops a huge level from parking thousands of virtual threads.</li>
 * </ul>
 */
@Configuration
public class ExecutorConfig {

    /** One virtual thread per task. {@code shutdownNow} so app shutdown never waits on a long crawl. */
    @Bean(name = "crawlExecutor", destroyMethod = "shutdownNow")
    ExecutorService crawlExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    /** Global ceiling on simultaneous HTTP requests; fair, so concurrent jobs share it evenly. */
    @Bean
    Semaphore httpPermits(CrawlerProperties properties) {
        return new Semaphore(properties.engine().maxInFlight(), true);
    }

    /** Global ceiling on URLs being worked on at once. */
    @Bean
    Semaphore workerPermits(CrawlerProperties properties) {
        return new Semaphore(properties.engine().maxWorkers(), true);
    }

    /**
     * A single small thread that closes the connection of any download that takes too long (see
     * {@code HttpFetcher}). One thread is plenty: it only ever flips a flag and closes a stream.
     */
    @Bean(name = "fetchWatchdog", destroyMethod = "shutdownNow")
    ScheduledThreadPoolExecutor fetchWatchdog() {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, runnable -> {
            Thread thread = new Thread(runnable, "fetch-watchdog");
            thread.setDaemon(true);
            return thread;
        });
        executor.setRemoveOnCancelPolicy(true);     // finished downloads must not leave dead timers behind
        return executor;
    }
}
