package com.eshaan.crawler.config;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The single shared {@link HttpClient} used for all fetching. Per the project
 * spec we deliberately use the JDK client and no third-party HTTP library.
 */
@Configuration
public class HttpClientConfig {

    @Bean
    HttpClient httpClient(CrawlerProperties properties) {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.fetch().connectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .version(HttpClient.Version.HTTP_2)
                .build();
    }
}
