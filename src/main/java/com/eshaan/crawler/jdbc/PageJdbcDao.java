package com.eshaan.crawler.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;

/**
 * Plain-JDBC data access for the crawl hot path: pages and the links found on them.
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
 * </ul>
 *
 * <p>The tables themselves are created by Hibernate from the {@code Page} and {@code Link}
 * entities; JPA keeps owning {@code CrawlJob}. A worker never holds a connection while it
 * is waiting on the network - it fetches first, then borrows a connection only for the
 * short insert transaction.
 */
@Repository
public class PageJdbcDao {

    private static final Logger log = LoggerFactory.getLogger(PageJdbcDao.class);

    /** SQLState for a unique-constraint violation (standard SQL code, defined by the SQL standard). */
    private static final String SQLSTATE_UNIQUE_VIOLATION = "23505";

    private static final String INSERT_PAGE =
            "INSERT INTO page (crawl_job_id, url, domain, fetched_at, http_status, depth, content_type, clean_text) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";

    private static final String INSERT_LINK =
            "INSERT INTO link (source_page_id, target_url, discovered_at) VALUES (?, ?, ?)";

    private static final String COUNT_PAGES =
            "SELECT COUNT(*) FROM page WHERE crawl_job_id = ?";

    private static final String COUNT_LINKS =
            "SELECT COUNT(*) FROM link l JOIN page p ON p.id = l.source_page_id WHERE p.crawl_job_id = ?";

    private static final String SELECT_PAGES =
            "SELECT id, url, http_status, depth, fetched_at FROM page "
                    + "WHERE crawl_job_id = ? ORDER BY id LIMIT ? OFFSET ?";

    private static final String SELECT_LINK_TARGETS =
            "SELECT target_url FROM link WHERE source_page_id = ? ORDER BY id";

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
            ps.setString(8, page.cleanText());               // null is fine for non-HTML responses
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
