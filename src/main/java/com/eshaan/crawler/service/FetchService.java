package com.eshaan.crawler.service;

import com.eshaan.crawler.config.CrawlerProperties;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Fetches a single URL over HTTP.
 *
 * <p>Redirects are followed here rather than by the HTTP client, so that every hop passes the
 * {@link UrlGuard}: a public page must not be able to redirect the crawler onto an internal
 * address. Retry/backoff and per-domain circuit breaking arrive in milestone 3.
 */
@Service
public class FetchService {

    private static final Set<Integer> REDIRECT_STATUSES = Set.of(301, 302, 303, 307, 308);

    private final HttpClient httpClient;
    private final CrawlerProperties properties;
    private final UrlGuard urlGuard;

    public FetchService(HttpClient httpClient, CrawlerProperties properties, UrlGuard urlGuard) {
        this.httpClient = httpClient;
        this.properties = properties;
        this.urlGuard = urlGuard;
    }

    /**
     * @throws UrlRejectedException if the URL, or any redirect target, fails the guard
     * @throws IOException          on network failure or too many redirects
     */
    public FetchResult fetch(String url) throws IOException, InterruptedException {
        String current = url;
        for (int hop = 0; hop <= properties.fetch().maxRedirects(); hop++) {
            urlGuard.check(current);

            HttpRequest request = HttpRequest.newBuilder(URI.create(current))
                    .timeout(Duration.ofMillis(properties.fetch().requestTimeoutMs()))
                    .header("User-Agent", properties.fetch().userAgent())
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();

            String location = REDIRECT_STATUSES.contains(status)
                    ? response.headers().firstValue("Location").orElse(null)
                    : null;
            if (location == null) {
                return new FetchResult(url, current, status, response.body(), Instant.now());
            }
            current = URI.create(current).resolve(location).toString();
        }
        throw new IOException("too many redirects starting at " + url);
    }

    /**
     * Outcome of a fetch.
     *
     * @param url      the URL that was requested (what the crawler dedups on)
     * @param finalUrl where redirects ended up (what relative links must be resolved against)
     */
    public record FetchResult(String url, String finalUrl, int statusCode, String body, Instant fetchedAt) {

        public boolean isSuccess() {
            return statusCode >= 200 && statusCode < 300;
        }
    }
}
