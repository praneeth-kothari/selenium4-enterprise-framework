package com.enterprise.framework.pages;

import org.openqa.selenium.By;

import com.enterprise.framework.config.ConfigManager;
import com.enterprise.framework.driver.DriverManager;
import com.enterprise.framework.utils.WaitUtils;

import io.qameta.allure.Step;

/**
 * Common behavior for every page object: navigation, page-ready waits and
 * generic element queries. Page objects extend this and use the framework
 * utilities - they never instantiate drivers themselves.
 */
public abstract class BasePage {

    /** Navigates the current thread's driver to a path relative to the UI base URL. */
    @Step("Navigate to {path}")
    public void open(String path) {
        String url = ConfigManager.baseUrlUi() + path;
        DriverManager.getDriver().get(url);
        WaitUtils.waitForPageReady();
    }

    public String title() {
        return DriverManager.getDriver().getTitle();
    }

    public String url() {
        return DriverManager.getDriver().getCurrentUrl();
    }

    public String textOf(By locator) {
        return WaitUtils.waitForVisible(locator).getText();
    }

    public boolean isDisplayed(By locator) {
        return com.enterprise.framework.utils.ElementActions.isVisible(locator);
    }
}
