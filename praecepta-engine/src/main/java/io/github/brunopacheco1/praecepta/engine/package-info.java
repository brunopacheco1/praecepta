/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * The entry points: {@link io.github.brunopacheco1.praecepta.engine.PraeceptaEngine}, which evaluates one decision
 * table, and {@link io.github.brunopacheco1.praecepta.engine.DecisionGraph}, which evaluates the decisions of a DMN
 * model; the strategies that bind them to Java types, and their validation reports.
 *
 * <p>Every type in this package is non-null unless it is marked {@code @Nullable} (JSpecify's {@code @NullMarked}).
 */
@NullMarked
package io.github.brunopacheco1.praecepta.engine;

import org.jspecify.annotations.NullMarked;
