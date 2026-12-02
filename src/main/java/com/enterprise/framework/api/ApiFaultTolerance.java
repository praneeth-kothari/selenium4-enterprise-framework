package com.enterprise.framework.api;

import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.SocketTimeoutException;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.SSLException;

import com.enterprise.framework.config.ConfigManager;
import com.enterprise.framework.report.AllureManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testng.SkipException;

import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

/**
 * Enterprise fault-tolerance policy for outbound API calls.
 *
 * <p>Classifies every execution outcome into product bugs (fail as-is) versus
 * environment/infrastructure problems (retry briefly, then skip with an
 * actionable message), and protects the suite from cascading outages with a
 * circuit breaker. Failure classes handled:</p>
 *
 * <ul>
 *   <li><b>429 rate limit</b> - backoff retry honoring Retry-After, then skip</li>
 *   <li><b>502/503/504 gateway</b> - idempotency-aware retry, then skip
 *       ("upstream unavailable"); retries for POST/PATCH are opt-in</li>
 *   <li><b>500/501</b> - likely product bugs, returned untouched so tests fail</li>
 *   <li><b>Unknown host</b> - skip with VPN/DNS guidance</li>
 *   <li><b>Connection refused / timeouts</b> - retry, then skip</li>
 *   <li><b>TLS handshake failures</b> - skip with relaxed-TLS hint for non-prod</li>
 *   <li><b>401/403</b> - diagnostic attachment (token expiry), test fails naturally</li>
 *   <li><b>HTML gateway error pages</b> - detected and explained</li>
 *   <li><b>SLA breaches</b> - warning + Allure attachment (configurable budget)</li>
 *   <li><b>Cascading outages</b> - circuit breaker skips remaining tests after
 *       N consecutive infrastructure failures</li>
 * </ul>
 *
 * <p>Thread-safe: parallel API tests share the health tracker safely.</p>
 */
public final class ApiFaultTolerance {

    private static final Logger LOG = LoggerFactory.getLogger(ApiFaultTolerance.class);

    private static final Set<String> IDEMPOTENT_VERBS = Set.of("GET", "HEAD", "PUT", "DELETE", "OPTIONS");

    private static final AtomicInteger CONSECUTIVE_INFRA_FAILURES = new AtomicInteger();
    private static final AtomicBoolean CIRCUIT_OPEN = new AtomicBoolean(false);

    private ApiFaultTolerance() {
    }

    /** Resets the environment-health circuit breaker; called once per suite. */
    public static void resetHealth() {
        CONSECUTIVE_INFRA_FAILURES.set(0);
        CIRCUIT_OPEN.set(false);
    }

    /** Executes one API call under the full fault-tolerance policy. */
    public static Response execute(RequestSpecification request, String method, String path) {
        if (!ConfigManager.getBoolean("api.resilience.enabled", true)) {
            return request.when().request(method, path);
        }
        if (CIRCUIT_OPEN.get()) {
            throw new SkipException("Environment marked unhealthy (circuit open) after "
                    + ConfigManager.getInt("api.failfast.threshold", 5)
                    + " consecutive infrastructure failures - skipping " + method + " " + path
                    + ". Fix the environment and rerun the suite.");
        }

        Response response = executeWithConnectRetries(request, method, path);
        response = applyStatusPolicy(request, method, path, response);
        noteSlowResponse(response, method, path);
        AllureManager.attachJson(method + " " + path + " - response", safeBody(response));
        return response;
    }
    /* ------------------------------------------------------------------ */
    /* Connection-level failures                                           */
    /* ------------------------------------------------------------------ */

