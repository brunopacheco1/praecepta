/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * The root of a FEEL evaluation that a platform thread reuses (#208) starts each evaluation afresh: its budgets of steps,
 * characters and nesting, and its count of errors, are those of one evaluation, however many ran on the thread before.
 */
class PooledRootTest {

    /** About 2,000 steps an evaluation: 3,000 of them take six times {@link Env#MAX_STEPS} together, and each succeeds. */
    @Test
    void the_steps_are_counted_afresh_for_each_evaluation() {
        var sum = FeelExpression.parse("sum(for i in 1..n return i)", List.of("n"));
        var errors = new ArrayList<String>();
        for (int i = 0; i < 3_000; i++) {
            assertThat(sum.evaluate(name -> new BigDecimal(1_000), errors::add)).as("evaluation %d", i).isEqualTo(new BigDecimal(500_500));
        }
        assertThat(errors).isEmpty();
    }

    /** 4,000,000 characters an evaluation: five of them make twice {@link Env#MAX_CHARACTERS} together, and each succeeds. */
    @Test
    void the_characters_are_counted_afresh_for_each_evaluation() {
        var joined = FeelExpression.parse("count(for i in 1..1000 return s + s)", List.of("s"));
        var half = "x".repeat(2_000);
        var errors = new ArrayList<String>();
        for (int i = 0; i < 5; i++) {
            assertThat(joined.evaluate(name -> half, errors::add)).as("evaluation %d", i).isEqualTo(new BigDecimal(1_000));
        }
        assertThat(errors).isEmpty();
    }

    /**
     * A function that invokes itself 100 times nests deeply: were each evaluation to leave a level of
     * {@link Env#MAX_NESTING} behind, those after the 800th would fail.
     */
    @Test
    void the_nesting_is_given_back_after_each_evaluation() {
        var recursive = FeelExpression.parse("{f: function(n) if n = 0 then 0 else 1 + f(n - 1), r: f(100)}.r");
        var errors = new ArrayList<String>();
        for (int i = 0; i < 1_000; i++) {
            assertThat(recursive.evaluate(name -> null, errors::add)).as("evaluation %d", i).isEqualTo(new BigDecimal(100));
        }
        assertThat(errors).isEmpty();
    }

    /**
     * 150 errors report the first {@link Env#MAX_ERRORS} and one more message for the 50 others; the next evaluation on
     * the thread counts from 0 again, and one with a single error reports it alone.
     */
    @Test
    void the_errors_are_counted_afresh_for_each_evaluation() {
        var failing = FeelExpression.parse("for i in 1..150 return \"a\" + i");
        for (int round = 0; round < 2; round++) {
            var errors = new ArrayList<String>();
            failing.evaluate(name -> null, errors::add);
            assertThat(errors).as("round %d", round).hasSize(101).last().isEqualTo("and 50 more errors");
            assertThat(errors.subList(0, 100)).allMatch(error -> !error.startsWith("and "));
        }
        var one = new ArrayList<String>();
        FeelExpression.parse("\"a\" + 1").evaluate(name -> null, one::add);
        assertThat(one).hasSize(1).first().asString().doesNotStartWith("and ");
    }
}
