/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.gradle;

import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Optional;

import io.github.brunopacheco1.praecepta.compiler.KotlinOptions;

/**
 * The options of Kotlin sources: {@code praecepta { kotlin { } }}, only with {@code language = "KOTLIN"}: a block, even an
 * empty one, fails the build with another language. There are no options yet: Kotlin's types say what may be null
 * without annotations.
 */
public abstract class KotlinSpec {

    /** Creates the options; Gradle does. */
    @SuppressWarnings("java:S5993") // Gradle creates its managed types through public constructors only
    public KotlinSpec() {
        // Gradle implements the properties
    }

    /**
     * Whether a {@code kotlin { }} block configured these options, even an empty one, which the block sets: the block then
     * applies only to Kotlin sources, and fails the build with another language, as Maven's {@code <kotlin>} element does.
     *
     * @return whether the block is configured
     */
    @Input
    @Optional
    public abstract Property<Boolean> getConfigured();

    /** The options as praecepta-compiler takes them; null unless a {@code kotlin { }} block configured them. */
    KotlinOptions options() {
        return getConfigured().getOrElse(false).booleanValue() ? KotlinOptions.DEFAULTS : null;
    }
}
