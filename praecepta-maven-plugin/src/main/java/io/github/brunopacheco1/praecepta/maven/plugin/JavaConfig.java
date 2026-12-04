/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.maven.plugin;

import io.github.brunopacheco1.praecepta.compiler.JavaOptions;

/**
 * The options of Java sources, as configured in the pom; only with {@code <language>JAVA</language>}, the default:
 *
 * <pre>{@code
 * <java>
 *   <nullMarked>true</nullMarked>
 * </java>
 * }</pre>
 */
public class JavaConfig {

    /**
     * Whether the generated classes carry JSpecify's nullness annotations: {@code @NullMarked}, and {@code @Nullable} on
     * what may be missing (inputs, outputs, a decision's value), so that Kotlin and nullness checkers see which values may
     * be null. When true, the project needs {@code org.jspecify:jspecify} as a dependency (scope {@code provided} is
     * enough), which the engine does not bring. False by default.
     */
    boolean nullMarked;

    /** Maven creates the configuration through this constructor. */
    public JavaConfig() {
        // the pom sets the fields
    }

    /** A configuration with these options, as a test writes it. */
    JavaConfig(boolean nullMarked) {
        this.nullMarked = nullMarked;
    }

    /** The options as praecepta-compiler takes them. */
    JavaOptions options() {
        return new JavaOptions(nullMarked);
    }
}
