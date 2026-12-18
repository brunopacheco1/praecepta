/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.tck;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import org.w3c.dom.Element;

import io.github.brunopacheco1.praecepta.engine.feel.FeelTemporals;
import io.github.brunopacheco1.praecepta.engine.feel.YearsAndMonths;
import org.jspecify.annotations.NullUnmarked;

/** A value in a TCK test file: an input node, an expected result, or a result computed by Praecepta. */
// internal, and not null-checked: it carries the null values that DMN and the kit's files have (package-info)
@NullUnmarked
sealed interface TckValue {

    String XSI = "http://www.w3.org/2001/XMLSchema-instance";

    /** The kinds of simple value {@link #kind} names. */
    String STRING = "string";
    String BOOLEAN = "boolean";
    String DATETIME = "datetime";
    String DURATION = "duration";

    /** No value: {@code xsi:nil}, a missing input, or no matching rule. */
    record Nil() implements TckValue {
        @Override
        public String toString() {
            return "null";
        }
    }

    /**
     * @param type the XML Schema type without prefix ({@code string}, {@code decimal}, {@code date}...),
     *             or empty if not given
     */
    record Simple(String type, String text) implements TckValue {
        @Override
        public String toString() {
            return type.equals(STRING) ? '"' + text + '"' : text;
        }
    }

    /** A context: the outputs of a multi-output table, or a structured input. */
    record Components(Map<String, TckValue> values) implements TckValue {
        @Override
        public String toString() {
            return values.entrySet().stream().map(e -> e.getKey() + ": " + e.getValue()).collect(Collectors.joining(", ", "{", "}"));
        }
    }

    /** A list: the outputs of a multi-hit table, or a list input. */
    record Items(List<TckValue> values) implements TckValue {
        @Override
        public String toString() {
            return values.toString();
        }
    }

    TckValue NIL = new Nil();

    /** Reads the value held by an {@code inputNode}, {@code expected}, {@code component} or {@code item}. */
    static TckValue read(Element holder) {
        var components = new LinkedHashMap<String, TckValue>();
        for (var child : TckXml.children(holder)) {
            switch (child.getLocalName()) {
                case "value" -> {
                    return "true".equals(child.getAttributeNS(XSI, "nil")) ? NIL : new Simple(xsiType(child), child.getTextContent());
                }
                case "list" -> {
                    var items = new ArrayList<TckValue>();
                    TckXml.children(child, "item").forEach(item -> items.add(read(item)));
                    return new Items(items);
                }
                case "component" -> components.put(child.getAttribute("name"), read(child));
                default -> {
                    // documentation and other annotations
                }
            }
        }
        return components.isEmpty() ? NIL : new Components(components);
    }

    private static String xsiType(Element value) {
        var type = value.getAttributeNS(XSI, "type");
        return type.contains(":") ? type.substring(type.indexOf(':') + 1) : type;
    }

    /**
     * Whether {@code actual} is the value this expected value describes. A simple value must be of the expected
     * kind (a number, a string, a boolean, a date, a time, a date and time or a duration) when both name theirs, so the
     * text {@code "10"} is not the number 10; numbers compare as decimals, dates, times and date-times by value, and
     * booleans ignoring case; a list compares in order unless {@code ordered} is false. An empty list and
     * null match each other.
     */
    default boolean matches(TckValue actual, boolean ordered) {
        return switch (this) {
            case Nil nil -> actual instanceof Nil || actual instanceof Items(var items) && items.isEmpty();
            case Simple expected -> actual instanceof Simple(var type, var text) && sameKind(expected.type(), type)
                    && sameSimple(expected, text);
            case Components(var expected) -> actual instanceof Components(var components)
                    && expected.keySet().equals(components.keySet())
                    && expected.entrySet().stream()
                            .allMatch(e -> e.getValue().matches(components.get(e.getKey()), ordered));
            case Items(var expected) -> actual instanceof Items(var items) ? sameItems(expected, items, ordered)
                    : expected.isEmpty() && actual instanceof Nil;
        };
    }

    /** Whether two simple values are of one kind, by their types (XML Schema's or FEEL's names); true if either names none. */
    private static boolean sameKind(String expected, String actual) {
        var expectedKind = kind(expected);
        var actualKind = kind(actual);
        return expectedKind.isEmpty() || actualKind.isEmpty() || expectedKind.equals(actualKind);
    }

