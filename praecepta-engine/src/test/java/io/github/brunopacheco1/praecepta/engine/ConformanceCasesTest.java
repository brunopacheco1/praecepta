/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;

/**
 * Pins Praecepta's choice in each case of docs/DMN-CONFORMANCE.md that DMN 1.5, DMN 1.6 and the TCK leave open (#214),
 * on the expressions and models compared with Camunda and Drools there. Each test is named after its case.
 */
class ConformanceCasesTest {

    private static final String DEFINITIONS = """
            <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="https://example.com/m">
            %s
            </definitions>""";

    static DecisionGraph graph(String elements) {
        var xml = DEFINITIONS.formatted(elements);
        return DecisionGraph.builder().model(DmnReader.readModel(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))))
                .logValidationReport(false).build();
    }

    /** A literal expression evaluated as a decision of no requirements: its value, and FEEL's errors. */
    static DecisionGraph.Outcome evaluate(String text) {
        var escaped = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return graph("<decision id=\"d\" name=\"d\"><literalExpression><text>" + escaped + "</text></literalExpression></decision>")
                .evaluateWithErrors("d", Map.of());
    }

    static Object value(String text) {
        var outcome = evaluate(text);
        assertThat(outcome.errors()).as(text).isEmpty();
        return outcome.value();
    }

    static void nullWithError(String text) {
        var outcome = evaluate(text);
        assertThat(outcome.value()).as(text).isNull();
        assertThat(outcome.errors()).as(text).isNotEmpty();
    }

    // ---- times and zones ------------------------------------------------------------------------

    /** Case 4: a time or date and time without a zone takes the other's offset, for {@code =} as for {@code <}. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "time(\"10:00:00\") = time(\"10:00:00+01:00\")",
            "time(\"09:00:00\") < time(\"10:00:00+01:00\")",
            "date and time(\"2025-01-01T10:00:00\") = date and time(\"2025-01-01T10:00:00+01:00\")",
            "date and time(\"2025-07-01T10:00:00\") = date and time(\"2025-07-01T10:00:00@Europe/Paris\")",
    })
    void case_04_a_value_without_a_zone_takes_the_others_offset(String text) {
        assertThat(value(text)).isEqualTo(true);
    }

    /** Case 5: times at offsets compare by instant, as XML Schema compares them. */
    @Test
    void case_05_times_at_different_offsets_compare_by_instant() {
        assertThat(value("time(\"09:00:00+01:00\") = time(\"08:00:00Z\")")).isEqualTo(true);
        assertThat(value("time(\"10:30:00+02:00\") = time(\"10:30:00+01:00\")")).isEqualTo(false);
        assertThat(value("time(\"10:30:00+02:00\") < time(\"10:00:00+01:00\")")).isEqualTo(true);
    }

    /**
     * Case 9: a time in a zone whose offset changes compares only with a time in the same zone; with any other it is
     * null, with an error. A zone with one fixed offset is that offset.
     */
    @Test
    void case_09_a_time_in_a_zone_compares_only_within_it() {
        nullWithError("time(\"10:00:00@Europe/Paris\") = time(\"09:00:00Z\")");
        nullWithError("time(\"10:00:00@Europe/Paris\") = time(\"10:00:00\")");
        nullWithError("time(\"10:00:00@Europe/Paris\") = time(\"09:00:00@Europe/Lisbon\")");
        assertThat(value("time(\"10:00:00@Europe/Paris\") < time(\"11:00:00@Europe/Paris\")")).isEqualTo(true);
        assertThat(value("time(\"00:01:00@Etc/UTC\") = time(\"00:01:00Z\")")).isEqualTo(true);
    }

    /** Case 10: times subtract as they compare: by instant at offsets, by local time with one without a zone. */
    @Test
    void case_10_times_subtract_as_they_compare() {
        assertThat(value("time(\"10:00:00+02:00\") - time(\"09:00:00+01:00\")")).isEqualTo(Duration.ZERO);
        assertThat(value("time(\"10:00:00\") - time(\"09:00:00+01:00\")")).isEqualTo(Duration.ofHours(1));
        nullWithError("time(\"10:00:00@Europe/Paris\") - time(\"09:00:00Z\")");
        assertThat(value("time(\"00:00:00+14:00\") - time(\"23:59:59-12:00\")")).isEqualTo(Duration.parse("-PT49H59M59S"));
        assertThat(value("time(\"10:10:10+11:00\") - time(\"11:10:10+11:00\")")).isEqualTo(Duration.ofHours(-1));
    }

    /** Case 11: moved by months onto a local time its zone skips, a date and time moves forward by the gap. */
    @Test
    void case_11_a_skipped_local_time_moves_forward_by_the_gap() {
        assertThat(value("date and time(\"2025-01-30T02:30:00@Europe/Paris\") + duration(\"P2M\")"))
                .isEqualTo(ZonedDateTime.of(2025, 3, 30, 3, 30, 0, 0, ZoneId.of("Europe/Paris")));
    }

    /** Case 32: {@code now()} is in the JVM's default zone, with its zone id, to the millisecond; {@code today()} the date there. */
    @Test
    void case_32_now_and_today_are_in_the_default_zone() {
        var before = LocalDate.now();
        var now = (ZonedDateTime) value("now()");
        var today = value("today()");
        var after = LocalDate.now();

        assertThat(now.getZone()).isEqualTo(ZoneId.systemDefault());
        assertThat(now).isEqualTo(now.truncatedTo(ChronoUnit.MILLIS));
        assertThat(today).isIn(before, after);
    }
}
