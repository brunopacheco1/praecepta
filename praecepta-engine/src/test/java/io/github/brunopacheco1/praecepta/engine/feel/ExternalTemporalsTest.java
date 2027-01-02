/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

import javax.xml.datatype.DatatypeConstants;
import javax.xml.datatype.DatatypeFactory;
import javax.xml.datatype.XMLGregorianCalendar;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;

/** FEEL's dates, times and durations as the types of {@code javax.xml.datatype} that DMN 1.5 maps them to (Table 47), and back. */
@Timeout(30)
class ExternalTemporalsTest {

    private static final String CALENDAR = "javax.xml.datatype.XMLGregorianCalendar";
    private static final String DURATION = "javax.xml.datatype.Duration";
    private static final Object NONE = ExternalValues.NOT_CONVERTED;
    private static final DatatypeFactory XML = DatatypeFactory.newDefaultInstance();
    private static final int UNSET = DatatypeConstants.FIELD_UNDEFINED;

    private final List<String> errors = new ArrayList<>();
    private final Env env = Env.detached(errors::add);

    private Object toJava(Object value, String type) {
        return ExternalValues.toJava(value, type, env);
    }

    private Object toFeel(Object value) {
        return ExternalValues.toFeel(value, env);
    }

    private static Object feel(String literal) {
        return FeelExpression.parse("@\"" + literal + "\"").evaluate(name -> null);
    }

    private static XMLGregorianCalendar calendar(String text) {
        return XML.newXMLGregorianCalendar(text);
    }

    private static XMLGregorianCalendar changed(String text, Consumer<XMLGregorianCalendar> change) {
        var calendar = calendar(text);
        change.accept(calendar);
        return calendar;
    }

