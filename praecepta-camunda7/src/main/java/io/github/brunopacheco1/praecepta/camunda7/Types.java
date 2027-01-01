/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetTime;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.feel.YearsAndMonths;
import io.github.brunopacheco1.praecepta.engine.feel.ZonedTime;

/** The types a {@code typeRef} names, in DMN and in Camunda 7. */
final class Types {

    /** The types Camunda 7.24 converts values to; any other it ignores, {@code number} among them. */
    private static final Set<String> CONVERTED = Set.of("string", "boolean", "integer", "long", "double", "date");

    private Types() {
    }

    /** The built-in type a {@code typeRef} names, as Praecepta reads it, or null if it names none. */
    static @Nullable ColumnType builtIn(String typeRef) {
        return switch (localName(typeRef).toLowerCase(Locale.ROOT)) {
            case "string" -> ColumnType.STRING;
            case "number", "integer", "long", "double", "decimal", "int" -> ColumnType.NUMBER;
            case "boolean" -> ColumnType.BOOLEAN;
            case "date" -> ColumnType.DATE;
            case "time" -> ColumnType.TIME;
            case "datetime", "date and time" -> ColumnType.DATE_TIME;
            case "daytimeduration", "days and time duration" -> ColumnType.DAY_TIME_DURATION;
            case "yearmonthduration", "years and months duration" -> ColumnType.YEAR_MONTH_DURATION;
            default -> null;
        };
    }

    /** Whether Camunda 7 converts values to the type: it looks up the whole {@code typeRef}, in lower case and as it is otherwise. */
    static boolean isConverted(String typeRef) {
        return CONVERTED.contains(typeRef.toLowerCase(Locale.ROOT));
    }

    /** Whether Camunda 7 converts values to a whole number of the type. */
    static boolean isWhole(String typeRef) {
        return Set.of("integer", "long").contains(typeRef.toLowerCase(Locale.ROOT));
    }

    /** A type's name without its namespace prefix. */
    static String localName(String typeRef) {
        return typeRef.substring(typeRef.indexOf(':') + 1).strip();
    }

    /** The {@code typeRef} of a built-in type. */
    static String typeRef(ColumnType type) {
        return switch (type) {
            case DATE_TIME -> "dateTime";
            case DAY_TIME_DURATION -> "dayTimeDuration";
            case YEAR_MONTH_DURATION -> "yearMonthDuration";
            default -> type.feelName();
        };
    }

    /** The type of a FEEL literal's value, or null for one no column holds. */
    static @Nullable ColumnType of(Object literal) {
        return switch (literal) {
            case String text -> ColumnType.STRING;
            case BigDecimal number -> ColumnType.NUMBER;
            case Boolean truth -> ColumnType.BOOLEAN;
            case LocalDate date -> ColumnType.DATE;
            case LocalTime time -> ColumnType.TIME;
            case OffsetTime time -> ColumnType.TIME;
            case ZonedTime time -> ColumnType.TIME;
            case LocalDateTime dateTime -> ColumnType.DATE_TIME;
            case ZonedDateTime dateTime -> ColumnType.DATE_TIME;
            case Duration duration -> ColumnType.DAY_TIME_DURATION;
            case YearsAndMonths duration -> ColumnType.YEAR_MONTH_DURATION;
            default -> null;
        };
    }
}
