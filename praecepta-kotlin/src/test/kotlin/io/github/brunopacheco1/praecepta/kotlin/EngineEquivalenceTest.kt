/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.kotlin

import io.github.brunopacheco1.praecepta.engine.OutputStrategy
import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine
import io.github.brunopacheco1.praecepta.engine.beans.AggregationOperator
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput
import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.math.BigDecimal

/**
 * The same table built with the engine's builder, its cells written by hand, and with the DSL, its cells written with
 * the helpers: both engines give the same results (or throw the same violation) for every input, under every hit
 * policy and aggregation, with and without a default output.
 */
class EngineEquivalenceTest {
    enum class Segment { RETAIL, SMB, CORPORATE }

    data class Applicant(
        val country: String?,
        val age: Int?,
        val segment: Segment?,
    )

    @ParameterizedTest(name = "{0} {1}, default output: {2}")
    @MethodSource("policies")
    fun `the DSL builds the engine the builder builds`(
        hitPolicy: HitPolicy,
        aggregation: AggregationOperator?,
        withDefault: Boolean,
    ) {
        val java = javaEngine(hitPolicy, aggregation, withDefault)
        val dsl = dslEngine(hitPolicy, aggregation, withDefault)

        assertThat(dsl.hitPolicy()).isEqualTo(java.hitPolicy())
        assertThat(dsl.inputs()).isEqualTo(java.inputs())
        assertThat(dsl.validationReport()).isEqualTo(java.validationReport())
        for (applicant in applicants()) {
            assertThat(outcome(dsl, applicant)).describedAs("%s", applicant).isEqualTo(outcome(java, applicant))
        }
        // the table is not trivial: some inputs match several rules, and some none
        assertThat(applicants().map { outcome(java, it) }.toSet()).hasSizeGreaterThan(3)
    }

    private fun javaEngine(
        hitPolicy: HitPolicy,
        aggregation: AggregationOperator?,
        withDefault: Boolean,
    ): PraeceptaEngine<Applicant, String> {
        val builder =
            PraeceptaEngine
                .builder<Applicant, String>()
                .hitPolicy(hitPolicy)
                .input("country") { it.country }
                .numberInput("age") { it.age }
                .enumInput("segment", Segment::class.java) { it.segment }
                .rules(JAVA_RULES)
                .output(Outputs(aggregation != null))
                .logValidationReport(false)
        aggregation?.let(builder::aggregation)
        if (hitPolicy == HitPolicy.PRIORITY || hitPolicy == HitPolicy.OUTPUT_ORDER) {
            builder.outputPriority("tier", listOf("gold", "silver", "bronze"))
        }
        if (withDefault) {
            builder.defaultOutput(PraeceptaOutput(mapOf("tier" to "none", "points" to "0")))
        }
        return builder.build()
    }

    private fun dslEngine(
        policy: HitPolicy,
        operator: AggregationOperator?,
        withDefault: Boolean,
    ): PraeceptaEngine<Applicant, String> =
        praeceptaEngine {
            hitPolicy = policy
            aggregation = operator
            logValidationReport = false
            input("country") { it.country }
            numberInput("age") { it.age }
            enumInput<Segment>("segment") { it.segment }
            rule {
                "country" eq "PT"
                "age" between 18..65
                output("tier", "gold")
                output("points", 30)
            }
            rule {
                "country" oneOf listOf("PT", "ES")
                "segment" eq Segment.SMB
                output("tier", "silver")
                output("points", 20)
            }
            rule {
                "country" noneOf listOf("FR")
                "age" ge 65
                output("tier", "bronze")
                output("points", BigDecimal("10.5"))
            }
            rule {
                "age" lt 18
                "segment" matches (eq(Segment.RETAIL) or eq(Segment.SMB))
                output("tier", "bronze")
                output("points", 5)
            }
            rule {
                "country" eq null
                output("tier", "silver")
                output("points", 1)
            }
            rule {
                "country" ne "PT"
                "age" matches not(between(18..30))
                "segment" matches anyValue
                output("tier", "gold")
                output("points", 2.5)
            }
            if (policy == HitPolicy.PRIORITY || policy == HitPolicy.OUTPUT_ORDER) {
                outputPriority("tier", "gold", "silver", "bronze")
            }
            if (withDefault) {
                defaultOutput("tier" to "none", "points" to 0)
            }
            if (operator == null) {
                output { "${it["tier"]}:${it["points"]}" }
            } else {
                output(sum = ::addPoints, min = ::fewerPoints, max = ::morePoints, count = Int::toString) { it["points"]!! }
            }
        }

