package pages;

import org.openqa.selenium.By;

import com.enterprise.framework.pages.BasePage;
import com.enterprise.framework.utils.WaitUtils;

/**
 * Swag Labs login page (https://www.saucedemo.com).
 * Selectors live only here - tests never touch them directly.
 */
public class LoginPage extends BasePage {

    private static final By USERNAME = By.id("user-name");
    private static final By PASSWORD = By.id("password");
    private static final By LOGIN_BUTTON = By.id("login-button");
    private static final By ERROR_MESSAGE = By.cssSelector("[data-test='error']");

    /** Types credentials and submits. Does NOT navigate - the caller decides
     * which page to expect next (success -> InventoryPage, failure -> stays). */
    public LoginPage loginAs(String username, String password) {
        WaitUtils.waitForVisible(USERNAME).sendKeys(username);
        WaitUtils.waitForVisible(PASSWORD).sendKeys(password);
        WaitUtils.clickWithFallback(LOGIN_BUTTON);
        return this;
    }

    public String errorMessage() {
        return WaitUtils.waitForVisible(ERROR_MESSAGE).getText();
    }

    public boolean errorIsShown() {
        return isDisplayed(ERROR_MESSAGE);
    }
}
