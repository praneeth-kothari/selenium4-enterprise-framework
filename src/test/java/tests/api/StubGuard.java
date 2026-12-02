package tests.api;

import java.time.Duration;

import org.testng.SkipException;

import io.restassured.RestAssured;
import io.restassured.config.HttpClientConfig;
import io.restassured.config.RestAssuredConfig;

/**
 * Test-side guard for suites that depend on the failure-injection stub
 * (scripts/stub-server.py).
 *
 * <p>Skips (never fails) the calling class when the stub is unreachable or
 * unhealthy. Resilient to the two ways a naive health check breaks:
 * REST Assured 7 sneaky-throws CHECKED exceptions (ConnectException extends
 * IOException - catch RuntimeException misses them), and assertion-based
 * status checks throw AssertionError (an Error) that catch(Exception)
 * misses. Hence: catch Exception + manual status comparison.</p>
 */
final class StubGuard {

    private StubGuard() {
    }

    /** Throws SkipException unless the stub answers 200 on /stub/health. */
    static void requireStub(String baseUrl) {
        int status;
        try {
            status = RestAssured.given()
                    .config(RestAssuredConfig.config()
                            .httpClient(HttpClientConfig.httpClientConfig()
                                    .connectTimeout(Duration.ofSeconds(2))
                                    .readTimeout(Duration.ofSeconds(3))))
                    .when()
                    .get(baseUrl + "/stub/health")
                    .getStatusCode();
        } catch (Exception e) {
            // RA 7 sneaky-throws checked exceptions (ConnectException...)
            throw new SkipException("Failure-injection stub not reachable at " + baseUrl
                    + " - start it: python scripts/stub-server.py ("
                    + e.getClass().getSimpleName() + ")");
        }
        if (status != 200) {
            throw new SkipException("Failure-injection stub unhealthy at " + baseUrl
                    + " - HTTP " + status + " (expected 200 from /stub/health)");
        }
    }
}
