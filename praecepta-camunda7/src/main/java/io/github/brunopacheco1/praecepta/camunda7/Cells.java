/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.feel.ExpressionSyntaxException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;
import io.github.brunopacheco1.praecepta.engine.feel.FeelUnaryTests;

/**
 * Writes input entries as DMN has them. In Camunda 7 a test is satisfied when it is true, or when its value is the input's;
 * in DMN one that does not name {@code ?} is satisfied only when its value is the input's (DMN 1.5, 7.3.2).
 *
 * @param names     the names of what the decision requires
 * @param scope     those names, in scope
 * @param withInput those names, and the ones that Camunda 7 gives the values of the decision's inputs, in scope
 * @param types     their types, null for one that is not known
 */
record Cells(List<String> names, FeelExpression.Scope scope, FeelExpression.Scope withInput, Function<String, @Nullable FeelType> types) {

    Cells(List<String> names, List<String> inputs, Function<String, @Nullable FeelType> types) {
        this(names, FeelExpression.namesScope(names), FeelExpression.namesScope(Stream.concat(names.stream(), inputs.stream()).toList()), types);
    }

    /** A string that Camunda 7 takes for a date and time. */
    static final String DATE_AND_TIME = "\"\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\"";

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

    /** The types of the literals an entry compares the input with. */
    List<ColumnType> literalTypes(String cell) {
        var types = new ArrayList<ColumnType>();
        var tests = isAny(cell) ? null : FeelText.unaryTests(cell);
        if (tests != null) {
            for (var test : tests.tests()) {
                var parsed = tests(test, scope);
                if (parsed != null && parsed.isSimple()) {
                    parsed.literals().stream().map(Types::of).filter(Objects::nonNull).forEach(types::add);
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
     * Whether one of several tests, or of those within {@code not(...)}, is {@code true}, which Camunda 7 takes for a condition
     * that holds whatever the input. It compares the input with one that is the whole entry, or the last test of it.
     */
    private static boolean holdsTrue(FeelText.Tests tests) {
        return tests.tests().subList(0, tests.tests().size() - (tests.negated() ? 0 : 1)).contains("true");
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
     * @param value the name, or a path
     */
    @Nullable String asCondition(String cell, String value) {
        var tests = FeelText.unaryTests(cell);
        if (tests == null || tests.tests().stream().anyMatch(test -> kind(test) == Kind.UNREADABLE)) {
            return null;
        }
        if (holdsTrue(tests)) {
            return String.valueOf(!tests.negated());
        }
        // a list is satisfied by what it holds, which is all that DMN's test tells, and by itself
        Function<String, Kind> kind = test -> type(test) instanceof FeelType.ListOf && kind(test) == Kind.VALUE ? Kind.CONDITION : kind(test);
        var condition = tests.tests().stream().map(test -> satisfied(FeelText.withWord(test, "?", value), kind.apply(test), value, tests.negated()))
                .collect(Collectors.joining(" or "));
        return tests.negated() ? "(not(" + condition + "))" : condition;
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

    /** An expression in which a name is that of a value. */
    static String bound(String name, String value, String expression) {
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
        var tests = tests(test, withInput);
        return tests != null && tests.names().stream().anyMatch(read -> read.equals(name) || read.startsWith(name + "."));
    }

    /** The type of an expression's value, as far as the file tells. */
    FeelType type(String text) {
        var expression = expression(text, scope);
        return expression == null ? FeelType.ANY : expression.type(types);
    }

    /** Whether a text gives or tests a date without a time, whatever the values it reads are. */
    boolean isDate(String text) {
        return literalTypes(text).contains(ColumnType.DATE) || typeOfItself(text).equals(FeelType.of(ColumnType.DATE));
    }

    /** Whether an expression gives a value that Camunda 7 may take for a date and time, as it does one's text. */
    boolean mayGiveDateTime(String text) {
        var type = typeOfItself(text);
        return type instanceof FeelType.Any || type instanceof FeelType.Null || type.equals(FeelType.of(ColumnType.DATE_TIME))
                || type.equals(FeelType.of(ColumnType.STRING)) && (literalTypes(text).isEmpty() || text.matches(DATE_AND_TIME));
    }

    /** The type of an expression's value, whatever those it reads are. */
    private FeelType typeOfItself(String text) {
        var expression = expression(text, scope);
        return expression == null ? FeelType.ANY : expression.type(name -> null);
    }

    /** The names an expression or an entry reads; of a path, its first part. */
    Stream<String> namesRead(String text) {
        var tests = tests(text, scope);
        if (tests == null) {
            return Stream.of();
        }
        return tests.names().stream().map(name -> {
            var required = DecisionModel.elementOf(name, names::contains);
            return required == null ? FeelText.firstPart(name) : required;
        });
    }

    /** Whether an expression gives a value of a type, or null. */
    boolean gives(String text, ColumnType type) {
        var given = type(text);
        return given.equals(FeelType.of(type)) || given instanceof FeelType.Null;
    }

    /**
     * An expression that gives another's value as Camunda 7 converts it to a type: from its text, as that type's values are
     * written. The expression itself where it is sure to give a value of the type, or one that Camunda 7 does not convert, or
     * is no FEEL.
     */
    String converted(String text, ColumnType type) {
        var given = type(text);
        if (expression(text, scope) == null || gives(text, type) || type != ColumnType.STRING && (!literalTypes(text).isEmpty()
                || !(given instanceof FeelType.Any) && !given.equals(FeelType.of(ColumnType.STRING)))) {
            return text;
        }
        var written = "string(" + FeelText.embedded(text) + ")";
        return switch (type) {
            case STRING -> written;
            case NUMBER -> "number(" + written + ")";
            case BOOLEAN -> "{text: lower case(" + written + "), value: if text = \"true\" then true else if text = \"false\" then false else null}"
                    + ".value";
            case DATE_TIME -> "date and time(" + written + ")";
            default -> text;
        };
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
