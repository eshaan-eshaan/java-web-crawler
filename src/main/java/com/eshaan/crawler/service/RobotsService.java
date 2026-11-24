package com.eshaan.crawler.service;

import com.eshaan.crawler.config.CrawlerProperties;
import com.eshaan.crawler.entity.DomainState;
import com.eshaan.crawler.politeness.RobotsRules;
import com.eshaan.crawler.politeness.RobotsTxt;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Fetches, caches and applies each website's robots.txt.
 *
 * <h2>What a missing or broken file means (RFC 9309)</h2>
 * <ul>
 *   <li><b>Found</b> (2xx): obey it.</li>
 *   <li><b>Not found</b> (404 and other 4xx): the site has no rules, everything is allowed.</li>
 *   <li><b>Unreachable</b> (5xx, timeout, network error): we cannot know what the owner wants, so
 *       we assume the strictest answer - fetch nothing from that site - and ask again a minute
 *       later. Better to skip a crawl than to ignore a rule we failed to read.</li>
 * </ul>
 *
 * <h2>Caching</h2>
 * Rules are kept in memory for 24 hours and mirrored in {@code domain_state}, so a restart does
 * not refetch every site. When fifty workers hit a new site at the same moment, exactly ONE of
 * them fetches robots.txt and the others wait for its answer (no thundering herd).
 */
@Service
public class RobotsService {

    private static final Logger log = LoggerFactory.getLogger(RobotsService.class);

    /** RFC 9309: a crawler must read at least the first 500 KiB of a robots.txt. */
    private static final int ROBOTS_MAX_BYTES = 512 * 1024;

    private static final String OK = "OK";
    private static final String NOT_FOUND = "NOT_FOUND";
    private static final String UNREACHABLE = "UNREACHABLE";

    /** The decision for one URL. {@code UNAVAILABLE} = robots.txt could not be read, so nothing is allowed. */
    public enum Verdict { ALLOWED, DISALLOWED, UNAVAILABLE }

    private record Entry(RobotsRules rules, List<String> sitemaps, String status, Instant expiresAt) {
    }

    private final HttpFetcher http;
    private final DomainStateService domainStates;
    private final CrawlerProperties properties;
    private final String agentName;

    private final ConcurrentHashMap<String, Entry> cache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CompletableFuture<Entry>> loading = new ConcurrentHashMap<>();

    public RobotsService(HttpFetcher http, DomainStateService domainStates, CrawlerProperties properties) {
        this.http = http;
        this.domainStates = domainStates;
        this.properties = properties;
        // robots.txt names crawlers by their product token: "EshaanCrawler/0.1 (...)" -> "EshaanCrawler"
        this.agentName = properties.fetch().userAgent().split("[/\\s]", 2)[0];
    }

    /** May this crawler fetch {@code url}? */
    public Verdict check(String url) throws InterruptedException {
        if (!properties.politeness().respectRobots()) {
            return Verdict.ALLOWED;
        }
        Entry entry = entryFor(url);
        if (entry.rules().isAllowed(LinkExtractorService.pathAndQueryOf(url))) {
            return Verdict.ALLOWED;
        }
        return UNREACHABLE.equals(entry.status()) ? Verdict.UNAVAILABLE : Verdict.DISALLOWED;
    }

    /**
     * The pause to keep between two requests to this URL's host: our default, raised to the
     * site's own {@code Crawl-delay} if that is longer, but never beyond the configured ceiling
     * (a site cannot stall us for a day by asking for it).
     */
    public long effectiveDelayMs(String url) throws InterruptedException {
        CrawlerProperties.Politeness settings = properties.politeness();
        long delay = settings.defaultDelayMs();
        if (settings.respectRobots()) {
            OptionalDouble requested = entryFor(url).rules().crawlDelaySeconds();
            if (requested.isPresent()) {
                delay = Math.max(delay, Math.round(requested.getAsDouble() * 1000));
            }
        }
        return Math.min(delay, Math.max(settings.maxCrawlDelayMs(), settings.defaultDelayMs()));
    }

    /** The {@code Sitemap:} URLs declared in this URL's host's robots.txt. */
    public List<String> sitemapsFor(String url) throws InterruptedException {
        return properties.politeness().respectRobots() ? entryFor(url).sitemaps() : List.of();
    }

    /** Forgets every cached rule (used by tests). */
    public void clearCache() {
        cache.clear();
        loading.clear();
    }

