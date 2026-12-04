/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

/**
 * The options of Kotlin sources ({@link CompilerOptions#kotlin()}), which the build plugins take in a {@code kotlin} block.
 * There are none yet: Kotlin's types say what may be null without annotations, so Java's {@code nullMarked} has no
 * counterpart.
 */
public record KotlinOptions() {

    /** The defaults. */
    public static final KotlinOptions DEFAULTS = new KotlinOptions();
}
