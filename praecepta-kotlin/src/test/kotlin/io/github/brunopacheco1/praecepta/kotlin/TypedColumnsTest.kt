/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.kotlin

import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput
import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader
import io.github.brunopacheco1.praecepta.engine.feel.ZonedTime
import io.github.brunopacheco1.praecepta.kotlin.EngineEquivalenceTest.Companion.outcome
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetTime
import java.time.Period
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** Every binding of the DSL, and a map-based input and a DMN table, against the builder's on the same table. */
class TypedColumnsTest {
    data class Booking(
        val price: BigDecimal?,
        val day: LocalDate?,
        val member: Boolean?,
        val opens: LocalTime?,
        val departs: OffsetTime?,
        val boards: ZonedTime?,
        val booked: LocalDateTime?,
        val paid: ZonedDateTime?,
        val stay: Duration?,
        val term: Period?,
        val tags: List<String?>?,
        val scores: List<BigDecimal?>?,
    )

    @Test
    fun `typed bindings and cells written from values`() {
        val java =
            PraeceptaEngine
                .builder<Booking, String>()
                .hitPolicy(HitPolicy.RULE_ORDER)
                .numberInput("price") { it.price }
                .dateInput("day") { it.day }
                .booleanInput("member") { it.member }
                .timeInput("opens") { it.opens }
                .offsetTimeInput("departs") { it.departs }
                .zonedTimeInput("boards") { it.boards }
                .dateTimeInput("booked") { it.booked }
                .zonedDateTimeInput("paid") { it.paid }
                .durationInput("stay") { it.stay }
                .periodInput("term") { it.term }
                .listInput("tags") { it.tags }
                .listInput("scores", ColumnType.NUMBER) { it.scores }
                .rules(
                    listOf(
                        rule(1, "price", "[10.5..100)"),
                        rule(2, "day", ">= date(\"2025-01-31\")"),
                        rule(3, "member", "true"),
                        rule(4, "opens", "< time(\"09:30:00\")"),
                        rule(5, "departs", "time(\"08:30:00Z\")"),
                        rule(6, "boards", "time(\"08:30:00@Europe/Paris\")"),
                        rule(7, "booked", "> date and time(\"2025-01-31T08:30:00\")"),
                        rule(8, "paid", "<= date and time(\"2025-01-31T08:30:00+01:00\")"),
                        rule(9, "stay", ">= duration(\"P1DT2H\")"),
                        rule(10, "term", "duration(\"P1Y2M\")"),
                        rule(11, "tags", "\"vip\", \"say \\\"hi\\\"\""),
                        rule(12, "scores", "> 2.5"),
                    ),
                ).output { it.values()["rule"]!! }
                .logValidationReport(false)
                .build()
        val dsl =
            praeceptaEngine<Booking, String> {
                hitPolicy = HitPolicy.RULE_ORDER
                logValidationReport = false
                numberInput("price") { it.price }
                dateInput("day") { it.day }
                booleanInput("member") { it.member }
                timeInput("opens") { it.opens }
                offsetTimeInput("departs") { it.departs }
                zonedTimeInput("boards") { it.boards }
                dateTimeInput("booked") { it.booked }
                zonedDateTimeInput("paid") { it.paid }
                durationInput("stay") { it.stay }
                periodInput("term") { it.term }
                listInput("tags") { it.tags }
                listInput("scores", ColumnType.NUMBER) { it.scores }
                listOf<RuleScope.() -> Unit>(
                    { "price" matches interval(BigDecimal("10.5"), 100, endIncluded = false) },
                    { "day" ge LocalDate.of(2025, 1, 31) },
                    { "member" eq true },
                    { "opens" lt LocalTime.of(9, 30) },
                    { "departs" eq OffsetTime.of(8, 30, 0, 0, ZoneOffset.UTC) },
                    { "boards" eq ZonedTime(LocalTime.of(8, 30), ZoneId.of("Europe/Paris")) },
                    { "booked" gt LocalDateTime.of(2025, 1, 31, 8, 30) },
                    { "paid" le ZonedDateTime.of(2025, 1, 31, 8, 30, 0, 0, ZoneOffset.ofHours(1)) },
                    { "stay" ge Duration.ofHours(26) },
                    { "term" eq Period.of(1, 2, 0) },
                    { "tags" oneOf listOf("vip", "say \"hi\"") },
                    { "scores" gt 2.5 },
                ).forEachIndexed { index, cells ->
                    rule {
                        cells()
                        output("rule", index + 1)
                    }
                }
                output { it["rule"]!! }
            }
        assertThat(dsl.inputs()).isEqualTo(java.inputs())
        val paris = ZoneId.of("Europe/Paris")
        val bookings =
            listOf(
                Booking(null, null, null, null, null, null, null, null, null, null, null, null),
                Booking(
                    BigDecimal("10.5"),
                    LocalDate.of(2025, 1, 31),
                    true,
                    LocalTime.of(9, 0),
                    OffsetTime.of(8, 30, 0, 0, ZoneOffset.UTC),
                    ZonedTime(LocalTime.of(8, 30), paris),
                    LocalDateTime.of(2025, 2, 1, 0, 0),
                    ZonedDateTime.of(2025, 1, 31, 7, 30, 0, 0, ZoneOffset.UTC),
                    Duration.ofDays(2),
                    Period.ofMonths(14),
                    listOf("say \"hi\"", null),
                    listOf(BigDecimal.ONE, BigDecimal.TEN),
                ),
                Booking(
                    BigDecimal(100),
                    LocalDate.of(2025, 1, 30),
                    false,
                    LocalTime.of(9, 30),
                    OffsetTime.of(9, 30, 0, 0, ZoneOffset.ofHours(1)),
                    ZonedTime(LocalTime.of(9, 30), paris),
                    LocalDateTime.of(2025, 1, 31, 8, 30),
                    ZonedDateTime.of(2025, 1, 31, 8, 30, 0, 0, paris),
                    Duration.ofHours(25),
                    Period.ofYears(1),
                    listOf("vip"),
                    listOf(BigDecimal("2.5")),
                ),
            )
        for (booking in bookings) {
            assertThat(outcome(dsl, booking)).isEqualTo(outcome(java, booking))
        }
        assertThat(dsl.evaluate(bookings[1])).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12")
        // 09:30+01:00 is 08:30Z, and 08:30 in Paris in January is 08:30+01:00: both compared by instant
        assertThat(dsl.evaluate(bookings[2])).containsExactly("5", "8", "11")
    }

