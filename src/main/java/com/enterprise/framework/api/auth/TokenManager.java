package com.enterprise.framework.api.auth;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

import com.enterprise.framework.api.ApiFaultTolerance;
import com.enterprise.framework.config.ConfigManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testng.SkipException;

import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.response.Response;

/**
 * Single-flight OAuth2 client-credentials token cache - the production-grade
 * answer to the token-endpoint thundering herd.
 *
 * <p><b>The problem.</b> In a 15+ thread parallel suite, a naive
 * {@code ConcurrentHashMap.computeIfAbsent(key, k -> httpClient.fetchToken())}
 * holds the map's bin lock while the slow network call runs, so unrelated
 * roles colliding in the same bin block each other; dropping the lock entirely
 * makes all 15 threads hit the OAuth server in the same millisecond - 429
 * responses, or worse, servers that rotate/revoke on concurrent issuance
 * invalidate each other's tokens.</p>
 *
 * <p><b>The solution implemented here.</b></p>
 * <ol>
 *   <li><b>Striped locking</b> - one fair {@link ReentrantLock} per role key
 *       (bounded by the number of roles, never evicted). Unrelated roles never
 *       share a lock, so a slow token fetch for {@code admin} cannot block
 *       {@code readonly}. Fair mode gives predictable FIFO handoff when many
 *       threads queue for the same role.</li>
 *   <li><b>Double-checked locking</b> - lock-free fast path first; after
 *       acquiring the role lock the cache is re-checked, so exactly ONE thread
 *       per role per validity window performs the HTTP fetch while the other
 *       14 threads consume the fresh token.</li>
 *   <li><b>Clock skew buffer</b> - a token's cached validity deadline is
 *       {@code now + expires_in - skew} (default 30s). Refresh happens
 *       <i>before</i> the real expiry, absorbing clock drift between runner
 *       and auth server plus in-flight latency - threads never consume a
 *       borderline-expired token.</li>
 *   <li><b>Failure cool-down</b> - if a fetch fails, later threads for the
 *       same role skip immediately for a cool-down window instead of
 *       serially hammering a dead auth server (feeds the circuit breaker).</li>
 * </ol>
 *
 * <p>Thread-safe under any parallelism. The token fetch deliberately bypasses
 * {@code ApiClient.baseSpec()} so the Authorization header of the token
 * request never references the token being refreshed.</p>
 */
public final class TokenManager {

    private static final Logger LOG = LoggerFactory.getLogger(TokenManager.class);

    /** Immutable cache entry: token + validity deadline (skew-adjusted). */
    private record CachedToken(String accessToken, Instant validUntil) {
    }

    /** Token cache - lock-free reads via ConcurrentHashMap.get(). */
    private static final ConcurrentHashMap<String, CachedToken> TOKENS = new ConcurrentHashMap<>();

    /** Striped per-role locks - one entry per distinct role, never evicted. */
    private static final ConcurrentHashMap<String, ReentrantLock> ROLE_LOCKS = new ConcurrentHashMap<>();

    /** Per-role last-fetch-failure timestamp for the failure cool-down window. */
    private static final ConcurrentHashMap<String, Instant> LAST_FAILURE = new ConcurrentHashMap<>();

    private TokenManager() {
    }

    /** Returns a valid access token for the role, fetching at most once per
     * validity window no matter how many threads ask concurrently. */
    public static String getToken(TokenCredentials credentials) {
        String key = credentials.cacheKey();

        // Fast path (lock-free): token valid beyond the skew window
        CachedToken cached = TOKENS.get(key);
        if (isValid(cached)) {
            return cached.accessToken();
        }

        // Slow path: striped per-role lock - unrelated roles are never blocked
        ReentrantLock roleLock = ROLE_LOCKS.computeIfAbsent(key, k -> new ReentrantLock(true));
        roleLock.lock();
        try {
            // Second check (double-checked locking): a thread that queued behind
            // the refresher must consume the fresh token, not fetch again
            cached = TOKENS.get(key);
            if (isValid(cached)) {
                return cached.accessToken();
            }

            // Failure cool-down: a dead auth server is not retried by every
            // queued thread - they skip for the cool-down window instead
            Instant lastFailure = LAST_FAILURE.get(key);
            Instant now = Instant.now();
            if (lastFailure != null && now.isBefore(lastFailure.plusSeconds(
                    ConfigManager.getLong("auth.fetch.cooldown.seconds", 10L)))) {
                throw new SkipException("OAuth token fetch for role '" + key
                        + "' failed recently - skipping until the cool-down window passes "
                        + "(check the auth server / oauth.token.url configuration)");
            }

            CachedToken fresh = fetchWithRetry(credentials, key);
            TOKENS.put(key, fresh);
            LOG.debug("Token refreshed for role '{}' (valid until {})", key, fresh.validUntil());
            return fresh.accessToken();
        } finally {
            roleLock.unlock();
        }
    }

    /** Forces a refresh on the next {@link #getToken} call - use after a 401. */
    public static void invalidate(TokenCredentials credentials) {
        TOKENS.remove(credentials.cacheKey());
    }

