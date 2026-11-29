/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus;

import java.util.Map;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import io.github.brunopacheco1.praecepta.engine.TypedDecision;
import io.quarkus.runtime.RuntimeValue;

/**
 * The typed decisions as the recorder gives them to their beans (#191), found in this module's test
 * {@code META-INF/services} as the build plugins list theirs.
 */
class PraeceptaRecorderTest {

    private final PraeceptaRecorder recorder = new PraeceptaRecorder();

    @Test
    void the_typed_decisions_and_a_tables_engine_are_given_by_name() {
        var typed = recorder.typedDecisions();

        Assertions.assertThat(typed.getValue()).containsOnlyKeys("Zone", "Limit");
        Assertions.assertThat(recorder.typedDecision(typed, "Zone").get()).isSameAs(ZoneDecisions.ZONE);
        Assertions.assertThat(recorder.typedEngine(typed, "Zone").get()).isSameAs(ZoneDecisions.ENGINE);
    }

    @Test
    void a_decision_gone_since_the_build_or_without_an_engine_is_explained() {
        var typed = new RuntimeValue<Map<String, TypedDecision<?, ?>>>(Map.of("Limit", ZoneDecisions.LIMIT));
        var gone = recorder.typedDecision(typed, "Zone");
        var noEngine = recorder.typedEngine(typed, "Limit");

        Assertions.assertThatThrownBy(gone::get).isInstanceOf(IllegalStateException.class)
                .hasMessage("Typed decision 'Zone' was found when the application was built, but not when it started; there are [Limit]");
        Assertions.assertThatThrownBy(noEngine::get).isInstanceOf(IllegalStateException.class)
                .hasMessage("Typed decision 'Limit' has no engine");
    }
}
