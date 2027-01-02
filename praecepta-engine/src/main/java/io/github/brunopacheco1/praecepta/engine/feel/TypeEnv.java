/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;

/**
 * The scope an expression is typed in, as {@link Env} is the one it is evaluated in: the types of the names its
 * constructs bind, innermost first, then those of the names it is given. It carries where the reasons an expression is
 * always null go.
 */
final class TypeEnv {

    private final Map<String, FeelType> frame;
    private final @Nullable TypeEnv parent;
    private final Function<String, @Nullable FeelType> names;
    private final @Nullable Consumer<String> warnings;
    private final Checks checks;
    /** The types, by their identity, of values that are an element of a list where {@link #mayBeElement} says so, else the list. */
    private final Set<FeelType> elements;

    /** What the warnings say beside which parts of the expression are always null, each also what those before it do. */
    enum Checks {
        NULLS,
        /** Which comparisons are of values FEEL does not compare. */
        COMPARISONS,
        /**
         * Which conditions and arguments are of types that no condition and no such parameter has, and how
         * {@link FeelExpression#UNTYPED_TEXT} misreads.
         */
        USES
    }

    private TypeEnv(Map<String, FeelType> frame, @Nullable TypeEnv parent, Function<String, @Nullable FeelType> names,
            @Nullable Consumer<String> warnings, Checks checks, Set<FeelType> elements) {
        this.frame = frame;
        this.parent = parent;
        this.names = names;
        this.warnings = warnings;
        this.checks = checks;
        this.elements = elements;
    }

    /**
     * @param names    the type of each name the expression is given; null for a name of unknown type
     * @param warnings receives why a part of the expression is always null; null to ignore it
     */
    static TypeEnv root(Function<String, @Nullable FeelType> names, @Nullable Consumer<String> warnings) {
        return new TypeEnv(Map.of(), null, names, warnings, Checks.NULLS, elements());
    }

    /** A scope whose warnings also say what {@code checks} has. */
    static TypeEnv checking(Checks checks, Function<String, @Nullable FeelType> names, Consumer<String> warnings) {
        return new TypeEnv(Map.of(), null, names, warnings, checks, elements());
    }

    private static Set<FeelType> elements() {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }

    TypeEnv with(Map<String, FeelType> bound) {
        return new TypeEnv(bound, this, names, warnings, checks, elements);
    }

    /** A name's type: its innermost binding's, else the type it is given, else {@link FeelType#ANY}. */
    FeelType lookup(String name) {
        for (var env = this; env != null; env = env.parent) {
            if (env.frame.containsKey(name)) {
                return env.frame.get(name);
            }
        }
        var type = names.apply(name);
        return type == null ? FeelType.ANY : type;
    }

    /**
     * Notes that a value of a list's type is one element of it where a name of no known type is a number: {@code xs[i]}. Not
     * where comparisons alone are checked, by which {@code AloneReading} finds the tables that need their model: with more of
     * them, files that work would take other inputs.
     *
     * @return the type
     */
    FeelType mayBeElement(FeelType list) {
        if (checks != Checks.COMPARISONS) {
            elements.add(list);
        }
        return list;
    }

    /** The type of an operand: that of its expression, or any type where that {@linkplain #mayBeElement may be one element}. */
    FeelType operand(FeelType type) {
        return elements.contains(type) ? FeelType.ANY : type;
    }

    /** Records why a part of the expression is always null, and gives {@link FeelType#NULL}. */
    FeelType alwaysNull(String reason) {
        if (warnings != null) {
            warnings.accept(reason);
        }
        return FeelType.NULL;
    }

    /** Records, where comparisons are asked for, that an expression compares values of two types that FEEL does not compare. */
    void compares(FeelType left, FeelType right) {
        var a = operand(left);
        var b = operand(right);
        warn(Checks.COMPARISONS, !CellTypes.comparable(a, b), () -> "it compares a %s with a %s".formatted(CellTypes.nameOf(a), CellTypes.nameOf(b)));
    }

    /**
     * As {@link #compares}, for a comparison by order, which FEEL has for simple types but booleans only, and in which two
     * values given as text are in the order of their characters.
     */
    void orders(FeelType a, FeelType b) {
        compares(a, b);
        warn(Checks.USES, CellTypes.comparable(a, b) && CellTypes.isKnown(operand(a)) && !CellTypes.isOrdered(a),
                () -> "it compares values by an order that a %s has not".formatted(CellTypes.nameOf(a)));
        ordersText(a, b);
    }

    private void ordersText(FeelType a, FeelType b) {
        warn(Checks.USES, a == FeelExpression.UNTYPED_TEXT && b == FeelExpression.UNTYPED_TEXT,
                () -> "it compares two values as text, where \"40\" is before \"5\"");
    }

