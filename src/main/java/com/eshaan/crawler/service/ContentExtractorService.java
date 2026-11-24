package com.eshaan.crawler.service;

import com.eshaan.crawler.config.CrawlerProperties;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeTraversor;
import org.jsoup.select.NodeVisitor;
import org.springframework.stereotype.Service;

/**
 * Turns a web page into the text a person would actually read - no menus, no footers, no cookie
 * banners, no "related articles".
 *
 * <p>A readability-style heuristic, in four steps:
 * <ol>
 *   <li><b>Remove what is never content</b>: scripts, styles, forms, navigation, headers, footers,
 *       sidebars, hidden elements - and any element whose class or id looks like page furniture
 *       ({@code cookie-banner}, {@code share-buttons}, {@code related-posts}...) unless the same
 *       name also says it is the content ({@code main}, {@code article}, {@code post}...).</li>
 *   <li><b>Find the main content block.</b> If the page declares one ({@code <article>},
 *       {@code <main>}) use it. Otherwise score every block by the paragraphs of real prose inside
 *       it (long, with commas, little link text) and pick the winner - the way a reader's eye
 *       lands on the biggest block of sentences.</li>
 *   <li><b>Write it out as paragraphs</b>, one per block-level element, blank line between them,
 *       dropping short paragraphs that are nothing but links (leftover menus).</li>
 *   <li><b>Never come back empty-handed</b>: if the heuristic found almost nothing, fall back to the
 *       plain text of the whole body.</li>
 * </ol>
 *
 * <p>It is a heuristic: it will sometimes keep a stray caption or lose a short sidebar note, and
 * that is accepted. Production alternatives are Mozilla's Readability or Boilerpipe.
 */
@Service
public class ContentExtractorService {

    /** Elements that are never part of the readable content. */
    private static final String NEVER_CONTENT =
            "script, style, noscript, template, svg, canvas, iframe, object, embed, form, button, input, "
                    + "select, textarea, nav, header, footer, aside, dialog, "
                    + "[role=navigation], [role=banner], [role=contentinfo], [role=complementary], [role=search], "
                    + "[aria-hidden=true], [hidden], [style*=\"display:none\"], [style*=\"display: none\"]";

    /** Class / id words that mark page furniture. */
    private static final Pattern FURNITURE = Pattern.compile(
            "(?i)(^|[\\s_-])(nav|navbar|navigation|menu|sidebar|footer|header|comment|comments|advert|ad|ads|banner|"
                    + "promo|share|sharing|social|cookie|cookies|consent|popup|modal|breadcrumb|breadcrumbs|related|"
                    + "newsletter|subscribe|toolbar|pagination)([\\s_-]|$)");

    /** ...unless the same class / id also says "this is the content". */
    private static final Pattern LOOKS_LIKE_CONTENT = Pattern.compile(
            "(?i)(^|[\\s_-])(article|body|column|content|main|post|entry|text|story)([\\s_-]|$)");

    private static final Set<String> BLOCK_TAGS = Set.of(
            "p", "div", "section", "article", "main", "li", "ul", "ol", "dl", "dt", "dd", "tr", "td", "th",
            "table", "thead", "tbody", "h1", "h2", "h3", "h4", "h5", "h6", "pre", "blockquote", "figure",
            "figcaption", "address", "hr", "details", "summary", "fieldset", "br", "body");

    private static final Set<String> HEADING_TAGS = Set.of("h1", "h2", "h3", "h4", "h5", "h6");

    /** If the heuristic finds fewer characters than this, the plain body text is used instead. */
    private static final int MIN_USEFUL_CHARS = 40;

    private static final int MAX_TITLE_CHARS = 500;

    private final int maxTextChars;

    public ContentExtractorService(CrawlerProperties properties) {
        this.maxTextChars = properties.engine().maxTextChars();
    }

    /** What was extracted: the page title and its readable text (paragraphs separated by a blank line). */
    public record ExtractedContent(String title, String cleanText) {
    }

