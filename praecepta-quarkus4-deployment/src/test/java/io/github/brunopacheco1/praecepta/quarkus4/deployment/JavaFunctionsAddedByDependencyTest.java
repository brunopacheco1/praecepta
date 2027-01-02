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

/** A dependency whose {@code application.properties} adds an entry to the application's list, or would take its place, fails the build. */
class JavaFunctionsAddedByDependencyTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(root -> root
                    .addAsResource("tables/quote.dmn", "rules/quote.dmn")
                    .addAsResource(new StringAsset("quarkus.praecepta.external-functions[0]=java.lang.Math.max(double,double)"),
                            "application.properties"))
            .withAdditionalDependency(library -> library.addAsResource(
                    new StringAsset("quarkus.praecepta.external-functions[1]=java.lang.System.getProperty(java.lang.String)"),
                    "application.properties"))
            .assertException(failure -> {
                Assertions.assertThat(failure.getClass().getName()).isEqualTo(DecisionsException.class.getName());
                Assertions.assertThat(failure.getMessage())
                        .contains("\n- quarkus.praecepta.external-functions is set in file:/")
                        .contains(".jar/application.properties, which is not the application's own configuration: "
                                + "'java.lang.System.getProperty(java.lang.String)'.")
                        .doesNotContain("max(double,double)'");
            });

    @Test
    @SuppressWarnings("java:S2699") // assertException above is the assertion: Quarkus runs it on the build's failure
    void the_build_fails_naming_the_entry_and_the_file() {
        // the extension checks the failure; a build that succeeds fails this test
    }
}
