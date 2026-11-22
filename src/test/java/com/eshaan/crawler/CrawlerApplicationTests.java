package com.eshaan.crawler;

import org.junit.jupiter.api.Test;

/** Smoke test: the whole application context starts (entities, JDBC, Spring wiring) on PostgreSQL. */
@CrawlerIntegrationTest
class CrawlerApplicationTests {

	@Test
	void contextLoads() {
	}

}
