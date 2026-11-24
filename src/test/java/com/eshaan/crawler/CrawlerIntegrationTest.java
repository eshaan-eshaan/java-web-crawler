package com.eshaan.crawler;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Full Spring context for integration tests, running on a throwaway PostgreSQL container
 * (see {@link PostgresTestConfig}).
 *
 * <p>These tests crawl an in-process HTTP server on 127.0.0.1, so the SSRF guard's
 * private-address block is switched off. The politeness settings are shrunk so the suite
 * runs in seconds instead of minutes: no default pause between requests (tests that are
 * <em>about</em> pacing get theirs from a {@code Crawl-delay} line in robots.txt), a short backoff,
 * and a breaker that trips after 3 failures and cools down in 400 ms.
 *
 * <p>Every test class uses this same annotation, so they all share one cached application context
 * and one database container.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@SpringBootTest(properties = {
        "crawler.engine.allow-private-addresses=true",
        "crawler.politeness.default-delay-ms=0",
        "crawler.retry.base-backoff-ms=20",
        "crawler.retry.max-backoff-ms=200",
        "crawler.breaker.failure-threshold=3",
        "crawler.breaker.open-ms=400"
})
@Import(PostgresTestConfig.class)
public @interface CrawlerIntegrationTest {
}
