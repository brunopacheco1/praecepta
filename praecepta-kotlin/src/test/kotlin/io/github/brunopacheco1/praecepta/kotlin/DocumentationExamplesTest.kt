/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.kotlin

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate

/** The examples of docs/INTEGRATIONS.md ("Kotlin DSL") and README.md, as written there. */
class DocumentationExamplesTest {
    enum class Segment { RETAIL, SMB, CORPORATE }

    data class Customer(
        val country: String?,
        val age: Int?,
        val segment: Segment?,
        val since: LocalDate?,
    )

    data class Offer(
        val tier: String,
        val discount: BigDecimal,
    )

    data class Order(
        val country: String,
        val segment: String,
    )

    data class Discount(
        val grade: String,
    )

    @Test
    fun `the integrations guide's example`() {
        val offers =
            praeceptaEngine<Customer, Offer> {
                hitPolicy = HitPolicy.PRIORITY
                failOn = Severity.ERROR
                input("country") { it.country }
                numberInput("age") { it.age }
                enumInput<Segment>("segment") { it.segment }
                dateInput("since") { it.since }
                outputPriority("tier", "gold", "silver", "bronze")

                rule {
                    "country" oneOf listOf("PT", "ES")
                    "age" between 18..65
                    "since" lt LocalDate.of(2020, 1, 1)
                    output("tier", "gold")
                    output("discount", 0.15)
                }
                rule {
                    "country" noneOf listOf("FR")
                    "segment" matches (eq(Segment.SMB) or eq(Segment.CORPORATE))
                    "age" matches interval(18, 65, endIncluded = false)
                    output("tier", "silver")
                    output("discount", 0.05)
                }
                rule(id = 10) {
                    "age" ge 65
                    output("tier", "bronze")
                    output("discount", 0.02)
                }
                defaultOutput("tier" to "none", "discount" to 0)
                output { Offer(it["tier"]!!, it["discount"]!!.toBigDecimal()) }
            }

        assertThat(offers.evaluate(Customer("PT", 30, Segment.SMB, LocalDate.of(2019, 5, 1))))
            .containsExactly(Offer("gold", BigDecimal("0.15")))
        assertThat(offers.evaluate(Customer("FR", 30, Segment.SMB, null)))
            .containsExactly(Offer("none", BigDecimal.ZERO))
        assertThat(offers.validationReport().hasIssuesAtLeast(Severity.ERROR)).isFalse()
    }

    @Test
    fun `the README's example`() {
        val engine =
            praeceptaEngine<Order, Discount> {
                hitPolicy = HitPolicy.FIRST
                input("country") { it.country }
                input("segment") { it.segment }
                rule {
                    "country" eq "PT"
                    "segment" eq "SMB"
                    output("grade", "A")
                }
                rule {
                    "country" oneOf listOf("PT", "ES")
                    output("grade", "B")
                }
                output { Discount(it["grade"]!!) }
            }

        assertThat(engine.evaluate(Order("PT", "SMB"))).containsExactly(Discount("A"))
        assertThat(engine.evaluate(Order("ES", "SMB"))).containsExactly(Discount("B"))
        assertThat(engine.evaluate(Order("FR", "SMB"))).isEmpty()
    }
}
