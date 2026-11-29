/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;

/**
 * What the generated sources share for the typed decisions the framework integrations find (#191): the provider of a
 * compiled file's decisions, listed in {@code META-INF/services}, and the Java expression of a generated type, type
 * arguments included, as a {@code TypedDecision} gives it.
 */
final class TypedSources {

    /** The engine's types, fully qualified as every generated source writes them. */
    static final String TYPED_DECISION = "io.github.brunopacheco1.praecepta.engine.TypedDecision";
    static final String TYPED_DECISIONS = "io.github.brunopacheco1.praecepta.engine.TypedDecisions";
    /** The suffix of the provider class's name: {@code DiscountDecisions}, {@code CreditModelDecisions}. */
    static final String PROVIDER = "Decisions";

    private static final String PROVIDER_CLASS = """
            /**
             * The typed decisions compiled from {@code %s}, as the Spring Boot, Micronaut and Quarkus integrations find them:
             * listed in {@code META-INF/services/%s}, each is a bean qualified by its decision's name.
             */
            public final class %s implements %s {

                @Override
                public java.util.List<%s<?, ?>> decisions() {
                    return java.util.List.of(%s);
                }
            }
            """;

    private TypedSources() {
    }

    /** The provider class of a compiled file, listing the {@code decision()} of each of its decision classes. */
    static String provider(String sourceFile, String providerClass, List<String> decisionClasses) {
        var decisions = new StringJoiner(", ");
        decisionClasses.forEach(className -> decisions.add(className + ".decision()"));
        return PROVIDER_CLASS.formatted(SourceGenerator.javadoc(sourceFile), TYPED_DECISIONS, providerClass, TYPED_DECISIONS, TYPED_DECISION,
                decisions);
    }

    /**
     * The expression of a Java type as a {@code TypedDecision} subclass gives it: {@code java.math.BigDecimal.class}, or
     * {@code parameterized(java.util.List.class, CreditModel.Loan.class)} for a type with arguments, nested as they are.
     */
    static String typeExpression(String javaType) {
        var type = javaType.strip();
        int open = type.indexOf('<');
        if (open < 0) {
            return type + ".class";
        }
        var expression = new StringJoiner(", ", "parameterized(", ")");
        expression.add(type.substring(0, open).strip() + ".class");
        for (var argument : arguments(type.substring(open + 1, type.lastIndexOf('>')))) {
            expression.add(typeExpression(argument));
        }
        return expression.toString();
    }

    /** The type arguments between a type's outer angle brackets, split at the commas outside nested ones. */
    private static List<String> arguments(String inside) {
        var arguments = new ArrayList<String>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < inside.length(); i++) {
            switch (inside.charAt(i)) {
                case '<' -> depth++;
                case '>' -> depth--;
                case ',' -> {
                    if (depth == 0) {
                        arguments.add(inside.substring(start, i));
                        start = i + 1;
                    }
                }
                default -> {
                    // part of a name
                }
            }
        }
        arguments.add(inside.substring(start));
        return arguments;
    }
}
