package com.enterprise.framework.utils;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * JSON (Jackson) helpers used by data providers and API tests.
 * The shared mapper is lenient on unknown properties and prints pretty JSON.
 */
public final class JsonUtils {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private JsonUtils() {
    }

    public static ObjectMapper mapper() {
        return MAPPER;
    }

    /** Deserializes a classpath resource into a list of typed beans. */
    public static <T> List<T> listFromResource(String resourcePath, TypeReference<List<T>> type) {
        try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalArgumentException("Classpath resource not found: " + resourcePath);
            }
            return MAPPER.readValue(in, type);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed reading JSON resource: " + resourcePath, e);
        }
    }

    /** Deserializes a classpath resource into a typed bean. */
    public static <T> T fromResource(String resourcePath, Class<T> type) {
        try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalArgumentException("Classpath resource not found: " + resourcePath);
            }
            return MAPPER.readValue(in, type);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed reading JSON resource: " + resourcePath, e);
        }
    }

    /** Reads a JSON file into a generic tree of maps/lists. */
    public static Map<String, Object> mapFromFile(Path file) {
        try {
            return MAPPER.readValue(Files.newInputStream(file),
                    new TypeReference<Map<String, Object>>() {
                    });
        } catch (IOException e) {
            throw new UncheckedIOException("Failed reading JSON file: " + file, e);
        }
    }

    /** Serializes any object to pretty JSON (used for Allure attachments). */
    public static String toJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
