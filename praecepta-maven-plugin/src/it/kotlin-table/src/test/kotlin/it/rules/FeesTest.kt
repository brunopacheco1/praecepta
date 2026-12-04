// SPDX-FileCopyrightText: Bruno Pacheco
//
// SPDX-License-Identifier: Apache-2.0
package it.rules

import java.math.BigDecimal
import java.util.ServiceLoader

import io.github.brunopacheco1.praecepta.engine.TypedDecisions
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Runs in a separate Maven build against the Kotlin classes the plugin generated from rules/fees.csv. */
class FeesTest {

    @Test
    fun `the generated decision sums the matching fees`() {
        // rules: any zone -> 5; islands -> 12.5 (COLLECT, SUM); a single result is nullable, not an Optional
        val islands: FeesOutput? = Fees.evaluate(FeesInput(FeesInput.Zone.ISLANDS))
        assertEquals(BigDecimal("17.5"), islands?.fee)
        assertEquals(BigDecimal("5"), Fees.evaluate(FeesInput(zone = FeesInput.Zone.MAINLAND))?.fee)
    }

    @Test
    fun `build time validation found no issues`() {
        assertTrue(Fees.validationReport().isEmpty)
    }

    @Test
    fun `the typed decision is found as the framework integrations find it`() {
        val names = ServiceLoader.load(TypedDecisions::class.java).flatMap { it.decisions() }.map { it.name() }
        assertEquals(listOf("fees"), names)
    }
}