    /** The builder's output strategy, written as a Java user would: the same results as the DSL's functions. */
    private class Outputs(
        private val aggregated: Boolean,
    ) : OutputStrategy<String> {
        override fun transform(output: PraeceptaOutput): String =
            if (aggregated) output.values()["points"]!! else "${output.values()["tier"]}:${output.values()["points"]}"

        override fun sum(
            obj1: String,
            obj2: String,
        ): String = addPoints(obj1, obj2)

        override fun min(
            obj1: String,
            obj2: String,
        ): String = fewerPoints(obj1, obj2)

        override fun max(
            obj1: String,
            obj2: String,
        ): String = morePoints(obj1, obj2)

        override fun count(matches: Int): String = matches.toString()
    }

    companion object {
        private val JAVA_RULES =
            listOf(
                javaRule(1, mapOf("country" to "\"PT\"", "age" to "[18..65]"), "gold", "30"),
                javaRule(2, mapOf("country" to "\"PT\", \"ES\"", "segment" to "\"SMB\""), "silver", "20"),
                javaRule(3, mapOf("country" to "not(\"FR\")", "age" to ">= 65"), "bronze", "10.5"),
                javaRule(4, mapOf("age" to "< 18", "segment" to "\"RETAIL\", \"SMB\""), "bronze", "5"),
                javaRule(5, mapOf("country" to "null"), "silver", "1"),
                javaRule(6, mapOf("country" to "!= \"PT\"", "age" to "not([18..30])", "segment" to "-"), "gold", "2.5"),
            )

        private fun javaRule(
            id: Int,
            cells: Map<String, String>,
            tier: String,
            points: String,
        ) = Praeceptum(id, PraeceptaInput(cells), PraeceptaOutput(mapOf("tier" to tier, "points" to points)))

        @JvmStatic
        fun policies(): List<Arguments> {
            val tables =
                HitPolicy.entries.map { Arguments.of(it, null) } +
                    AggregationOperator.entries.map { Arguments.of(HitPolicy.COLLECT, it) }
            return listOf(false, true).flatMap { withDefault -> tables.map { Arguments.of(*it.get(), withDefault) } }
        }

        fun applicants(): List<Applicant> =
            listOf("PT", "ES", "FR", null).flatMap { country ->
                listOf(10, 18, 30, 31, 65, 70, null).flatMap { age ->
                    (Segment.entries + null).map { Applicant(country, age, it) }
                }
            }

        /** What an engine gives for an input: its results, or the class and message of what it threw. */
        fun <I : Any, O : Any> outcome(
            engine: PraeceptaEngine<I, O>,
            input: I,
        ): Any = runCatching { engine.evaluate(input) }.getOrElse { "${it.javaClass.name}: ${it.message}" }

        fun addPoints(
            a: String,
            b: String,
        ): String = BigDecimal(a).add(BigDecimal(b)).toPlainString()

        fun fewerPoints(
            a: String,
            b: String,
        ): String = BigDecimal(a).min(BigDecimal(b)).toPlainString()

        fun morePoints(
            a: String,
            b: String,
        ): String = BigDecimal(a).max(BigDecimal(b)).toPlainString()
    }
}
