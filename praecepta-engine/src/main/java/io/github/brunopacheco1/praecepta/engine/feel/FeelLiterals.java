/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;

/**
 * Writes column values ({@code String}, {@code BigDecimal}, {@code LocalDate}, {@code Boolean},
 * {@code LocalTime}, {@code OffsetTime}, {@link ZonedTime}, {@code LocalDateTime}, {@code ZonedDateTime}, {@code Duration},
 * {@link YearsAndMonths}) as FEEL literals, or as the plain text that outputs and map-based inputs use.
 * {@link FeelTemporals} reads times and date-times back from that text.
 */
public final class FeelLiterals {

    private static final int SECONDS_PER_DAY = 86_400;

    private FeelLiterals() {
    }

    /**
     * The FEEL literal of a value: {@code "PT"} (escaped), {@code 2.5}, {@code true},
     * {@code date("2025-01-31")}, {@code time("08:30:00")}, {@code time("08:30:00+01:00")}, {@code time("08:30:00@Europe/Paris")},
     * {@code date and time("2025-01-31T08:30:00")}, {@code date and time("2025-01-31T08:30:00Z")},
     * {@code date and time("2025-01-31T08:30:00@Europe/Paris")}, {@code duration("P1DT2H")},
     * {@code duration("P1Y2M")}, or {@code null}.
     */
    public static String literal(@Nullable Object value) {
        return switch (value) {
            case null -> "null";
            case String text -> "\"" + FeelStrings.escaped(text) + "\"";
            case LocalDate date -> invocation("date", text(date));
            case LocalTime time -> invocation("time", text(time));
            case OffsetTime time -> invocation("time", text(time));
            case ZonedTime time -> invocation("time", time.toString());
            case LocalDateTime dateTime -> invocation("date and time", text(dateTime));
            // FEEL has no literal for the later of two equal local times in a zone: the offset keeps its instant
            case ZonedDateTime dateTime -> invocation("date and time", isLaterAtOverlap(dateTime)
                    ? year(DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(dateTime)) : text(dateTime));
            case Duration duration -> invocation("duration", text(duration));
            case YearsAndMonths duration -> invocation("duration", duration.toString());
            case Object other -> text(other); // numbers and booleans
        };
    }

    /** A date time literal: the function that reads its string, invoked on it, as in {@code date("2025-01-31")}. */
    private static String invocation(String function, String text) {
        return function + "(\"" + text + "\")";
    }

    /**
     * The plain text of a value: decimals without an exponent, ISO dates and times with their seconds, a year of more
     * than four digits without a {@code +} (XML Schema's {@code 99999-12-31}, DMN 1.5, 10.3.4.1)
     * and, if they have one, their offset ({@code 08:30:00Z}, {@code 2025-01-31T08:30:00+01:00}) or zone
     * id as FEEL writes it ({@code 2025-01-31T08:30:00@Europe/Paris}), ISO durations as FEEL writes them
     * ({@code P1DT2H}, {@code P1Y2M}). A date-time whose local time occurs twice in its zone, as clocks go
     * back, and that is the later of the two, is written with its offset and zone id
     * ({@code 2025-10-26T02:30:00+01:00[Europe/Paris]}): the zone id alone would read back as the earlier
     * one. {@link FeelTemporals#parseDateTime} reads all of them back to the same instant.
     */
    public static String text(Object value) {
        return switch (value) {
            case BigDecimal number -> number.toPlainString();
            case Duration duration -> durationText(duration);
            case LocalTime time -> DateTimeFormatter.ISO_LOCAL_TIME.format(time);
            case OffsetTime time -> DateTimeFormatter.ISO_OFFSET_TIME.format(time);
            case LocalDate date -> year(date.toString());
            case LocalDateTime dateTime -> year(DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(dateTime));
            case ZonedDateTime dateTime when dateTime.getZone() instanceof ZoneOffset ->
                    year(DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(dateTime));
            case ZonedDateTime dateTime when isLaterAtOverlap(dateTime) -> year(DateTimeFormatter.ISO_ZONED_DATE_TIME.format(dateTime));
            case ZonedDateTime dateTime -> year(DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(dateTime)) + "@" + dateTime.getZone().getId();
            default -> value.toString();
        };
    }

