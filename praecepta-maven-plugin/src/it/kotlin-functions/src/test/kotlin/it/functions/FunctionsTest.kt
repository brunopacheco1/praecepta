// SPDX-FileCopyrightText: Bruno Pacheco
//
// SPDX-License-Identifier: Apache-2.0
package it.functions

import java.math.BigDecimal

import it.rules.Fee
import it.rules.FeeInput
import it.rules.PraeceptaFunctions
import it.rules.Risk
import it.rules.RiskInput
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Runs in a separate Maven build against the Kotlin classes the plugin generated from rules/fees.dmn. */
class FunctionsTest {

    @Test
    fun `the decisions call the listed functions`() {
        assertEquals(0, BigDecimal(100).compareTo(Fee.evaluate(FeeInput(BigDecimal(30)))))
        assertEquals(BigDecimal(100), Risk.evaluate(RiskInput("A-2")))
        assertEquals(
            setOf("java.lang.Math.max(double,double)", "it.functions.FraudKt.score(java.lang.String,java.util.List)"),
            PraeceptaFunctions.functions().names(),
        )
    }
}
