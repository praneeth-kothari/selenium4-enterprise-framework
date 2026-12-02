package com.enterprise.framework.driver;

import org.openqa.selenium.WebDriver;

/**
 * Thread-safe WebDriver container.
 *
 * <p>Parallel-safe by design: every test thread gets its own driver via a
 * {@link ThreadLocal}. Tests never call {@code new ChromeDriver()} directly -
 * they read the driver for the current thread from here.</p>
 */
public final class DriverManager {

    private static final ThreadLocal<WebDriver> DRIVER = new ThreadLocal<>();

    private DriverManager() {
    }

    public static void setDriver(WebDriver driver) {
        DRIVER.set(driver);
    }

    public static WebDriver getDriver() {
        return DRIVER.get();
    }

    public static boolean hasDriver() {
        return DRIVER.get() != null;
    }

    public static void unload() {
        WebDriver driver = DRIVER.get();
        if (driver != null) {
            try {
                driver.quit();
            } catch (RuntimeException e) {
                // Best effort - browser may already be gone
            }
        }
        DRIVER.remove();
    }
}
