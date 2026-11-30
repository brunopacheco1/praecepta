/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.math.BigDecimal;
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
    @Any
    Instance<PraeceptaEngine<Map<String, String>, Map<String, String>>> mapEngines;

    @Test
    void the_typed_decisions_are_beans_of_their_types_qualified_by_their_names() {
        Assertions.assertThat(zone.name()).isEqualTo("Zone");
        Assertions.assertThat(zone.evaluate(new ZoneDecisions.Order("PT"))).contains(new ZoneDecisions.Zone("EU"));
        Assertions.assertThat(zoneEngine.evaluate(new ZoneDecisions.Order("PT"))).containsExactly(new ZoneDecisions.Zone("EU"));
        Assertions.assertThat(limit.evaluate(new ZoneDecisions.Order("PT"))).isEqualTo(new BigDecimal(200));
        Assertions.assertThat(namedLimit).isSameAs(limit);
        // the map engines are as they were
        Assertions.assertThat(mapEngines.stream().toList()).hasSize(1);
    }
}
