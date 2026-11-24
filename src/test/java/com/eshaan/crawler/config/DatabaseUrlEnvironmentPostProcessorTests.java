package com.eshaan.crawler.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class DatabaseUrlEnvironmentPostProcessorTests {

    private final DatabaseUrlEnvironmentPostProcessor processor = new DatabaseUrlEnvironmentPostProcessor();

    @Test
    void aHostingPlatformUrlBecomesAJdbcUrlWithSeparateCredentials() {
        MockEnvironment env = new MockEnvironment().withProperty("DATABASE_URL", "postgres://alice:s3cret@db.example.com:5432/crawlerdb");

        processor.postProcessEnvironment(env, null);

        assertEquals("jdbc:postgresql://db.example.com:5432/crawlerdb", env.getProperty("spring.datasource.url"));
        assertEquals("alice", env.getProperty("spring.datasource.username"));
        assertEquals("s3cret", env.getProperty("spring.datasource.password"));
    }

    @Test
    void thePostgresqlSchemeAndQueryParametersAreAccepted() {
        Map<String, Object> s = DatabaseUrlEnvironmentPostProcessor.toSpringDatasourceSettings(
                "postgresql://bob:pw@dpg-abc123-a.oregon-postgres.render.com/crawler?sslmode=require");

        assertEquals("jdbc:postgresql://dpg-abc123-a.oregon-postgres.render.com/crawler?sslmode=require", s.get("spring.datasource.url"));
        assertEquals("bob", s.get("spring.datasource.username"));
    }

    @Test
    void percentEncodedCharactersInThePasswordAreDecoded() {
        Map<String, Object> s = DatabaseUrlEnvironmentPostProcessor.toSpringDatasourceSettings(
                "postgres://user:p%40ss%3Aw%2Frd@host:5432/db");

        assertEquals("p@ss:w/rd", s.get("spring.datasource.password"), "the password may itself contain @ : /");
    }

    @Test
    void aUrlWithoutCredentialsOrPortIsStillValid() {
        Map<String, Object> s = DatabaseUrlEnvironmentPostProcessor.toSpringDatasourceSettings("postgres://localhost/mydb");

        assertEquals("jdbc:postgresql://localhost/mydb", s.get("spring.datasource.url"));
        assertNull(s.get("spring.datasource.username"));
    }

    @Test
    void anExplicitJdbcUrlAlwaysWins() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("DATABASE_URL", "postgres://a:b@platform-host/db")
                .withProperty("JDBC_DATABASE_URL", "jdbc:postgresql://chosen-host/db");

        processor.postProcessEnvironment(env, null);

        assertNull(env.getProperty("spring.datasource.url"), "nothing was overridden");
    }

    @Test
    void nothingHappensWithoutDatabaseUrlOrWithGarbage() {
        MockEnvironment none = new MockEnvironment();
        processor.postProcessEnvironment(none, null);
        assertNull(none.getProperty("spring.datasource.url"));

        for (String garbage : new String[]{"", "   ", "not a url", "mysql://u:p@h/db", "http://example.com", "postgres://"}) {
            MockEnvironment env = new MockEnvironment().withProperty("DATABASE_URL", garbage);
            processor.postProcessEnvironment(env, null);
            assertNull(env.getProperty("spring.datasource.url"), "ignored: [" + garbage + "]");
        }
    }
}
