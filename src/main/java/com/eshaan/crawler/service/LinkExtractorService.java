package com.eshaan.crawler.service;

import com.eshaan.crawler.config.CrawlerProperties;
import com.eshaan.crawler.entity.DomainScope;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Service;

/**
 * Finds the links on a page and turns them into one canonical form, so that
 * {@code HTTP://Example.com:80/a/../b#top} and {@code http://example.com/b} are recognised
 * as the same page by the frontier's "already seen" check.
 */
@Service
public class LinkExtractorService {

    private final int maxLinksPerPage;

    public LinkExtractorService(CrawlerProperties properties) {
        this.maxLinksPerPage = properties.engine().maxLinksPerPage();
    }

    /**
     * @param html    the page source
     * @param baseUrl the page's own URL, used to resolve relative links
     * @return distinct, normalised http(s) links in document order, excluding the page itself
     */
    public List<String> extract(String html, String baseUrl) {
        // Parsed separately from the content extractor, which deletes nav/header/footer
        // elements and would otherwise take their links with it.
        Document document = Jsoup.parse(html, baseUrl);
        String self = normalize(baseUrl);

        Set<String> links = new LinkedHashSet<>();
        for (Element anchor : document.select("a[href]")) {
            String link = normalize(anchor.attr("abs:href"));
            if (link != null && !link.equals(self)) {
                links.add(link);
                if (links.size() >= maxLinksPerPage) {
                    break;
                }
            }
        }
        return List.copyOf(links);
    }

    /**
     * Canonical form of an absolute http(s) URL: lower-case scheme and host, default port
     * dropped, {@code ./..} segments resolved, fragment dropped, empty path becomes {@code /}.
     *
     * @return the canonical URL, or {@code null} if it is not a usable absolute http(s) URL
     */
    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        URI uri;
        try {
            uri = new URI(raw.trim());
        } catch (URISyntaxException e) {
            return null;
        }
        String scheme = uri.getScheme() == null ? null : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            return null;
        }
        String host = uri.getHost();
        if (host == null) {
            return null;
        }
        int port = uri.getPort();
        if ((port == 80 && "http".equals(scheme)) || (port == 443 && "https".equals(scheme))) {
            port = -1;
        }
        String path = uri.normalize().getRawPath();
        if (path == null || path.isEmpty()) {
            path = "/";
        }

        StringBuilder canonical = new StringBuilder(scheme).append("://").append(host.toLowerCase(Locale.ROOT));
        if (port != -1) {
            canonical.append(':').append(port);
        }
        canonical.append(path);
        if (uri.getRawQuery() != null) {
            canonical.append('?').append(uri.getRawQuery());
        }
        return canonical.toString();
    }

    /** Host part of a (normalised) URL, or null. */
    public static String hostOf(String url) {
        try {
            String host = new URI(url).getHost();
            return host == null ? null : host.toLowerCase(Locale.ROOT);
        } catch (URISyntaxException e) {
            return null;
        }
    }

    /**
     * Host plus {@code :port} when the port is not the scheme's default - the unit that robots.txt,
     * pacing and the circuit breaker all work in (two ports on one machine are two different sites).
     * Falls back to the raw text for URLs that cannot be parsed, so callers always get a usable key.
     */
    public static String authorityOf(String url) {
        try {
            URI uri = new URI(url);
            String host = uri.getHost();
            if (host == null) {
                return url;
            }
            int port = uri.getPort();
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            boolean defaultPort = port == -1 || (port == 80 && scheme.equals("http")) || (port == 443 && scheme.equals("https"));
            return host.toLowerCase(Locale.ROOT) + (defaultPort ? "" : ":" + port);
        } catch (URISyntaxException e) {
            return url;
        }
    }

    /** Path plus {@code ?query} of a URL, which is what robots.txt rules are matched against. */
    public static String pathAndQueryOf(String url) {
        try {
            URI uri = new URI(url);
            String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
            return uri.getRawQuery() == null ? path : path + "?" + uri.getRawQuery();
        } catch (URISyntaxException e) {
            return "/";
        }
    }

    /**
     * Should the crawler follow {@code url}, given the hosts it started from?
     *
     * <p>{@code SUBDOMAINS} treats {@code www.example.com} and {@code example.com} as the same
     * site and accepts any {@code *.example.com}. Without a public-suffix list this is an
     * approximation (it would treat {@code co.uk} as one site), which is fine at this scale.
     */
    public static boolean inScope(String url, Set<String> seedHosts, DomainScope scope) {
        if (scope == DomainScope.ANY) {
            return true;
        }
        String host = hostOf(url);
        if (host == null) {
            return false;
        }
        for (String seed : seedHosts) {
            if (host.equals(seed)) {
                return true;
            }
            if (scope == DomainScope.SUBDOMAINS) {
                String base = seed.startsWith("www.") ? seed.substring(4) : seed;
                if (host.equals(base) || host.endsWith("." + base)) {
                    return true;
                }
            }
        }
        return false;
    }
}
