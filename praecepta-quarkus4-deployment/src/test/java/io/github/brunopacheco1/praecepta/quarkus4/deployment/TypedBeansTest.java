/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.util.List;
import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.common.annotation.Identifier;

/**
 * A typed engine the application produces, as docs/INTEGRATIONS.md shows for a build plugin's
 * {@code Discount.engine()}, is injected by its type beside the map engines, none of which matches it (#191).
 */
class TypedBeansTest {

    static final PraeceptaEngine<String, String> ZONE = PraeceptaEngine.<String, String>builder()
            .hitPolicy(HitPolicy.FIRST)
            .input("country", country -> country)
            .output(output -> output.values().get("zone"))
            .rules(List.of(new Praeceptum(1, new PraeceptaInput(Map.of("country", "PT")), new PraeceptaOutput(Map.of("zone", "EU")))))
            .build();

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(root -> root
                    .addClasses(Producers.class)
                    .addAsResource("tables/discount.dmn", "rules/discount.dmn"));

    @Inject
    PraeceptaEngine<String, String> zone;

    @Inject
    @Identifier("Discount")
    PraeceptaEngine<Map<String, String>, Map<String, String>> discount;

    @Test
    void a_typed_engine_the_application_produces_is_injected_by_its_type_beside_the_map_engines() {
        Assertions.assertThat(zone).isSameAs(ZONE);
        Assertions.assertThat(zone.evaluate("PT")).contains("EU");
        Assertions.assertThat(discount.evaluate(Map.of("country", "PT", "customer.age", "30", "since", "2019-01-01"))).hasSize(2);
    }

    /** As docs/INTEGRATIONS.md shows: {@code @Singleton}, as no client proxy can wrap the final PraeceptaEngine. */
    @ApplicationScoped
    static class Producers {

        @Produces
        // not @ApplicationScoped: no client proxy can wrap the final PraeceptaEngine, so @Singleton is necessary
        @Singleton
        PraeceptaEngine<String, String> zone() {
            return ZONE;
        }
    }
}
