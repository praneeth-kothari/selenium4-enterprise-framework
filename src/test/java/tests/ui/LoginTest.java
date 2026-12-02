package tests.ui;

import base.BaseUiTest;
import pages.InventoryPage;
import pages.LoginPage;

import com.enterprise.framework.config.ConfigManager;
import com.enterprise.framework.dataprovider.DataProviderFactory;

import org.testng.annotations.Test;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Login matrix for Swag Labs driven entirely from external JSON test data
 * ({@code testdata/users.json}). Runs in parallel: every data row gets its
 * own browser session on its own thread.
 */
@Epic("Web UI")
@Feature("Authentication")
public class LoginTest extends BaseUiTest {

    @Test(dataProvider = "usersFromJson", dataProviderClass = DataProviderFactory.class,
            description = "Login behavior matches the user profile")
    @Story("Login matrix")
    public void loginBehaviorMatchesUserProfile(String profileKey, String username,
            String password, String description) {
        LoginPage loginPage = new LoginPage().loginAs(username, password);

        switch (profileKey) {
            case "standard", "performanceGlitch", "problem" -> {
                InventoryPage inventory = new InventoryPage();
                assertThat(inventory.pageTitle()).isEqualTo("Products");
            }
            case "lockedOut" -> assertThat(loginPage.errorMessage())
                    .contains("Sorry, this user has been locked out");
            default -> assertThat(loginPage.errorMessage())
                    .contains("Username and password do not match");
        }
    }

    @Test(description = "Valid credentials land on the products page",
            groups = {"smoke"})
    @Story("Happy-path login")
    public void validLoginLandsOnProductsPage() {
        LoginPage loginPage = new LoginPage().loginAs("standard_user", "secret_sauce");
        assertThat(new InventoryPage().pageTitle()).isEqualTo("Products");
        assertThat(loginPage.url()).contains("inventory");
    }
    @Test(description = "Empty submission surfaces a required-field error")
    @Story("Validation")
    public void emptySubmissionShowsRequiredError() {
        LoginPage loginPage = new LoginPage().loginAs("", "");
        assertThat(loginPage.errorMessage()).contains("Username is required");
    }

    @Test(description = "Base URL points at the configured environment")
    @Story("Environment wiring")
    public void applicationUrlMatchesConfiguredEnvironment() {
        LoginPage loginPage = new LoginPage();
        // The browser normalizes the base URL with a trailing slash
        assertThat(loginPage.url().replaceFirst("/$", "")).isEqualTo(ConfigManager.baseUrlUi());
    }
}
