package com.enterprise.framework.utils;

import java.time.Duration;

import com.enterprise.framework.driver.DriverManager;

import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;

/**
 * High-level element interactions with built-in waits and logging:
 * hover, drag-and-drop, double click, right click, scroll-into-view,
 * keyboard shortcuts and the Selenium 4 relative-locator helper.
 */
public final class ElementActions {

    private ElementActions() {
    }

    public static Actions actions() {
        return new Actions(DriverManager.getDriver());
    }

    public static void click(WebElement element) {
        WaitUtils.waitForVisible(element).click();
    }

    public static void type(WebElement element, CharSequence text) {
        WebElement visible = WaitUtils.waitForVisible(element);
        visible.clear();
        visible.sendKeys(text);
    }

    public static void hover(WebElement element) {
        actions().moveToElement(WaitUtils.waitForVisible(element)).perform();
    }

    public static void doubleClick(WebElement element) {
        actions().doubleClick(WaitUtils.waitForVisible(element)).perform();
    }

    public static void rightClick(WebElement element) {
        actions().contextClick(WaitUtils.waitForVisible(element)).perform();
    }

    /** Native Selenium 4 drag-and-drop (no JS workaround needed). */
    public static void dragAndDrop(WebElement source, WebElement target) {
        actions().dragAndDrop(WaitUtils.waitForVisible(source), WaitUtils.waitForVisible(target)).perform();
    }

    public static void scrollIntoView(WebElement element) {
        ((JavascriptExecutor) DriverManager.getDriver())
                .executeScript("arguments[0].scrollIntoView({block:'center', inline:'nearest'});", element);
    }

    public static void scrollToBottom() {
        ((JavascriptExecutor) DriverManager.getDriver())
                .executeScript("window.scrollTo(0, document.body.scrollHeight);");
    }

    public static void scrollToTop() {
        ((JavascriptExecutor) DriverManager.getDriver()).executeScript("window.scrollTo(0, 0);");
    }

    /** Presses Enter inside a field - common in search boxes and forms. */
    public static void pressEnter(WebElement element) {
        WaitUtils.waitForVisible(element).sendKeys(Keys.ENTER);
    }

    public static void pressEscape(WebElement element) {
        WaitUtils.waitForVisible(element).sendKeys(Keys.ESCAPE);
    }

    /** Selenium 4 relative locator example: finds an element positioned below another. */
    public static WebElement below(By anchor, By target) {
        WebDriver driver = DriverManager.getDriver();
        return driver.findElement(
                org.openqa.selenium.support.locators.RelativeLocator.with(target).below(anchor));
    }

    /** True when the element exists and is visible, false otherwise (never throws). */
    public static boolean isVisible(By locator) {
        return WaitUtils.untilTrue(d -> {
            var elements = d.findElements(locator);
            return !elements.isEmpty() && elements.getFirst().isDisplayed();
        });
    }

    /** Reads visible text with a wait - the workhorse for assertions. */
    public static String textOf(By locator) {
        return WaitUtils.waitForVisible(locator).getText();
    }

    /** Stabilization pause for visuals/animation-heavy UIs (kept explicit, never hidden). */
    public static void briefPause(long millis) {
        try {
            Thread.sleep(Duration.ofMillis(millis));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
