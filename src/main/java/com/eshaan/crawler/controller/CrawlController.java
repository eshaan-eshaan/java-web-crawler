package com.eshaan.crawler.controller;

import com.eshaan.crawler.dto.CrawlRequest;
import com.eshaan.crawler.dto.CrawlStatusResponse;
import com.eshaan.crawler.entity.CrawlJob;
import com.eshaan.crawler.entity.CrawlStatus;
import com.eshaan.crawler.repository.CrawlJobRepository;
import com.eshaan.crawler.repository.PageRepository;
import com.eshaan.crawler.service.CrawlOrchestrator;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/crawls")
public class CrawlController {

    private final CrawlOrchestrator orchestrator;
    private final CrawlJobRepository jobRepository;
    private final PageRepository pageRepository;

    public CrawlController(CrawlOrchestrator orchestrator,
                           CrawlJobRepository jobRepository,
                           PageRepository pageRepository) {
        this.orchestrator = orchestrator;
        this.jobRepository = jobRepository;
        this.pageRepository = pageRepository;
    }

    @PostMapping
    public ResponseEntity<CreatedResponse> create(@Valid @RequestBody CrawlRequest request) {
        CrawlJob job = orchestrator.startCrawl(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new CreatedResponse(job.getId(), job.getStatus()));
    }

    @GetMapping("/{jobId}")
    public CrawlStatusResponse get(@PathVariable Long jobId) {
        CrawlJob job = jobRepository.findById(jobId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no crawl job " + jobId));
        long pagesFetched = pageRepository.countByCrawlJob(job);
        return new CrawlStatusResponse(job.getId(), job.getStatus(), pagesFetched, 0, job.getErrorCount());
    }

    public record CreatedResponse(Long jobId, CrawlStatus status) {
    }
}
