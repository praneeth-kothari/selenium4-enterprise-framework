package com.enterprise.framework.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Layered configuration manager - the single source of runtime configuration.
 *
 * <p>Resolution order (highest wins):</p>
 * <ol>
 *   <li>System property ({@code -Dbrowser=firefox})</li>
 *   <li>Operating-system environment variable ({@code BROWSER})</li>
 *   <li>Environment-specific file ({@code config/{env}.properties}, chosen by {@code -Denv=qa})</li>
 *   <li>Default file ({@code config/framework.properties})</li>
 *   <li>Compiled-in fallback</li>
 * </ol>
 *
 * <p>Values support {@code ${ENV_VAR}} placeholders expanded from OS environment
 * variables - cloud credentials are injected without ever being committed
 * (cloud-native / 12-factor friendly). A local {@code config/*.properties} file
 * in the project root can additionally override any key for developer machines.</p>
 *
 * <p>Thread-safe: reads are lock-free via a concurrent cache, so parallel test
 * threads can query configuration freely.</p>
 */
public final class ConfigManager {

    private static final Logger LOG = LoggerFactory.getLogger(ConfigManager.class);

    private static final String DEFAULT_FILE = "config/framework.properties";
    private static final String ENV_FILE_FMT = "config/%s.properties";

    private static volatile Properties merged;
    private static final ConcurrentHashMap<String, String> CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, String> RUNTIME_OVERRIDES = new ConcurrentHashMap<>();

    private ConfigManager() {
    }

    /** Runtime override - wins over every layer (tests, dynamic configuration).
     * Takes effect immediately, even if the key was already resolved. */
    public static void setOverride(String key, String value) {
        RUNTIME_OVERRIDES.put(key, value);
        CACHE.put(key, value);
    }

    /** Removes a runtime override; the next read re-resolves from the layers. */
    public static void clearOverride(String key) {
        RUNTIME_OVERRIDES.remove(key);
        CACHE.remove(key);
    }

    /* ------------------------------------------------------------------ */
    /* Typed getters                                                       */
    /* ------------------------------------------------------------------ */

    public static String get(String key) {
        return get(key, null);
    }

    public static String get(String key, String defaultValue) {
        String resolved = resolve(key);
        if (resolved == null || resolved.isBlank()) {
            return defaultValue;
        }
        return resolved;
    }

    public static boolean getBoolean(String key, boolean defaultValue) {
        String value = resolve(key);
        return value == null || value.isBlank() ? defaultValue : Boolean.parseBoolean(value.trim());
    }

    public static int getInt(String key, int defaultValue) {
        String value = resolve(key);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            LOG.warn("Config key '{}' is not an integer ('{}') - using default {}", key, value, defaultValue);
            return defaultValue;
        }
    }

    public static long getLong(String key, long defaultValue) {
        String value = resolve(key);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    /** Convenience accessors for the keys the framework core depends on. */
    public static String env() {
        return get("env", "qa");
    }

    public static String browser() {
        return get("browser", "chrome");
    }

    public static boolean headless() {
        return getBoolean("headless", true);
    }

    public static String target() {
        return get("target", "local");
    }

    public static String gridUrl() {
        return get("grid.url", "http://localhost:4444");
    }

    public static String baseUrlUi() {
        return get("base.url.ui", "https://www.saucedemo.com");
    }

    public static String baseUrlApi() {
        return get("base.url.api", "https://reqres.in");
    }

    public static String apiBasePath() {
        return get("api.base.path", "/api");
    }

    public static String apiKey() {
        return get("api.key", "reqres-free-v1");
    }

    public static int defaultTimeout() {
        return getInt("default.timeout", 10);
    }

    public static int pageLoadTimeout() {
        return getInt("page.load.timeout", 30);
    }

    public static int pollIntervalMillis() {
        return getInt("poll.interval.millis", 200);
    }

    public static int retryMax() {
        return getInt("retry.max", 1);
    }

    public static boolean screenshotOnFailure() {
        return getBoolean("screenshot.on.failure", true);
    }

    public static int windowWidth() {
        return getInt("window.width", 1440);
    }

    public static int windowHeight() {
        return getInt("window.height", 900);
    }

    /* ------------------------------------------------------------------ */
    /* Resolution internals                                                */
    /* ------------------------------------------------------------------ */

    private static String resolve(String key) {
        String cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        String resolved = resolveUncached(key);
        if (resolved != null) {
            CACHE.putIfAbsent(key, resolved);
        }
        return resolved;
    }

    private static String resolveUncached(String key) {
        String override = RUNTIME_OVERRIDES.get(key);
        if (override != null) {
            return expand(override);
        }
        String sysProp = System.getProperty(key);
        if (sysProp != null && !sysProp.isBlank()) {
            return expand(sysProp);
        }
        String envVar = System.getenv(normalizeToEnvName(key));
        if (envVar != null && !envVar.isBlank()) {
            return expand(envVar);
        }
        String value = merged().getProperty(key);
        return value == null ? null : expand(value);
    }

    /** Expands {@code ${VAR}} placeholders from OS environment variables. */
    private static String expand(String value) {
        if (value == null || !value.contains("${")) {
            return value;
        }
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < value.length()) {
            int start = value.indexOf("${", i);
            if (start < 0) {
                out.append(value.substring(i));
                break;
            }
            int end = value.indexOf('}', start);
            if (end < 0) {
                out.append(value.substring(i));
                break;
            }
            out.append(value, i, start);
            String var = value.substring(start + 2, end);
            String resolved = System.getenv(var);
            if (resolved == null || resolved.isBlank()) {
                LOG.warn("Environment variable '{}' referenced in config is not set - substituting empty", var);
                resolved = "";
            }
            out.append(resolved);
            i = end + 1;
        }
        return out.toString();
    }

    /** {@code browser} -> {@code BROWSER}; {@code base.url.api} -> {@code BASE_URL_API}. */
    private static String normalizeToEnvName(String key) {
        return key.toUpperCase().replace('.', '_').replace('-', '_');
    }

    /** Merge order: defaults < environment file < local overrides. Lazy + synchronized. */
    private static Properties merged() {
        Properties current = merged;
        if (current == null) {
            synchronized (ConfigManager.class) {
                current = merged;
                if (current == null) {
                    Properties defaults = load(DEFAULT_FILE);
                    Properties envSpecific = load(String.format(ENV_FILE_FMT, env()));
                    Properties combined = new Properties(defaults);
                    combined.putAll(envSpecific);
                    merged = combined;
                    current = combined;
                    LOG.info("Configuration loaded - env='{}' ({} keys)", env(), combined.size());
                }
            }
        }
        return current;
    }

    private static Properties load(String classpathLocation) {
        Properties props = new Properties();
        try (InputStream in = ConfigManager.class.getClassLoader().getResourceAsStream(classpathLocation)) {
            if (in != null) {
                props.load(in);
            } else {
                LOG.debug("Config file not on classpath (skipped): {}", classpathLocation);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Failed reading config: " + classpathLocation, e);
        }
        // A local overrides file (never committed) wins for developer machines
        Path external = Path.of("config", Path.of(classpathLocation).getFileName().toString());
        if (Files.isRegularFile(external)) {
            try (InputStream in = Files.newInputStream(external)) {
                props.load(in);
                LOG.debug("Applied local override file: {}", external);
            } catch (IOException e) {
                throw new UncheckedIOException("Failed reading local override: " + external, e);
            }
        }
        return props;
    }
}
