/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.util.List;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * When two parsed FEEL expressions are the same tree ({@link Node#sameTree}), as two function values are equal when they
 * are the same definition in the same scope ({@code Closure.equals}): node for node, of each kind of node the parser
 * makes (#151).
 */
class NodeTreeTest {

    private static Node tree(String text) {
        return FeelParser.parse(text, new FeelParser.Names(List.of("a", "b", "xs", "f")), null).root();
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "\"text\"", "a", "a + 1", "a < b", "a and b", "a = 1", "-a", "a in (1, 2)", "a instance of number",
        "{x: 1, y: a}", "a.b", "[1, 2]", "[1..2]", "if a then 1 else 2", "a between 1 and 2", "xs[item > 1]",
        "for x in xs return x", "for i in 1..3 return i", "some x in xs satisfies x > 1", "function(x: number) x + 1",
        "f(a, 1)", "f(x: 1)", "not(a)", "< 1"})
    void an_expression_is_the_same_tree_as_itself_parsed_again(String text) {
        Assertions.assertThat(Node.sameTree(tree(text), tree(text))).as(text).isTrue();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "1 | 2",
        "\"x\" | \"y\"",
        "a | b",
        "a | 1",
        "a + 1 | a - 1",
        "a + 1 | a + 2",
        "a < b | a > b",
        "a and b | a or b",
        "a = 1 | a != 1",
        "a in (1, 2) | a in (1, 3)",
        "a in (1, 2) | a in (1, ?)",
        "a instance of number | a instance of string",
        "{x: 1} | {y: 1}",
        "{x: 1} | {x: 1, y: 2}",
        "a.b | a.c",
        "[1, 2] | [1, 2, 3]",
        "[1..2] | (1..2]",
        "[1..2] | [1..2)",
        "for x in xs return x | for y in xs return y",
        "some x in xs satisfies x > 1 | every x in xs satisfies x > 1",
        "some x in xs satisfies x > 1 | some y in xs satisfies y > 1",
        "function(x) x | function(y) y",
        "function(x: number) x | function(x: string) x",
        "f(x: 1) | f(y: 1)",
        "f(1) | f(2)",
        "< 1 | <= 1"
    })
    void expressions_that_differ_anywhere_are_not_the_same_tree(String one, String other) {
        Assertions.assertThat(Node.sameTree(tree(one), tree(other))).as(one + " vs " + other).isFalse();
    }

    @Test
    void unary_tests_that_differ_in_their_comparison_are_not_the_same_tree() {
        var names = new FeelParser.Names(List.of());
        var equal = FeelParser.parseUnaryTests("= 1", names, null).tests().getFirst().expression();
        var unequal = FeelParser.parseUnaryTests("!= 1", names, null).tests().getFirst().expression();

        Assertions.assertThat(Node.sameTree(equal, FeelParser.parseUnaryTests("= 1", names, null).tests().getFirst().expression())).isTrue();
        Assertions.assertThat(Node.sameTree(equal, unequal)).isFalse();
    }
}
