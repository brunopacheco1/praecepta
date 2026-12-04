/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Java identifiers for table, column and value names, and the Kotlin identifiers of the same names: Kotlin output uses the
 * Java name, with the same trailing underscore if it is one of Kotlin's hard keywords ({@code in} becomes {@code in_}),
 * so that no generated name needs backticks.
 */
final class JavaNames {

    private static final Set<String> RESERVED = Set.of(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const", "continue",
            "default", "do", "double", "else", "enum", "extends", "final", "finally", "float", "for", "goto", "if",
            "implements", "import", "instanceof", "int", "interface", "long", "native", "new", "package", "private",
            "protected", "public", "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
            "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false", "null", "var", "yield",
            "record", "sealed", "permits", "_",
            // methods every record has, which a component must not shadow
            "hashCode", "toString", "equals", "getClass", "notify", "notifyAll", "wait", "clone", "finalize");

    /**
     * Kotlin's hard keywords that Java does not reserve (Java reserves the others), which cannot name a property without
     * backticks. Soft and modifier keywords ({@code value}, {@code data}, {@code open}) are valid names.
     */
    private static final Set<String> KOTLIN_KEYWORDS = Set.of("as", "fun", "in", "is", "object", "typealias", "typeof", "val", "when");

    /** Kotlin's hard keywords that Java reserves too: a Java package cannot have them, but a Kotlin one may in backticks. */
    private static final Set<String> KOTLIN_JAVA_KEYWORDS = Set.of("break", "class", "continue", "do", "else", "false", "for", "if",
            "interface", "null", "package", "return", "super", "this", "throw", "true", "try", "var", "while");

    private JavaNames() {
    }

    /** {@code customer.age} → {@code customerAge}. */
    static String member(String text) {
        var words = words(text);
        if (words.isEmpty()) {
            return "value";
        }
        var name = new StringBuilder(lowerFirst(words.getFirst()));
        for (var word : words.subList(1, words.size())) {
            name.append(upperFirst(word));
        }
        return safe(name.toString());
    }

    /** As {@link #member}, clear of Kotlin's hard keywords too: {@code in} → {@code in_}, {@code class} → {@code class_}. */
    static String kotlinMember(String text) {
        var name = member(text);
        return KOTLIN_KEYWORDS.contains(name) ? name + "_" : name;
    }

    /**
     * A package name as a Kotlin {@code package} directive writes it: a segment that is a Kotlin hard keyword
     * ({@code com.acme.in}) in backticks, the one place generated Kotlin needs them, since the project chose the name.
     */
    static String kotlinPackage(String packageName) {
        var segments = new ArrayList<String>();
        for (var segment : packageName.split("\\.")) {
            segments.add(KOTLIN_KEYWORDS.contains(segment) || KOTLIN_JAVA_KEYWORDS.contains(segment) ? "`" + segment + "`" : segment);
        }
        return String.join(".", segments);
    }

    /** {@code discount table} → {@code DiscountTable}. */
    static String type(String text) {
        var name = new StringBuilder();
        words(text).forEach(word -> name.append(upperFirst(word)));
        return name.isEmpty() ? "Decision" : safe(name.toString());
    }

    /** {@code small business} → {@code SMALL_BUSINESS}. */
    static String constant(String text) {
        var name = String.join("_", words(text)).toUpperCase(Locale.ROOT);
        return name.isEmpty() ? "EMPTY" : safe(name);
    }

    /**
     * Applies {@code naming} to every text and fails if two texts get the same identifier.
     *
     * @param what describes the texts in the error message, e.g. "columns of table X"
     */
    static List<String> distinct(List<String> texts, UnaryOperator<String> naming, String what) {
        var names = new ArrayList<String>();
        var seen = new HashMap<String, String>();
        for (var text : texts) {
            var name = naming.apply(text);
            var previous = seen.putIfAbsent(name, text);
            if (previous != null) {
                throw new IllegalArgumentException("%s: '%s' and '%s' both become the Java name %s; rename one"
                        .formatted(what, previous, text, name));
            }
            names.add(name);
        }
        return names;
    }

    private static List<String> words(String text) {
        return Arrays.stream(text.split("[^\\p{L}\\p{N}]+")).filter(word -> !word.isEmpty()).toList();
    }

    private static String safe(String name) {
        if (!Character.isJavaIdentifierStart(name.charAt(0))) {
            name = "_" + name;
        }
        return RESERVED.contains(name) ? name + "_" : name;
    }

    private static String lowerFirst(String word) {
        return Character.toLowerCase(word.charAt(0)) + word.substring(1);
    }

    private static String upperFirst(String word) {
        return Character.toUpperCase(word.charAt(0)) + word.substring(1);
    }
}
