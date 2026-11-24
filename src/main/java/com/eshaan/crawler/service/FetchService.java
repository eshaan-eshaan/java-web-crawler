package com.eshaan.crawler.service;

import com.eshaan.crawler.config.CrawlerProperties;
import com.eshaan.crawler.politeness.Backoff;
import com.eshaan.crawler.politeness.CircuitBreaker;
import com.eshaan.crawler.service.FetchSkippedException.Reason;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javax.net.ssl.SSLException;
import org.springframework.stereotype.Service;

/**
 * Fetches one page <em>politely and resiliently</em>. {@link HttpFetcher} does the single HTTP
 * exchange; this class decides whether, when and how many times to make it.
 *
 * <p>For every attempt, in this order:
 * <ol>
 *   <li><b>Circuit breaker</b> - if the host has been failing repeatedly, give up immediately
 *       instead of waiting for another timeout.</li>
 *   <li><b>Pacing</b> - sleep until this host's next free slot (its {@code Crawl-delay}, or our
 *       default), without holding any HTTP permit.</li>
 *   <li><b>The request</b>, with a permit held only while it is on the wire.</li>
 *   <li><b>Verdict</b> - a timeout, connection failure, 5xx or 429 is <em>transient</em>: it is
 *       reported to the breaker and retried after an exponentially growing pause (honouring the
 *       server's {@code Retry-After}), up to a maximum number of attempts. A 404 or 403 is
 *       <em>permanent</em> - the host is healthy, the page just is not there - so it is never
 *       retried and never counts against the host.</li>
 * </ol>
 *
 * Redirects are followed here, hop by hop, so that every hop passes the SSRF guard (inside
 * {@link HttpFetcher}) and robots.txt.
 */
@Service
public class FetchService {

    /** Statuses that mean "try again later" rather than "this will never work". */
    private static final Set<Integer> TRANSIENT_STATUSES = Set.of(408, 429, 500, 502, 503, 504);

    /** How often a sleeping worker looks up to see whether its crawl was cancelled. */
    private static final long WAKE_EVERY_MS = 200;

    private final HttpFetcher http;
    private final RobotsService robots;
    private final RateLimiterService limiter;
    private final CircuitBreakerService breakers;
    private final DomainStateService domainStates;
    private final CrawlerProperties properties;

    public FetchService(HttpFetcher http, RobotsService robots, RateLimiterService limiter,
                        CircuitBreakerService breakers, DomainStateService domainStates,
                        CrawlerProperties properties) {
        this.http = http;
        this.robots = robots;
        this.limiter = limiter;
        this.breakers = breakers;
        this.domainStates = domainStates;
        this.properties = properties;
    }

    /**
     * Outcome of fetching a URL.
     *
     * @param url         the URL that was requested (what the crawler dedups on)
     * @param finalUrl    where redirects ended up (what relative links must be resolved against)
     * @param body        the page text; null when the answer was not a success or not HTML
     * @param bodySkipped the server said it was not HTML, so the body was never downloaded
     * @param truncated   the page was larger than the size cap and was cut off
     * @param attempts    requests made in total (1 = no retry was needed)
     */
    public record FetchResult(String url, String finalUrl, int statusCode, String contentType, String body,
                              boolean bodySkipped, boolean truncated, int attempts, Instant fetchedAt) {

        public boolean isSuccess() {
            return statusCode >= 200 && statusCode < 300;
        }
    }

    private record Attempt(HttpFetcher.Response response, int attempts) {
    }

    /**
     * The caller has already checked robots.txt for {@code url} itself; redirect targets are
     * checked here.
     *
     * @param stopped tells the fetch that the crawl was cancelled, so waits can end early
     * @throws FetchSkippedException if robots.txt, an open circuit or a cancelled crawl stopped the fetch
     * @throws UrlRejectedException  if the URL, or a redirect target, fails the SSRF guard
     * @throws IOException           if every attempt failed, or after too many redirects
     */
    public FetchResult fetch(String url, BooleanSupplier stopped) throws IOException, InterruptedException {
        String current = url;
        int attempts = 0;
        for (int hop = 0; hop <= properties.fetch().maxRedirects(); hop++) {
            if (hop > 0 && robots.check(current) != RobotsService.Verdict.ALLOWED) {
                throw new FetchSkippedException(Reason.ROBOTS, "redirect target not allowed by robots.txt: " + current);
            }
            Attempt attempt = fetchWithRetry(current, stopped);
            attempts += attempt.attempts();
            HttpFetcher.Response response = attempt.response();
            if (response.isRedirect()) {
                current = HttpFetcher.resolve(current, response.location());
                continue;
            }
            String body = response.isSuccess() && !response.bodySkipped() ? response.text() : null;
            return new FetchResult(url, current, response.status(), response.contentType(), body,
                    response.bodySkipped(), response.truncated(), attempts, Instant.now());
        }
        throw new IOException("too many redirects starting at " + url);
    }

