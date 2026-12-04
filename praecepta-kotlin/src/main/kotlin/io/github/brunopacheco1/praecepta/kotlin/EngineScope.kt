/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.kotlin

import io.github.brunopacheco1.praecepta.engine.OutputStrategy
import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity
import io.github.brunopacheco1.praecepta.engine.beans.AggregationOperator
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput
import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum
import io.github.brunopacheco1.praecepta.engine.feel.ZonedTime
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetTime
import java.time.Period
import java.time.ZonedDateTime

/**
 * Builds a [PraeceptaEngine] with the engine's builder ([PraeceptaEngine.builder]), configured by [block]:
 *
 * ```
 * val engine = praeceptaEngine<Customer, String> {
 *     hitPolicy = HitPolicy.FIRST
 *     input("country") { it.country }
 *     numberInput("age") { it.age }
 *     rule {
 *         "country" eq "PT"
 *         "age" between 18..65
 *         output("tier", "gold")
 *     }
 *     rule { output("tier", "standard") }
 *     output { it["tier"] ?: "none" }
 * }
 * ```
 *
 * The engine is the builder's: the DSL adds no behaviour, and [EngineScope] says which builder method each of its
 * functions calls.
 *
 * @throws IllegalStateException as [PraeceptaEngine.Builder.build] does: if the hit policy or the output is missing,
 *         or two settings conflict
 * @throws io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException if the table is invalid,
 *         or its validation report has an issue at the [EngineScope.failOn] severity
 */
public fun <I : Any, O : Any> praeceptaEngine(block: EngineScope<I, O>.() -> Unit): PraeceptaEngine<I, O> =
    EngineScope<I, O>().apply(block).build()

/**
 * The settings of an engine, in [praeceptaEngine]: its hit policy, how each input column is read, its rules, and how
 * a rule's outputs become an [O].
 *
 * @param I the input type
 * @param O the output type
 */
@PraeceptaDsl
public class EngineScope<I : Any, O : Any> internal constructor() : FeelTests {
    private val builder = PraeceptaEngine.builder<I, O>()
    private val rules = ArrayList<Praeceptum>()
    private var table: DecisionTable? = null

    /** The hit policy ([PraeceptaEngine.Builder.hitPolicy]): required, unless a [table] gives it. */
    public var hitPolicy: HitPolicy? = null

    /** The aggregation of a [HitPolicy.COLLECT] table's outputs ([PraeceptaEngine.Builder.aggregation]); none if null. */
    public var aggregation: AggregationOperator? = null

    /** Building fails if the validation report has an issue this severe ([PraeceptaEngine.Builder.failOn]); never if null. */
    public var failOn: Severity? = null

    /** Whether building logs the validation report ([PraeceptaEngine.Builder.logValidationReport]); true by default. */
    public var logValidationReport: Boolean = true

    /**
     * A decision table, such as one `DmnReader` read ([PraeceptaEngine.Builder.table]): its hit policy, aggregation,
     * rules, input values, output priorities and default output. [hitPolicy] and [aggregation], if set, take the
     * place of the table's; its rules cannot be added to with [rule] or [rules].
     */
    public fun table(table: DecisionTable) {
        this.table = table
    }

    /** Binds a string column ([PraeceptaEngine.Builder.input]); a null or blank value is missing. */
    public fun input(
        column: String,
        extractor: (I) -> String?,
    ) {
        builder.input(column) { extractor(it) }
    }

    /** Binds a number column, compared as exact decimals ([PraeceptaEngine.Builder.numberInput]). */
    public fun numberInput(
        column: String,
        extractor: (I) -> Number?,
    ) {
        builder.numberInput(column) { extractor(it) }
    }

    /** Binds a date column ([PraeceptaEngine.Builder.dateInput]). */
    public fun dateInput(
        column: String,
        extractor: (I) -> LocalDate?,
    ) {
        builder.dateInput(column) { extractor(it) }
    }

    /** Binds a boolean column ([PraeceptaEngine.Builder.booleanInput]). */
    public fun booleanInput(
        column: String,
        extractor: (I) -> Boolean?,
    ) {
        builder.booleanInput(column) { extractor(it) }
    }

    /** Binds a time column to times without a zone ([PraeceptaEngine.Builder.timeInput]). */
    public fun timeInput(
        column: String,
        extractor: (I) -> LocalTime?,
    ) {
        builder.timeInput(column) { extractor(it) }
    }

