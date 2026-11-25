package com.eshaan.crawler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eshaan.crawler.entity.CrawlJob;
import com.eshaan.crawler.entity.DomainScope;
import com.eshaan.crawler.jdbc.NewPage;
import com.eshaan.crawler.jdbc.PageDetail;
import com.eshaan.crawler.jdbc.PageJdbcDao;
import com.eshaan.crawler.jdbc.SearchHit;
import com.eshaan.crawler.repository.CrawlJobRepository;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Full-text search on real PostgreSQL: relevance ranking, word forms, phrases, paging and query safety. */
@CrawlerIntegrationTest
class SearchTests {

    @Autowired
    PageJdbcDao dao;

    @Autowired
    CrawlJobRepository jobs;

    private long newJob() {
        return jobs.save(new CrawlJob(List.of("http://s.test/"), 3, 100, DomainScope.SAME_DOMAIN)).getId();
    }

    private long add(long job, String path, String title, String text) {
        return dao.savePageWithLinks(new NewPage(job, "http://s.test" + path, "s.test", Instant.now(), 200, 0,
                "text/html", title, text, null), List.of("http://s.test/other")).orElseThrow();
    }

    private static List<String> paths(List<SearchHit> hits) {
        return hits.stream().map(h -> h.url().substring("http://s.test".length())).toList();
    }

    @Test
    void aPageAboutTheTopicOutranksOneThatMerelyMentionsIt() {
        long job = newJob();
        add(job, "/mention", "Cooking at home", "Today we make soup. One side note: quantum is not an ingredient.");
        add(job, "/about", "Quantum computing", "Quantum computers use qubits. Quantum effects like superposition make quantum speedups possible.");

        List<SearchHit> hits = dao.search(job, "quantum", 10, 0);

        assertEquals(List.of("/about", "/mention"), paths(hits), "most relevant first");
        assertTrue(hits.get(0).rank() > hits.get(1).rank());
    }

    @Test
    void aMatchInTheTitleCountsForMoreThanTheSameMatchInTheBody() {
        long job = newJob();
        add(job, "/body-only", "Market report", "Prices at the harbour rose this week.");
        add(job, "/title-too", "Harbour report", "Prices at the harbour rose this week.");

        assertEquals(List.of("/title-too", "/body-only"), paths(dao.search(job, "harbour", 10, 0)));
    }

    @Test
    void differentFormsOfAWordMatchEachOther() {
        long job = newJob();
        add(job, "/p", "Morning routine", "The runners were running quickly past the old bridge.");

        assertEquals(1, dao.search(job, "run", 10, 0).size(), "'run' finds 'running'");
        assertEquals(1, dao.search(job, "runner", 10, 0).size(), "'runner' finds 'runners'");
        assertEquals(1, dao.search(job, "bridges", 10, 0).size(), "'bridges' finds 'bridge'");
        assertEquals(0, dao.search(job, "swim", 10, 0).size());
    }

    @Test
    void everydayWordsLikeTheAreIgnoredAndAQueryOfOnlyThoseFindsNothing() {
        long job = newJob();
        add(job, "/p", "Zoo", "The zebra and the lion.");

        assertEquals(1, dao.search(job, "the zebra", 10, 0).size());
        assertEquals(0, dao.search(job, "the", 10, 0).size());
        assertEquals(0, dao.countMatches(job, "the and of"));
    }

    @Test
    void quotedPhrasesMatchOnlyTheExactSequence() {
        long job = newJob();
        add(job, "/phrase", "A", "A short guide to quantum computing for beginners.");
        add(job, "/apart", "B", "Computing with quantum dots is a different field.");

        assertEquals(List.of("/phrase"), paths(dao.search(job, "\"quantum computing\"", 10, 0)));
        assertEquals(Set.of("/phrase", "/apart"), new HashSet<>(paths(dao.search(job, "quantum computing", 10, 0))));
    }

    @Test
    void aMinusSignExcludesAWordAndOrOffersAlternatives() {
        long job = newJob();
        add(job, "/apples", "Fruit", "Apples are crisp and sweet.");
        add(job, "/bananas", "Fruit", "Bananas are soft and sweet.");
        add(job, "/both", "Fruit", "Apples and bananas make a good salad.");

        assertEquals(Set.of("/apples", "/both"), new HashSet<>(paths(dao.search(job, "apples", 10, 0))));
        assertEquals(List.of("/apples"), paths(dao.search(job, "sweet -bananas", 10, 0)));
        assertEquals(Set.of("/apples", "/bananas", "/both"), new HashSet<>(paths(dao.search(job, "apples OR bananas", 10, 0))));
    }

