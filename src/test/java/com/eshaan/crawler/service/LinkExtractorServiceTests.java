package com.eshaan.crawler.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eshaan.crawler.config.CrawlerProperties;
import com.eshaan.crawler.entity.DomainScope;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class LinkExtractorServiceTests {

    /** Defaults, except that a page may only remember 3 links (to test the cap). */
    private final LinkExtractorService extractor = new LinkExtractorService(
            CrawlerProperties.defaults().withEngine(new CrawlerProperties.Engine(50, 200, 1800, 3, false, 300_000, 5_000, 10)));

    // ---- normalisation -------------------------------------------------------

    @Test
    void normalizeProducesOneCanonicalForm() {
        assertEquals("http://example.com/b", LinkExtractorService.normalize("HTTP://Example.COM:80/a/../b#frag"));
        assertEquals("https://example.com/", LinkExtractorService.normalize("https://example.com"));
        assertEquals("https://example.com/x?q=1", LinkExtractorService.normalize("https://example.com:443/x?q=1"));
        assertEquals("http://example.com:8080/", LinkExtractorService.normalize("http://example.com:8080"));
    }

    @Test
    void normalizeRejectsEverythingThatIsNotAnAbsoluteHttpUrl() {
        assertNull(LinkExtractorService.normalize("mailto:someone@example.com"));
        assertNull(LinkExtractorService.normalize("javascript:void(0)"));
        assertNull(LinkExtractorService.normalize("ftp://example.com/file"));
        assertNull(LinkExtractorService.normalize("/relative/path"));
        assertNull(LinkExtractorService.normalize("has spaces in it"));
        assertNull(LinkExtractorService.normalize(""));
        assertNull(LinkExtractorService.normalize(null));
    }

    // ---- extraction ----------------------------------------------------------

    @Test
    void extractResolvesRelativeLinksAndDropsDuplicatesSelfLinksAndNonHttp() {
        String html = """
                <a href="/x">abs path</a>
                <a href="y.html">relative</a>
                <a href="/x#section">same page, fragment</a>
                <a href="mailto:a@b.c">mail</a>
                <a href="#top">self</a>
                <a href="http://other.test/z">other site</a>
                """;

        List<String> links = extractor.extract(html, "http://h.test/dir/");

        assertEquals(List.of("http://h.test/x", "http://h.test/dir/y.html", "http://other.test/z"), links);
    }

    @Test
    void extractStopsAtTheConfiguredLinkCap() {
        String html = "<a href='/1'>1</a><a href='/2'>2</a><a href='/3'>3</a><a href='/4'>4</a><a href='/5'>5</a>";

        assertEquals(3, extractor.extract(html, "http://h.test/").size());
    }

    // ---- scope ---------------------------------------------------------------

    @Test
    void sameDomainScopeOnlyAcceptsTheSeedHosts() {
        Set<String> seeds = Set.of("www.example.com");

        assertTrue(LinkExtractorService.inScope("http://www.example.com/a", seeds, DomainScope.SAME_DOMAIN));
        assertFalse(LinkExtractorService.inScope("http://example.com/a", seeds, DomainScope.SAME_DOMAIN));
        assertFalse(LinkExtractorService.inScope("http://blog.example.com/a", seeds, DomainScope.SAME_DOMAIN));
    }

    @Test
    void subdomainScopeAcceptsTheSiteAndItsSubdomainsButNotLookalikes() {
        Set<String> seeds = Set.of("www.example.com");

        assertTrue(LinkExtractorService.inScope("http://example.com/a", seeds, DomainScope.SUBDOMAINS));
        assertTrue(LinkExtractorService.inScope("http://blog.example.com/a", seeds, DomainScope.SUBDOMAINS));
        assertFalse(LinkExtractorService.inScope("http://example.com.evil.test/a", seeds, DomainScope.SUBDOMAINS));
        assertFalse(LinkExtractorService.inScope("http://notexample.com/a", seeds, DomainScope.SUBDOMAINS));
    }

    @Test
    void anyScopeAcceptsEverything() {
        assertTrue(LinkExtractorService.inScope("http://anywhere.test/", Set.of("example.com"), DomainScope.ANY));
    }
}
