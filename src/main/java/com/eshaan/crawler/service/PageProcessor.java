package com.eshaan.crawler.service;

import com.eshaan.crawler.fingerprint.SimHash;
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
 * The work done for ONE URL. It happens in two steps:
 *
 * <ol>
 *   <li>{@link #admit} - called by the job's dispatcher, <em>in frontier order</em>, before a
 *       worker is started: is this URL allowed (job not stopped, robots.txt agrees) and is there
 *       still room in the job's page budget?</li>
 *   <li>{@link #process} - on a worker (virtual) thread: fetch (politely, with retries) -> extract
 *       text and links -> save page + links (JDBC transaction) -> queue new links.</li>
 * </ol>
 *
 * <p>Why admission is done in order, by one thread: the page budget ({@code maxPages}) is handed
 * out strictly in the order URLs come off the frontier. If every worker raced for it, which pages
 * made the cut would depend on thread timing - and a sitemap listing the freshest pages first
 * could not promise that the freshest pages are the ones crawled. A URL that robots.txt forbids is
 * turned away <em>before</em> it takes a place, so it never uses up the budget.
 *
 * <p>Runs concurrently with many copies of itself, so it keeps no state of its own; everything
 * shared lives in the {@link CrawlRun}.
 */
@Service
public class PageProcessor {

    private static final Logger log = LoggerFactory.getLogger(PageProcessor.class);

    private final FetchService fetchService;
    private final RobotsService robots;
    private final ContentExtractorService contentExtractor;
    private final LinkExtractorService linkExtractor;
    private final PageJdbcDao pageDao;

    public PageProcessor(FetchService fetchService,
                         RobotsService robots,
                         ContentExtractorService contentExtractor,
                         LinkExtractorService linkExtractor,
                         PageJdbcDao pageDao) {
        this.fetchService = fetchService;
        this.robots = robots;
        this.contentExtractor = contentExtractor;
        this.linkExtractor = linkExtractor;
        this.pageDao = pageDao;
    }

    /**
     * Decides whether this URL gets fetched, and if so reserves its place in the page budget.
     *
     * @return true if a worker should now {@link #process} it
     */
    public boolean admit(CrawlRun run, UrlTask task) throws InterruptedException {
        if (run.isStopped()) {
            return false;           // cancelled / timed out: skip quickly so the queue can drain
        }
        RobotsService.Verdict verdict = robots.check(task.url());
        if (verdict != RobotsService.Verdict.ALLOWED) {
            run.recordRobotsSkip();
            if (verdict == RobotsService.Verdict.UNAVAILABLE) {
                // robots.txt could not be read at all: that is a failure to crawl, not the owner's "no"
                run.recordError();
            }
            log.debug("job {} skipped {} ({})", task.jobId(), task.url(), verdict);
            return false;
        }
        return run.reserveSlot();   // false once the page budget is used up
    }

    /** Fetches, stores and follows one admitted URL. Never throws: one bad page must not hurt the job. */
    public void process(CrawlRun run, UrlTask task) {
        try {
            // Network first, with NO database connection held while we wait.
            FetchService.FetchResult result = fetchService.fetch(task.url(), run::isStopped);
            run.addRetries(result.attempts() - 1);

            boolean success = result.isSuccess();
            String title = null;
            String cleanText = null;
            String fingerprint = null;
            List<String> links = List.of();
            if (success && result.body() != null) {
                ContentExtractorService.ExtractedContent content = contentExtractor.extract(result.body(), result.finalUrl());
                title = content.title().isEmpty() ? null : content.title();
                cleanText = content.cleanText();
                fingerprint = SimHash.fingerprint(cleanText);     // null when the page has no words to summarise
                links = linkExtractor.extract(result.body(), result.finalUrl());
                if (result.truncated()) {
                    log.debug("job {} {} was larger than the size cap and was cut off", task.jobId(), task.url());
                }
            } else if (!success) {
                run.recordError();      // 4xx / 5xx: the page is recorded, but counts as an error
            }
            // (a successful answer that is not HTML is recorded with no text and no links - not an error)

            NewPage page = new NewPage(task.jobId(), task.url(), LinkExtractorService.hostOf(task.url()),
                    result.fetchedAt(), result.statusCode(), task.depth(), result.contentType(), title, cleanText,
                    fingerprint);
            Optional<Long> pageId = pageDao.savePageWithLinks(page, links);   // short JDBC transaction

            log.debug("job {} depth {} status {} {} ({} links{})",
                    task.jobId(), task.depth(), result.statusCode(), task.url(), links.size(),
                    result.attempts() > 1 ? ", " + result.attempts() + " attempts" : "");

            if (pageId.isPresent() && success && task.depth() < run.maxDepth()) {
                for (String link : links) {
                    if (run.inScope(link)) {
                        run.frontier().offer(new UrlTask(link, task.depth() + 1, task.jobId()));
                    }
                }
            }
        } catch (FetchSkippedException e) {
            switch (e.reason()) {
                case ROBOTS -> run.recordRobotsSkip();
                case CIRCUIT_OPEN -> run.recordCircuitSkip();
                case STOPPED -> { }     // the crawl was cancelled or timed out: not worth counting
            }
            log.debug("job {} skipped {}: {}", task.jobId(), task.url(), e.getMessage());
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
