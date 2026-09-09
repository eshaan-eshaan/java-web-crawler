package com.eshaan.crawler.ui;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * In-memory record of one (simulated) crawl job and the pages it "found".
 * Shared between {@link DashboardFrame} and {@link ResultsFrame}.
 */
final class Job {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    final int id;
    final List<String> seeds;
    final int maxDepth;
    final int maxPages;
    final String scope;
    final String startedAt;
    final List<Page> pages = new ArrayList<>();

    String status = "RUNNING";
    int pagesFound = 0;

    Job(int id, List<String> seeds, int maxDepth, int maxPages, String scope, String startedAt) {
        this.id = id;
        this.seeds = List.copyOf(seeds);
        this.maxDepth = maxDepth;
        this.maxPages = maxPages;
        this.scope = scope;
        this.startedAt = startedAt;
    }

    /** Pages discovered so far — grows while the job "runs". */
    List<Page> visiblePages() {
        return pages.subList(0, Math.min(pagesFound, pages.size()));
    }

    /** One crawled URL. */
    record Page(String url, int httpStatus, int depth, String title, String fetchedAt) {
    }

    // ---- report export -----------------------------------------------------

    /** Write the crawled URLs to {@code file} as CSV (opens directly in Excel / Sheets). */
    static void writeReport(File file, Job job) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("# Crawl report - job #").append(job.id).append('\n');
        sb.append("# Seeds: ").append(String.join(" | ", job.seeds)).append('\n');
        sb.append("# Scope: ").append(job.scope)
                .append("   Max depth: ").append(job.maxDepth)
                .append("   Started: ").append(job.startedAt).append('\n');
        sb.append("URL,HTTP Status,Depth,Title,Fetched At\n");
        for (Page p : job.visiblePages()) {
            sb.append(csv(p.url())).append(',')
                    .append(p.httpStatus()).append(',')
                    .append(p.depth()).append(',')
                    .append(csv(p.title())).append(',')
                    .append(csv(p.fetchedAt())).append('\n');
        }
        try (BufferedWriter writer = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8)) {
            writer.write(sb.toString());
        }
    }

    private static String csv(String value) {
        String v = value == null ? "" : value;
        if (v.contains(",") || v.contains("\"") || v.contains("\n")) {
            return '"' + v.replace("\"", "\"\"") + '"';
        }
        return v;
    }

    // ---- simulated page discovery ----------------------------------------

    /** Build {@code count} plausible-looking crawled URLs rooted at the seed hosts. */
    static List<Page> fakePages(List<String> seeds, int count, int maxDepth, Random rnd) {
        String[] paths = {
                "", "about", "contact", "team", "products", "products/overview",
                "pricing", "blog", "blog/getting-started", "blog/2026/roadmap",
                "docs", "docs/quickstart", "faq", "terms", "privacy",
                "catalogue/page-2.html", "category/fiction", "category/science",
                "reviews", "search?q=java", "sitemap.xml", "news", "careers"
        };
        String[] titles = {
                "Home", "About us", "Contact", "Our team", "Products", "Product overview",
                "Pricing", "Blog", "Getting started", "2026 roadmap", "Documentation",
                "Quickstart", "FAQ", "Terms of service", "Privacy policy", "Catalogue",
                "Fiction", "Science", "Reviews", "Search results", "Sitemap", "Newsroom", "Careers"
        };

        String base = trimSlash(seeds.get(0));
        String alt = seeds.size() > 1 ? trimSlash(seeds.get(1)) : base;

        List<Page> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        out.add(new Page(seeds.get(0), 200, 0, "Home", stamp()));
        seen.add(seeds.get(0));

        int guard = 0;
        while (out.size() < count && guard++ < count * 20 + 50) {
            String host = (seeds.size() > 1 && rnd.nextInt(3) == 0) ? alt : base;
            int idx = rnd.nextInt(paths.length);
            String path = paths[idx];
            if (!path.isEmpty() && !path.contains("?") && rnd.nextInt(3) == 0) {
                path = path + "/" + out.size();
            }
            String url = host + "/" + path;
            if (!seen.add(url)) {
                continue;
            }
            int status = switch (rnd.nextInt(22)) {
                case 0 -> 404;
                case 1 -> 301;
                default -> 200;
            };
            int depth = maxDepth <= 0 ? 0 : 1 + rnd.nextInt(maxDepth);
            out.add(new Page(url, status, depth, titles[Math.min(idx, titles.length - 1)], stamp()));
        }
        return out;
    }

    private static String trimSlash(String s) {
        return s.replaceAll("/+$", "");
    }

    private static String stamp() {
        return LocalDateTime.now().format(STAMP);
    }
}
