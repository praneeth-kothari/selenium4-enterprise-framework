package com.enterprise.framework.driver;

/** Supported browsers for the demo suite. */
public enum Browser {
    CHROME,
    FIREFOX,
    EDGE,
    SAFARI;

    /** Parses a browser string, defaulting to CHROME for unknown values. */
    public static Browser from(String value) {
        if (value == null || value.isBlank()) {
            return CHROME;
        }
        try {
            return Browser.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return CHROME;
        }
    }
}
