/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.benchmarks.modes;

import java.io.BufferedReader;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;

/**
 * The inputs of a model as the modes harness reads them from {@code <model>.inputs}: a header of
 * {@code column:TYPE} fields, then one input per line, its values tab-separated in column order, {@value #NULL}
 * for a missing value. Values are {@code String}, {@code BigDecimal} or {@code LocalDate}, by column type.
 *
 * @param columns the input columns (or the graph's input data), in order
 * @param types   the type of each
 * @param rows    the inputs, each value of the type of its column
 */
public record ModeWorkload(List<String> columns, List<ColumnType> types, List<Object[]> rows) {

    /** How a missing value is written. */
    public static final String NULL = "\\N";

    /** Reads the whole file. */
    public static ModeWorkload read(Path file) throws IOException {
        return parse(Files.readAllLines(file, StandardCharsets.UTF_8), Integer.MAX_VALUE);
    }

    /** Reads the header and the first input only, without reading the rest of the file. */
    public static ModeWorkload readFirst(Path file) throws IOException {
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            var header = reader.readLine();
            var first = reader.readLine();
            if (header == null || first == null) {
                throw new IllegalStateException("No input in " + file);
            }
            return parse(List.of(header, first), 1);
        }
    }

    /** Parses lines as {@link #lines()} writes them, keeping at most {@code limit} inputs. */
    public static ModeWorkload parse(List<String> lines, int limit) {
        var columns = new ArrayList<String>();
        var types = new ArrayList<ColumnType>();
        for (var field : lines.getFirst().split("\t")) {
            int colon = field.lastIndexOf(':');
            columns.add(field.substring(0, colon));
            types.add(ColumnType.valueOf(field.substring(colon + 1)));
        }
        var rows = new ArrayList<Object[]>();
        for (var line : lines.subList(1, (int) Math.min(lines.size(), limit + 1L))) {
            var fields = line.split("\t", -1);
            if (fields.length != columns.size()) {
                throw new IllegalArgumentException("Expected %d values: %s".formatted(columns.size(), line));
            }
            var row = new Object[fields.length];
            for (int c = 0; c < fields.length; c++) {
                row[c] = value(types.get(c), fields[c]);
            }
            rows.add(row);
        }
        return new ModeWorkload(List.copyOf(columns), List.copyOf(types), List.copyOf(rows));
    }

    /** A workload of maps, such as the benchmarks generate, in the given column order. */
    public static ModeWorkload of(List<String> columns, List<ColumnType> types, List<Map<String, Object>> inputs) {
        var rows = new ArrayList<Object[]>(inputs.size());
        for (var input : inputs) {
            var row = new Object[columns.size()];
            for (int c = 0; c < row.length; c++) {
                row[c] = input.get(columns.get(c));
            }
            rows.add(row);
        }
        return new ModeWorkload(List.copyOf(columns), List.copyOf(types), List.copyOf(rows));
    }

    /** The lines {@link #parse} reads. */
    public List<String> lines() {
        var lines = new ArrayList<String>(rows.size() + 1);
        var header = new ArrayList<String>(columns.size());
        for (int c = 0; c < columns.size(); c++) {
            header.add(columns.get(c) + ":" + types.get(c));
        }
        lines.add(String.join("\t", header));
        for (var row : rows) {
            var fields = new ArrayList<String>(row.length);
            for (var value : row) {
                fields.add(switch (value) {
                    case null -> NULL;
                    case BigDecimal number -> number.toPlainString();
                    default -> value.toString();
                });
            }
            lines.add(String.join("\t", fields));
        }
        return lines;
    }

    private static Object value(ColumnType type, String text) {
        if (text.equals(NULL)) {
            return null;
        }
        return switch (type) {
            case STRING -> text;
            case NUMBER -> new BigDecimal(text);
            case DATE -> LocalDate.parse(text);
            default -> throw new IllegalArgumentException("The modes harness reads STRING, NUMBER and DATE values, not " + type);
        };
    }
}
