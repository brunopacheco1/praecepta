/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * The generated sources of one {@link Language}: what {@link TableCompiler} and {@link GraphCompiler} ask of the
 * language, given the language-independent {@link TableModel} and {@link GraphModel} (names, types, columns, results).
 * The Java and Kotlin generators share nothing else, so that either can change alone.
 */
interface Generator {

    /** The generator of a language. */
    static Generator of(Language language) {
        return switch (language) {
            case JAVA -> JavaGenerator.INSTANCE;
            case KOTLIN -> KotlinGenerator.INSTANCE;
        };
    }

    /** The language of the sources. */
    Language language();

    /** The name of the property or record component that holds a column, input data or context component. */
    String member(String text);

    /**
     * The names a nested type must not take beyond those of the types it is nested in: Kotlin's {@code Companion}, which
     * names the companion object that holds a context class's conversion.
     */
    Set<String> reservedTypeNames();

    /** The sources of a decision table, by class name. */
    Map<String, String> table(TableModel table, CompilerOptions options);

    /** The sources of a decision model compiled as a graph, by class name. */
    Map<String, String> graph(GraphModel graph, CompilerOptions options);

    /**
     * The lines of a file header, put first in every generated file as {@code //} comments: each stripped, surrounding
     * blank lines dropped; none for null or blank text.
     *
     * @param setting the setting's name, as messages give it
     * @throws IllegalArgumentException if the text holds a backslash, which javac decodes as a unicode escape even in a
     *                                  comment; refused in every language, so that a header suits all
     */
    static List<String> headerLines(@Nullable String text, String setting) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        var lines = text.strip().lines().map(String::strip).toList();
        for (var line : lines) {
            if (line.contains("\\")) {
                throw new IllegalArgumentException(setting + " must not contain backslashes: " + line);
            }
        }
        return lines;
    }
}
