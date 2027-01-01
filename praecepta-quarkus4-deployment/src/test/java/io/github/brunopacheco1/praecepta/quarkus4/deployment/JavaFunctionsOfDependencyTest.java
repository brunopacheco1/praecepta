/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import io.github.brunopacheco1.praecepta.integration.DecisionsException;
import io.quarkus.test.QuarkusExtensionTest;
import org.assertj.core.api.Assertions;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/** A dependency that sets the list where the application sets none, which Quarkus reads as the application's, fails the build. */
class JavaFunctionsOfDependencyTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(root -> root.addAsResource("tables/quote.dmn", "rules/quote.dmn"))
            .withAdditionalDependency(library -> library.addAsResource(
                    new StringAsset("quarkus.praecepta.external-functions=java.lang.Math.max(double,double)"),
                    "META-INF/microprofile-config.properties"))
            .assertException(failure -> {
                Assertions.assertThat(failure.getClass().getName()).isEqualTo(DecisionsException.class.getName());
                Assertions.assertThat(failure.getMessage())
                        .contains("\n- quarkus.praecepta.external-functions is set in file:/")
                        .contains(".jar/META-INF/microprofile-config.properties, which is not the application's own configuration: "
                                + "'java.lang.Math.max(double,double)'.");
            });

    @Test
    @SuppressWarnings("java:S2699") // assertException above is the assertion: Quarkus runs it on the build's failure
    void the_build_fails_naming_the_file() {
        // the extension checks the failure; a build that succeeds fails this test
    }
}
