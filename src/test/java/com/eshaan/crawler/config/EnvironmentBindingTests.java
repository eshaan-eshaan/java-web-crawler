package com.eshaan.crawler.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

/**
 * docs/DEPLOY.md and render.yaml tell people to configure the crawler with environment variables such
 * as {@code CRAWLER_ENGINE_MAX_IN_FLIGHT}. This test proves those exact names really reach the settings -
 * if Spring did not understand a name, a deployment would silently ignore it.
 */
class EnvironmentBindingTests {

    private static CrawlerProperties bind(Map<String, Object> environmentVariables) {
        // Spring applies its environment-variable spelling rules only to a source named "systemEnvironment"
        // (which also replaces the real one, so this test never depends on the machine's variables).
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, environmentVariables));
        return Binder.get(environment).bindOrCreate("crawler", CrawlerProperties.class);
    }

    @Test
    void theEnvironmentVariablesNamedInTheDeploymentDocsReachTheSettings() {
        CrawlerProperties settings = bind(Map.of(
                "CRAWLER_ENGINE_MAX_IN_FLIGHT", "7",
                "CRAWLER_ENGINE_ALLOW_PRIVATE_ADDRESSES", "true",
                "CRAWLER_POLITENESS_DEFAULT_DELAY_MS", "2500",
                "CRAWLER_BREAKER_OPEN_MS", "123",
                "CRAWLER_FETCH_USER_AGENT", "MyBot/2 (+https://example.test/contact)"));

        assertEquals(7, settings.engine().maxInFlight());
        assertTrue(settings.engine().allowPrivateAddresses());
        assertEquals(2500, settings.politeness().defaultDelayMs());
        assertEquals(123, settings.breaker().openMs());
        assertEquals("MyBot/2 (+https://example.test/contact)", settings.fetch().userAgent());
    }

    @Test
    void settingsThatAreNotMentionedKeepTheirDefaults() {
        CrawlerProperties settings = bind(Map.of("CRAWLER_ENGINE_MAX_IN_FLIGHT", "7"));

        assertEquals(CrawlerProperties.defaults().politeness(), settings.politeness());
        assertEquals(CrawlerProperties.defaults().retry(), settings.retry());
        assertFalse(settings.engine().allowPrivateAddresses(), "the SSRF guard stays on unless someone turns it off");
    }

    @Test
    void theDefaultUserAgentNamesTheCrawlerAndNeverPointsAtSomeoneElsesProfile() {
        String agent = CrawlerProperties.defaults().fetch().userAgent();

        assertTrue(agent.startsWith("EshaanCrawler/"), "robots.txt rules are matched against the first word");
        assertFalse(agent.contains("http"), "a made-up contact URL could send site owners to a stranger: " + agent);
    }
}
