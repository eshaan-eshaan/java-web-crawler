package com.eshaan.crawler.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eshaan.crawler.CrawlerIntegrationTest;
import com.eshaan.crawler.entity.CrawlJob;
import com.eshaan.crawler.entity.DomainScope;
import com.eshaan.crawler.repository.CrawlJobRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Proves the plain-JDBC layer on its own: inserts, generated keys, batching,
 * duplicate detection via SQLState, and transaction rollback. Each test uses a
 * fresh job id, so tests never interfere with each other.
 */
@CrawlerIntegrationTest
class PageJdbcDaoTests {

    @Autowired
    PageJdbcDao dao;

    @Autowired
    CrawlJobRepository jobRepository;

    private long newJob() {
        return jobRepository.save(
                new CrawlJob(List.of("http://seed.test/"), 2, 100, DomainScope.SAME_DOMAIN)).getId();
    }

    private static NewPage page(long jobId, String url, String text) {
        return new NewPage(jobId, url, "seed.test", Instant.now(), 200, 0, "text/html", "Title of " + url, text, null);
    }

    @Test
    void savesPageAndItsLinksTogether() {
        long job = newJob();
        List<String> links = List.of("http://seed.test/a", "http://seed.test/b", "http://other.test/c");

        Optional<Long> pageId = dao.savePageWithLinks(page(job, "http://seed.test/", "hello"), links);

        assertTrue(pageId.isPresent(), "a generated primary key must come back");
        assertEquals(1, dao.countPages(job));
        assertEquals(3, dao.countLinks(job));
        assertEquals(links, dao.findLinkTargets(pageId.get()));

        PageRow row = dao.findPages(job, 10, 0).get(0);
        assertEquals(pageId.get(), row.id());
        assertEquals("http://seed.test/", row.url());
        assertEquals(200, row.httpStatus());
        assertEquals(0, row.depth());
    }

    @Test
    void duplicateUrlInTheSameJobIsReportedNotThrown() {
        long job = newJob();
        NewPage first = page(job, "http://seed.test/dup", "one");

        assertTrue(dao.savePageWithLinks(first, List.of("http://seed.test/x")).isPresent());
        Optional<Long> second = dao.savePageWithLinks(first, List.of("http://seed.test/y", "http://seed.test/z"));

        assertTrue(second.isEmpty(), "unique violation (SQLState 23505) means 'already stored'");
        assertEquals(1, dao.countPages(job));
        assertEquals(1, dao.countLinks(job), "the duplicate's links must not be stored");
    }

    @Test
    void sameUrlInDifferentJobsIsAllowed() {
        long jobA = newJob();
        long jobB = newJob();

        assertTrue(dao.savePageWithLinks(page(jobA, "http://seed.test/shared", "a"), List.of()).isPresent());
        assertTrue(dao.savePageWithLinks(page(jobB, "http://seed.test/shared", "b"), List.of()).isPresent());

        assertEquals(1, dao.countPages(jobA));
        assertEquals(1, dao.countPages(jobB));
    }

    @Test
    void failureWhileInsertingLinksRollsBackThePageToo() {
        long job = newJob();
        String tooLong = "http://seed.test/" + "a".repeat(3000);   // column is VARCHAR(2048)

        assertThrows(JdbcAccessException.class, () ->
                dao.savePageWithLinks(page(job, "http://seed.test/atomic", "text"),
                        List.of("http://seed.test/fine", tooLong)));

        assertEquals(0, dao.countPages(job), "the page insert must be rolled back with the failed batch");
        assertEquals(0, dao.countLinks(job));
    }

    @Test
    void errorResponsesCanBeStoredWithoutText() {
        long job = newJob();
        NewPage notFound = new NewPage(job, "http://seed.test/missing", "seed.test", Instant.now(), 404, 1,
                null, null, null, null);

        Optional<Long> id = dao.savePageWithLinks(notFound, List.of());

        assertTrue(id.isPresent());
        PageRow row = dao.findPages(job, 10, 0).get(0);
        assertEquals(404, row.httpStatus());
        assertEquals(1, row.depth());
        assertNull(dao.findPage(id.get()).orElseThrow().contentFingerprint(), "no text, so nothing to fingerprint");
    }

    @Test
    void theFingerprintIsStoredWithThePageAndReadBack() {
        long job = newJob();
        NewPage fingerprinted = new NewPage(job, "http://seed.test/fp", "seed.test", Instant.now(), 200, 0,
                "text/html", "A page", "some words on the page", "e39ae3ec12644d42");

        long id = dao.savePageWithLinks(fingerprinted, List.of()).orElseThrow();

        assertEquals("e39ae3ec12644d42", dao.findPage(id).orElseThrow().contentFingerprint());
    }

    @Test
    void findPagesHonoursLimitAndOffset() {
        long job = newJob();
        for (int i = 0; i < 5; i++) {
            dao.savePageWithLinks(page(job, "http://seed.test/p" + i, "t"), List.of());
        }

        List<PageRow> middle = dao.findPages(job, 2, 2);

        assertEquals(2, middle.size());
        assertEquals("http://seed.test/p2", middle.get(0).url());
        assertEquals("http://seed.test/p3", middle.get(1).url());
    }
}
