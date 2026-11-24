package com.eshaan.crawler.repository;

import com.eshaan.crawler.entity.DomainState;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DomainStateRepository extends JpaRepository<DomainState, String> {

    /** The most recently updated hosts first (for the dashboard's politeness panel). */
    List<DomainState> findAllByOrderByUpdatedAtDesc(Pageable pageable);
}
