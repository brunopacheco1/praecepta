/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.TypedDecision;
import io.github.brunopacheco1.praecepta.engine.TypedDecisions;
import io.github.brunopacheco1.praecepta.engine.ValidationReport;
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum;

/**
 * Typed decisions as a build plugin generates them (#191), listed in this module's test
 * {@code META-INF/services}: a decision table, Zone, with its engine, and a decision of a graph, Limit.
 */
public final class ZoneDecisions implements TypedDecisions {

    /** The input record of both decisions. */
    public record Order(String country) {
    }

    /** The output record of the Zone table. */
    public record Zone(String name) {
    }

    static final PraeceptaEngine<Order, Zone> ENGINE = PraeceptaEngine.<Order, Zone>builder()
            .hitPolicy(HitPolicy.FIRST)
            .input("country", Order::country)
            .output(output -> new Zone(output.values().get("zone")))
            .rules(List.of(new Praeceptum(1, new PraeceptaInput(Map.of("country", "PT")), new PraeceptaOutput(Map.of("zone", "EU")))))
            .build();

    static final TypedDecision<Order, Optional<Zone>> ZONE = new TypedDecision<>("Zone", Order.class) {
        @Override
        public Type outputType() {
            return parameterized(Optional.class, Zone.class);
        }

        @Override
        public Optional<Zone> evaluate(Order input) {
            return ENGINE.evaluate(input).stream().findFirst();
        }

        @Override
        public ValidationReport validationReport() {
            return ENGINE.validationReport();
        }

        @Override
        public Optional<PraeceptaEngine<Order, ?>> engine() {
            return Optional.of(ENGINE);
        }

        @Override
        public Optional<Type> engineType() {
            return Optional.of(parameterized(PraeceptaEngine.class, Order.class, Zone.class));
        }
    };

    static final TypedDecision<Order, BigDecimal> LIMIT = new TypedDecision<>("Limit", Order.class) {
        @Override
        public Type outputType() {
            return BigDecimal.class;
        }

        @Override
        public BigDecimal evaluate(Order input) {
            return "PT".equals(input.country()) ? new BigDecimal(200) : BigDecimal.ZERO;
        }

        @Override
        public ValidationReport validationReport() {
            return new ValidationReport(List.of());
        }
    };

    @Override
    public List<TypedDecision<?, ?>> decisions() {
        return List.of(ZONE, LIMIT);
    }
}
