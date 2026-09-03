package com.eshaan.crawler.entity;

/**
 * How far off the seed hosts a crawl is allowed to wander. Stored on the job now;
 * actually enforced by the frontier in milestone 2.
 */
public enum DomainScope {
    /** Only exact seed hosts (www.example.com). */
    SAME_DOMAIN,
    /** Seed registrable domain and any subdomain (*.example.com). */
    SUBDOMAINS,
    /** No host restriction. */
    ANY
}
