package com.eshaan.crawler.jdbc;

/** Unchecked wrapper for the checked {@link java.sql.SQLException} thrown by the JDBC layer. */
public class JdbcAccessException extends RuntimeException {

    public JdbcAccessException(String message, Throwable cause) {
        super(message, cause);
    }
}
