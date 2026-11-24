package com.eshaan.crawler.repository;

import com.eshaan.crawler.entity.CrawlJob;
import com.eshaan.crawler.entity.CrawlStatus;
import java.util.Collection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CrawlJobRepository extends JpaRepository<CrawlJob, Long> {

    /** Moves every job that is currently in one of the {@code from} states to {@code to}; returns how many. */
    @Modifying
    @Query("update CrawlJob j set j.status = :to where j.status in :from")
    int changeStatus(@Param("from") Collection<CrawlStatus> from, @Param("to") CrawlStatus to);
}
