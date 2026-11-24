-- V2 (milestone 3): what the crawler remembers about each website it talks to, plus the
-- counters that explain why a crawl stored fewer pages than it found.

-- One row per host. The hot values (next allowed request time, failure counters) live in memory
-- for speed; this table keeps what is worth surviving a restart or showing on a dashboard:
-- the robots.txt we fetched and the state of the host's circuit breaker.
CREATE TABLE domain_state (
    domain               VARCHAR(255) PRIMARY KEY,         -- host, plus :port when it is not the default
    last_fetched_at      TIMESTAMP(6) WITH TIME ZONE,
    robots_fetched_at    TIMESTAMP(6) WITH TIME ZONE,
    robots_status        VARCHAR(20),                      -- OK | NOT_FOUND | UNREACHABLE
    cached_robots_rules  TEXT,                             -- the robots.txt text itself
    crawl_delay_seconds  DOUBLE PRECISION,                 -- the site's own Crawl-delay, if it set one
    sitemap_urls         TEXT,                             -- Sitemap: lines, one per line
    breaker_state        VARCHAR(20) NOT NULL DEFAULT 'CLOSED',
    consecutive_failures INTEGER     NOT NULL DEFAULT 0,
    breaker_opened_at    TIMESTAMP(6) WITH TIME ZONE,
    updated_at           TIMESTAMP(6) WITH TIME ZONE NOT NULL
);

-- Why a job stored fewer pages than the links it saw would suggest.
ALTER TABLE crawl_job
    ADD COLUMN robots_skipped  INTEGER NOT NULL DEFAULT 0,   -- URLs robots.txt forbade us to fetch
    ADD COLUMN circuit_skipped INTEGER NOT NULL DEFAULT 0,   -- URLs skipped because the host's circuit was open
    ADD COLUMN retry_count     INTEGER NOT NULL DEFAULT 0,   -- extra attempts made after transient failures
    ADD COLUMN sitemap_urls    INTEGER NOT NULL DEFAULT 0;   -- URLs added to the frontier from sitemaps

-- Non-HTML answers (PDF, images, ...) are recorded but their bodies are not downloaded or parsed.
ALTER TABLE page
    ADD COLUMN content_type VARCHAR(100);
