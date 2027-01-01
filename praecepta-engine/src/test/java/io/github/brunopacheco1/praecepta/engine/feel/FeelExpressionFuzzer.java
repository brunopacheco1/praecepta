/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;

/**
 * Literal expressions are written by people, so any text must either parse or be rejected with an
 * {@link ExpressionSyntaxException}; any other exception, or a stack overflow, is a bug. An expression that parses must
 * be typed and evaluated without throwing, whatever it computes: FEEL gives null, with an error, where it defines no
 * value, and the engine bounds nesting, iterations and invocations. Its names are evaluated as null, and as the
 * number 1, since what it does with a value differs from what it does with none.
 *
 * <p>An expression that defines an external function is parsed again with lists of Java functions: the empty one, with
 * which none may be called, and one of a single function, which fails the run if it is given anything but values of its
 * parameters' types, or called while the expression is parsed or typed.
 *
 * <p>A plain Jazzer fuzz target, so that both {@link FeelExpressionFuzzTest} (JUnit, in every build) and
 * ClusterFuzzLite (see {@code .clusterfuzzlite/build.sh}) run it.
 */
@SuppressWarnings("exports") // Jazzer's API is on the class path, not a module
public final class FeelExpressionFuzzer {

    private FeelExpressionFuzzer() {
    }

    /**
     * A list of one Java function, {@code a.B.f(int,java.lang.String,java.util.List)}.
     *
     * @param evaluating whether something is being evaluated; a call while nothing is fails the run
     */
    public static ExternalFunctions oneFunction(BooleanSupplier evaluating) {
        return ExternalFunctions.builder().add("a.B.f(int,java.lang.String,java.util.List)", arguments -> {
            boolean typed = arguments.length == 3 && arguments[0] instanceof Integer && (arguments[1] == null || arguments[1] instanceof String)
                    && (arguments[2] == null || arguments[2] instanceof List);
            if (!typed || !evaluating.getAsBoolean()) {
                throw new AssertionError("the function was called with %s%s".formatted(Arrays.toString(arguments),
                        evaluating.getAsBoolean() ? "" : ", while nothing is evaluated"));
            }
            return arguments[2] == null ? arguments[0] : arguments[2];
        }).build();
    }

    public static void fuzzerTestOneInput(FuzzedDataProvider data) {
        var text = data.consumeRemainingAsString();
        var scope = FeelExpression.scope(List.of("x", "y z"), Map.of());
        FeelExpression expression;
        try {
            expression = FeelExpression.parse(text, scope);
        } catch (ExpressionSyntaxException rejected) {
            return; // a clear rejection is the expected outcome for text that is not FEEL
        }
        run(text, expression, new AtomicBoolean());
        if (!expression.unsupported().isEmpty()) {
            var evaluating = new AtomicBoolean();
            for (var functions : List.of(ExternalFunctions.builder().build(), oneFunction(evaluating::get))) {
                evaluating.set(false);
                var listed = FeelExpression.parse(text, scope.externalFunctions(functions)); // it parsed without a list
                listed.uncallableFunctions().stream().filter(message -> message.chars().anyMatch(Character::isISOControl)).forEach(message -> {
                    throw new AssertionError("a control character in the message " + quote(message));
                });
                run(text, listed, evaluating);
            }
        }
    }

    private static void run(String text, FeelExpression expression, AtomicBoolean evaluating) {
        try {
            expression.type(name -> null, reason -> {
                // reasons are only reported
            });
            expression.type(name -> FeelType.ANY);
            evaluating.set(true);
            expression.evaluate(name -> null, error -> {
                // errors are FEEL's null, reported
            });
            expression.evaluate(name -> java.math.BigDecimal.ONE);
        } catch (RuntimeException | StackOverflowError e) {
            throw new AssertionError("%s parsed, but typing or evaluating it threw %s".formatted(quote(text), e), e);
        }
    }

    private static String quote(String text) {
        return "'" + text.replace("\n", "\\n") + "'";
    }
}
