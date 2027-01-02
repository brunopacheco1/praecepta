/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.exceptions;

import java.io.Serial;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * An input value cannot be evaluated: it is outside its column's declared input values (DMN input
 * value list), or it is not a valid value of the column's type (text that does not parse, or a number
 * that is not finite).
 */
public class InvalidInputException extends IllegalArgumentException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** The deepest lists and maps a message writes out: as deep as a graph takes them in a value of any type. */
    private static final int MAX_SHOWN_DEPTH = 64;

    private final String column;
    private final transient @Nullable Object value;

    /** The value is outside the column's declared input values. */
    public InvalidInputException(String column, @Nullable Object value) {
        super("Input %s=%s is not one of the column's allowed input values".formatted(column, shown(value)));
        this.column = column;
        this.value = value;
    }

    /**
     * The value is not a valid value of the column's type.
     *
     * @param problem the end of the message, after "Input column=value", e.g. {@code "is not a valid number"}
     */
    public InvalidInputException(String column, @Nullable Object value, String problem) {
        super("Input %s=%s %s".formatted(column, shown(value), problem));
        this.column = column;
        this.value = value;
    }

    /** What the message shows of a value: the value, but for lists and maps nested too deep to write, or that hold themselves. */
    private static @Nullable Object shown(@Nullable Object value) {
        return nestsBeyond(value, MAX_SHOWN_DEPTH) ? "(a value nested more than %d levels deep)".formatted(MAX_SHOWN_DEPTH) : value;
    }

    private static boolean nestsBeyond(@Nullable Object value, int levels) {
        Collection<?> elements = switch (value) {
            case Map<?, ?> map -> map.values();
            case Collection<?> collection -> collection;
            case null, default -> List.of();
        };
        if (levels == 0 && !elements.isEmpty()) {
            return true;
        }
        for (var element : elements) {
            if (nestsBeyond(element, levels - 1)) {
                return true;
            }
        }
        return false;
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
