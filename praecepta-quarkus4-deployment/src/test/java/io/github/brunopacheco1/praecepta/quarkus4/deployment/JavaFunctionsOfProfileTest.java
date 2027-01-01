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

/** An empty list for the active profile takes the place of a list by index, as a YAML file has it: no function may be called (#250). */
class JavaFunctionsOfProfileTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(root -> root
                    .addAsResource("tables/quote.dmn", "rules/quote.dmn")
                    .addAsResource(new StringAsset("""
                            quarkus.praecepta.external-functions[0]=java.lang.Math.max(double,double)
                            quarkus.praecepta.external-functions[1]=java.lang.Math.min(double,double)
                            %test.quarkus.praecepta.external-functions=
                            quarkus.praecepta.fail-on=NONE
                            """), "application.properties"))
            .setLogRecordPredicate(logRecord -> logRecord.getLoggerName().equals(PraeceptaProcessor.class.getName()))
            .assertLogRecords(records -> Assertions.assertThat(records).extracting(logRecord -> logRecord.getLevel() + " " + logRecord.getMessage())
                    .anySatisfy(line -> Assertions.assertThat(line)
                            .startsWith("INFO Models may call no Java function: quarkus.praecepta.external-functions is empty (set in file:/")));

    @Inject
    Decisions decisions;

    @Test
    void no_function_of_the_list_for_every_profile_is_called() {
        var input = Map.of("Amount", "42");
        Assertions.assertThat(decisions.evaluate("Tier", input)).containsExactly(Map.of("tier", "small"));
        Assertions.assertThatThrownBy(() -> decisions.evaluate("Total", input)).hasMessageContaining("which the application has not listed");
    }
}
