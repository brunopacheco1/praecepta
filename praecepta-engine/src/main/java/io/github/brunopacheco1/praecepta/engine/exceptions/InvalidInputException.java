/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.exceptions;

import java.io.Serial;

import org.jspecify.annotations.Nullable;

/**
 * An input value cannot be evaluated: it is outside its column's declared input values (DMN input
 * value list), or it is not a valid value of the column's type (text that does not parse, or a number
 * that is not finite).
 */
public class InvalidInputException extends IllegalArgumentException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final String column;
    private final transient @Nullable Object value;

    /** The value is outside the column's declared input values. */
    public InvalidInputException(String column, @Nullable Object value) {
        super("Input %s=%s is not one of the column's allowed input values".formatted(column, value));
        this.column = column;
        this.value = value;
    }

    /**
     * The value is not a valid value of the column's type.
     *
     * @param problem the end of the message, after "Input column=value", e.g. {@code "is not a valid number"}
     */
    public InvalidInputException(String column, @Nullable Object value, String problem) {
        super("Input %s=%s %s".formatted(column, value, problem));
        this.column = column;
        this.value = value;
    }

    /** The column the value was given for. */
    public String getColumn() {
        return column;
    }

    /**
     * The rejected value, converted to the column's type when it could be read (e.g. a BigDecimal for a number column);
     * null once the exception is deserialized, as the value is not serialized.
     */
    public @Nullable Object getValue() {
        return value;
    }
}
