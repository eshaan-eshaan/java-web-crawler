package com.eshaan.crawler.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eshaan.crawler.config.CrawlerProperties;
import com.eshaan.crawler.service.ContentExtractorService.ExtractedContent;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** The boilerplate remover, on pages shaped like real ones. */
class ContentExtractorServiceTests {

    private static final String LONG_PROSE =
            "Quantum computers use qubits, which can be zero, one, or both at once, so they can explore many "
                    + "possibilities in parallel. Unlike classical bits, qubits are fragile, and keeping them stable "
                    + "long enough to finish a calculation is the main engineering challenge today.";

    private final ContentExtractorService extractor = new ContentExtractorService(CrawlerProperties.defaults());

    private ExtractedContent extract(String html) {
        return extractor.extract(html, "http://example.test/");
    }

    private static void assertContains(String text, String expected) {
        assertTrue(text.contains(expected), "expected the text to contain [" + expected + "] but it was:\n" + text);
    }

    private static void assertMissing(String text, String unwanted) {
        assertFalse(text.contains(unwanted), "expected the text NOT to contain [" + unwanted + "] but it was:\n" + text);
    }

    @Test
    void anArticleIsExtractedWithoutNavigationFooterSidebarOrCookieBanner() {
        ExtractedContent page = extract("""
                <html><head><title>  Quantum   Computing Explained </title></head><body>
                <header><a href="/">Home</a> <a href="/about">About us</a></header>
                <nav><ul><li><a href="/a">Menu item one</a></li><li><a href="/b">Menu item two</a></li></ul></nav>
                <main><article>
                  <h1>Quantum computing explained</h1>
                  <p>%s</p>
                  <p>Researchers disagree about when this will matter for ordinary software, but most expect gradual progress.</p>
                </article></main>
                <aside class="sidebar"><h3>Popular posts</h3><ul><li><a href="/x">Ten tips</a></li></ul></aside>
                <div class="cookie-banner">We use cookies to improve your experience. <button>Accept</button></div>
                <footer><p>Copyright 2026 Example Corp. All rights reserved.</p></footer>
                <script>var tracking = 'secret-tracking-code';</script>
                </body></html>
                """.formatted(LONG_PROSE));

        assertEquals("Quantum Computing Explained", page.title());
        assertContains(page.cleanText(), "qubits, which can be zero, one, or both at once");
        assertContains(page.cleanText(), "gradual progress");
        for (String junk : new String[]{"Menu item", "Popular posts", "cookies", "Copyright", "tracking", "Home", "Ten tips"}) {
            assertMissing(page.cleanText(), junk);
        }
        assertTrue(page.cleanText().startsWith("Quantum computing explained\n\n"), "the heading is its own paragraph");
    }

    @Test
    void withoutArticleTagsTheBlockFullOfProseWins() {
        ExtractedContent page = extract("""
                <html><body>
                <div id="top"><a href="/1">Link one</a> <a href="/2">Link two</a> <a href="/3">Link three</a></div>
                <div class="wrapper"><div class="entry">
                  <p>First, the harbour opens at dawn, when the fishing boats return, heavy with the night's catch, and the market fills quickly.</p>
                  <p>Second, the buyers arrive early, argue loudly, and leave satisfied, because the prices are fair, the fish is fresh, and everyone knows it.</p>
                </div></div>
                <div class="links"><a href="/a">alpha</a> | <a href="/b">beta</a> | <a href="/c">gamma</a></div>
                </body></html>
                """);

        assertContains(page.cleanText(), "harbour opens at dawn");
        assertContains(page.cleanText(), "buyers arrive early");
        assertMissing(page.cleanText(), "Link one");
        assertMissing(page.cleanText(), "alpha");
    }

    @Test
    void aFurnitureWordIsForgivenWhenTheSameNameAlsoSaysContent() {
        ExtractedContent page = extract("<html><body><div class=\"sidebar-content\"><p>" + LONG_PROSE + "</p></div>"
                + "<div class=\"sidebar\"><p>A short note that belongs to the sidebar, with commas, and enough words to count.</p></div>"
                + "</body></html>");

        assertContains(page.cleanText(), "qubits");
        assertMissing(page.cleanText(), "belongs to the sidebar");
    }

