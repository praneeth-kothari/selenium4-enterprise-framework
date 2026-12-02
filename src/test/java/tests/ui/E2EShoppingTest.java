package tests.ui;

import base.BaseUiTest;
import pages.CartPage;
import pages.CheckoutPage;
import pages.InventoryPage;
import pages.LoginPage;

import com.enterprise.framework.utils.RandomDataUtils;

import org.testng.annotations.Test;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Severity;
import io.qameta.allure.SeverityLevel;
import io.qameta.allure.Step;
import io.qameta.allure.Story;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Full purchase journey: login, add items, review cart, checkout with
 * synthetic (Datafaker) customer data, verify the order summary math and
 * confirmation. The demo flow for the framework's end-to-end capability.
 */
@Epic("Web UI")
@Feature("Checkout")
public class E2EShoppingTest extends BaseUiTest {

    @Test(description = "Complete purchase journey ends with an order confirmation",
            groups = {"e2e"})
    @Story("End-to-end purchase")
    @Severity(SeverityLevel.CRITICAL)
    public void completePurchaseJourneyEndsWithConfirmation() {
        // 1. Login
        InventoryPage inventory = login();

        // 2. Add two products
        inventory.addToCart("Sauce Labs Backpack").addToCart("Sauce Labs Bike Light");
        assertThat(inventory.cartCount()).isEqualTo(2);

        // 3. Review the cart
        CartPage cart = inventory.openCart();
        assertThat(cart.itemNames()).containsExactlyInAnyOrder(
                "Sauce Labs Backpack", "Sauce Labs Bike Light");

        // 4. Checkout with synthetic customer data
        CheckoutPage checkout = cart.startCheckout().fillInformation(
                RandomDataUtils.firstName(),
                RandomDataUtils.lastName(),
                RandomDataUtils.phoneNumber().replaceAll("[^0-9]", "").substring(0, 5));

        // 5. Verify the price summary (backpack 29.99 + bike light 9.99)
        String subtotal = checkout.subtotalText();
        log.info("Order summary - subtotal: {}, tax: {}, total: {}",
                subtotal, checkout.taxText(), checkout.totalText());
        assertThat(subtotal).contains("39.98");

        // 6. Finish and confirm
        checkout.finishOrder();
        assertThat(checkout.confirmationHeader()).contains("Thank you for your order");
    }

    @Step("Login as standard_user")
    private InventoryPage login() {
        new LoginPage().loginAs("standard_user", "secret_sauce");
        return new InventoryPage();
    }
}
