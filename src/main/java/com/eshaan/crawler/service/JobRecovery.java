package com.eshaan.crawler.service;

import com.eshaan.crawler.entity.CrawlStatus;
import com.eshaan.crawler.politeness.CircuitBreaker;
import com.eshaan.crawler.repository.CrawlJobRepository;
import com.eshaan.crawler.repository.DomainStateRepository;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cleans up after a crash or restart.
 *
 * <p><b>Crawls.</b> A running crawl lives in memory (its frontier queue). If the application stops
 * while a job is PENDING or RUNNING, that queue is gone and the job can never finish - but its row
 * would claim "RUNNING" for ever. On every start-up such jobs are marked FAILED. (Their
 * already-saved pages stay, and a new crawl can be started from the same seeds.)
 *
 * <p><b>Circuit breakers.</b> The breakers themselves live in memory and all start CLOSED after a
 * restart, so a "stopped (failing)" state saved in {@code domain_state} would now be a lie on the
 * dashboard. Those rows are reset too.
 *
 * <p>This assumes a single application instance, which is how the project is deployed. With
 * several instances sharing a database, a restarting instance would wrongly fail the others' jobs;
 * that case would need a heartbeat per job instead.
 */
@Component
public class JobRecovery implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(JobRecovery.class);

    private final CrawlJobRepository jobs;
    private final DomainStateRepository domainStates;

    public JobRecovery(CrawlJobRepository jobs, DomainStateRepository domainStates) {
        this.jobs = jobs;
        this.domainStates = domainStates;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        recoverOrphanedJobs();
        resetStaleBreakers();
    }

    /** @return how many orphaned jobs were marked FAILED */
    @Transactional
    public int recoverOrphanedJobs() {
        int changed = jobs.changeStatus(List.of(CrawlStatus.PENDING, CrawlStatus.RUNNING), CrawlStatus.FAILED);
        if (changed > 0) {
            log.warn("{} crawl job(s) were still PENDING/RUNNING from a previous run and were marked FAILED", changed);
        }
        return changed;
    }

    /** @return how many hosts had a saved circuit state other than CLOSED that no longer exists in memory */
    @Transactional
    public int resetStaleBreakers() {
        int changed = domainStates.resetBreakers(CircuitBreaker.State.CLOSED);
        if (changed > 0) {
            log.info("{} site(s) were saved as failing by a previous run; their circuit breakers start closed again", changed);
        }
        return changed;
    }
}
