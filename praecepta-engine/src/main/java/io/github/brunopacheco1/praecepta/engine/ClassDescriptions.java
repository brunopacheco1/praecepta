/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.ColumnIndex.ValueClass;
import io.github.brunopacheco1.praecepta.engine.feel.FeelLiterals;

/**
 * How a validation report describes the value classes of a column ({@link ColumnIndex}): merged into intervals where
 * the column is ordered, its classes with a time zone after the others. Moved out of {@link ColumnIndex}, whose
 * matching it has no part in (#152); it reads the index's lines and classes, which the index built.
 */
final class ClassDescriptions {

    private final ColumnIndex index;

    ClassDescriptions(ColumnIndex index) {
        this.index = index;
    }

    /** A human-readable description of a class, for validation reports. */
    String describe(int valueClass) {
        return describe(List.of(valueClass)).getFirst();
    }

    /**
     * Describes a set of distinct index.classes for a report. For ordered columns with comparisons (numbers,
     * dates, times and comparing strings), adjacent index.classes merge into intervals, e.g.
     * {@code [18], (18..65), [65]} becomes {@code [18..65]}. Empty index.classes do not break a run.
     *
     * <p>In a TIME or DATE_TIME column that takes values with and without a time zone, the index.classes of
     * those with a zone are described after the others: by their instants, when no boundary lacks a zone;
     * not at all when no boundary has one and the same local times are already described for values
     * without a zone (the zone then makes no difference); else instant by instant, with the local times.
     */
    List<String> describe(List<Integer> valueClasses) {
        if (valueClasses.stream().anyMatch(this::hasZoneId)) {
            return describeWithZoneIds(valueClasses);
        }
        if (index.localLine == null && index.zonedLine == null || !index.type.supportsComparisons()) { // no intervals to merge
            return valueClasses.stream().map(k -> plain(index.classes.get(k))).toList();
        }
        return describeAsIntervals(valueClasses);
    }

    /** Classes some of which are of times with a zone id: the others first, then those zone id by zone id, then null. */
    private List<String> describeWithZoneIds(List<Integer> valueClasses) {
        var parts = new ArrayList<String>();
        var others = valueClasses.stream().filter(k -> !hasZoneId(k) && k != index.nullClass).toList();
        if (!others.isEmpty()) {
            parts.addAll(describe(others));
        }
        parts.addAll(zoneIdRuns(valueClasses.stream().filter(this::hasZoneId).sorted().toList()));
        if (valueClasses.contains(index.nullClass)) {
            parts.add(plain(index.classes.get(index.nullClass)));
        }
        return parts;
    }

    /**
     * Classes of an ordered column, adjacent ones merged into intervals: those of values without a zone, then those
     * with one (unless they mirror the others), then null.
     */
    private List<String> describeAsIntervals(List<Integer> valueClasses) {
        var sorted = valueClasses.stream().sorted().toList();
        var local = sorted.stream().filter(k -> k != index.nullClass && !hasZone(k)).toList();
        var zoned = sorted.stream().filter(this::hasZone).map(k -> k - index.zonedBase).toList(); // numbered from the first class with a zone
        boolean bothKinds = index.localLine != null && index.zonedLine != null;
        // without boundaries with a zone, the index.classes with a zone mirror those without: same local times, same rules
        boolean mirrored = bothKinds && zonedLine().boundaries.length == 0 && zoned.equals(local);
        var localWhole = bothKinds && !mirrored ? whole(false) : null;
        // in a column that also takes times with a zone id (zonedTimeInput), "any time with a time zone" too
        var zonedWhole = bothKinds || index.zonedLine != null && index.takesZoneIds ? whole(true) : null;
        var parts = new ArrayList<String>();
        if (!local.isEmpty()) {
            parts.addAll(runs(local, index.classes::get, k -> index.empty[k], localLine().classCount(), localWhole));
        }
        if (!zoned.isEmpty() && !mirrored) {
            parts.addAll(zonedRuns(zoned, zonedWhole));
        }
        if (valueClasses.contains(index.nullClass)) {
            parts.add(plain(index.classes.get(index.nullClass)));
        }
        return parts;
    }

    /** The line of values without a zone, which a column that has classes of such values has. */
    private ColumnIndex.Line localLine() {
        return Objects.requireNonNull(index.localLine, "a column with classes of values without a zone has their line");
    }

