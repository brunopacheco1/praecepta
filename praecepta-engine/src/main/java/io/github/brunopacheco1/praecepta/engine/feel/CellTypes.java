/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;

/**
 * Why no value of a column satisfies a cell, where the types alone show it ({@link FeelUnaryTests#mismatch}): a test is
 * never true of a value FEEL does not compare with what the test gives (DMN 1.5, 7.3.2 and Tables 50, 53, 54 and 55).
 * It claims only what holds for every value: a part whose type is not known, or is null, may satisfy the cell. A missing
 * value is left aside, as where a test is null it may still equal one: {@code not(kind = "A")}.
 */
final class CellTypes {

    private static final FeelType BOOLEAN = FeelType.of(ColumnType.BOOLEAN);

    private final FeelType value;
    /** The types of the names the tests read. */
    private final TypeEnv names;
    /** Those, and the value tested, {@code ?}. */
    private final TypeEnv tested;

    CellTypes(FeelType value, Function<String, @Nullable FeelType> names) {
        this.value = value;
        this.names = TypeEnv.root(names, null);
        this.tested = this.names.with(Map.of("?", value));
    }

    // ---- the cell and its tests ------------------------------------------------------------------

    /** Why no value but a missing one satisfies the tests; null if one may. */
    @Nullable String mismatch(List<Node.Test> tests, boolean negated) {
        if (tests.isEmpty()) {
            return null;
        }
        if (negated) {
            return mismatchOfNot(tests);
        }
        String first = null;
        for (var test : tests) {
            var reason = mismatch(test);
            if (reason == null) {
                return null;
            }
            first = first == null ? reason : first;
        }
        return (tests.size() == 1 ? "it " : "its first test ") + first;
    }

    /** Why {@code not(...)} never holds: it does where every test is false, and one of them is null for every value; null if it may hold. */
    private @Nullable String mismatchOfNot(List<Node.Test> tests) {
        for (var test : tests) {
            var reason = test.questionMark() || !neverNull(test.expression(), names) ? null : mismatch(test);
            if (reason != null) {
                return "a test in its not(...) " + reason;
            }
        }
        return null;
    }

    /** Why a test is true of no value of the column; null if it may be true of one. */
    private @Nullable String mismatch(Node.Test test) {
        return switch (test.expression()) {
            case Node.Equality(var negated, var operand) -> equality(negated, operand);
            case Node.Constant(var constant) when constant == null -> null; // it tests for a missing value
            case Node expression when test.questionMark() -> condition(expression);
            case Node.RangeLiteral(var start, var startIncluded, var end, var endIncluded) -> interval(start, end);
            case Node expression -> value(typeOf(expression, names));
        };
    }

    /** {@code = e}, {@code != e}: null for every value if {@code e} is of another type, but {@code != null} is true of them all. */
    private @Nullable String equality(boolean negated, Node operand) {
        var type = typeOf(operand, names);
        return mayEqual(type) || negated && !neverNull(operand, names) ? null : gives(type);
    }

    /** {@code [a..b]}: true only of a value FEEL orders with both ends. */
    private @Nullable String interval(Node start, Node end) {
        var from = typeOf(start, names);
        var to = typeOf(end, names);
        if (mayEqual(from) && mayEqual(to)) {
            return null;
        }
        return gives(new FeelType.RangeOf(mayEqual(from) ? to : from));
    }

    /** A test that gives a value: one the value tested equals, a list or a range it is in, or a function true of it (7.3.2(a) to (c)). */
    private @Nullable String value(FeelType type) {
        if (mayHold(type)) {
            return null;
        }
        if (!type.equals(BOOLEAN)) {
            return gives(type);
        }
        return ("does not name '?', so it gives a boolean the input is compared with, and FEEL compares a boolean with no %s (DMN 1.5, 7.3.2); "
                + "for a condition on other inputs, use a boolean column whose input expression is the condition, with true here")
                .formatted(nameOf(value));
    }

    private String gives(FeelType type) {
        return "gives a %s, which FEEL compares with no %s (DMN 1.5, 7.3.2)".formatted(nameOf(type), nameOf(value));
    }

    /** A test that names {@code ?}, which holds where it is true (7.3.2(d)). */
    private @Nullable String condition(Node expression) {
        if (mayBeTrue(expression)) {
            return null;
        }
        var type = typeOf(expression, tested);
        return type.equals(BOOLEAN) ? "compares values of types FEEL does not compare, so it is never true (DMN 1.5, Tables 53 and 54)"
                : "names '?', so the input matches where it is true, but it gives a %s (DMN 1.5, 7.3.2)".formatted(nameOf(type));
    }

    // ---- what may hold ---------------------------------------------------------------------------

    /** Whether a test that gives a value of a type may hold for a value of the column. */
    private boolean mayHold(FeelType type) {
        var held = type;
        while (held instanceof FeelType.ListOf(var element)) {
            if (!(value instanceof FeelType.Simple) || element instanceof FeelType.Null) {
                return true; // a list equals it, or holds it
            }
            held = element;
        }
        return switch (held) {
            case FeelType.RangeOf(var endpoint) -> mayEqual(endpoint);
            case FeelType.FunctionOf(var parameters, var result) -> mayBeBoolean(result);
            case FeelType.AnyFunction function -> true; // what it gives is not known
            default -> mayEqual(held);
        };
    }

    /** Whether a value of a type may equal one of the column, or be ordered with it. */
    private boolean mayEqual(FeelType type) {
        return comparable(type, value);
    }