    /**
     * A date or date and time as Java's ISO form writes it, its year as XML Schema writes one (DMN 1.5, 10.3.4.1):
     * without the {@code +} Java puts before more than four digits ({@code 99999-12-31}), which
     * {@link FeelTemporals#parseDate} rejects.
     */
    private static String year(String iso) {
        return iso.startsWith("+") ? iso.substring(1) : iso;
    }

    /**
     * Reads a value of a column type back from its plain text, as {@link #text} writes it and as rules' outputs
     * and map-based inputs hold it: a number ({@code 2.5}), {@code true} or {@code false}, an ISO date, a time
     * or date-time with or without a time zone (as {@link FeelTemporals} reads them), or a duration
     * ({@code P1DT2H}, {@code P1Y2M}). A string is its own value; other text is read without its surrounding
     * whitespace.
     *
     * @return a {@code String}, {@code BigDecimal}, {@code Boolean}, {@code LocalDate}, {@code LocalTime},
     *         {@code OffsetTime} or {@link ZonedTime}, {@code LocalDateTime} or {@code ZonedDateTime}, {@code Duration}, or
     *         {@link YearsAndMonths}
     * @throws IllegalArgumentException if the text is not a value of the type
     */
    public static Object value(String text, ColumnType type) {
        if (type == ColumnType.STRING) {
            return text;
        }
        var value = text.strip();
        try {
            return switch (type) {
                case NUMBER -> new BigDecimal(value);
                case BOOLEAN -> bool(value);
                case DATE -> FeelTemporals.parseDate(value);
                case TIME -> FeelTemporals.parseTime(value);
                case DATE_TIME -> FeelTemporals.parseDateTime(value);
                case DAY_TIME_DURATION -> Duration.parse(value);
                case YEAR_MONTH_DURATION -> YearsAndMonths.parse(value);
                case STRING -> text;
            };
        } catch (IllegalArgumentException | DateTimeException e) {
            throw new IllegalArgumentException("'%s' is not a %s".formatted(text, type.feelName()), e);
        }
    }

    private static Boolean bool(String text) {
        return switch (text) {
            case "true" -> Boolean.TRUE;
            case "false" -> Boolean.FALSE;
            default -> throw new IllegalArgumentException("not a boolean");
        };
    }

    /** Whether the date-time's local time occurs twice in its zone (clocks going back), and it is the later one. */
    private static boolean isLaterAtOverlap(ZonedDateTime dateTime) {
        return !dateTime.equals(dateTime.withEarlierOffsetAtOverlap());
    }

    /** A days and time duration with its days, as FEEL writes it: {@code P1DT2H30M}, {@code -PT0.5S}, {@code PT0S}. */
    private static String durationText(Duration duration) {
        if (duration.isZero()) {
            return "PT0S";
        }
        // the days first, rounded toward zero, and then without the sign: the least duration has no absolute value
        long whole = duration.isNegative() && duration.getNano() != 0 ? duration.getSeconds() + 1 : duration.getSeconds();
        long days = whole / SECONDS_PER_DAY;
        var time = duration.minusDays(days).abs();
        var text = new StringBuilder(duration.isNegative() ? "-P" : "P");
        if (days != 0) {
            text.append(Math.abs(days)).append('D');
        }
        if (!time.isZero()) {
            text.append('T');
            if (time.toHoursPart() != 0) {
                text.append(time.toHoursPart()).append('H');
            }
            if (time.toMinutesPart() != 0) {
                text.append(time.toMinutesPart()).append('M');
            }
            if (time.toSecondsPart() != 0 || time.toNanosPart() != 0) {
                var seconds = BigDecimal.valueOf(time.toSecondsPart()).add(BigDecimal.valueOf(time.toNanosPart(), 9));
                text.append(seconds.stripTrailingZeros().toPlainString()).append('S');
            }
        }
        return text.toString();
    }
}
