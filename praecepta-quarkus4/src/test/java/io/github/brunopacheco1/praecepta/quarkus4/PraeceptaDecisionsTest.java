/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4;

import java.util.Map;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * The typed decisions as the services give them to their beans (#191), found in this module's test
 * {@code META-INF/services} as the build plugins list theirs.
 */
class PraeceptaDecisionsTest {

    @Test
    void the_typed_decisions_and_a_tables_engine_are_given_by_name() {
        var typed = PraeceptaDecisions.typed();

        Assertions.assertThat(typed).containsOnlyKeys("Zone", "Limit");
        Assertions.assertThat(PraeceptaDecisions.typedDecision(typed, "Zone")).isSameAs(ZoneDecisions.ZONE);
        Assertions.assertThat(PraeceptaDecisions.typedEngine(typed, "Zone")).isSameAs(ZoneDecisions.ENGINE);
    }

    @Test
    void a_decision_gone_since_the_build_or_without_an_engine_is_explained() {
        var typed = Map.of("Limit", ZoneDecisions.LIMIT);

        Assertions.assertThatThrownBy(() -> PraeceptaDecisions.typedDecision(typed, "Zone")).isInstanceOf(IllegalStateException.class)
                .hasMessage("Typed decision 'Zone' was found when the application was built, but not when it started; there are [Limit]");
        Assertions.assertThatThrownBy(() -> PraeceptaDecisions.typedEngine(typed, "Limit")).isInstanceOf(IllegalStateException.class)
                .hasMessage("Typed decision 'Limit' has no engine");
    }
}
