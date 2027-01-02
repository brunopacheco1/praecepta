/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import javax.xml.datatype.DatatypeConstants;
import javax.xml.datatype.DatatypeFactory;
import javax.xml.datatype.XMLGregorianCalendar;

import org.jspecify.annotations.Nullable;

/**
 * Converts FEEL's dates, times and durations to the types that DMN 1.5 maps them to for a Java function (10.3.2.12,
 * Table 47), {@code XMLGregorianCalendar} and {@code javax.xml.datatype.Duration}, and back: part of
 * {@link ExternalValues}. Each field is the same on both sides, and a value without an exact counterpart is
 * {@link ExternalValues#NOT_CONVERTED}, never cut.
 *
 * <p>Java to FEEL reads the fields alone, as the schema type that these classes tell is an exception for a duration of
 * hours only, and the JDK's calendar holds what is no date or time: {@code 10:30:60}, a fraction that is a whole second,
 * a date with half a time. What a class of the application's own throws is left to the caller.
 */
final class ExternalTemporals {

    private static final int UNSET = DatatypeConstants.FIELD_UNDEFINED;
    private static final int SECONDS_PER_MINUTE = 60;
    private static final int SECONDS_PER_HOUR = 60 * SECONDS_PER_MINUTE;
    private static final BigDecimal SECONDS_PER_DAY = BigDecimal.valueOf(24L * SECONDS_PER_HOUR);
    private static final BigInteger MONTHS_PER_YEAR = BigInteger.valueOf(12);
    private static final int NANO_DIGITS = 9;
    private static final BigInteger NANOS_PER_SECOND = BigInteger.TEN.pow(NANO_DIGITS);

    private ExternalTemporals() {
    }

    // ---- FEEL to Java -------------------------------------------------------------------------------

    /**
     * A new calendar or duration, as a calendar can be changed by the function that gets it; any other value is not
     * converted. A date and time in a named zone has the offset of that zone at that moment, its UTC form (10.3.2.3.6). A
     * time in a zone whose offset changes has none, and is not converted.
     */
    static Object toJava(Object given) {
        return switch (FeelTemporals.atFixedOffset(given)) {
            case LocalDate date -> calendar(date, null, null);
            case LocalTime time -> calendar(null, time, null);
            case OffsetTime time -> calendar(null, time.toLocalTime(), time.getOffset());
            case LocalDateTime dateTime -> calendar(dateTime.toLocalDate(), dateTime.toLocalTime(), null);
            case ZonedDateTime dateTime -> calendar(dateTime.toLocalDate(), dateTime.toLocalTime(), dateTime.getOffset());
            case Duration duration -> duration(duration);
            case YearsAndMonths duration -> duration(duration);
            default -> ExternalValues.NOT_CONVERTED;
        };
    }

    /** A calendar counts an offset in whole minutes up to 14 hours, and has no year 0, which XML Schema 1.0 leaves out. */
    private static Object calendar(@Nullable LocalDate date, @Nullable LocalTime time, @Nullable ZoneOffset offset) {
        int seconds = offset == null ? 0 : offset.getTotalSeconds();
        if (seconds % SECONDS_PER_MINUTE != 0 || !FeelTemporals.isOffsetInRange(seconds) || date != null && date.getYear() == 0) {
            return ExternalValues.NOT_CONVERTED;
        }
        return xml().newXMLGregorianCalendar(
                date == null ? null : BigInteger.valueOf(date.getYear()),
                date == null ? UNSET : date.getMonthValue(),
                date == null ? UNSET : date.getDayOfMonth(),
                time == null ? UNSET : time.getHour(),
                time == null ? UNSET : time.getMinute(),
                time == null ? UNSET : time.getSecond(),
                time == null || time.getNano() == 0 ? null : fraction(time.getNano()),
                offset == null ? UNSET : seconds / SECONDS_PER_MINUTE);
    }

    /** A duration of days, hours, minutes and seconds, each of them set, as 10.3.2.3.7 normalizes it. */
    private static javax.xml.datatype.Duration duration(Duration duration) {
        var total = BigDecimal.valueOf(duration.getSeconds()).add(fraction(duration.getNano())).abs();
        var days = total.divideAndRemainder(SECONDS_PER_DAY);
        int rest = days[1].intValue();
        var seconds = days[1].remainder(BigDecimal.ONE).add(BigDecimal.valueOf(rest % SECONDS_PER_MINUTE));
        return xml().newDuration(!duration.isNegative(), null, null, days[0].toBigInteger(), BigInteger.valueOf(rest / SECONDS_PER_HOUR),
                BigInteger.valueOf(rest % SECONDS_PER_HOUR / SECONDS_PER_MINUTE), seconds);
    }

    /** A duration of years and months, both of them set, as 10.3.2.3.8 normalizes it. */
    private static javax.xml.datatype.Duration duration(YearsAndMonths duration) {
        var years = BigInteger.valueOf(duration.months()).abs().divideAndRemainder(MONTHS_PER_YEAR);
        return xml().newDuration(duration.months() >= 0, years[0], years[1], null, null, null, null);
    }

    private static BigDecimal fraction(int nanos) {
        return BigDecimal.valueOf(nanos, NANO_DIGITS).stripTrailingZeros();
    }

    /** The JDK's own factory, found by no name: a new one each time, as nothing says that one may serve several threads. */
    private static DatatypeFactory xml() {
        return DatatypeFactory.newDefaultInstance();
    }

