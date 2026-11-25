package com.eshaan.crawler.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;

/**
 * Plain-JDBC data access for the crawl hot path - pages and the links found on them - and for
 * searching what was crawled.
 *
 * <p>Deliberately written against the raw {@code java.sql} API (no JdbcTemplate, no
 * JPA) so each JDBC concept is visible:
 * <ul>
 *   <li>{@link DataSource} / pooled {@link Connection}s (HikariCP behind the scenes)</li>
 *   <li>{@link PreparedStatement} with {@code ?} placeholders - safe against SQL injection</li>
 *   <li>{@link ResultSet} iteration with {@code while (rs.next())}</li>
 *   <li>try-with-resources so every Connection / Statement / ResultSet is closed</li>
 *   <li>manual transactions: {@code setAutoCommit(false)}, {@code commit()}, {@code rollback()}</li>
 *   <li>batching: {@code addBatch()} / {@code executeBatch()}</li>
 *   <li>generated keys: {@code RETURN_GENERATED_KEYS}</li>
 *   <li>SQLState inspection to tell "duplicate row" apart from real failures</li>
 *   <li>PostgreSQL full-text search with bound parameters</li>
 * </ul>
 *
 * <p>The tables are created by the Flyway migrations. A worker never holds a connection while it
 * is waiting on the network - it fetches first, then borrows a connection only for the short
 * insert transaction.
 */
@Repository
public class PageJdbcDao {

    private static final Logger log = LoggerFactory.getLogger(PageJdbcDao.class);

    /** Wrapped around matching words in search snippets. Plain characters, never HTML. */
    public static final String MARK_START = "«";
    public static final String MARK_END = "»";

    /** SQLState for a unique-constraint violation (standard SQL code, defined by the SQL standard). */
    private static final String SQLSTATE_UNIQUE_VIOLATION = "23505";

    private static final String INSERT_PAGE =
            "INSERT INTO page (crawl_job_id, url, domain, fetched_at, http_status, depth, content_type, title, clean_text, "
                    + "content_fingerprint) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

    private static final String INSERT_LINK =
            "INSERT INTO link (source_page_id, target_url, discovered_at) VALUES (?, ?, ?)";

    private static final String COUNT_PAGES =
            "SELECT COUNT(*) FROM page WHERE crawl_job_id = ?";

    private static final String COUNT_LINKS =
            "SELECT COUNT(*) FROM link l JOIN page p ON p.id = l.source_page_id WHERE p.crawl_job_id = ?";

    private static final String SELECT_PAGES =
            "SELECT id, url, title, http_status, depth, fetched_at FROM page "
                    + "WHERE crawl_job_id = ? ORDER BY id LIMIT ? OFFSET ?";

    private static final String SELECT_LINK_TARGETS =
            "SELECT target_url FROM link WHERE source_page_id = ? ORDER BY id";

    private static final String SELECT_PAGE =
            "SELECT p.id, p.crawl_job_id, p.url, p.domain, p.title, p.http_status, p.depth, p.content_type, "
                    + "p.fetched_at, p.clean_text, p.content_fingerprint, "
                    + "(SELECT COUNT(*) FROM link l WHERE l.source_page_id = p.id) AS link_count "
                    + "FROM page p WHERE p.id = ?";

    /**
     * websearch_to_tsquery understands what people type into a search box - plain words, "quoted
     * phrases", OR, and -exclusions - and, unlike to_tsquery, never raises a syntax error whatever
     * it is given. The user's text only ever travels in a bound parameter.
     *
     * <p>Ranking: ts_rank_cd rewards pages where the matching words are close together and
     * counts title matches (weight A) above body matches (weight B). ts_headline (the slow part)
     * only runs on the one page of results being returned, not on every match.
     */
    private static final String SEARCH =
            "SELECT id, url, title, http_status, depth, fetched_at, rank, "
                    + "ts_headline('english', coalesce(clean_text, ''), q, "
                    + "'StartSel=" + MARK_START + ", StopSel=" + MARK_END
                    + ", MaxWords=35, MinWords=12, MaxFragments=2, FragmentDelimiter=\" … \"') AS snippet "
                    + "FROM ("
                    + "  SELECT p.id, p.url, p.title, p.http_status, p.depth, p.fetched_at, p.clean_text, q, "
                    + "         ts_rank_cd(p.search_vector, q) AS rank "
                    + "  FROM page p, websearch_to_tsquery('english', ?) q "
                    + "  WHERE p.crawl_job_id = ? AND p.search_vector @@ q "
                    + "  ORDER BY rank DESC, p.id "
                    + "  LIMIT ? OFFSET ?"
                    + ") ranked ORDER BY rank DESC, id";

