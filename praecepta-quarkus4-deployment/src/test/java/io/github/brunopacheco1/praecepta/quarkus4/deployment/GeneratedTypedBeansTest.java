/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Named;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.TypedDecision;
import io.github.brunopacheco1.praecepta.engine.TypedDecisions;
import io.github.brunopacheco1.praecepta.integration.Decisions;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.common.annotation.Identifier;

/**
 * The typed decisions the build plugins compiled (here {@link ZoneDecisions}, listed in the application's
 * {@code META-INF/services} as the plugins list theirs) are beans of their full generic types, as is a decision
 * table's engine, qualified by their decisions' names as the map engines are, beside which they live (#191).
 */
class GeneratedTypedBeansTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(root -> root
                    .addClasses(ZoneDecisions.class)
                    .addAsServiceProvider(TypedDecisions.class, ZoneDecisions.class)
                    .addAsResource("tables/discount.dmn", "rules/discount.dmn"));

    @Inject
    TypedDecision<ZoneDecisions.Order, Optional<ZoneDecisions.Zone>> zone;

    @Inject
    @Identifier("Zone")
    PraeceptaEngine<ZoneDecisions.Order, ZoneDecisions.Zone> zoneEngine;

    @Inject
    TypedDecision<ZoneDecisions.Order, BigDecimal> limit;

    @Inject
    @Named("Limit")
    TypedDecision<ZoneDecisions.Order, BigDecimal> namedLimit;

    @Inject
    TypedDecision<ZoneDecisions.DiscountInput, List<ZoneDecisions.DiscountOutput>> discount;

    @Inject
    @Named("Discount")
    PraeceptaEngine<ZoneDecisions.DiscountInput, ZoneDecisions.DiscountOutput> discountEngine;

    @Inject
    @Named("Discount")
    PraeceptaEngine<Map<String, String>, Map<String, String>> discountMapEngine;

    @Inject
    Decisions decisions;

    @Inject
    @Any
    Instance<PraeceptaEngine<Map<String, String>, Map<String, String>>> mapEngines;

    @Inject
    @Any
    Instance<TypedDecision<?, ?>> typedDecisions;

    @Test
    void the_typed_decisions_are_beans_of_their_types_qualified_by_their_names() {
        Assertions.assertThat(zone.name()).isEqualTo("Zone");
        Assertions.assertThat(zone.evaluate(new ZoneDecisions.Order("PT"))).contains(new ZoneDecisions.Zone("EU"));
        Assertions.assertThat(zoneEngine.evaluate(new ZoneDecisions.Order("PT"))).containsExactly(new ZoneDecisions.Zone("EU"));
        Assertions.assertThat(limit.evaluate(new ZoneDecisions.Order("PT"))).isEqualTo(new BigDecimal(200));
        Assertions.assertThat(namedLimit).isSameAs(limit);
        Assertions.assertThat(discount.evaluate(new ZoneDecisions.DiscountInput("PT"))).containsExactly(new ZoneDecisions.DiscountOutput("gold"));
        Assertions.assertThat(typedDecisions.stream().map(TypedDecision::name).toList()).containsExactlyInAnyOrder("Zone", "Discount", "Limit");
        // the map engines are as they were
        Assertions.assertThat(mapEngines.stream().toList()).hasSize(1);
    }

    /**
     * A typed decision and a map engine may share a name, as docs/INTEGRATIONS.md says (#219, #191): {@code @Named("Discount")}
     * resolves by type to the map engine of {@code discount.dmn}, the {@code Decisions} bean's, or to the typed Discount's
     * own engine, and each evaluates.
     */
    @Test
    void a_typed_decision_and_a_map_engine_of_one_name_are_separate_beans() {
        Assertions.assertThat(discountMapEngine).isSameAs(decisions.engine("Discount"));
        Assertions.assertThat(discountEngine).isSameAs(ZoneDecisions.DISCOUNT_ENGINE);
        Assertions.assertThat(discountMapEngine.evaluate(Map.of("country", "PT", "customer.age", "30", "since", "2019-01-01")))
                .containsExactly(Map.of("discount", "0.15", "tier", "gold"), Map.of("discount", "0.05", "tier", "silver"));
        Assertions.assertThat(discountEngine.evaluate(new ZoneDecisions.DiscountInput("PT")))
                .containsExactly(new ZoneDecisions.DiscountOutput("gold"));
    }
}
