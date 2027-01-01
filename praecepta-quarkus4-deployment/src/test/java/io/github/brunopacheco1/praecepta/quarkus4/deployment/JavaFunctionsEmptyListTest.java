/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.util.Map;

import io.github.brunopacheco1.praecepta.integration.Decisions;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;
import org.assertj.core.api.Assertions;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * An empty list is a list, which allows no function: a file whose tables load alone without one is checked as a model, and with
 * {@code fail-on} {@code NONE} everything loads but what needs the function.
 */
class JavaFunctionsEmptyListTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(root -> root
                    .addAsResource("tables/quote.dmn", "rules/quote.dmn")
                    .addAsResource(new StringAsset("""
                            quarkus.praecepta.external-functions=
                            quarkus.praecepta.fail-on=NONE
                            """), "application.properties"))
            .setLogRecordPredicate(logRecord -> logRecord.getLoggerName().equals(PraeceptaProcessor.class.getName()))
            .assertLogRecords(records -> Assertions.assertThat(records).extracting(logRecord -> logRecord.getLevel() + " " + logRecord.getMessage())
                    .anySatisfy(line -> Assertions.assertThat(line)
                            .startsWith("INFO Models may call no Java function: quarkus.praecepta.external-functions is empty (set in file:/"))
                    .anySatisfy(line -> Assertions.assertThat(line).startsWith("WARN Decision model Quote: ERROR ")
                            .contains("defines the Java function java.lang.Math.max(double, double)", "which the application has not registered")));

    @Inject
    Decisions decisions;

    @Test
    void only_what_needs_a_function_cannot_be_evaluated() {
        var input = Map.of("Amount", "42");
        Assertions.assertThat(decisions.names()).containsExactly("Tier", "Total");
        Assertions.assertThat(decisions.evaluate("Tier", input)).containsExactly(Map.of("tier", "small"));
        Assertions.assertThatThrownBy(() -> decisions.evaluate("Total", input)).hasMessageContaining("which the application has not registered");
    }
}