    /** Binds a time column to times with an offset, compared by instant ([PraeceptaEngine.Builder.offsetTimeInput]). */
    public fun offsetTimeInput(
        column: String,
        extractor: (I) -> OffsetTime?,
    ) {
        builder.offsetTimeInput(column) { extractor(it) }
    }

    /** Binds a time column to times with a zone id ([PraeceptaEngine.Builder.zonedTimeInput]). */
    public fun zonedTimeInput(
        column: String,
        extractor: (I) -> ZonedTime?,
    ) {
        builder.zonedTimeInput(column) { extractor(it) }
    }

    /** Binds a date and time column to date-times without a zone ([PraeceptaEngine.Builder.dateTimeInput]). */
    public fun dateTimeInput(
        column: String,
        extractor: (I) -> LocalDateTime?,
    ) {
        builder.dateTimeInput(column) { extractor(it) }
    }

    /**
     * Binds a date and time column to date-times with an offset or a zone id, compared by instant
     * ([PraeceptaEngine.Builder.zonedDateTimeInput]).
     */
    public fun zonedDateTimeInput(
        column: String,
        extractor: (I) -> ZonedDateTime?,
    ) {
        builder.zonedDateTimeInput(column) { extractor(it) }
    }

    /** Binds a days and time duration column ([PraeceptaEngine.Builder.durationInput]). */
    public fun durationInput(
        column: String,
        extractor: (I) -> Duration?,
    ) {
        builder.durationInput(column) { extractor(it) }
    }

    /** Binds a years and months duration column ([PraeceptaEngine.Builder.periodInput]). */
    public fun periodInput(
        column: String,
        extractor: (I) -> Period?,
    ) {
        builder.periodInput(column) { extractor(it) }
    }

    /**
     * Binds a string column to an enum, each constant standing for its name ([PraeceptaEngine.Builder.enumInput]):
     * `enumInput<Segment>("segment") { it.segment }`. The constants are the column's input values.
     */
    public inline fun <reified E : Enum<E>> enumInput(
        column: String,
        noinline extractor: (I) -> E?,
    ): Unit = enumInput(column, E::class.java, { it.name }, extractor)

    /**
     * Binds a string column to an enum, each constant standing for [value]'s text:
     * `enumInput<Segment>("segment", { it.code }) { it.segment }`.
     */
    public inline fun <reified E : Enum<E>> enumInput(
        column: String,
        noinline value: (E) -> String,
        noinline extractor: (I) -> E?,
    ): Unit = enumInput(column, E::class.java, value, extractor)

    /** [enumInput] with the enum's class given rather than inferred. */
    public fun <E : Enum<E>> enumInput(
        column: String,
        type: Class<E>,
        value: (E) -> String,
        extractor: (I) -> E?,
    ) {
        builder.enumInput(column, type, { value(it) }) { extractor(it) }
    }

    /**
     * Binds a column of lists of strings, whose cells hold when an element passes them
     * ([PraeceptaEngine.Builder.listInput]).
     */
    public fun listInput(
        column: String,
        extractor: (I) -> Collection<String?>?,
    ) {
        builder.listInput(column) { extractor(it) }
    }

    /**
     * Binds a column of lists of [elementType]'s values, given as its typed getters give them
     * ([PraeceptaEngine.Builder.listInput]).
     */
    public fun listInput(
        column: String,
        elementType: ColumnType,
        extractor: (I) -> Collection<*>?,
    ) {
        builder.listInput(column, elementType) { extractor(it) }
    }

    /**
     * Reads every column from a map of text instead of binding each ([PraeceptaEngine.Builder.inputs]): slower, and
     * a column is a string column unless [columnType] says otherwise.
     */
    public fun inputs(strategy: (I) -> Map<String, String?>) {
        builder.inputs { PraeceptaInput(strategy(it)) }
    }

    /** With [inputs]: the column's type ([PraeceptaEngine.Builder.columnType]). */
    public fun columnType(
        column: String,
        type: ColumnType,
    ) {
        builder.columnType(column, type)
    }

    /** With [inputs]: the column holds lists of [elementType]'s values ([PraeceptaEngine.Builder.listColumnType]). */
    public fun listColumnType(
        column: String,
        elementType: ColumnType,
    ) {
        builder.listColumnType(column, elementType)
    }

    /**
     * The values the column accepts, as unary tests ([PraeceptaEngine.Builder.allowedValues]):
     * `allowedValues("age", interval(0, 150))`.
     */
    public fun allowedValues(
        column: String,
        tests: UnaryTest,
    ) {
        builder.allowedValues(column, tests.text)
    }

