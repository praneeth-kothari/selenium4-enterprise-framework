package tests.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.enterprise.framework.api.auth.AuthRefreshFilter;
import com.enterprise.framework.api.auth.TokenCredentials;
import com.enterprise.framework.api.auth.TokenManager;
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
import io.restassured.response.Response;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Live proof of the self-healing 401 retry (AuthRefreshFilter) against the
 * instrumented stub: /stub/secure accepts only the NEWEST token of a client,
 * /stub/rotate evicts a token server-side without telling the client.
 *
 * <p>Centerpiece: after a server-side eviction, 10 threads fire filtered
 * requests simultaneously - each receives 401, each calls
 * TokenManager.forceRefresh(creds, rejectedToken) - and the stub must record
 * exactly ONE additional IDP fetch (compare-and-swap refresh).</p>
 */
@Epic("API")
@Feature("OAuth token management")
@Listeners({SuiteListener.class, TestListener.class, CircuitBreakerListener.class,
        RetryTransformer.class})
public class AuthRefreshFilterTest {

    private static final String STUB = "http://127.0.0.1:8765";

    @BeforeClass(alwaysRun = true)
    public void requireStub() {
        try {
            RestAssured.given().when().get(STUB + "/stub/health").then().statusCode(200);
        } catch (RuntimeException e) {
            throw new org.testng.SkipException(
                    "OAuth stub not running - start it: python scripts/stub-server.py");
        }
        TokenManager.invalidateAll();   // local cache only - counters stay intact so
    }                                   // parallel test classes never pollute each other

    @AfterClass(alwaysRun = true)
    public void releaseTokens() {
        TokenManager.invalidateAll();
    }

    private int fetchCount(String clientId) {
        Map<String, Object> stats = RestAssured.given()
                .when().get(STUB + "/stub/stats").jsonPath().getMap("$");
        Object value = ((Map<?, ?>) stats.get("token_requests")).get(clientId);
        return value == null ? 0 : ((Number) value).intValue();
    }

    private void rotate(String clientId) {
        RestAssured.given().when()
                .get(STUB + "/stub/rotate?client_id=" + clientId)
                .then().statusCode(200);
    }

    /** Request protected by the self-healing filter; the filter owns the
     * Authorization header (the initial cached token is stamped for us). */
    private Response secureCall(TokenCredentials creds) {
        return RestAssured.given()
                .filter(AuthRefreshFilter.forCredentials(creds))
                .when()
                .get(STUB + "/stub/secure");
    }

    @Test(description = "A single 401 after server-side eviction self-heals on retry")
    @Story("Conditional refresh after 401")
    public void single401SelfHealsByConditionalRefresh() {
        String clientId = "heal-single";
        TokenCredentials creds = creds(clientId);
        int baseline = fetchCount(clientId);
        TokenManager.invalidate(creds);
        TokenManager.getToken(creds);                 // fetch #1

        rotate(clientId);                             // server evicts the cached token

        secureCall(creds)                             // 401 -> forceRefresh(rejected) -> retry
                .then().statusCode(200);
        assertThat(fetchCount(clientId)).isEqualTo(baseline + 2); // fetch #1 + exactly one IDP refresh
    }

    @Test(description = "10 threads hit a 401 storm - the IDP is called exactly once")
    @Story("401 storm: compare-and-swap refresh")
    public void fortyOneStormAcrossTenThreadsProducesSingleIdpFetch() throws Exception {
        String clientId = "heal-storm-10";
        TokenCredentials creds = creds(clientId);
        int baseline = fetchCount(clientId);
        TokenManager.invalidate(creds);
        TokenManager.getToken(creds);                 // fetch #1 - cached for all threads
        rotate(clientId);                             // server-side eviction

        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<Response>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit((Callable<Response>) () -> {
                    startGate.await();
                    return secureCall(creds);
                }));
            }
            startGate.countDown();
            for (Future<Response> future : futures) {
                future.get(30, TimeUnit.SECONDS).then().statusCode(200); // every thread self-heals
            }
        } finally {
            pool.shutdownNow();
        }

        // 10 forceRefresh calls with the same rejected token - exactly ONE extra IDP fetch
        assertThat(fetchCount(clientId)).isEqualTo(baseline + 2); // fetch #1 + the single storm refresh
    }

    private TokenCredentials creds(String clientId) {
        return new TokenCredentials(STUB + "/oauth/token", clientId,
                "stub-secret", "stub", "role-" + clientId);
    }
}
