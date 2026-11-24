package com.eshaan.crawler.service;

import com.eshaan.crawler.config.CrawlerProperties;
import com.eshaan.crawler.dto.CrawlRequest;
import com.eshaan.crawler.dto.CrawlStatusResponse;
import com.eshaan.crawler.entity.CrawlJob;
import com.eshaan.crawler.entity.CrawlStatus;
import com.eshaan.crawler.frontier.CrawlRun;
import com.eshaan.crawler.frontier.UrlTask;
import com.eshaan.crawler.jdbc.PageJdbcDao;
import com.eshaan.crawler.repository.CrawlJobRepository;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

/**
 * Owns the lifecycle of crawl jobs and runs the dispatch loop. Deliberately thin: it never
 * fetches or parses anything itself ({@link PageProcessor} does that), it only decides
 * <em>when</em> work runs and <em>when the job is finished</em>.
 *
 * <p>Per job:
 * <ol>
 *   <li>{@link #startCrawl} validates the seeds, saves the job and returns immediately;</li>
 *   <li>a job thread seeds the frontier (the seed URLs, plus the pages listed in the sitemaps
 *       that the seed sites announce) and starts a dispatcher;</li>
 *   <li>the dispatcher takes URLs off the frontier and hands each one to its own virtual
 *       thread, after acquiring a worker permit (the cap on URLs in progress);</li>
 *   <li>the job thread blocks in {@code frontier.awaitIdle} until the current level has nothing
 *       queued and nothing running, then releases the next level - and when there is no next
 *       level, records the final status.</li>
 * </ol>
 */
