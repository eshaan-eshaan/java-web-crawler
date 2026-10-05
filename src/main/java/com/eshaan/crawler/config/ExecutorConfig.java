package com.eshaan.crawler.config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The concurrency primitives of the crawl engine.
 *
 * <p>Fetching is almost pure waiting on the network, so each fetch gets its own Java 21
 * <em>virtual thread</em> - they are cheap enough to create one per URL. But cheap threads
 * do not make unlimited simultaneous connections safe, so a {@link Semaphore} caps how many
 * requests are really in flight at once.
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
    Semaphore inFlightPermits(CrawlerProperties properties) {
        return new Semaphore(properties.engine().maxInFlight(), true);
    }
}
