package com.eshaan.crawler.controller;

import com.eshaan.crawler.dto.PageDetailResponse;
import com.eshaan.crawler.jdbc.PageDetail;
import com.eshaan.crawler.jdbc.PageJdbcDao;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Reading one crawled page. */
@RestController
@RequestMapping("/pages")
public class PageController {

    private final PageJdbcDao pageDao;

    public PageController(PageJdbcDao pageDao) {
        this.pageDao = pageDao;
    }

    /** The full clean text and details of one page. */
    @GetMapping("/{pageId}")
    public PageDetailResponse get(@PathVariable Long pageId) {
        PageDetail page = pageDao.findPage(pageId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no page " + pageId));
        return PageDetailResponse.of(page, pageDao.findLinkTargets(pageId));
    }
}
