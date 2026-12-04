/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.integration;

import java.lang.reflect.Type;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.TypedDecision;

/**
 * What the framework integrations' report endpoints say of the typed decisions the build plugins compiled (#191),
 * beside the decisions of the DMN files they load ({@link Decisions#describe()}): read-only, as those are.
 */
public final class TypedDescriptions {

    private TypedDescriptions() {
    }

    /**
     * A typed decision: {@code {"name": "Discount", "input": "com.acme.DiscountInput", "output":
     * "java.util.Optional<com.acme.DiscountOutput>", "engine": "io.github...PraeceptaEngine<...>", "issues": [...]}},
     * {@code engine} null for a decision of a graph, the issues as {@link Decision#describe()} gives them.
     */
    public static Map<String, @Nullable Object> describe(TypedDecision<?, ?> decision) {
        var description = new LinkedHashMap<String, @Nullable Object>();
        description.put("name", decision.name());
        description.put("input", decision.inputType().getName());
        description.put("output", decision.outputType().getTypeName());
        description.put("engine", decision.engineType().map(Type::getTypeName).orElse(null));
        description.put("issues", decision.validationReport().issues().stream().map(Decision::describe).toList());
        return Collections.unmodifiableMap(description);
    }

    /**
     * The description of the loaded decisions, with the typed ones under {@code "typed"} by name; as it is when there
     * are none.
     */
    public static Map<String, Object> withTyped(Map<String, Object> description, Collection<? extends TypedDecision<?, ?>> typed) {
        if (typed.isEmpty()) {
            return description;
        }
        var byName = new LinkedHashMap<String, Object>();
        typed.forEach(decision -> byName.put(decision.name(), describe(decision)));
        var all = new LinkedHashMap<>(description);
        all.put("typed", Collections.unmodifiableMap(byName));
        return Collections.unmodifiableMap(all);
    }

    /** The loaded decision of this name as {@link Decision#describe()} gives it, else the typed one of this name. */
    public static Optional<Map<String, @Nullable Object>> find(Decisions decisions, Collection<? extends TypedDecision<?, ?>> typed, String name) {
        return decisions.find(name).map(Decision::describe)
                .or(() -> typed.stream().filter(decision -> decision.name().equals(name)).findFirst().map(TypedDescriptions::describe));
    }
}
