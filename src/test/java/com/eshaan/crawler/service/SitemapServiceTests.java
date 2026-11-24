package com.eshaan.crawler.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eshaan.crawler.CrawlerParts;
import com.eshaan.crawler.TestProps;
import com.eshaan.crawler.TestSite;
import com.eshaan.crawler.config.CrawlerProperties;
import com.eshaan.crawler.service.SitemapService.Candidate;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Finding pages through sitemaps: ordering, indexes, compression, and not trusting the file. */
class SitemapServiceTests {

    private TestSite site;
    private CrawlerParts parts;

    @BeforeEach
    void setUp() throws IOException {
        site = new TestSite();
        parts = new CrawlerParts(TestProps.fast());
    }

    @AfterEach
    void tearDown() {
        parts.close();
        site.close();
    }

    private void announce(String... sitemapPaths) {
        StringBuilder robots = new StringBuilder("User-agent: *\nDisallow:\n");
        for (String path : sitemapPaths) {
            robots.append("Sitemap: ").append(site.url(path)).append('\n');
        }
        site.robots(robots.toString());
    }

    private List<Candidate> discover() throws Exception {
        return parts.sitemaps.discover(site.url("/"), () -> false);
    }

    private static List<String> paths(List<Candidate> found, TestSite site) {
        String prefix = site.url("");
        return found.stream().map(c -> c.url().substring(prefix.length())).toList();
    }

    @Test
    void theFreshestPagesComeFirstAndPagesWithoutADateComeLast() throws Exception {
        site.sitemap("/sitemap.xml",
                site.url("/old"), "2024-01-01",
                site.url("/undated"), null,
                site.url("/newest"), "2026-06-01T08:00:00Z",
                site.url("/middle"), "2025-03-15");
        announce("/sitemap.xml");

        List<Candidate> found = discover();

        assertEquals(List.of("/newest", "/middle", "/old", "/undated"), paths(found, site));
        assertEquals(Instant.parse("2026-06-01T08:00:00Z"), found.get(0).lastmod());
        assertNull(found.get(3).lastmod());
    }

    @Test
    void onlyTheConfiguredNumberOfFreshestPagesIsOffered() throws Exception {
        CrawlerProperties limited = TestProps.fast().withPoliteness(
                new CrawlerProperties.Politeness(0, 30_000, true, 24, 60, true, 10, 2, 1_048_576));
        try (CrawlerParts p = new CrawlerParts(limited)) {
            site.sitemap("/sitemap.xml",
                    site.url("/a"), "2026-01-01", site.url("/b"), "2026-03-01",
                    site.url("/c"), "2026-02-01", site.url("/d"), "2026-04-01");
            announce("/sitemap.xml");

            List<Candidate> found = p.sitemaps.discover(site.url("/"), () -> false);

            assertEquals(List.of("/d", "/b"), paths(found, site));
        }
    }

    @Test
    void aSitemapIndexLeadsToTheSitemapsItLists() throws Exception {
        site.text("/index.xml", "application/xml", "<sitemapindex xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">"
                + "<sitemap><loc>" + site.url("/posts.xml") + "</loc></sitemap>"
                + "<sitemap><loc>" + site.url("/pages.xml") + "</loc></sitemap></sitemapindex>");
        site.sitemap("/posts.xml", site.url("/post-1"), "2026-05-01", site.url("/post-2"), "2026-05-02");
        site.sitemap("/pages.xml", site.url("/about"), "2026-01-01");
        announce("/index.xml");

        assertEquals(List.of("/post-2", "/post-1", "/about"), paths(discover(), site));
    }

    @Test
    void aPageListedTwiceIsKeptOnceWithItsNewestDate() throws Exception {
        site.sitemap("/one.xml", site.url("/same"), "2026-01-01", site.url("/other"), "2026-02-01");
        site.sitemap("/two.xml", site.url("/same?utm=1"), "2026-03-01", site.url("/same"), "2026-04-01");
        announce("/one.xml", "/two.xml");

        List<Candidate> found = discover();

        assertEquals(List.of("/same", "/same?utm=1", "/other"), paths(found, site));
        assertEquals(Instant.parse("2026-04-01T00:00:00Z"), found.get(0).lastmod());
    }

    @Test
    void aGzippedSitemapIsUnpacked() throws Exception {
        String xml = "<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\"><url><loc>"
                + site.url("/zipped") + "</loc></url></urlset>";
        site.bytes("/sitemap.xml.gz", "application/gzip", gzip(xml.getBytes(StandardCharsets.UTF_8)));
        announce("/sitemap.xml.gz");

        assertEquals(List.of("/zipped"), paths(discover(), site));
    }

    @Test
    void aZipBombIsRefusedInsteadOfFillingMemory() throws Exception {
        CrawlerProperties tiny = TestProps.fast().withPoliteness(
                new CrawlerProperties.Politeness(0, 30_000, true, 24, 60, true, 10, 2_000, 10_000));
        try (CrawlerParts p = new CrawlerParts(tiny)) {
            // ~1 MB of zeros squeezes into a few hundred bytes; the limit on the unpacked size is 20 KB.
            site.bytes("/bomb.xml.gz", "application/gzip", gzip(new byte[1_000_000]));
            announce("/bomb.xml.gz");

            assertTrue(p.sitemaps.discover(site.url("/"), () -> false).isEmpty());
        }
    }

    @Test
    void brokenOrMissingSitemapsAreSkippedWithoutFailing() throws Exception {
        site.text("/garbage.xml", "application/xml", "this is not a sitemap");
        site.sitemap("/good.xml", site.url("/fine"), "2026-01-01");
        announce("/missing.xml", "/garbage.xml", "/good.xml");

        assertEquals(List.of("/fine"), paths(discover(), site), "the working sitemap still counts");
    }

    @Test
    void aSiteWithoutASitemapLineCostsNoExtraRequests() throws Exception {
        site.robots("User-agent: *\nDisallow:\n");

        assertTrue(discover().isEmpty());
        assertEquals(0, site.hits("/sitemap.xml"), "we do not guess at /sitemap.xml");
    }

    @Test
    void onlyTheConfiguredNumberOfSitemapFilesIsRead() throws Exception {
        CrawlerProperties twoFiles = TestProps.fast().withPoliteness(
                new CrawlerProperties.Politeness(0, 30_000, true, 24, 60, true, 2, 2_000, 1_048_576));
        try (CrawlerParts p = new CrawlerParts(twoFiles)) {
            for (int i = 1; i <= 5; i++) {
                site.sitemap("/s" + i + ".xml", site.url("/page" + i), "2026-01-0" + i);
            }
            announce("/s1.xml", "/s2.xml", "/s3.xml", "/s4.xml", "/s5.xml");

            List<Candidate> found = p.sitemaps.discover(site.url("/"), () -> false);

            assertEquals(2, found.size());
            assertEquals(0, site.hits("/s3.xml") + site.hits("/s4.xml") + site.hits("/s5.xml"));
        }
    }

    @Test
    void aCancelledCrawlStopsReadingSitemaps() throws Exception {
        site.sitemap("/a.xml", site.url("/p"), "2026-01-01");
        announce("/a.xml");

        assertTrue(parts.sitemaps.discover(site.url("/"), () -> true).isEmpty());
        assertEquals(0, site.hits("/a.xml"));
    }

    private static byte[] gzip(byte[] data) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(data);
        }
        return out.toByteArray();
    }
}
