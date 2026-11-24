package com.eshaan.crawler.politeness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eshaan.crawler.politeness.SitemapParser.Entry;
import com.eshaan.crawler.politeness.SitemapParser.Parsed;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class SitemapParserTests {

    @Test
    void readsPagesAndTheirLastModifiedDates() {
        Parsed parsed = SitemapParser.parse("""
                <?xml version="1.0" encoding="UTF-8"?>
                <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                  <url><loc>https://example.com/a</loc><lastmod>2026-05-01</lastmod></url>
                  <url><loc>  https://example.com/b  </loc></url>
                  <url><loc></loc></url>
                </urlset>
                """);
        assertFalse(parsed.index());
        assertEquals(2, parsed.entries().size(), "the entry with an empty <loc> is dropped");
        assertEquals("https://example.com/a", parsed.entries().get(0).loc());
        assertEquals(Instant.parse("2026-05-01T00:00:00Z"), parsed.entries().get(0).lastmod());
        assertEquals("https://example.com/b", parsed.entries().get(1).loc());
        assertNull(parsed.entries().get(1).lastmod());
    }

    @Test
    void aSitemapIndexListsOtherSitemaps() {
        Parsed parsed = SitemapParser.parse("""
                <sitemapindex xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                  <sitemap><loc>https://example.com/sitemap-posts.xml</loc><lastmod>2026-01-01T00:00:00Z</lastmod></sitemap>
                  <sitemap><loc>https://example.com/sitemap-pages.xml</loc></sitemap>
                </sitemapindex>
                """);
        assertTrue(parsed.index());
        assertEquals(List.of("https://example.com/sitemap-posts.xml", "https://example.com/sitemap-pages.xml"),
                parsed.entries().stream().map(Entry::loc).toList());
    }

    @Test
    void extensionTagsLikeImageLocAreNotMistakenForPages() {
        Parsed parsed = SitemapParser.parse("""
                <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9"
                        xmlns:image="http://www.google.com/schemas/sitemap-image/1.1">
                  <url><loc>https://example.com/gallery</loc>
                       <image:image><image:loc>https://cdn.example.com/photo.jpg</image:loc></image:image></url>
                </urlset>
                """);
        assertEquals(List.of("https://example.com/gallery"), parsed.entries().stream().map(Entry::loc).toList());
    }

    @Test
    void garbageProducesNoEntriesInsteadOfAnError() {
        assertTrue(SitemapParser.parse("this is not xml at all").entries().isEmpty());
        assertTrue(SitemapParser.parse("").entries().isEmpty());
        assertTrue(SitemapParser.parse(null).entries().isEmpty());
        assertTrue(SitemapParser.parse("<urlset><url><loc>http://x/</loc>").entries().size() <= 1,
                "a truncated file keeps what was readable");
    }

    @Test
    void anEntityBombInTheSitemapIsHarmless() {
        String bomb = """
                <?xml version="1.0"?>
                <!DOCTYPE lolz [<!ENTITY lol "lol"><!ENTITY lol2 "&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;">]>
                <urlset><url><loc>https://example.com/&lol2;</loc></url></urlset>
                """;
        // Must return promptly and must not expand entities from the DOCTYPE.
        Parsed parsed = SitemapParser.parse(bomb);
        assertTrue(parsed.entries().size() <= 1);
    }

    @Test
    void lastmodAcceptsEveryPrecisionTheSpecAllows() {
        assertEquals(Instant.parse("2026-05-01T04:45:30Z"), SitemapParser.parseLastmod("2026-05-01T10:15:30+05:30"));
        assertEquals(Instant.parse("2026-05-01T10:15:30Z"), SitemapParser.parseLastmod("2026-05-01T10:15:30Z"));
        assertEquals(Instant.parse("2026-05-01T10:15:30Z"), SitemapParser.parseLastmod("2026-05-01T10:15:30"));
        assertEquals(Instant.parse("2026-05-01T00:00:00Z"), SitemapParser.parseLastmod("2026-05-01"));
        assertEquals(Instant.parse("2026-05-01T00:00:00Z"), SitemapParser.parseLastmod("2026-05"));
        assertEquals(Instant.parse("2026-01-01T00:00:00Z"), SitemapParser.parseLastmod("2026"));
        assertNull(SitemapParser.parseLastmod("yesterday"));
        assertNull(SitemapParser.parseLastmod(""));
        assertNull(SitemapParser.parseLastmod(null));
    }
}
