package com.eshaan.crawler.controller;

import com.eshaan.crawler.dto.CrawlRequest;
import com.eshaan.crawler.dto.CrawlStatusResponse;
import com.eshaan.crawler.entity.CrawlJob;
import com.eshaan.crawler.entity.CrawlStatus;
import com.eshaan.crawler.jdbc.PageJdbcDao;
import com.eshaan.crawler.jdbc.PageRow;
import com.eshaan.crawler.repository.CrawlJobRepository;
import com.eshaan.crawler.service.CrawlOrchestrator;
import com.eshaan.crawler.service.UrlRejectedException;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/crawls")
public class CrawlController {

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
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new CreatedResponse(job.getId(), job.getStatus()));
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

    /** The URLs a job has crawled so far, oldest first. */
    @GetMapping("/{jobId}/pages")
    public List<PageRow> pages(@PathVariable Long jobId,
                               @RequestParam(defaultValue = "50") int limit,
                               @RequestParam(defaultValue = "0") int offset) {
        if (!jobRepository.existsById(jobId)) {
            throw notFound(jobId);
        }
        return pageDao.findPages(jobId, Math.clamp(limit, 1, 500), Math.max(offset, 0));
    }

    @ExceptionHandler(UrlRejectedException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> rejected(UrlRejectedException e) {
        return Map.of("error", e.getMessage());
    }

    private static ResponseStatusException notFound(Long jobId) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "no crawl job " + jobId);
    }

    public record CreatedResponse(Long jobId, CrawlStatus status) {
    }
}
