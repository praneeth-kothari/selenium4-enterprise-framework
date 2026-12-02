package com.enterprise.framework.api;

import java.time.Duration;
import java.util.Map;

import com.enterprise.framework.config.ConfigManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.restassured.builder.RequestSpecBuilder;
import io.restassured.builder.ResponseSpecBuilder;
import io.restassured.filter.log.RequestLoggingFilter;
import io.restassured.filter.log.ResponseLoggingFilter;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;
import io.restassured.specification.ResponseSpecification;

/**
 * Fluent REST client wrapping REST Assured with framework conventions:
 * base URL/base path from configuration, JSON content type, connect/read
 * timeouts, request-key header injection and Allure request/response
 * attachments.
 *
 * <p>Example:</p>
 * <pre>{@code
 * Response created = ApiClient.post("/users", Map.of("name", "morpheus", "job", "leader"));
 * created.then().statusCode(201);
 * }</pre>
 */
public final class ApiClient {

    private static final Logger LOG = LoggerFactory.getLogger(ApiClient.class);

    private ApiClient() {
    }

    /** Builds the framework-wide request specification (thread-safe, immutable). */
    public static RequestSpecification baseSpec() {
        io.restassured.config.RestAssuredConfig config = io.restassured.config.RestAssuredConfig.config()
                .httpClient(io.restassured.config.HttpClientConfig.httpClientConfig()
                        .connectTimeout(Duration.ofSeconds(10))
                        .readTimeout(Duration.ofSeconds(30)));
        // Internal QA environments frequently use self-signed certificates
        if (ConfigManager.getBoolean("api.tls.trust.all", false)) {
            config = config.sslConfig(io.restassured.config.SSLConfig.sslConfig().relaxedHTTPSValidation());
        }
        RequestSpecBuilder builder = new RequestSpecBuilder()
                .setBaseUri(ConfigManager.baseUrlApi())
                .setBasePath(ConfigManager.apiBasePath())
                .setContentType(ContentType.JSON)
                .setAccept(ContentType.JSON)
                .setConfig(config)
                .addFilter(new RequestLoggingFilter())
                .addFilter(new ResponseLoggingFilter());

        String apiKey = ConfigManager.apiKey();
        if (apiKey != null && !apiKey.isBlank()) {
            builder.addHeader("x-api-key", apiKey);
        }

        // Managed OAuth2 wins over the static bearer token when configured:
        // one token fetch per role per validity window across ALL threads
        String tokenUrl = ConfigManager.get("oauth.token.url");
        if (tokenUrl != null && !tokenUrl.isBlank()) {
            builder.addHeader("Authorization",
                    "Bearer " + com.enterprise.framework.api.auth.TokenManager
                            .getToken(com.enterprise.framework.api.auth.TokenCredentials.fromConfig()));
        } else {
            String bearer = ConfigManager.get("api.bearer.token");
            if (bearer != null && !bearer.isBlank()) {
                builder.addHeader("Authorization", "Bearer " + bearer);
            }
        }
        return builder.build();
    }

    /** Shared response specification: JSON body, sane latency ceiling. */
    public static ResponseSpecification okJson() {
        return new ResponseSpecBuilder()
                .expectContentType(ContentType.JSON)
                .expectResponseTime(org.hamcrest.Matchers.lessThan(10_000L))
                .build();
    }

    /* ------------------------------------------------------------------ */
    /* Verbs                                                               */
    /* ------------------------------------------------------------------ */

    public static ValidatableResponse get(String path, Map<String, ?> queryParams) {
        return send("GET", path, null, null, queryParams, null, 200);
    }

    /** GET with path parameters, e.g. get("/users/{id}", null, Map.of("id", 2)). */
    public static ValidatableResponse get(String path, Map<String, ?> queryParams, Map<String, ?> pathParams) {
        return send("GET", path, null, pathParams, queryParams, null, 200);
    }

    public static Response getResponse(String path) {
        return dispatch("GET", path, null, null, null, null);
    }

    public static ValidatableResponse getExpecting(String path, int expectedStatus) {
        return send("GET", path, null, null, null, null, expectedStatus);
    }

    public static ValidatableResponse getExpecting(String path, int expectedStatus, Map<String, ?> pathParams) {
        return send("GET", path, null, pathParams, null, null, expectedStatus);
    }

    public static ValidatableResponse post(String path, Object body) {
        return send("POST", path, body, null, null, null, 201);
    }

    public static ValidatableResponse post(String path, Object body, int expectedStatus) {
        return send("POST", path, body, null, null, null, expectedStatus);
    }

    public static ValidatableResponse put(String path, Object body) {
        return send("PUT", path, body, null, null, null, 200);
    }

    public static ValidatableResponse put(String path, Object body, Map<String, ?> pathParams) {
        return send("PUT", path, body, pathParams, null, null, 200);
    }

    public static ValidatableResponse patch(String path, Object body) {
        return send("PATCH", path, body, null, null, null, 200);
    }

    public static ValidatableResponse delete(String path) {
        return send("DELETE", path, null, null, null, null, 204);
    }

    public static ValidatableResponse delete(String path, Map<String, ?> pathParams) {
        return send("DELETE", path, null, pathParams, null, null, 204);
    }

    /** Single execution path shared by every verb - the fault-tolerance policy
     * engine (ApiFaultTolerance) executes the call and applies the enterprise
     * failure taxonomy; the caller then asserts status. */
    private static Response dispatch(String method, String path, Object body,
            Map<String, ?> pathParams, Map<String, ?> queryParams, Map<String, ?> headers) {
        LOG.info("API {} {}", method, path);
        var request = given().spec(baseSpec());
        if (pathParams != null) {
            pathParams.forEach(request::pathParam);
        }
        if (queryParams != null) {
            queryParams.forEach(request::queryParam);
        }
        if (headers != null) {
            headers.forEach(request::header);
        }
        if (body != null) {
            request.body(body);
        }
        // Managed OAuth: self-healing 401 retry (compare-and-swap refresh)
        String tokenUrl = ConfigManager.get("oauth.token.url");
        if (tokenUrl != null && !tokenUrl.isBlank()) {
            request.filter(com.enterprise.framework.api.auth.AuthRefreshFilter
                    .forCredentials(com.enterprise.framework.api.auth.TokenCredentials::fromConfig));
        }
        return ApiFaultTolerance.execute(request, method, path);
    }

    /** Validates status after dispatch - the only place status is asserted. */
    public static ValidatableResponse send(String method, String path, Object body,
            Map<String, ?> pathParams, Map<String, ?> queryParams, Map<String, ?> headers,
            int expectedStatus) {
        Response response = dispatch(method, path, body, pathParams, queryParams, headers);
        return response.then().statusCode(expectedStatus);
    }

    private static io.restassured.specification.RequestSpecification given() {
        return io.restassured.RestAssured.given();
    }
}
