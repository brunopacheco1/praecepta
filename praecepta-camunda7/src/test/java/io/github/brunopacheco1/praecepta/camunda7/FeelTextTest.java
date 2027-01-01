/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class FeelTextTest {

    private static FeelText.Tests tests(boolean negated, String... tests) {
        return new FeelText.Tests(negated, List.of(tests));
    }

    @Test
    void tests_are_split_at_the_commas_between_them() {
        assertThat(FeelText.unaryTests("\"a,b\", f(1, 2), [1, 2], {a: 1, b: 2}, /* , */ 3")).isEqualTo(tests(false, "\"a,b\"", "f(1, 2)", "[1, 2]",
                "{a: 1, b: 2}", "/* , */ 3"));
        assertThat(FeelText.unaryTests("[1..5[, ]1..f(2, 3)], ]1..5[, (1..2), x in ]1..2[")).isEqualTo(tests(false, "[1..5[", "]1..f(2, 3)]",
                "]1..5[",
                "(1..2)", "x in ]1..2["));
        assertThat(FeelText.unaryTests("l[1], m[item > 1][2]")).isEqualTo(tests(false, "l[1]", "m[item > 1][2]"));
    }

    @Test
    void not_around_all_of_them_negates_them() {
        assertThat(FeelText.unaryTests("not ( 1, f(2, 3) ) /* c */")).isEqualTo(tests(true, "1", "f(2, 3)"));
        assertThat(FeelText.unaryTests("not(]1..5[)")).isEqualTo(tests(true, "]1..5["));
        assertThat(FeelText.unaryTests("not(a) or (b)")).isEqualTo(tests(false, "not(a) or (b)"));
        assertThat(FeelText.unaryTests("not(a), not(b)")).isEqualTo(tests(false, "not(a)", "not(b)"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"(1", "1, ", ", 1", "not(1", "not(1]", "not()", "[1..", "", "\"a", "/* a"})
    void what_is_cut_short_is_no_list_of_tests_or_one_that_FEEL_rejects(String entry) {
        var tests = FeelText.unaryTests(entry);
        assertThat(tests == null || tests.tests().size() == 1).isTrue();
    }

    @ParameterizedTest
    @CsvSource(quoteCharacter = '`', delimiter = '|', textBlock = """
            a.b.c + d                          | a.b.c
            a . b = "c.d" /* e.f */            | a.b
            1.5 + a[1].b + [1..x.y]            | x.y
            """)
    void paths(String text, String paths) {
        assertThat(FeelText.paths(text)).containsExactly(paths.split(" "));
    }

    @ParameterizedTest
    @CsvSource(quoteCharacter = '`', delimiter = '|', nullValues = "none", textBlock = """
            a.b                                                  | a.b
            a                                                    | a
            a + b                                                | none
            if a = null then b.c else []                         | b.c [
            (if a then (if b then {c: 1} else d) else "x")       | { d
            if a then b + 1 else c[1]                            | none
            """)
    void results(String text, String results) {
        assertThat(FeelText.results(text)).containsExactly(results == null ? new String[0] : results.split(" "));
    }

    /** Where Camunda 7.24 reads on, it gives another value than DMN, and else the same; it does not read {@code in =3}. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            a in l or b                        | true
            a in l and b                       | true
            a in l = b                         | true
            a in o.l != b                      | true
            a in [1, 2] or b                   | true
            a in l[item > 1] or b              | true
            a in append(l, 1) or b             | true
            [a in "x" or b][1]                 | true
            if a in l or b then 1 else 2       | true
            b or a in l                        | false
            (a in l) or b                      | false
            a in (l) or b                      | false
            a in (l, k) and b                  | false
            a in [1..5] or b                   | false
            a in ]1..5] or b                   | false
            a in > 3 and b                     | false
            a in =3 and b                      | false
            a in !=3 and b                     | false
            a between 1 and 5 or b             | false
            if a in l then b or c else b and c | false
            some a in l satisfies a = b or c   | false
            count(for a in l return a = b)     | false
            f(a in l, b or c)                  | false
            `"a in l" = b or c`                | false
            """)
    void more_after_in_and_a_list(String text, boolean readsOn) {
        assertThat(FeelText.readsOnAfterIn(text)).isEqualTo(readsOn);
    }

    @Test
    void words_are_those_outside_strings_and_comments() {
        assertThat(FeelText.holdsWord("\"?\" /* ? */ // ?\n a", "?")).isFalse();
        assertThat(FeelText.holdsWord("?.a", "?")).isTrue();
        assertThat(FeelText.withWord("? + \"?\" + x?", "?", "v")).isEqualTo("v + \"?\" + x?");
        assertThat(FeelText.calls("date (\"x\") + time + f(g(1))")).containsExactly("date", "f", "g");
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "true", "if", "a b", "a.b", "a-b", "1a", "?", "", "\"a\""})
    void no_name(String text) {
        assertThat(FeelText.isName(text)).isFalse();
    }

    @Test
    void paths_alone() {
        assertThat(List.of("a", "a.b", "a.b1.if")).allMatch(FeelText::isPath);
        assertThat(List.of("", "1.5", "null", "a.b + 1", "a b", "a.b[1]", "(a)", "a.", "if", "a /* b */")).noneMatch(FeelText::isPath);
    }

    @Test
    void a_comment_to_the_end_of_its_line_is_closed_within_another_text() {
        assertThat(FeelText.embedded("1 // a */ b\n+ 2 // c")).isEqualTo("1 /* a * / b */\n+ 2 /* c */");
    }

    @Test
    void a_backslash_before_a_line_break_is_kept() {
        assertThat(FeelText.withoutLineBreaks("\"a\\\nb\\\\\nc\u000B\"")).isEqualTo("\"a\\\\\\nb\\\\\\nc\\u000B\"");
    }
}
