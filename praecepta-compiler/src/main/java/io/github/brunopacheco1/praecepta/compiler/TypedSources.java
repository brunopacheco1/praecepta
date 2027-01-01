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
    static final String PROVIDER_SUFFIX = "Decisions";

    private static final String PROVIDER_CLASS = """
            /**
             * The typed decisions compiled from {@code %s}, as the Spring Boot, Micronaut and Quarkus integrations find them:
             * listed in {@code META-INF/services/%s}, each is a bean qualified by its decision's name.
             */
            public final class %s implements %s {

                @java.lang.Override
                public java.util.List<%s<?, ?>> decisions() {
                    return java.util.List.of(%s);
                }
            }
            """;

    /** JSpecify's annotations, fully qualified as the generated sources write every type outside their package (#104). */
    static final String NULLABLE = "@org.jspecify.annotations.Nullable ";
    static final String NULL_MARKED = "@org.jspecify.annotations.NullMarked";

    /** A context of no declared entries, by name. */
    static final String JAVA_MAP = "java.util.Map";

    private TypedSources() {
    }

    /**
     * A Java type as a declaration writes it when its values may be null: {@code java.math.@Nullable BigDecimal}, and
     * for a type with arguments, its arguments too ({@code java.util.@Nullable List<@Nullable String>}), as a FEEL list
     * may hold null, but not a map's keys, which name a context's entries; the type itself when {@code annotate} is
     * false. Only for declarations: a class literal or a qualified name in an expression takes no annotation.
     */
    static String nullableType(String javaType, boolean annotate) {
        if (!annotate) {
            return javaType;
        }
        var type = javaType.strip();
        int open = type.indexOf('<');
        if (open < 0) {
            return annotated(type);
        }
        var arguments = new StringJoiner(", ", "<", ">");
        var raw = type.substring(0, open).strip();
        for (var argument : arguments(type.substring(open + 1, type.lastIndexOf('>')))) {
            arguments.add(raw.equals(JAVA_MAP) && arguments.length() == 2 ? argument : nullableType(argument, true));
        }
        return annotated(raw) + arguments;
    }

    /** A simple or qualified type name with {@code @Nullable} where Java takes it: before the simple name. */
    private static String annotated(String name) {
        int dot = name.lastIndexOf('.');
        return name.substring(0, dot + 1) + NULLABLE + name.substring(dot + 1);
    }

    /**
     * A generated source with {@code @NullMarked} on its top-level type, the one declaration that starts a line with
     * {@code public}, when {@code annotate} is true: within it, a type is non-null unless it is {@code @Nullable}.
     */
    static String nullMarked(String source, boolean annotate) {
        if (!annotate) {
            return source;
        }
        int declaration = source.startsWith("public ") ? 0 : source.indexOf("\npublic ") + 1;
        return source.substring(0, declaration) + NULL_MARKED + "\n" + source.substring(declaration);
    }

    /** The provider class of a compiled file, listing the {@code decision()} of each of its decision classes. */
    static String provider(String sourceFile, String providerClass, List<String> decisionClasses, boolean nullMarked) {
        var decisions = new StringJoiner(", ");
        decisionClasses.forEach(className -> decisions.add(className + ".decision()"));
        return nullMarked(PROVIDER_CLASS.formatted(SourceGenerator.javadoc(sourceFile), TYPED_DECISIONS, providerClass, TYPED_DECISIONS,
                TYPED_DECISION, decisions), nullMarked);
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
    static List<String> arguments(String inside) {
        var arguments = new ArrayList<String>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < inside.length(); i++) {
            char c = inside.charAt(i);
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                depth--;
            } else if (c == ',' && depth == 0) {
                arguments.add(inside.substring(start, i));
                start = i + 1;
            }
        }
        arguments.add(inside.substring(start));
        return arguments;
    }
}
