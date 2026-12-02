package com.enterprise.framework.dataprovider;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.testng.annotations.DataProvider;

/**
 * Externalized test-data factory feeding TestNG {@code @DataProvider}s.
 *
 * <p>Data lives in {@code src/test/resources/testdata} - adding a test case
 * never requires touching test code. Providers are parallel-ready
 * ({@code parallel = true}) so each data row can run on its own thread.</p>
 */
public final class DataProviderFactory {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private DataProviderFactory() {
    }

    /**
     * JSON file with a top-level object; each key becomes one data row and the
     * nested object is flattened to {@code Object[]{key, Map<String,String>}}.
     * Used by the Swag Labs login matrix (users.json).
     */
    @DataProvider(name = "usersFromJson", parallel = true)
    public static Object[][] usersFromJson() {
        Map<String, Map<String, Object>> users = readJsonMap("testdata/users.json");
        List<Object[]> rows = new ArrayList<>();
        users.forEach((key, value) -> rows.add(new Object[] {
                key,
                String.valueOf(value.get("username")),
                String.valueOf(value.get("password")),
                String.valueOf(value.getOrDefault("description", ""))
        }));
        return rows.toArray(new Object[0][]);
    }

    /** Generic single-JSON-object file -> rows of [key, Map<String,Object>]. */
    public static Object[][] fromJsonMap(String resourcePath) {
        Map<String, Map<String, Object>> data = readJsonMap(resourcePath);
        return data.entrySet().stream()
                .map(e -> new Object[] { e.getKey(), e.getValue() })
                .toArray(Object[][]::new);
    }

    /** Generic CSV (with header row) -> rows of String[]. */
    public static Object[][] fromCsv(String resourcePath) {
        List<String[]> rows = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                Objects.requireNonNull(
                        DataProviderFactory.class.getClassLoader().getResourceAsStream(resourcePath),
                        "CSV resource not found: " + resourcePath),
                StandardCharsets.UTF_8))) {
            String header = reader.readLine();
            if (header == null) {
                return new Object[0][];
            }
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.isBlank()) {
                    rows.add(line.split(","));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Failed reading CSV: " + resourcePath, e);
        }
        return rows.toArray(new Object[0][]);
    }

    private static Map<String, Map<String, Object>> readJsonMap(String resourcePath) {
        try (var in = DataProviderFactory.class.getClassLoader().getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalArgumentException("Test data resource not found: " + resourcePath);
            }
            return MAPPER.readValue(in, new TypeReference<>() {
            });
        } catch (IOException e) {
            throw new UncheckedIOException("Failed reading test data: " + resourcePath, e);
        }
    }
}
