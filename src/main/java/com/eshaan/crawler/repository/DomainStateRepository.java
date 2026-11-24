package com.eshaan.crawler.repository;

import com.eshaan.crawler.entity.DomainState;
import com.eshaan.crawler.politeness.CircuitBreaker;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DomainStateRepository extends JpaRepository<DomainState, String> {

    /** The most recently updated hosts first (for the dashboard's politeness panel). */
    List<DomainState> findAllByOrderByUpdatedAtDesc(Pageable pageable);

    /** Sets every breaker that is not {@code closed} back to closed; returns how many rows changed. */
    @Modifying
    @Query("update DomainState d set d.breakerState = :closed, d.consecutiveFailures = 0, d.breakerOpenedAt = null "
            + "where d.breakerState <> :closed")
    int resetBreakers(@Param("closed") CircuitBreaker.State closed);
}
