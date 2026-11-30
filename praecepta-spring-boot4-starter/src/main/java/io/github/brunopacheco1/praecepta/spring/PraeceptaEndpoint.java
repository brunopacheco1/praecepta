/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.spring;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.boot.actuate.endpoint.annotation.Selector;

import io.github.brunopacheco1.praecepta.engine.TypedDecision;
import io.github.brunopacheco1.praecepta.integration.Decision;
import io.github.brunopacheco1.praecepta.integration.Decisions;
import io.github.brunopacheco1.praecepta.integration.TypedDescriptions;

/**
 * The Actuator endpoint {@code praecepta}: the loaded decisions with their columns and validation reports
 * ({@code /actuator/praecepta}), or one of them ({@code /actuator/praecepta/{name}}, 404 for an unknown name).
 * It only reads; nothing is evaluated through it. Exposed under Actuator's usual rules, such as
 * {@code management.endpoints.web.exposure.include=praecepta}.
 */
@Endpoint(id = "praecepta")
public class PraeceptaEndpoint {

    private final Decisions decisions;
    private final List<TypedDecision<?, ?>> typed;

    public PraeceptaEndpoint(Decisions decisions) {
        this(decisions, List.of());
    }

    /** @param typed the typed decisions the build plugins compiled (#191) */
    public PraeceptaEndpoint(Decisions decisions, List<TypedDecision<?, ?>> typed) {
        this.decisions = Objects.requireNonNull(decisions, "decisions");
        this.typed = List.copyOf(typed);
    }

    /**
     * Every decision, as {@link Decisions#describe()} gives it, {@code {"decisions": {"Discount": {...}}}}, and the
     * typed decisions under {@code "typed"} ({@link TypedDescriptions#withTyped}).
     */
    @ReadOperation
    public Map<String, Object> decisions() {
        return TypedDescriptions.withTyped(decisions.describe(), typed);
    }

    /**
     * The decision with this name, as {@link Decision#describe()} gives it, else the typed decision of this name, or
     * null (404) if there is none.
     */
    @ReadOperation
    public Map<String, Object> decision(@Selector String name) {
        return TypedDescriptions.find(decisions, typed, name).orElse(null);
    }
}
