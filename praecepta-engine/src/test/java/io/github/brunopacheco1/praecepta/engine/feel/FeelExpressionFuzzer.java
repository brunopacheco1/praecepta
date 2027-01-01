/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import javax.xml.datatype.Duration;
import javax.xml.datatype.XMLGregorianCalendar;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;

/**
 * Literal expressions are written by people, so any text must either parse or be rejected with an
 * {@link ExpressionSyntaxException}; any other exception, or a stack overflow, is a bug. An expression that parses must
 * be typed and evaluated without throwing, whatever it computes: FEEL gives null, with an error, where it defines no
 * value, and the engine bounds nesting, iterations and invocations. Its names are evaluated as null, and as the
 * number 1, since what it does with a value differs from what it does with none.
 *
 * <p>An expression that defines an external function is parsed again with lists of Java functions: the empty one, with
 * which none may be called, and one of two functions, which fail the run if they are given anything but values of their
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
     * A list of two Java functions: {@code a.B.f(int,java.lang.String,java.util.List)}, and {@code a.B.g(java.lang.Object)},
     * which gives its argument back, so that what converts to Java converts to FEEL.
     *
     * @param evaluating whether something is being evaluated; a call while nothing is fails the run
     */
    public static ExternalFunctions checkedFunctions(BooleanSupplier evaluating) {
        return ExternalFunctions.builder().add("a.B.f(int,java.lang.String,java.util.List)", arguments -> {
            boolean typed = arguments.length == 3 && arguments[0] instanceof Integer && (arguments[1] == null || arguments[1] instanceof String)
                    && (arguments[2] == null || arguments[2] instanceof List);
            if (!typed || !evaluating.getAsBoolean()) {
                throw new AssertionError("the function was called with %s%s".formatted(Arrays.toString(arguments),
                        evaluating.getAsBoolean() ? "" : ", while nothing is evaluated"));
            }
            return arguments[2] == null ? arguments[0] : arguments[2];
        }).add("a.B.g(java.lang.Object)", arguments -> {
            if (arguments.length != 1 || !isOfJava(arguments[0]) || !evaluating.getAsBoolean()) {
                throw new AssertionError("the function was called with " + Arrays.toString(arguments));
            }
            return arguments[0];
        }).build();
    }

    /** Whether a value is of the classes that FEEL's values convert to (DMN 1.5, Table 47), with all it holds. */
    private static boolean isOfJava(Object value) {
        return switch (value) {
            case null -> true;
            case List<?> list -> list.stream().allMatch(FeelExpressionFuzzer::isOfJava);
            case Map<?, ?> map -> map.keySet().stream().allMatch(String.class::isInstance)
                    && map.values().stream().allMatch(FeelExpressionFuzzer::isOfJava);
            default -> value instanceof BigDecimal || value instanceof String || value instanceof Boolean || value instanceof Duration
                    || value instanceof XMLGregorianCalendar calendar && calendar.isValid();
        };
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
            for (var functions : List.of(ExternalFunctions.builder().build(), checkedFunctions(evaluating::get))) {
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
            expression.evaluate(name -> BigDecimal.ONE);
        } catch (RuntimeException | StackOverflowError e) {
            throw new AssertionError("%s parsed, but typing or evaluating it threw %s".formatted(quote(text), e), e);
        }
    }

    private static String quote(String text) {
        return "'" + text.replace("\n", "\\n") + "'";
    }
}
