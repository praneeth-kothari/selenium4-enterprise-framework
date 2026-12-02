package com.enterprise.framework.driver;

import java.net.URI;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import com.enterprise.framework.api.CircuitBreaker;
import com.enterprise.framework.config.ConfigManager;

import org.openqa.selenium.Capabilities;
import org.openqa.selenium.MutableCapabilities;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.edge.EdgeDriver;
import org.openqa.selenium.edge.EdgeOptions;
import org.openqa.selenium.firefox.FirefoxDriver;
import org.openqa.selenium.firefox.FirefoxOptions;
import org.openqa.selenium.remote.RemoteWebDriver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds WebDriver instances for every execution target.
 *
 * <p>Supported targets: local (Selenium Manager resolves drivers automatically),
 * Selenium Grid 4 / Docker / Kubernetes, BrowserStack, Sauce Labs and LambdaTest.
 * All browser configuration comes from {@link ConfigManager}, overridable per run
 * with system properties, e.g. {@code mvn test -Dbrowser=firefox -Dheadless=true}.</p>
 *
 * <p>Thread-safe: parallel test threads each call {@link #createDriver()} and get
 * an independent driver; nothing here is shared mutable state.</p>
 */
public final class DriverFactory {

    private static final Logger LOG = LoggerFactory.getLogger(DriverFactory.class);

    private DriverFactory() {
    }

    /** Creates a driver for the current thread based on the configured target.
     * Transient spawn failures (grid cold-start, cloud throttling, local
     * resource pressure) are retried with backoff before giving up. */
    public static WebDriver createDriver() {
        Target target = Target.from(ConfigManager.target());
        Browser browser = Browser.from(ConfigManager.browser());
        MutableCapabilities options = optionsFor(browser);

        int maxAttempts = 3;
        RuntimeException lastFailure = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                WebDriver driver = createForTarget(target, browser, options);
                configureDriver(driver);
                LOG.info("Driver started - target={} browser={} thread={} attempt={}",
                        target, browser, Thread.currentThread().getName(), attempt);
                return driver;
            } catch (org.openqa.selenium.SessionNotCreatedException e) {
                lastFailure = e;
                LOG.warn("Driver spawn failed (attempt {}/{}): {}", attempt, maxAttempts, e.getMessage());
                if (attempt < maxAttempts) {
                    try {
                        Thread.sleep(1000L * attempt);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw e;
                    }
                }
            }
        }
        CircuitBreaker.recordInfraFailure(lastFailure.toString());
        throw lastFailure;
    }

    private static WebDriver createForTarget(Target target, Browser browser, MutableCapabilities options) {
        return switch (target) {
            case LOCAL -> createLocal(browser, options);
            case GRID, DOCKER, KUBERNETES -> createRemote(ConfigManager.gridUrl(), options, target);
            case BROWSERSTACK -> createRemote(browserStackHub(), browserStackOptions(options, browser), target);
            case SAUCELABS -> createRemote(sauceHub(), sauceOptions(options, browser), target);
            case LAMBDATEST -> createRemote(lambdaTestHub(), lambdaTestOptions(options, browser), target);
        };
    }

    /* ------------------------------------------------------------------ */
    /* Local browsers                                                      */
    /* ------------------------------------------------------------------ */

    private static WebDriver createLocal(Browser browser, MutableCapabilities options) {
        return switch (browser) {
            case CHROME -> new ChromeDriver((ChromeOptions) options);
            case FIREFOX -> new FirefoxDriver((FirefoxOptions) options);
            case EDGE -> new EdgeDriver((EdgeOptions) options);
            default -> throw new IllegalArgumentException(
                    "Browser " + browser + " is only available on cloud/grid targets");
        };
    }

    private static WebDriver createRemote(String hubUrl, Capabilities capabilities, Target target) {
        URI uri = URI.create(hubUrl);
        LOG.info("Connecting to remote hub - target={} url={}", target, hubUrl);
        try {
            return new RemoteWebDriver(uri.toURL(), capabilities);
        } catch (java.net.MalformedURLException e) {
            throw new IllegalStateException("Malformed hub URL: " + hubUrl, e);
        }
    }

    /* ------------------------------------------------------------------ */
    /* W3C browser options                                                 */
    /* ------------------------------------------------------------------ */

    private static MutableCapabilities optionsFor(Browser browser) {
        boolean headless = ConfigManager.headless();
        return switch (browser) {
            case CHROME -> chromeOptions(headless);
            case FIREFOX -> firefoxOptions(headless);
            case EDGE -> edgeOptions(headless);
            default -> throw new IllegalArgumentException(
                    "Browser " + browser + " is only available on cloud/grid targets");
        };
    }

    private static ChromeOptions chromeOptions(boolean headless) {
        ChromeOptions options = new ChromeOptions();
        if (headless) {
            options.addArguments("--headless=new");
        }
        // CI/container-friendly flags
        options.addArguments("--no-sandbox", "--disable-dev-shm-usage",
                "--disable-gpu", "--window-size=" + ConfigManager.windowWidth() + "," + ConfigManager.windowHeight());
        options.addArguments("--remote-allow-origins=*");
        // Suppress Chrome's password-leak warning which blocks saucedemo.com interactions
        Map<String, Object> prefs = new HashMap<>();
        prefs.put("profile.password_manager_leak_detection", false);
        options.setExperimentalOption("prefs", prefs);
        options.setAcceptInsecureCerts(true);
        return options;
    }
    private static FirefoxOptions firefoxOptions(boolean headless) {
        FirefoxOptions options = new FirefoxOptions();
        if (headless) {
            options.addArguments("-headless");
        }
        options.addArguments("--width=" + ConfigManager.windowWidth(), "--height=" + ConfigManager.windowHeight());
        options.setAcceptInsecureCerts(true);
        return options;
    }

    private static EdgeOptions edgeOptions(boolean headless) {
        EdgeOptions options = new EdgeOptions();
        if (headless) {
            options.addArguments("--headless=new");
        }
        options.addArguments("--no-sandbox", "--disable-dev-shm-usage",
                "--window-size=" + ConfigManager.windowWidth() + "," + ConfigManager.windowHeight());
        options.setAcceptInsecureCerts(true);
        return options;
    }

    /* ------------------------------------------------------------------ */
    /* Cloud vendor options (W3C vendor-prefixed capability maps)          */
    /* ------------------------------------------------------------------ */

    private static String browserStackHub() {
        String user = ConfigManager.get("browserstack.username");
        String key = ConfigManager.get("browserstack.access.key");
        if (user == null || user.isBlank() || key == null || key.isBlank()) {
            throw new IllegalStateException(
                    "BrowserStack credentials missing - set BROWSERSTACK_USERNAME and BROWSERSTACK_ACCESS_KEY env vars");
        }
        return "https://" + user + ":" + key + "@hub.browserstack.com";
    }

    private static MutableCapabilities browserStackOptions(MutableCapabilities options, Browser browser) {
        Map<String, Object> bstack = new HashMap<>();
        bstack.put("buildName", buildName());
        bstack.put("sessionName", sessionName());
        bstack.put("os", ConfigManager.get("browserstack.os", "Windows"));
        bstack.put("osVersion", ConfigManager.get("browserstack.osVersion", "11"));
        bstack.put("local", ConfigManager.getBoolean("browserstack.local", false));
        bstack.put("seleniumVersion", "4.54.0");
        String browserVersion = ConfigManager.get("browser.version");
        if (browserVersion != null && !browserVersion.isBlank() && browser != Browser.SAFARI) {
            options.setCapability("browserVersion", browserVersion);
        }
        options.setCapability("bstack:options", bstack);
        return options;
    }
    private static String sauceHub() {
        String user = ConfigManager.get("sauce.username");
        String key = ConfigManager.get("sauce.access.key");
        if (user == null || user.isBlank() || key == null || key.isBlank()) {
            throw new IllegalStateException(
                    "Sauce Labs credentials missing - set SAUCE_USERNAME and SAUCE_ACCESS_KEY env vars");
        }
        return "https://" + user + ":" + key + "@ondemand."
                + ConfigManager.get("sauce.region", "us-west-1") + ".saucelabs.com/wd/hub";
    }

    private static MutableCapabilities sauceOptions(MutableCapabilities options, Browser browser) {
        Map<String, Object> sauce = new HashMap<>();
        sauce.put("build", buildName());
        sauce.put("name", sessionName());
        if (browser == Browser.SAFARI) {
            sauce.put("platformName", "macOS " + ConfigManager.get("sauce.platform.version", "13"));
        }
        options.setCapability("sauce:options", sauce);
        return options;
    }

    private static String lambdaTestHub() {
        String user = ConfigManager.get("lambdatest.username");
        String key = ConfigManager.get("lambdatest.access.key");
        if (user == null || user.isBlank() || key == null || key.isBlank()) {
            throw new IllegalStateException(
                    "LambdaTest credentials missing - set LT_USERNAME and LT_ACCESS_KEY env vars");
        }
        return "https://" + user + ":" + key + "@hub.lambdatest.com";
    }

    private static MutableCapabilities lambdaTestOptions(MutableCapabilities options, Browser browser) {
        Map<String, Object> lt = new HashMap<>();
        lt.put("build", buildName());
        lt.put("name", sessionName());
        lt.put("video", true);
        lt.put("network", true);
        lt.put("console", true);
        if (browser == Browser.SAFARI) {
            lt.put("platformName", "macOS " + ConfigManager.get("lambdatest.platform.version", "14"));
        }
        options.setCapability("LT:Options", lt);
        return options;
    }
    private static String buildName() {
        // CI systems provide BUILD_NUMBER / BUILD_TAG / GITHUB_RUN_NUMBER
        String ciBuild = firstNonBlank(System.getenv("BUILD_NUMBER"), System.getenv("GITHUB_RUN_NUMBER"),
                System.getenv("BUILD_TAG"));
        String prefix = ConfigManager.get("cloud.build.prefix", "selenium4-enterprise");
        return ciBuild == null ? prefix + "-local-" + java.time.LocalDate.now() : prefix + "-" + ciBuild;
    }

    private static String sessionName() {
        // Filled in later by the TestNG listener when the test method is known
        return ConfigManager.get("cloud.session.name", "web-automation-session");
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return null;
    }

    /* ------------------------------------------------------------------ */
    /* Common driver configuration                                         */
    /* ------------------------------------------------------------------ */

    private static void configureDriver(WebDriver driver) {
        driver.manage().window().setSize(
                new org.openqa.selenium.Dimension(ConfigManager.windowWidth(), ConfigManager.windowHeight()));
        driver.manage().timeouts().implicitlyWait(Duration.ZERO);
        driver.manage().timeouts().scriptTimeout(Duration.ofSeconds(ConfigManager.defaultTimeout()));
        try {
            driver.manage().timeouts().pageLoadTimeout(Duration.ofSeconds(ConfigManager.pageLoadTimeout()));
        } catch (RuntimeException e) {
            LOG.debug("pageLoadTimeout not supported on this platform: {}", e.getMessage());
        }
    }
}