    // ------------------------------------------------------------------ loading

    private Entry entryFor(String url) throws InterruptedException {
        String authority = LinkExtractorService.authorityOf(url);
        Entry cached = cache.get(authority);
        if (cached != null && Instant.now().isBefore(cached.expiresAt())) {
            return cached;
        }

        CompletableFuture<Entry> mine = new CompletableFuture<>();
        CompletableFuture<Entry> inProgress = loading.putIfAbsent(authority, mine);
        if (inProgress != null) {
            return awaitOther(inProgress);                  // someone else is already fetching it
        }
        try {
            Entry loaded = load(authority, url);
            cache.put(authority, loaded);
            mine.complete(loaded);
            return loaded;
        } catch (InterruptedException e) {
            mine.complete(unreachable());                   // waiters get the cautious answer; nothing is cached
            throw e;
        } finally {
            loading.remove(authority, mine);
        }
    }

    private Entry awaitOther(CompletableFuture<Entry> other) throws InterruptedException {
        try {
            return other.get();
        } catch (ExecutionException e) {
            return unreachable();
        }
    }

    private Entry load(String authority, String url) throws InterruptedException {
        CrawlerProperties.Politeness settings = properties.politeness();
        Duration ttl = Duration.ofHours(settings.robotsTtlHours());

        // 1. A copy saved earlier (possibly before a restart) that is still fresh?
        Optional<DomainState> stored = domainStates.find(authority);
        if (stored.isPresent() && isFresh(stored.get(), ttl)) {
            DomainState state = stored.get();
            Instant expires = state.getRobotsFetchedAt().plus(ttl);
            if (NOT_FOUND.equals(state.getRobotsStatus())) {
                return new Entry(RobotsRules.ALLOW_ALL, List.of(), NOT_FOUND, expires);
            }
            RobotsTxt txt = RobotsTxt.parse(state.getCachedRobotsRules());
            return new Entry(txt.rulesFor(agentName), txt.sitemaps(), OK, expires);
        }

        // 2. Ask the website.
        String robotsUrl = URI.create(url).getScheme() + "://" + authority + "/robots.txt";
        try {
            HttpFetcher.Response response = http.fetchFollowingRedirects(robotsUrl, ROBOTS_MAX_BYTES);
            Instant expires = Instant.now().plus(ttl);
            if (response.isSuccess()) {
                String text = response.text();
                RobotsTxt txt = RobotsTxt.parse(text);
                RobotsRules rules = txt.rulesFor(agentName);
                OptionalDouble delay = rules.crawlDelaySeconds();
                domainStates.saveRobots(authority, OK, text,
                        delay.isPresent() ? delay.getAsDouble() : null, txt.sitemaps());
                log.info("robots.txt for {}: {} rule(s), crawl-delay {}, {} sitemap(s)", authority,
                        rules.rules().size(), delay.isPresent() ? delay.getAsDouble() + "s" : "none",
                        txt.sitemaps().size());
                return new Entry(rules, txt.sitemaps(), OK, expires);
            }
            if (response.status() >= 400 && response.status() < 500 && response.status() != 429) {
                domainStates.saveRobots(authority, NOT_FOUND, null, null, List.of());
                log.info("robots.txt for {}: none (HTTP {}), everything is allowed", authority, response.status());
                return new Entry(RobotsRules.ALLOW_ALL, List.of(), NOT_FOUND, expires);
            }
            log.warn("robots.txt for {} answered HTTP {}: treating the site as off-limits for now",
                    authority, response.status());
        } catch (IOException | RuntimeException e) {
            log.warn("robots.txt for {} could not be fetched ({}): treating the site as off-limits for now",
                    authority, e.toString());
        }
        return unreachable();
    }

    private boolean isFresh(DomainState state, Duration ttl) {
        return state.getRobotsFetchedAt() != null
                && Instant.now().isBefore(state.getRobotsFetchedAt().plus(ttl))
                && (OK.equals(state.getRobotsStatus()) || NOT_FOUND.equals(state.getRobotsStatus()));
    }

    /** Fetch nothing from the site; look again after a short wait. */
    private Entry unreachable() {
        Instant expires = Instant.now().plusSeconds(properties.politeness().robotsFailureTtlSeconds());
        return new Entry(RobotsRules.DISALLOW_ALL, List.of(), UNREACHABLE, expires);
    }
}