    /**
     * Compare-and-swap refresh for self-healing 401 handling.
     *
     * <p>When 10 threads simultaneously receive a 401 because the auth server
     * evicted/revoked their token, every thread calls this method with the
     * token that was rejected. Only the thread whose cache entry still
     * <i>equals the rejected token</i> performs the IDP fetch; the other nine
     * find an already-refreshed entry and pick up the new token immediately -
     * no duplicate refreshes, no thundering herd on the IDP.</p>
     *
     * @param credentials   the role whose token was rejected
     * @param rejectedToken the exact token string the resource server rejected
     * @return the current valid token after the conditional refresh (fresh if
     *         this thread performed the refresh, otherwise the token a peer
     *         already refreshed)
     */
    public static String forceRefresh(TokenCredentials credentials, String rejectedToken) {
        String key = credentials.cacheKey();
        CachedToken cached = TOKENS.get(key);

        boolean cacheHoldsTheRejectedToken =
                cached == null || rejectedToken == null
                        || cached.accessToken().equals(rejectedToken);
        if (!cacheHoldsTheRejectedToken) {
            // A peer already refreshed after the 401 - hand out the fresh token
            // without touching the IDP (this is what stops duplicate refreshes)
            return cached.accessToken();
        }

        evictIfMatches(key, rejectedToken);
        return getToken(credentials);
    }

    /** Unconditional refresh - admin scenarios and manual invalidation. */
    public static String forceRefresh(TokenCredentials credentials) {
        TOKENS.remove(credentials.cacheKey());
        return getToken(credentials);
    }

    /** Atomic compare-and-remove: a thread that arrives late can never evict
     * a token a peer already replaced (ChM.remove(key, value) semantics). */
    private static void evictIfMatches(String key, String rejectedToken) {
        CachedToken current = TOKENS.get(key);
        if (current == null) {
            return;
        }
        if (rejectedToken == null || current.accessToken().equals(rejectedToken)) {
            TOKENS.remove(key, current);
        }
    }

    /** Clears every cached token - intended for tests and suite resets. */
    public static void invalidateAll() {
        TOKENS.clear();
    }
    /* ------------------------------------------------------------------ */
    /* Token fetch (runs while holding the per-role lock)                  */
    /* ------------------------------------------------------------------ */

    private static CachedToken fetchWithRetry(TokenCredentials credentials, String key) {
        int maxAttempts = Math.max(1, ConfigManager.getInt("auth.fetch.attempts", 2));
        long backoff = ConfigManager.getLong("auth.fetch.backoff.millis", 1000L);
        RuntimeException last = null;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                // Direct RestAssured call on purpose: baseSpec() injects the very
                // token being refreshed, so the fetch must bypass ApiClient
                Response response = RestAssured.given()
                        .contentType(ContentType.URLENC)
                        .formParam("grant_type", "client_credentials")
                        .formParam("client_id", credentials.clientId())
                        .formParam("client_secret", credentials.clientSecret())
                        .formParam("scope", credentials.scope() == null ? "" : credentials.scope())
                        .when()
                        .post(credentials.tokenUrl());

                if (response.getStatusCode() == 429) {
                    long wait = Math.min(backoff, retryAfterMillis(response));
                    LOG.warn("Token endpoint rate limited for role '{}' - backing off {} ms", key, wait);
                    sleep(wait);
                    continue;
                }
                if (response.getStatusCode() >= 500 || response.getStatusCode() == 0) {
                    throw new IllegalStateException("Token endpoint returned HTTP "
                            + response.getStatusCode());
                }
                if (response.getStatusCode() != 200) {
                    // 400/401 from the token endpoint = misconfiguration, not transient
                    registerInfraFailure(key);
                    throw new SkipException("OAuth token endpoint rejected the request (HTTP "
                            + response.getStatusCode() + ") for role '" + key + "' - check "
                            + "oauth.client.id / oauth.client.secret / oauth.scope configuration");
                }

                String accessToken = response.jsonPath().getString("access_token");
                if (accessToken == null || accessToken.isBlank()) {
                    throw new IllegalStateException("Token endpoint response has no access_token");
                }
                long ttlSeconds = readTtl(response);
                long skewMillis = ConfigManager.getLong("auth.clock.skew.seconds", 30L) * 1000L;
                long ttlMillis = ttlSeconds * 1000L;
                long validity = ttlMillis - skewMillis;
                if (validity <= 0) {
                    // TTL shorter than the skew window - fall back to full TTL
                    LOG.warn("Clock skew window ({} ms) >= token TTL ({} ms) for role '{}' - "
                            + "using full TTL as validity", skewMillis, ttlMillis, key);
                    validity = ttlMillis;
                }
                LAST_FAILURE.remove(key);
                return new CachedToken(accessToken, Instant.now().plusMillis(validity));
            } catch (SkipException skip) {
                throw skip;
            } catch (Exception e) {
                // RA sneaky-throws checked exceptions - catch Exception like ApiFaultTolerance
                last = e instanceof RuntimeException re ? re : new IllegalStateException(e);
                LOG.warn("Token fetch failed for role '{}' (attempt {}/{}): {}",
                        key, attempt, maxAttempts, e.getMessage());
                if (attempt < maxAttempts) {
                    sleep(backoff);
                }
            }
        }
        registerInfraFailure(key);
        throw new SkipException("OAuth token endpoint unreachable after " + maxAttempts
                + " attempts for role '" + key + "' (" + last.getMessage() + ") - check "
                + "oauth.token.url / network connectivity");
    }

    private static long readTtl(Response response) {
        Number expiresIn = response.jsonPath().getObject("expires_in", Number.class);
        if (expiresIn == null || expiresIn.longValue() <= 0) {
            LOG.debug("Token response has no usable expires_in - using the default TTL");
            return ConfigManager.getLong("auth.token.default.ttl.seconds", 300L);
        }
        return expiresIn.longValue();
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

    private static boolean isValid(CachedToken token) {
        return token != null && Instant.now().isBefore(token.validUntil());
    }

    /** Feeds the environment-health circuit breaker so repeated auth-server
     * failures skip remaining API tests instead of slowing every test. */
    private static void registerInfraFailure(String key) {
        LAST_FAILURE.put(key, Instant.now());
        ApiFaultTolerance.noteInfraFailure(
                "OAuth token fetch failed for role '" + key + "'");
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
