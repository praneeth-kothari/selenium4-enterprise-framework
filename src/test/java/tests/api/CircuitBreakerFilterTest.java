package tests.api;

import com.enterprise.framework.api.CircuitBreaker;
import com.enterprise.framework.api.CircuitBreakerFilter;
import com.enterprise.framework.config.ConfigManager;
import com.enterprise.framework.listener.CircuitBreakerListener;
import com.enterprise.framework.listener.RetryTransformer;
import com.enterprise.framework.listener.SuiteListener;
import com.enterprise.framework.listener.TestListener;

import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Listeners;
import org.testng.annotations.Test;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import io.restassured.RestAssured;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Live proof of the standalone CircuitBreakerFilter against the failure
 * injection stub (STUB_STATUS=503 on all normal paths):
 *
 * <ol>
 *   <li>Every 503 is recorded as an infrastructure failure</li>
 *   <li>A reachable response (health check 200) resets the failure counter -
 *       proving business/reachability failures are separated from outages</li>
 *   <li>The breaker trips at exactly the configured threshold</li>
 *   <li>Subsequent calls are skipped BEFORE a socket is opened
 *       (SkipException with the trip reason, zero connection attempts)</li>
 * </ol>
 *
 * Requires the stub: python scripts/stub-server.py (default STUB_STATUS=503).
 */
@Epic("API")
@Feature("Circuit breaker")
@Listeners({SuiteListener.class, TestListener.class, CircuitBreakerListener.class,
        RetryTransformer.class})
public class CircuitBreakerFilterTest {

    private static final String STUB = "http://127.0.0.1:8765";

    private int threshold;

    @BeforeClass(alwaysRun = true)
    public void requireStubAndCleanBreaker() {
        try {
            RestAssured.given().when().get(STUB + "/stub/health").then().statusCode(200);
        } catch (RuntimeException e) {
            throw new org.testng.SkipException(
                    "Stub not running - start it: python scripts/stub-server.py");
        }
        threshold = ConfigManager.getInt("api.failfast.threshold", 5);
        CircuitBreaker.reset();
    }

    @AfterClass(alwaysRun = true)
    public void restoreBreakerForOtherTests() {
        CircuitBreaker.reset();
    }

    private int callInjectedEndpoint() {
        return RestAssured.given()
                .filter(new CircuitBreakerFilter())
                .when()
                .get(STUB + "/stub/fail")
                .getStatusCode();
    }

    @Test(description = "Breaker trips at exactly the threshold and skips before the socket")
    @Story("Trip at threshold, skip before invocation")
    public void breakerTripsAtThresholdAndSkipsBeforeSocket() {
        // threshold - 1 failures: recorded but circuit still closed
        for (int i = 0; i < threshold - 1; i++) {
            assertThat(callInjectedEndpoint()).isEqualTo(503);
        }
        assertThat(CircuitBreaker.isOpen()).isFalse();

        // A reachable response resets the counter - the outage streak starts over
        RestAssured.given().filter(new CircuitBreakerFilter())
                .when().get(STUB + "/stub/health").then().statusCode(200);
        assertThat(CircuitBreaker.isOpen()).isFalse();

        // Now a full streak of `threshold` failures opens the circuit exactly now
        for (int i = 0; i < threshold; i++) {
            assertThat(callInjectedEndpoint()).isEqualTo(503);
        }
        assertThat(CircuitBreaker.isOpen()).isTrue();
        assertThat(CircuitBreaker.getTripReason()).contains("CIRCUIT BREAKER OPEN");

        // The next call is skipped BEFORE a socket is opened - SkipException,
        // not a connection attempt (and not an IllegalStateException)
        assertThatThrownBy(() -> callInjectedEndpoint())
                .isInstanceOf(org.testng.SkipException.class)
                .hasMessageContaining("CIRCUIT BREAKER OPEN");
    }
}
