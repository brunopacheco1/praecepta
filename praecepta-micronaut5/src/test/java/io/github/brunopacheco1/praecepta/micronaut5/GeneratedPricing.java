/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.micronaut5;

import java.math.BigDecimal;
import java.util.Optional;

import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.TypedDecision;
import io.micronaut.context.annotation.Requires;
import jakarta.inject.Named;
import jakarta.inject.Singleton;

/**
 * An application bean that injects the typed decisions the build plugins compiled (here {@link ZoneDecisions}), by
 * their generic types and by their names, and a table's typed engine (#191).
 */
@Singleton
@Requires(property = "praecepta-test.generated")
record GeneratedPricing(TypedDecision<ZoneDecisions.Order, Optional<ZoneDecisions.Zone>> zone,
        @Named("Zone") PraeceptaEngine<ZoneDecisions.Order, ZoneDecisions.Zone> zoneEngine,
        TypedDecision<ZoneDecisions.Order, BigDecimal> limit, @Named("Limit") TypedDecision<ZoneDecisions.Order, BigDecimal> namedLimit) {
}
