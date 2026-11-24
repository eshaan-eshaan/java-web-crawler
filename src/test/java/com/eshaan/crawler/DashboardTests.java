package com.eshaan.crawler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Guards the dashboard's source files - there is no browser in the test run, so these checks stand
 * in for the mistakes a browser would otherwise reveal: a typo in an element id, or markup that the
 * Content-Security-Policy would silently refuse to run.
 */
class DashboardTests {

    private static String read(String name) throws IOException {
        try (InputStream in = DashboardTests.class.getResourceAsStream("/static/" + name)) {
            assertNotNull(in, "missing static file " + name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Set<String> matches(Pattern pattern, String text) {
        Set<String> found = new HashSet<>();
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            found.add(m.group(1));
        }
        return found;
    }

    @Test
    void textFromCrawledPagesIsNeverTurnedIntoMarkup() throws IOException {
        String js = read("app.js");
        for (String forbidden : new String[]{"innerHTML", "outerHTML", "insertAdjacentHTML", "document.write",
                "eval(", "new Function", "setTimeout(\"", "setInterval(\"", "createContextualFragment", "srcdoc"}) {
            assertFalse(js.contains(forbidden),
                    "app.js must not use " + forbidden + ": crawled text is untrusted and may only ever be written as text");
        }
    }

    @Test
    void thePageWorksUnderAStrictContentSecurityPolicy() throws IOException {
        String html = read("index.html");
        assertFalse(Pattern.compile("<script(?![^>]*\\bsrc=)[^>]*>").matcher(html).find(), "no inline <script>");
        assertFalse(Pattern.compile("\\son[a-z]+\\s*=").matcher(html).find(), "no inline event handlers such as onclick=");
        assertFalse(Pattern.compile("<[^>]+\\sstyle\\s*=").matcher(html).find(), "no inline style= attributes");
        assertFalse(html.contains("<style"), "no <style> blocks");
        assertFalse(Pattern.compile("(src|href)=\"https?://").matcher(html).find(), "no third-party files");
        assertFalse(read("style.css").contains("@import"), "no stylesheet imports");
        assertFalse(read("style.css").contains("url(http"), "no remote assets in the stylesheet");
    }

    @Test
    void everyElementTheScriptLooksUpExistsInThePage() throws IOException {
        String html = read("index.html");
        String js = read("app.js");

        Set<String> htmlIds = matches(Pattern.compile("\\sid=\"([^\"]+)\""), html);
        Set<String> wanted = matches(Pattern.compile("\\$\\('([A-Za-z0-9_-]+)'\\)"), js);
        assertTrue(htmlIds.size() >= 25 && wanted.size() >= 25, "sanity: the patterns really found the ids ("
                + htmlIds.size() + " in the page, " + wanted.size() + " used by the script)");

        wanted.removeAll(htmlIds);
        assertTrue(wanted.isEmpty(), "app.js looks up ids that index.html does not have: " + wanted);
    }

    @Test
    void everyIconThePageAsksForIsDefined() throws IOException {
        Set<String> used = matches(Pattern.compile("data-icon=\"([a-z-]+)\""), read("index.html"));
        String js = read("app.js");
        used.addAll(matches(Pattern.compile("icon\\('([a-z-]+)'"), js));
        used.addAll(matches(Pattern.compile("icon: '([a-z-]+)'"), js));

        Set<String> defined = matches(Pattern.compile("\\n    ([a-z]+): \\["), js);
        used.removeAll(defined);
        assertTrue(used.isEmpty(), "icons used but not defined in ICON_PATHS: " + used);
    }

    @Test
    void theDocumentsBasicsAreInPlace() throws IOException {
        String html = read("index.html");
        assertTrue(html.startsWith("<!doctype html>"));
        assertTrue(html.contains("<html lang=\"en\">"));
        assertTrue(html.contains("name=\"viewport\""));
        assertEquals(1, matches(Pattern.compile("(<h1)"), html).size());
        assertTrue(html.contains("class=\"skip-link\""), "keyboard users can jump past the header");
        for (String file : new String[]{"favicon.svg", "style.css"}) {
            assertFalse(read(file).isBlank());
        }
    }
}