    private static Response executeWithConnectRetries(RequestSpecification request,
            String method, String path) {
        int maxRetries = ConfigManager.getInt("api.retry.connect.max", 1);
        long backoff = ConfigManager.getLong("api.retry.connect.backoff.millis", 1000L);
        RuntimeException last = null;

        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            try {
                return request.when().request(method, path);
            } catch (Exception e) {
                // REST Assured sneaky-throws checked exceptions (UnknownHostException,
                // SSLException extend IOException), so catching Exception is required
                if (findCause(e, UnknownHostException.class) != null) {
                    registerInfraFailure();
                    throw new SkipException("Cannot resolve the API host while calling " + method + " " + path
                            + " - check VPN/DNS or the base.url.api configuration (" + rootMessage(e) + ")");
                }
                if (findCause(e, SSLException.class) != null) {
                    registerInfraFailure();
                    throw new SkipException("TLS handshake failed on " + method + " " + path
                            + " - internal environments often use self-signed certificates; "
                            + "set api.tls.trust.all=true for non-prod environments (" + rootMessage(e) + ")");
                }
                boolean transientConnect = findCause(e, ConnectException.class) != null
                        || findCause(e, SocketTimeoutException.class) != null;
                if (!transientConnect) {
                    // framework/product defect - never mask it
                    if (e instanceof RuntimeException runtimeException) {
                        throw runtimeException;
                    }
                    throw new IllegalStateException("Unexpected checked exception during API call", e);
                }
                last = e instanceof RuntimeException re ? re : new IllegalStateException(e);
                if (attempt < maxRetries) {
                    LOG.warn("Connection problem on {} {} (attempt {}/{}): {} - retrying",
                            method, path, attempt + 1, maxRetries + 1, rootMessage(e));
                    sleep(backoff);
                }
            }
        }
        registerInfraFailure();
        throw new SkipException("Service unreachable after " + (maxRetries + 1)
                + " attempts on " + method + " " + path + " (" + rootMessage(last) + ")");
    }
    /* ------------------------------------------------------------------ */
    /* Status-code policies                                                */
    /* ------------------------------------------------------------------ */

    private static Response applyStatusPolicy(RequestSpecification request,
            String method, String path, Response response) {
        int status = response.getStatusCode();

        if (status < 400) {
            markHealthy();
            return response;
        }
        if (status == 429) {
            return applyRateLimitPolicy(request, method, path, response);
        }
        if (status == 500 || status == 501) {
            // Likely a product bug - the test must fail with the real response
            LOG.warn("HTTP {} on {} {} - likely a product bug; failing as-is", status, method, path);
            markHealthy();
            return response;
        }
        if (status >= 502 && status <= 504) {
            return applyGatewayPolicy(request, method, path, response);
        }
        // 4xx (401/403/404/...) - the service is alive; let the caller assert
        markHealthy();
        if (status == 401 || status == 403) {
            LOG.warn("HTTP {} on {} {} - if the token expired, refresh api.bearer.token / API_KEY",
                    status, method, path);
            AllureManager.attachText("auth-diagnostic " + method + " " + path,
                    "HTTP " + status + " received. Most frequent cause: expired token or missing role.\n"
                            + "Check: api.bearer.token / API_KEY configuration, token expiry clock, "
                            + "and environment permissions.");
        }
        return response;
    }
    private static Response applyRateLimitPolicy(RequestSpecification request,
            String method, String path, Response response) {
        int extraRetries = ConfigManager.getInt("api.rate.limit.retries", 1);
        long backoff = ConfigManager.getLong("api.rate.limit.backoff.millis", 2000L);

        for (int attempt = 1; attempt <= extraRetries; attempt++) {
            long waitMillis = Math.min(backoff, retryAfterMillis(response));
            LOG.warn("HTTP 429 rate limited on {} {} - backing off {} ms (retry {}/{})",
                    method, path, waitMillis, attempt, extraRetries);
            sleep(waitMillis);
            response = request.when().request(method, path);
            if (response.getStatusCode() != 429) {
                markHealthy();
                return response;
            }
        }
        registerInfraFailure();
        AllureManager.attachJson(method + " " + path + " - rate limited", safeBody(response));
        throw new SkipException(String.format(
                "External API quota exhausted (HTTP 429 on %s %s): x-ratelimit-remaining=%s, "
                        + "resets at epoch %s (midnight UTC). Set the API_KEY environment variable "
                        + "with your own free key for a higher limit, or wait for the reset.",
                method, path,
                response.getHeader("x-ratelimit-remaining"),
                response.getHeader("x-ratelimit-reset")));
    }

    private static Response applyGatewayPolicy(RequestSpecification request,
            String method, String path, Response response) {
        int maxRetries = ConfigManager.getInt("api.retry.5xx.max", 2);
        long backoff = ConfigManager.getLong("api.retry.5xx.backoff.millis", 1500L);
        boolean retryable = (isIdempotent(method)
                || ConfigManager.getBoolean("api.retry.non-idempotent", false)) && maxRetries > 0;

        for (int attempt = 1; retryable && attempt <= maxRetries; attempt++) {
            long waitMillis = Math.min(backoff, retryAfterMillis(response));
            LOG.warn("HTTP {} gateway error on {} {} - backing off {} ms (retry {}/{})",
                    response.getStatusCode(), method, path, waitMillis, attempt, maxRetries);
            sleep(waitMillis);
            response = request.when().request(method, path);
            if (response.getStatusCode() < 500) {
                markHealthy();
                return response;
            }
        }

        int status = response.getStatusCode();
        if (status >= 502 && status <= 504) {
            registerInfraFailure();
            AllureManager.attachJson("gateway-error " + method + " " + path, safeBody(response));
            throw new SkipException(String.format(
                    "Upstream unavailable (HTTP %d on %s %s)%s - infrastructure or maintenance, "
                            + "not a test failure. Target: %s",
                    status, method, path, htmlGatewayNote(response), ConfigManager.baseUrlApi()));
        }
        // Recovered to another status (e.g. 500) - return it for real assertions
        markHealthy();
        return response;
    }
    /* ------------------------------------------------------------------ */
    /* Health tracking (circuit breaker)                                   */
    /* ------------------------------------------------------------------ */

    private static void registerInfraFailure() {
        int failures = CONSECUTIVE_INFRA_FAILURES.incrementAndGet();
        int threshold = ConfigManager.getInt("api.failfast.threshold", 5);
        if (ConfigManager.getBoolean("api.failfast.enabled", true)
                && failures >= threshold
                && CIRCUIT_OPEN.compareAndSet(false, true)) {
            LOG.error("CIRCUIT OPEN: {} consecutive infrastructure failures - remaining API "
                    + "tests will be skipped until the environment recovers", failures);
        }
    }

    private static void markHealthy() {
        if (CONSECUTIVE_INFRA_FAILURES.get() != 0) {
            CONSECUTIVE_INFRA_FAILURES.set(0);
        }
    }

    /* ------------------------------------------------------------------ */
    /* SLA / latency budget                                                */
    /* ------------------------------------------------------------------ */

    private static void noteSlowResponse(Response response, String method, String path) {
        long threshold = ConfigManager.getLong("api.sla.warn.millis", 5000L);
        long elapsed = response.getTime();
        if (threshold > 0 && elapsed > threshold) {
            LOG.warn("SLA warning: {} {} took {} ms (budget {} ms)", method, path, elapsed, threshold);
            AllureManager.attachText("sla-warning " + method + " " + path,
                    "Response time " + elapsed + " ms exceeded the " + threshold
                            + " ms budget. Investigate upstream latency or raise the budget.");
        }
    }

    /* ------------------------------------------------------------------ */
    /* Small utilities                                                     */
    /* ------------------------------------------------------------------ */

    private static boolean isIdempotent(String method) {
        return IDEMPOTENT_VERBS.contains(method.toUpperCase());
    }

    private static long retryAfterMillis(Response response) {
        String retryAfter = response.getHeader("Retry-After");
        if (retryAfter == null || retryAfter.isBlank()) {
            return Long.MAX_VALUE;
        }
        try {
            return Long.parseLong(retryAfter.trim()) * 1000L;
        } catch (NumberFormatException e) {
            return Long.MAX_VALUE;
        }
    }

    private static String htmlGatewayNote(Response response) {
        String contentType = String.valueOf(response.getHeader("Content-Type"));
        return contentType.contains("text/html")
                ? " (the gateway returned an HTML error page - proxy/CDN in front of the service)"
                : "";
    }

    private static String safeBody(Response response) {
        String body = response.getBody() == null ? "" : response.getBody().asString();
        return body.length() > 2000 ? body.substring(0, 2000) + "... (truncated)" : body;
    }

    private static String rootMessage(Throwable t) {
        return t == null ? "unknown" : String.valueOf(t.getMessage());
    }

    private static Throwable findCause(Throwable throwable, Class<? extends Throwable> type) {
        Throwable current = throwable;
        int depth = 0;
        while (current != null && depth++ < 10) {
            if (type.isInstance(current)) {
                return current;
            }
            current = current.getCause();
        }
        return null;
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
