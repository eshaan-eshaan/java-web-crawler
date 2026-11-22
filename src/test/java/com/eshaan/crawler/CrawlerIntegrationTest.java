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
 * private-address block is switched off. Every test class uses this same annotation, so they
 * all share one cached application context and one database container.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@SpringBootTest(properties = "crawler.engine.allow-private-addresses=true")
@Import(PostgresTestConfig.class)
public @interface CrawlerIntegrationTest {
}