    // ---- FEEL to Java -------------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "2027-01-31                              | date     | 2027-01-31",
            "-0044-03-15                             | date     | -0044-03-15",
            "-0004-02-29                             | date     | -0004-02-29",
            "12027-01-31                             | date     | 12027-01-31",
            "999999999-12-31                         | date     | 999999999-12-31",
            "-999999999-01-01                        | date     | -999999999-01-01",
            "10:30:00                                | time     | 10:30:00",
            "10:30:00Z                               | time     | 10:30:00Z",
            "10:30:00-14:00                          | time     | 10:30:00-14:00",
            "10:30:00.5                              | time     | 10:30:00.5",
            "10:30:00.000000001+05:30                | time     | 10:30:00.000000001+05:30",
            "10:30:00@Etc/UTC                        | time     | 10:30:00Z",
            "2027-01-31T10:30:00                     | dateTime | 2027-01-31T10:30:00",
            "2027-01-31T10:30:00Z                    | dateTime | 2027-01-31T10:30:00Z",
            "2027-01-31T10:30:00.123456789+14:00     | dateTime | 2027-01-31T10:30:00.123456789+14:00",
            // the offset of the zone at that moment, in winter and in summer
            "2027-01-31T10:30:00@Europe/Paris        | dateTime | 2027-01-31T10:30:00+01:00",
            "2027-07-31T10:30:00@Europe/Paris        | dateTime | 2027-07-31T10:30:00+02:00",
            "12027-01-31T10:30:00                    | dateTime | 12027-01-31T10:30:00",
            // FEEL reads 24:00 as the start of the next day
            "2027-12-31T24:00:00                     | dateTime | 2028-01-01T00:00:00"})
    void a_date_a_time_and_a_date_and_time_become_a_calendar_of_the_same_fields(String value, String type, String expected) {
        for (var parameter : List.of(CALENDAR, "java.lang.Object")) {
            assertThat(toJava(feel(value), parameter)).isInstanceOfSatisfying(XMLGregorianCalendar.class, calendar -> {
                assertThat(calendar.toXMLFormat()).isEqualTo(expected);
                assertThat(calendar.getXMLSchemaType().getLocalPart()).isEqualTo(type);
                assertThat(calendar.isValid()).isTrue();
            });
        }
        assertThat(errors).isEmpty();
    }

    static Stream<Object> a_date_or_time_without_an_exact_calendar_does_not_convert() {
        return Stream.of(
                // a zone whose offset changes gives a time no offset
                feel("10:30:00@Europe/Paris"),
                // an offset with seconds, one beyond 14 hours, and zones that had or have such an offset
                OffsetTime.of(10, 30, 0, 0, ZoneOffset.ofHoursMinutesSeconds(1, 0, 1)), OffsetTime.of(10, 30, 0, 0, ZoneOffset.ofHours(15)),
                new ZonedTime(LocalTime.NOON, ZoneId.of("UTC-18:00")),
                feel("1800-01-01T00:00:00@Europe/Paris"), feel("1800-01-01T00:00:00@America/Sitka"),
                ZonedDateTime.of(2027, 1, 1, 0, 0, 0, 0, ZoneOffset.ofTotalSeconds(-14 * 3600 - 60)),
                // XML Schema 1.0 has no year 0
                LocalDate.of(0, 1, 1), LocalDateTime.of(0, 1, 1, 0, 0));
    }

    @ParameterizedTest
    @MethodSource
    void a_date_or_time_without_an_exact_calendar_does_not_convert(Object value) {
        assertThat(toJava(value, CALENDAR)).isSameAs(NONE);
        assertThat(toJava(value, "java.lang.Object")).isSameAs(NONE);
        assertThat(toJava(List.of(value), "java.util.List")).isSameAs(NONE);
    }

    /** Two durations of Java are equal when they take the same time, so this compares each field. */
    private static String fields(javax.xml.datatype.Duration duration) {
        var fields = Stream.of(DatatypeConstants.YEARS, DatatypeConstants.MONTHS, DatatypeConstants.DAYS, DatatypeConstants.HOURS,
                DatatypeConstants.MINUTES, DatatypeConstants.SECONDS);
        return duration.getSign() + " " + fields.map(field -> String.valueOf(duration.getField(field))).toList();
    }

    static Stream<Arguments> a_duration_becomes_one_of_the_same_kind() {
        return Stream.of(
                Arguments.of(feel("P1DT25H"), "dayTimeDuration", "1 [null, null, 2, 1, 0, 0]"),
                Arguments.of(feel("-PT1M0.25S"), "dayTimeDuration", "-1 [null, null, 0, 0, 1, 0.25]"),
                Arguments.of(feel("PT0.000000001S"), "dayTimeDuration", "1 [null, null, 0, 0, 0, 1E-9]"),
                Arguments.of(feel("-PT0.000000001S"), "dayTimeDuration", "-1 [null, null, 0, 0, 0, 1E-9]"),
                Arguments.of(feel("PT0S"), "dayTimeDuration", "0 [null, null, 0, 0, 0, 0]"),
                Arguments.of(feel("P40D"), "dayTimeDuration", "1 [null, null, 40, 0, 0, 0]"),
                Arguments.of(Duration.ofSeconds(Long.MIN_VALUE), "dayTimeDuration", "-1 [null, null, 106751991167300, 15, 30, 8]"),
                Arguments.of(Duration.ofSeconds(Long.MAX_VALUE, 999_999_999), "dayTimeDuration",
                        "1 [null, null, 106751991167300, 15, 30, 7.999999999]"),
                Arguments.of(feel("P14M"), "yearMonthDuration", "1 [1, 2, null, null, null, null]"),
                Arguments.of(feel("-P14M"), "yearMonthDuration", "-1 [1, 2, null, null, null, null]"),
                Arguments.of(feel("P0M"), "yearMonthDuration", "0 [0, 0, null, null, null, null]"),
                Arguments.of(new YearsAndMonths(Long.MIN_VALUE), "yearMonthDuration", "-1 [768614336404564650, 8, null, null, null, null]"));
    }

    /** What a duration passed to a function that returns it is then: itself, but for the one of each kind that has no opposite. */
    private static Object comesBackAs(Object duration) {
        return duration.equals(Duration.ofSeconds(Long.MIN_VALUE)) || duration.equals(new YearsAndMonths(Long.MIN_VALUE)) ? NONE : duration;
    }

    @ParameterizedTest
    @MethodSource
    void a_duration_becomes_one_of_the_same_kind(Object value, String type, String fields) {
        for (var parameter : List.of(DURATION, "java.lang.Object")) {
            assertThat(toJava(value, parameter)).isInstanceOfSatisfying(javax.xml.datatype.Duration.class, duration -> {
                assertThat(duration.getXMLSchemaType().getLocalPart()).isEqualTo(type);
                assertThat(fields(duration)).isEqualTo(fields);
                assertThat(toFeel(duration)).isEqualTo(comesBackAs(value));
            });
        }
    }

    @Test
    void a_value_of_another_type_does_not_convert() {
        var date = LocalDate.EPOCH;
        for (var value : List.of(Duration.ofDays(1), new YearsAndMonths(1), "2027-01-01", BigDecimal.ONE, List.of(date), new Date(0))) {
            assertThat(toJava(value, CALENDAR)).as("%s", value).isSameAs(NONE);
        }
        for (var value : List.of(date, LocalTime.NOON, "P1D", BigDecimal.ONE, List.of(Duration.ZERO))) {
            assertThat(toJava(value, DURATION)).as("%s", value).isSameAs(NONE);
        }
        for (var value : List.of(date, LocalTime.NOON, LocalDateTime.MIN, Duration.ZERO, new YearsAndMonths(1))) {
            assertThat(toJava(value, "java.lang.String")).as("%s", value).isSameAs(NONE);
            assertThat(toJava(value, "long")).as("%s", value).isSameAs(NONE);
        }
        assertThat(toJava(new Date(0), "java.lang.Object")).isSameAs(NONE);
    }

    @Test
    void they_convert_in_arrays_lists_and_contexts() {
        var date = LocalDate.of(2027, 1, 31);
        var xml = calendar("2027-01-31");
        var day = XML.newDuration("P1DT0H0M0S");

        assertThat((XMLGregorianCalendar[]) toJava(Arrays.asList(date, null), CALENDAR + "[]")).containsExactly(xml, null);
        assertThat((XMLGregorianCalendar[]) toJava(date, CALENDAR + "[]")).containsExactly(xml);
        assertThat((javax.xml.datatype.Duration[]) toJava(List.of(Duration.ofDays(1)), DURATION + "[]")).containsExactly(day);
        assertThat((Object[]) toJava(List.of(date, Duration.ofDays(1)), "java.lang.Object[]")).containsExactly(xml, day);
        assertThat(toJava(List.of(date, Map.of("d", Duration.ofDays(1))), "java.util.List")).isEqualTo(List.of(xml, Map.of("d", day)));
        assertThat(toFeel(List.of(xml, Map.of("d", day)))).isEqualTo(List.of(date, Map.of("d", Duration.ofDays(1))));
        assertThat(toJava(List.of(date, Duration.ofDays(1)), CALENDAR + "[]")).isSameAs(NONE);
    }

    @Test
    void each_call_gets_a_calendar_of_its_own_as_a_calendar_can_be_changed() {
        var functions = ExternalFunctions.builder().add("a.B.next(" + CALENDAR + ")", a -> {
            var calendar = (XMLGregorianCalendar) a[0];
            calendar.setYear(calendar.getYear() + 1);
            return calendar;
        }).add("a.B.first(java.util.List)", a -> {
            var calendar = (XMLGregorianCalendar) ((List<?>) a[0]).getFirst();
            calendar.setYear(1);
            return calendar;
        }).build();
        var scope = FeelExpression.scope(List.of(), Map.of()).externalFunctions(functions);
        var text = """
                {next: function(d) external {java: {class: "a.B", method signature: "next(%s)"}},
                 first: function(ds) external {java: {class: "a.B", method signature: "first(java.util.List)"}},
                 d: @"2027-01-31", r: [next(d), next(d), first([d]), first([d, d]), d]}.r""".formatted(CALENDAR);

        var next = LocalDate.of(2028, 1, 31);
        var first = LocalDate.of(1, 1, 31);
        assertThat(FeelExpression.parse(text, scope).evaluate(name -> null, errors::add))
                .isEqualTo(List.of(next, next, first, first, LocalDate.of(2027, 1, 31)));
        assertThat(errors).isEmpty();
    }

    // ---- Java to FEEL -------------------------------------------------------------------------------

    static Stream<Arguments> a_calendar_becomes_the_date_or_time_of_its_fields() {
        return Stream.of(
                Arguments.of(calendar("2027-01-31"), LocalDate.of(2027, 1, 31)),
                Arguments.of(calendar("-0044-03-15"), LocalDate.of(-44, 3, 15)),
                Arguments.of(calendar("999999999-12-31"), LocalDate.of(999_999_999, 12, 31)),
                Arguments.of(calendar("10:30:00"), LocalTime.of(10, 30)),
                Arguments.of(calendar("10:30:00.000"), LocalTime.of(10, 30)),
                Arguments.of(calendar("10:30:00.1234567890000+01:00"), OffsetTime.of(10, 30, 0, 123_456_789, ZoneOffset.ofHours(1))),
                Arguments.of(calendar("2027-01-31T10:30:00"), LocalDateTime.of(2027, 1, 31, 10, 30)),
                Arguments.of(calendar("2027-01-31T10:30:00Z"), ZonedDateTime.of(2027, 1, 31, 10, 30, 0, 0, ZoneOffset.UTC)),
                Arguments.of(calendar("2027-01-31T10:30:00-14:00"), ZonedDateTime.of(2027, 1, 31, 10, 30, 0, 0, ZoneOffset.ofHours(-14))),
                // the JDK reads 24:00 as the start of the next day, which a time does not have
                Arguments.of(calendar("2027-12-31T24:00:00"), LocalDateTime.of(2028, 1, 1, 0, 0)),
                Arguments.of(calendar("24:00:00"), LocalTime.MIDNIGHT),
                Arguments.of(changed("2027-01-31T10:00:00", calendar -> calendar.setTime(24, 0, 0)), LocalDateTime.of(2027, 2, 1, 0, 0)));
    }

    @ParameterizedTest
    @MethodSource
    void a_calendar_becomes_the_date_or_time_of_its_fields(XMLGregorianCalendar calendar, Object expected) {
        assertThat(toFeel(calendar)).isEqualTo(expected);
        assertThat(toFeel(calendar)).hasSameClassAs(expected);
        assertThat(errors).isEmpty();
    }

    static Stream<Object> a_calendar_without_an_exact_value_in_feel_does_not_convert() {
        return Stream.of(
                // a year, a month of a year, a day of a month...; no field at all; a date with half a time
                calendar("2027"), calendar("2027-02"), calendar("--02-28"), calendar("---31"), calendar("--02"), XML.newXMLGregorianCalendar(),
                XML.newXMLGregorianCalendar(BigInteger.TWO, 1, 1, 10, 30, UNSET, null, UNSET),
                changed("2027-01-31", calendar -> calendar.setFractionalSecond(new BigDecimal("0.5"))),
                changed("2027-01-31T10:30:00", calendar -> calendar.setDay(UNSET)),
                // a date of FEEL has no offset
                calendar("2027-01-31Z"), calendar("2027-01-31+01:00"),
                // more digits than nanoseconds have, a leap second, and a fraction that is a whole second
                calendar("10:30:00.0000000001"), calendar("10:30:60"),
                XML.newXMLGregorianCalendar(null, UNSET, UNSET, 10, 30, 0, BigDecimal.ONE, UNSET),
                // years beyond those of FEEL (10.3.2.3.5), and the year 0, which the JDK takes for none
                calendar("1000000000-01-01"), calendar("999999999-12-31T24:00:00"),
                changed("2027-01-31", calendar -> calendar.setYear(0)),
                // a day its month does not have
                changed("2027-01-31", calendar -> calendar.setMonth(2)),
                new OwnCalendar(calendar("2027-01-31T10:30:00+01:00"), null, 841));
    }

    @ParameterizedTest
    @MethodSource
    void a_calendar_without_an_exact_value_in_feel_does_not_convert(XMLGregorianCalendar calendar) {
        assertThat(toFeel(calendar)).isSameAs(NONE);
        assertThat(toFeel(List.of(calendar))).isSameAs(NONE);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "P1DT2H          | P1DT2H", "PT36H    | P1DT12H", "-PT0.5S | -PT0.5S", "PT0.1234567890000S | PT0.123456789S", "P0D | PT0S", "PT0S | PT0S",
            "P1Y2M           | P1Y2M", "P14M      | P1Y2M", "-P1Y     | -P1Y", "P0Y | P0M", "P0M | P0M", "PT90061S | P1DT1H1M1S"})
    void a_duration_of_one_kind_becomes_feels(String xml, String expected) {
        var value = toFeel(XML.newDuration(xml));
        assertThat(value).isEqualTo(feel(expected)).hasSameClassAs(feel(expected));
    }

    @Test
    void the_least_duration_of_each_kind_that_has_an_opposite_becomes_feels() {
        assertThat(toFeel(XML.newDuration("-PT9223372036854775807.5S"))).isEqualTo(Duration.ofSeconds(-Long.MAX_VALUE).minusMillis(500));
        assertThat(toFeel(XML.newDuration("-PT9223372036854775807.999999999S"))).isEqualTo(Duration.ofSeconds(Long.MIN_VALUE, 1));
        assertThat(toFeel(XML.newDuration("-P768614336404564650Y7M"))).isEqualTo(new YearsAndMonths(-Long.MAX_VALUE));
    }

    private static javax.xml.datatype.Duration seconds(String seconds) {
        return XML.newDuration(true, null, null, BigInteger.ONE, null, null, new BigDecimal(seconds));
    }

    static Stream<Object> a_duration_of_no_kind_or_beyond_feels_does_not_convert() {
        return Stream.of(
                XML.newDuration("P1M1D"), XML.newDuration("P1YT1S"),
                // one with the fields of both kinds set, also where those of one are 0: which kind it is would depend on its value
                XML.newDuration("P1Y2M0D"), XML.newDuration("P0Y0M0DT0H0M0S"), XML.newDuration(3_600_000L),
                XML.newDuration("PT0.0000000001S"), seconds("9223372036854775808"),
                XML.newDuration(false, null, null, null, null, null, new BigDecimal("9223372036854775808.5")),
                // the least that Java's classes hold, which alone have no opposite
                XML.newDuration("-PT9223372036854775808S"), XML.newDuration("-P106751991167300DT15H30M8S"),
                XML.newDurationYearMonth(false, null, new BigInteger("9223372036854775808")), XML.newDuration("-P768614336404564650Y8M"),
                XML.newDurationYearMonth(true, BigInteger.valueOf(Long.MAX_VALUE / 12 + 1), null));
    }

    @ParameterizedTest
    @MethodSource
    void a_duration_of_no_kind_or_beyond_feels_does_not_convert(javax.xml.datatype.Duration duration) {
        assertThat(toFeel(duration)).isSameAs(NONE);
    }

    /** In one test without the values' names: as a text, each would fill the memory, as it would if it were written out to convert it. */
    @Test
    void a_number_of_a_billion_digits_in_a_field_costs_nothing() {
        var huge = BigInteger.TEN.pow(1_000_000);
        for (var value : List.of(
                XML.newXMLGregorianCalendar(huge, 1, 1, 0, 0, 0, null, UNSET),
                XML.newXMLGregorianCalendar(null, UNSET, UNSET, 10, 30, 0, new BigDecimal(BigInteger.ONE, Integer.MAX_VALUE), UNSET),
                new OwnCalendar(calendar("10:30:00"), new BigDecimal("1E+999999999"), null),
                XML.newDurationYearMonth(true, huge, null), XML.newDuration(true, null, null, huge, null, null, null),
                seconds("1E+999999999"), seconds("1E-999999999"))) {
            assertThat(toFeel(value)).withFailMessage("it converts").isSameAs(NONE);
        }
    }

    @Test
    void the_dates_and_durations_of_other_libraries_do_not_convert() {
        for (var result : List.of(LocalDate.EPOCH, LocalTime.NOON, LocalDateTime.MIN, Duration.ZERO, new Date(0), Calendar.getInstance(),
                DatatypeConstants.YEARS)) {
            assertThat(toFeel(result)).as("%s", result).isSameAs(NONE);
        }
    }

    // ---- classes of the application's own -----------------------------------------------------------

    /** A calendar of the application's own class, with another fraction of a second or offset, or that throws (an offset of 0). */
    private static final class OwnCalendar extends XMLGregorianCalendar {
        private final XMLGregorianCalendar fields;
        private final BigDecimal fraction;
        private final Integer timezone;

        OwnCalendar(XMLGregorianCalendar fields, BigDecimal fraction, Integer timezone) {
            this.fields = fields;
            this.fraction = fraction;
            this.timezone = timezone;
        }

        @Override
        public int getTimezone() {
            if (timezone != null && timezone == 0) {
                throw new IllegalStateException("secret row 42");
            }
            return timezone != null ? timezone : fields.getTimezone();
        }

        @Override
        public BigDecimal getFractionalSecond() {
            return fraction != null ? fraction : fields.getFractionalSecond();
        }

        @Override
        public BigInteger getEon() {
            return fields.getEon();
        }

        @Override
        public int getYear() {
            return fields.getYear();
        }

        @Override
        public BigInteger getEonAndYear() {
            return fields.getEonAndYear();
        }

        @Override
        public int getMonth() {
            return fields.getMonth();
        }

        @Override
        public int getDay() {
            return fields.getDay();
        }

        @Override
        public int getHour() {
            return fields.getHour();
        }

        @Override
        public int getMinute() {
            return fields.getMinute();
        }

        @Override
        public int getSecond() {
            return fields.getSecond();
        }

        @Override
        public boolean isValid() {
            return true;
        }

        @Override
        public void clear() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void reset() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setYear(BigInteger year) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setYear(int year) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setMonth(int month) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setDay(int day) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setTimezone(int offset) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setHour(int hour) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setMinute(int minute) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setSecond(int second) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setMillisecond(int millisecond) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setFractionalSecond(BigDecimal fractional) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int compare(XMLGregorianCalendar other) {
            return fields.compare(other);
        }

        @Override
        public XMLGregorianCalendar normalize() {
            return fields.normalize();
        }

        @Override
        public String toXMLFormat() {
            return fields.toXMLFormat();
        }

        @Override
        public javax.xml.namespace.QName getXMLSchemaType() {
            return fields.getXMLSchemaType();
        }

        @Override
        public void add(javax.xml.datatype.Duration duration) {
            throw new UnsupportedOperationException();
        }

        @Override
        public java.util.GregorianCalendar toGregorianCalendar() {
            return fields.toGregorianCalendar();
        }

        @Override
        public java.util.GregorianCalendar toGregorianCalendar(java.util.TimeZone zone, java.util.Locale locale, XMLGregorianCalendar defaults) {
            return fields.toGregorianCalendar(zone, locale, defaults);
        }

        @Override
        public java.util.TimeZone getTimeZone(int defaultOffset) {
            return fields.getTimeZone(defaultOffset);
        }

        @Override
        public Object clone() {
            return this;
        }
    }

    /** A duration of the application's own class, with one field: the number of days. */
    private static final class OwnDuration extends javax.xml.datatype.Duration {
        private final Number days;

        OwnDuration(Number days) {
            this.days = days;
        }

        @Override
        public int getSign() {
            return 1;
        }

        @Override
        public Number getField(DatatypeConstants.Field field) {
            return field == DatatypeConstants.DAYS ? days : null;
        }

        @Override
        public boolean isSet(DatatypeConstants.Field field) {
            return field == DatatypeConstants.DAYS;
        }

        @Override
        public javax.xml.datatype.Duration add(javax.xml.datatype.Duration other) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void addTo(Calendar calendar) {
            throw new UnsupportedOperationException();
        }

        @Override
        public javax.xml.datatype.Duration multiply(BigDecimal factor) {
            throw new UnsupportedOperationException();
        }

        @Override
        public javax.xml.datatype.Duration negate() {
            throw new UnsupportedOperationException();
        }

        @Override
        public javax.xml.datatype.Duration normalizeWith(Calendar start) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int compare(javax.xml.datatype.Duration other) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean equals(Object other) {
            return this == other;
        }

        @Override
        public int hashCode() {
            return 0;
        }
    }

    @Test
    void a_calendar_or_duration_of_another_class_becomes_feels_own_value_and_what_it_throws_is_left_to_the_caller() {
        assertThat(toFeel(new OwnCalendar(calendar("10:30:00"), new BigDecimal("0.5"), 60)))
                .isEqualTo(OffsetTime.of(10, 30, 0, 500_000_000, ZoneOffset.ofHours(1)));
        assertThat(toFeel(new OwnDuration(BigInteger.TWO))).isEqualTo(Duration.ofDays(2));
        // fields that the class Duration rules out
        assertThat(toFeel(new OwnDuration(BigInteger.TWO.negate()))).isSameAs(NONE);
        assertThat(toFeel(new OwnDuration(2))).isSameAs(NONE);
        var throwing = new OwnCalendar(calendar("10:30:00"), null, 0);
        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> toFeel(throwing));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2027", "10:30:60"})
    void a_function_that_gives_a_calendar_feel_has_no_value_for_gives_null_with_an_error(String text) {
        var functions = ExternalFunctions.builder().add("a.B.f()", a -> calendar(text))
                .add("a.B.g()", a -> new OwnCalendar(calendar("10:30:00"), null, 0)).build();
        var scope = FeelExpression.scope(List.of(), Map.of()).externalFunctions(functions);
        var call = "(function() external {java: {class: \"a.B\", method signature: \"%s()\"}})()";

        assertThat(FeelExpression.parse(call.formatted("f"), scope).evaluate(name -> null, errors::add)).isNull();
        assertThat(FeelExpression.parse(call.formatted("g"), scope).evaluate(name -> null, errors::add)).isNull();
        assertThat(errors).containsExactly("the Java function a.B.f() gave a value FEEL has no type for",
                "the Java function a.B.g() threw java.lang.IllegalStateException");
    }

    // ---- there and back -----------------------------------------------------------------------------

    /** From the first to the last second of FEEL's years (10.3.2.3.6). */
    @Property
    void a_date_and_time_comes_back_as_it_was(@ForAll @LongRange(min = -31_557_014_135_596_800L, max = 31_556_889_832_780_799L) long second,
            @ForAll @IntRange(max = 999_999_999) int nano, @ForAll @IntRange(min = -840, max = 840) int offset) {
        var dateTime = LocalDateTime.ofEpochSecond(second, nano, ZoneOffset.UTC);
        var zone = ZoneOffset.ofTotalSeconds(offset * 60);
        for (var value : List.of(dateTime, dateTime.toLocalDate(), dateTime.toLocalTime(), dateTime.atZone(zone),
                dateTime.toLocalTime().atOffset(zone))) {
            var converted = toJava(value, CALENDAR);
            boolean yearZero = dateTime.getYear() == 0 && !(value instanceof LocalTime || value instanceof OffsetTime);
            assertThat(converted == NONE ? NONE : toFeel(converted)).isEqualTo(yearZero ? NONE : value);
        }
    }

    @Property
    void a_duration_comes_back_as_it_was(@ForAll long amount, @ForAll @IntRange(max = 999_999_999) int nano) {
        for (var value : List.of(Duration.ofSeconds(amount, nano), new YearsAndMonths(amount))) {
            assertThat(toFeel(toJava(value, DURATION))).isEqualTo(comesBackAs(value));
        }
    }
}
