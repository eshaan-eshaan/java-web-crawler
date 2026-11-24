package com.eshaan.crawler.security;

import com.eshaan.crawler.config.CrawlerProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Keeps strangers from starting crawls on a public deployment.
 *
 * <p>A crawler is a machine that sends requests to wherever it is told, so an open "start a crawl"
 * button on the internet is an invitation. When {@code crawler.security.api-key} is set (env var
 * {@code CRAWLER_API_KEY}), every request that <em>changes</em> something - anything but GET, HEAD
 * and OPTIONS - must carry the same value in an {@code X-API-Key} header. Reading (the dashboard,
 * search, the CSV report) stays open. With no key configured (local development) the filter does
 * nothing.
 *
 * <p>This is deliberately simple, demo-grade protection: one shared secret. The production answer
 * is real authentication (Spring Security with users or tokens).
 *
 * <p>The comparison takes the same time whether the key is almost right or completely wrong
 * ({@link MessageDigest#isEqual}), so an attacker cannot guess it one character at a time by
 * measuring response times.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class ApiKeyFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-API-Key";

    private static final Logger log = LoggerFactory.getLogger(ApiKeyFilter.class);
    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    private final byte[] expected;

    public ApiKeyFilter(CrawlerProperties properties) {
        String key = properties.security().apiKey();
        this.expected = key == null || key.isBlank() ? null : key.getBytes(StandardCharsets.UTF_8);
        if (expected == null) {
            log.warn("no crawler.security.api-key is set: anyone who can reach this server can start crawls");
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (expected == null || SAFE_METHODS.contains(request.getMethod())) {
            chain.doFilter(request, response);
            return;
        }
        String provided = request.getHeader(HEADER);
        if (provided != null && MessageDigest.isEqual(provided.getBytes(StandardCharsets.UTF_8), expected)) {
            chain.doFilter(request, response);
            return;
        }

        log.warn("refused {} {} from {}: missing or wrong {}", request.getMethod(), request.getRequestURI(),
                request.getRemoteAddr(), HEADER);
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setHeader("WWW-Authenticate", "ApiKey header=\"" + HEADER + "\"");
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        // Fixed text only - nothing from the request is echoed back.
        response.getWriter().write("{\"status\":401,\"error\":\"Unauthorized\","
                + "\"message\":\"a valid " + HEADER + " header is required for this request\","
                + "\"path\":\"" + jsonSafe(request.getRequestURI()) + "\",\"timestamp\":\"" + Instant.now() + "\"}");
    }

    /** Minimal JSON string escaping for the request path (which the caller controls). */
    private static String jsonSafe(String text) {
        StringBuilder out = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (c == '"' || c == '\\') {
                out.append('\\').append(c);
            } else if (c < 0x20 || c > 0x7E) {
                out.append(String.format("\\u%04x", (int) c));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}
