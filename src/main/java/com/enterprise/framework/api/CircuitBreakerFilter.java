package com.enterprise.framework.api;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Set;

import org.testng.SkipException;

import io.restassured.filter.Filter;
import io.restassured.filter.FilterContext;
import io.restassured.response.Response;
import io.restassured.specification.FilterableRequestSpecification;
import io.restassured.specification.FilterableResponseSpecification;

/**
 * Lightweight outage detector for direct REST Assured usage - the standalone
 * half of the fail-fast strategy (the other half is CircuitBreakerListener,
 * which skips remaining tests BEFORE invocation).
 *
 * <p>Responsibilities are deliberately minimal, mirroring the classic
 * enterprise design:</p>
 * <ol>
 *   <li><b>Fail fast before opening a socket</b> - if the CircuitBreaker is
 *       already open, skip immediately with the trip reason instead of timing
 *       out against a dead environment</li>
 *   <li><b>Detect infrastructure failures vs. business failures</b> - HTTP
 *       502/503/504 and network exceptions (ConnectException,
 *       SocketTimeoutException, UnknownHostException) are infrastructure;
 *       200/400/404/500 prove the server is reachable and reset the failure
 *       counter (a 500 is a product bug, not an outage)</li>
 *   <li><b>Feed the breaker</b> - infrastructure failures are recorded; once
 *       the threshold is crossed the breaker opens and the listener
 *       short-circuits the rest of the suite</li>
 * </ol>
 *
 * <p>For the full policy stack (retries, backoff, skip-on-quota, 401
 * self-healing) use ApiFaultTolerance via ApiClient, which feeds the same
 * breaker - do not stack this filter on ApiClient requests (failures would
 * be recorded twice).</p>
 */
public class CircuitBreakerFilter implements Filter {

    private static final Set<Integer> INFRA_ERROR_CODES = Set.of(502, 503, 504);

    @Override
    public Response filter(FilterableRequestSpecification requestSpec,
            FilterableResponseSpecification responseSpec, FilterContext ctx) {
        // Fail fast before even opening a socket if the circuit is already tripped
        if (CircuitBreaker.isOpen()) {
            throw new SkipException(CircuitBreaker.getTripReason()
                    + " - skipping " + requestSpec.getMethod() + " " + requestSpec.getURI());
        }

        try {
            Response response = ctx.next(requestSpec, responseSpec);
            if (INFRA_ERROR_CODES.contains(response.getStatusCode())) {
                CircuitBreaker.recordInfraFailure("HTTP " + response.getStatusCode()
                        + " on " + requestSpec.getMethod() + " " + requestSpec.getURI());
            } else {
                // Any non-gateway response (200, 400, 404, 500) proves the
                // server is reachable - a 500 is a product bug, not an outage
                CircuitBreaker.recordSuccess();
            }
            return response;
        } catch (SkipException rethrow) {
            throw rethrow;
        } catch (Exception e) {
            // Network/timeout exceptions from the HTTP client (REST Assured
            // sneaky-throws checked exceptions - catching Exception is required)
            if (isNetworkOutage(e)) {
                CircuitBreaker.recordInfraFailure(e.getClass().getSimpleName()
                        + " on " + requestSpec.getMethod() + " " + requestSpec.getURI()
                        + ": " + e.getMessage());
            }
            throw e;
        }
    }

    private boolean isNetworkOutage(Throwable t) {
        while (t != null) {
            if (t instanceof ConnectException
                    || t instanceof SocketTimeoutException
                    || t instanceof UnknownHostException) {
                return true;
            }
            t = t.getCause();
        }
        return false;
    }
}
