/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;

/** What {@link FeelUnaryTests#mismatch} says of each form of test, by the type of the column. */
class CellTypesTest {

    private static final Map<String, FeelType> NAMES = Map.of(
            "kind", FeelType.of(ColumnType.STRING), "n", FeelType.of(ColumnType.NUMBER), "flag", FeelType.of(ColumnType.BOOLEAN),
            "at", FeelType.of(ColumnType.TIME), "days", FeelType.of(ColumnType.DAY_TIME_DURATION),
            "xs", FeelType.listOf(ColumnType.NUMBER), "ctx", new FeelType.Context(Map.of("a", FeelType.of(ColumnType.STRING))),
            "any", FeelType.ANY);

    private static FeelUnaryTests parse(String cell) {
        return FeelUnaryTests.parse(cell, FeelExpression.scope(List.copyOf(NAMES.keySet()), Map.of()));
    }

    private static FeelType type(String name) {
        return name.startsWith("list of ") ? FeelType.listOf(ColumnType.valueOf(name.substring(8))) : FeelType.of(ColumnType.valueOf(name));
    }

    private static String mismatch(String cell, String column) {
        return parse(cell).mismatch(type(column), NAMES::get);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            // a boolean that does not name ? is a value, which only a boolean equals (case 24)
            "kind = \"A\"                          | STRING         | gives a boolean the input is compared with",
            "n > 5 and kind = \"A\"                | NUMBER         | compares a boolean with no number",
            "n between 1 and 2                     | STRING         | compares a boolean with no string",
            "contains(kind, \"A\")                 | STRING         | compares a boolean with no string",
            "some x in xs satisfies x > 1          | STRING         | compares a boolean with no string",
            "kind in (\"A\", \"B\")                | DATE           | compares a boolean with no date",
            "kind instance of string               | STRING         | compares a boolean with no string",
            "xs[1] = 2                             | STRING         | compares a boolean with no string",
            "any = 2                               | STRING         | compares a boolean with no string",
            "kind = \"A\"                          | list of STRING | compares a boolean with no list<string>",
            "kind = \"A\", n = 1                   | STRING         | its first test does not name '?'",
            "not(kind = \"A\")                     | STRING         | a test in its not(...) does not name '?'",
            // a value of another type
            "upper case(kind)                      | NUMBER         | it gives a string, which FEEL compares with no number",
            "n + 1                                 | STRING         | it gives a number, which FEEL compares with no string",
            "date and time(\"2025-01-01T00:00:00\") + days | DATE   | it gives a date and time, which FEEL compares with no date",
            "ctx.a                                 | NUMBER         | it gives a string, which FEEL compares with no number",
            "{a: 1}                                | STRING         | it gives a context<a: number>, which FEEL compares with no string",
            "= n + 1                               | STRING         | it gives a number, which FEEL compares with no string",
            "= [1]                                 | NUMBER         | it gives a list<number>, which FEEL compares with no number",
            // a list, a range or a function that no value of the column is in
            "[1, 2]                                | STRING         | it gives a list<number>, which FEEL compares with no string",
            "xs                                    | STRING         | it gives a list<number>, which FEEL compares with no string",
            "[n..n + 1]                            | STRING         | it gives a range<number>, which FEEL compares with no string",
            "< n + 1                               | STRING         | it gives a range<number>, which FEEL compares with no string",
            "[[1..2], [5..6]]                      | STRING         | it gives a list<range<number>>, which FEEL compares with no string",
            "function(x) 5                         | STRING         | it gives a function<Any>->number",
            // a test that names ?
            "? = 5                                 | STRING         | it compares values of types FEEL does not compare",
            "? > 5 and ? < 10                      | STRING         | it compares values of types FEEL does not compare",
            "? = \"A\" or ? = \"B\"                | NUMBER         | it compares values of types FEEL does not compare",
            "? != 5                                | STRING         | it compares values of types FEEL does not compare",
            "upper case(?)                         | STRING         | it names '?', so the input matches where it is true, but it gives a string",
            "? = \"A\"                             | list of STRING | it compares values of types FEEL does not compare",
    })
    void a_test_no_value_of_the_column_satisfies(String cell, String column, String reason) {
        assertThat(mismatch(cell, column)).as(cell).contains(reason);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "-                                     | STRING",
            "kind = \"A\"                          | BOOLEAN",       // the condition is compared with the column's boolean
            "kind = \"A\", upper case(kind)        | STRING",        // one test may hold
            "null                                  | NUMBER",
            "= null                                | NUMBER",
            "? = null                              | NUMBER",
            "!= null                               | NUMBER",
            "? != kind                             | NUMBER",        // true of a number where kind is missing
            "? = any                               | NUMBER",
            "any                                   | NUMBER",
            "any + 1                               | STRING",
            "if flag then \"A\" else 1             | NUMBER",        // of either type
            "min(xs)                               | STRING",        // a built-in of no one result type
            "xs[n]                                 | STRING",        // an element, or a list where n is missing
            "xs[n] + 1                             | STRING",
            "[xs[1]]                               | STRING",
            "days                                  | YEAR_MONTH_DURATION", // two durations of zero are equal
            "\"A\" + 1                             | STRING",        // always null: another issue's matter
            "function(x) x = 1                     | STRING",
            "function(x) x                         | STRING",
            "[[1], [2]]                            | NUMBER",        // not claimed
            "[]                                    | STRING",
            "contains(?, \"A\")                    | NUMBER",        // a built-in's parameters are not checked
            "not(? = 5)                            | STRING",        // nor a not(...) of a test that names ?
            "not(1 + 1)                            | STRING",        // arithmetic may be null
            "!= 1 + 1                              | STRING",
            "not(n)                                | STRING",        // n may be missing, and null = \"A\" is false
            "not([1, 2])                           | STRING",        // no string is in the list
            "not(at = time(\"10:00:00\"))          | STRING",        // null for a time in a zone, and null = \"A\" is false
            "not(at = time(\"10:00:00\") or n = 1) | STRING",
            "not(any = 1)                          | STRING",
            "not(n > 1)                            | STRING",        // null where n is missing
            "[1, 2]                                | list of STRING", // a list of another type may be an empty one
    })
    void a_test_that_may_hold_is_not_claimed(String cell, String column) {
        assertThat(mismatch(cell, column)).as(cell).isNull();
    }

    /** The reason says nothing of a missing value, as one may match: {@code kind < 5} is null for a string, as it is. */
    @Test
    void a_missing_value_may_still_match() {
        var tests = parse("kind < 5");
        assertThat(tests.mismatch(FeelType.of(ColumnType.NUMBER), NAMES::get)).isNotNull();
        assertThat(tests.matches(BigDecimal.ONE, Map.of("kind", "A")::get, null)).isFalse();
        assertThat(tests.matches(null, Map.of("kind", "A")::get, null)).isTrue();
    }

    /** A boolean condition's reason names the remedy. */
    @Test
    void a_condition_on_other_inputs_has_a_remedy() {
        assertThat(mismatch("kind = \"A\"", "STRING")).isEqualTo("it does not name '?', so it gives a boolean the input is compared with, "
                + "and FEEL compares a boolean with no string (DMN 1.5, 7.3.2); for a condition on other inputs, use a boolean column whose "
                + "input expression is the condition, with true here");
    }
}