    public ExtractedContent extract(String html, String baseUri) {
        Document document = Jsoup.parse(html == null ? "" : html, baseUri == null ? "" : baseUri);
        String title = titleOf(document);

        Element body = document.body();
        if (body == null) {
            return new ExtractedContent(title, "");
        }
        String plain = normalize(body.text());           // taken before anything is removed, for the fallback

        removeFurniture(body);
        Element main = findMainContent(body);
        String text = paragraphsOf(main);
        if (text.length() < MIN_USEFUL_CHARS && plain.length() > text.length()) {
            text = plain;
        }
        return new ExtractedContent(title, truncate(text));
    }

    // ------------------------------------------------------------------ title

    private static String titleOf(Document document) {
        String title = normalize(document.title());
        if (title.isEmpty()) {
            Element h1 = document.selectFirst("h1");
            title = h1 == null ? "" : normalize(h1.text());
        }
        if (title.isEmpty()) {
            Element og = document.selectFirst("meta[property=og:title]");
            title = og == null ? "" : normalize(og.attr("content"));
        }
        return title.length() > MAX_TITLE_CHARS ? title.substring(0, MAX_TITLE_CHARS) : title;
    }

    // ------------------------------------------------------------------ step 1: remove furniture

    /**
     * React / Next.js "streaming" pages send their real content inside {@code <div hidden id="S:0">}
     * and move it into place with a tiny script ({@code $RC("B:0","S:0")}). A browser runs that script, so
     * people see the content; this crawler does not, so it has to read the content where it sits.
     * Without this, the {@code hidden} rule below would throw away the entire page.
     */
    private static final Pattern STREAMED_SEGMENT_ID = Pattern.compile("S:\\d+");

    private static void revealStreamedContent(Element body) {
        for (Element segment : body.select("[hidden]")) {
            if (STREAMED_SEGMENT_ID.matcher(segment.id()).matches()) {
                segment.removeAttr("hidden");
            }
        }
    }

    private static void removeFurniture(Element body) {
        revealStreamedContent(body);
        body.select(NEVER_CONTENT).remove();

        for (Element element : new ArrayList<>(body.getAllElements())) {
            if (element == body || element.parent() == null) {
                continue;                                  // the body itself, or already removed with an ancestor
            }
            String tag = element.normalName();
            if (tag.equals("main") || tag.equals("article")) {
                continue;
            }
            String names = element.className() + " " + element.id();
            if (names.isBlank()) {
                continue;
            }
            if (FURNITURE.matcher(names).find()
                    && !LOOKS_LIKE_CONTENT.matcher(names).find()
                    && element.selectFirst("article, main") == null) {      // never remove a wrapper of the content
                element.remove();
            }
        }
    }

    // ------------------------------------------------------------------ step 2: find the main block

    private static Element findMainContent(Element body) {
        // The page says where its content is: trust it if there is a decent amount of text.
        Element declared = null;
        for (Element candidate : body.select("article, main, [role=main]")) {
            if (candidate.text().length() >= 200
                    && (declared == null || candidate.text().length() > declared.text().length())) {
                declared = candidate;
            }
        }
        if (declared != null) {
            // <main> often wraps the article plus "related posts": prefer a big article inside it.
            Element article = declared.selectFirst("article");
            if (article != null && article != declared && article.text().length() >= 0.7 * declared.text().length()) {
                return article;
            }
            return declared;
        }

        // Otherwise score the blocks by the prose they contain.
        Map<Element, Double> scores = new IdentityHashMap<>();
        for (Element paragraph : body.select("p, pre, td")) {
            String text = paragraph.text();
            if (text.length() < 25) {
                continue;
            }
            double score = 1 + commas(text) + Math.min(text.length() / 100, 3);
            Element parent = paragraph.parent();
            if (parent != null && parent != body) {
                scores.merge(parent, score, Double::sum);
                Element grandparent = parent.parent();
                if (grandparent != null && grandparent != body) {
                    scores.merge(grandparent, score / 2, Double::sum);
                }
            }
        }

        Element best = null;
        double bestScore = 0;
        for (Map.Entry<Element, Double> entry : scores.entrySet()) {
            double score = entry.getValue() * (1 - linkDensity(entry.getKey()));
            if (score > bestScore) {
                bestScore = score;
                best = entry.getKey();
            }
        }
        return best == null ? body : best;
    }

