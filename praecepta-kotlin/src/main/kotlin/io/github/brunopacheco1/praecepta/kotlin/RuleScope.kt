/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.kotlin

import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput
import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum

/**
 * One rule of a table, in [EngineScope.rule]: a cell per column it tests, and its outputs.
 *
 * ```
 * rule {
 *     "country" oneOf listOf("PT", "ES")
 *     "age" between 18..65
 *     "segment" matches not(eq("SMB"))
 *     output("tier", "gold")
 * }
 * ```
 *
 * A cell is FEEL unary tests, written from values ([FeelTests], [Feel.literal]); a column without one matches any
 * value, as `-` does. Each column takes one cell: list several tests in it with [UnaryTest.or].
 */
@PraeceptaDsl
public class RuleScope internal constructor() : FeelTests {
    private val cells = LinkedHashMap<String, String>()
    private val values = LinkedHashMap<String, String?>()
    private val references = LinkedHashMap<String, String>()
    private val expressions = LinkedHashMap<String, String>()

    /**
     * The column's cell: `"age" matches (lt(18) or ge(65))`.
     *
     * @throws IllegalArgumentException if the rule has a cell for the column already
     */
    public infix fun String.matches(test: UnaryTest) {
        require(cells.putIfAbsent(this, test.text) == null) { "The rule has two cells for column '$this'" }
    }

    /** The column holds the value, or is missing for null: `"country" eq "PT"`. */
    public infix fun String.eq(value: Any?): Unit = matches(FeelTests.eq(value))

    /** The column holds anything but the value, or is not missing for null: `"country" ne "FR"`. */
    public infix fun String.ne(value: Any?): Unit = matches(FeelTests.ne(value))

    /** The column is less than the value: `"age" lt 18`. */
    public infix fun String.lt(value: Any): Unit = matches(FeelTests.lt(value))

    /** The column is less than the value or equal to it: `"age" le 17`. */
    public infix fun String.le(value: Any): Unit = matches(FeelTests.le(value))

    /** The column is greater than the value: `"age" gt 65`. */
    public infix fun String.gt(value: Any): Unit = matches(FeelTests.gt(value))

    /** The column is greater than the value or equal to it: `"age" ge 18`. */
    public infix fun String.ge(value: Any): Unit = matches(FeelTests.ge(value))

    /** The column is in the range, both ends included: `"age" between 18..65`. See [FeelTests.between]. */
    public infix fun <T : Comparable<T>> String.between(range: ClosedRange<T>): Unit = matches(FeelTests.between(range))

    /** The column holds one of the values: `"country" oneOf listOf("PT", "ES")`. */
    public infix fun String.oneOf(values: Iterable<Any?>): Unit = matches(FeelTests.oneOf(values))

    /** The column holds none of the values: `"country" noneOf listOf("FR", "DE")`, which is `not("FR", "DE")`. */
    public infix fun String.noneOf(values: Iterable<Any?>): Unit = matches(FeelTests.not(FeelTests.oneOf(values)))

    /**
     * An output's value, as plain text ([Feel.text]): `output("tier", "gold")`, `output("discount", 0.1)`; null
     * for a missing value.
     */
    public fun output(
        name: String,
        value: Any?,
    ) {
        values[name] = Feel.text(value)
    }

    /** An output that gives the value of an input: `outputFrom("country", "country")`. */
    public fun outputFrom(
        name: String,
        input: String,
    ) {
        references[name] = input
    }

    /** An output computed with a FEEL expression over the inputs: `outputExpression("limit", "income * 3")`. */
    public fun outputExpression(
        name: String,
        expression: String,
    ) {
        expressions[name] = expression
    }

    internal fun build(id: Int): Praeceptum {
        val outputs = values.keys + references.keys + expressions.keys
        require(outputs.size == values.size + references.size + expressions.size) {
            "Rule $id gives an output twice: ${values.keys}, ${references.keys}, ${expressions.keys}"
        }
        // javac leaves the @Nullable of a record component off the parameters of its compact constructor, so Kotlin
        // reads PraeceptaOutput's canonical constructor as taking no missing value, although the record holds them
        @Suppress("UNCHECKED_CAST")
        val texts = LinkedHashMap(values) as Map<String, String>
        return Praeceptum(id, PraeceptaInput(LinkedHashMap(cells)), PraeceptaOutput(texts, references, expressions))
    }
}
