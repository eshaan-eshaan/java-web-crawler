package com.eshaan.crawler.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * One outgoing link found on a crawled {@link Page}: the edges of the crawl graph.
 *
 * <p>This entity exists so Hibernate creates and owns the {@code link} table
 * (columns, foreign key, index). The rows themselves are written with plain JDBC
 * by {@code PageJdbcDao}, in the same transaction as the page they belong to.
 */
@Entity
@Table(name = "link", indexes = @Index(name = "idx_link_source", columnList = "source_page_id"))
public class Link {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "source_page_id", nullable = false)
    private Page sourcePage;

    @Column(name = "target_url", nullable = false, length = 2048)
    private String targetUrl;

    @Column(name = "discovered_at", nullable = false)
    private Instant discoveredAt;

    protected Link() {
        // for JPA
    }

    public Long getId() {
        return id;
    }

    public Page getSourcePage() {
        return sourcePage;
    }

    public String getTargetUrl() {
        return targetUrl;
    }

    public Instant getDiscoveredAt() {
        return discoveredAt;
    }
}