    @Test
    fun `an enum column whose constants stand for other text`() {
        val dsl =
            praeceptaEngine<EngineEquivalenceTest.Segment, String> {
                hitPolicy = HitPolicy.UNIQUE
                logValidationReport = false
                enumInput<EngineEquivalenceTest.Segment>("segment", { it.name.lowercase() }) { it }
                rule {
                    "segment" eq "smb"
                    output("size", "small")
                }
                rule {
                    "segment" ne "smb"
                    output("size", "large")
                }
                output { it["size"]!! }
            }

        assertThat(dsl.evaluate(EngineEquivalenceTest.Segment.SMB)).containsExactly("small")
        assertThat(dsl.evaluate(EngineEquivalenceTest.Segment.RETAIL)).containsExactly("large")
    }

    @Test
    fun `inputs read from a map of text, with column types and input values`() {
        val dsl =
            praeceptaEngine<Map<String, String?>, String> {
                hitPolicy = HitPolicy.FIRST
                logValidationReport = false
                inputs { it }
                columnType("age", ColumnType.NUMBER)
                listColumnType("tags", ColumnType.STRING)
                allowedValues("age", interval(0, 150))
                allowedValues("country", listOf("PT", "ES"))
                rule {
                    "age" ge 18
                    "tags" eq "vip"
                    output("tier", "gold")
                }
                rule {
                    "country" eq "PT"
                    output("tier", "silver")
                }
                output { it["tier"]!! }
            }

        assertThat(dsl.evaluate(mapOf("age" to "30", "tags" to "[\"vip\"]", "country" to "ES"))).containsExactly("gold")
        assertThat(dsl.evaluate(mapOf("age" to "30", "tags" to "[]", "country" to "PT"))).containsExactly("silver")
        assertThat(dsl.evaluate(mapOf("age" to "10", "tags" to null, "country" to "ES"))).isEmpty()
        assertThatThrownBy { dsl.evaluate(mapOf("age" to "200", "country" to "PT")) }
            .hasMessageContaining("age")
    }

