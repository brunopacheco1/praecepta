/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum;

/**
 * Finds the cells of a decision table that match no value of their column ({@link Kind#UNMATCHABLE_CELL}), whatever the
 * hit policy. A cell of the bitset index is such a cell when no class of values a valid input can fall in satisfies it,
 * the class of missing values included: {@code "MULTI"} in a column of the input values {@code "FAST","SMALL"}, as a value
 * outside them is rejected, or {@code < time("00:00:00")}. That is exact, as the classes are all there are
 * ({@link ColumnIndex}).
 */
final class UnmatchableCells {

    /** Column names and input values may be long, above all a column's whose name is its input expression. */
    private static final int MAX_TEXT = 200;

    private final List<Praeceptum> rules;
    private final TableColumns columns;
    private final BitsetIndex index;
    /** The issues found, by rule (index in rule order). */
    private final Map<Integer, List<Issue>> byRule = new TreeMap<>();

    private UnmatchableCells(List<Praeceptum> rules, TableColumns columns, BitsetIndex index) {
        this.rules = rules;
        this.columns = columns;
        this.index = index;
    }

    /** The cells of a table that match no value of their column, one issue each, in rule order. */
    static List<Issue> find(List<Praeceptum> rules, TableColumns columns, BitsetIndex index) {
        var cells = new UnmatchableCells(rules, columns, index);
        for (int c = 0; c < index.columnCount(); c++) {
            cells.findIn(index.column(c));
        }
        return cells.byRule.values().stream().flatMap(List::stream).toList();
    }

    /** Reports the cells of a column that no value it takes, a missing one included, satisfies. */
    private void findIn(ColumnIndex column) {
        var unmatched = index.allRules();
        BitsetIndex.andNot(unmatched, matchedRules(column));
        for (int bit = BitsetIndex.next(unmatched, 0); bit >= 0; bit = BitsetIndex.next(unmatched, bit + 1)) {
            int rule = index.ruleAt(bit);
            var cell = Objects.requireNonNull(rules.get(rule).input().values().get(column.name), "a cell that tests its column has text");
            var declared = columns.allowedValues().get(column.name);
            add(rule, column.name, cell, declared == null
                    ? "holds for no %s the column takes, so the rule never matches".formatted(column.type.feelName())
                    : ("holds for none of the column's input values (%s), and any other value is rejected, so the rule never matches; "
                            + "correct the cell or the input values").formatted(shortened(declared)));
        }
    }

    private void add(int rule, String column, String cell, String reason) {
        int id = rules.get(rule).priority();
        byRule.computeIfAbsent(rule, any -> new ArrayList<>()).add(new Issue(Kind.UNMATCHABLE_CELL, List.of(id),
                "rule %s, column '%s': '%s' %s".formatted(id, shortened(column), shortened(cell), reason), Map.of()));
    }

    /** The rules whose cell of the column some value it takes satisfies, a missing one included, by bit. */
    private long[] matchedRules(ColumnIndex column) {
        var matched = new long[index.words()];
        if (!column.holdsLists()) {
            addMatched(matched, column);
            return matched;
        }
        // an element satisfies a positive cell if a list of it does; the empty list satisfies every not(...)
        var lists = column.lists();
        addMatched(matched, lists.elements());
        BitsetIndex.and(matched, lists.positiveRules());
        BitsetIndex.orDense(matched, lists.anyRules());
        BitsetIndex.orDense(matched, lists.negatedRules());
        BitsetIndex.orDense(matched, lists.missingRules());
        return matched;
    }

    /** Adds the rules that accept a class of values that a valid input can fall in. */
    private static void addMatched(long[] matched, ColumnIndex column) {
        for (int k = 0; k < column.classCount(); k++) {
            if (column.canOccur(k)) {
                Masks.or(matched, column.masks[k]);
            }
        }
    }

    /** A text on one line, cut if it is long. */
    private static String shortened(String text) {
        var line = text.strip().replaceAll("\\s+", " ");
        return line.length() <= MAX_TEXT ? line : line.substring(0, MAX_TEXT) + "...";
    }
}
