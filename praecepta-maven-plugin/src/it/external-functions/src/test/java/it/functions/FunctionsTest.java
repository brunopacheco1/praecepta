/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package it.functions;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.Set;

import org.junit.jupiter.api.Test;

import it.rules.Fee;
import it.rules.FeeInput;
import it.rules.Risk;
import it.rules.RiskInput;
import it.rules.Tier;
import it.rules.TierInput;

/** Runs in a separate Maven build against the classes the plugin generated from rules/fees.dmn and its list of functions. */
class FunctionsTest {

    @Test
    void a_decision_calls_a_listed_function_of_the_jdk() {
        assertEquals(0, new BigDecimal(100).compareTo(Fee.evaluate(new FeeInput(new BigDecimal(30)))));
        assertEquals(0, new BigDecimal(250).compareTo(Fee.evaluate(new FeeInput(new BigDecimal(250)))));
        assertEquals("standard", Tier.evaluate(new TierInput(new BigDecimal(30))));
    }

    @Test
    void a_decision_calls_a_listed_function_of_the_project() {
        assertEquals(new BigDecimal(100), Risk.evaluate(new RiskInput("A-2")));
        assertEquals(new BigDecimal(0), Risk.evaluate(new RiskInput("B-1")));
    }

    @Test
    void the_application_has_the_functions_of_the_list() {
        assertEquals(Set.of("java.lang.Math.max(double,double)", "it.functions.Fraud$Rules.score(java.lang.String,java.util.List)"),
                Functions.functions().names());
    }
}
