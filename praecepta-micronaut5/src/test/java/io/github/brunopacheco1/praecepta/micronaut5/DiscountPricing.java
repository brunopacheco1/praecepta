/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.micronaut5;

import java.util.Map;
import java.util.Optional;

import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.TypedDecision;
import io.micronaut.context.annotation.Requires;
import jakarta.inject.Named;
import jakarta.inject.Singleton;

/**
 * An application bean that injects, by the one name Discount, the map engine of {@code rules/discount.dmn} and the
 * typed engine and typed decision a build plugin compiled ({@link ZoneDecisions#DISCOUNT}), told apart by their types
 * (#219, #191).
 */
@Singleton
@Requires(property = "praecepta-test.shared-name")
record DiscountPricing(@Named("Discount") PraeceptaEngine<Map<String, String>, Map<String, String>> mapEngine,
        @Named("Discount") PraeceptaEngine<ZoneDecisions.DiscountInput, ZoneDecisions.DiscountOutput> typedEngine,
        @Named("Discount") TypedDecision<ZoneDecisions.DiscountInput, Optional<ZoneDecisions.DiscountOutput>> decision) {
}
