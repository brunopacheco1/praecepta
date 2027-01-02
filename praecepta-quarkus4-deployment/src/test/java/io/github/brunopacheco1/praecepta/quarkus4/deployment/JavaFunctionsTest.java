/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.TypedDecision;
import io.github.brunopacheco1.praecepta.engine.TypedDecisions;
import io.github.brunopacheco1.praecepta.integration.Decisions;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.common.annotation.Identifier;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import org.assertj.core.api.Assertions;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * Models call the Java functions that the application lists (#250): one of the JDK, and two of the application, one of them
 * inherited and one with a parameter of every primitive type. The engine beans, and the typed decisions that a build plugin
 * compiled, are as without a list.
 */
class JavaFunctionsTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(root -> root
                    .addClasses(Fraud.class, ZoneDecisions.class)
                    .addAsServiceProvider(TypedDecisions.class, ZoneDecisions.class)
                    .addAsResource("tables/quote.dmn", "rules/quote.dmn")
                    .addAsResource("tables/fraud.dmn", "rules/fraud.dmn")
                    .addAsResource(new StringAsset("""
                            quarkus.praecepta.external-functions=java.lang.Math.max(double,double), \\
                              io.github.brunopacheco1.praecepta.quarkus4.deployment.Fraud$Rules.score(java.math.BigDecimal), \\
                              io.github.brunopacheco1.praecepta.quarkus4.deployment.Fraud.show(boolean, byte, short, char, int, long, \\
                                float, double, java.util.List, java.lang.Object[])
                            """), "application.properties"))
            .setLogRecordPredicate(logRecord -> logRecord.getLoggerName().equals(PraeceptaProcessor.class.getName()))
            .assertLogRecords(records -> Assertions.assertThat(records).extracting(logRecord -> logRecord.getLevel() + " " + logRecord.getMessage())
                    .hasSize(2)
                    .contains("INFO Loaded 5 decision(s) from 2 DMN file(s): Risk, Score, Shown, Tier, Total")
                    .last().asString()
                    .startsWith("INFO Models may call the Java functions of quarkus.praecepta.external-functions: java.lang.Math.max(double,double), "
                            + "io.github.brunopacheco1.praecepta.quarkus4.deployment.Fraud$Rules.score(java.math.BigDecimal), ")
                    .contains(" (set in file:/").endsWith("/application.properties)"));

    @Inject
    Decisions decisions;

    @Inject
    @Identifier("Tier")
    PraeceptaEngine<Map<String, String>, Map<String, String>> tier;

    @Inject
    @Named("Tier")
    PraeceptaEngine<Map<String, String>, Map<String, String>> namedTier;

    @Inject
    @Any
    Instance<PraeceptaEngine<Map<String, String>, Map<String, String>>> engines;

    @Inject
    TypedDecision<ZoneDecisions.Order, Optional<ZoneDecisions.Zone>> zone;

    private Object value(String decision, String amount) {
        return decisions.evaluate(decision, Map.of("Amount", amount)).getFirst().values().iterator().next();
    }

    @Test
    void the_functions_listed_are_called() {
        Assertions.assertThat(value("Total", "42")).isEqualTo("42");
        Assertions.assertThat(value("Total", "2")).isEqualTo("10");
        Assertions.assertThat(value("Score", "420")).isEqualTo("42");
        Assertions.assertThat(value("Risk", "420")).isEqualTo("low");
        Assertions.assertThat(value("Risk", "700")).isEqualTo("high");
        Assertions.assertThat(decisions.models()).allSatisfy(model -> Assertions.assertThat(model.report().isEmpty()).isTrue());
    }

    @Test
    void each_argument_has_the_type_of_its_parameter() {
        Assertions.assertThat(value("Shown", "1")).isEqualTo("true 1 2 c 3 4 5.5 6.5 [x] [7, y]");
    }

    @Test
    void typed_decisions_are_beans_beside_them() {
        Assertions.assertThat(zone.evaluate(new ZoneDecisions.Order("PT"))).contains(new ZoneDecisions.Zone("EU"));
    }

    @Test
    void the_engine_beans_are_those_of_the_decisions_bean() {
        Assertions.assertThat(tier.evaluate(Map.of("Amount", "42"))).containsExactly(Map.of("tier", "small"));
        Assertions.assertThat(tier).isSameAs(decisions.engine("Tier")).isSameAs(namedTier);
        Assertions.assertThat(engines.stream().count()).isEqualTo(List.of("Risk", "Tier").size());
    }
}
