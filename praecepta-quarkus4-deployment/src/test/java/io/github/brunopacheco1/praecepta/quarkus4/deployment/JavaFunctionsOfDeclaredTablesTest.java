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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * DMN files declared under {@code quarkus.praecepta.tables} are compiled with the same list: a decision model's function is
 * called, and a function that a decision table's file defines and nothing lists is a warning, though the DMN that the table
 * compiles to no longer has it.
 */
class JavaFunctionsOfDeclaredTablesTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.praecepta.tables.quote.source", "src/test/resources/tables/quote.dmn")
            .overrideConfigKey("quarkus.praecepta.tables.unused.source", "src/test/resources/tables/unused.dmn")
            .overrideConfigKey("quarkus.praecepta.external-functions", "java.lang.Math.max(double,double)")
            .setLogRecordPredicate(logRecord -> logRecord.getLoggerName().equals(PraeceptaProcessor.class.getName()))
            .assertLogRecords(records -> Assertions.assertThat(records).extracting(logRecord -> logRecord.getLevel() + " " + logRecord.getMessage())
                    .hasSize(3)
                    .last().asString()
                    .startsWith("WARN quarkus.praecepta.tables.\"unused\": WARNING business knowledge model 'absolute' defines the Java function "
                            + "java.lang.Math.abs(double) with "));

    @Inject
    Decisions decisions;

    @Test
    void the_tables_and_the_models_are_evaluated() {
        Assertions.assertThat(decisions.names()).containsExactly("Group", "Tier", "Total");
        Assertions.assertThat(decisions.evaluate("Group", Map.of("age", "12"))).containsExactly(Map.of("group", "junior"));
        Assertions.assertThat(decisions.evaluate("Total", Map.of("Amount", "42"))).containsExactly(Map.of("Total", "42"));
    }
}
