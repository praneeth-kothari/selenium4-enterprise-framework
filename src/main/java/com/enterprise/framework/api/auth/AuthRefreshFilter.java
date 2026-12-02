package com.enterprise.framework.api.auth;

import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.restassured.filter.Filter;
import io.restassured.filter.FilterContext;
import io.restassured.response.Response;
import io.restassured.specification.FilterableRequestSpecification;
import io.restassured.specification.FilterableResponseSpecification;

/**
 * Self-healing 401 retry filter for managed OAuth tokens.
 *
 * <p>Flow: obtain the current token from TokenManager, stamp it on the
 * request, execute - and if the resource server answers 401 (token
 * evicted/revoked server-side), call TokenManager.forceRefresh(creds,
 * rejectedToken) with the exact rejected token and retry the request once.</p>
 *
 * <p>The rejected-token comparison is the heart of the design: when 10 threads
 * simultaneously receive a 401 for the same token, the first thread's
 * forceRefresh call evicts the stale entry and fetches from the IDP, while the
 * other nine threads see a cache that no longer holds the rejected token and
 * receive the freshly issued one immediately - the IDP is called exactly once,
 * and every request ultimately succeeds without any thread failing.</p>
 *
 * <p>A 401 that survives the refresh-and-retry (e.g. the role genuinely lacks
 * permission, or the IDP re-issues the same rejected token) is returned
 * untouched so the caller's assertions fail naturally - authentication bugs
 * are never masked. The filter takes ownership of the Authorization header
 * for the requests it wraps.</p>
 */
public final class AuthRefreshFilter implements Filter {

    private static final Logger LOG = LoggerFactory.getLogger(AuthRefreshFilter.class);

    private final Supplier<TokenCredentials> credentials;

    private AuthRefreshFilter(Supplier<TokenCredentials> credentials) {
        this.credentials = credentials;
    }

    /** Filter bound to a fixed credential set (one role). */
    public static AuthRefreshFilter forCredentials(TokenCredentials credentials) {
        return new AuthRefreshFilter(() -> credentials);
    }

    /** Filter bound to a credential supplier - roles can vary per request. */
    public static AuthRefreshFilter forCredentials(Supplier<TokenCredentials> credentials) {
        return new AuthRefreshFilter(credentials);
    }

    @Override
    public Response filter(FilterableRequestSpecification filterable,
            FilterableResponseSpecification responseSpecification, FilterContext filterContext) {
        TokenCredentials creds = credentials.get();
        applyToken(filterable, TokenManager.getToken(creds));

        Response response = filterContext.next(filterable, responseSpecification);
        if (response.getStatusCode() != 401) {
            return response;
        }

        String rejectedToken = extractBearer(filterable);
        String freshToken = TokenManager.forceRefresh(creds, rejectedToken);
        if (freshToken.equals(rejectedToken)) {
            LOG.warn("401 received - the IDP re-issued the same rejected token; "
                    + "returning the 401 instead of retrying");
            return response;
        }

        LOG.warn("401 received - token rejected server-side; refreshed via IDP "
                + "and retrying once");
        applyToken(filterable, freshToken);
        // RA 7: the filter iterator is exhausted after the first next() call,
        // so the retry must execute the request directly via FilterContext.send
        return filterContext.send(filterable);
    }

    private static void applyToken(FilterableRequestSpecification request, String token) {
        request.replaceHeader("Authorization", "Bearer " + token);
    }

    private static String extractBearer(FilterableRequestSpecification request) {
        String authorization = request.getHeaders().getValue("Authorization");
        if (authorization != null && authorization.startsWith("Bearer ")) {
            return authorization.substring("Bearer ".length());
        }
        return null;
    }
}
