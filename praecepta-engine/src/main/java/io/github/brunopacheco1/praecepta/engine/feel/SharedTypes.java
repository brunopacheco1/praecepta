/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * Compares types that share their parts, as those of decisions do: {@code {x: D1, y: D1}} has the type of {@code D1} twice. Comparing them
 * as trees takes twice the time for each such type within another, so a pair of parts that was compared is not compared again.
 */
final class SharedTypes {

    /** The pairs of parts found equal, or being compared, by identity; one that differs ends the comparison. Null until there is one. */
    private @Nullable Map<FeelType, Set<FeelType>> compared;

    private SharedTypes() {
    }

    static boolean areEqual(FeelType a, FeelType b) {
        return a == b || a.getClass() == b.getClass() && new SharedTypes().sameParts(a, b);
    }

    private boolean same(FeelType a, FeelType b) {
        return a == b || a.getClass() == b.getClass() && (hasParts(a) ? isCompared(a, b) || sameParts(a, b) : a.equals(b));
    }

    private static boolean hasParts(FeelType type) {
        return type instanceof FeelType.ListOf || type instanceof FeelType.Context || type instanceof FeelType.RangeOf
                || type instanceof FeelType.FunctionOf;
    }

    private boolean isCompared(FeelType a, FeelType b) {
        if (compared == null) {
            compared = new IdentityHashMap<>();
        }
        return !compared.computeIfAbsent(a, type -> Collections.newSetFromMap(new IdentityHashMap<>())).add(b);
    }

    /** Whether two types of one class have equal parts. */
    private boolean sameParts(FeelType a, FeelType b) {
        return switch (a) {
            case FeelType.ListOf(var element) -> same(element, ((FeelType.ListOf) b).element());
            case FeelType.RangeOf(var element) -> same(element, ((FeelType.RangeOf) b).element());
            case FeelType.Context(var components) -> sameComponents(components, ((FeelType.Context) b).components());
            case FeelType.FunctionOf function -> sameFunctions(function, (FeelType.FunctionOf) b);
            default -> true;
        };
    }

    private boolean sameComponents(Map<String, FeelType> a, Map<String, FeelType> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (var component : a.entrySet()) {
            var other = b.get(component.getKey());
            if (other == null || !same(component.getValue(), other)) {
                return false;
            }
        }
        return true;
    }

    private boolean sameFunctions(FeelType.FunctionOf a, FeelType.FunctionOf b) {
        if (a.parameters().size() != b.parameters().size()) {
            return false;
        }
        for (int i = 0; i < a.parameters().size(); i++) {
            if (!same(a.parameters().get(i), b.parameters().get(i))) {
                return false;
            }
        }
        return same(a.result(), b.result());
    }
}
