package pages;

import java.util.List;

import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.Select;

import com.enterprise.framework.pages.BasePage;
import com.enterprise.framework.utils.WaitUtils;

/**
 * Swag Labs products (inventory) page: listing, sorting, add-to-cart.
 */
public class InventoryPage extends BasePage {

    private static final By TITLE = By.cssSelector(".title");
    private static final By PRODUCT_NAMES = By.cssSelector(".inventory_item_name");
    private static final By PRODUCT_PRICES = By.cssSelector(".inventory_item_price");
    private static final By SORT_DROPDOWN = By.cssSelector("[data-test='product-sort-container']");
    private static final By CART_BADGE = By.cssSelector(".shopping_cart_badge");
    private static final By CART_LINK = By.cssSelector(".shopping_cart_link");

    public String pageTitle() {
        return textOf(TITLE);
    }

    public List<String> productNames() {
        return com.enterprise.framework.driver.DriverManager.getDriver().findElements(PRODUCT_NAMES).stream()
                .map(WebElement::getText).toList();
    }

    public List<String> productPrices() {
        return com.enterprise.framework.driver.DriverManager.getDriver().findElements(PRODUCT_PRICES).stream()
                .map(WebElement::getText).toList();
    }

    public void sortBy(String visibleText) {
        new Select(WaitUtils.waitForVisible(SORT_DROPDOWN)).selectByVisibleText(visibleText);
        WaitUtils.until(d -> !productNames().isEmpty());
    }

    /** Adds a product to the cart by its exact name. */
    public InventoryPage addToCart(String productName) {
        String buttonId = "add-to-cart-" + productName.toLowerCase().replaceAll("[^a-z0-9]+", "-");
        WaitUtils.clickWithFallback(By.id(buttonId));
        return this;
    }

    public int cartCount() {
        List<WebElement> badges = com.enterprise.framework.driver.DriverManager.getDriver()
                .findElements(CART_BADGE);
        return badges.isEmpty() ? 0 : Integer.parseInt(badges.getFirst().getText());
    }

    public CartPage openCart() {
        WaitUtils.clickWithFallback(CART_LINK);
        return new CartPage();
    }
}
