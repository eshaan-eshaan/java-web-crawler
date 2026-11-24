package com.eshaan.crawler.politeness;

import java.util.List;
import java.util.OptionalDouble;

/**
 * The robots.txt rules that apply to ONE crawler (already picked out of the file by
 * {@link RobotsTxt#rulesFor}): an ordered list of Allow / Disallow patterns plus the optional
 * {@code Crawl-delay}.
 *
 * <h2>How a URL is judged (RFC 9309)</h2>
 * Every rule whose pattern matches the start of {@code path?query} is a candidate and the
 * <em>longest</em> pattern wins - "most specific rule wins". If an Allow and a Disallow match
 * equally well, Allow wins. If nothing matches, the URL is allowed.
 *
 * <p>Patterns support the two wildcards that real robots.txt files use: {@code *} (any run of
 * characters) and a trailing {@code $} (the URL must end here). Matching is done with a small
 * hand-written loop rather than a regular expression: the patterns come from a stranger's server,
 * and a regex built from them could be made to run for ages (ReDoS).
 */
public final class RobotsRules {

    /** One Allow or Disallow line. */
    public record Rule(boolean allow, String pattern) {
    }

    /** No robots.txt (or an empty one): everything may be fetched. */
    public static final RobotsRules ALLOW_ALL = new RobotsRules(List.of(), null);

    /** robots.txt could not be fetched (server error, network failure): fetch nothing. */
    public static final RobotsRules DISALLOW_ALL = new RobotsRules(List.of(new Rule(false, "/")), null);

    private final List<Rule> rules;
    private final Double crawlDelaySeconds;

    RobotsRules(List<Rule> rules, Double crawlDelaySeconds) {
        this.rules = List.copyOf(rules);
        this.crawlDelaySeconds = crawlDelaySeconds;
    }

    /**
     * @param pathAndQuery the URL's path plus {@code ?query} if it has one, e.g. {@code /a/b?x=1}
     */
    public boolean isAllowed(String pathAndQuery) {
        String target = pathAndQuery == null || pathAndQuery.isEmpty() ? "/" : pathAndQuery;
        if (target.equals("/robots.txt")) {
            return true;                                    // the rules file itself is always readable
        }
        Rule best = null;
        for (Rule rule : rules) {
            if (rule.pattern().isEmpty() || !matches(rule.pattern(), target)) {
                continue;                                   // "Disallow:" with nothing after it allows all
            }
            if (best == null
                    || rule.pattern().length() > best.pattern().length()
                    || (rule.pattern().length() == best.pattern().length() && rule.allow() && !best.allow())) {
                best = rule;
            }
        }
        return best == null || best.allow();
    }

    /** The site's requested pause between requests, if it asked for one. */
    public OptionalDouble crawlDelaySeconds() {
        return crawlDelaySeconds == null ? OptionalDouble.empty() : OptionalDouble.of(crawlDelaySeconds);
    }

    public List<Rule> rules() {
        return rules;
    }

    /** Does {@code pattern} (with optional {@code *} and trailing {@code $}) match the start of {@code path}? */
    static boolean matches(String pattern, String path) {
        boolean anchored = pattern.endsWith("$");
        String pat = anchored ? pattern.substring(0, pattern.length() - 1) : pattern;

        int p = 0;          // position in the pattern
        int s = 0;          // position in the path
        int starP = -1;     // pattern position just after the most recent '*'
        int starS = 0;      // how much of the path that '*' has swallowed so far
        while (true) {
            if (p == pat.length()) {
                if (!anchored || s == path.length()) {
                    return true;                            // whole pattern matched (as a prefix, unless anchored)
                }
            } else if (pat.charAt(p) == '*') {
                starP = ++p;
                starS = s;
                continue;
            } else if (s < path.length() && pat.charAt(p) == path.charAt(s)) {
                p++;
                s++;
                continue;
            }
            // Mismatch. Let the last '*' swallow one more character and try again from there.
            if (starP < 0 || ++starS > path.length()) {
                return false;
            }
            p = starP;
            s = starS;
        }
    }
}
