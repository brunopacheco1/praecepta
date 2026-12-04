/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.kotlin

import io.github.brunopacheco1.praecepta.engine.OutputStrategy
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity
import io.github.brunopacheco1.praecepta.engine.beans.AggregationOperator
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput
import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum
import io.github.brunopacheco1.praecepta.engine.exceptions.HitPolicyViolationException
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException
import io.github.brunopacheco1.praecepta.kotlin.EngineEquivalenceTest.Applicant
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

/** The engine's validation report, failOn and the builder's own checks, as the DSL surfaces them. */
class ValidationTest {
    @Test
    fun `the validation report names the rules by their identifiers`() {
        val engine =
            praeceptaEngine<Applicant, String> {
                hitPolicy = HitPolicy.UNIQUE
                logValidationReport = false
                input("country") { it.country }
                numberInput("age") { it.age }
                rule {
                    "country" eq "PT"
                    output("tier", "gold")
                }
                rule(id = 7) {
                    "age" ge 18
                    output("tier", "silver")
                }
                output { it["tier"]!! }
            }

        val overlaps = engine.validationReport().issues(Kind.OVERLAPPING_RULES)
        assertThat(overlaps).singleElement().satisfies({ assertThat(it.ruleIds()).containsExactly(1, 7) })
        assertThat(engine.validationReport().hasIssuesAtLeast(Severity.ERROR)).isTrue()
        assertThatThrownBy { engine.evaluate(Applicant("PT", 30, null)) }
            .isInstanceOf(HitPolicyViolationException::class.java)
    }

    @Test
    fun `failOn rejects a table whose report has an issue that severe`() {
        assertThatThrownBy {
            praeceptaEngine<Applicant, String> {
                hitPolicy = HitPolicy.UNIQUE
                failOn = Severity.ERROR
                logValidationReport = false
                input("country") { it.country }
                rule {
                    "country" oneOf listOf("PT", "ES")
                    output("tier", "gold")
                }
                rule {
                    "country" eq "PT"
                    output("tier", "silver")
                }
                output { it["tier"]!! }
            }
        }.isInstanceOfSatisfying(InvalidDecisionTableException::class.java) {
            assertThat(it.report!!.issues(Kind.OVERLAPPING_RULES)).isNotEmpty()
        }
    }

    @Test
    fun `a gap is a warning, which failOn ERROR lets through`() {
        val engine =
            praeceptaEngine<Applicant, String> {
                hitPolicy = HitPolicy.FIRST
                failOn = Severity.ERROR
                logValidationReport = false
                input("country") { it.country }
                allowedValues("country", listOf("PT", "ES"))
                rule {
                    "country" eq "PT"
                    output("tier", "gold")
                }
                output { it["tier"]!! }
            }

        assertThat(engine.validationReport().issues(Kind.GAP)).isNotEmpty()
    }

    @Test
    fun `the builder's checks surface as they are`() {
        assertThatThrownBy {
            praeceptaEngine<Applicant, String> {
                input("country") { it.country }
                output { it.toString() }
            }
        }.isInstanceOf(IllegalStateException::class.java).hasMessage("a hit policy is required")
        assertThatThrownBy {
            praeceptaEngine<Applicant, String> {
                hitPolicy = HitPolicy.FIRST
                input("country") { it.country }
            }
        }.isInstanceOf(IllegalStateException::class.java).hasMessage("an output strategy is required")
        assertThatThrownBy {
            praeceptaEngine<Applicant, String> {
                hitPolicy = HitPolicy.FIRST
                aggregation = AggregationOperator.SUM
                input("country") { it.country }
                output { it.toString() }
            }
        }.isInstanceOf(IllegalStateException::class.java).hasMessageContaining("only allowed with the COLLECT hit policy")
        assertThatThrownBy {
            praeceptaEngine<Applicant, String> {
                hitPolicy = HitPolicy.FIRST
                input("country") { it.country }
                input("country") { it.country }
                output { it.toString() }
            }
        }.isInstanceOf(IllegalArgumentException::class.java).hasMessageContaining("declared twice")
        assertThatThrownBy {
            praeceptaEngine<Applicant, String> {
                hitPolicy = HitPolicy.FIRST
                numberInput("age") { it.age }
                rule { "age" eq "five" }
                output { it.toString() }
            }
        }.isInstanceOf(InvalidDecisionTableException::class.java)
    }

    @Test
    fun `an aggregation without the function it needs fails when the engine is built`() {
        assertThatThrownBy {
            praeceptaEngine<Applicant, String> {
                hitPolicy = HitPolicy.COLLECT
                aggregation = AggregationOperator.COUNT
                input("country") { it.country }
                output(sum = { a, _ -> a }) { it.toString() }
            }
        }.isInstanceOf(UnsupportedOperationException::class.java).hasMessageContaining("output(count = ...)")
        val engine =
            praeceptaEngine<Applicant, String> {
                hitPolicy = HitPolicy.COLLECT
                aggregation = AggregationOperator.SUM
                logValidationReport = false
                input("country") { it.country }
                rule { output("n", 1) }
                rule { output("n", 2) }
                output(count = { it.toString() }) { it["n"]!! }
            }
        assertThatThrownBy { engine.evaluate(Applicant("PT", null, null)) }
            .isInstanceOf(UnsupportedOperationException::class.java)
            .hasMessageContaining("output(sum = ...)")
    }

    @Test
    fun `rules made elsewhere and an OutputStrategy`() {
        val engine =
            praeceptaEngine<Applicant, PraeceptaOutput> {
                hitPolicy = HitPolicy.RULE_ORDER
                logValidationReport = false
                input("country") { it.country }
                rules(listOf(Praeceptum(1, PraeceptaInput(mapOf("country" to "\"PT\"")), PraeceptaOutput(mapOf("tier" to "silver")))))
                rule {
                    "country" eq "PT"
                    output("tier", "gold")
                }
                output(OutputStrategy { it })
            }

        assertThat(engine.evaluate(Applicant("PT", null, null)).map { it["tier"] }).containsExactly("silver", "gold")
        assertThat(engine.validationReport().issues()).isEmpty()
    }
}
