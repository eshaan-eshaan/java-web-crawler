package com.eshaan.crawler.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Map;

/**
 * The one shape every error response has, whatever went wrong:
 * <pre>{"status":404,"error":"Not Found","message":"no crawl job 7","path":"/crawls/7","timestamp":"..."}</pre>
 * Validation errors add {@code fieldErrors} (field name to what is wrong with it). Messages are written
 * for the person calling the API and never contain stack traces or internals.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ApiError(int status, String error, String message, String path, Instant timestamp,
                       Map<String, String> fieldErrors) {

    public static ApiError of(int status, String error, String message, String path) {
        return new ApiError(status, error, message, path, Instant.now(), Map.of());
    }
}
