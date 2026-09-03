package com.eshaan.crawler.repository;

import com.eshaan.crawler.entity.CrawlJob;
import com.eshaan.crawler.entity.Page;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PageRepository extends JpaRepository<Page, Long> {

    long countByCrawlJob(CrawlJob crawlJob);

    boolean existsByCrawlJobAndUrl(CrawlJob crawlJob, String url);

    Optional<Page> findByCrawlJobAndUrl(CrawlJob crawlJob, String url);
}
