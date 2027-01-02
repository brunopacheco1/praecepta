/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.tck;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.stream.Stream;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;

/** The kit's models hold no cell that matches no value of its column, so each such report on one would be wrong. */
class UnmatchableCellsTckTest {

    @Test
    void no_model_of_the_kit_has_a_cell_that_matches_no_value() throws IOException {
        var graphs = new GraphEvaluator(GraphEvaluator.KIT_FUNCTIONS);
        var issues = new ArrayList<Issue>();
        int reports = 0;
        try (Stream<Path> files = Files.walk(VendoredKit.root())) {
            for (var model : files.filter(file -> file.toString().endsWith(".dmn")).sorted().toList()) {
                for (var report : graphs.validationReports(model)) {
                    reports++;
                    issues.addAll(report.issues(Kind.UNMATCHABLE_CELL));
                }
            }
        }
        Assertions.assertThat(reports).isGreaterThan(1000);
        Assertions.assertThat(issues).isEmpty();
    }
}
