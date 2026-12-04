/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.util.ArrayList;
import java.util.Set;

/**
 * Names in generated Kotlin: the Java ones ({@link JavaNames}), clear of Kotlin's hard keywords too. Only the Kotlin
 * generator uses it, so that what Kotlin reserves stays out of the code both languages share.
 */
final class KotlinNames {

    /**
     * Kotlin's hard keywords that Java does not reserve (Java reserves the others), which cannot name a property without
     * backticks. Soft and modifier keywords ({@code value}, {@code data}, {@code open}) are valid names.
     */
    private static final Set<String> KOTLIN_KEYWORDS = Set.of("as", "fun", "in", "is", "object", "typealias", "typeof", "val", "when");

    /** Kotlin's hard keywords that Java reserves too: a Java package cannot have them, but a Kotlin one may in backticks. */
    private static final Set<String> KOTLIN_JAVA_KEYWORDS = Set.of("break", "class", "continue", "do", "else", "false", "for", "if",
            "interface", "null", "package", "return", "super", "this", "throw", "true", "try", "var", "while");

    private KotlinNames() {
    }

    /** As {@link JavaNames#member}, clear of Kotlin's hard keywords too: {@code in} → {@code in_}. */
    static String member(String text) {
        var name = JavaNames.member(text);
        return KOTLIN_KEYWORDS.contains(name) ? name + "_" : name;
    }

    /**
     * A package name as a Kotlin {@code package} directive writes it: a segment that is a Kotlin hard keyword
     * ({@code com.acme.in}) in backticks, the one place generated Kotlin needs them, since the project chose the name.
     */
    static String packageName(String packageName) {
        var segments = new ArrayList<String>();
        for (var segment : packageName.split("\\.")) {
            segments.add(KOTLIN_KEYWORDS.contains(segment) || KOTLIN_JAVA_KEYWORDS.contains(segment) ? "`" + segment + "`" : segment);
        }
        return String.join(".", segments);
    }
}
