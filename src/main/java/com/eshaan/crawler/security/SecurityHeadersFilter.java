package com.eshaan.crawler.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Adds the standard browser-side protections to every response.
 *
 * <p>The crawler stores and shows text written by strangers (any website it visits), so the
 * dashboard assumes that text may be hostile. The first defence is in the code: it only ever
 * writes such text with {@code textContent}, never as HTML. This filter is the second, independent
 * defence - if a mistake ever let markup through, the browser would still refuse to run it:
 * <ul>
 *   <li><b>Content-Security-Policy</b>: scripts and styles may only come from this server's own
 *       files; inline scripts, inline event handlers, {@code eval} and third-party code are blocked,
 *       and the page may not be framed by another site.</li>
 *   <li><b>X-Content-Type-Options: nosniff</b>: the browser must believe the declared type.</li>
 *   <li><b>Referrer-Policy / Permissions-Policy</b>: no leaking of URLs, no camera or location.</li>
 * </ul>
 * API responses are also marked uncacheable so a dashboard never shows stale job status.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SecurityHeadersFilter extends OncePerRequestFilter {

    static final String CONTENT_SECURITY_POLICY = "default-src 'none'; script-src 'self'; style-src 'self'; "
            + "img-src 'self' data:; connect-src 'self'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader("Content-Security-Policy", CONTENT_SECURITY_POLICY);
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Permissions-Policy", "camera=(), microphone=(), geolocation=()");
        if (isApi(request.getRequestURI())) {
            response.setHeader("Cache-Control", "no-store");
        }
        chain.doFilter(request, response);
    }

    private static boolean isApi(String path) {
        return path.startsWith("/crawls") || path.startsWith("/pages") || path.startsWith("/domains")
                || path.startsWith("/actuator");
    }
}
