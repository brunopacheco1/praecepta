/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntFunction;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * How deeply the parser lets each construct nest ({@link FeelParser#MAX_CALLS}, {@link FeelParser#MAX_DEPTH}), in any
 * JVM: the same bounds {@link FeelExpressionStackTest} checks the stack of, in an interpreted JVM only. Constructs side by
 * side take no more of the bound than one of them.
 */
class FeelNestingTest {

    private static final int LARGE_STACK = 64 * 1024 * 1024;
    private static final String TOO_DEEP = "it nests more than 300 levels";
    /** What {@link #parses} gives for text the parser accepts. */
    private static final String PARSES = "parses";

    /** Runs a task on a thread with a stack large enough for any nesting, so that only the parser's bounds stop it. */
    private static <T> T onLargeStack(Callable<T> task) throws Exception {
        var result = new AtomicReference<T>();
        var thrown = new AtomicReference<Throwable>();
        var thread = new Thread(null, () -> {
            try {
                result.set(task.call());
            } catch (Throwable e) {
                thrown.set(e);
            }
        }, "large stack", LARGE_STACK);
        thread.start();
        thread.join();
        if (thrown.get() != null) {
            throw new AssertionError(thrown.get());
        }
        return result.get();
    }

    /**
     * A range's end counts against the parser's calls as a level of its own ({@code FeelParser.rangeEndpoint}): seven
     * ranges whose ends nest, the last holding 243 parentheses, parse; one more parenthesis is a level too deep, which
     * the ends' own calls make so. However deep the ends nest, the text is rejected with the nesting message.
     */
    @Test
    void a_range_end_counts_as_a_level_of_nesting() throws Exception {
        IntFunction<String> ends = parentheses -> "[0..".repeat(7) + "(".repeat(parentheses) + "1" + ")".repeat(parentheses) + "]".repeat(7);
        assertThat(parses(ends.apply(243))).isEqualTo(PARSES);
        assertThat(parses(ends.apply(244))).endsWith(TOO_DEEP);
        assertThat(parses("[0..".repeat(50_000) + "1" + "]".repeat(50_000))).endsWith(TOO_DEEP);
        assertThat(parsesTests("[0..".repeat(50_000) + "1" + "]".repeat(50_000))).endsWith(TOO_DEEP);
    }

    /** Whether the parser accepts an expression: {@link #PARSES}, or the syntax error's message. */
    private static String parses(String expression) throws Exception {
        return onLargeStack(() -> {
            try {
                FeelExpression.parse(expression);
                return PARSES;
            } catch (ExpressionSyntaxException e) {
                return e.getMessage();
            }
        });
    }

    /** Whether the parser accepts unary tests, as a decision table's cell holds them: {@link #PARSES}, or the syntax error's message. */
    private static String parsesTests(String cell) throws Exception {
        return onLargeStack(() -> {
            try {
                FeelUnaryTests.parse(cell, FeelExpression.scope(List.of(), Map.of()));
                return PARSES;
            } catch (ExpressionSyntaxException e) {
                return e.getMessage();
            }
        });
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("io.github.brunopacheco1.praecepta.engine.feel.FeelExpressionStackTest#constructs")
    void each_construct_nests_as_deeply_as_the_stack_test_has_it_and_no_deeper(String construct, IntFunction<String> nested,
            int deepest) throws Exception {
        assertThat(parses(nested.apply(deepest))).as(construct).isEqualTo(PARSES);
        assertThat(parses(nested.apply(deepest + 1))).as(construct).endsWith(TOO_DEEP);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("io.github.brunopacheco1.praecepta.engine.feel.FeelExpressionStackTest#constructs")
    void constructs_side_by_side_take_no_more_of_the_bound_than_one(String construct, IntFunction<String> nested) throws Exception {
        assertThat(parses(sideBySide(nested.apply(1)))).as(construct).isEqualTo(PARSES);
    }

    @Test
    void other_constructs_side_by_side_take_no_more_of_the_bound_than_one() throws Exception {
        for (var once : List.of("f()", "(1..2)", "]1..2[", "1 between 1 and 2", "1 in (1, 2)", "1 in (1..2]", "1 in 1", "-x")) {
            assertThat(parses(sideBySide(once))).as(once).isEqualTo(PARSES);
        }
    }

    /** A list of the expression many times over: more than the parser's calls allow, were each to keep one. */
    private static String sideBySide(String once) {
        // after a first element, as [] would close the list before ]1..2[ opened it
        return "[0, " + String.join(", ", Collections.nCopies(FeelParser.MAX_CALLS + 1, once)) + "]";
    }

    @Test
    void unary_tests_nest_as_deeply_as_an_expression_less_the_test_itself() throws Exception {
        // a cell's tests are evaluated as ? in (tests), which takes a level of the tree's depth
        // 148 invocations and a negation are 300 levels; a second negation is one more
        IntFunction<String> invocations = n -> "f(".repeat(148) + "- ".repeat(n) + "x" + ")".repeat(148);
        assertThat(parsesTests(invocations.apply(1))).isEqualTo(PARSES);
        assertThat(parsesTests(invocations.apply(2))).endsWith(TOO_DEEP);
        // = e is a comparison of ?: as deep as parentheses alone
        IntFunction<String> compared = n -> "= " + "(".repeat(n) + "1" + ")".repeat(n);
        assertThat(parsesTests(compared.apply(FeelParser.MAX_PARENTHESES))).isEqualTo(PARSES);
        assertThat(parsesTests(compared.apply(FeelParser.MAX_PARENTHESES + 1))).endsWith(TOO_DEEP);
    }

    @Test
    void unary_tests_side_by_side_take_no_more_of_the_bound_than_one() throws Exception {
        for (var test : List.of("= 1", "1", "< 1", "[1..2]", "? > 1")) {
            var cell = String.join(", ", Collections.nCopies(FeelParser.MAX_CALLS + 1, test));
            assertThat(parsesTests(cell)).as(test).isEqualTo(PARSES);
            assertThat(parsesTests("not(" + cell + ")")).as("not(%s)", test).isEqualTo(PARSES);
        }
    }
}
