/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.tck;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import io.github.brunopacheco1.praecepta.tck.TckRunner.Status;

/**
 * The TCK as one test for mutation testing (CONTRIBUTING.md, <i>Mutation testing</i>): the engine's {@code mutation-tck}
 * profile puts it on PIT's class path, so that a mutant is killed when a node the baseline has passing stops passing.
 * {@link TckTest} cannot serve: it evaluates the kit once, in a static initializer, which PIT's test JVM runs before the
 * first mutant and never again. This test evaluates the kit each time it runs, stops at the first regression, and runs
 * only where {@code tck.mutation} is set, so the default build does not evaluate the kit twice.
 */
class TckMutationTest {

    @Test
    @EnabledIfSystemProperty(named = "tck.mutation", matches = "true")
    void every_node_the_baseline_has_passing_still_passes() {
        var baseline = Baseline.read(Baseline.FILE, false);
        var runner = new TckRunner();
        VendoredKit.load().values().stream()
                .flatMap(List::stream)
                .filter(check -> baseline.contains(check.key()))
                .forEach(check -> assertThat(runner.run(check).status()).as(check.key()).isEqualTo(Status.PASSED));
    }
}
