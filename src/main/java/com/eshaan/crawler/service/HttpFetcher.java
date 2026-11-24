package com.eshaan.crawler.service;

import com.eshaan.crawler.config.CrawlerProperties;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * The lowest layer of fetching: ONE HTTP exchange, with the safety rules that every request needs
 * whatever the page is for. No retries, no politeness - those belong to {@link FetchService}.
 *
 * <ul>
 *   <li><b>Concurrency cap.</b> A permit from the global in-flight {@link Semaphore} is held for
 *       exactly as long as the request is on the wire, so "max 50 in flight" is literally true.</li>
 *   <li><b>SSRF guard.</b> The URL passes {@link UrlGuard} every time, redirects included.</li>
 *   <li><b>Size cap.</b> The body is read as a stream and cut off at a limit; a hostile or buggy
 *       server cannot make us buffer gigabytes.</li>
 *   <li><b>Content-type guard.</b> For pages we only want HTML: if the server announces anything
 *       else (a PDF, an image, a video) the body is never downloaded.</li>
 *   <li><b>Total time limit.</b> The JDK's request timeout only covers the wait for the first
 *       bytes. A server that then dribbles the body out one byte a minute would hold a worker
 *       for ever, so a watchdog closes the stream when the whole exchange takes too long.</li>
 * </ul>
 *
 * Redirects are never followed by the HTTP client itself: the callers follow them so each hop
 * can be checked (a public page must not be able to bounce us onto an internal address).
 */
@Service
public class HttpFetcher {

    private static final Set<Integer> REDIRECT_STATUSES = Set.of(301, 302, 303, 307, 308);
    private static final Pattern META_CHARSET =
            Pattern.compile("(?i)<meta[^>]+charset\\s*=\\s*[\"']?\\s*([a-z0-9_\\-:.]+)");
    private static final String ACCEPT_PAGES = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.5";
    private static final String ACCEPT_ANY = "*/*";

    /**
     * What came back from one exchange.
     *
     * @param location    the {@code Location} header, for redirects
     * @param contentType the media type without parameters, lower-case (e.g. {@code text/html}); null if absent
     * @param body        up to the size cap; empty for non-2xx answers and skipped bodies
     * @param truncated   the body was longer than the cap and was cut off
     * @param bodySkipped the body was deliberately not downloaded (not HTML)
     * @param retryAfter  the server's {@code Retry-After} request, if any
     */
    public record Response(String url, int status, String location, String contentType, Charset charset,
                           byte[] body, boolean truncated, boolean bodySkipped, Duration retryAfter) {

        public boolean isSuccess() {
            return status >= 200 && status < 300;
        }

        public boolean isRedirect() {
            return REDIRECT_STATUSES.contains(status) && location != null;
        }

        /** The body as text, using the declared charset, else the one named in a {@code <meta>} tag, else UTF-8. */
        public String text() {
            return decode(body, charset);
        }
    }

    private final HttpClient httpClient;
    private final CrawlerProperties properties;
    private final UrlGuard urlGuard;
    private final Semaphore httpPermits;
    private final ScheduledExecutorService watchdog;

    public HttpFetcher(HttpClient httpClient,
                       CrawlerProperties properties,
                       UrlGuard urlGuard,
                       @Qualifier("httpPermits") Semaphore httpPermits,
                       @Qualifier("fetchWatchdog") ScheduledExecutorService watchdog) {
        this.httpClient = httpClient;
        this.properties = properties;
        this.urlGuard = urlGuard;
        this.httpPermits = httpPermits;
        this.watchdog = watchdog;
    }

    /**
     * One request, no redirect following.
     *
     * @param htmlOnly true for pages (non-HTML bodies are not downloaded); false for robots.txt,
     *                 sitemaps and other machine-readable files
     * @param maxBytes body size cap
     * @throws UrlRejectedException if the URL fails the SSRF guard
     * @throws IOException          on network failure, timeout, or a body that took too long
     */
    public Response fetchOnce(String url, boolean htmlOnly, int maxBytes) throws IOException, InterruptedException {
        urlGuard.check(url);

        CrawlerProperties.Fetch settings = properties.fetch();
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(settings.requestTimeoutMs()))
                .header("User-Agent", settings.userAgent())
                .header("Accept", htmlOnly ? ACCEPT_PAGES : ACCEPT_ANY)
                .GET()
                .build();

