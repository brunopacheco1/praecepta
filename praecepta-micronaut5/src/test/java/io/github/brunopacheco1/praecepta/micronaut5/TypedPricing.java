/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.micronaut5;

import java.util.List;
import java.util.Map;

import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import jakarta.inject.Named;
import jakarta.inject.Singleton;

/**
 * An application bean that injects a typed engine the application declares, as docs/INTEGRATIONS.md shows for a
 * build plugin's {@code Discount.engine()}, by its type, beside a map engine (#191).
 */
@Singleton
@Requires(property = "praecepta-test.typed")
record TypedPricing(PraeceptaEngine<String, String> zone, @Named("Discount") PraeceptaEngine<Map<String, String>, Map<String, String>> discount) {

    static final PraeceptaEngine<String, String> ZONE = PraeceptaEngine.<String, String>builder()
            .hitPolicy(HitPolicy.FIRST)
            .input("country", country -> country)
            .output(output -> output.values().get("zone"))
            .rules(List.of(new Praeceptum(1, new PraeceptaInput(Map.of("country", "PT")), new PraeceptaOutput(Map.of("zone", "EU")))))
            .build();

    /** The typed engine, declared in a factory. */
    @Factory
    @Requires(property = "praecepta-test.typed")
    static class Engines {

        @Singleton
        PraeceptaEngine<String, String> zone() {
            return ZONE;
        }
    }
}
