package pages;

import java.util.List;

import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;

import com.enterprise.framework.driver.DriverManager;
import com.enterprise.framework.pages.BasePage;
import com.enterprise.framework.utils.WaitUtils;

/**
 * Swag Labs shopping cart page.
 */
public class CartPage extends BasePage {

    private static final By TITLE = By.cssSelector(".title");
    private static final By CART_ITEMS = By.cssSelector(".cart_item");
    private static final By ITEM_NAMES = By.cssSelector(".inventory_item_name");
    private static final By CHECKOUT_BUTTON = By.id("checkout");

    public String pageTitle() {
        return textOf(TITLE);
    }

    public List<String> itemNames() {
        return DriverManager.getDriver().findElements(ITEM_NAMES).stream()
                .map(WebElement::getText).toList();
    }

    public int itemCount() {
        return DriverManager.getDriver().findElements(CART_ITEMS).size();
    }

    /** Removes a product from the cart by its exact name. */
    public CartPage removeItem(String productName) {
        String buttonId = "remove-" + productName.toLowerCase().replaceAll("[^a-z0-9]+", "-");
        WaitUtils.clickWithFallback(By.id(buttonId));
        WaitUtils.until(d -> itemCount() == 0 || !itemNames().contains(productName));
        return this;
    }

    public CheckoutPage startCheckout() {
        WaitUtils.clickWithFallback(CHECKOUT_BUTTON);
        return new CheckoutPage();
    }
}
