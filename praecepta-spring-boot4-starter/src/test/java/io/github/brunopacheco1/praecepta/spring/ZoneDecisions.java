/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.spring;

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
 * {@code META-INF/services}: a decision table, Zone, with its engine, a decision of a graph, Limit, and a decision table,
 * Discount, with its engine, which shares its name with a map engine of this module's tables (#219).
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

    static final TypedDecision<Order, Optional<Zone>> ZONE = table("Zone", Order.class, Zone.class, ENGINE);

    /** The input record of the typed Discount table, which shares its name with the map engine of the Discount table (#219). */
    public record DiscountInput(String country) {
    }

    /** The output record of the typed Discount table. */
    public record DiscountOutput(String discount) {
    }

    static final PraeceptaEngine<DiscountInput, DiscountOutput> DISCOUNT_ENGINE = PraeceptaEngine.<DiscountInput, DiscountOutput>builder()
            .hitPolicy(HitPolicy.FIRST)
            .input("country", DiscountInput::country)
            .output(output -> new DiscountOutput(output.values().get("discount")))
            .rules(List.of(new Praeceptum(1, new PraeceptaInput(Map.of("country", "PT")), new PraeceptaOutput(Map.of("discount", "0.10")))))
            .build();

    static final TypedDecision<DiscountInput, Optional<DiscountOutput>> DISCOUNT = table("Discount", DiscountInput.class, DiscountOutput.class,
            DISCOUNT_ENGINE);

    /** A decision table's typed decision, as a build plugin generates it: its first result, evaluated by its engine. */
    private static <I, O> TypedDecision<I, Optional<O>> table(String name, Class<I> input, Class<O> output, PraeceptaEngine<I, O> engine) {
        return new TypedDecision<>(name, input) {
            @Override
            public Type outputType() {
                return parameterized(Optional.class, output);
            }

            @Override
            public Optional<O> evaluate(I value) {
                return engine.evaluate(value).stream().findFirst();
            }

            @Override
            public ValidationReport validationReport() {
                return engine.validationReport();
            }

            @Override
            public Optional<PraeceptaEngine<I, ?>> engine() {
                return Optional.of(engine);
            }

            @Override
            public Optional<Type> engineType() {
                return Optional.of(parameterized(PraeceptaEngine.class, input, output));
            }
        };
    }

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
        return List.of(ZONE, LIMIT, DISCOUNT);
    }
}
