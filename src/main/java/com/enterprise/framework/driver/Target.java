package com.enterprise.framework.driver;

/**
 * Execution target - where the browser runs.
 *
 * <ul>
 *   <li>{@link #LOCAL} - a browser installed on this machine (Selenium Manager resolves the driver)</li>
 *   <li>{@link #GRID} - an existing Selenium Grid 4 endpoint (remote or local)</li>
 *   <li>{@link #DOCKER} - Grid started via docker-compose on localhost:4444 (same as GRID)</li>
 *   <li>{@link #KUBERNETES} - Grid inside a Kubernetes cluster (same as GRID)</li>
 *   <li>{@link #BROWSERSTACK} - BrowserStack Automate cloud</li>
 *   <li>{@link #SAUCELABS} - Sauce Labs Virtual Cloud</li>
 *   <li>{@link #LAMBDATEST} - LambdaTest HyperExecute cloud</li>
 * </ul>
 */
public enum Target {
    LOCAL,
    GRID,
    DOCKER,
    KUBERNETES,
    BROWSERSTACK,
    SAUCELABS,
    LAMBDATEST;

    /** Parses a target string, defaulting to LOCAL for unknown values. */
    public static Target from(String value) {
        if (value == null || value.isBlank()) {
            return LOCAL;
        }
        try {
            return Target.valueOf(value.trim().toUpperCase().replace('-', '_'));
        } catch (IllegalArgumentException e) {
            return LOCAL;
        }
    }
}
