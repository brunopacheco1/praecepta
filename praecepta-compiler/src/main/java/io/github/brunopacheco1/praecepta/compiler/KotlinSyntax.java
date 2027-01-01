/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.util.List;
import java.util.StringJoiner;

/**
 * What the Kotlin generators share ({@link KotlinSourceGenerator}, {@link KotlinGraphSourceGenerator}): how Kotlin spells
 * a JVM type, a class literal, a string and documentation, the files' header, and the provider of the typed decisions.
 * Every type outside the package is fully qualified, as in the Java output, Kotlin's own too ({@code kotlin.String},
 * {@code kotlin.Any}), so that a class of the same name in the package cannot shadow it.
 */
final class KotlinSyntax {

    /** The engine's types, fully qualified. */
    static final String ENGINE = "io.github.brunopacheco1.praecepta.engine.";
    /** Kotlin's list, which the generated sources write fully qualified as they write {@code java.util.List}. */
    static final String LIST = "kotlin.collections.List";

    /** Kotlin's map, written as its list is. */
    static final String MAP = "kotlin.collections.Map";

    private static final String JAVA_LIST = "java.util.List";
    /** The JVM types that Kotlin maps to types of its own, as the Java output writes them. */
    static final String JAVA_BOOLEAN = "java.lang.Boolean";
    private static final String JAVA_STRING = "java.lang.String";
    private static final String JAVA_OBJECT = "java.lang.Object";

    private static final String PROVIDER_CLASS = """
            /**
             * The typed decisions compiled from `%s`, as the Spring Boot, Micronaut and Quarkus integrations find them:
             * listed in `META-INF/services/%s`, each is a bean qualified by its decision's name.
             * A class, not an object: `java.util.ServiceLoader` creates it.
             */
            class %s : %s {

                override fun decisions(): %s<%s<*, *>> = listOf(%s)
            }
            """;

    private KotlinSyntax() {
    }

    /**
     * A JVM type, as Java writes it, as Kotlin does: {@code java.lang.Object} is {@code kotlin.Any}, {@code java.lang.String}
     * {@code kotlin.String}, and a list's elements are nullable, as FEEL's lists may hold null
     * ({@code java.util.List<java.lang.String>} is {@code kotlin.collections.List<kotlin.String?>}), and a map's values, but
     * not its keys; the type itself is not nullable ({@link #nullable} makes it so).
     */
    static String type(String javaType) {
        var type = javaType.strip();
        int open = type.indexOf('<');
        if (open < 0) {
            return switch (type) {
                case JAVA_OBJECT -> "kotlin.Any";
                case JAVA_STRING -> "kotlin.String";
                case JAVA_BOOLEAN -> "kotlin.Boolean";
                default -> type;
            };
        }
        var raw = type.substring(0, open).strip();
        var arguments = new StringJoiner(", ", "<", ">");
        for (var argument : TypedSources.arguments(type.substring(open + 1, type.lastIndexOf('>')))) {
            arguments.add(raw.equals(TypedSources.JAVA_MAP) && arguments.length() == 2 ? type(argument) : nullable(argument));
        }
        return collection(raw) + arguments;
    }

    /** Kotlin's own list or map for Java's, and any other class as it is. */
    private static String collection(String raw) {
        return switch (raw) {
            case JAVA_LIST -> LIST;
            case TypedSources.JAVA_MAP -> MAP;
            default -> raw;
        };
    }

    /** A JVM type as Kotlin writes it when its values may be null: {@code java.math.BigDecimal?}. */
    static String nullable(String javaType) {
        return type(javaType) + "?";
    }

    /**
     * The expression of a JVM type as a {@code TypedDecision} gives it: {@code java.math.BigDecimal::class.java}, the
     * wrapper class of {@code Boolean} ({@code kotlin.Boolean::class.javaObjectType}), or
     * {@code parameterized(kotlin.collections.List::class.java, CreditModel.Loan::class.java)} for a type with arguments.
     */
    static String typeExpression(String javaType) {
        var type = javaType.strip();
        int open = type.indexOf('<');
        if (open < 0) {
            return type.equals(JAVA_BOOLEAN) ? "kotlin.Boolean::class.javaObjectType" : type(type) + "::class.java";
        }
        var raw = type.substring(0, open).strip();
        var expression = new StringJoiner(", ", "parameterized(", ")");
        expression.add(collection(raw) + "::class.java");
        TypedSources.arguments(type.substring(open + 1, type.lastIndexOf('>'))).forEach(argument -> expression.add(typeExpression(argument)));
        return expression.toString();
    }

    /** A Kotlin string literal: quotes, backslashes and dollar signs escaped, and control characters. */
    static String stringLiteral(String value) {
        var kotlin = new StringBuilder("\"");
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> kotlin.append("\\\"");
                case '\\' -> kotlin.append("\\\\");
                case '$' -> kotlin.append("\\$");
                case '\n' -> kotlin.append("\\n");
                case '\r' -> kotlin.append("\\r");
                case '\t' -> kotlin.append("\\t");
                default -> {
                    if (c < 0x20) {
                        kotlin.append("\\u%04x".formatted((int) c));
                    } else {
                        kotlin.append(c);
                    }
                }
            }
        }
        return kotlin.append('"').toString();
    }

    /**
     * Text for KDoc on one line. Kotlin's comments nest, so {@code /*} would open one as {@code *}{@code /} closes it:
     * both are written with an entity.
     */
    static String kdoc(String text) {
        return text.replace("*/", "*&#47;").replace("/*", "/&#42;").replaceAll("[\\r\\n]", " ");
    }

    /** Text as KDoc marks code: {@code `text`}. */
    static String code(String text) {
        return "`" + kdoc(text) + "`";
    }

    /** The header of every generated file: the file header's lines, the generator's line, and the package directive. */
    static String header(List<String> fileHeader, String generator, String sourceFile, String packageName) {
        var kotlin = new StringBuilder();
        for (var line : fileHeader) {
            kotlin.append(line.isEmpty() ? "//" : "// " + line).append('\n');
        }
        kotlin.append("// Generated by ").append(kdoc(generator)).append(" from ").append(kdoc(sourceFile)).append(". Do not edit.\n");
        if (!packageName.isEmpty()) {
            kotlin.append("package ").append(KotlinNames.packageName(packageName)).append('\n');
        }
        return kotlin.append('\n').toString();
    }

    /** The provider class of a compiled file, listing the {@code decision()} of each of its decision objects. */
    static String provider(String sourceFile, String providerClass, List<String> decisionObjects) {
        var decisions = new StringJoiner(", ");
        decisionObjects.forEach(name -> decisions.add(name + ".decision()"));
        return PROVIDER_CLASS.formatted(kdoc(sourceFile), TypedSources.TYPED_DECISIONS, providerClass, TypedSources.TYPED_DECISIONS, LIST,
                TypedSources.TYPED_DECISION, decisions);
    }
}