    @Test
    void aSearchOnlyLooksInsideTheRequestedJob() {
        long jobA = newJob();
        long jobB = newJob();
        add(jobA, "/a", "A", "shared keyword in the first job");
        add(jobB, "/b", "B", "shared keyword in the second job");

        assertEquals(List.of("/a"), paths(dao.search(jobA, "keyword", 10, 0)));
        assertEquals(List.of("/b"), paths(dao.search(jobB, "keyword", 10, 0)));
        assertEquals(1, dao.countMatches(jobA, "keyword"));
    }

    @Test
    void resultsArePagedWithoutGapsOrRepeatsAndTheTotalIsExact() {
        long job = newJob();
        for (int i = 0; i < 25; i++) {
            add(job, "/n" + i, "Fruit stand " + i, "Fresh banana number " + i + " for sale today.");
        }

        assertEquals(25, dao.countMatches(job, "banana"));
        Set<Long> seen = new HashSet<>();
        for (int offset = 0; offset < 30; offset += 10) {
            List<SearchHit> page = dao.search(job, "banana", 10, offset);
            assertEquals(offset == 20 ? 5 : 10, page.size());
            page.forEach(h -> assertTrue(seen.add(h.id()), "page " + h.id() + " appeared twice"));
        }
        assertEquals(25, seen.size());
    }

    @Test
    void snippetsMarkTheMatchingWordsWithPlainCharactersNotHtml() {
        long job = newJob();
        add(job, "/p", "Port", "<script>alert('x')</script> Every morning the harbour is busy with fishing boats.");

        String snippet = dao.search(job, "harbour", 10, 0).get(0).snippet();

        assertTrue(snippet.contains(PageJdbcDao.MARK_START + "harbour" + PageJdbcDao.MARK_END), snippet);
        assertFalse(snippet.contains("<b>") || snippet.contains("</b>"), "the database must not inject markup");
    }

    @Test
    void aMatchInTheTitleAloneIsFoundAndPagesWithoutTextNeverMatch() {
        long job = newJob();
        add(job, "/zebra", "Zebra facts", "Nothing about stripes here.");
        dao.savePageWithLinks(new NewPage(job, "http://s.test/file.pdf", "s.test", Instant.now(), 200, 1,
                "application/pdf", null, null, null), List.of());
        dao.savePageWithLinks(new NewPage(job, "http://s.test/gone", "s.test", Instant.now(), 404, 1,
                null, null, null, null), List.of());

        assertEquals(List.of("/zebra"), paths(dao.search(job, "zebra", 10, 0)));
        assertEquals(0, dao.countMatches(job, "pdf"));
    }

    @Test
    void whateverIsTypedIntoTheSearchBoxCannotBreakOrInjectAnything() {
        long job = newJob();
        add(job, "/p", "Safe page", "An ordinary page that must survive every hostile query.");
        String[] hostile = {
                "'; DROP TABLE page; --",
                "\" OR 1=1 --",
                "& | ! ( ) : * <-> <3>",
                "\"unterminated quote",
                "))))((((",
                "!!!!! ----- ||||",
                "\\",
                "page' UNION SELECT clean_text FROM page --",
                "a".repeat(3_000),
        };
        for (String query : hostile) {
            dao.search(job, query, 10, 0);            // must not throw
            dao.countMatches(job, query);
        }

        assertEquals(1, dao.countPages(job), "the table and its data are intact");
        assertEquals(1, dao.search(job, "survive", 10, 0).size());
    }

    // ---------------------------------------------------------------- the other read paths

    @Test
    void aSinglePageCanBeReadBackWithItsLinkCount() {
        long job = newJob();
        long id = add(job, "/detail", "The title", "The body text.");

        PageDetail page = dao.findPage(id).orElseThrow();

        assertEquals("The title", page.title());
        assertEquals("The body text.", page.cleanText());
        assertEquals("http://s.test/detail", page.url());
        assertEquals(job, page.jobId());
        assertEquals("text/html", page.contentType());
        assertEquals(1, page.linkCount());
        assertNotNull(page.fetchedAt());
        assertTrue(dao.findPage(id + 1_000_000).isEmpty());
    }

    @Test
    void pageCountsForSeveralJobsComeFromOneQuery() {
        long a = newJob();
        long b = newJob();
        long empty = newJob();
        add(a, "/1", "t", "x");
        add(a, "/2", "t", "x");
        add(b, "/1", "t", "x");

        Map<Long, Long> counts = dao.countPagesByJob(List.of(a, b, empty));

        assertEquals(2L, counts.get(a));
        assertEquals(1L, counts.get(b));
        assertFalse(counts.containsKey(empty), "jobs without pages are simply absent");
        assertTrue(dao.countPagesByJob(List.of()).isEmpty());
    }
}