    /** The line of instants, which a column that has classes of values with a zone has. */
    private ColumnIndex.Line zonedLine() {
        return Objects.requireNonNull(index.zonedLine, "a column with classes of values with a zone has their line");
    }

    /** The line of the local times of values with a zone, which comes with {@link #zonedLine}. */
    private ColumnIndex.Line wallLine() {
        return Objects.requireNonNull(index.wallLine, "a column with classes of values with a zone has their local times");
    }

    /** Whether a class is one of values with a time zone that has an offset. */
    private boolean hasZone(int valueClass) {
        return index.zonedLine != null && valueClass >= index.zonedBase && valueClass < index.zoneIdBase;
    }

    /** Whether a class is one of times with a zone id. */
    private boolean hasZoneId(int valueClass) {
        return valueClass >= index.zoneIdBase && valueClass != index.nullClass;
    }

    /** Sorted index.classes of times with a zone id, as runs: zone id by zone id, then the zone ids no cell names. */
    private List<String> zoneIdRuns(List<Integer> zoneIdClasses) {
        var runs = new ArrayList<String>();
        for (var zone : index.zoneBases.entrySet()) {
            int base = zone.getValue();
            int count = Objects.requireNonNull(index.zoneLines.get(zone.getKey()), "a zone id has a line").classCount();
            var inZone = zoneIdClasses.stream().filter(k -> k >= base && k < base + count).map(k -> k - base).toList();
            if (!inZone.isEmpty()) {
                runs.addAll(runs(inZone, i -> ((ValueClass.InZone) index.classes.get(base + i)).part(), i -> index.empty[base + i], count,
                        "any time at " + zone.getKey().getId()));
            }
        }
        if (zoneIdClasses.contains(index.otherZoneIdClass)) {
            runs.add(plain(index.classes.get(index.otherZoneIdClass)));
        }
        return runs;
    }

    /** How every value of one kind is described in a column that takes both: {@code any time with a time zone}. */
    private String whole(boolean zoned) {
        return "any " + index.type.feelName() + (zoned ? " with" : " without") + " a time zone";
    }

    /** A class on its own. */
    private static String plain(ValueClass valueClass) {
        return switch (valueClass) {
            case ValueClass.Point(var value) -> FeelLiterals.literal(value);
            case ValueClass.OtherString other -> "any other value";
            case ValueClass.AnyList list -> "any list";
            case ValueClass.Missing missing -> "null";
            case ValueClass.Between between -> run(between, between);
            case ValueClass.Zoned zoned -> throw new IllegalStateException("index.classes with a time zone are described as runs");
            case ValueClass.InZone(var zone, var part) -> plain(part);
            case ValueClass.OtherZoneId other -> "any time with a zone id no cell names";
        };
    }

    /**
     * The index.classes of values with a time zone, numbered from the first one, as runs.
     *
     * @param whole how all of them are described, or null to describe them as an interval
     */
    private List<String> zonedRuns(List<Integer> zoned, @Nullable String whole) {
        int walls = wallLine().classCount();
        if (walls == 1) { // no boundary without a zone: instants only
            return runs(zoned, i -> instantPart(i * walls), i -> index.empty[index.zonedBase + i], zonedLine().classCount(), whole);
        }
        if (zonedLine().boundaries.length == 0) { // no boundary with a zone: local times only
            var runs = runs(zoned, this::wallPart, w -> index.empty[index.zonedBase + w], walls, whole);
            if (whole == null) {
                return runs;
            }
            return runs.stream().map(run -> run.equals(whole) ? run : run + " with a time zone").toList();
        }
        return instantByInstantRuns(zoned, whole);
    }

