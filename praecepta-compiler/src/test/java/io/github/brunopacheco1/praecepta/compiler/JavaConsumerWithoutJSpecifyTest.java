/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * JSpecify is an optional dependency of the engine (#104), so an application's class path has the engine without the
 * JSpecify jar. Java code compiled there, with every lint warning an error, must not notice the annotations the
 * engine's class files and the generated classes carry: no "class file for org.jspecify... not found" or any other
 * warning, when it calls methods with {@code @Nullable} in their signatures and implements or extends
 * {@code @NullMarked} types.
 */
class JavaConsumerWithoutJSpecifyTest {

    private static final String CONSUMER = """
            package com.acme.app;

            import java.io.ByteArrayInputStream;
            import java.lang.reflect.Type;
            import java.util.List;
            import java.util.Map;
            import java.util.Optional;

            import com.acme.typed.Discount;
            import com.acme.typed.DiscountInput;
            import com.acme.typed.DiscountOutput;
            import com.acme.typed.Pricing;
            import com.acme.typed.PricingInput;
            import com.acme.typed.PricingOutput;

            import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
            import io.github.brunopacheco1.praecepta.engine.InputStrategy;
            import io.github.brunopacheco1.praecepta.engine.OutputStrategy;
            import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
            import io.github.brunopacheco1.praecepta.engine.TypedDecision;
            import io.github.brunopacheco1.praecepta.engine.ValidationReport;
            import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy;
            import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput;
            import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
            import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum;
            import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
            import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
            import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;

            public final class Consumer {

                /** Implements a @NullMarked interface whose method takes a map with @Nullable values. */
                static final class Inputs implements InputStrategy<Map<String, String>> {
                    @Override
                    public PraeceptaInput transform(Map<String, String> input) {
                        return new PraeceptaInput(input);
                    }
                }

                static final class Outputs implements OutputStrategy<String> {
                    @Override
                    public String transform(PraeceptaOutput output) {
                        return String.valueOf(output.values().get("out"));
                    }
                }

                /** Extends a @NullMarked class whose type parameter has a @Nullable bound. */
                static final class Typed extends TypedDecision<String, Object> {
                    Typed() {
                        super("typed", String.class);
                    }

                    @Override
                    public Type outputType() {
                        return Object.class;
                    }

                    @Override
                    public Object evaluate(String input) {
                        return input;
                    }

                    @Override
                    public ValidationReport validationReport() {
                        return new ValidationReport(List.of());
                    }
                }

                public static void main(String[] args) {
                    PraeceptaEngine<Map<String, String>, String> engine = PraeceptaEngine.<Map<String, String>, String>builder()
                            .hitPolicy(HitPolicy.FIRST)
                            .input("in", input -> input.get("in"))
                            .output(new Outputs())
                            .rules(List.of(new Praeceptum(1, new PraeceptaInput(Map.of("in", "a")), new PraeceptaOutput(Map.of("out", "b")))))
                            .build();
                    List<String> outputs = engine.evaluate(Map.of("in", "a"));
                    InvalidDecisionTableException failure = new InvalidDecisionTableException("no report");
                    ValidationReport report = failure.getReport();
                    Object value = FeelExpression.parse("1 + x").evaluate(name -> null, null);
                    Object nothing = FeelExpression.property(null, "x");
                    ValidationReport.Severity severity = ValidationReport.Severity.failOn("NONE");
                    DecisionGraph graph = DecisionGraph.read(new ByteArrayInputStream(new byte[0]));
                    Object decision = graph.evaluate("Pricing", Map.of());
                    Object read = DmnReader.read(new ByteArrayInputStream(new byte[0]), null);
                    Optional<DiscountOutput> discount = Discount.evaluate(new DiscountInput(null, null, null));
                    PricingOutput pricing = Pricing.evaluate(new PricingInput(null));
                    TypedDecision<PricingInput, PricingOutput> typed = Pricing.decision();
                    System.out.println(List.of(outputs, String.valueOf(report), String.valueOf(value), String.valueOf(nothing),
                            String.valueOf(severity), String.valueOf(decision), read, discount, String.valueOf(pricing), typed,
                            new Typed(), new Inputs()));
                }
            }
            """;

    @Test
    void java_code_compiles_against_the_engine_and_the_generated_classes_without_jspecify_and_without_warnings(@TempDir Path directory)
            throws IOException {
        var generated = NullMarkedClasses.compile(directory.resolve("generated-sources"), directory.resolve("generated-classes"));
        var source = directory.resolve("src/com/acme/app/Consumer.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, CONSUMER);

        // the engine and the generated classes, both annotated, but not the JSpecify jar
        // javac's messages are empty and its status zero (NullMarkedClasses.javac), and the class is written
        NullMarkedClasses.javac(List.of(NullMarkedClasses.engine(), generated), directory.resolve("classes"), List.of(source.toString()));
        Assertions.assertThat(directory.resolve("classes/com/acme/app/Consumer.class")).isRegularFile();
    }
}
