/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * Compiles decision tables and decision models at build time, for the Maven and Gradle plugins and the Quarkus
 * extension: validates them, converts them to DMN and generates typed classes to evaluate them.
 *
 * <p>Every type in this package is non-null unless it is marked {@code @Nullable} (JSpecify's {@code @NullMarked}).
 */
@NullMarked
package io.github.brunopacheco1.praecepta.compiler;

import org.jspecify.annotations.NullMarked;