    /**
     * The index.classes of values with a time zone, numbered from the first one, as runs, when boundaries both
     * with and without a zone split them: the instants taken with all their local times merge into runs;
     * the others are given with their local times.
     *
     * @param whole how all of them are described, or null to describe them as an interval
     */
    private List<String> instantByInstantRuns(List<Integer> zoned, @Nullable String whole) {
        int walls = wallLine().classCount();
        var wholeInstants = new ArrayList<Integer>();
        var partial = new ArrayList<String>();
        int at = 0;
        while (at < zoned.size()) {
            int instant = zoned.get(at) / walls;
            var localTimes = new ArrayList<Integer>();
            while (at < zoned.size() && zoned.get(at) / walls == instant) {
                localTimes.add(zoned.get(at++) % walls);
            }
            int row = index.zonedBase + instant * walls;
            if (coversAll(localTimes, w -> index.empty[row + w], walls)) {
                wholeInstants.add(instant);
            } else {
                var instants = run(instantPart(instant * walls), instantPart(instant * walls));
                runs(localTimes, this::wallPart, w -> index.empty[row + w], walls, null)
                        .forEach(localRun -> partial.add(instants + " at local time " + localRun));
            }
        }
        var runs = new ArrayList<String>();
        if (!wholeInstants.isEmpty()) {
            IntPredicate noValueAt = instant -> IntStream.range(0, walls).allMatch(w -> index.empty[index.zonedBase + instant * walls + w]);
            runs.addAll(runs(wholeInstants, i -> instantPart(i * walls), noValueAt, zonedLine().classCount(), whole));
        }
        runs.addAll(partial);
        return runs;
    }

    /** The instants of a class with a time zone, numbered from the first one. */
    private ValueClass instantPart(int zonedClass) {
        return ((ValueClass.Zoned) index.classes.get(index.zonedBase + zonedClass)).instant();
    }

    /** The local times of a class with a time zone, numbered from the first one (any instant has the same). */
    private ValueClass wallPart(int zonedClass) {
        return ((ValueClass.Zoned) index.classes.get(index.zonedBase + zonedClass)).wall();
    }

    /**
     * Sorted index.classes of one line as runs: each maximal series with only index.empty index.classes in between becomes one
     * interval, such as {@code [18..65)}, or a single value.
     *
     * @param part    the class at a number of the line
     * @param isEmpty whether the class at a number holds no value
     * @param count   the number of index.classes of the line
     * @param whole   how a run that leaves out only index.empty index.classes is described, or null for {@code (-inf..+inf)}
     */
    private static List<String> runs(List<Integer> sorted, IntFunction<ValueClass> part, IntPredicate isEmpty, int count, @Nullable String whole) {
        if (whole != null && coversAll(sorted, isEmpty, count)) {
            return List.of(whole);
        }
        var runs = new ArrayList<String>();
        int start = sorted.getFirst();
        int end = start;
        for (int next : sorted.subList(1, sorted.size())) {
            if (!IntStream.range(end + 1, next).allMatch(isEmpty)) {
                runs.add(run(part.apply(start), part.apply(end)));
                start = next;
            }
            end = next;
        }
        runs.add(run(part.apply(start), part.apply(end)));
        return runs;
    }

    /** Whether the index.classes left out of {@code sorted}, among {@code count}, are all index.empty. */
    private static boolean coversAll(List<Integer> sorted, IntPredicate isEmpty, int count) {
        var covered = new HashSet<>(sorted);
        return IntStream.range(0, count).allMatch(k -> covered.contains(k) || isEmpty.test(k));
    }

    /** The index.classes from {@code first} to {@code last} of a line: one value, or an interval such as {@code [18..65)}. */
    private static String run(ValueClass first, ValueClass last) {
        if (first == last && first instanceof ValueClass.Point(var value)) {
            return FeelLiterals.literal(value);
        }
        return lowEnd(first) + ".." + highEnd(last);
    }

    /** How an interval starting with the class opens: {@code [18} at a value, {@code (18} or {@code (-inf} after one. */
    private static String lowEnd(ValueClass first) {
        return switch (first) {
            case ValueClass.Point(var value) -> "[" + FeelLiterals.literal(value);
            case ValueClass.Between between -> between.low() == null ? "(-inf" : "(" + FeelLiterals.literal(between.low());
            default -> throw new IllegalStateException("not an ordered class");
        };
    }

    /** How an interval ending with the class closes: {@code 65]} at a value, {@code 65)} or {@code +inf)} before one. */
    private static String highEnd(ValueClass last) {
        return switch (last) {
            case ValueClass.Point(var value) -> FeelLiterals.literal(value) + "]";
            case ValueClass.Between between -> between.high() == null ? "+inf)" : FeelLiterals.literal(between.high()) + ")";
            default -> throw new IllegalStateException("not an ordered class");
        };
    }
}
