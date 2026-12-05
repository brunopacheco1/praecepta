/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.gradle;

import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Optional;

import io.github.brunopacheco1.praecepta.compiler.JavaOptions;

/**
 * The options of Java sources: {@code praecepta { java { nullMarked = true } }}, only with {@code language = "JAVA"}, the
 * default. An option left unset takes its default; one set while the language is another fails the build.
 */
public abstract class JavaSpec {

    /** Creates the options; Gradle does. */
    @SuppressWarnings("java:S5993") // Gradle creates its managed types through public constructors only
    public JavaSpec() {
        // Gradle implements the properties
    }

    /**
     * Whether the generated classes carry JSpecify's nullness annotations: {@code @NullMarked}, and {@code @Nullable} on
     * what may be missing (inputs, outputs, a decision's value), so that Kotlin and nullness checkers see which values may
     * be null. False by default. When true, the project needs {@code org.jspecify:jspecify} on its compile class path
     * ({@code compileOnly("org.jspecify:jspecify:1.0.1")}), which the engine does not bring.
     *
     * @return whether to annotate
     */
    @Input
    @Optional
    public abstract Property<Boolean> getNullMarked();

    /**
     * Whether a {@code java { }} block configured these options, even an empty one, which the block sets: the block then
     * applies only to Java sources, and fails the build with another language, as Maven's {@code <java>} element does.
     *
     * @return whether the block is configured
     */
    @Input
    @Optional
    public abstract Property<Boolean> getConfigured();

    /** The options as praecepta-compiler takes them; null when none is set and no {@code java { }} block configured them. */
    JavaOptions options() {
        if (getNullMarked().isPresent()) {
            return new JavaOptions(getNullMarked().get());
        }
        return getConfigured().getOrElse(false).booleanValue() ? JavaOptions.DEFAULTS : null;
    }
}
