package com.enterprise.framework.utils;

import java.time.Duration;
import java.util.function.Function;

import com.enterprise.framework.config.ConfigManager;
import com.enterprise.framework.driver.DriverManager;

import org.openqa.selenium.By;
import org.openqa.selenium.ElementClickInterceptedException;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedCondition;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.FluentWait;
import org.openqa.selenium.support.ui.Select;
import org.openqa.selenium.support.ui.WebDriverWait;

/**
 * Explicit/fluent wait utilities. Implicit waits stay disabled - all waiting
 * here is condition-based, which is the only parallel-safe pattern.
 */
public final class WaitUtils {

    private WaitUtils() {
    }

    public static WebDriverWait defaultWait() {
        return new WebDriverWait(DriverManager.getDriver(), Duration.ofSeconds(ConfigManager.defaultTimeout()));
    }

    public static WebDriverWait waitOfSeconds(long seconds) {
        return new WebDriverWait(DriverManager.getDriver(), Duration.ofSeconds(seconds));
    }

    /** Fluent wait ignoring the two most common parallel/SPA races. */
    public static FluentWait<WebDriver> fluentWait(long timeoutSeconds, long pollMillis) {
        return new FluentWait<>(DriverManager.getDriver())
                .withTimeout(Duration.ofSeconds(timeoutSeconds))
                .pollingEvery(Duration.ofMillis(pollMillis))
                .ignoring(StaleElementReferenceException.class)
                .ignoring(ElementClickInterceptedException.class);
    }

    public static WebElement waitForVisible(By locator) {
        return defaultWait().until(ExpectedConditions.visibilityOfElementLocated(locator));
    }

    public static WebElement waitForVisible(WebElement element) {
        return defaultWait().until(ExpectedConditions.visibilityOf(element));
    }

    public static WebElement waitForClickable(By locator) {
        return defaultWait().until(ExpectedConditions.elementToBeClickable(locator));
    }

    public static boolean waitForInvisible(By locator) {
        return defaultWait().until(ExpectedConditions.invisibilityOfElementLocated(locator));
    }

    public static void waitForText(By locator, String expectedText) {
        defaultWait().until(ExpectedConditions.textToBe(locator, expectedText));
    }

    public static void waitForAttribute(By locator, String attribute, String value) {
        defaultWait().until(ExpectedConditions.attributeToBe(locator, attribute, value));
    }

    public static void waitForUrlContains(String fraction) {
        defaultWait().until(ExpectedConditions.urlContains(fraction));
    }

    /** Waits until a custom condition built from the driver. */
    public static <T> T until(Function<WebDriver, T> condition) {
        return defaultWait().until(condition);
    }

    /** Waits for document readyState == complete (AJAX/SPA friendly). */
    public static void waitForPageReady() {
        fluentWait(ConfigManager.pageLoadTimeout(), ConfigManager.pollIntervalMillis())
                .until(d -> "complete".equals(((JavascriptExecutor) d)
                        .executeScript("return document.readyState")));
    }

    /** Waits until the element has no in-flight animations (jQuery-style SPAs). */
    public static void waitForAnimations(By locator) {
        fluentWait(ConfigManager.defaultTimeout(), ConfigManager.pollIntervalMillis())
                .until(d -> (Boolean) ((JavascriptExecutor) d).executeScript(
                        "var e = arguments[0]; return (!window.jQuery || jQuery.active === 0) "
                                + "&& (!e || !jQuery(e).is(':animated'));",
                        d.findElement(locator)));
    }

    /** Clears then types, waiting for the field to be actionable first. */
    public static void clearAndType(By locator, CharSequence text) {
        WebElement element = waitForClickable(locator);
        element.clear();
        element.sendKeys(text);
    }

    /** Click with an automatic JS fallback when overlays intercept the click. */
    public static void clickWithFallback(By locator) {
        try {
            waitForClickable(locator).click();
        } catch (ElementClickInterceptedException e) {
            WebElement element = waitForVisible(locator);
            ((JavascriptExecutor) DriverManager.getDriver())
                    .executeScript("arguments[0].click();", element);
        }
    }

    public static Select dropdown(By locator) {
        return new Select(waitForVisible(locator));
    }

    /** Generic polling for arbitrary boolean conditions with a friendly timeout. */
    public static boolean untilTrue(ExpectedCondition<Boolean> condition) {
        try {
            return defaultWait().until(condition);
        } catch (org.openqa.selenium.TimeoutException e) {
            return false;
        }
    }
}
