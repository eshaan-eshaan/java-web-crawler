package com.eshaan.crawler;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Gives every integration test its own throwaway PostgreSQL, started in Docker when the test
 * run begins and removed when it ends.
 *
 * <p>Why not use the development database ({@code crawler-db} from docker-compose)? Tests
 * create and delete lots of data. A separate container keeps them away from the real data and
 * gives every run a clean, empty database. {@code @ServiceConnection} points the application's
 * datasource at this container automatically, overriding the URL in application.properties.
 *
 * <p>Needs Docker Desktop to be running. The same image as docker-compose.yml is used, so
 * tests and development run on the same PostgreSQL version.
 */
@TestConfiguration(proxyBeanMethods = false)
class PostgresTestConfig {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer("postgres:16-alpine");
    }
}