        httpPermits.acquire();                      // held only while the request is actually on the wire
        try {
            HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            InputStream stream = response.body();
            AtomicBoolean timedOut = new AtomicBoolean();
            ScheduledFuture<?> deadline = watchdog.schedule(() -> {
                timedOut.set(true);
                closeQuietly(stream);               // unblocks a read() that is waiting on a stalled server
            }, settings.totalTimeoutMs(), TimeUnit.MILLISECONDS);
            try (stream) {
                return readResponse(url, response, stream, htmlOnly, maxBytes);
            } catch (IOException e) {
                if (timedOut.get()) {
                    throw new HttpTimeoutException("response not finished within " + settings.totalTimeoutMs() + " ms");
                }
                throw e;
            } finally {
                deadline.cancel(false);
            }
        } finally {
            httpPermits.release();
        }
    }

    /**
     * A request that follows redirects itself (each hop re-checked by the guard). For fetching
     * machine files such as robots.txt and sitemaps, where politeness is handled by the caller.
     */
    public Response fetchFollowingRedirects(String url, int maxBytes) throws IOException, InterruptedException {
        String current = url;
        for (int hop = 0; hop <= properties.fetch().maxRedirects(); hop++) {
            Response response = fetchOnce(current, false, maxBytes);
            if (!response.isRedirect()) {
                return response;
            }
            current = resolve(current, response.location());
        }
        throw new IOException("too many redirects starting at " + url);
    }

    /** Resolves a {@code Location} header against the URL that produced it, to a canonical http(s) URL. */
    static String resolve(String base, String location) {
        String resolved;
        try {
            resolved = URI.create(base).resolve(location.trim()).toString();
        } catch (IllegalArgumentException e) {
            throw new UrlRejectedException("redirect to an invalid URL: " + location);
        }
        String normalized = LinkExtractorService.normalize(resolved);
        if (normalized == null) {
            throw new UrlRejectedException("redirect to a non-http(s) URL: " + location);
        }
        return normalized;
    }

    private Response readResponse(String url, HttpResponse<InputStream> response, InputStream stream,
                                  boolean htmlOnly, int maxBytes) throws IOException {
        int status = response.statusCode();
        String contentTypeHeader = response.headers().firstValue("Content-Type").orElse(null);
        String mediaType = mediaType(contentTypeHeader);
        Charset charset = charsetOf(contentTypeHeader);
        String location = response.headers().firstValue("Location").orElse(null);
        Duration retryAfter = parseRetryAfter(response.headers().firstValue("Retry-After").orElse(null), Instant.now());

        boolean success = status >= 200 && status < 300;
        if (!success) {
            // Nothing in an error page or redirect body is of use to us: do not even read it.
            return new Response(url, status, location, mediaType, charset, new byte[0], false, false, retryAfter);
        }
        if (htmlOnly && mediaType != null && !isHtml(mediaType)) {
            return new Response(url, status, null, mediaType, charset, new byte[0], false, true, retryAfter);
        }

        byte[] body = stream.readNBytes(maxBytes + 1);
        boolean truncated = body.length > maxBytes;
        if (truncated) {
            body = java.util.Arrays.copyOf(body, maxBytes);
        }
        return new Response(url, status, null, mediaType, charset, body, truncated, false, retryAfter);
    }

    // ------------------------------------------------------------------ helpers

    static boolean isHtml(String mediaType) {
        return mediaType.equals("text/html") || mediaType.equals("application/xhtml+xml");
    }

    static String mediaType(String contentTypeHeader) {
        if (contentTypeHeader == null || contentTypeHeader.isBlank()) {
            return null;
        }
        return contentTypeHeader.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
    }

    /** The {@code charset=} parameter of a Content-Type header, or null if absent or unknown. */
    static Charset charsetOf(String contentTypeHeader) {
        if (contentTypeHeader == null) {
            return null;
        }
        for (String part : contentTypeHeader.split(";")) {
            String p = part.trim();
            if (p.regionMatches(true, 0, "charset=", 0, 8)) {
                String name = p.substring(8).trim().replace("\"", "").replace("'", "");
                try {
                    return Charset.forName(name);
                } catch (IllegalArgumentException e) {
                    return null;
                }
            }
        }
        return null;
    }

    static String decode(byte[] body, Charset declared) {
        if (body == null || body.length == 0) {
            return "";
        }
        Charset charset = declared;
        if (charset == null) {
            // No charset in the header: look for <meta charset=...> in the first kilobyte.
            String head = new String(body, 0, Math.min(body.length, 1024), StandardCharsets.ISO_8859_1);
            Matcher m = META_CHARSET.matcher(head);
            if (m.find()) {
                try {
                    charset = Charset.forName(m.group(1));
                } catch (IllegalArgumentException ignored) {
                    // unknown name: fall back to UTF-8
                }
            }
        }
        String text = new String(body, charset == null ? StandardCharsets.UTF_8 : charset);
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    /** {@code Retry-After} is either a number of seconds or an HTTP date. Null when absent or unreadable. */
    static Duration parseRetryAfter(String value, Instant now) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String v = value.trim();
        try {
            return Duration.ofSeconds(Math.max(0, Long.parseLong(v)));
        } catch (NumberFormatException ignored) {
            // maybe a date
        }
        try {
            Instant when = ZonedDateTime.parse(v, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            return when.isAfter(now) ? Duration.between(now, when) : Duration.ZERO;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void closeQuietly(InputStream stream) {
        try {
            stream.close();
        } catch (IOException ignored) {
            // nothing useful to do
        }
    }
}
