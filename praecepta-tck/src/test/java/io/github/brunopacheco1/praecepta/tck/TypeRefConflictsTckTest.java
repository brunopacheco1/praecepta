/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.tck;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.Test;

import io.github.brunopacheco1.praecepta.engine.ValidationReport;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;

/**
 * No model of the kit has a decision whose logic declares another type than the decision (DMN 1.5, 7.3.1), which
 * Praecepta reports as an ERROR since #213: the report did not make a model of the kit fail validation.
 */
class TypeRefConflictsTckTest {

    @Test
    void no_model_of_the_kit_declares_logic_of_another_type_than_its_decision() {
        var graphs = new GraphEvaluator();
        var models = TckSuite.load().values().stream().flatMap(List::stream).map(TckSuite.Check::model).distinct().toList();

        var conflicts = models.stream().map(graphs::validationReport).filter(Objects::nonNull)
                .flatMap(report -> report.issues(Kind.CONFLICTING_TYPE_REF).stream()).map(ValidationReport.Issue::toString).toList();

        assertThat(models).hasSizeGreaterThan(100);
        assertThat(conflicts).isEmpty();
    }
}
