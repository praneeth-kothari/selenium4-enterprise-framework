package com.enterprise.framework.api;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import com.enterprise.framework.config.ConfigManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Thread-safe environment-health circuit breaker for API suites.
 *
 * <p>In a CI/CD pipeline running 1,500 API tests, a downstream environment
 * crash (Kubernetes pod crash loop, 502 Bad Gateway, 503 Service Unavailable,
 * ConnectException...) would otherwise burn 15 minutes of compute while every
 * test times out. This breaker counts consecutive infrastructure failures -
 * as opposed to business assertion failures - and once the threshold is
 * crossed, remaining tests are short-circuited:</p>
 *
 * <ul>
 *   <li>{@code ApiFaultTolerance} skips new API calls instantly (SkipException)</li>
 *   <li>{@code CircuitBreakerListener} skips tests BEFORE invocation, including
 *       their @Before* configuration methods, so not even a browser is spawned</li>
 * </ul>
 *
 * <p>State is JVM-global and thread-safe (AtomicInteger/AtomicBoolean) - any
 * of the 15+ parallel threads can trip it. The counter resets on any response
 * that proves the server is reachable (200, 400, 404, even 500 - a product
 * bug is not an outage). A new suite run resets everything via
 * {@code SuiteListener}.</p>
 */
public final class CircuitBreaker {

    private static final Logger LOG = LoggerFactory.getLogger(CircuitBreaker.class);

    private static final AtomicInteger CONSECUTIVE_INFRA_FAILURES = new AtomicInteger(0);
    private static final AtomicBoolean CIRCUIT_OPEN = new AtomicBoolean(false);
    private static volatile String tripReason = "";

    private CircuitBreaker() {
    }

    /** Resets the counter on any healthy/reachable HTTP response. */
    public static void recordSuccess() {
        CONSECUTIVE_INFRA_FAILURES.set(0);
    }

    /** Records one infrastructure-level failure; trips the breaker when the
     * configured threshold is crossed. */
    public static void recordInfraFailure(String reason) {
        int currentFailures = CONSECUTIVE_INFRA_FAILURES.incrementAndGet();
        int threshold = ConfigManager.getInt("api.failfast.threshold", 5);
        if (ConfigManager.getBoolean("api.failfast.enabled", true)
                && currentFailures >= threshold
                && CIRCUIT_OPEN.compareAndSet(false, true)) {
            tripReason = String.format(
                    "CIRCUIT BREAKER OPEN: aborting remaining tests after %d consecutive "
                            + "infrastructure failures. Last error: %s",
                    currentFailures, reason);
            LOG.error(tripReason);
        }
    }

    public static boolean isOpen() {
        return CIRCUIT_OPEN.get();
    }

    public static String getTripReason() {
        return tripReason;
    }

    /** Clears all state - called once per suite by SuiteListener. */
    public static void reset() {
        CONSECUTIVE_INFRA_FAILURES.set(0);
        CIRCUIT_OPEN.set(false);
        tripReason = "";
    }
}
