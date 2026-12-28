package com.eshaan.crawler.jsp.web;

/** Small helper for reading request parameters. */
final class Params {

    /** Returns the value as a positive number, or null when it is missing or not a number. */
    static Long positiveNumber(String value) {
        if (value == null || !value.matches("[0-9]{1,18}")) {
            return null;
        }
        long number = Long.parseLong(value);
        return number > 0 ? number : null;
    }

    private Params() {
    }
}
