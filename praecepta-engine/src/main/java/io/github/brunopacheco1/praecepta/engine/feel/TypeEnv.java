/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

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
    /** Whether the warnings are also to say which comparisons are of values FEEL does not compare. */
    private final boolean comparisons;

    private TypeEnv(Map<String, FeelType> frame, @Nullable TypeEnv parent, Function<String, @Nullable FeelType> names,
            @Nullable Consumer<String> warnings, boolean comparisons) {
        this.frame = frame;
        this.parent = parent;
        this.names = names;
        this.warnings = warnings;
        this.comparisons = comparisons;
    }

    /**
     * @param names    the type of each name the expression is given; null for a name of unknown type
     * @param warnings receives why a part of the expression is always null; null to ignore it
     */
    static TypeEnv root(Function<String, @Nullable FeelType> names, @Nullable Consumer<String> warnings) {
        return new TypeEnv(Map.of(), null, names, warnings, false);
    }

    /** A scope whose warnings also say which comparisons are of values FEEL does not compare ({@link #compares}). */
    static TypeEnv comparing(Function<String, @Nullable FeelType> names, Consumer<String> warnings) {
        return new TypeEnv(Map.of(), null, names, warnings, true);
    }

    TypeEnv with(Map<String, FeelType> bound) {
        return new TypeEnv(bound, this, names, warnings, comparisons);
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

    /** Records why a part of the expression is always null, and gives {@link FeelType#NULL}. */
    FeelType alwaysNull(String reason) {
        if (warnings != null) {
            warnings.accept(reason);
        }
        return FeelType.NULL;
    }

    /** Records, where comparisons are asked for, that an expression compares values of two types that FEEL does not compare. */
    void compares(FeelType a, FeelType b) {
        if (comparisons && warnings != null && !CellTypes.comparable(a, b)) {
            warnings.accept("it compares a %s with a %s".formatted(a.feelName(), b.feelName()));
        }
    }

    /** As {@link #compares}, for the tests of {@code in}, which no value of the type satisfies. */
    void tests(FeelType value, List<Node.Test> tests) {
        if (comparisons && warnings != null) {
            tests.stream().map(test -> new CellTypes(value, this::lookup).mismatch(List.of(test), false)).filter(Objects::nonNull)
                    .forEach(warnings);
        }
    }

    /** The type of a value that is one of two types: the type if they are one, the other if one is {@code Null}, else {@code Any}. */
    static FeelType join(FeelType a, FeelType b) {
        if (a.equals(b) || b instanceof FeelType.Null) {
            return a;
        }
        return a instanceof FeelType.Null ? b : FeelType.ANY;
    }
}
