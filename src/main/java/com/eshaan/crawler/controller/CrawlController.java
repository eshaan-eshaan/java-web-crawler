package com.eshaan.crawler.controller;

import com.eshaan.crawler.dto.CrawlRequest;
import com.eshaan.crawler.dto.CrawlStatusResponse;
import com.eshaan.crawler.dto.PageHit;
import com.eshaan.crawler.dto.PageListResponse;
import com.eshaan.crawler.entity.CrawlJob;
import com.eshaan.crawler.entity.CrawlStatus;
import com.eshaan.crawler.jdbc.PageJdbcDao;
import com.eshaan.crawler.jdbc.PageRow;
import com.eshaan.crawler.repository.CrawlJobRepository;
import com.eshaan.crawler.service.CrawlOrchestrator;
import com.eshaan.crawler.service.CsvExport;
import jakarta.validation.Valid;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Starting, watching, searching and exporting crawl jobs. */
@RestController
@RequestMapping("/crawls")
public class CrawlController {

    /** Longest search text accepted. */
    static final int MAX_QUERY_CHARS = 200;

    private static final int MAX_EXPORT_ROWS = 10_000;

    private final CrawlOrchestrator orchestrator;
    private final CrawlJobRepository jobRepository;
    private final PageJdbcDao pageDao;

    public CrawlController(CrawlOrchestrator orchestrator,
                           CrawlJobRepository jobRepository,
                           PageJdbcDao pageDao) {
        this.orchestrator = orchestrator;
        this.jobRepository = jobRepository;
        this.pageDao = pageDao;
    }

    /** Starts a crawl and returns immediately; poll {@code GET /crawls/{id}} for progress. */
    @PostMapping
    public ResponseEntity<CreatedResponse> create(@Valid @RequestBody CrawlRequest request) {
        CrawlJob job = orchestrator.startCrawl(request);
        return ResponseEntity.created(URI.create("/crawls/" + job.getId()))
                .body(new CreatedResponse(job.getId(), job.getStatus()));
    }

    /** The most recent crawls, newest first. */
    @GetMapping
    public List<CrawlStatusResponse> list(@RequestParam(defaultValue = "20") int limit) {
        return orchestrator.recent(Math.clamp(limit, 1, 100));
    }

    @GetMapping("/{jobId}")
    public CrawlStatusResponse get(@PathVariable Long jobId) {
        return orchestrator.status(jobId).orElseThrow(() -> notFound(jobId));
    }

    @PostMapping("/{jobId}/cancel")
    public ResponseEntity<Map<String, Object>> cancel(@PathVariable Long jobId) {
        return switch (orchestrator.cancel(jobId)) {
            case CANCELLING -> ResponseEntity.accepted().body(Map.of("jobId", jobId, "result", "CANCELLING"));
            case NOT_RUNNING -> throw new ResponseStatusException(HttpStatus.CONFLICT, "job " + jobId + " is not running");
            case NOT_FOUND -> throw notFound(jobId);
        };
    }

    /**
     * The pages a job has crawled. Without {@code query}: all of them, oldest first. With it: a
     * full-text search, best match first, each result carrying a highlighted snippet.
     */
    @GetMapping("/{jobId}/pages")
    public PageListResponse pages(@PathVariable Long jobId,
                                  @RequestParam(required = false) String query,
                                  @RequestParam(defaultValue = "50") int limit,
                                  @RequestParam(defaultValue = "0") int offset) {
        if (!jobRepository.existsById(jobId)) {
            throw notFound(jobId);
        }
        int pageSize = Math.clamp(limit, 1, 200);
        int start = Math.max(offset, 0);
        String text = query == null ? "" : query.strip();

        if (text.isEmpty()) {
            List<PageHit> hits = pageDao.findPages(jobId, pageSize, start).stream().map(PageHit::of).toList();
            return new PageListResponse(null, pageDao.countPages(jobId), pageSize, start, hits);
        }
        if (text.length() > MAX_QUERY_CHARS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "the search text may be at most " + MAX_QUERY_CHARS + " characters");
        }
        if (text.chars().anyMatch(c -> c < 0x20)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "the search text contains control characters");
        }
        List<PageHit> hits = pageDao.search(jobId, text, pageSize, start).stream().map(PageHit::of).toList();
        return new PageListResponse(text, pageDao.countMatches(jobId, text), pageSize, start, hits);
    }

    /** A CSV report of every crawled URL, ready to open in a spreadsheet. */
    @GetMapping(value = "/{jobId}/export.csv", produces = "text/csv")
    public ResponseEntity<byte[]> exportCsv(@PathVariable Long jobId) {
        if (!jobRepository.existsById(jobId)) {
            throw notFound(jobId);
        }
        List<PageRow> pages = pageDao.findPages(jobId, MAX_EXPORT_ROWS, 0);
        byte[] body = CsvExport.pagesToCsv(pages).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("crawl-" + jobId + "-pages.csv").build().toString())
                .body(body);
    }

    private static ResponseStatusException notFound(Long jobId) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "no crawl job " + jobId);
    }

    public record CreatedResponse(Long jobId, CrawlStatus status) {
    }
}
