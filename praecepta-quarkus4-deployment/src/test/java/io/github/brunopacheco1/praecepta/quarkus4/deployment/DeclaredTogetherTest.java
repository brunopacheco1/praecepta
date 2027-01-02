/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.util.Map;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import jakarta.inject.Inject;

import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.integration.Decisions;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.common.annotation.Identifier;

/** Two decisions of one file, each declared under {@code quarkus.praecepta.tables}, are both loaded. */
class DeclaredTogetherTest {

    private static final String FILE = "src/test/resources/tables/shipping.dmn";

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.praecepta.tables.carrier.source", FILE)
            .overrideConfigKey("quarkus.praecepta.tables.carrier.decision", "Carrier")
            .overrideConfigKey("quarkus.praecepta.tables.fee.source", FILE)
            .overrideConfigKey("quarkus.praecepta.tables.fee.decision", "Fee")
            .overrideConfigKey("quarkus.praecepta.tables.again.source", FILE)
            .overrideConfigKey("quarkus.praecepta.tables.again.decision", "Fee");

    @Inject
    Decisions decisions;

    @Inject
    @Identifier("Fee")
    PraeceptaEngine<Map<String, String>, Map<String, String>> fee;

    @Test
    void each_decision_is_loaded_once() {
        Assertions.assertThat(decisions.names()).containsExactly("Carrier", "Fee");
        Assertions.assertThat(decisions.all()).allSatisfy(decision -> Assertions.assertThat(decision.location()).endsWith("tables/shipping.dmn"));
        Assertions.assertThat(decisions.evaluate("Carrier", Map.of("weight", "1"))).containsExactly(Map.of("Carrier", "post"));
        Assertions.assertThat(fee.evaluate(Map.of("zone", "islands"))).containsExactly(Map.of("fee", "17.5"));
    }
}