    /** Whether FEEL may compare two values, one of each type (Tables 53 and 54); null equals null, and so a missing value. */
    static boolean comparable(FeelType a, FeelType b) {
        if (unknown(a) || unknown(b)) {
            return true;
        }
        if (a instanceof FeelType.Simple(var x) && b instanceof FeelType.Simple(var y)) {
            return x == y || isDuration(x) && isDuration(y); // two durations of zero are equal, whatever their kinds
        }
        return a.getClass() == b.getClass() && !(a instanceof FeelType.Simple) || isContext(a) && isContext(b) || isFunction(a) && isFunction(b);
    }

    private static boolean isContext(FeelType type) {
        return type instanceof FeelType.Context || type instanceof FeelType.AnyContext;
    }

    private static boolean isFunction(FeelType type) {
        return type instanceof FeelType.FunctionOf || type instanceof FeelType.AnyFunction;
    }

    /** Whether an expression that names {@code ?} may be true for some value of the column. */
    private boolean mayBeTrue(Node node) {
        return switch (node) {
            case Node.Logical(var and, var left, var right) -> and ? mayBeTrue(left) && mayBeTrue(right) : mayBeTrue(left) || mayBeTrue(right);
            case Node.Comparison(var operator, var left, var right) when !comparable(typeOf(left, tested), typeOf(right, tested)) ->
                switch (operator) {
                    case "=" -> !neverNull(left, tested) && !neverNull(right, tested); // true of two nulls
                    case "!=" -> !neverNull(left, tested) || !neverNull(right, tested); // true of a null and a value
                    default -> false;
                };
            default -> mayBeBoolean(typeOf(node, tested));
        };
    }

    private static boolean mayBeBoolean(FeelType type) {
        return unknown(type) || type.equals(BOOLEAN);
    }

    static boolean isKnown(FeelType type) {
        return !unknown(type);
    }

    /** Whether FEEL orders the values of a type (Table 54). */
    static boolean isOrdered(FeelType type) {
        return type instanceof FeelType.Simple(var simple) && simple.supportsComparisons();
    }

    /**
     * A type's name, but that of a context or a function with more than simple parts by its kind alone: types share their parts, and the name
     * of {@code {x: a, y: a}} has {@code a}'s twice, so that of a few dozen such types within one another fits nowhere. So is that of a list or
     * a range within a few others.
     */
    static String nameOf(FeelType type) {
        return nameOf(type, 3);
    }

    private static String nameOf(FeelType type, int levels) {
        return switch (type) {
            case FeelType.ListOf(var element) -> levels == 0 ? "list" : "list<" + nameOf(element, levels - 1) + ">";
            case FeelType.RangeOf(var element) -> levels == 0 ? "range" : "range<" + nameOf(element, levels - 1) + ">";
            case FeelType.Context(var components) when !areSimple(components.values()) -> "context";
            case FeelType.FunctionOf(var parameters, var result) when !areSimple(parameters) || !areSimple(List.of(result)) -> "function";
            default -> type.feelName();
        };
    }

    private static boolean areSimple(Collection<FeelType> types) {
        return types.stream().allMatch(type -> type instanceof FeelType.Simple || unknown(type));
    }

    /** Whether the values of a type are not known: of any type, or null whatever the inputs, which other issues report. */
    private static boolean unknown(FeelType type) {
        return type instanceof FeelType.Any || type instanceof FeelType.Null;
    }

    private static boolean isDuration(ColumnType type) {
        return type == ColumnType.DAY_TIME_DURATION || type == ColumnType.YEAR_MONTH_DURATION;
    }

    // ---- types and nulls of expressions ----------------------------------------------------------

    /**
     * An expression's type; any type if it holds a filter and need not give a boolean: {@code xs[i]} is an element where
     * {@code i} is a number and a list where it is not, missing included, which only its value tells.
     */
    private static FeelType typeOf(Node node, TypeEnv env) {
        return givesBoolean(node) || !filters(node) ? node.type(env) : FeelType.ANY;
    }

    /** Whether an expression gives a boolean or null whatever its parts give. */
    private static boolean givesBoolean(Node node) {
        return switch (node) {
            case Node.Comparison n -> true;
            case Node.Logical n -> true;
            case Node.Between n -> true;
            case Node.In n -> true;
            case Node.InstanceOf n -> true;
            case Node.Quantified n -> true;
            default -> false;
        };
    }

    private static boolean filters(Node node) {
        return node instanceof Node.Filter || node.children().stream().anyMatch(CellTypes::filters);
    }

    /** Whether an expression has a value whatever the values of the names it reads, missing ones included; {@code ?} has one. */
    private static boolean neverNull(Node node, TypeEnv env) {
        return switch (node) {
            case Node.Constant(var constant) -> constant != null;
            case Node.Name(var name) -> name.equals("?");
            case Node.Logical(var and, var left, var right) -> givesBoolean(left) && givesBoolean(right)
                    && neverNull(left, env) && neverNull(right, env);
            // = is null only for values of two types, or temporal values FEEL does not compare; false for null and a value
            case Node.Comparison(var operator, var left, var right) when operator.equals("=") || operator.equals("!=") ->
                typeOf(left, env) instanceof FeelType.Simple(var type) && type != ColumnType.TIME && type != ColumnType.DATE_TIME
                        && typeOf(left, env).equals(typeOf(right, env));
            default -> false;
        };
    }
}
