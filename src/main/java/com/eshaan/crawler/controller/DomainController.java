package com.eshaan.crawler.controller;

import com.eshaan.crawler.dto.DomainResponse;
import com.eshaan.crawler.service.DomainStateService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** What the crawler knows about the websites it has talked to: robots.txt outcome, pace, breaker state. */
@RestController
@RequestMapping("/domains")
public class DomainController {

    private final DomainStateService domainStates;

    public DomainController(DomainStateService domainStates) {
        this.domainStates = domainStates;
    }

    /** The most recently active hosts first. */
    @GetMapping
    public List<DomainResponse> list(@RequestParam(defaultValue = "50") int limit) {
        return domainStates.recent(Math.clamp(limit, 1, 200)).stream().map(DomainResponse::of).toList();
    }
}
