// SPDX-FileCopyrightText: Bruno Pacheco
//
// SPDX-License-Identifier: Apache-2.0
//
// Compiled by KotlinNullnessTest (#104) against the engine and generated classes: the lines Kotlin must accept, in a file
// of their own, as errors may hide warnings.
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
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression
import io.github.brunopacheco1.praecepta.engine.feel.FeelRange
import java.io.InputStream


// What may be null takes null.
fun missingInputs(): DiscountInput = DiscountInput(null, null, null)
fun missingInputData(): PricingInput = PricingInput(null)
fun missingValues(): PraeceptaEngine.Builder<String, String> = PraeceptaEngine.builder<String, String>().input("c") { null }
fun onlyTable(dmn: InputStream): DecisionTable = DmnReader.read(dmn, null)
fun withoutErrors(): Any? = FeelExpression.parse("x").evaluate({ null }, null)
fun withoutValueList(): DecisionTable.InputColumn = DecisionTable.InputColumn("c", ColumnType.STRING, null)
fun nullable(decision: TypedDecision<PricingInput, PricingOutput?>): TypedDecision<PricingInput, PricingOutput?> = decision

// What is never null is not nullable: checking it for null is a warning, and null is no value of it.
fun outputs(engine: PraeceptaEngine<String, String>): Boolean = engine.evaluate("x") == null // WARNING
fun tableReport(engine: PraeceptaEngine<String, String>): Boolean = engine.validationReport() == null // WARNING
fun decisions(graph: DecisionGraph): Boolean = graph.decisions() == null // WARNING
fun parsed(): Boolean = FeelExpression.parse("1") == null // WARNING
fun discount(input: DiscountInput): Boolean = Discount.evaluate(input) == null // WARNING
fun typedName(): Boolean = Pricing.decision().name() == null // WARNING
