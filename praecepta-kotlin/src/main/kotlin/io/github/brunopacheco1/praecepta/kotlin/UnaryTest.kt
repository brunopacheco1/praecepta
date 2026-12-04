/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.kotlin

/**
 * The text of a rule's cell: FEEL unary tests, such as `"PT", "ES"`, `>= 18` or `[18..65)`, which the engine parses
 * by the column's type. Made by the functions of [FeelTests], which write their values as FEEL literals ([Feel]).
 *
 * @property text the unary tests, as the engine reads them
 */
public class UnaryTest internal constructor(
    public val text: String,
    /** Whether this test can be listed with others, inside `not(...)` too. */
    internal val positive: Boolean,
) {
    /**
     * A test that holds when this one or [other] does: `< 18, >= 65`. Neither may be a negation ([FeelTests.not]) or
     * any value ([FeelTests.anyValue]), which FEEL does not list among other tests.
     *
     * @throws IllegalArgumentException if either is
     */
    public infix fun or(other: UnaryTest): UnaryTest {
        require(positive && other.positive) { "'$text' and '${other.text}' cannot be listed together: not(...) and - stand alone" }
        return UnaryTest("$text, ${other.text}", true)
    }

    /** Whether [other] is a test of the same text. */
    override fun equals(other: Any?): Boolean = other is UnaryTest && other.text == text

    /** The text's hash code. */
    override fun hashCode(): Int = text.hashCode()

    /** The unary tests' text. */
    override fun toString(): String = text
}
