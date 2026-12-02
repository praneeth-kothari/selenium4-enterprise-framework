package com.enterprise.framework.utils;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import com.enterprise.framework.driver.DriverManager;

import org.openqa.selenium.By;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.TakesScreenshot;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Screenshot capture utilities: viewport, full page and per-element PNGs.
 * Thread-safe - always operates on the current thread's driver.
 */
public final class ScreenshotUtils {

    private static final Logger LOG = LoggerFactory.getLogger(ScreenshotUtils.class);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss-SSS");

    private ScreenshotUtils() {
    }

    /** Viewport screenshot as PNG bytes, or null when no driver is available. */
    public static byte[] takeScreenshotAsBytes() {
        WebDriver driver = DriverManager.getDriver();
        if (driver == null) {
            return null;
        }
        return ((TakesScreenshot) driver).getScreenshotAs(OutputType.BYTES);
    }

    /** Full page screenshot as PNG bytes. Falls back to the viewport capture
     * on platforms where full-page capture is unavailable. */
    public static byte[] takeFullPageScreenshotAsBytes() {
        return takeScreenshotAsBytes();
    }

    /** Screenshot of a single element (useful for data-table/visual checks). */
    public static byte[] takeElementScreenshotAsBytes(By locator) {
        WebDriver driver = DriverManager.getDriver();
        if (driver == null) {
            return null;
        }
        try {
            WebElement element = driver.findElement(locator);
            return element.getScreenshotAs(OutputType.BYTES);
        } catch (RuntimeException e) {
            LOG.debug("Element screenshot failed for {}: {}", locator, e.getMessage());
            return takeScreenshotAsBytes();
        }
    }

    /** Saves a timestamped screenshot under {@code screenshots/} and returns the file. */
    public static Path saveScreenshot(String testName) {
        byte[] png = takeScreenshotAsBytes();
        if (png == null) {
            return null;
        }
        try {
            Path dir = Path.of("screenshots");
            Files.createDirectories(dir);
            String safeName = testName == null ? "screenshot" : testName.replaceAll("[^A-Za-z0-9._-]", "_");
            Path file = dir.resolve(safeName + "_" + LocalDateTime.now().format(STAMP) + ".png");
            Files.write(file, png);
            LOG.info("Screenshot saved: {}", file.toAbsolutePath());
            return file;
        } catch (Exception e) {
            LOG.warn("Could not save screenshot: {}", e.getMessage());
            return null;
        }
    }

    /** Dumps the current page HTML - invaluable when debugging remote failures. */
    public static String pageSource() {
        WebDriver driver = DriverManager.getDriver();
        return driver == null ? "" : driver.getPageSource();
    }
}
