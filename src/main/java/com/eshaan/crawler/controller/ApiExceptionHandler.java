package com.eshaan.crawler.controller;

import com.eshaan.crawler.dto.ApiError;
import com.eshaan.crawler.service.CrawlRequestException;
import com.eshaan.crawler.service.TooManyCrawlsException;
import com.eshaan.crawler.service.UrlRejectedException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Gives every failure the same JSON shape ({@link ApiError}) and the right status code, and keeps
 * internals out of the response.
 *
 * <p>Spring's own exceptions (bad JSON, wrong parameter type, unknown URL, wrong HTTP method...) are
 * handled by the parent class; this class only re-dresses them in our shape and adds the
 * crawler-specific ones. Anything unexpected becomes a plain "500" with a reference id: the full
 * stack trace goes to the server log under that id, never to the caller.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** A URL the crawler refuses (not http/https, or an internal address). */
    @ExceptionHandler(UrlRejectedException.class)
    ResponseEntity<Object> urlRejected(UrlRejectedException e, HttpServletRequest request) {
        return respond(HttpStatus.BAD_REQUEST, e.getMessage(), request.getRequestURI(), new HttpHeaders(), Map.of());
    }

    @ExceptionHandler(CrawlRequestException.class)
    ResponseEntity<Object> requestNotAcceptable(CrawlRequestException e, HttpServletRequest request) {
        return respond(HttpStatus.BAD_REQUEST, e.getMessage(), request.getRequestURI(), new HttpHeaders(), Map.of());
    }

    @ExceptionHandler(TooManyCrawlsException.class)
    ResponseEntity<Object> tooManyCrawls(TooManyCrawlsException e, HttpServletRequest request) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, "30");
        return respond(HttpStatus.TOO_MANY_REQUESTS, e.getMessage(), request.getRequestURI(), headers, Map.of());
    }

    /** Last resort: log it with a reference, tell the caller only the reference. */
    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> unexpected(Exception e, HttpServletRequest request) {
        String reference = UUID.randomUUID().toString().substring(0, 8);
        log.error("unexpected error {} on {} {}", reference, request.getMethod(), request.getRequestURI(), e);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR,
                "something went wrong on the server (reference " + reference + ")",
                request.getRequestURI(), new HttpHeaders(), Map.of());
    }

    // ------------------------------------------------------------------ Spring's own exceptions

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                  HttpHeaders headers, HttpStatusCode status,
                                                                  WebRequest request) {
        Map<String, String> fields = new LinkedHashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            fields.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        return respond(HttpStatus.BAD_REQUEST, "the request is not valid: " + String.join("; ", fields.entrySet().stream()
                .map(e -> e.getKey() + " " + e.getValue()).toList()), pathOf(request), headers, fields);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
                                                                  HttpHeaders headers, HttpStatusCode status,
                                                                  WebRequest request) {
        return respond(HttpStatus.BAD_REQUEST, "the request body is missing or is not valid JSON of the expected shape",
                pathOf(request), headers, Map.of());
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException ex, HttpHeaders headers,
                                                        HttpStatusCode status, WebRequest request) {
        String what = ex.getPropertyName() == null ? "a parameter" : "'" + ex.getPropertyName() + "'";
        return respond(HttpStatus.BAD_REQUEST, what + " has the wrong type (expected "
                + (ex.getRequiredType() == null ? "another type" : ex.getRequiredType().getSimpleName()) + ")",
                pathOf(request), headers, Map.of());
    }

    /** Everything else Spring raises (404 for unknown URLs, 405, 415, 400 for missing parameters...). */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest request) {
        String message = body instanceof ProblemDetail problem && problem.getDetail() != null
                ? problem.getDetail()
                : ex.getMessage();
        return respond(statusCode, message, pathOf(request), headers, Map.of());
    }

    // ------------------------------------------------------------------ helpers

    private static ResponseEntity<Object> respond(HttpStatusCode status, String message, String path,
                                                  HttpHeaders headers, Map<String, String> fieldErrors) {
        HttpStatus known = HttpStatus.resolve(status.value());
        String reason = known == null ? "Error" : known.getReasonPhrase();
        ApiError body = new ApiError(status.value(), reason, message, path, Instant.now(), fieldErrors);
        HttpHeaders out = new HttpHeaders();
        out.putAll(headers);
        out.remove(HttpHeaders.CONTENT_TYPE);
        return ResponseEntity.status(status).headers(out).contentType(MediaType.APPLICATION_JSON).body(body);
    }

    private static String pathOf(WebRequest request) {
        return request instanceof ServletWebRequest servlet ? servlet.getRequest().getRequestURI() : "";
    }
}