    // ---- Java to FEEL -------------------------------------------------------------------------------

    /** The date, the time or the date and time whose fields, all of them and no other, the calendar has. */
    static Object toFeel(XMLGregorianCalendar calendar) {
        try {
            var date = date(calendar);
            var time = time(calendar);
            int minutes = calendar.getTimezone();
            // the JDK takes the year 0, and no other year of FEEL, for invalid
            if (time == null && minutes != UNSET || !calendar.isValid()) {
                return ExternalValues.NOT_CONVERTED;
            }
            if (time == null) {
                return date == null ? ExternalValues.NOT_CONVERTED : date;
            }
            if (minutes == UNSET) {
                return date == null ? time : LocalDateTime.of(date, time);
            }
            int seconds = Math.multiplyExact(minutes, SECONDS_PER_MINUTE);
            if (!FeelTemporals.isOffsetInRange(seconds)) {
                return ExternalValues.NOT_CONVERTED;
            }
            var offset = ZoneOffset.ofTotalSeconds(seconds);
            return date == null ? OffsetTime.of(time, offset) : ZonedDateTime.of(date, time, offset);
        } catch (DateTimeException | ArithmeticException e) {
            return ExternalValues.NOT_CONVERTED;
        }
    }

    /** The date; null if none of its fields is set. An unset one is no month and no day, as one out of its range is none. */
    private static @Nullable LocalDate date(XMLGregorianCalendar calendar) {
        var year = calendar.getEonAndYear();
        int month = calendar.getMonth();
        int day = calendar.getDay();
        if (year == null) {
            if (month == UNSET && day == UNSET) {
                return null;
            }
            throw new DateTimeException("a month or a day without a year");
        }
        return LocalDate.of(year.intValueExact(), month, day);
    }

    /** The time; null if none of its fields is set. */
    private static @Nullable LocalTime time(XMLGregorianCalendar calendar) {
        int hour = calendar.getHour();
        int minute = calendar.getMinute();
        int second = calendar.getSecond();
        var fraction = calendar.getFractionalSecond();
        if (hour == UNSET && minute == UNSET && second == UNSET && fraction == null) {
            return null;
        }
        return LocalTime.of(hour, minute, second, fraction == null ? 0 : nanos(fraction).intValueExact());
    }

    /**
     * The duration of the kind whose fields it has; one with fields of both kinds set, also where they are 0, is of neither.
     * The sign comes last, so that the one duration of each kind that has no opposite, {@link Long#MIN_VALUE} months or
     * seconds, does not convert.
     */
    static Object toFeel(javax.xml.datatype.Duration duration) {
        var years = duration.getField(DatatypeConstants.YEARS);
        var months = duration.getField(DatatypeConstants.MONTHS);
        var days = duration.getField(DatatypeConstants.DAYS);
        var hours = duration.getField(DatatypeConstants.HOURS);
        var minutes = duration.getField(DatatypeConstants.MINUTES);
        var seconds = duration.getField(DatatypeConstants.SECONDS);
        boolean ofMonths = years != null || months != null;
        boolean ofDays = days != null || hours != null || minutes != null || seconds != null;
        if (ofMonths == ofDays) {
            return ExternalValues.NOT_CONVERTED;
        }
        boolean negative = duration.getSign() < 0;
        try {
            if (ofMonths) {
                var total = amount(years).multiply(new BigDecimal(MONTHS_PER_YEAR)).add(amount(months));
                long length = total.longValueExact();
                return new YearsAndMonths(negative ? -length : length);
            }
            var total = amount(days).multiply(SECONDS_PER_DAY).add(amount(hours).multiply(BigDecimal.valueOf(SECONDS_PER_HOUR)))
                    .add(amount(minutes).multiply(BigDecimal.valueOf(SECONDS_PER_MINUTE))).add(amount(seconds));
            var nanos = nanos(total).divideAndRemainder(NANOS_PER_SECOND);
            var length = Duration.ofSeconds(nanos[0].longValueExact(), nanos[1].longValue());
            return negative ? length.negated() : length;
        } catch (ArithmeticException e) {
            return ExternalValues.NOT_CONVERTED;
        }
    }

    /** A field of a duration, 0 if it is not set; the class Duration gives a BigInteger, and a BigDecimal for the seconds. */
    private static BigDecimal amount(@Nullable Number field) {
        return switch (field) {
            case null -> BigDecimal.ZERO;
            case BigInteger number when number.signum() >= 0 -> bounded(new BigDecimal(ExternalValues.plain(number)));
            case BigDecimal number when number.signum() >= 0 -> bounded(ExternalValues.plain(number));
            default -> throw new ArithmeticException("not a field of a duration");
        };
    }

    /** A number of seconds as nanoseconds. */
    private static BigInteger nanos(BigDecimal seconds) {
        return bounded(ExternalValues.plain(seconds)).movePointRight(NANO_DIGITS).toBigIntegerExact();
    }

    /** The number, unless its exponent is beyond those of FEEL's numbers: 1E+999999999 would be written out as a billion digits. */
    private static BigDecimal bounded(BigDecimal number) {
        if (!FeelNumbers.isDecimal128(number)) {
            throw new ArithmeticException("beyond FEEL's numbers");
        }
        return number;
    }
}