    private Attempt fetchWithRetry(String url, BooleanSupplier stopped) throws IOException, InterruptedException {
        String host = LinkExtractorService.authorityOf(url);
        CrawlerProperties.Retry retry = properties.retry();
        int maxAttempts = Math.max(1, retry.maxAttempts());

        IOException lastFailure = null;
        HttpFetcher.Response lastResponse = null;
        int made = 0;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            if (stopped.getAsBoolean()) {
                throw new FetchSkippedException(Reason.STOPPED, "crawl stopped before fetching " + url);
            }
            // A dead host is skipped instantly: no point queueing for a politeness slot just to be refused.
            if (breakers.wouldRefuse(host)) {
                if (attempt == 1) {
                    throw new FetchSkippedException(Reason.CIRCUIT_OPEN, "circuit open for " + host);
                }
                break;      // our own failures just opened the circuit: stop hammering the host
            }

            // Wait for this host's slot first, THEN ask the breaker: the circuit may have tripped
            // while we slept, and the decision must be made as close to sending as possible.
            if (!limiter.awaitSlot(host, robots.effectiveDelayMs(url), stopped)) {
                throw new FetchSkippedException(Reason.STOPPED, "crawl stopped while waiting to fetch " + url);
            }
            Optional<CircuitBreaker.Permit> permit = breakers.tryAcquire(host);
            if (permit.isEmpty()) {
                if (attempt == 1) {
                    throw new FetchSkippedException(Reason.CIRCUIT_OPEN, "circuit open for " + host);
                }
                break;
            }

            HttpFetcher.Response response;
            try {
                domainStates.touchFetched(host);
                made++;
                response = http.fetchOnce(url, true, properties.fetch().maxBodyBytes());
            } catch (IOException e) {
                permit.get().failure();
                lastFailure = e;
                lastResponse = null;
                if (!isRetryable(e) || attempt == maxAttempts) {
                    throw e;
                }
                pause(backoffMs(attempt, null), stopped);
                continue;
            } catch (InterruptedException | RuntimeException e) {
                permit.get().release();                     // the request never gave a verdict on the host
                throw e;
            }

            lastResponse = response;
            lastFailure = null;
            if (TRANSIENT_STATUSES.contains(response.status())) {
                permit.get().failure();
                if (attempt == maxAttempts) {
                    return new Attempt(response, made);     // out of attempts: hand back the error page
                }
                pause(backoffMs(attempt, response.retryAfter()), stopped);
                continue;
            }
            permit.get().success();
            return new Attempt(response, made);
        }

        // The loop only ends early when the circuit opened between two of our own attempts.
        if (lastResponse != null) {
            return new Attempt(lastResponse, made);
        }
        throw lastFailure != null ? lastFailure : new IOException("circuit opened while retrying " + url);
    }

    /** A broken certificate will not fix itself on the second try; everything else might. */
    private static boolean isRetryable(IOException e) {
        return !(e instanceof SSLException);
    }

    private long backoffMs(int failedAttempts, Duration retryAfter) {
        CrawlerProperties.Retry retry = properties.retry();
        long pause = Backoff.delayMs(failedAttempts, retry.baseBackoffMs(), retry.maxBackoffMs(),
                0.25, ThreadLocalRandom.current());
        if (retryAfter != null) {
            // The server asked for a specific wait: honour it, but never for longer than our ceiling.
            pause = Math.max(pause, Math.min(retryAfter.toMillis(), retry.maxBackoffMs()));
        }
        return pause;
    }

    private static void pause(long ms, BooleanSupplier stopped) throws InterruptedException {
        long remaining = ms;
        while (remaining > 0) {
            if (stopped.getAsBoolean()) {
                throw new FetchSkippedException(Reason.STOPPED, "crawl stopped during a retry pause");
            }
            long chunk = Math.min(remaining, WAKE_EVERY_MS);
            TimeUnit.MILLISECONDS.sleep(chunk);
            remaining -= chunk;
        }
    }
}