    private static final String COUNT_MATCHES =
            "SELECT COUNT(*) FROM page p WHERE p.crawl_job_id = ? "
                    + "AND p.search_vector @@ websearch_to_tsquery('english', ?)";

    private final DataSource dataSource;

    public PageJdbcDao(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    // ------------------------------------------------------------------ writes

    /**
     * Saves a page and all of its outgoing links as ONE atomic unit.
     *
     * <p>Either the page row and every link row are committed together, or nothing is.
     *
     * @return the new page id, or {@link Optional#empty()} if this job already stored
     *         that URL (unique-constraint violation - a duplicate, not an error)
     * @throws JdbcAccessException on any other database failure (the transaction is rolled back)
     */
    public Optional<Long> savePageWithLinks(NewPage page, List<String> linkTargets) {
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);                       // start a manual transaction
            try {
                long pageId = insertPage(conn, page);
                insertLinks(conn, pageId, linkTargets, page);
                conn.commit();                               // page + links become visible together
                return Optional.of(pageId);
            } catch (SQLException e) {
                rollbackQuietly(conn);                       // undo the page insert if links failed
                if (isUniqueViolation(e)) {
                    return Optional.empty();
                }
                throw new JdbcAccessException("could not save page " + page.url(), e);
            } finally {
                restoreAutoCommit(conn);                     // hand the connection back to the pool clean
            }
        } catch (SQLException e) {
            throw new JdbcAccessException("could not obtain a database connection", e);
        }
    }

    private long insertPage(Connection conn, NewPage page) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(INSERT_PAGE, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, page.jobId());
            ps.setString(2, page.url());
            ps.setString(3, page.domain());
            ps.setTimestamp(4, Timestamp.from(page.fetchedAt()));
            ps.setInt(5, page.httpStatus());
            ps.setInt(6, page.depth());
            ps.setString(7, page.contentType());             // null when the server sent no Content-Type
            ps.setString(8, page.title());                   // null for non-HTML and error responses
            ps.setString(9, page.cleanText());               // null is fine for non-HTML responses
            ps.setString(10, page.contentFingerprint());     // SimHash of the text; null when there is no text
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {   // the auto-generated primary key
                if (!keys.next()) {
                    throw new SQLException("insert returned no generated key");
                }
                return keys.getLong("id");
            }
        }
    }

    private void insertLinks(Connection conn, long pageId, List<String> targets, NewPage page)
            throws SQLException {
        if (targets.isEmpty()) {
            return;
        }
        Timestamp discoveredAt = Timestamp.from(page.fetchedAt());
        try (PreparedStatement ps = conn.prepareStatement(INSERT_LINK)) {
            for (String target : targets) {
                ps.setLong(1, pageId);
                ps.setString(2, target);
                ps.setTimestamp(3, discoveredAt);
                ps.addBatch();                               // queue the row...
            }
            ps.executeBatch();                               // ...and send them all in one round trip
        }
    }

    // ------------------------------------------------------------------- reads

    public long countPages(long jobId) {
        return queryCount(COUNT_PAGES, jobId);
    }

    public long countLinks(long jobId) {
        return queryCount(COUNT_LINKS, jobId);
    }

    /** How many pages each of the given jobs has stored, in one query. Jobs with no pages are absent. */
    public Map<Long, Long> countPagesByJob(Collection<Long> jobIds) {
        Map<Long, Long> counts = new HashMap<>();
        if (jobIds.isEmpty()) {
            return counts;
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(jobIds.size(), "?"));
        String sql = "SELECT crawl_job_id, COUNT(*) FROM page WHERE crawl_job_id IN (" + placeholders
                + ") GROUP BY crawl_job_id";           // only '?' markers are concatenated, never user data
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int i = 1;
            for (Long id : jobIds) {
                ps.setLong(i++, id);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    counts.put(rs.getLong(1), rs.getLong(2));
                }
            }
            return counts;
        } catch (SQLException e) {
            throw new JdbcAccessException("could not count pages per job", e);
        }
    }

    /** One page of a job's crawled URLs, oldest first. */
    public List<PageRow> findPages(long jobId, int limit, int offset) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(SELECT_PAGES)) {
            ps.setLong(1, jobId);
            ps.setInt(2, limit);
            ps.setInt(3, offset);
            try (ResultSet rs = ps.executeQuery()) {
                List<PageRow> rows = new ArrayList<>();
                while (rs.next()) {                          // walk the result set row by row
                    rows.add(new PageRow(
                            rs.getLong("id"),
                            rs.getString("url"),
                            rs.getString("title"),
                            rs.getInt("http_status"),
                            rs.getInt("depth"),
                            rs.getTimestamp("fetched_at").toInstant()));
                }
                return rows;
            }
        } catch (SQLException e) {
            throw new JdbcAccessException("could not list pages for job " + jobId, e);
        }
    }

    /** Everything stored about one page, or empty if there is no such page. */
    public Optional<PageDetail> findPage(long pageId) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(SELECT_PAGE)) {
            ps.setLong(1, pageId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new PageDetail(
                        rs.getLong("id"),
                        rs.getLong("crawl_job_id"),
                        rs.getString("url"),
                        rs.getString("domain"),
                        rs.getString("title"),
                        rs.getInt("http_status"),
                        rs.getInt("depth"),
                        rs.getString("content_type"),
                        rs.getTimestamp("fetched_at").toInstant(),
                        rs.getString("clean_text"),
                        rs.getString("content_fingerprint"),
                        rs.getInt("link_count")));
            }
        } catch (SQLException e) {
            throw new JdbcAccessException("could not read page " + pageId, e);
        }
    }

    /** Target URLs of every link found on one page, in discovery order. */
    public List<String> findLinkTargets(long pageId) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(SELECT_LINK_TARGETS)) {
            ps.setLong(1, pageId);
            try (ResultSet rs = ps.executeQuery()) {
                List<String> targets = new ArrayList<>();
                while (rs.next()) {
                    targets.add(rs.getString(1));
                }
                return targets;
            }
        } catch (SQLException e) {
            throw new JdbcAccessException("could not list links for page " + pageId, e);
        }
    }

    // ------------------------------------------------------------------ search

    /**
     * Full-text search within one job, best match first.
     *
     * @param query what the user typed; may contain "quoted phrases", {@code OR} and {@code -excluded}
     *              words. Any text is safe: it is passed as a bound parameter and cannot break the SQL.
     */
    public List<SearchHit> search(long jobId, String query, int limit, int offset) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(SEARCH)) {
            ps.setString(1, query);
            ps.setLong(2, jobId);
            ps.setInt(3, limit);
            ps.setInt(4, offset);
            try (ResultSet rs = ps.executeQuery()) {
                List<SearchHit> hits = new ArrayList<>();
                while (rs.next()) {
                    hits.add(new SearchHit(
                            rs.getLong("id"),
                            rs.getString("url"),
                            rs.getString("title"),
                            rs.getInt("http_status"),
                            rs.getInt("depth"),
                            rs.getTimestamp("fetched_at").toInstant(),
                            rs.getDouble("rank"),
                            rs.getString("snippet")));
                }
                return hits;
            }
        } catch (SQLException e) {
            throw new JdbcAccessException("search failed for job " + jobId, e);
        }
    }

    /** How many pages of the job match the query (for paging through the results). */
    public long countMatches(long jobId, String query) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(COUNT_MATCHES)) {
            ps.setLong(1, jobId);
            ps.setString(2, query);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new JdbcAccessException("could not count matches for job " + jobId, e);
        }
    }

    private long queryCount(String sql, long jobId) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, jobId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new JdbcAccessException("count query failed for job " + jobId, e);
        }
    }

    // ----------------------------------------------------------------- helpers

    /** True if {@code e} (or any chained exception) is a unique-constraint violation. */
    private static boolean isUniqueViolation(SQLException e) {
        for (SQLException cur = e; cur != null; cur = cur.getNextException()) {
            if (SQLSTATE_UNIQUE_VIOLATION.equals(cur.getSQLState())) {
                return true;
            }
        }
        return false;
    }

    private static void rollbackQuietly(Connection conn) {
        try {
            conn.rollback();
        } catch (SQLException e) {
            log.warn("rollback failed: {}", e.toString());
        }
    }

    private static void restoreAutoCommit(Connection conn) {
        try {
            conn.setAutoCommit(true);
        } catch (SQLException e) {
            log.warn("could not restore auto-commit: {}", e.toString());
        }
    }
}
