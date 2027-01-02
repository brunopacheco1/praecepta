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

/**
 * Compares types that share their parts, as those of decisions do: {@code {x: D1, y: D1}} has the type of {@code D1} twice. Comparing them
 * as trees takes twice the time for each such type within another, so a pair of parts that was compared is not compared again.
 */
final class SharedTypes {

    /** The pairs found equal, or being compared, by identity; one that differs ends the comparison. */
    private final Map<FeelType, Set<FeelType>> compared = new IdentityHashMap<>();

    private SharedTypes() {
    }

    static boolean equal(FeelType a, FeelType b) {
        return new SharedTypes().same(a, b);
    }

    private boolean same(FeelType a, FeelType b) {
        if (a == b) {
            return true;
        }
        if (a.getClass() != b.getClass()) {
            return false;
        }
        return switch (a) {
            case FeelType.ListOf(var element) -> isCompared(a, b) || same(element, ((FeelType.ListOf) b).element());
            case FeelType.RangeOf(var element) -> isCompared(a, b) || same(element, ((FeelType.RangeOf) b).element());
            case FeelType.Context(var components) -> isCompared(a, b) || same(components, ((FeelType.Context) b).components());
            case FeelType.FunctionOf function -> isCompared(a, b) || same(function, (FeelType.FunctionOf) b);
            default -> a.equals(b);
        };
    }

    private boolean isCompared(FeelType a, FeelType b) {
        return !compared.computeIfAbsent(a, type -> Collections.newSetFromMap(new IdentityHashMap<>())).add(b);
    }

    private boolean same(Map<String, FeelType> a, Map<String, FeelType> b) {
        if (!a.keySet().equals(b.keySet())) {
            return false;
        }
        for (var component : a.entrySet()) {
            if (!same(component.getValue(), b.get(component.getKey()))) {
                return false;
            }
        }
        return true;
    }

    private boolean same(FeelType.FunctionOf a, FeelType.FunctionOf b) {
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
