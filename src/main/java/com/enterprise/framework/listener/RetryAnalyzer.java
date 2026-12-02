package com.enterprise.framework.listener;

import java.util.concurrent.atomic.AtomicInteger;

import com.enterprise.framework.config.ConfigManager;

import org.openqa.selenium.WebDriver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testng.IRetryAnalyzer;
import org.testng.ITestResult;

/**
 * Re-runs failed tests up to {@code retry.max} times (default 1).
 *
 * <p>Flaky infrastructure (grid disconnects, cloud timeouts) should not fail a
 * build; genuine product bugs still fail after the retries are exhausted.
 * Wired into every {@code @Test} by {@link RetryTransformer}.</p>
 */
public class RetryAnalyzer implements IRetryAnalyzer {

    private static final Logger LOG = LoggerFactory.getLogger(RetryAnalyzer.class);
    private static final int MAX_ATTEMPTS = ConfigManager.retryMax();

    private final AtomicInteger attempt = new AtomicInteger();

    @Override
    public boolean retry(ITestResult result) {
        if (attempt.get() < MAX_ATTEMPTS) {
            LOG.warn("RETRY {}/{} - test failed: {}#{} (thread {})",
                    attempt.incrementAndGet(), MAX_ATTEMPTS,
                    result.getTestClass().getName(), result.getName(),
                    Thread.currentThread().getName());
            // A failed retry may leave a dead session behind - clean up before rerun
            WebDriver driver = com.enterprise.framework.driver.DriverManager.getDriver();
            if (driver != null) {
                com.enterprise.framework.driver.DriverManager.unload();
            }
            return true;
        }
        return false;
    }
}
