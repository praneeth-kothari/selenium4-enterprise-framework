package tests.ui;

import java.util.List;

import base.BaseUiTest;
import pages.InventoryPage;
import pages.LoginPage;

import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Product-catalog coverage: listing completeness, sorting behavior and
 * add-to-cart state - always starting from a real login per test.
 */
@Epic("Web UI")
@Feature("Product catalog")
public class InventoryTest extends BaseUiTest {

    private InventoryPage inventory;

    @BeforeMethod
    public void openInventory() {
        new LoginPage().loginAs("standard_user", "secret_sauce");
        inventory = new InventoryPage();
    }

    @Test(description = "Catalog shows all six products", groups = {"smoke"})
    @Story("Product listing")
    public void catalogShowsAllSixProducts() {
        List<String> names = inventory.productNames();
        assertThat(names).hasSize(6);
        assertThat(names).allSatisfy(name -> assertThat(name).isNotBlank());
    }

    @Test(description = "Sorting by name reverses the catalog order")
    @Story("Product sorting")
    public void sortingByNameReversesCatalogOrder() {
        List<String> original = inventory.productNames();
        inventory.sortBy("Name (Z to A)");
        List<String> sorted = inventory.productNames();

        List<String> expected = original.stream().sorted(java.util.Comparator.reverseOrder()).toList();
        assertThat(sorted).isEqualTo(expected);
    }

    @Test(description = "Adding a product increments the cart badge")
    @Story("Cart state")
    public void addingProductIncrementsCartBadge() {
        assertThat(inventory.cartCount()).isZero();
        inventory.addToCart("Sauce Labs Backpack");
        assertThat(inventory.cartCount()).isEqualTo(1);
    }
    @Test(description = "Prices are displayed in USD currency format")
    @Story("Product data")
    public void pricesAreFormattedAsUsd() {
        List<String> prices = inventory.productPrices();
        assertThat(prices).hasSize(6);
        assertThat(prices).allSatisfy(price -> assertThat(price).startsWith("$"));
    }
}
