package com.eshaan.crawler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eshaan.crawler.dto.CrawlRequest;
import com.eshaan.crawler.entity.CrawlJob;
import com.eshaan.crawler.entity.CrawlStatus;
import com.eshaan.crawler.entity.DomainScope;
import com.eshaan.crawler.entity.Page;
import com.eshaan.crawler.repository.CrawlJobRepository;
import com.eshaan.crawler.repository.PageRepository;
import com.eshaan.crawler.service.CrawlOrchestrator;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Milestone 1 acceptance test: prove the pipeline end to end
 * (fetch a seed URL -> extract clean text -> persist a Page) against a local
 * in-process HTTP server, so it never touches the public internet.
 */
@SpringBootTest
class CrawlPipelineTests {

    private static final String HTML = """
            <!doctype html>
            <html>
              <head><title>Crawler Test Page</title></head>
              <body>
                <nav>menu that should be dropped</nav>
                <h1>Hello</h1>
                <p>The quick brown fox jumps over the lazy dog.</p>
                <script>console.log('this must not appear in clean text');</script>
                <a href="/about">About</a>
              </body>
            </html>
            """;

    @Autowired
    CrawlOrchestrator orchestrator;

    @Autowired
    PageRepository pageRepository;

    @Autowired
    CrawlJobRepository jobRepository;

    private HttpServer server;
    private String baseUrl;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = HTML.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
        pageRepository.deleteAll();
        jobRepository.deleteAll();
    }

    @Test
    void fetchesSeedAndStoresCleanText() {
        CrawlJob job = orchestrator.startCrawl(
                new CrawlRequest(List.of(baseUrl), 0, 10, DomainScope.SAME_DOMAIN));

        assertNotNull(job.getId());
        assertEquals(CrawlStatus.COMPLETED, job.getStatus());
        assertEquals(0, job.getErrorCount());

        List<Page> pages = pageRepository.findAll();
        assertEquals(1, pages.size());

        Page page = pages.get(0);
        assertEquals(baseUrl, page.getUrl());
        assertEquals(200, page.getHttpStatus());
        assertEquals("127.0.0.1", page.getDomain());
        assertEquals(0, page.getDepth());

        String cleanText = page.getCleanText();
        assertTrue(cleanText.contains("The quick brown fox"), () -> "missing body text in: " + cleanText);
        assertFalse(cleanText.contains("must not appear"), "script content leaked into clean text");
        assertFalse(cleanText.contains("menu that should be dropped"), "nav content leaked into clean text");
    }

    @Test
    void unreachableSeedProducesFailedJobWithNoPages() {
        // Port 1 is reserved and never listening -> connection refused.
        CrawlJob job = orchestrator.startCrawl(
                new CrawlRequest(List.of("http://127.0.0.1:1/"), 0, 10, DomainScope.SAME_DOMAIN));

        assertEquals(CrawlStatus.FAILED, job.getStatus());
        assertEquals(1, job.getErrorCount());
        assertEquals(0, pageRepository.count());
    }
}
