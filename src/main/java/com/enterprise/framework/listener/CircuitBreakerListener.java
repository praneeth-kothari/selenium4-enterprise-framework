package com.enterprise.framework.listener;

import com.enterprise.framework.api.CircuitBreaker;

import org.testng.IInvokedMethod;
import org.testng.IInvokedMethodListener;
import org.testng.ITestNGMethod;
import org.testng.ITestResult;
import org.testng.SkipException;

/**
 * Short-circuits the suite the moment the {@link CircuitBreaker} is open -
 * the TestNG half of the fail-fast strategy for crashed downstream
 * environments.
 *
 * <p>{@link IInvokedMethodListener#beforeInvocation} runs before EVERY method
 * invocation, so throwing a {@link SkipException} here skips tests before
 * they start - not just before their first API call. Design details:</p>
 * <ul>
 *   <li>Test methods are skipped with the trip reason (visible in every
 *       report: "skipped - circuit breaker open").</li>
 *   <li><b>@Before* configuration methods are skipped too</b> - otherwise a
 *       UI test would still spawn a browser before being skipped, wasting
 *       seconds per test across hundreds of tests.</li>
 *   <li><b>@After* methods always run</b> - cleanup (quitting drivers,
 *       releasing connections) is never blocked by the breaker.</li>
 * </ul>
 */
public class CircuitBreakerListener implements IInvokedMethodListener {

    @Override
    public void beforeInvocation(IInvokedMethod method, ITestResult testResult) {
        if (!CircuitBreaker.isOpen()) {
            return;
        }
        if (method.isTestMethod() || isBeforeConfiguration(method)) {
            throw new SkipException(CircuitBreaker.getTripReason());
        }
    }

    /** @Before* methods are skipped (no setup on a dead environment);
     * @After* methods always run so cleanup is never blocked. */
    private boolean isBeforeConfiguration(IInvokedMethod method) {
        if (!method.isConfigurationMethod()) {
            return false;
        }
        ITestNGMethod configMethod = method.getTestMethod();
        return configMethod.isBeforeMethodConfiguration()
                || configMethod.isBeforeClassConfiguration()
                || configMethod.isBeforeTestConfiguration()
                || configMethod.isBeforeSuiteConfiguration()
                || configMethod.isBeforeGroupsConfiguration();
    }
}
