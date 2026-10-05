package com.eshaan.crawler.config;

import com.eshaan.crawler.service.UrlGuard;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Beans for fetching. Per the project spec we deliberately use the JDK {@link HttpClient}
 * and no third-party HTTP library.
 */
@Configuration
public class HttpClientConfig {

    /**
     * Redirects are NOT followed by the client: {@code FetchService} follows them itself so
     * every hop can be re-checked by the {@link UrlGuard} (a public URL must not be able to
     * bounce the crawler onto an internal address).
     */
    @Bean
    HttpClient httpClient(CrawlerProperties properties) {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.fetch().connectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_2)
                .build();
    }

    @Bean
    UrlGuard urlGuard(CrawlerProperties properties) {
        return new UrlGuard(properties.engine().allowPrivateAddresses());
    }
}
