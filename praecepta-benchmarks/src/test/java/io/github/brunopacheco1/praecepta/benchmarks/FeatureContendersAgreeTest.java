/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.benchmarks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.data.Offset.offset;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Guards the feature benchmark: every engine a model names must give the model's answers, computed in plain Java,
 * and every other engine must still fail on it, so a newer release that can evaluate it is noticed.
 */
class FeatureContendersAgreeTest {

    private static final List<String> ENGINES = List.of("praecepta", "camunda", "drools");

    static Stream<Arguments> supported() {
        return Stream.of(FeatureModel.values()).flatMap(model -> model.engines().stream().map(engine -> Arguments.of(model, engine)));
    }

    static Stream<Arguments> unsupported() {
        return Stream.of(FeatureModel.values())
                .flatMap(model -> ENGINES.stream().filter(engine -> !model.engines().contains(engine)).map(engine -> Arguments.of(model, engine)));
    }

    @ParameterizedTest
    @MethodSource("supported")
    void engines_give_the_models_answers(FeatureModel model, String engine) {
        var workload = model.workload(2000, 11);

        assertThatCode(() -> model.assertAgreement(workload, FeatureContender.create(engine, model))).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @MethodSource("unsupported")
    void the_other_engines_cannot_evaluate_the_model(FeatureModel model, String engine) {
        var workload = model.workload(2000, 11);

        assertThatThrownBy(() -> readAndEvaluate(model, engine, workload)).isInstanceOf(RuntimeException.class);
    }

    /** Reads the model into the engine and checks its answers: an engine that cannot evaluate it fails at either step. */
    private static void readAndEvaluate(FeatureModel model, String engine, List<Map<String, Object>> workload) {
        model.assertAgreement(workload, FeatureContender.create(engine, model));
    }

    @Test
    void praecepta_evaluates_every_model() {
        assertThat(FeatureModel.values()).allSatisfy(model -> assertThat(model.engines()).contains("praecepta"));
    }

    @ParameterizedTest
    @EnumSource(FeatureModel.class)
    void the_workload_reaches_many_answers(FeatureModel model) {
        var answers = model.workload(2000, 11).stream().map(model::expected).distinct().count();

        assertThat(answers).isGreaterThan(model == FeatureModel.RELATION ? 20 : 500);
    }

    @Test
    void the_expected_answers_follow_the_models() {
        assertThat((BigDecimal) FeatureModel.BKM.expected(Map.of("Principal", new BigDecimal(100_000), "AnnualRate", new BigDecimal("0.06"),
                "Months", new BigDecimal(360)))).isCloseTo(new BigDecimal("599.55").add(new BigDecimal("0.6666667")), offset(new BigDecimal("0.01")));
        assertThat((BigDecimal) FeatureModel.CONTEXT.expected(Map.of("Quantity", new BigDecimal(10), "UnitPrice", new BigDecimal("20"),
                "Country", "LU"))).isEqualByComparingTo("263.25");
        assertThat((BigDecimal) FeatureModel.RELATION.expected(Map.of("ParcelZone", "C", "Weight", new BigDecimal("2.1"))))
                .isEqualByComparingTo("17.5");
        assertThat(FeatureModel.STRINGS.expected(Map.of("FullName", "ada lovelace", "Code", "ABC123"))).isEqualTo("ABC-AL-ABC###-12");
        assertThat(FeatureModel.STRINGS.expected(Map.of("FullName", "Grace Hopper", "Code", "xYz42"))).isEqualTo("XYZ-GH-xyz42-12");
        assertThat(FeatureModel.DATES.expected(Map.of("BirthDate", LocalDate.of(1990, 3, 31), "ApplicationDate", LocalDate.of(2025, 1, 31))))
                .isEqualTo("34;Friday;5;2025-02-28");
        assertThat((BigDecimal) FeatureModel.BOXED.expected(Map.of("Readings", List.of(new BigDecimal(10), new BigDecimal(60), new BigDecimal(130)),
                "Threshold", new BigDecimal(50)))).isEqualByComparingTo("418");
    }
}
