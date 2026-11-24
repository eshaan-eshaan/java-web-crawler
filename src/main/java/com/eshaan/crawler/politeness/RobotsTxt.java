package com.eshaan.crawler.politeness;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A parsed robots.txt file. Hand-written on purpose (the production alternative is the
 * {@code crawler-commons} library) so the mechanics are visible:
 *
 * <ul>
 *   <li>The file is a list of <em>groups</em>. A group starts with one or more
 *       {@code User-agent:} lines and owns the {@code Allow}, {@code Disallow} and
 *       {@code Crawl-delay} lines that follow them.</li>
 *   <li>{@code Sitemap:} lines belong to the file as a whole, not to any group.</li>
 *   <li>A crawler obeys the group that names it most specifically, otherwise the {@code *}
 *       group, otherwise nothing is restricted.</li>
 * </ul>
 *
 * Parsing never fails: unknown fields, comments, blank lines, stray whitespace, a leading
 * byte-order mark and Windows line endings are all tolerated, because real robots.txt files are
 * written by hand and are often sloppy.
 */
public final class RobotsTxt {

    private static final class Group {
        final List<String> agents = new ArrayList<>();
        final List<RobotsRules.Rule> rules = new ArrayList<>();
        Double crawlDelaySeconds;
    }

    private final List<Group> groups;
    private final List<String> sitemaps;

    private RobotsTxt(List<Group> groups, List<String> sitemaps) {
        this.groups = groups;
        this.sitemaps = List.copyOf(sitemaps);
    }

    /** Absolute http(s) URLs from the {@code Sitemap:} lines, in file order. */
    public List<String> sitemaps() {
        return sitemaps;
    }

    public static RobotsTxt parse(String text) {
        List<Group> groups = new ArrayList<>();
        List<String> sitemaps = new ArrayList<>();
        if (text == null) {
            return new RobotsTxt(groups, sitemaps);
        }
        if (text.startsWith("﻿")) {
            text = text.substring(1);
        }

        Group current = null;
        boolean lastLineWasUserAgent = false;
        for (String rawLine : text.split("\r\n|\r|\n")) {
            String line = rawLine;
            int hash = line.indexOf('#');
            if (hash >= 0) {
                line = line.substring(0, hash);
            }
            line = line.trim();
            int colon = line.indexOf(':');
            if (colon <= 0) {
                continue;                                   // blank, comment-only or not a field line
            }
            String field = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();

            switch (field) {
                case "user-agent" -> {
                    if (current == null || !lastLineWasUserAgent) {
                        current = new Group();              // consecutive User-agent lines share one group
                        groups.add(current);
                    }
                    current.agents.add(value.toLowerCase(Locale.ROOT));
                    lastLineWasUserAgent = true;
                    continue;
                }
                case "allow" -> {
                    if (current != null) {
                        current.rules.add(new RobotsRules.Rule(true, value));
                    }
                }
                case "disallow" -> {
                    if (current != null) {
                        current.rules.add(new RobotsRules.Rule(false, value));
                    }
                }
                case "crawl-delay" -> {
                    if (current != null && current.crawlDelaySeconds == null) {
                        current.crawlDelaySeconds = parseDelay(value);
                    }
                }
                case "sitemap" -> {
                    if (isHttpUrl(value)) {
                        sitemaps.add(value);
                    }
                }
                default -> {
                    // unknown field (Host:, Clean-param:, a typo...): ignored
                }
            }
            lastLineWasUserAgent = false;
        }
        return new RobotsTxt(groups, sitemaps);
    }

    /**
     * Picks the rules that apply to a crawler.
     *
     * <p>A {@code User-agent} line matches when it appears (case-insensitively) inside the
     * crawler's name; the longest such match is the most specific. Groups that tie are merged.
     * Without any specific match, the {@code *} groups apply.
     *
     * @param agentName the crawler's product name, e.g. {@code EshaanCrawler}
     */
    public RobotsRules rulesFor(String agentName) {
        String name = agentName.toLowerCase(Locale.ROOT);

        int bestLength = 0;
        for (Group group : groups) {
            bestLength = Math.max(bestLength, specificity(group, name));
        }

        List<Group> chosen = new ArrayList<>();
        for (Group group : groups) {
            boolean applies = bestLength > 0
                    ? specificity(group, name) == bestLength
                    : group.agents.contains("*");
            if (applies) {
                chosen.add(group);
            }
        }
        if (chosen.isEmpty()) {
            return RobotsRules.ALLOW_ALL;
        }

        List<RobotsRules.Rule> rules = new ArrayList<>();
        Double delay = null;
        for (Group group : chosen) {
            rules.addAll(group.rules);
            if (delay == null) {
                delay = group.crawlDelaySeconds;
            }
        }
        return new RobotsRules(rules, delay);
    }

    /** Length of the longest agent name in the group that occurs in {@code name}; 0 if none does. */
    private static int specificity(Group group, String name) {
        int best = 0;
        for (String agent : group.agents) {
            if (!agent.isEmpty() && !agent.equals("*") && name.contains(agent)) {
                best = Math.max(best, agent.length());
            }
        }
        return best;
    }

    private static Double parseDelay(String value) {
        try {
            double seconds = Double.parseDouble(value);
            return Double.isFinite(seconds) && seconds >= 0 ? seconds : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean isHttpUrl(String value) {
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            return uri.getHost() != null && scheme != null
                    && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"));
        } catch (Exception e) {
            return false;
        }
    }
}
