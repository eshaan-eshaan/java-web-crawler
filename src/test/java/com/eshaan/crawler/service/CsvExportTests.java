package com.eshaan.crawler.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eshaan.crawler.jdbc.PageRow;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class CsvExportTests {

    @Test
    void plainValuesAreWrittenAsTheyAre() {
        assertEquals("hello", CsvExport.field("hello"));
        assertEquals("", CsvExport.field(null));
        assertEquals("", CsvExport.field(""));
        assertEquals("http://example.com/a?b=c&d=e", CsvExport.field("http://example.com/a?b=c&d=e"));
    }

    @Test
    void commasQuotesAndLineBreaksForceQuotingWithDoubledQuotes() {
        assertEquals("\"Fish, chips\"", CsvExport.field("Fish, chips"));
        assertEquals("\"He said \"\"hi\"\"\"", CsvExport.field("He said \"hi\""));
        assertEquals("\"two\nlines\"", CsvExport.field("two\nlines"));
    }

    @Test
    void cellsThatWouldRunAsSpreadsheetFormulasAreDefused() {
        assertEquals("'=1+1", CsvExport.field("=1+1"));
        assertEquals("'+1", CsvExport.field("+1"));
        assertEquals("'-2", CsvExport.field("-2"));
        assertEquals("'@SUM(A1)", CsvExport.field("@SUM(A1)"));
        assertEquals("\"'=HYPERLINK(\"\"http://evil\"\",\"\"click\"\")\"", CsvExport.field("=HYPERLINK(\"http://evil\",\"click\")"));
        assertEquals("a=b", CsvExport.field("a=b"), "only a LEADING = starts a formula");
    }

    @Test
    void theReportHasABomAHeaderAndWindowsLineEndings() {
        List<PageRow> rows = List.of(
                new PageRow(1, "http://a.test/", "Home, sweet home", 200, 0, Instant.parse("2026-01-02T03:04:05Z")),
                new PageRow(2, "http://a.test/missing", null, 404, 1, Instant.parse("2026-01-02T03:04:06Z")));

        String csv = CsvExport.pagesToCsv(rows);

        assertTrue(csv.startsWith(CsvExport.UTF8_BOM + "id,url,http_status,depth,fetched_at,title\r\n"));
        assertEquals(List.of(
                        CsvExport.UTF8_BOM + "id,url,http_status,depth,fetched_at,title",
                        "1,http://a.test/,200,0,2026-01-02T03:04:05Z,\"Home, sweet home\"",
                        "2,http://a.test/missing,404,1,2026-01-02T03:04:06Z,"),
                List.of(csv.split("\r\n")));
    }
}
