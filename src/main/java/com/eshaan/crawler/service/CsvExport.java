package com.eshaan.crawler.service;

import com.eshaan.crawler.jdbc.PageRow;
import java.util.List;

/**
 * Writes a job's crawled pages as a CSV file that opens correctly in Excel.
 *
 * <p>Two details matter more than they look:
 * <ul>
 *   <li><b>Quoting</b> (RFC 4180): a field containing a comma, quote or line break is wrapped in
 *       quotes, with inner quotes doubled - page titles are free text and routinely contain commas.</li>
 *   <li><b>CSV injection</b>: a spreadsheet treats a cell that starts with {@code =}, {@code +},
 *       {@code -} or {@code @} as a <em>formula</em>. A hostile page could set its title to
 *       {@code =HYPERLINK(...)} and have it run on whoever opens the report. Such cells get a
 *       leading apostrophe, which makes the spreadsheet show them as plain text.</li>
 * </ul>
 */
public final class CsvExport {

    private static final String HEADER = "id,url,http_status,depth,fetched_at,title";

    /** Lets Excel recognise the file as UTF-8 so titles in any script display correctly. */
    public static final String UTF8_BOM = "﻿";

    private CsvExport() {
    }

    public static String pagesToCsv(List<PageRow> pages) {
        StringBuilder csv = new StringBuilder(UTF8_BOM).append(HEADER).append("\r\n");
        for (PageRow page : pages) {
            csv.append(page.id()).append(',')
                    .append(field(page.url())).append(',')
                    .append(page.httpStatus()).append(',')
                    .append(page.depth()).append(',')
                    .append(page.fetchedAt()).append(',')
                    .append(field(page.title())).append("\r\n");
        }
        return csv.toString();
    }

    /** One CSV cell: defused against formula injection, then quoted if it needs it. */
    static String field(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        String safe = value;
        char first = safe.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            safe = "'" + safe;
        }
        boolean needsQuotes = safe.indexOf(',') >= 0 || safe.indexOf('"') >= 0
                || safe.indexOf('\n') >= 0 || safe.indexOf('\r') >= 0;
        return needsQuotes ? "\"" + safe.replace("\"", "\"\"") + "\"" : safe;
    }
}
