/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.kotlin

import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy
import io.github.brunopacheco1.praecepta.engine.feel.YearsAndMonths
import io.github.brunopacheco1.praecepta.engine.feel.ZonedTime
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.math.BigDecimal
import java.math.BigInteger
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.OffsetTime
import java.time.Period
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** The FEEL text the helpers write: literals, quoting and escaping, and the unary tests made of them. */
class FeelTextTest : FeelTests {
    @Test
    fun `strings are quoted, with quotes, backslashes and line breaks escaped`() {
        assertThat(Feel.literal("PT")).isEqualTo("\"PT\"")
        assertThat(Feel.literal("")).isEqualTo("\"\"")
        assertThat(Feel.literal("say \"hi\"")).isEqualTo("\"say \\\"hi\\\"\"")
        assertThat(Feel.literal("C:\\temp")).isEqualTo("\"C:\\\\temp\"")
        assertThat(Feel.literal("a\nb\tc\rd")).isEqualTo("\"a\\nb\\tc\\rd\"")
        assertThat(Feel.literal("- , not(\"x\")")).isEqualTo("\"- , not(\\\"x\\\")\"")
        assertThat(Feel.literal('x')).isEqualTo("\"x\"")
        assertThat(Feel.literal(HitPolicy.FIRST)).isEqualTo("\"FIRST\"")
    }

    @Test
    fun `numbers are exact decimals without an exponent`() {
        assertThat(Feel.literal(18)).isEqualTo("18")
        assertThat(Feel.literal(-5L)).isEqualTo("-5")
        assertThat(Feel.literal(0.1)).isEqualTo("0.1")
        assertThat(Feel.literal(2.5f)).isEqualTo("2.5")
        assertThat(Feel.literal(1e20)).isEqualTo("100000000000000000000")
        assertThat(Feel.literal(BigDecimal("1E+3"))).isEqualTo("1000")
        assertThat(Feel.literal(BigInteger.TEN.pow(30))).isEqualTo("1" + "0".repeat(30))
        assertThat(Feel.literal(3.toShort())).isEqualTo("3")
        assertThat(
            Feel.literal(
                java.util.concurrent.atomic
                    .AtomicInteger(7),
            ),
        ).isEqualTo("7")
    }

