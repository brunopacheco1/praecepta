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

/** What is wrong with the list of Java functions fails the build with every other problem, and no function or class of it runs. */
class JavaFunctionsFailureTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(root -> root
                    .addClasses(FraudTrap.class, Fraud.class)
                    .addAsResource("tables/quote.dmn", "rules/quote.dmn")
                    .addAsResource("tables/fraud.dmn", "rules/fraud.dmn")
                    .addAsResource("tables/broken.dmn", "rules/broken.dmn"))
            .overrideConfigKey("quarkus.praecepta.external-functions", "java.lang.Math.*,java.lang.Math.max(double,double),"
                    + "io.github.brunopacheco1.praecepta.quarkus4.deployment.FraudTrap.spring(int),"
                    + "io.github.brunopacheco1.praecepta.quarkus4.deployment.Fraud.score(java.math.BigDecimal),jdk.internal.misc.VM.maxDirectMemory()")
            .assertException(failure -> {
                Assertions.assertThat(failure.getClass().getName()).isEqualTo(DecisionsException.class.getName());
                Assertions.assertThat(failure.getMessage())
                        .startsWith("Cannot load decision tables (5 problems):")
                        .contains("\n- quarkus.praecepta.external-functions: 'java.lang.Math.*' is not a Java function: ")
                        .contains("Fraud.score(java.math.BigDecimal)' cannot be called: the class has no such method, but score(int), "
                                + "score(java.lang.String), score(java.lang.String,int), score(long)\n")
                        .contains("'jdk.internal.misc.VM.maxDirectMemory()' cannot be called: the JDK keeps the package jdk.internal.misc to itself")
                        .containsPattern("rules/broken.dmn: .+")
                        // the functions that the other entries list are no problem of the models
                        .containsPattern("rules/fraud.dmn: decision model 'Fraud' has validation issues at ERROR or above:\\n  ERROR ")
                        .contains("To let models call a Java function, add it to quarkus.praecepta.external-functions.")
                        .doesNotContain("quote.dmn");
                Assertions.assertThat(System.getProperty("praecepta.trap")).isNull();
            });

    @Test
    @SuppressWarnings("java:S2699") // assertException above is the assertion: Quarkus runs it on the build's failure
    void the_build_fails_listing_every_problem() {
        // the extension checks the failure; a build that succeeds fails this test
    }
}
