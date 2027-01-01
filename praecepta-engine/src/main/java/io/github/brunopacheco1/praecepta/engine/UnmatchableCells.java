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
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;
import io.github.brunopacheco1.praecepta.engine.feel.FeelUnaryTests;

/**
 * Finds the cells of a decision table that match no value of their column ({@link Kind#UNMATCHABLE_CELL}), whatever the
 * hit policy. A cell of the bitset index is such a cell when no class of values a valid input can fall in satisfies it,
 * the class of missing values included: {@code "MULTI"} in a column of the input values {@code "FAST","SMALL"}, as a value
 * outside them is rejected, or {@code < time("00:00:00")}. That is exact, as the classes are all there are
 * ({@link ColumnIndex}).
 *
 * <p>A cell in the full FEEL language, which the index leaves to evaluation, is such a cell when the types show that no
 * value of the column satisfies it ({@link FeelUnaryTests#mismatch}): {@code kind = "A"} in a column of strings, as it is
 * a boolean the input is compared with (docs/DMN-CONFORMANCE.md, case 24). A missing value may still satisfy it, so the
 * issue does not say that the rule never matches. It reads only types that every value is sure to have: those of the
 * table's columns, and of the input data a graph gives it, which are checked when they are read. The type a graph works out
 * for a decision is not one of them: a filter {@code xs[i]} may give a list where an element was expected. A column that
 * declares no type, over a value of unknown type, is read as strings, so its cells are judged so too; where another type
 * would let the cell match, the issue says to declare it.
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

    /**
     * The cells of a table that match no value of their column, one issue each, in rule order.
     *
     * @param givenTypes the types of the values a graph gives the table's FEEL, of those whose every value is of its type
     * @param assumed    the names read as strings that may declare no type ({@link TableColumns#assumedStrings})
     */
    static List<Issue> find(List<Praeceptum> rules, TableColumns columns, BitsetIndex index, Map<String, FeelType> givenTypes,
            Set<String> assumed) {
        var cells = new UnmatchableCells(rules, columns, index);
        cells.findByType(givenTypes, assumed);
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

    /** Reports the cells in the full FEEL language whose types show that no value of their column satisfies them. */
    private void findByType(Map<String, FeelType> givenTypes, Set<String> assumed) {
        if (!columns.expressions().hasCells()) {
            return;
        }
        var names = columns.checkedTypes(givenTypes);
        for (int r = 0; r < rules.size(); r++) {
            for (var entry : columns.expressions().cells(r).entrySet()) {
                var column = entry.getKey();
                var tests = entry.getValue();
                var reason = tests.mismatch(columns.type(column), names::get);
                if (reason != null) {
                    add(r, column, tests.text(), "matches no value of the column: " + reason + typeToDeclare(column, tests, names, assumed));
                }
            }
        }
    }

    /**
     * What to declare where a cell matches no value only because a column that may declare no type, its own or one it reads,
     * is read as strings; empty where no other type would let it match, or where the cell is a condition on other inputs,
     * whose own remedy is a boolean column.
     */
    private String typeToDeclare(String column, FeelUnaryTests tests, Map<String, FeelType> names, Set<String> assumed) {
        var read = Stream.concat(Stream.of(column), tests.names().stream()).distinct().filter(assumed::contains).toList();
        if (read.isEmpty() || tests.mismatch(FeelType.of(ColumnType.BOOLEAN), names::get) == null
                || tests.mismatch(assumed.contains(column) ? FeelType.ANY : columns.type(column),
                name -> assumed.contains(name) ? FeelType.ANY : names.get(name)) != null) {
            return "";
        }
        var untyped = read.stream().map(name -> "'" + shortened(name) + "'").collect(Collectors.joining(" or "));
        return ("; a column without a typeRef, over a value of unknown type, is read as strings: declare the typeRef of %s "
                + "if its values are not strings").formatted(untyped);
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
