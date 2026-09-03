package com.eshaan.crawler.repository;

import com.eshaan.crawler.entity.CrawlJob;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CrawlJobRepository extends JpaRepository<CrawlJob, Long> {
}
