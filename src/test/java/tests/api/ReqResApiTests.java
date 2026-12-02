package tests.api;

import java.util.Map;

import com.enterprise.framework.api.ApiClient;
import com.enterprise.framework.listener.CircuitBreakerListener;
import com.enterprise.framework.listener.RetryTransformer;
import com.enterprise.framework.listener.SuiteListener;
import com.enterprise.framework.listener.TestListener;

import org.testng.annotations.Listeners;
import org.testng.annotations.Test;
import org.testng.asserts.SoftAssert;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Severity;
import io.qameta.allure.SeverityLevel;
import io.qameta.allure.Story;
import io.restassured.module.jsv.JsonSchemaValidator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.emptyOrNullString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.notNullValue;

/**
 * ReqRes API (https://reqres.in) coverage exercising the ApiClient wrapper:
 * the five HTTP verbs, JSON-schema validation, soft assertions and the
 * API-key header convention. Needs no browser and runs in seconds.
 */
@Epic("API")
@Feature("ReqRes user API")
@Listeners({SuiteListener.class, TestListener.class, CircuitBreakerListener.class, RetryTransformer.class})
public class ReqResApiTests {

    @Test(description = "GET a single user returns the expected identity fields")
    @Story("Read one")
    @Severity(SeverityLevel.CRITICAL)
    public void getSingleUserReturnsExpectedFields() {
        ApiClient.get("/users/{id}", null, Map.of("id", "2"))
                .body("data.id", equalTo(2))
                .body("data.first_name", equalTo("Janet"))
                .body("data.last_name", equalTo("Weaver"))
                .body("data.email", equalTo("janet.weaver@reqres.in"));
    }

    @Test(description = "GET a single user matches the published JSON schema")
    @Story("Contract validation")
    public void getSingleUserMatchesJsonSchema() {
        ApiClient.get("/users/{id}", null, Map.of("id", "2"))
                .body(JsonSchemaValidator.matchesJsonSchemaInClasspath("schemas/user-schema.json"));
    }

    @Test(description = "GET the user list returns a full page of six users")
    @Story("Read many")
    public void getUserListReturnsPaginatedData() {
        ApiClient.get("/users", Map.of("page", "2"))
                .body("page", equalTo(2))
                .body("per_page", equalTo(6))
                .body("total", equalTo(12))
                .body("data.size()", equalTo(6))
                .body("data.id", everyItem(notNullValue()));
    }

    @Test(description = "POST creates a user and echoes the payload with an id")
    @Story("Create")
    public void createUserReturnsIdAndTimestamp() {
        Map<String, String> payload = Map.of("name", "morpheus", "job", "leader");

        ApiClient.post("/users", payload)
                .body("name", equalTo("morpheus"))
                .body("job", equalTo("leader"))
                .body("id", notNullValue())
                .body("createdAt", notNullValue());
    }

    @Test(description = "PUT updates a user and returns an updated timestamp")
    @Story("Update")
    public void updateUserReturnsUpdatedTimestamp() {
        Map<String, String> payload = Map.of("name", "morpheus", "job", "zion resident");

        ApiClient.put("/users/{id}", payload, Map.of("id", "2"))
                .body("name", equalTo("morpheus"))
                .body("job", equalTo("zion resident"))
                .body("updatedAt", notNullValue());
    }

    @Test(description = "DELETE returns 204 with an empty body")
    @Story("Delete")
    public void deleteUserReturnsNoContent() {
        ApiClient.delete("/users/{id}", Map.of("id", "2"))
                .body(emptyOrNullString());
    }

    @Test(description = "Soft-asserted smoke pass over the API surface")
    @Story("Soft assertions")
    public void softAssertedSmokePass() {
        var singleUser = ApiClient.getResponse("/users/2");
        var missingUser = ApiClient.getExpecting("/users/{id}", 404, Map.of("id", "23"));

        var soft = new org.assertj.core.api.SoftAssertions();
        soft.assertThat(singleUser.statusCode()).isEqualTo(200);
        soft.assertThat(singleUser.<Integer>path("data.id")).isEqualTo(2);
        soft.assertThat(missingUser.extract().statusCode()).isEqualTo(404);
        soft.assertThat(singleUser.getTime()).isLessThan(5000L);
        soft.assertAll();
    }

    @Test(description = "Response payload parses into a typed bean via Jackson")
    @Story("Payload mapping")
    public void responseParsesIntoTypedBean() {
        var response = ApiClient.getResponse("/users/2");
        Map<String, Object> user = response.jsonPath().getMap("data");
        assertThat(user).containsEntry("id", 2).containsKey("email");
        assertThat(user.get("first_name")).isEqualTo("Janet");
    }
}
