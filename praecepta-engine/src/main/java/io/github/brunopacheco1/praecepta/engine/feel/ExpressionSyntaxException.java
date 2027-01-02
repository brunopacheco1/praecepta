/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.io.Serial;

import org.jspecify.annotations.Nullable;

/**
 * Text that is not FEEL (DMN 1.5, 10.3.1.2): an expression or unary tests that do not parse, or nest too deeply.
 */
public class ExpressionSyntaxException extends IllegalArgumentException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** The first name read before the problem; null if none was. */
    private final @Nullable String firstName;

    public ExpressionSyntaxException(String problem) {
        this(problem, null);
    }

    ExpressionSyntaxException(String problem, @Nullable String firstName) {
        super(problem);
        this.firstName = firstName;
    }

    /** The first name the expression reads from outside, where one was read before the problem; else null. */
    @Nullable String firstName() {
        return firstName;
    }
}
