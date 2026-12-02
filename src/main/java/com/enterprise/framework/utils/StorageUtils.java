package com.enterprise.framework.utils;

import java.util.Base64;
import java.util.Set;

import com.enterprise.framework.driver.DriverManager;

import org.openqa.selenium.Cookie;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;

/**
 * Browser-state utilities: cookies, localStorage, sessionStorage - used for
 * session reuse, cache priming and verifying client-side persistence.
 */
public final class StorageUtils {

    private StorageUtils() {
    }

    private static WebDriver driver() {
        return DriverManager.getDriver();
    }

    public static void addCookie(String name, String value) {
        driver().manage().addCookie(new Cookie(name, value));
    }

    public static String cookieValue(String name) {
        Cookie cookie = driver().manage().getCookieNamed(name);
        return cookie == null ? null : cookie.getValue();
    }

    public static void deleteCookie(String name) {
        driver().manage().deleteCookieNamed(name);
    }

    public static void deleteAllCookies() {
        driver().manage().deleteAllCookies();
    }

    public static Set<Cookie> allCookies() {
        return driver().manage().getCookies();
    }

    public static String localStorageItem(String key) {
        return (String) js().executeScript("return window.localStorage.getItem(arguments[0]);", key);
    }

    public static void setLocalStorageItem(String key, String value) {
        js().executeScript("window.localStorage.setItem(arguments[0], arguments[1]);", key, value);
    }

    public static String sessionStorageItem(String key) {
        return (String) js().executeScript("return window.sessionStorage.getItem(arguments[0]);", key);
    }

    /** Base64-encodes a basic-auth header value (session priming helpers). */
    public static String basicAuth(String user, String password) {
        return "Basic " + Base64.getEncoder().encodeToString((user + ":" + password).getBytes());
    }

    private static JavascriptExecutor js() {
        return (JavascriptExecutor) driver();
    }
}
