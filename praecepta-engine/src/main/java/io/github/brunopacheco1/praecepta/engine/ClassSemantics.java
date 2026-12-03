/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import org.jspecify.annotations.Nullable;
import io.github.brunopacheco1.praecepta.engine.feel.FeelTemporals;
import io.github.brunopacheco1.praecepta.engine.feel.UnaryTests;
import io.github.brunopacheco1.praecepta.engine.feel.UnaryTests.Compare;
import io.github.brunopacheco1.praecepta.engine.feel.UnaryTests.Equals;
import io.github.brunopacheco1.praecepta.engine.feel.UnaryTests.NotEqual;
import io.github.brunopacheco1.praecepta.engine.feel.UnaryTests.NullTest;
import io.github.brunopacheco1.praecepta.engine.feel.UnaryTests.Range;
import io.github.brunopacheco1.praecepta.engine.feel.UnaryTests.Test;
import io.github.brunopacheco1.praecepta.engine.feel.ZonedTime;
import io.github.brunopacheco1.praecepta.engine.ColumnIndex.ValueClass;

/**
 * FEEL's semantics on a value class of a column ({@link ColumnIndex}): whether every value of the class satisfies a
 * cell, as boundaries make it uniform per class. Moved out of {@link ColumnIndex} (#152); it is used while the index is
 * built, never while it matches.
 */
final class ClassSemantics {

    private ClassSemantics() {
    }

    /** Whether every value of the class satisfies the cell. Boundaries make this uniform per class. */
    static boolean accepts(UnaryTests cell, ValueClass valueClass) {
        return switch (cell) {
            case UnaryTests.Any any -> true;
            case UnaryTests.Positive(var tests) -> disjunction(tests, valueClass) == Truth.TRUE;
            // not(unknown) is unknown: no match
            case UnaryTests.Negated(var tests) -> disjunction(tests, valueClass) == Truth.FALSE;
        };
    }

    /** FEEL disjunction: true if any test is true, else unknown if any is unknown, else false. */
    private static Truth disjunction(List<Test> tests, ValueClass valueClass) {
        var result = Truth.FALSE;
        for (var test : tests) {
            var outcome = test(test, valueClass);
            if (outcome == Truth.TRUE) {
                return Truth.TRUE;
            }
            if (outcome == Truth.UNKNOWN) {
                result = Truth.UNKNOWN;
            }
        }
        return result;
    }

    private static Truth test(Test test, ValueClass valueClass) {
        if (test instanceof NotEqual(var negated)) { // != is not(=), so unknown stays unknown
            return test(negated, valueClass).not();
        }
        if (valueClass instanceof ValueClass.Missing) {
            return switch (test) {
                case NullTest n -> Truth.TRUE;
                case UnaryTests.NullElement n -> Truth.TRUE; // an element index's cell: the element is missing
                case Equals e -> Truth.FALSE;       // null = x is false
                case Compare c -> Truth.UNKNOWN;    // null < x is unknown
                case Range r -> Truth.UNKNOWN;
                case NotEqual n -> throw new IllegalStateException("decided above");
            };
        }
        if (!comparable(valueClass, test)) {
            return Truth.UNKNOWN; // FEEL gives null for a comparison it does not define, of a time with a zone id
        }
        return switch (test) {
            case NotEqual n -> throw new IllegalStateException("decided above");
            case NullTest n -> Truth.FALSE;
            case UnaryTests.NullElement n -> Truth.FALSE;
            // literals are boundaries / written values, never inside other classes
            case Equals(var literal, var explicit) -> Truth.of(
                    coordinate(valueClass, literal) instanceof ValueClass.Point(var value) && ColumnIndex.compare(value, literal) == 0);
            case Compare(var operator, var literal) -> Truth.of(switch (operator) {
                case LT -> below(coordinate(valueClass, literal), literal, false);
                case LE -> below(coordinate(valueClass, literal), literal, true);
                case GT -> above(coordinate(valueClass, literal), literal, false);
                case GE -> above(coordinate(valueClass, literal), literal, true);
            });
            case Range(var low, var lowClosed, var high, var highClosed) -> Truth.of(above(coordinate(valueClass, low), low, lowClosed)
                    && below(coordinate(valueClass, high), high, highClosed));
        };
    }

    /**
     * Whether FEEL compares the values of a class with a test's literals: a time with a zone id only with times in its
     * zone, and any other value with anything but such a time ({@link FeelTemporals#comparable}).
     */
    private static boolean comparable(ValueClass valueClass, Test test) {
        // run for every class and test while the masks are built: no list, and no zone unless a value has one
        ZoneId zone = switch (valueClass) {
            case ValueClass.InZone(var inZone, var part) -> inZone;
            case ValueClass.OtherZoneId other -> OTHER_ZONE;
            default -> null;
        };
        return switch (test) {
            case Equals(var literal, var explicit) -> inZone(literal, zone);
            case Compare(var operator, var literal) -> inZone(literal, zone);
            case Range(var low, var lowClosed, var high, var highClosed) -> inZone(low, zone) && inZone(high, zone);
            default -> true; // null, a missing element: no literal ({@code !=} is decided before)
        };
    }

    /** Stands for the zone ids no cell names, which no literal is in. */
    private static final ZoneId OTHER_ZONE = ZoneOffset.UTC;

    /** Whether a literal is a time with a zone id in {@code zone}, or, for a null zone, is not a time with a zone id. */
    private static boolean inZone(@Nullable Comparable<?> literal, @Nullable ZoneId zone) {
        if (literal instanceof ZonedTime time) {
            return time.zone().equals(zone);
        }
        return zone == null;
    }

    /**
     * What a class is compared with a literal by. A class of values with a time zone has two coordinates:
     * FEEL compares its instants with a literal that has a zone, and its local times with one that has
     * none. Any other class is compared as it is; {@link #compare} then takes a literal with a zone by
     * its local time against values without one.
     */
    private static ValueClass coordinate(ValueClass valueClass, Comparable<?> literal) {
        if (valueClass instanceof ValueClass.Zoned(var instant, var wall)) {
            return FeelTemporals.hasZone(literal) ? instant : wall;
        }
        if (valueClass instanceof ValueClass.InZone(var zone, var part)) {
            return part;
        }
        return valueClass;
    }

    /** Whether every value of a line's class is above the bound, or equal to it if {@code closed}. */
    private static boolean above(ValueClass part, Comparable<?> bound, boolean closed) {
        return switch (part) {
            case ValueClass.Point(var value) -> ColumnIndex.compare(value, bound) > (closed ? -1 : 0);
            // the bound is a boundary of the line, so it lies entirely on one side of the open interval
            case ValueClass.Between(var low, var high, var zoned) -> low != null && ColumnIndex.compare(low, bound) >= 0;
            default -> false;
        };
    }

    /** Whether every value of a line's class is below the bound, or equal to it if {@code closed}. */
    private static boolean below(ValueClass part, Comparable<?> bound, boolean closed) {
        return switch (part) {
            case ValueClass.Point(var value) -> ColumnIndex.compare(value, bound) < (closed ? 1 : 0);
            case ValueClass.Between(var low, var high, var zoned) -> high != null && ColumnIndex.compare(high, bound) <= 0;
            default -> false;
        };
    }

}
