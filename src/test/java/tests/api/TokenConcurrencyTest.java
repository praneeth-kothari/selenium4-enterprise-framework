package tests.api;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.enterprise.framework.api.auth.TokenCredentials;
import com.enterprise.framework.api.auth.TokenManager;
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

/**
 * Live proof of the TokenManager concurrency contract against an instrumented
 * OAuth stub (scripts/stub-server.py, which counts token fetches per client id).
 *
 * <p>Covers the three production behaviors:</p>
 * <ol>
 *   <li><b>Single flight</b> - 15 simultaneous threads for one role produce
 *       exactly ONE token fetch (no thundering herd)</li>
 *   <li><b>Striped locking</b> - different roles fetch concurrently and
 *       independently; nobody blocks anybody</li>
 *   <li><b>Clock skew buffer</b> - a token is refreshed BEFORE its real expiry</li>
 * </ol>
 *
 * <p>Requires the stub: {@code python scripts/stub-server.py} (start it with
 * {@code STUB_TOKEN_TTL=2} to also cover the clock-skew refresh path). The
 * class skips with instructions when the stub is not running.</p>
 */
@Epic("API")
@Feature("OAuth token management")
@Listeners({SuiteListener.class, TestListener.class, CircuitBreakerListener.class, RetryTransformer.class})
public class TokenConcurrencyTest {

    private static final String STUB = "http://127.0.0.1:8765";

    @BeforeClass(alwaysRun = true)
    public void requireStub() {
        try {
            RestAssured.given().when().get(STUB + "/stub/health").then().statusCode(200);
        } catch (RuntimeException e) {
            throw new org.testng.SkipException(
                    "OAuth stub not running - start it to verify token concurrency: "
                            + "STUB_TOKEN_TTL=2 python scripts/stub-server.py");
        }
        TokenManager.invalidateAll();
        RestAssured.given().when().get(STUB + "/stub/reset").then().statusCode(200);
    }

    @AfterClass(alwaysRun = true)
    public void releaseTokens() {
        TokenManager.invalidateAll();
    }

    private Map<String, Object> stats() {
        return RestAssured.given().when().get(STUB + "/stub/stats").jsonPath().getMap("$");
    }

    private int fetchCount(Map<String, Object> stats, String clientId) {
        Object value = ((Map<?, ?>) stats.get("token_requests")).get(clientId);
        return value == null ? 0 : ((Number) value).intValue();
    }
    @Test(description = "15 threads for one role hit the token endpoint exactly once")
    @Story("Single flight under a thundering herd")
    public void singleFlightFifteenThreadsProduceExactlyOneTokenFetch() throws Exception {
        String clientId = "herd-15-threads";
        TokenCredentials creds = creds(clientId, "role-herd");
        int threads = 15;
        int callsPerThread = 3;

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        Set<String> distinctTokens = ConcurrentHashMap.newKeySet();
        List<Future<String>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit((Callable<String>) () -> {
                    startGate.await();
                    String token = null;
                    for (int call = 0; call < callsPerThread; call++) {
                        token = TokenManager.getToken(creds);
                    }
                    distinctTokens.add(token);
                    return token;
                }));
            }
            startGate.countDown(); // release all 15 threads in the same instant

            List<String> results = new ArrayList<>();
            for (Future<String> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }

            assertThat(results).hasSize(threads);
            assertThat(distinctTokens).hasSize(1);          // every thread saw the same token
            assertThat(fetchCount(stats(), clientId)).isEqualTo(1); // ONE fetch, not 15
        } finally {
            pool.shutdownNow();
        }
    }
    @Test(description = "Unrelated roles fetch concurrently - striped locks never cross-block")
    @Story("Striped per-role locking")
    public void stripedLocksKeepUnrelatedRolesIndependent() throws Exception {
        String[] clients = {"role-admin", "role-editor", "role-viewer", "role-api", "role-batch"};
        int roles = clients.length;

        ExecutorService pool = Executors.newFixedThreadPool(roles);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();

        try {
            for (String client : clients) {
                TokenCredentials creds = creds(client, "role-" + client);
                futures.add(pool.submit((Callable<String>) () -> {
                    startGate.await();
                    return TokenManager.getToken(creds);
                }));
            }
            startGate.countDown();

            Set<String> tokens = ConcurrentHashMap.newKeySet();
            for (Future<String> future : futures) {
                tokens.add(future.get(30, TimeUnit.SECONDS));
            }

            Map<String, Object> stats = stats();
            assertThat(tokens).hasSize(roles);              // every role got its own token
            for (String client : clients) {
                assertThat(fetchCount(stats, client)).isEqualTo(1); // one fetch per role
            }
        } finally {
            pool.shutdownNow();
        }
    }
    @Test(description = "Clock skew buffer refreshes the token before its real expiry")
    @Story("Clock-skew-buffered refresh")
    public void clockSkewBufferRefreshesTokenBeforeRealExpiry() throws Exception {
        Map<String, Object> initialStats = stats();
        int ttl = ((Number) initialStats.getOrDefault("token_ttl", 0)).intValue();
        if (ttl == 0 || ttl > 10) {
            throw new org.testng.SkipException(
                    "Restart the stub with STUB_TOKEN_TTL=2 to exercise the clock-skew refresh path");
        }

        // Shrink the skew window so validity = TTL(2s) - skew(1s) = 1s
        ConfigManager.setOverride("auth.clock.skew.seconds", "1");
        try {
            String clientId = "skew-single";
            TokenCredentials creds = creds(clientId, "role-skew");
            TokenManager.invalidate(creds);            // deterministic: always fetch fresh
            Map<String, Object> stats0 = stats();
            int baseline = fetchCount(stats0, clientId);

            TokenManager.getToken(creds);
            Map<String, Object> stats1 = stats();      // issuance time of fetch #1

            // Sleep past the skew-adjusted validity (1s) but BEFORE the real
            // expiry (2s): only the skew buffer justifies a refresh here
            Thread.sleep(Duration.ofMillis(1600).toMillis());

            TokenManager.getToken(creds);
            Map<String, Object> stats2 = stats();      // issuance time of fetch #2

            assertThat(fetchCount(stats2, clientId) - baseline).isEqualTo(2);
            long issuedDeltaMillis = lastIssuedAt(stats2, clientId) - lastIssuedAt(stats1, clientId);
            // Both issuances happened inside one real TTL -> refresh occurred
            // BEFORE the token actually expired, exactly what the skew buffer is for
            assertThat(issuedDeltaMillis).isLessThan(ttl * 1000L);
        } finally {
            ConfigManager.clearOverride("auth.clock.skew.seconds");
        }
    }

    private long lastIssuedAt(Map<String, Object> stats, String clientId) {
        Object value = ((Map<?, ?>) stats.get("last_issued_at_epoch_ms")).get(clientId);
        return value == null ? 0L : ((Number) value).longValue();
    }

    private TokenCredentials creds(String clientId, String roleLabel) {
        return new TokenCredentials(STUB + "/oauth/token", clientId, "stub-secret", "stub", roleLabel);
    }
}
