package com.eshaan.crawler.service;

import com.eshaan.crawler.config.CrawlerProperties;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Service;

/**
 * Fetches a single URL over HTTP.
 *
 * <p>Milestone 1: one request, no retries. Retry/backoff and per-domain circuit
 * breaking are added in milestone 3.
 */
@Service
public class FetchService {

    private final HttpClient httpClient;
    private final CrawlerProperties properties;

    public FetchService(HttpClient httpClient, CrawlerProperties properties) {
        this.httpClient = httpClient;
        this.properties = properties;
    }

    public FetchResult fetch(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(properties.fetch().requestTimeoutMs()))
                .header("User-Agent", properties.fetch().userAgent())
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        return new FetchResult(url, response.statusCode(), response.body(), Instant.now());
    }

    /** Outcome of a single fetch attempt. */
    public record FetchResult(String url, int statusCode, String body, Instant fetchedAt) {

        public boolean isSuccess() {
            return statusCode >= 200 && statusCode < 300;
        }
    }
}
