package com.enterprise.framework.utils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.enterprise.framework.driver.DriverManager;

import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WindowType;

/**
 * Window/tab/frame management using the Selenium 4 window-type API
 * ({@code switchTo().newWindow()}), plus window handles and geometry.
 */
public final class WindowUtils {

    private WindowUtils() {
    }

    /** Opens {@code url} in a brand-new browser tab and switches to it. */
    public static void openInNewTab(String url) {
        WebDriver driver = DriverManager.getDriver();
        String original = driver.getWindowHandle();
        driver.switchTo().newWindow(WindowType.TAB);
        driver.get(url);
        markOriginal(original);
    }

    /** Opens {@code url} in a new window and switches to it. */
    public static void openInNewWindow(String url) {
        WebDriver driver = DriverManager.getDriver();
        String original = driver.getWindowHandle();
        driver.switchTo().newWindow(WindowType.WINDOW);
        driver.get(url);
        markOriginal(original);
    }

    private static final ThreadLocal<Set<String>> KNOWN_HANDLES = ThreadLocal.withInitial(LinkedHashSet::new);

    private static void markOriginal(String handle) {
        KNOWN_HANDLES.get().add(handle);
    }

    /** Switches back to the first window opened by this thread. */
    public static void switchToFirstWindow() {
        WebDriver driver = DriverManager.getDriver();
        List<String> handles = new ArrayList<>(KNOWN_HANDLES.get());
        driver.switchTo().window(handles.isEmpty() ? driver.getWindowHandle() : handles.getFirst());
    }

    public static void switchToWindowByTitle(String titleSubstring) {
        WebDriver driver = DriverManager.getDriver();
        String current = driver.getWindowHandle();
        for (String handle : driver.getWindowHandles()) {
            driver.switchTo().window(handle);
            if (driver.getTitle().contains(titleSubstring)) {
                return;
            }
        }
        driver.switchTo().window(current);
        throw new IllegalStateException("No window with title containing: " + titleSubstring);
    }

    /** Closes every window except the active one and returns to the first window. */
    public static void closeExtraWindows() {
        WebDriver driver = DriverManager.getDriver();
        Set<String> keep = new LinkedHashSet<>();
        keep.add(KNOWN_HANDLES.get().stream().findFirst().orElse(driver.getWindowHandle()));
        for (String handle : driver.getWindowHandles()) {
            if (!keep.contains(handle)) {
                driver.switchTo().window(handle).close();
            }
        }
        driver.switchTo().window(keep.iterator().next());
    }

    public static String currentUrl() {
        return DriverManager.getDriver().getCurrentUrl();
    }

    public static String title() {
        return DriverManager.getDriver().getTitle();
    }
}
