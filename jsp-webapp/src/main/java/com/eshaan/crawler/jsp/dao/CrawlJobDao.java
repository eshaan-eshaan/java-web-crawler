package com.eshaan.crawler.jsp.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.eshaan.crawler.jsp.model.CrawlJob;

/** Reads crawl jobs. This web interface only runs SELECT statements. */
public final class CrawlJobDao {

    private static final String SELECT_JOBS = """
            SELECT j.id, j.created_at, j.status, j.max_depth, j.max_pages, j.domain_scope,
                   j.error_count, j.robots_skipped, j.circuit_skipped, j.retry_count, j.sitemap_urls,
                   (SELECT COUNT(*) FROM page p WHERE p.crawl_job_id = j.id) AS page_count,
                   (SELECT MIN(s.url) FROM crawl_job_seed_url s WHERE s.crawl_job_id = j.id) AS seed_url
            FROM crawl_job j
            """;

    private final Database database;

    public CrawlJobDao(Database database) {
        this.database = database;
    }

    public List<CrawlJob> findAll() throws SQLException {
        try (Connection connection = database.open();
             PreparedStatement statement = connection.prepareStatement(SELECT_JOBS + " ORDER BY j.id DESC");
             ResultSet rows = statement.executeQuery()) {
            List<CrawlJob> jobs = new ArrayList<>();
            while (rows.next()) {
                jobs.add(map(rows));
            }
            return jobs;
        }
    }

    /** Returns null when there is no job with this id. */
    public CrawlJob findById(long id) throws SQLException {
        try (Connection connection = database.open();
             PreparedStatement statement = connection.prepareStatement(SELECT_JOBS + " WHERE j.id = ?")) {
            statement.setLong(1, id);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? map(rows) : null;
            }
        }
    }

    public Map<String, Long> totals() throws SQLException {
        String sql = """
                SELECT (SELECT COUNT(*) FROM crawl_job) AS jobs,
                       (SELECT COUNT(*) FROM page) AS pages,
                       (SELECT COUNT(*) FROM link) AS links
                """;
        try (Connection connection = database.open();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rows = statement.executeQuery()) {
            rows.next();
            Map<String, Long> totals = new LinkedHashMap<>();
            totals.put("jobs", rows.getLong("jobs"));
            totals.put("pages", rows.getLong("pages"));
            totals.put("links", rows.getLong("links"));
            return totals;
        }
    }

    private static CrawlJob map(ResultSet rows) throws SQLException {
        return new CrawlJob(
                rows.getLong("id"),
                rows.getTimestamp("created_at"),
                rows.getString("status"),
                rows.getInt("max_depth"),
                rows.getInt("max_pages"),
                rows.getString("domain_scope"),
                rows.getInt("error_count"),
                rows.getInt("robots_skipped"),
                rows.getInt("circuit_skipped"),
                rows.getInt("retry_count"),
                rows.getInt("sitemap_urls"),
                rows.getInt("page_count"),
                rows.getString("seed_url"));
    }
}