    private static int commas(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ',' || c == '、' || c == '，') {      // , and the CJK commas
                count++;
            }
        }
        return count;
    }

    /** Share of an element's text that is link text: near 1 means a menu, near 0 means prose. */
    private static double linkDensity(Element element) {
        int total = element.text().length();
        if (total == 0) {
            return 1;
        }
        int linked = 0;
        for (Element link : element.select("a")) {
            linked += link.text().length();
        }
        return Math.min(1.0, (double) linked / total);
    }

    // ------------------------------------------------------------------ step 3: write paragraphs

    private static String paragraphsOf(Element root) {
        ParagraphWriter writer = new ParagraphWriter();
        NodeTraversor.traverse(writer, root);
        writer.flush();
        writer.dropTrailingHeadings();
        return String.join("\n\n", writer.paragraphs);
    }

    /** Collects text into paragraphs, starting a new one at every block-level element. */
    private static final class ParagraphWriter implements NodeVisitor {

        final List<String> paragraphs = new ArrayList<>();
        private final List<Boolean> isHeading = new ArrayList<>();      // parallel to paragraphs
        private final StringBuilder current = new StringBuilder();
        private int linkChars;
        private int anchorDepth;
        private boolean bullet;
        private boolean heading;

        @Override
        public void head(Node node, int depth) {
            if (node instanceof TextNode textNode) {
                // Whitespace is collapsed to single spaces but NOT trimmed here: the space between
                // "Hello " and <b>world</b> must survive, while "Hel<b>lo</b>" must stay one word.
                String text = collapse(textNode.getWholeText());
                if (!text.isEmpty() && text.charAt(0) == ' '
                        && (current.length() == 0 || current.charAt(current.length() - 1) == ' ')) {
                    text = text.substring(1);              // never two spaces in a row, never a leading one
                }
                if (!text.isEmpty()) {
                    current.append(text);
                    if (anchorDepth > 0) {
                        linkChars += text.trim().length();
                    }
                }
            } else if (node instanceof Element element) {
                if (BLOCK_TAGS.contains(element.normalName())) {
                    flush();
                }
                if (element.normalName().equals("li")) {
                    bullet = true;
                }
                if (HEADING_TAGS.contains(element.normalName())) {
                    heading = true;
                }
                if (element.normalName().equals("a")) {
                    anchorDepth++;
                }
            }
        }

        @Override
        public void tail(Node node, int depth) {
            if (node instanceof Element element) {
                if (element.normalName().equals("a")) {
                    anchorDepth--;
                }
                if (BLOCK_TAGS.contains(element.normalName())) {
                    flush();
                }
            }
        }

        void flush() {
            String text = current.toString().trim();
            boolean menuLike = text.length() < 80 && linkChars >= 0.8 * text.length();
            if (!text.isEmpty() && !menuLike) {
                paragraphs.add(bullet ? "• " + text : text);
                isHeading.add(heading);
            }
            current.setLength(0);
            linkChars = 0;
            bullet = false;
            heading = false;
        }

        /**
         * A heading with nothing under it ("Related pages" followed only by a list of links that
         * were dropped as menu-like) says nothing, so headings at the very end are removed.
         */
        void dropTrailingHeadings() {
            while (!paragraphs.isEmpty() && paragraphs.size() > 1 && isHeading.get(isHeading.size() - 1)) {
                paragraphs.remove(paragraphs.size() - 1);
                isHeading.remove(isHeading.size() - 1);
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private static final Pattern WHITESPACE = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

    /** Collapses every run of whitespace (including non-breaking spaces) into one space, then trims. */
    private static String normalize(String text) {
        return collapse(text).trim();
    }

    /** Like {@link #normalize} but keeps a single leading / trailing space if there was whitespace there. */
    private static String collapse(String text) {
        return text == null ? "" : WHITESPACE.matcher(text.replace(' ', ' ')).replaceAll(" ");
    }

    /** Cuts the text at a paragraph boundary once it passes the configured size. */
    private String truncate(String text) {
        if (text.length() <= maxTextChars) {
            return text;
        }
        int cut = text.lastIndexOf("\n\n", maxTextChars);
        return text.substring(0, cut > maxTextChars / 2 ? cut : maxTextChars);
    }
}
