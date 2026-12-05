/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

/** The language of the generated sources ({@link CompilerOptions#language()}). */
public enum Language {

    /** Java records, enums and classes, in {@code .java} files. */
    JAVA("java", "Java"),

    /**
     * Kotlin data classes, enum classes and objects, in {@code .kt} files: nullable types where a value may be missing,
     * {@code T?} rather than {@code Optional<T>} for a single-hit table's result.
     */
    KOTLIN("kt", "Kotlin");

    private final String extension;
    private final String displayName;

    Language(String extension, String displayName) {
        this.extension = extension;
        this.displayName = displayName;
    }

    /** The language's name as messages give it: {@code Java} or {@code Kotlin}. */
    public String displayName() {
        return displayName;
    }

    /** The extension of a generated source file, without the dot: {@code java} or {@code kt}. */
    public String extension() {
        return extension;
    }
}
