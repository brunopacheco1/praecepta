/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.maven.plugin;

import io.github.brunopacheco1.praecepta.compiler.KotlinOptions;

/**
 * The options of Kotlin sources, as configured in the pom ({@code <kotlin>}); only with
 * {@code <language>KOTLIN</language>}. There are none yet: Kotlin's types say what may be null without annotations.
 */
public class KotlinConfig {

    /** Maven creates the configuration through this constructor. */
    public KotlinConfig() {
        // no options yet
    }

    /** The options as praecepta-compiler takes them. */
    KotlinOptions options() {
        return KotlinOptions.DEFAULTS;
    }
}
