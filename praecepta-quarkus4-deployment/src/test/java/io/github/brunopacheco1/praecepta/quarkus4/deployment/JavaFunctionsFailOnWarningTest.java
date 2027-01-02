/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import io.github.brunopacheco1.praecepta.integration.DecisionsException;
import io.quarkus.test.QuarkusExtensionTest;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/** A Java function that nothing lists or calls fails the build at {@code fail-on} {@code WARNING}, declared or found at a location. */
class JavaFunctionsFailOnWarningTest {

    private static final String ISSUE = "WARNING business knowledge model 'absolute' defines the Java function java.lang.Math.abs(double) with ";

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(root -> root.addAsResource("tables/unused.dmn", "rules/unused.dmn"))
            .overrideConfigKey("quarkus.praecepta.tables.declared.source", "src/test/resources/tables/unused.dmn")
            .overrideConfigKey("quarkus.praecepta.external-functions", "")
            .overrideConfigKey("quarkus.praecepta.fail-on", "warning")
            .assertException(failure -> {
                Assertions.assertThat(failure.getClass().getName()).isEqualTo(DecisionsException.class.getName());
                Assertions.assertThat(failure.getMessage())
                        .contains("\n- quarkus.praecepta.tables.\"declared\": " + ISSUE)
                        .contains("\n  To let models call a Java function, add it to quarkus.praecepta.external-functions.")
                        .containsPattern("rules/unused.dmn: decision model 'Unused' has validation issues at WARNING or above:\\n  WARNING ");
            });

    @Test
    @SuppressWarnings("java:S2699") // assertException above is the assertion: Quarkus runs it on the build's failure
    void the_build_fails_for_both_files() {
        // the extension checks the failure; a build that succeeds fails this test
    }
}