    /** The values a string column accepts: `allowedValues("country", listOf("PT", "ES"))`. */
    public fun allowedValues(
        column: String,
        values: List<String>,
    ) {
        builder.allowedValues(column, values)
    }

    /**
     * For [HitPolicy.PRIORITY] and [HitPolicy.OUTPUT_ORDER]: the output's values, highest priority first
     * ([PraeceptaEngine.Builder.outputPriority]).
     */
    public fun outputPriority(
        output: String,
        vararg valuesHighestFirst: String,
    ) {
        builder.outputPriority(output, valuesHighestFirst.asList())
    }

    /**
     * The output when no rule matches ([PraeceptaEngine.Builder.defaultOutput]), its values written as plain text
     * ([Feel.text]): `defaultOutput("tier" to "none")`.
     */
    public fun defaultOutput(vararg values: Pair<String, Any?>) {
        builder.defaultOutput(PraeceptaOutput(values.associate { (name, value) -> name to Feel.text(value) }))
    }

    /**
     * Adds a rule, after those added before it. Its identifier, which the validation report and violation messages
     * name, is [id], or else its position among the rules, from 1.
     */
    public fun rule(
        id: Int? = null,
        block: RuleScope.() -> Unit,
    ) {
        rules += RuleScope().apply(block).build(id ?: (rules.size + 1))
    }

    /** Adds rules made elsewhere, such as those a loader read, after those added before them. */
    public fun rules(rules: Iterable<Praeceptum>) {
        this.rules += rules
    }

    /**
     * Converts a rule's outputs to an [O] with [transform] ([PraeceptaEngine.Builder.output]): `output { it["tier"] }`.
     * A [HitPolicy.COLLECT] table's [aggregation] combines the outputs with [sum], [min] or [max], or makes one from
     * the number of rules that matched with [count]; the one it needs is required.
     */
    public fun output(
        sum: ((O, O) -> O)? = null,
        min: ((O, O) -> O)? = null,
        max: ((O, O) -> O)? = null,
        count: ((Int) -> O)? = null,
        transform: (PraeceptaOutput) -> O,
    ) {
        builder.output(LambdaOutputs(transform, Aggregations(sum, min, max, count)))
    }

    /** Converts a rule's outputs with an [OutputStrategy] ([PraeceptaEngine.Builder.output]). */
    public fun output(strategy: OutputStrategy<O>) {
        builder.output(strategy)
    }

    internal fun build(): PraeceptaEngine<I, O> {
        val decisionTable = table
        if (decisionTable != null) {
            check(rules.isEmpty()) { "The rules come from the table, or from rule { } and rules(...), not from both" }
            builder.table(decisionTable)
        } else {
            builder.rules(rules)
        }
        hitPolicy?.let(builder::hitPolicy)
        aggregation?.let(builder::aggregation)
        failOn?.let(builder::failOn)
        builder.logValidationReport(logValidationReport)
        return builder.build()
    }
}

/** The functions that combine outputs for [EngineScope.aggregation]; null for one not given. */
private class Aggregations<O>(
    val sum: ((O, O) -> O)?,
    val min: ((O, O) -> O)?,
    val max: ((O, O) -> O)?,
    val count: ((Int) -> O)?,
)

/** An [OutputStrategy] of the functions given to [EngineScope.output]. */
private class LambdaOutputs<O : Any>(
    private val convert: (PraeceptaOutput) -> O,
    private val aggregations: Aggregations<O>,
) : OutputStrategy<O> {
    override fun transform(output: PraeceptaOutput): O = convert(output)

    override fun sum(
        obj1: O,
        obj2: O,
    ): O = given(aggregations.sum, "sum")(obj1, obj2)

    override fun min(
        obj1: O,
        obj2: O,
    ): O = given(aggregations.min, "min")(obj1, obj2)

    override fun max(
        obj1: O,
        obj2: O,
    ): O = given(aggregations.max, "max")(obj1, obj2)

    override fun count(matches: Int): O = given(aggregations.count, "count")(matches)

    private fun <F : Any> given(
        function: F?,
        name: String,
    ): F = function ?: throw UnsupportedOperationException("The aggregation needs output($name = ...) { ... }")
}

/** The output's value, as plain text; null if it is missing: `output { it["tier"] }`. */
public operator fun PraeceptaOutput.get(name: String): String? = values[name]
