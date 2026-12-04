/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.loader.beans;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.loader.exceptions.ParsingInputOutputException;

public class FileRow {

    private final Map<String, @Nullable String> values = new HashMap<>();

    private final Integer rowNumber;

    public FileRow(Integer rowNumber) {
        this.rowNumber = rowNumber;
    }

    /** A cell's text; null if it is empty or the row has no such column. */
    public @Nullable String get(String key) {
        return values.get(key);
    }

    /** Sets a cell; an empty cell is stored as null. */
    public void set(String key, @Nullable String value) {
        values.put(key, value == null || value.isEmpty() ? null : value);
    }

    public Map<String, @Nullable String> get(Set<String> keys) {
        var filteredEntries = values.entrySet().stream()
                .filter(it -> keys.contains(it.getKey()))
                .collect(Collectors.toSet());

        if (filteredEntries.size() != keys.size()) {
            throw new ParsingInputOutputException();
        }

        var result = new HashMap<String, @Nullable String>();
        for (Map.Entry<String, @Nullable String> entry : filteredEntries) {
            result.put(entry.getKey(), entry.getValue());
        }
        return result;
    }

    public Integer getRowNumber() {
        return rowNumber;
    }

    public boolean isNotEmpty() {
        return values.values().stream().anyMatch(Objects::nonNull);
    }
}
