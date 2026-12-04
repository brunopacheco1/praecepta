/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

/**
 * The options of Java sources ({@link CompilerOptions#java()}), which the build plugins take in a {@code java} block.
 *
 * @param nullMarked whether the generated classes carry JSpecify's nullness annotations ({@code @NullMarked}, and
 *                   {@code @Nullable} where a value may be missing), for Kotlin and nullness checkers. They then need
 *                   {@code org.jspecify:jspecify} on the project's compile class path, which the engine does not bring
 *                   (it is optional there); false by default, so that a project needs nothing beyond the engine
 */
public record JavaOptions(boolean nullMarked) {

    /** The defaults: no nullness annotations. */
    public static final JavaOptions DEFAULTS = new JavaOptions(false);
}
