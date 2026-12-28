package com.eshaan.crawler.jsp.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import com.eshaan.crawler.jsp.model.PageDetail;
import com.eshaan.crawler.jsp.model.PageSummary;
import com.eshaan.crawler.jsp.model.SearchHit;

/** Reads crawled pages, including PostgreSQL full-text search. */
public final class PageDao {

    private final Database database;

    public PageDao(Database database) {
        this.database = database;
    }

    public List<PageSummary> findByJob(long jobId, int offset, int limit) throws SQLException {
        String sql = """
                SELECT id, depth, http_status, title, url
                FROM page
                WHERE crawl_job_id = ?
                ORDER BY depth, id
                LIMIT ? OFFSET ?
                """;
        try (Connection connection = database.open();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, jobId);
            statement.setInt(2, limit);
            statement.setInt(3, offset);
            try (ResultSet rows = statement.executeQuery()) {
                List<PageSummary> pages = new ArrayList<>();
                while (rows.next()) {
                    pages.add(new PageSummary(
                            rows.getLong("id"),
                            rows.getInt("depth"),
                            rows.getInt("http_status"),
                            rows.getString("title"),
                            rows.getString("url")));
                }
                return pages;
            }
        }
    }

    /** Returns null when there is no page with this id. */
    public PageDetail findById(long id) throws SQLException {
        String sql = """
                SELECT p.id, p.crawl_job_id, p.url, p.title, p.http_status, p.depth,
                       p.content_type, p.fetched_at,
                       LEFT(p.clean_text, 3000) AS preview,
                       LENGTH(p.clean_text) AS text_length,
                       (SELECT COUNT(*) FROM link l WHERE l.source_page_id = p.id) AS link_count
                FROM page p
                WHERE p.id = ?
                """;
        try (Connection connection = database.open();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return null;
                }
                return new PageDetail(
                        rows.getLong("id"),
                        rows.getLong("crawl_job_id"),
                        rows.getString("url"),
                        rows.getString("title"),
                        rows.getInt("http_status"),
                        rows.getInt("depth"),
                        rows.getString("content_type"),
                        rows.getTimestamp("fetched_at"),
                        rows.getString("preview"),
                        rows.getInt("text_length"),
                        rows.getInt("link_count"));
            }
        }
    }

    /** jobId may be null, which means every crawl. Matched words are wrapped in « and ». */
    public List<SearchHit> search(String query, Long jobId, int limit) throws SQLException {
        String sql = """
                SELECT p.id, p.crawl_job_id, p.url, p.title,
                       ts_headline('english', coalesce(p.clean_text, ''), q,
                                   'StartSel=«, StopSel=», MaxWords=30, MinWords=12') AS snippet
                FROM page p, websearch_to_tsquery('english', ?) q
                WHERE p.search_vector @@ q
                """
                + (jobId == null ? "" : " AND p.crawl_job_id = ?")
                + " ORDER BY ts_rank_cd(p.search_vector, q) DESC, p.id LIMIT ?";
        try (Connection connection = database.open();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            statement.setString(index++, query);
            if (jobId != null) {
                statement.setLong(index++, jobId);
            }
            statement.setInt(index, limit);
            try (ResultSet rows = statement.executeQuery()) {
                List<SearchHit> hits = new ArrayList<>();
                while (rows.next()) {
                    hits.add(new SearchHit(
                            rows.getLong("id"),
                            rows.getLong("crawl_job_id"),
                            rows.getString("url"),
                            rows.getString("title"),
                            rows.getString("snippet")));
                }
                return hits;
            }
        }
    }

    public int countMatches(String query, Long jobId) throws SQLException {
        String sql = "SELECT COUNT(*) FROM page p WHERE p.search_vector @@ websearch_to_tsquery('english', ?)"
                + (jobId == null ? "" : " AND p.crawl_job_id = ?");
        try (Connection connection = database.open();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, query);
            if (jobId != null) {
                statement.setLong(2, jobId);
            }
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }
}
