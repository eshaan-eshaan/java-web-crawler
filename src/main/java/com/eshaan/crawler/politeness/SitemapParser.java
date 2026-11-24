package com.eshaan.crawler.politeness;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;

/**
 * Reads a sitemap file ({@code sitemaps.org} format). Two kinds exist:
 * <ul>
 *   <li>a <b>urlset</b> lists pages ({@code <url><loc>..</loc><lastmod>..</lastmod></url>});</li>
 *   <li>a <b>sitemapindex</b> lists other sitemap files, for sites too big for one file.</li>
 * </ul>
 *
 * <p>JSoup's XML parser is used. It does not process DTDs or external entities, so a hostile
 * sitemap cannot trigger XXE or "billion laughs" expansion.
 */
public final class SitemapParser {

    /** One {@code <loc>}; {@code lastmod} is null when the file does not say. */
    public record Entry(String loc, Instant lastmod) {
    }

    /** What a sitemap file contained. {@code index} = true when the entries are more sitemaps, not pages. */
    public record Parsed(boolean index, List<Entry> entries) {
    }

    private SitemapParser() {
    }

    public static Parsed parse(String xml) {
        Document document = Jsoup.parse(xml == null ? "" : xml, "", Parser.xmlParser());
        boolean index = !document.select("sitemapindex").isEmpty();
        String itemTag = index ? "sitemapindex > sitemap" : "urlset > url";

        List<Entry> entries = new ArrayList<>();
        for (Element item : document.select(itemTag)) {
            Element loc = item.selectFirst("> loc");
            if (loc == null || loc.text().isBlank()) {
                continue;
            }
            Element lastmod = item.selectFirst("> lastmod");
            entries.add(new Entry(loc.text().trim(), lastmod == null ? null : parseLastmod(lastmod.text())));
        }
        return new Parsed(index, entries);
    }

    /**
     * Sitemap dates are W3C datetimes, written at whatever precision the author liked:
     * {@code 2026-05-01T10:15:30+05:30}, {@code 2026-05-01T10:15:30}, {@code 2026-05-01},
     * {@code 2026-05} or {@code 2026}. Anything else yields null (sorted last).
     */
    public static Instant parseLastmod(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String value = text.trim();
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException ignored) {
            // try the next, less precise form
        }
        try {
            return LocalDateTime.parse(value).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
            // next
        }
        try {
            return LocalDate.parse(value).atStartOfDay().toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
            // next
        }
        try {
            return YearMonth.parse(value).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
            // next
        }
        try {
            return Year.parse(value).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }
}
