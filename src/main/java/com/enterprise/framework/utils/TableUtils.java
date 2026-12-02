package com.enterprise.framework.utils;

import java.util.List;
import java.util.Map;

import com.enterprise.framework.driver.DriverManager;

import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;

/**
 * Reads HTML data tables into structured Java collections - the standard
 * pattern for verifying enterprise grids and result lists.
 */
public final class TableUtils {

    private TableUtils() {
    }

    /**
     * Reads an HTML table into rows of column-name -> cell-text maps.
     * Header is taken from {@code thead th}, falling back to the first row.
     */
    public static List<Map<String, String>> readTable(By tableLocator) {
        WebElement table = WaitUtils.waitForVisible(tableLocator);
        List<WebElement> headers = table.findElements(By.cssSelector("thead th"));
        if (headers.isEmpty()) {
            headers = table.findElements(By.cssSelector("tr:first-child th"));
        }
        List<String> headerNames = headers.stream().map(WebElement::getText).map(String::trim).toList();

        List<WebElement> bodyRows = table.findElements(By.cssSelector("tbody tr"));
        if (bodyRows.isEmpty()) {
            bodyRows = table.findElements(By.cssSelector("tr")).stream()
                    .skip(headerNames.isEmpty() ? 0 : 1)
                    .toList();
        }

        return bodyRows.stream()
                .map(row -> row.findElements(By.tagName("td")))
                .filter(cells -> !cells.isEmpty())
                .map(cells -> {
                    java.util.LinkedHashMap<String, String> rowMap = new java.util.LinkedHashMap<>();
                    for (int i = 0; i < cells.size() && i < headerNames.size(); i++) {
                        rowMap.put(headerNames.get(i), cells.get(i).getText().trim());
                    }
                    return (Map<String, String>) rowMap;
                })
                .toList();
    }

    /** Returns the text of a single cell located by row and column index (0-based). */
    public static String cell(By tableLocator, int row, int column) {
        List<Map<String, String>> data = readTable(tableLocator);
        if (row >= data.size()) {
            throw new IndexOutOfBoundsException("Row " + row + " not found; table has " + data.size() + " rows");
        }
        List<String> values = List.copyOf(data.get(row).values());
        if (column >= values.size()) {
            throw new IndexOutOfBoundsException("Column " + column + " not found");
        }
        return values.get(column);
    }
}
