package com.eshaan.crawler.service;

import com.eshaan.crawler.frontier.CrawlRun;
import com.eshaan.crawler.frontier.UrlTask;
import com.eshaan.crawler.jdbc.NewPage;
import com.eshaan.crawler.jdbc.PageJdbcDao;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * The work done for ONE URL, on one worker (virtual) thread:
 * fetch -> extract text and links -> save page + links (JDBC transaction) -> queue new links.
 *
 * <p>Runs concurrently with many copies of itself, so it keeps no state of its own; everything
 * shared lives in the {@link CrawlRun}.
 */
@Service
public class PageProcessor {

    private static final Logger log = LoggerFactory.getLogger(PageProcessor.class);

    private final FetchService fetchService;
    private final ContentExtractorService contentExtractor;
    private final LinkExtractorService linkExtractor;
    private final PageJdbcDao pageDao;

    public PageProcessor(FetchService fetchService,
                         ContentExtractorService contentExtractor,
                         LinkExtractorService linkExtractor,
                         PageJdbcDao pageDao) {
        this.fetchService = fetchService;
        this.contentExtractor = contentExtractor;
        this.linkExtractor = linkExtractor;
        this.pageDao = pageDao;
    }

    public void process(CrawlRun run, UrlTask task) {
        // Cancelled / timed out / page limit reached: skip quickly so the queue can drain.
        if (run.isStopped() || !run.reserveSlot()) {
            return;
        }

        try {
            // Network first, with NO database connection held while we wait.
            FetchService.FetchResult result = fetchService.fetch(task.url());

            boolean success = result.isSuccess();
            String cleanText = null;
            List<String> links = List.of();
            if (success) {
                cleanText = contentExtractor.extract(result.body(), result.finalUrl()).cleanText();
                links = linkExtractor.extract(result.body(), result.finalUrl());
            } else {
                run.recordError();      // 4xx / 5xx: the page is recorded, but counts as an error
            }

            NewPage page = new NewPage(task.jobId(), task.url(), LinkExtractorService.hostOf(task.url()),
                    result.fetchedAt(), result.statusCode(), task.depth(), cleanText);
            Optional<Long> pageId = pageDao.savePageWithLinks(page, links);   // short JDBC transaction

            log.debug("job {} depth {} status {} {} ({} links)",
                    task.jobId(), task.depth(), result.statusCode(), task.url(), links.size());

            if (pageId.isPresent() && success && task.depth() < run.maxDepth()) {
                for (String link : links) {
                    if (run.inScope(link)) {
                        run.frontier().offer(new UrlTask(link, task.depth() + 1, task.jobId()));
                    }
                }
            }
        } catch (UrlRejectedException e) {
            run.recordError();
            log.warn("job {} rejected {}: {}", task.jobId(), task.url(), e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            run.recordError();
        } catch (IOException | RuntimeException e) {
            run.recordError();
            log.warn("job {} failed on {}: {}", task.jobId(), task.url(), e.toString());
        }
    }
}
