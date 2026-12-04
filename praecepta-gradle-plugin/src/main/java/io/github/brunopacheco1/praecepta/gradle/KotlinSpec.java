/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.gradle;

/**
 * The options of Kotlin sources: {@code praecepta { kotlin { } }}, only with {@code language = "KOTLIN"}. There are none
 * yet: Kotlin's types say what may be null without annotations.
 */
public abstract class KotlinSpec {

    /** Creates the options; Gradle does. */
    @SuppressWarnings("java:S5993") // Gradle creates its managed types through public constructors only
    public KotlinSpec() {
        // no options yet
    }
}