    @Test
    fun `outputs that name an input or are expressions`() {
        val dsl =
            praeceptaEngine<EngineEquivalenceTest.Applicant, Map<String, String?>> {
                hitPolicy = HitPolicy.FIRST
                logValidationReport = false
                input("country") { it.country }
                numberInput("age") { it.age }
                rule {
                    "age" ge 18
                    outputFrom("where", "country")
                    outputExpression("next", "age + 1")
                    output("adult", true)
                }
                output { it.values() }
            }

        assertThat(dsl.evaluate(EngineEquivalenceTest.Applicant("PT", 30, null)))
            .containsExactly(mapOf("where" to "PT", "next" to "31", "adult" to "true"))
    }

    @Test
    fun `a DMN table with its inputs bound in Kotlin`() {
        val read = { DmnReader.read(DMN.byteInputStream()) }
        val java =
            PraeceptaEngine
                .builder<EngineEquivalenceTest.Applicant, String>()
                .table(read())
                .input("country") { it.country }
                .numberInput("age") { it.age }
                .output { it.values()["tier"]!! }
                .logValidationReport(false)
                .build()
        val dsl =
            praeceptaEngine<EngineEquivalenceTest.Applicant, String> {
                table(read())
                logValidationReport = false
                input("country") { it.country }
                numberInput("age") { it.age }
                output { it["tier"]!! }
            }

        assertThat(dsl.hitPolicy()).isEqualTo(HitPolicy.FIRST)
        for (applicant in EngineEquivalenceTest.applicants()) {
            assertThat(outcome(dsl, applicant)).isEqualTo(outcome(java, applicant))
        }
        assertThat(dsl.evaluate(EngineEquivalenceTest.Applicant("PT", 20, null))).containsExactly("gold")
        assertThat(dsl.evaluate(EngineEquivalenceTest.Applicant("FR", 20, null))).containsExactly("none")
    }

    @Test
    fun `a table's rules are not added to`() {
        assertThatThrownBy {
            praeceptaEngine<EngineEquivalenceTest.Applicant, String> {
                table(DmnReader.read(DMN.byteInputStream()))
                input("country") { it.country }
                numberInput("age") { it.age }
                rule { output("tier", "silver") }
                output { it["tier"]!! }
            }
        }.isInstanceOf(IllegalStateException::class.java).hasMessageContaining("not from both")
    }

    private fun rule(
        id: Int,
        column: String,
        cell: String,
    ) = Praeceptum(id, PraeceptaInput(mapOf(column to cell)), PraeceptaOutput(mapOf("rule" to id.toString())))

    private companion object {
        val DMN =
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="tiers" name="Tiers"
                namespace="https://example.org/tiers">
              <decision id="tier" name="Tier">
                <decisionTable id="table" hitPolicy="FIRST">
                  <input id="i1"><inputExpression id="e1" typeRef="string"><text>country</text></inputExpression></input>
                  <input id="i2"><inputExpression id="e2" typeRef="number"><text>age</text></inputExpression></input>
                  <output id="o1" name="tier" typeRef="string">
                    <defaultOutputEntry><text>"none"</text></defaultOutputEntry>
                  </output>
                  <rule id="r1">
                    <inputEntry><text>"PT","ES"</text></inputEntry>
                    <inputEntry><text>[18..65]</text></inputEntry>
                    <outputEntry><text>"gold"</text></outputEntry>
                  </rule>
                  <rule id="r2">
                    <inputEntry><text>-</text></inputEntry>
                    <inputEntry><text>&gt; 65</text></inputEntry>
                    <outputEntry><text>"silver"</text></outputEntry>
                  </rule>
                </decisionTable>
              </decision>
            </definitions>
            """.trimIndent()
    }
}
