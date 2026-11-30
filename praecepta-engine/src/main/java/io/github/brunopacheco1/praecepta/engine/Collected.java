/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** The typed decisions of some providers, by name, each name once. */
final class Collected {

    private Collected() {
    }

    /** @throws IllegalStateException if two have the same name */
    static List<TypedDecision<?, ?>> of(Iterable<? extends TypedDecisions> providers) {
        var found = new LinkedHashMap<String, TypedDecision<?, ?>>();
        var duplicates = new ArrayList<String>();
        for (var provider : providers) {
            for (var decision : provider.decisions()) {
                var earlier = found.putIfAbsent(decision.name(), decision);
                if (earlier != null) {
                    duplicates.add("'%s' (%s and %s)".formatted(decision.name(), earlier.inputType().getName(), decision.inputType().getName()));
                }
            }
        }
        if (!duplicates.isEmpty()) {
            throw new IllegalStateException("Two typed decisions have the same name: " + String.join(", ", duplicates)
                    + "; a framework application can have only one typed decision of a name: rename one of them in its model");
        }
        return List.copyOf(found.values());
    }
}