    /** The kind of a simple type: number, string, boolean, date, time, datetime or duration; empty if unknown. */
    static String kind(String type) {
        return switch (type.toLowerCase(Locale.ROOT).replace(" ", "")) {
            case "decimal", "double", "integer", "int", "long", "float", "number" -> "number";
            case STRING -> STRING;
            case BOOLEAN -> BOOLEAN;
            case "date" -> "date";
            case "time" -> "time";
            case DATETIME, "dateandtime" -> DATETIME;
            case DURATION, "daytimeduration", "yearmonthduration", "daysandtimeduration", "yearsandmonthsduration" -> DURATION;
            default -> "";
        };
    }

    private static boolean sameSimple(Simple expected, String actual) {
        try {
            return switch (expected.type().toLowerCase(Locale.ROOT)) {
                case "decimal", "double", "integer", "int", "long", "float" ->
                        sameNumber(new BigDecimal(expected.text().strip()), new BigDecimal(actual.strip()));
                case "date" -> FeelTemporals.parseDate(expected.text().strip()).equals(FeelTemporals.parseDate(actual.strip()));
                case "time" -> sameTemporal(FeelTemporals.parseTime(expected.text().strip()), FeelTemporals.parseTime(actual.strip()));
                case DATETIME -> sameTemporal(FeelTemporals.parseDateTime(expected.text().strip()),
                        FeelTemporals.parseDateTime(actual.strip()));
                case BOOLEAN -> expected.text().strip().equalsIgnoreCase(actual.strip());
                case DURATION -> duration(expected.text().strip()).equals(duration(actual.strip()));
                default -> expected.text().equals(actual);
            };
        } catch (IllegalArgumentException | DateTimeParseException e) {
            return false;
        }
    }

    /**
     * Whether a number is the one the kit expects: equal; or, where the kit writes a real number to some digits, at
     * least 8 significant ones, as {@code exp(4)} is {@code 54.59815003} and the sample standard
     * deviation of {@code [2, 4, 7, 5]} is {@code 2.0816659994661}, a result of more decimals that is less than one
     * unit of the last digit away from it, as FEEL's 34 digits are ({@code 54.59815003314423907811026120286088}). The
     * kit's own values are cut, or rounded, from doubles' 15 or so digits: whatever their last digit, the result is
     * the number they state. One of fewer digits, such as {@code 0.33}, is exact, and so must the result be.
     */
    static boolean sameNumber(BigDecimal expected, BigDecimal actual) {
        if (expected.compareTo(actual) == 0) {
            return true;
        }
        int statedDigits = 8;
        var lastDigit = BigDecimal.ONE.scaleByPowerOfTen(-expected.scale());
        return expected.precision() >= statedDigits && actual.scale() > expected.scale()
                && actual.subtract(expected).abs().compareTo(lastDigit) < 0;
    }

    /**
     * Equal as FEEL compares times and date-times: with a zone by instant; never one with a zone and one without; a
     * time with a zone id only with one in the same zone.
     */
    private static boolean sameTemporal(Object expected, Object actual) {
        return FeelTemporals.hasZone(expected) == FeelTemporals.hasZone(actual) && FeelTemporals.comparable(expected, actual)
                && FeelTemporals.compare(expected, actual) == 0;
    }

    /** A duration by value, of days and time ({@code P1D} is {@code PT24H}) or of years and months ({@code P0Y} is {@code P0M}). */
    private static Object duration(String text) {
        try {
            return Duration.parse(text);
        } catch (DateTimeParseException e) {
            return YearsAndMonths.parse(text);
        }
    }

    private static boolean sameItems(List<TckValue> expected, List<TckValue> actual, boolean ordered) {
        if (expected.size() != actual.size()) {
            return false;
        }
        if (ordered) {
            for (int i = 0; i < expected.size(); i++) {
                if (!expected.get(i).matches(actual.get(i), true)) {
                    return false;
                }
            }
            return true;
        }
        var left = new ArrayList<>(actual);
        for (var item : expected) {
            var match = left.stream().filter(candidate -> item.matches(candidate, false)).findFirst();
            if (match.isEmpty()) {
                return false;
            }
            left.remove(match.get());
        }
        return true;
    }
}
