package com.eshaan.crawler.service;

import com.eshaan.crawler.config.CrawlerProperties;
import com.eshaan.crawler.politeness.SitemapParser;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.zip.GZIPInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Finds a site's pages through its sitemaps instead of by clicking links.
 *
 * <p>robots.txt can announce sitemaps ({@code Sitemap: https://site/sitemap.xml}). A sitemap is
 * the owner's own list of their pages, often with a last-modified date. Reading it gives the crawl
 * pages that no link points to, and lets it spend a limited page budget on the
 * <em>most recently changed</em> pages first.
 *
 * <p>Everything here is best-effort: a missing, broken, oversized or hostile sitemap is logged and
 * skipped, and the crawl carries on with ordinary link discovery. Limits protect us from the
 * sitemap itself: a cap on files and URLs, a size cap on every download, and a cap on what a
 * gzipped sitemap may expand to (a "zip bomb" would otherwise exhaust memory).
 */
@Service
public class SitemapService {

    private static final Logger log = LoggerFactory.getLogger(SitemapService.class);

    /** A sitemap index may point at more indexes, but we only follow it this deep. */
    private static final int MAX_INDEX_DEPTH = 2;

    /** A page found in a sitemap. {@code lastmod} is null when the sitemap did not say. */
    public record Candidate(String url, Instant lastmod) {
    }

    private record Pending(String url, int depth) {
    }

    private final HttpFetcher http;
    private final RobotsService robots;
    private final CrawlerProperties properties;

    public SitemapService(HttpFetcher http, RobotsService robots, CrawlerProperties properties) {
        this.http = http;
        this.robots = robots;
        this.properties = properties;
    }

    /**
     * The pages listed in the sitemaps that {@code siteUrl}'s robots.txt declares, newest first.
     *
     * @param stopped lets a cancelled crawl abandon the work early
     * @return at most {@code sitemapMaxUrls} candidates; empty when the site declares no sitemap
     */
    public List<Candidate> discover(String siteUrl, BooleanSupplier stopped) throws InterruptedException {
        CrawlerProperties.Politeness settings = properties.politeness();
        List<String> declared = robots.sitemapsFor(siteUrl);
        if (declared.isEmpty()) {
            return List.of();
        }

        Deque<Pending> queue = new ArrayDeque<>();
        declared.forEach(url -> queue.add(new Pending(url, 0)));
        Set<String> visited = new HashSet<>();
        // Remember the freshest date seen per URL; LinkedHashMap keeps file order for ties.
        Map<String, Instant> found = new LinkedHashMap<>();
        // Read more than we will offer, so that "newest first" is judged over the whole site.
        int collectLimit = Math.max(settings.sitemapMaxUrls(), settings.sitemapMaxUrls() * 10);
        int files = 0;

        while (!queue.isEmpty() && files < settings.sitemapMaxFiles() && found.size() < collectLimit
                && !stopped.getAsBoolean()) {
            Pending next = queue.poll();
            if (!visited.add(next.url())) {
                continue;
            }
            files++;
            String xml = download(next.url());
            if (xml == null) {
                continue;
            }
            SitemapParser.Parsed parsed = SitemapParser.parse(xml);
            for (SitemapParser.Entry entry : parsed.entries()) {
                if (parsed.index()) {
                    if (next.depth() < MAX_INDEX_DEPTH) {
                        queue.add(new Pending(entry.loc(), next.depth() + 1));
                    }
                } else {
                    String url = LinkExtractorService.normalize(entry.loc());
                    if (url != null) {
                        found.merge(url, entry.lastmod() == null ? Instant.MIN : entry.lastmod(),
                                (a, b) -> a.isAfter(b) ? a : b);
                    }
                }
            }
        }

        List<Candidate> candidates = new ArrayList<>();
        found.forEach((url, lastmod) -> candidates.add(new Candidate(url, lastmod.equals(Instant.MIN) ? null : lastmod)));
        candidates.sort(Comparator.comparing(Candidate::lastmod, Comparator.nullsLast(Comparator.reverseOrder())));
        List<Candidate> result = candidates.size() > settings.sitemapMaxUrls()
                ? List.copyOf(candidates.subList(0, settings.sitemapMaxUrls()))
                : List.copyOf(candidates);
        log.info("sitemaps of {}: {} file(s) read, {} page(s) offered", LinkExtractorService.authorityOf(siteUrl),
                files, result.size());
        return result;
    }

    /** Downloads one sitemap as text (unzipping it if needed); null if it cannot be used. */
    private String download(String url) throws InterruptedException {
        int cap = properties.politeness().sitemapMaxBytes();
        try {
            HttpFetcher.Response response = http.fetchFollowingRedirects(url, cap);
            if (!response.isSuccess()) {
                log.warn("sitemap {} answered HTTP {}", url, response.status());
                return null;
            }
            if (response.truncated()) {
                log.warn("sitemap {} is larger than {} bytes and was cut off; reading what arrived", url, cap);
            }
            byte[] body = response.body();
            if (isGzip(body)) {
                body = gunzip(body, cap * 2L);
                if (body == null) {
                    log.warn("sitemap {} expands to more than {} bytes: ignored", url, cap * 2L);
                    return null;
                }
                return new String(body, java.nio.charset.StandardCharsets.UTF_8);
            }
            return response.text();
        } catch (IOException | RuntimeException e) {
            log.warn("sitemap {} could not be read: {}", url, e.toString());
            return null;
        }
    }

    private static boolean isGzip(byte[] body) {
        return body.length > 2 && (body[0] & 0xFF) == 0x1F && (body[1] & 0xFF) == 0x8B;
    }

    /** Decompresses, refusing anything that expands beyond {@code limit} bytes. */
    private static byte[] gunzip(byte[] compressed, long limit) throws IOException {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
            byte[] out = in.readNBytes((int) Math.min(Integer.MAX_VALUE - 8, limit + 1));
            return out.length > limit ? null : out;
        }
    }
}
