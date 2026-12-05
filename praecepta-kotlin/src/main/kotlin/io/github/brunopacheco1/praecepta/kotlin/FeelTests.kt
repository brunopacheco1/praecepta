/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.kotlin

/**
 * Makes the unary tests of a rule's cells from values, writing each value as a FEEL literal ([Feel.literal]):
 * `eq("PT")` is `"PT"`, `ge(18)` is `>= 18`, `between(18..65)` is `[18..65]`.
 *
 * In a [rule][EngineScope.rule] they are at hand, and most are infix functions on the column's name too
 * (`"age" ge 18`); elsewhere they are [FeelTests.Companion]'s: `FeelTests.ge(18)`.
 */
public interface FeelTests {
    /** The value itself (`"PT"`, `18`), or a missing value for null (`null`). */
    public fun eq(value: Any?): UnaryTest = UnaryTest(Feel.literal(value), true)

    /** Anything but the value (`!= "PT"`), or anything but a missing value for null (`!= null`). */
    public fun ne(value: Any?): UnaryTest = UnaryTest("!= ${Feel.literal(value)}", true)

    /** Less than the value: `< 18`. */
    public fun lt(value: Any): UnaryTest = UnaryTest("< ${Feel.literal(value)}", true)

    /** Less than the value or equal to it: `<= 18`. */
    public fun le(value: Any): UnaryTest = UnaryTest("<= ${Feel.literal(value)}", true)

    /** Greater than the value: `> 18`. */
    public fun gt(value: Any): UnaryTest = UnaryTest("> ${Feel.literal(value)}", true)

    /** Greater than the value or equal to it: `>= 18`. */
    public fun ge(value: Any): UnaryTest = UnaryTest(">= ${Feel.literal(value)}", true)

    /**
     * From the range's start to its end, both included: `18..65` is `[18..65]`. An [IntRange] is no different
     * from a range of numbers: `18..<65` and `18 until 65` are `18..64`, so `[18..64]`, which 64.5 is not in; for an
     * end left out, use [interval]: `interval(18, 65, endIncluded = false)` is `[18..65)`.
     */
    public fun <T : Comparable<T>> between(range: ClosedRange<T>): UnaryTest = interval(range.start, range.endInclusive)

    /**
     * From [start] to [end], each included or not: `interval(18, 65, endIncluded = false)` is `[18..65)`.
     */
    public fun interval(
        start: Any,
        end: Any,
        startIncluded: Boolean = true,
        endIncluded: Boolean = true,
    ): UnaryTest {
        val open = if (startIncluded) "[" else "("
        val close = if (endIncluded) "]" else ")"
        return UnaryTest("$open${Feel.literal(start)}..${Feel.literal(end)}$close", true)
    }

    /**
     * Any of the values: `oneOf(listOf("PT", "ES"))` is `"PT", "ES"`.
     *
     * @throws IllegalArgumentException if there are none
     */
    public fun oneOf(values: Iterable<Any?>): UnaryTest {
        val literals = values.map(Feel::literal)
        require(literals.isNotEmpty()) { "oneOf needs at least one value" }
        return UnaryTest(literals.joinToString(", "), true)
    }

    /** Any of the values: `oneOf("PT", "ES")` is `"PT", "ES"`. */
    public fun oneOf(vararg values: Any?): UnaryTest = oneOf(values.asList())

    /**
     * None of the tests: `not(eq("FR"))` is `not("FR")`, and `not(oneOf("FR", "DE"))` is `not("FR", "DE")`.
     *
     * @throws IllegalArgumentException if there are none, or one is itself a negation or any value
     */
    public fun not(vararg tests: UnaryTest): UnaryTest {
        require(tests.isNotEmpty()) { "not needs at least one test" }
        require(tests.all { it.positive }) { "not(...) takes tests, not a negation or -: ${tests.joinToString()}" }
        return UnaryTest("not(${tests.joinToString(", ") { it.text }})", false)
    }

    /** Any value, a missing one too: `-`, the same as no cell for the column. */
    public val anyValue: UnaryTest get() = UnaryTest("-", false)

    /**
     * Unary tests written as text, as the engine reads them: `feel("[18..65), > 100")`. Nothing is quoted or escaped:
     * a string in it is written as FEEL writes one (`"PT"`).
     */
    public fun feel(unaryTests: String): UnaryTest {
        val text = unaryTests.trim()
        return UnaryTest(text, text.isNotEmpty() && text != "-" && !NEGATION.containsMatchIn(text))
    }

    /** The tests outside a rule, as in `allowedValues("age", FeelTests.interval(0, 150))`. */
    public companion object : FeelTests
}

/** A negation's start, `not(` or `not (`, which [FeelTests.feel] keeps out of lists. */
private val NEGATION = Regex("""^not\s*\(""")
