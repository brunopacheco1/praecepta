/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.kotlin

import io.github.brunopacheco1.praecepta.engine.feel.FeelLiterals
import io.github.brunopacheco1.praecepta.engine.feel.YearsAndMonths
import io.github.brunopacheco1.praecepta.engine.feel.ZonedTime
import java.math.BigDecimal
import java.math.BigInteger
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.OffsetTime
import java.time.Period
import java.time.ZonedDateTime

/**
 * Writes Kotlin values as FEEL: as the literals that rules' cells compare with, and as the plain text that rules'
 * outputs hold.
 *
 * The values are those the engine's columns hold:
 * - a [String] (or [Char]), written as a quoted FEEL string with `\` and `"` escaped and line breaks and tabs as
 *   escape sequences (`"a \"b\""`), and an [Enum] constant as its name;
 * - a number ([Int], [Long], [Double], [BigDecimal]...), written as a decimal without an exponent (`0.1`, `1000`);
 *   a [Double] or [Float] as the decimal of its shortest text (`0.1`, not `0.1000000000000000055...`), and never
 *   NaN or infinite, which FEEL has no number for;
 * - a [Boolean];
 * - a [LocalDate], [LocalTime], [OffsetTime], [ZonedTime], [LocalDateTime], [OffsetDateTime], [ZonedDateTime],
 *   [Duration], [Period] (of years and months only) or [YearsAndMonths], written as FEEL's date and time literals
 *   (`date("2025-01-31")`, `duration("P1Y2M")`).
 */
public object Feel {
    /**
     * The FEEL literal of [value]: `"PT"`, `2.5`, `true`, `date("2025-01-31")`, `duration("PT2H")`, or `null`.
     *
     * @throws IllegalArgumentException if the value is of no type above, or a number that is not finite
     */
    public fun literal(value: Any?): String =
        when (value) {
            null -> "null"
            is String -> FeelLiterals.literal(value)
            is Char -> FeelLiterals.literal(value.toString())
            is Enum<*> -> FeelLiterals.literal(value.name)
            is Boolean -> value.toString()
            is Number -> number(value).toPlainString()
            else -> FeelLiterals.literal(temporal(value))
        }

    /**
     * The plain text of [value], as a rule's output and a default output hold it: a string as it is, unquoted, an
     * [Enum] constant's name, a number as a decimal (`0.1`), and dates, times and durations in their ISO form, as
     * the engine writes them (`2025-01-31`, `P1Y2M`); null for null.
     *
     * @throws IllegalArgumentException as [literal] does
     */
    public fun text(value: Any?): String? =
        when (value) {
            null -> null
            is String -> value
            is Char -> value.toString()
            is Enum<*> -> value.name
            is Boolean -> value.toString()
            is Number -> number(value).toPlainString()
            else -> FeelLiterals.text(temporal(value))
        }

    /** A number as the exact decimal FEEL compares. */
    private fun number(value: Number): BigDecimal =
        when (value) {
            is BigDecimal -> value
            is BigInteger -> BigDecimal(value)
            is Double -> finite(value.isFinite(), value)
            is Float -> finite(value.isFinite(), value)
            is Byte, is Short, is Int, is Long -> BigDecimal.valueOf(value.toLong())
            else -> BigDecimal(value.toString())
        }

    private fun finite(
        finite: Boolean,
        value: Number,
    ): BigDecimal {
        require(finite) { "$value is not a FEEL number: FEEL has no NaN or infinity" }
        return BigDecimal(value.toString())
    }

    /** A date, time or duration as the engine's literals take it. */
    private fun temporal(value: Any): Any =
        when (value) {
            is LocalDate, is LocalTime, is OffsetTime, is ZonedTime, is LocalDateTime, is ZonedDateTime, is Duration,
            is YearsAndMonths,
            -> value

            is OffsetDateTime -> value.toZonedDateTime()

            is Period -> YearsAndMonths.of(value)

            else -> throw IllegalArgumentException("${value.javaClass.name} is not a value of a FEEL column type: $value")
        }
}