    @Test
    void aWrapperAroundTheArticleIsNeverThrownAway() {
        ExtractedContent page = extract("<html><body><div class=\"page-with-sidebar\"><article><p>" + LONG_PROSE
                + "</p></article></div></body></html>");
        assertContains(page.cleanText(), "qubits");
    }

    @Test
    void linksInsideProseStayButLinkOnlyParagraphsGo() {
        ExtractedContent page = extract("<html><body><article><p>Read the <a href=\"/guide\">user guide</a> before you begin, "
                + "because the setup has several steps, and each one matters for the next. " + LONG_PROSE + "</p>"
                + "<p><a href=\"/more\">Read more</a></p></article></body></html>");

        assertContains(page.cleanText(), "Read the user guide before you begin");
        assertMissing(page.cleanText(), "Read more");
    }

    @Test
    void listItemsBecomeBulletedParagraphs() {
        ExtractedContent page = extract("<html><body><article><p>" + LONG_PROSE + "</p><ul>"
                + "<li>First reason to care about error correction</li><li>Second reason to care about cooling</li></ul></article></body></html>");

        assertContains(page.cleanText(), "• First reason to care about error correction");
        assertContains(page.cleanText(), "\n\n• Second reason to care about cooling");
    }

    @Test
    void inlineFormattingNeitherSplitsWordsNorGluesThemTogether() {
        ExtractedContent page = extract("<html><body><article><p>Hel<b>lo</b> <i>wor</i>ld, and also <a href=\"/x\">a link</a>, then "
                + "<em>emphasis</em>! " + LONG_PROSE + "</p></article></body></html>");

        assertContains(page.cleanText(), "Hello world, and also a link, then emphasis!");
    }

    @Test
    void aHeadingWithNothingUnderItIsDroppedButOneInTheMiddleStays() {
        ExtractedContent page = extract("<html><body><article><h1>Main title</h1><p>" + LONG_PROSE + "</p>"
                + "<h2>A middle section</h2><p>Some text that belongs under the middle heading, with commas, and a few more words.</p>"
                + "<h2>Related pages</h2><ul><li><a href=\"/a\">First related page</a></li><li><a href=\"/b\">Second</a></li></ul>"
                + "</article></body></html>");

        assertContains(page.cleanText(), "A middle section");
        assertContains(page.cleanText(), "belongs under the middle heading");
        assertMissing(page.cleanText(), "Related pages");
        assertMissing(page.cleanText(), "First related page");
    }

    @Test
    void hiddenElementsAreIgnored() {
        ExtractedContent page = extract("<html><body><article><p>" + LONG_PROSE + "</p>"
                + "<p hidden>secret hidden paragraph</p><p style=\"display:none\">secret styled paragraph</p>"
                + "<p aria-hidden=\"true\">secret aria paragraph</p></article></body></html>");

        assertContains(page.cleanText(), "qubits");
        assertMissing(page.cleanText(), "secret");
    }

    @Test
    void contentThatAStreamingFrameworkShipsInsideAHiddenSegmentIsStillRead() {
        // Shaped like a real Next.js page: the whole app sits in <div hidden id="S:0">, moved into place by a script.
        ExtractedContent page = extract("<html><head><title>Coverflow</title></head><body>"
                + "<nav><a href=\"/a\">Menu one</a> <a href=\"/b\">Menu two</a></nav>"
                + "<template id=\"B:0\"></template>"
                + "<div hidden id=\"S:0\"><div><main><h2>Coverflow Gallery</h2><p>" + LONG_PROSE + "</p>"
                + "<p hidden>this paragraph is genuinely hidden</p></main></div></div>"
                + "<script>$RC(\"B:0\",\"S:0\")</script></body></html>");

        assertContains(page.cleanText(), "qubits, which can be zero");
        assertContains(page.cleanText(), "Coverflow Gallery");
        assertMissing(page.cleanText(), "Menu one");
        assertMissing(page.cleanText(), "genuinely hidden");
    }

    @Test
    void anOrdinaryHiddenBlockStillStaysHiddenEvenIfItHasAnId() {
        ExtractedContent page = extract("<html><body><article><p>" + LONG_PROSE + "</p></article>"
                + "<div hidden id=\"cookie-settings\"><p>Secret settings panel that is never shown to visitors, "
                + "with commas, and plenty of words in it.</p></div>"
                + "<div hidden id=\"S:abc\"><p>not a React segment id, so it stays hidden</p></div></body></html>");

        assertContains(page.cleanText(), "qubits");
        assertMissing(page.cleanText(), "Secret settings");
        assertMissing(page.cleanText(), "not a React segment");
    }

