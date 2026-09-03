package com.eshaan.crawler.service;

import com.eshaan.crawler.dto.CrawlRequest;
import com.eshaan.crawler.entity.CrawlJob;
import com.eshaan.crawler.entity.CrawlStatus;
import com.eshaan.crawler.entity.Page;
import com.eshaan.crawler.repository.CrawlJobRepository;
import com.eshaan.crawler.repository.PageRepository;
import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Owns the lifecycle of a crawl job and wires the other services together.
 * Deliberately thin: it never fetches or parses anything itself.
 *
 * <p>Milestone 1: run synchronously on the calling thread and fetch only the
 * seed URLs (no link following). The frontier queue, virtual-thread workers and
 * link feedback loop arrive in milestone 2.
 */
@Service
public class CrawlOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(CrawlOrchestrator.class);

    private final CrawlJobRepository jobRepository;
    private final PageRepository pageRepository;
    private final FetchService fetchService;
    private final ContentExtractorService contentExtractor;

    public CrawlOrchestrator(CrawlJobRepository jobRepository,
                             PageRepository pageRepository,
                             FetchService fetchService,
                             ContentExtractorService contentExtractor) {
        this.jobRepository = jobRepository;
        this.pageRepository = pageRepository;
        this.fetchService = fetchService;
        this.contentExtractor = contentExtractor;
    }

    public CrawlJob startCrawl(CrawlRequest request) {
        CrawlJob job = jobRepository.save(new CrawlJob(
                request.seedUrls(), request.maxDepth(), request.maxPages(), request.domainScope()));
        log.info("created crawl job {} with {} seed(s)", job.getId(), job.getSeedUrls().size());
        runSeeds(job);
        return job;
    }

    private void runSeeds(CrawlJob job) {
        job.setStatus(CrawlStatus.RUNNING);
        jobRepository.save(job);

        for (String seedUrl : job.getSeedUrls()) {
            try {
                fetchAndSave(job, seedUrl, 0);
            } catch (Exception e) {
                log.warn("seed fetch failed url={} error={}", seedUrl, e.toString());
                job.incrementErrorCount();
            }
        }

        boolean nothingStored = pageRepository.countByCrawlJob(job) == 0;
        job.setStatus(nothingStored && job.getErrorCount() > 0 ? CrawlStatus.FAILED : CrawlStatus.COMPLETED);
        jobRepository.save(job);
        log.info("crawl job {} finished status={} pages={} errors={}",
                job.getId(), job.getStatus(), pageRepository.countByCrawlJob(job), job.getErrorCount());
    }

    private void fetchAndSave(CrawlJob job, String url, int depth) throws Exception {
        if (pageRepository.existsByCrawlJobAndUrl(job, url)) {
            return;
        }

        FetchService.FetchResult result = fetchService.fetch(url);
        ContentExtractorService.ExtractedContent content =
                contentExtractor.extract(result.body(), url);

        Page page = new Page(job, url, hostOf(url), result.fetchedAt(),
                result.statusCode(), depth, content.cleanText());
        pageRepository.save(page);

        log.info("saved page id={} url={} status={} title=\"{}\" textChars={}",
                page.getId(), url, result.statusCode(), content.title(), content.cleanText().length());
    }

    private static String hostOf(String url) {
        try {
            return URI.create(url).getHost();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
