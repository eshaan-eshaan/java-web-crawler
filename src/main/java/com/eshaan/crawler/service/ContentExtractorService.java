package com.eshaan.crawler.service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Service;

/**
 * Turns raw HTML into clean, readable text.
 *
 * <p>Milestone 1: strip obvious non-content elements and take the body text.
 * A proper readability-style boilerplate remover lands in milestone 4.
 */
@Service
public class ContentExtractorService {

    private static final String NON_CONTENT_SELECTOR =
            "script, style, noscript, template, svg, nav, header, footer, form, iframe";

    public ExtractedContent extract(String html, String baseUri) {
        Document document = Jsoup.parse(html, baseUri);
        document.select(NON_CONTENT_SELECTOR).remove();

        String title = document.title();
        Element body = document.body();
        String cleanText = body == null ? "" : body.text();

        return new ExtractedContent(title, cleanText);
    }

    public record ExtractedContent(String title, String cleanText) {
    }
}
