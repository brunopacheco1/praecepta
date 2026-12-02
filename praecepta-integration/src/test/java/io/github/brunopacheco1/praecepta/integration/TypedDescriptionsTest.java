/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.integration;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.TypedDecision;
import io.github.brunopacheco1.praecepta.engine.ValidationReport;

/** What the report endpoints say of the typed decisions the build plugins compiled (#191). */
class TypedDescriptionsTest {

    record Order(String country) {
    }

    record Zone(String name) {
    }

    private static final TypedDecision<Order, Optional<Zone>> ZONE = new TypedDecision<>("Zone", Order.class) {
        @Override
        public Type outputType() {
            return parameterized(Optional.class, Zone.class);
        }

        @Override
        public Optional<Zone> evaluate(Order input) {
            return Optional.empty();
        }

        @Override
        public ValidationReport validationReport() {
            return new ValidationReport(List.of());
        }

        @Override
        public Optional<Type> engineType() {
            return Optional.of(parameterized(PraeceptaEngine.class, Order.class, Zone.class));
        }
    };

    private static final TypedDecision<Order, BigDecimal> LIMIT = number("Limit");

    /** A typed decision that shares its name with the loaded decision Fee (#219). */
    private static final TypedDecision<Order, BigDecimal> TYPED_FEE = number("Fee");

    /** A typed decision of a graph, without an engine, whose value is a number. */
    private static TypedDecision<Order, BigDecimal> number(String name) {
        return new TypedDecision<>(name, Order.class) {
            @Override
            public Type outputType() {
                return BigDecimal.class;
            }

            @Override
            public BigDecimal evaluate(Order input) {
                return BigDecimal.ONE;
            }

            @Override
            public ValidationReport validationReport() {
                return new ValidationReport(List.of());
            }
        };
    }

    private static final String FEE = """
            <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="d" name="d" namespace="n">
              <decision id="fee" name="Fee"><decisionTable hitPolicy="FIRST">
                <input><inputExpression typeRef="string"><text>zone</text></inputExpression></input>
                <output name="fee" typeRef="number"/>
                <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>5</text></outputEntry></rule>
              </decisionTable></decision>
            </definitions>""";

    private static Decisions decisions() {
        return Decisions.load(List.of(new TableSource("fee.dmn", () -> new ByteArrayInputStream(FEE.getBytes(StandardCharsets.UTF_8)))),
                null, false);
    }

    @Test
    void a_typed_decision_is_described_by_its_name_types_engine_and_issues() {
        Assertions.assertThat(TypedDescriptions.describe(ZONE))
                .containsEntry("name", "Zone")
                .containsEntry("input", Order.class.getName())
                .containsEntry("output", "java.util.Optional<" + Zone.class.getName() + ">")
                .containsEntry("engine", PraeceptaEngine.class.getName() + "<" + Order.class.getName() + ", " + Zone.class.getName() + ">")
                .containsEntry("issues", List.of());
        Assertions.assertThat(TypedDescriptions.describe(LIMIT)).containsEntry("output", "java.math.BigDecimal").containsEntry("engine", null);
    }

    @Test
    void the_typed_decisions_are_listed_under_typed_beside_the_loaded_ones() {
        var decisions = decisions();
        var described = TypedDescriptions.withTyped(decisions.describe(), List.of(ZONE, LIMIT));

        Assertions.assertThat(described).containsEntry("decisions", decisions.describe().get("decisions"));
        Assertions.assertThat(described.get("typed")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .containsOnlyKeys("Zone", "Limit");
        // none: the description as it was
        Assertions.assertThat(TypedDescriptions.withTyped(decisions.describe(), List.of())).isEqualTo(decisions.describe());
    }

    @Test
    void a_name_finds_the_loaded_decision_first_then_a_typed_one() {
        var decisions = decisions();

        Assertions.assertThat(TypedDescriptions.find(decisions, List.of(ZONE), "Fee")).contains(decisions.get("Fee").describe());
        Assertions.assertThat(TypedDescriptions.find(decisions, List.of(ZONE), "Zone")).contains(TypedDescriptions.describe(ZONE));
        Assertions.assertThat(TypedDescriptions.find(decisions, List.of(ZONE), "Nope")).isEmpty();
    }

    /** A name both a loaded and a typed decision have finds the loaded one, as the map engine of that name is (#191, #219). */
    @Test
    void a_name_a_loaded_and_a_typed_decision_share_finds_the_loaded_one() {
        var decisions = decisions();

        Assertions.assertThat(TypedDescriptions.find(decisions, List.of(ZONE, TYPED_FEE), "Fee")).contains(decisions.get("Fee").describe())
                .isNotEqualTo(Optional.of(TypedDescriptions.describe(TYPED_FEE)));
        // both are listed: the loaded one under its name, the typed one under typed
        var described = TypedDescriptions.withTyped(decisions.describe(), List.of(TYPED_FEE));
        Assertions.assertThat(described.get("typed")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .containsOnlyKeys("Fee");
    }
}