    /** Records, where uses are asked for, that {@code +} joins two values given as text, which may be numbers. */
    void adds(FeelType a, FeelType b) {
        warn(Checks.USES, a == FeelExpression.UNTYPED_TEXT && b == FeelExpression.UNTYPED_TEXT,
                () -> "+ joins two values as text, where \"40\" + \"5\" is \"405\"");
    }

    /** Records, where uses are asked for, that what reads a list is given text, one string whatever list it writes. */
    void lists(String what, FeelType given) {
        warn(Checks.USES, given == FeelExpression.UNTYPED_TEXT, () -> what + " takes a list, not a string");
    }

    /** Records, where uses are asked for, that what a filter selects by is of a type that no index and no condition has. */
    void selects(FeelType given) {
        warn(Checks.USES, given instanceof FeelType.Simple(var type) && type != ColumnType.NUMBER && type != ColumnType.BOOLEAN,
                () -> "a filter takes an index, which is a number, or a condition, which is a boolean, not a " + given.feelName());
    }

    /** As {@link #orders}, where uses are asked for, for the values that a function puts in order: each with those of other types before it. */
    void ranks(List<FeelType> values) {
        if (checks != Checks.USES) {
            return;
        }
        var types = new ArrayList<FeelType>();
        for (var value : values) {
            var type = operand(value);
            types.forEach(other -> orders(other, type));
            if (types.stream().noneMatch(other -> same(other, type))) {
                types.add(type);
            }
        }
    }

    /** Whether two types are ordered with others alike. */
    private static boolean same(FeelType a, FeelType b) {
        return a instanceof FeelType.Simple ? a.equals(b) && (a == FeelExpression.UNTYPED_TEXT) == (b == FeelExpression.UNTYPED_TEXT)
                : a.getClass() == b.getClass();
    }

    /** Records, where uses are asked for, that an end of an iteration's range is of a type that has no such range. */
    void counts(FeelType given) {
        warn(Checks.USES, given instanceof FeelType.Simple(var type) && type != ColumnType.NUMBER && type != ColumnType.DATE,
                () -> "an iteration's range is of numbers or dates, not of a " + given.feelName());
    }

    /** Records, where uses are asked for, that a condition is of a type that no boolean has. */
    void condition(FeelType given) {
        takes("a condition", FeelType.of(ColumnType.BOOLEAN), given, "");
    }

    /**
     * Records, where uses are asked for, that a value of a simple type goes where FEEL takes one of another simple type.
     *
     * @param what  what takes it ({@code a condition}, {@code floor})
     * @param taken the type it takes; null where it is not known
     * @param but   what the reason ends with, where there is a value that works
     */
    void takes(String what, @Nullable FeelType taken, FeelType given, String but) {
        warn(Checks.USES, taken instanceof FeelType.Simple && given instanceof FeelType.Simple && !given.equals(taken)
                && !(taken.equals(FeelType.of(ColumnType.DATE_TIME)) && given.equals(FeelType.of(ColumnType.DATE))),
                () -> "%s takes a %s, not a %s%s".formatted(what, Objects.requireNonNull(taken).feelName(), given.feelName(), but));
    }

    private void warn(Checks check, boolean holds, Supplier<String> reason) {
        if (holds && warnings != null && checks.compareTo(check) >= 0) {
            warnings.accept(reason.get());
        }
    }

    /**
     * As {@link #compares}, for the tests of {@code in}, which no value of the type satisfies; and types them, but where comparisons
     * alone are checked ({@link #mayBeElement}).
     */
    void tests(FeelType value, List<Node.Test> tests) {
        if (checks != Checks.COMPARISONS) {
            var tested = with(Map.of("?", value));
            for (var test : tests) {
                // a range that is not written here may be (= limit), which is right on text
                boolean orders = test.expression() instanceof Node.RangeLiteral
                        || test.expression() instanceof Node.UnaryRange(var operator, var endpoint) && operator != FeelRange.Comparison.EQUAL
                                && operator != FeelRange.Comparison.NOT_EQUAL;
                if (test.expression().type(tested) instanceof FeelType.RangeOf(var end) && orders) {
                    ordersText(value, end);
                }
            }
        }
        if (checks != Checks.NULLS && warnings != null) {
            tests.stream().map(test -> new CellTypes(value, this::lookup).mismatch(List.of(test), false)).filter(Objects::nonNull)
                    .forEach(warnings);
        }
    }

    /**
     * The type of a value that is one of two types: the type if they are one (a string, and not
     * {@link FeelExpression#UNTYPED_TEXT}, if one is a string), the other if one is {@code Null}, else {@code Any}.
     */
    static FeelType join(FeelType a, FeelType b) {
        if (a.equals(b) || b instanceof FeelType.Null) {
            return a == FeelExpression.UNTYPED_TEXT && !(b instanceof FeelType.Null) ? b : a;
        }
        return a instanceof FeelType.Null ? b : FeelType.ANY;
    }
}
