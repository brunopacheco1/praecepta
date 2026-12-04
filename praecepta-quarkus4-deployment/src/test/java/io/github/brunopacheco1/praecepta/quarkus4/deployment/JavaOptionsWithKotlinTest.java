/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.github.brunopacheco1.praecepta.integration.DecisionsException;
import io.quarkus.test.QuarkusExtensionTest;

/** A table's Java options set while its language is Kotlin fail the build, rather than being ignored (#105). */
class JavaOptionsWithKotlinTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.praecepta.tables.fees.source", "src/test/resources/tables/fees.csv")
            .overrideConfigKey("quarkus.praecepta.tables.fees.hit-policy", "COLLECT")
            .overrideConfigKey("quarkus.praecepta.tables.fees.inputs[0].name", "zone")
            .overrideConfigKey("quarkus.praecepta.tables.fees.outputs[0].name", "fee")
            .overrideConfigKey("quarkus.praecepta.tables.fees.language", "KOTLIN")
            .overrideConfigKey("quarkus.praecepta.tables.fees.java.null-marked", "true")
            .assertException(failure -> {
                Assertions.assertThat(failure.getClass().getName()).isEqualTo(DecisionsException.class.getName());
                Assertions.assertThat(failure.getMessage())
                        .contains("quarkus.praecepta.tables.\"fees\": 'java' applies only when 'language' is JAVA, not KOTLIN");
            });

    @Test
    @SuppressWarnings("java:S2699") // assertException above is the assertion: Quarkus runs it on the build's failure
    void java_options_with_kotlin_fail_the_build() {
        // the extension checks the failure; a build that succeeds fails this test
    }
}
