package pages;

import org.openqa.selenium.By;

import com.enterprise.framework.pages.BasePage;
import com.enterprise.framework.utils.WaitUtils;

/**
 * Swag Labs checkout flow: your-information form, overview with the price
 * summary, and the final confirmation page.
 */
public class CheckoutPage extends BasePage {

    private static final By FIRST_NAME = By.id("first-name");
    private static final By LAST_NAME = By.id("last-name");
    private static final By POSTAL_CODE = By.id("postal-code");
    private static final By CONTINUE_BUTTON = By.id("continue");
    private static final By SUBTOTAL_LABEL = By.cssSelector(".summary_subtotal_label");
    private static final By TAX_LABEL = By.cssSelector(".summary_tax_label");
    private static final By TOTAL_LABEL = By.cssSelector(".summary_total_label");
    private static final By FINISH_BUTTON = By.id("finish");
    private static final By COMPLETE_HEADER = By.cssSelector(".complete-header");

    /** Fills the Your Information form and continues to the overview page. */
    public CheckoutPage fillInformation(String firstName, String lastName, String postalCode) {
        WaitUtils.clearAndType(FIRST_NAME, firstName);
        WaitUtils.clearAndType(LAST_NAME, lastName);
        WaitUtils.clearAndType(POSTAL_CODE, postalCode);
        WaitUtils.clickWithFallback(CONTINUE_BUTTON);
        WaitUtils.waitForVisible(SUBTOTAL_LABEL);
        return this;
    }

    public String subtotalText() {
        return textOf(SUBTOTAL_LABEL);
    }

    public String taxText() {
        return textOf(TAX_LABEL);
    }

    public String totalText() {
        return textOf(TOTAL_LABEL);
    }

    /** Clicks Finish and waits for the order-confirmation page. */
    public CheckoutPage finishOrder() {
        WaitUtils.clickWithFallback(FINISH_BUTTON);
        WaitUtils.waitForVisible(COMPLETE_HEADER);
        return this;
    }

    public String confirmationHeader() {
        return textOf(COMPLETE_HEADER);
    }
}
