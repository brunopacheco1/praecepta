/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.util.Map;
import java.util.stream.Collectors;

import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.integration.Decisions;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * A declared table that needs its model is compiled to the DMN of a graph of that one decision, which has none of the functions
 * of its file: one that is not listed is logged all the same, once.
 */
class JavaFunctionsOfDeclaredGraphTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.praecepta.tables.visit.source", "src/test/resources/tables/visit.dmn")
            .overrideConfigKey("quarkus.praecepta.tables.visit.decision", "Admission")
            .overrideConfigKey("quarkus.praecepta.external-functions", "java.lang.Math.abs(double)")
            .setLogRecordPredicate(logRecord -> logRecord.getLoggerName().equals(PraeceptaProcessor.class.getName()))
            .assertLogRecords(records -> Assertions.assertThat(records.stream().map(logRecord -> logRecord.getLevel() + " " + logRecord.getMessage())
                    .filter(line -> line.contains("WARNING")).collect(Collectors.toList()))
                    .singleElement().asString()
                    .startsWith("WARN quarkus.praecepta.tables.\"visit\": WARNING business knowledge model 'larger' defines the Java function "
                            + "java.lang.Math.max(double,double) with "));

    @Inject
    Decisions decisions;

    @Inject
    @Any
    Instance<PraeceptaEngine<Map<String, String>, Map<String, String>>> engines;

    @Test
    void the_table_is_evaluated_with_its_model() {
        Assertions.assertThat(decisions.names()).containsExactly("Admission");
        Assertions.assertThat(decisions.evaluate("Admission", Map.of("guest.age", "20"))).containsExactly(Map.of("admission", "alone"));
        Assertions.assertThat(decisions.evaluate("Admission", Map.of("guest.age", "7"))).containsExactly(Map.of("admission", "accompanied"));
        Assertions.assertThat(engines.isUnsatisfied()).as("no engine of its own reads a component").isTrue();
    }
}
