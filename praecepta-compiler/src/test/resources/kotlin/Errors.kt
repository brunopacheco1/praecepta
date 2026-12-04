// SPDX-FileCopyrightText: Bruno Pacheco
//
// SPDX-License-Identifier: Apache-2.0
//
// Compiled by KotlinNullnessTest (#104) against the engine and generated classes: the lines Kotlin must reject.
// A line marked ERROR or WARNING must get that diagnostic from the Kotlin compiler, and every other line none. A
// platform type (String!), which Kotlin gives a Java type whose nullness it does not know, gets neither, so the test
// fails when an annotation is lost.
package com.acme.app

import com.acme.typed.Discount
import com.acme.typed.DiscountInput
import com.acme.typed.DiscountOutput
import com.acme.typed.Pricing
import com.acme.typed.PricingInput
import com.acme.typed.PricingOutput
import io.github.brunopacheco1.praecepta.engine.DecisionGraph
import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine
import io.github.brunopacheco1.praecepta.engine.TypedDecision
import io.github.brunopacheco1.praecepta.engine.ValidationReport
import io.github.brunopacheco1.praecepta.engine.beans.AggregationOperator
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression
import io.github.brunopacheco1.praecepta.engine.feel.FeelRange
import java.io.InputStream


// What a record's canonical constructor takes may hold null where the record says so: no diagnostic. javac drops a
// type argument's @Nullable from a compact constructor's parameters, so these records declare theirs in full (#106).
fun missingOutput(): PraeceptaOutput = PraeceptaOutput(mapOf("tier" to null), mapOf(), mapOf())
fun missingExample(): ValidationReport.Issue =
    ValidationReport.Issue(ValidationReport.Kind.GAP, listOf(1), null, mapOf("age" to null))

// What may be null is nullable: taking it as non-null is an error.
fun decisionValue(graph: DecisionGraph): Any = graph.evaluate("d", mapOf<String, Any?>()) // ERROR
fun outcomeValue(graph: DecisionGraph): Any = graph.evaluateWithErrors("d", mapOf<String, Any?>()).value() // ERROR
fun feelValue(): Any = FeelExpression.parse("1").evaluate { null } // ERROR
fun rangeStart(range: FeelRange): Any = range.start() // ERROR
fun severity(): ValidationReport.Severity = ValidationReport.Severity.failOn("NONE") // ERROR
fun failedReport(failure: InvalidDecisionTableException): ValidationReport = failure.report // ERROR
fun issueDetail(issue: ValidationReport.Issue): String = issue.detail() // ERROR
fun aggregation(table: DecisionTable): AggregationOperator = table.aggregation() // ERROR
fun defaultValue(column: DecisionTable.OutputColumn): String = column.defaultValue() // ERROR
fun tier(output: DiscountOutput): String = output.tier() // ERROR
fun country(input: DiscountInput): DiscountInput.Country = input.country() // ERROR
fun pricing(input: PricingInput): PricingOutput = Pricing.evaluate(input) // ERROR
fun typedValue(input: PricingInput): PricingOutput = Pricing.decision().evaluate(input) // ERROR

// What is never null takes no null.
fun noStream(): DecisionTable = DmnReader.read(null) // ERROR
fun noTable(): PraeceptaEngine.Builder<String, String> = PraeceptaEngine.builder<String, String>().table(null) // ERROR