    @Test
    void mainIsNarrowedToTheArticleInsideIt() {
        ExtractedContent page = extract("<html><body><main><article><p>" + LONG_PROSE + " " + LONG_PROSE + "</p></article>"
                + "<div class=\"more-stories\"><p>Another story you might like, with a short teaser, nothing more.</p></div>"
                + "</main></body></html>");

        assertContains(page.cleanText(), "qubits");
        assertMissing(page.cleanText(), "Another story");
    }

    @Test
    void textInOtherScriptsSurvives() {
        String hindi = "यह एक परीक्षण वाक्य है, "
                + "जिसमें हिंदी में पर्याप्त पाठ है।";
        ExtractedContent page = extract("<html><body><article><p>" + hindi + " " + LONG_PROSE + "</p></article></body></html>");
        assertContains(page.cleanText(), hindi);
    }

    // ---------------------------------------------------------------- never empty-handed, never crashing

    @Test
    void aThinPageFallsBackToThePlainBodyText() {
        assertEquals("Hello", extract("<html><body><div>Hello</div></body></html>").cleanText());
        assertEquals("only a link here",
                extract("<html><body><div><a href=\"/x\">only a link here</a></div></body></html>").cleanText(),
                "the heuristic would drop a lone link, so the plain text is used instead");
    }

    @Test
    void oddInputNeverFailsAndNeverReturnsNull() {
        assertEquals("", extract("").cleanText());
        assertEquals("", extractor.extract(null, null).cleanText());
        assertEquals("just text", extract("just text").cleanText());
        assertEquals("", extract("<html><head><title>only a title</title></head></html>").cleanText());
        assertEquals("only a title", extract("<html><head><title>only a title</title></head></html>").title());
        assertEquals("", extract("<p></p><div> </div>").cleanText());
    }

    @Test
    void aMegabyteOfInlineScriptIsIgnoredQuickly() {
        String script = "<script>" + "var x = 'junk junk junk';".repeat(50_000) + "</script>";
        ExtractedContent page = assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                extract("<html><body>" + script + "<article><p>" + LONG_PROSE + "</p></article></body></html>"));
        assertContains(page.cleanText(), "qubits");
        assertMissing(page.cleanText(), "junk");
    }

    @Test
    void unclosedTagsAndGarbageAreTolerated() {
        ExtractedContent page = extract("<html><body><article><p>" + LONG_PROSE + "<p>second <b>paragraph <i>never closed");
        assertContains(page.cleanText(), "qubits");
        assertContains(page.cleanText(), "second paragraph never closed");
    }

    // ---------------------------------------------------------------- the title

    @Test
    void theTitleFallsBackToTheFirstHeadingThenToOpenGraph() {
        assertEquals("A heading", extract("<html><head><title> </title></head><body><h1>A heading</h1></body></html>").title());
        assertEquals("From og", extract("<html><head><meta property=\"og:title\" content=\" From og \"></head><body></body></html>").title());
        assertEquals("", extract("<html><body><p>nothing</p></body></html>").title());
    }

    // ---------------------------------------------------------------- size limit

    @Test
    void longTextIsCutAtAParagraphBoundary() {
        ContentExtractorService small = new ContentExtractorService(CrawlerProperties.defaults().withEngine(
                new CrawlerProperties.Engine(50, 200, 1800, 500, false, 500, 5_000, 10)));
        StringBuilder html = new StringBuilder("<html><body><article>");
        for (int i = 0; i < 20; i++) {
            html.append("<p>Paragraph number ").append(i).append(" has exactly enough words to be a sentence, ")
                    .append("with commas, and it ends here.</p>");
        }
        String text = small.extract(html.append("</article></body></html>").toString(), "http://example.test/").cleanText();

        assertTrue(text.length() <= 500, "length was " + text.length());
        assertTrue(text.endsWith("it ends here."), "cut between paragraphs, not in the middle of one: ..." +
                text.substring(Math.max(0, text.length() - 30)));
    }
}