@Service
public class CrawlOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(CrawlOrchestrator.class);

    /** What happened to a cancel request. */
    public enum CancelOutcome { CANCELLING, NOT_RUNNING, NOT_FOUND }

    private final CrawlJobRepository jobRepository;
    private final PageJdbcDao pageDao;
    private final PageProcessor pageProcessor;
    private final SitemapService sitemapService;
    private final UrlGuard urlGuard;
    private final CrawlerProperties properties;
    private final ExecutorService executor;
    private final Semaphore workerPermits;

    /** Runs that are currently in progress, by job id. */
    private final Map<Long, CrawlRun> runs = new ConcurrentHashMap<>();

    public CrawlOrchestrator(CrawlJobRepository jobRepository,
                             PageJdbcDao pageDao,
                             PageProcessor pageProcessor,
                             SitemapService sitemapService,
                             UrlGuard urlGuard,
                             CrawlerProperties properties,
                             @Qualifier("crawlExecutor") ExecutorService executor,
                             @Qualifier("workerPermits") Semaphore workerPermits) {
        this.jobRepository = jobRepository;
        this.pageDao = pageDao;
        this.pageProcessor = pageProcessor;
        this.sitemapService = sitemapService;
        this.urlGuard = urlGuard;
        this.properties = properties;
        this.executor = executor;
        this.workerPermits = workerPermits;
    }

    // ----------------------------------------------------------------- public API

    /**
     * Validates the seeds, stores the job and starts crawling in the background.
     *
     * @return the saved job (status PENDING); the crawl itself continues after this returns
     * @throws UrlRejectedException if any seed is not an acceptable public http(s) URL
     */
    public CrawlJob startCrawl(CrawlRequest request) {
        CrawlerProperties.Engine limits = properties.engine();
        if (request.maxPages() > limits.maxPagesCap()) {
            throw new CrawlRequestException("maxPages may be at most " + limits.maxPagesCap() + " on this server");
        }
        if (runs.size() >= limits.maxConcurrentJobs()) {
            throw new TooManyCrawlsException(limits.maxConcurrentJobs());
        }

        Set<String> seeds = new LinkedHashSet<>();
        for (String raw : request.seedUrls()) {
            String seed = LinkExtractorService.normalize(raw);
            if (seed == null) {
                throw new UrlRejectedException("not a valid http(s) URL: " + raw);
            }
            urlGuard.check(seed);
            seeds.add(seed);
        }

        CrawlJob job = jobRepository.save(new CrawlJob(
                new ArrayList<>(seeds), request.maxDepth(), request.maxPages(), request.domainScope()));

        Set<String> seedHosts = new LinkedHashSet<>();
        seeds.forEach(s -> seedHosts.add(LinkExtractorService.hostOf(s)));
        CrawlRun run = new CrawlRun(job.getId(), job.getMaxDepth(), job.getMaxPages(),
                job.getDomainScope(), seedHosts);
        runs.put(job.getId(), run);     // registered now, so cancel and status work from the first instant

        log.info("job {} created: {} seed(s), depth<={}, pages<={}, scope={}",
                job.getId(), seeds.size(), job.getMaxDepth(), job.getMaxPages(), job.getDomainScope());
        executor.execute(() -> runJob(run, List.copyOf(seeds)));
        return job;
    }

    public Optional<CrawlStatusResponse> status(long jobId) {
        return jobRepository.findById(jobId)
                .map(job -> describe(job, pageDao.countPages(jobId), runs.get(jobId)));
    }

    /** The most recent jobs, newest first, with live numbers for the ones still running. */
    public List<CrawlStatusResponse> recent(int limit) {
        List<CrawlJob> jobs = jobRepository
                .findAll(PageRequest.of(0, limit, Sort.by(Sort.Direction.DESC, "id"))).getContent();
        Map<Long, Long> pageCounts = pageDao.countPagesByJob(jobs.stream().map(CrawlJob::getId).toList());
        return jobs.stream()
                .map(job -> describe(job, pageCounts.getOrDefault(job.getId(), 0L), runs.get(job.getId())))
                .toList();
    }

    /** A running job reports its live counters; a finished one reports what was saved when it ended. */
    private static CrawlStatusResponse describe(CrawlJob job, long pagesFetched, CrawlRun run) {
        if (run == null) {
            return new CrawlStatusResponse(job.getId(), job.getStatus(), List.copyOf(job.getSeedUrls()), job.getMaxDepth(),
                    job.getMaxPages(), job.getDomainScope(), job.getCreatedAt(), pagesFetched, 0, 0,
                    job.getErrorCount(), job.getRobotsSkipped(), job.getCircuitSkipped(), job.getRetryCount(),
                    job.getSitemapUrls());
        }
        return new CrawlStatusResponse(job.getId(), job.getStatus(), List.copyOf(job.getSeedUrls()), job.getMaxDepth(),
                job.getMaxPages(), job.getDomainScope(), job.getCreatedAt(), pagesFetched,
                run.frontier().queued(), run.frontier().inFlight(), run.errors(), run.robotsSkipped(),
                run.circuitSkipped(), run.retries(), run.sitemapUrls());
    }

    public CancelOutcome cancel(long jobId) {
        CrawlRun run = runs.get(jobId);
        if (run != null) {
            run.stop(CrawlRun.StopReason.CANCELLED);
            return CancelOutcome.CANCELLING;
        }
        return jobRepository.existsById(jobId) ? CancelOutcome.NOT_RUNNING : CancelOutcome.NOT_FOUND;
    }

    // ------------------------------------------------------------------ job thread

    private void runJob(CrawlRun run, List<String> seeds) {
        long jobId = run.jobId();
        CrawlStatus finalStatus = CrawlStatus.FAILED;
        try {
            markRunning(jobId);

            for (String seed : seeds) {
                run.frontier().offer(new UrlTask(seed, 0, jobId));
            }
            // Must finish BEFORE the first awaitIdle: "level 0 is idle" is only true once everything
            // that belongs on level 1 has been offered.
            seedFromSitemaps(run, seeds);
            Future<?> dispatcher = executor.submit(() -> dispatch(run));

            // Crawl level by level: wait for every page of this level (and the links they
            // found) to finish, then release the next level. See FrontierQueue.
            boolean dispatcherDied;
            do {
                dispatcherDied = awaitCompletion(run, dispatcher);
            } while (!dispatcherDied && !run.isStopped() && run.frontier().advanceLevel());
            dispatcher.cancel(true);        // frontier is idle, so the dispatcher is only waiting in take()

            finalStatus = decideStatus(run, dispatcherDied);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();     // application shutting down
        } catch (RuntimeException e) {
            log.error("job {} crashed", jobId, e);
        } finally {
            finish(jobId, run, finalStatus);
        }
    }

    /**
     * Puts the pages listed in each seed site's sitemaps on level 1, freshest first, so they are
     * crawled ahead of whatever links turn up on the seed pages. Never fails the job: a broken
     * sitemap just means ordinary link discovery.
     */
    private void seedFromSitemaps(CrawlRun run, List<String> seeds) throws InterruptedException {
        CrawlerProperties.Politeness settings = properties.politeness();
        if (!settings.useSitemaps() || !settings.respectRobots() || run.maxDepth() < 1) {
            return;
        }
        Set<String> seenSites = new HashSet<>();
        for (String seed : seeds) {
            if (run.isStopped()) {
                return;
            }
            if (!seenSites.add(LinkExtractorService.authorityOf(seed))) {
                continue;
            }
            try {
                for (SitemapService.Candidate candidate : sitemapService.discover(seed, run::isStopped)) {
                    if (run.inScope(candidate.url())
                            && run.frontier().offer(new UrlTask(candidate.url(), 1, run.jobId()))) {
                        run.addSitemapUrls(1);
                    }
                }
            } catch (RuntimeException e) {
                log.warn("job {}: sitemaps of {} could not be used: {}", run.jobId(), seed, e.toString());
            }
        }
    }

    /**
     * Blocks until the frontier is idle (nothing queued, nothing running).
     *
     * @return true if the dispatcher died before the work finished
     */
    private boolean awaitCompletion(CrawlRun run, Future<?> dispatcher) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(properties.engine().jobMaxSeconds());
        while (!run.frontier().awaitIdle(250, TimeUnit.MILLISECONDS)) {
            if (dispatcher.isDone()) {
                return true;
            }
            if (System.nanoTime() - deadline > 0) {
                run.stop(CrawlRun.StopReason.TIMED_OUT);     // queued URLs are now skipped, so the queue drains
            }
        }
        return false;
    }

    private CrawlStatus decideStatus(CrawlRun run, boolean dispatcherDied) {
        if (run.stopReason() == CrawlRun.StopReason.CANCELLED) {
            return CrawlStatus.CANCELLED;
        }
        if (dispatcherDied || run.stopReason() == CrawlRun.StopReason.TIMED_OUT) {
            return CrawlStatus.FAILED;
        }
        boolean nothingStored = pageDao.countPages(run.jobId()) == 0;
        return nothingStored && run.errors() > 0 ? CrawlStatus.FAILED : CrawlStatus.COMPLETED;
    }

    private void markRunning(long jobId) {
        CrawlJob job = jobRepository.findById(jobId).orElseThrow();
        job.setStatus(CrawlStatus.RUNNING);
        jobRepository.save(job);
    }

    private void finish(long jobId, CrawlRun run, CrawlStatus status) {
        try {
            CrawlJob job = jobRepository.findById(jobId).orElseThrow();
            job.setRunCounters(run.errors(), run.robotsSkipped(), run.circuitSkipped(), run.retries(),
                    run.sitemapUrls());
            job.setStatus(status);
            jobRepository.save(job);
            log.info("job {} finished: {} pages={} errors={} robotsSkipped={} circuitSkipped={} retries={} sitemapUrls={}",
                    jobId, status, pageDao.countPages(jobId), run.errors(), run.robotsSkipped(),
                    run.circuitSkipped(), run.retries(), run.sitemapUrls());
        } catch (RuntimeException e) {
            log.error("job {}: could not record final status {}", jobId, status, e);
        } finally {
            runs.remove(jobId);
        }
    }

    // ------------------------------------------------------------------ dispatcher

    /**
     * Feeds the frontier to virtual threads. Each URL is first <em>admitted</em> here, in frontier
     * order (robots.txt, page budget), then processed on its own virtual thread; the worker permit
     * taken here bounds how many URLs are in progress at once.
     */
    private void dispatch(CrawlRun run) {
        try {
            while (true) {
                UrlTask task = run.frontier().take();
                if (!admit(run, task)) {
                    run.frontier().done();                  // turned away: it counts as finished
                    continue;
                }
                workerPermits.acquireUninterruptibly();     // never abandon a task we already took
                try {
                    executor.execute(() -> runTask(run, task));
                } catch (RejectedExecutionException e) {
                    workerPermits.release();
                    run.frontier().done();
                    throw e;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();     // normal end: the job finished
        }
    }

    /** Admission can fail with an unexpected error; that URL is then simply counted as an error. */
    private boolean admit(CrawlRun run, UrlTask task) throws InterruptedException {
        try {
            return pageProcessor.admit(run, task);
        } catch (InterruptedException e) {
            run.frontier().done();                          // the task was taken: keep the counter honest
            throw e;
        } catch (RuntimeException e) {
            run.recordError();
            log.error("job {} could not admit {}", task.jobId(), task.url(), e);
            return false;
        }
    }

    private void runTask(CrawlRun run, UrlTask task) {
        try {
            pageProcessor.process(run, task);
        } catch (Throwable t) {                     // one bad page must never kill the engine
            run.recordError();
            log.error("job {} unexpected failure on {}", task.jobId(), task.url(), t);
        } finally {
            workerPermits.release();
            run.frontier().done();                  // always: otherwise the job could never finish
        }
    }
}
