package com.enterprise.framework.report;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.qameta.allure.Allure;

/**
 * Central Allure integration: environment metadata, steps and attachments.
 *
 * <p>Results land in {@code target/allure-results}. View with
 * {@code mvn allure:serve} (or the Allure 3 CLI: {@code allure serve target/allure-results}).</p>
 */
public final class AllureManager {

    private static final Logger LOG = LoggerFactory.getLogger(AllureManager.class);

    private AllureManager() {
    }

    /** Writes runtime metadata that Allure renders on the report home page. */
    public static void writeEnvironment() {
        Path resultsDir = Path.of(System.getProperty("allure.results.directory", "target/allure-results"));
        try {
            Files.createDirectories(resultsDir);
            Map<String, String> env = new LinkedHashMap<>();
            env.put("Environment", com.enterprise.framework.config.ConfigManager.env());
            env.put("Target", com.enterprise.framework.config.ConfigManager.target());
            env.put("Browser", com.enterprise.framework.config.ConfigManager.browser());
            env.put("Headless", String.valueOf(com.enterprise.framework.config.ConfigManager.headless()));
            env.put("Base URL (UI)", com.enterprise.framework.config.ConfigManager.baseUrlUi());
            env.put("Base URL (API)", com.enterprise.framework.config.ConfigManager.baseUrlApi());
            env.put("Thread", Thread.currentThread().getName());

            Path envFile = resultsDir.resolve("environment.properties");
            StringBuilder sb = new StringBuilder();
            env.forEach((k, v) -> sb.append(k).append('=').append(v).append('\n'));
            Files.writeString(envFile, sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.warn("Could not write Allure environment file: {}", e.getMessage());
        }
    }

    /** Attaches a PNG screenshot to the current Allure test. */
    public static void attachScreenshot(String name, byte[] png) {
        if (png != null && png.length > 0) {
            Allure.getLifecycle().addAttachment(name, "image/png",
                    new java.io.ByteArrayInputStream(png),
                    io.qameta.allure.AttachmentOptions.withFileExtension("png"));
        }
    }

    /** Attaches arbitrary text (page source, logs, request/response dumps). */
    public static void attachText(String name, String content) {
        if (content != null && !content.isBlank()) {
            Allure.attachment(name, content);
        }
    }

    /** Attaches a JSON document (e.g. an API response body). */
    public static void attachJson(String name, String json) {
        if (json != null && !json.isBlank()) {
            Allure.attachment(name, json);
        }
    }
}
