/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;

/**
 * FEEL's equality, order, {@code instance of} and properties on the values the DMN TCK does not reach (#203), the
 * bounds of a comparison made outside an evaluation, and how messages name values.
 */
class FeelValuesTest {

    /** A comparison outside an evaluation looks at no more values than this. */
    private static final int MAX_WORK = 1_000_000;
    /** Values nest at most this deep in a comparison. */
    private static final int MAX_DEPTH = 256;

    private static Object value(String expression) {
        return FeelExpression.parse(expression).evaluate(name -> null);
    }

    private static List<String> errors(String expression, Map<String, Object> values) {
        var errors = new ArrayList<String>();
        FeelExpression.parse(expression, values.keySet()).evaluate(values::get, errors::add);
        return errors;
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "[1] = [\"a\"]                    | null",
        "[1, 2] = [\"a\", 3]              | false",
        "[1, \"a\"] = [1, 2]              | null",
        "{a: 1, b: \"x\"} = {a: 1, b: 2}  | null",
        "{a: 1, b: 2} = {a: \"x\", b: 3}  | false",
        "[1..2] = [1..\"a\")              | false",
        "[1..2] = [\"a\"..\"b\"]          | null",
        "5 in [1..5]                     | true",
        "5 in [1..5)                     | false",
        "1 in [1..5]                     | true",
        "1 in (1..5]                     | false",
        "true < false                    | null",
        "\"a\" in [1..2]                  | null",
        "< 1 instance of range<number>   | true",
        "> 1 instance of range<number>   | true",
        "< 1 instance of range<string>   | false",
        "years and months duration(date(\"2020-01-01\"), date(\"2020-01-01\")) = duration(\"P0D\") | true",
        "duration(\"P0D\") = years and months duration(date(\"2020-01-01\"), date(\"2020-01-01\")) | true",
        "duration(\"P1D\") = years and months duration(date(\"2020-01-01\"), date(\"2020-01-01\")) | null",
        "date and time(\"2018-12-10T10:30:00+01:00\").timezone | null",
        "time(\"10:30:00+01:00\").timezone | null",
    })
    void values_compare_as_feel_has_them(String expression, String expected) {
        // Table 53: lists and contexts equal element by element, as FEEL's and of the elements' equalities; Table 54:
        // booleans are not ordered; Table 65: a value at an offset has no time zone id
        assertThat(String.valueOf(value(expression))).as(expression).isEqualTo(expected);
    }

    /** A number in n lists, one inside the other. */
    private static Object nested(int n) {
        Object value = BigDecimal.ONE;
        for (int i = 0; i < n; i++) {
            value = List.of(value);
        }
        return value;
    }

    /** {@code list<list<...number>>}, n lists deep. */
    private static FeelType nestedType(int n) {
        FeelType type = FeelType.of(ColumnType.NUMBER);
        for (int i = 0; i < n; i++) {
            type = new FeelType.ListOf(type);
        }
        return type;
    }

    @Test
    void values_nest_at_most_256_levels_in_a_comparison() {
        assertThat(FeelValues.equality(nested(MAX_DEPTH), nested(MAX_DEPTH))).isEqualTo(true);
        assertThat(FeelValues.equality(nested(MAX_DEPTH + 1), nested(MAX_DEPTH + 1))).isNull();
        assertThat(FeelValues.equality(Map.of("a", nested(MAX_DEPTH - 1)), Map.of("a", nested(MAX_DEPTH - 1)))).isEqualTo(true);
        assertThat(FeelValues.equality(Map.of("a", nested(MAX_DEPTH)), Map.of("a", nested(MAX_DEPTH)))).isNull();
        assertThat(FeelValues.isInstance(nested(MAX_DEPTH), nestedType(MAX_DEPTH))).isTrue();
        assertThat(FeelValues.isInstance(nested(MAX_DEPTH + 1), nestedType(MAX_DEPTH + 1))).isFalse();
        assertThat(FeelValues.isInstance(Map.of("a", nested(MAX_DEPTH - 1)), new FeelType.Context(Map.of("a", nestedType(MAX_DEPTH - 1)))))
                .isTrue();
        assertThat(FeelValues.isInstance(Map.of("a", nested(MAX_DEPTH)), new FeelType.Context(Map.of("a", nestedType(MAX_DEPTH)))))
                .isFalse();
    }

    @Test
    void ranges_nest_at_most_256_levels_in_a_comparison() {
        // = e is a range that starts and ends at e: n of them nest n ranges around 1
        var deepest = value("= ".repeat(MAX_DEPTH) + "1");
        var deeper = value("= ".repeat(MAX_DEPTH + 1) + "1");
        assertThat(FeelValues.equality(deepest, value("= ".repeat(MAX_DEPTH) + "1"))).isEqualTo(true);
        assertThat(FeelValues.equality(deeper, value("= ".repeat(MAX_DEPTH + 1) + "1"))).isNull();
        assertThat(FeelValues.isInstance(deepest, rangeType(MAX_DEPTH))).isTrue();
        assertThat(FeelValues.isInstance(deeper, rangeType(MAX_DEPTH + 1))).isFalse();
    }

    /** {@code range<range<...number>>}, n ranges deep. */
    private static FeelType rangeType(int n) {
        FeelType type = FeelType.of(ColumnType.NUMBER);
        for (int i = 0; i < n; i++) {
            type = new FeelType.RangeOf(type);
        }
        return type;
    }

    @Test
    void a_comparison_outside_an_evaluation_looks_at_a_million_values_at_most() {
        var most = Collections.nCopies(MAX_WORK, BigDecimal.ONE);
        var more = Collections.nCopies(MAX_WORK + 1, BigDecimal.ONE);
        var number = FeelType.of(ColumnType.NUMBER);

        assertThat(FeelValues.equality(most, most)).isEqualTo(true);
        assertThat(FeelValues.equality(more, more)).isNull();
        assertThat(FeelValues.isInstance(most, new FeelType.ListOf(number))).isTrue();
        assertThat(FeelValues.isInstance(more, new FeelType.ListOf(number))).isFalse();
        assertThat(FeelValues.equality(Map.of("a", more), Map.of("a", more))).isNull();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
        "-[1, 2, 3, 4, 5, 6, 7, 8]    | -[1, 2, 3, 4, 5, 6, 7, 8]: FEEL negates numbers and durations, not a list",
        "-[1, 2, 3, 4, 5, 6, 7, 8, 9] | -a list of 9: FEEL negates numbers and durations, not a list",
        "-[{a: 1}]                    | -a list of 1: FEEL negates numbers and durations, not a list",
        "-[null, 1]                   | -[null, 1]: FEEL negates numbers and durations, not a list",
    })
    void a_message_names_a_short_list_of_simple_values_in_full_and_any_other_by_its_size(String expression, String error) {
        assertThat(errors(expression, Map.of())).containsExactly(error);
    }

    @Test
    void a_message_quotes_64_characters_of_a_string_and_names_a_value_feel_does_not_know_by_its_class() {
        var longest = "a".repeat(64);
        assertThat(errors("-x", Map.of("x", longest))).containsExactly("-\"%s\": FEEL negates numbers and durations, not a string"
                .formatted(longest));
        assertThat(errors("-x", Map.of("x", longest + "b"))).containsExactly("-\"%s…\": FEEL negates numbers and durations, not a string"
                .formatted(longest));
        assertThat(errors("-x", Map.of("x", new StringBuilder("s")))).containsExactly("-s: FEEL negates numbers and durations, not a StringBuilder");
    }
}