    @ParameterizedTest
    @ValueSource(doubles = [Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY])
    fun `numbers FEEL has not are refused`(value: Double) {
        assertThatThrownBy { Feel.literal(value) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { Feel.literal(value.toFloat()) }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `booleans, null, dates, times and durations are FEEL literals`() {
        val paris = ZoneId.of("Europe/Paris")
        assertThat(Feel.literal(true)).isEqualTo("true")
        assertThat(Feel.literal(null)).isEqualTo("null")
        assertThat(Feel.literal(LocalDate.of(2025, 1, 31))).isEqualTo("date(\"2025-01-31\")")
        assertThat(Feel.literal(LocalTime.of(8, 30))).isEqualTo("time(\"08:30:00\")")
        assertThat(Feel.literal(OffsetTime.of(8, 30, 0, 0, ZoneOffset.ofHours(1)))).isEqualTo("time(\"08:30:00+01:00\")")
        assertThat(Feel.literal(ZonedTime(LocalTime.of(8, 30), paris))).isEqualTo("time(\"08:30:00@Europe/Paris\")")
        assertThat(Feel.literal(LocalDateTime.of(2025, 1, 31, 8, 30))).isEqualTo("date and time(\"2025-01-31T08:30:00\")")
        assertThat(Feel.literal(ZonedDateTime.of(2025, 1, 31, 8, 30, 0, 0, paris)))
            .isEqualTo("date and time(\"2025-01-31T08:30:00@Europe/Paris\")")
        assertThat(Feel.literal(OffsetDateTime.of(2025, 1, 31, 8, 30, 0, 0, ZoneOffset.UTC)))
            .isEqualTo("date and time(\"2025-01-31T08:30:00Z\")")
        assertThat(Feel.literal(Duration.ofMinutes(90))).isEqualTo("duration(\"PT1H30M\")")
        assertThat(Feel.literal(Period.of(1, 2, 0))).isEqualTo("duration(\"P1Y2M\")")
        assertThat(Feel.literal(YearsAndMonths(14))).isEqualTo("duration(\"P1Y2M\")")
    }

    @Test
    fun `values of no column type are refused`() {
        assertThatThrownBy { Feel.literal(listOf(1)) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("not a value of a FEEL column type")
        assertThatThrownBy { Feel.literal(Period.ofDays(3)) }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `outputs are plain text`() {
        assertThat(Feel.text("say \"hi\"")).isEqualTo("say \"hi\"")
        assertThat(Feel.text(null)).isNull()
        assertThat(Feel.text('x')).isEqualTo("x")
        assertThat(Feel.text(HitPolicy.UNIQUE)).isEqualTo("UNIQUE")
        assertThat(Feel.text(false)).isEqualTo("false")
        assertThat(Feel.text(0.1)).isEqualTo("0.1")
        assertThat(Feel.text(LocalDate.of(2025, 1, 31))).isEqualTo("2025-01-31")
        assertThat(Feel.text(Period.ofMonths(14))).isEqualTo("P1Y2M")
        assertThat(Feel.text(Duration.ofDays(1))).isEqualTo("P1D")
    }

    @Test
    fun `comparisons and equality`() {
        assertThat(eq("PT").text).isEqualTo("\"PT\"")
        assertThat(eq(null).text).isEqualTo("null")
        assertThat(ne("PT").text).isEqualTo("!= \"PT\"")
        assertThat(ne(null).text).isEqualTo("!= null")
        assertThat(lt(18).text).isEqualTo("< 18")
        assertThat(le(-1.5).text).isEqualTo("<= -1.5")
        assertThat(gt("N").text).isEqualTo("> \"N\"")
        assertThat(ge(LocalDate.of(2025, 1, 1)).text).isEqualTo(">= date(\"2025-01-01\")")
    }

    @Test
    fun `ranges and intervals`() {
        assertThat(between(18..65).text).isEqualTo("[18..65]")
        assertThat(between(0.5..1.5).text).isEqualTo("[0.5..1.5]")
        assertThat(between(LocalDate.of(2025, 1, 1)..LocalDate.of(2025, 12, 31)).text)
            .isEqualTo("[date(\"2025-01-01\")..date(\"2025-12-31\")]")
        assertThat(between("a".."m").text).isEqualTo("[\"a\"..\"m\"]")
        assertThat(interval(18, 65, endIncluded = false).text).isEqualTo("[18..65)")
        assertThat(interval(0, 1, startIncluded = false).text).isEqualTo("(0..1]")
    }

    @Test
    fun `lists, negations and any value`() {
        assertThat(oneOf("PT", "ES").text).isEqualTo("\"PT\", \"ES\"")
        assertThat(oneOf(listOf("PT", null)).text).isEqualTo("\"PT\", null")
        assertThat((lt(18) or ge(65)).text).isEqualTo("< 18, >= 65")
        assertThat(not(eq("FR")).text).isEqualTo("not(\"FR\")")
        assertThat(not(oneOf("FR", "DE"), between(1..2)).text).isEqualTo("not(\"FR\", \"DE\", [1..2])")
        assertThat(anyValue.text).isEqualTo("-")
        assertThat(feel(" [18..65), > 100 ").text).isEqualTo("[18..65), > 100")
        assertThat(feel("x")).isEqualTo(feel("x")).hasSameHashCodeAs(feel("x")).hasToString("x")
        assertThat(feel("x")).isNotEqualTo("x")
    }

    @Test
    fun `tests that stand alone are not listed`() {
        assertThatThrownBy { not(eq("FR")) or eq("DE") }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { eq("DE") or anyValue }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { eq("DE") or feel("not (\"FR\")") }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { eq("DE") or feel("") }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { not(not(eq("FR"))) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { not() }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { oneOf(emptyList()) }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `an escaped string matches the input it was written from`() {
        val tricky = listOf("say \"hi\"", "C:\\temp\\", "two\nlines", "a, b", "not(\"x\")", "-", " padded ")
        val engine =
            praeceptaEngine<String, String> {
                hitPolicy = HitPolicy.FIRST
                logValidationReport = false
                input("text") { it }
                tricky.forEachIndexed { index, text ->
                    rule {
                        "text" eq text
                        output("index", index)
                    }
                }
                output { it["index"]!! }
            }

        tricky.forEachIndexed { index, text ->
            assertThat(engine.evaluate(text)).describedAs(text).containsExactly(index.toString())
        }
    }

    @Test
    fun `a rule takes one cell per column and one value per output`() {
        assertThatThrownBy {
            praeceptaEngine<String, String> {
                hitPolicy = HitPolicy.FIRST
                input("text") { it }
                rule {
                    "text" eq "a"
                    "text" eq "b"
                }
                output { it.toString() }
            }
        }.isInstanceOf(IllegalArgumentException::class.java).hasMessageContaining("two cells for column 'text'")
        assertThatThrownBy {
            praeceptaEngine<String, String> {
                hitPolicy = HitPolicy.FIRST
                input("text") { it }
                rule {
                    output("out", "a")
                    outputFrom("out", "text")
                }
                output { it.toString() }
            }
        }.isInstanceOf(IllegalArgumentException::class.java).hasMessageContaining("gives an output twice")
    }
}
