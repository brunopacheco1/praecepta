/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.feel.ExpressionSyntaxException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;
import io.github.brunopacheco1.praecepta.engine.feel.FeelUnaryTests;

/**
 * Writes input entries as DMN has them. In Camunda 7 a test is satisfied when it is true, or when its value is the input's;
 * in DMN one that does not name {@code ?} is satisfied only when its value is the input's (DMN 1.5, 7.3.2).
 *
 * @param names the names of what the decision requires
 * @param scope those names, in scope
 * @param types their types, null for one that is not known
 */
record Cells(List<String> names, FeelExpression.Scope scope, Function<String, @Nullable FeelType> types) {

    Cells(List<String> names, Function<String, @Nullable FeelType> types) {
        this(names, FeelExpression.namesScope(names), types);
    }

    private enum Kind {
        /** A value, a comparison or an interval, which both engines test the input with. */
        VALUE,
        /** An expression of {@code ?}, which is satisfied when it is true in both. */
        QUESTION,
        /** An expression that is true, false or null. */
        TRUTH,
        /** An expression that may be true, or any other value to compare the input with. */
        CONDITION,
        /** Not FEEL. */
        UNREADABLE,
    }

    /** Whether an entry tests nothing. */
    static boolean isAny(String cell) {
        var test = FeelText.withoutComments(cell);
        return test.isEmpty() || test.equals("-");
    }

    /** Whether an entry compares the input with a value. */
    boolean testsValue(String cell) {
        var tests = isAny(cell) ? null : FeelText.unaryTests(cell);
        return tests != null && tests.tests().stream().anyMatch(test -> kind(test) == Kind.VALUE);
    }

    /** The types of the literals an entry compares the input with. */
    List<ColumnType> literalTypes(String cell) {
        var types = new ArrayList<ColumnType>();
        var tests = isAny(cell) ? null : FeelText.unaryTests(cell);
        if (tests != null) {
            for (var test : tests.tests()) {
                var parsed = tests(test, scope);
                if (parsed != null && parsed.isSimple()) {
                    parsed.literals().stream().map(Types::of).forEach(types::add);
                }
            }
        }
        return types;
    }

    /**
     * An entry whose conditions are satisfied when they are true.
     *
     * @param alias the name Camunda 7 gives the input's value in the entry, which DMN has as {@code ?}; null if that is the
     *              input's own expression
     */
    String withConditions(String cell, @Nullable String alias) {
        var tests = isAny(cell) ? null : FeelText.unaryTests(cell);
        if (tests == null || tests.tests().stream().anyMatch(test -> kind(test) == Kind.UNREADABLE)) {
            return cell;
        }
        if (holdsTrue(tests)) {
            return tests.negated() ? "? in []" : "-";
        }
        var written = tests.tests().stream().map(test -> withCondition(test, alias, tests.negated())).toList();
        if (written.equals(tests.tests())) {
            return cell;
        }
        var list = String.join(", ", written);
        return tests.negated() ? "not(" + list + ")" : list;
    }

    /**
     * Whether one of several tests, or of those within {@code not(...)}, is {@code true}: Camunda 7 compares the input with it
     * only where it is the whole entry, and takes it there for a condition that holds whatever the input.
     */
    private static boolean holdsTrue(FeelText.Tests tests) {
        return (tests.negated() || tests.tests().size() > 1) && tests.tests().contains("true");
    }

    /**
     * Whether an entry reads the input's value in an expression, other than as this converter writes it in a condition that
     * did not.
     *
     * @param alias the name Camunda 7 gives the value
     */
    boolean readsValue(String cell, String alias) {
        var read = cell.replace("[true, ?]", "[true]").replace("or ? in (", "or true in (").replace("else ? in (", "else true in (");
        return FeelText.holdsWord(read, "?") || reads(read, alias);
    }

    private String withCondition(String test, @Nullable String alias, boolean negated) {
        var kind = kind(test);
        if (alias == null || !reads(test, alias)) {
            return kind == Kind.CONDITION || kind == Kind.TRUTH ? satisfied(test, kind, "?", negated) : test;
        }
        return bound(alias, "?", kind == Kind.QUESTION ? test : satisfied(test, kind, "?", negated));
    }

