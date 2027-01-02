/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/** A decision service ready to invoke compares, hashes and writes its arrays by their contents, as a record would its values. */
class DecisionGraphServiceTest {

    private static final List<DecisionLogic.Parameter> PRICE = List.of(new DecisionLogic.Parameter("Price", FeelType.of(ColumnType.NUMBER)));

    private static DecisionGraph.Service service(String name, int output, String blocked) {
        return new DecisionGraph.Service(name, new int[] {0}, PRICE, new int[] {1, 2}, new int[] {output}, List.of("Net"),
                FeelType.ANY, FeelType.ANY, blocked);
    }

    @Test
    void services_of_equal_arrays_are_equal() {
        var service = service("Pricing", 2, null);
        var same = service("Pricing", 2, null);

        assertThat(service).isEqualTo(same).hasSameHashCodeAs(same).isNotEqualTo("Pricing")
                .isNotEqualTo(service("Quoting", 2, null)).isNotEqualTo(service("Pricing", 1, null))
                .isNotEqualTo(service("Pricing", 2, "it requires a decision in a cycle"))
                .hasToString("Service[Pricing, parameters=%s, decisions=[1, 2], outputs=[2], blocked=null]".formatted(PRICE));
    }
}