    /**
     * An entry as a condition that reads the value tested by name: true where the entry is satisfied. Null if the entry is
     * not FEEL.
     *
     * @param value  the name
     * @param source the expression that gives the value; null if the name is that of a variable
     */
    @Nullable String asCondition(String cell, String value, @Nullable String source) {
        var tests = FeelText.unaryTests(cell);
        if (tests == null || tests.tests().stream().anyMatch(test -> kind(test) == Kind.UNREADABLE)) {
            return null;
        }
        if (holdsTrue(tests)) {
            return String.valueOf(!tests.negated());
        }
        var conditions = tests.tests().stream().map(test -> satisfied(FeelText.withWord(test, "?", value), kind(test), value, tests.negated()))
                .toList();
        var condition = String.join(" or ", conditions);
        if (tests.negated()) {
            condition = "(not(" + condition + "))";
        }
        return source == null ? condition : bound(value, FeelText.embedded(source), condition);
    }

    /**
     * An expression that is true where Camunda 7 has a test satisfied by a value. Within {@code not(...)} it is false where
     * Camunda has the negation satisfied, as for a condition that is false or null, and null where it has neither, as for
     * values FEEL does not compare.
     */
    private static String satisfied(String test, Kind kind, String value, boolean negated) {
        var isTrueOrEqual = "list contains([true, %s], %s)".formatted(value, test);
        return switch (kind) {
            case VALUE -> "%s in (%s)".formatted(value, test);
            case QUESTION -> "(" + test + ")";
            case TRUTH -> isTrueOrEqual;
            default -> negated ? "%s or (if (%s) instance of boolean then false else %s in (%s))".formatted(isTrueOrEqual, test, value, test)
                    : "%s or %s in (%s)".formatted(isTrueOrEqual, value, test);
        };
    }

    private static String bound(String name, String value, String expression) {
        var result = name.equals("test") ? "holds" : "test";
        return "{%s: %s, %s: %s}.%s".formatted(name, value, result, expression, result);
    }

    private Kind kind(String test) {
        if (FeelText.holdsWord(test, "?")) {
            return tests(test, scope) == null ? Kind.UNREADABLE : Kind.QUESTION;
        }
        var simple = tests(test, scope);
        if (simple == null) {
            return Kind.UNREADABLE;
        }
        var expression = expression(test, scope);
        if (expression == null || simple.isSimple() && simple.names().isEmpty()) {
            return Kind.VALUE; // a comparison is no expression
        }
        var type = type(test);
        if (type.equals(FeelType.of(ColumnType.BOOLEAN))) {
            return Kind.TRUTH;
        }
        return type instanceof FeelType.Any || type instanceof FeelType.Null ? Kind.CONDITION : Kind.VALUE;
    }

    /** Whether tests read a name, other than as a name of their own or a part of a path. */
    private boolean reads(String test, String name) {
        if (!FeelText.holdsWord(test, name)) {
            return false;
        }
        var withName = new ArrayList<>(names);
        withName.add(name);
        var tests = tests(test, FeelExpression.namesScope(withName));
        return tests != null && tests.names().stream().anyMatch(read -> read.equals(name) || read.startsWith(name + "."));
    }

    /** The type of an expression's value, as far as the file tells. */
    FeelType type(String text) {
        var expression = expression(text, scope);
        return expression == null ? FeelType.ANY : expression.type(types);
    }

    /** Whether an expression gives a string, or null. */
    boolean isString(String text) {
        return type(text).equals(FeelType.of(ColumnType.STRING));
    }

    /** Whether an expression gives a list, or a single value that is no string. */
    boolean isNoString(String text) {
        var type = type(text);
        return type instanceof FeelType.ListOf || type instanceof FeelType.Simple && !type.equals(FeelType.of(ColumnType.STRING));
    }

    static @Nullable FeelExpression expression(String text, FeelExpression.Scope scope) {
        try {
            return FeelExpression.parse(text, scope);
        } catch (ExpressionSyntaxException e) {
            return null;
        }
    }

    private static @Nullable FeelUnaryTests tests(String text, FeelExpression.Scope scope) {
        try {
            return FeelUnaryTests.parse(text, scope);
        } catch (ExpressionSyntaxException e) {
            return null;
        }
    }
}
