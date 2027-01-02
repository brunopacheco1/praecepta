/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.realfiles;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Results of different engines, in one form to compare. */
final class Values {

    private static final String DATE = "\\d{4}-\\d\\d-\\d\\d";
    private static final String NOW = DATE + "T\\d\\d:\\d\\d:\\d\\d((\\.\\d+)?(Z|[+-]\\d\\d:\\d\\d)?(@[\\w/]+|\\[[^]]+])"
            + "|\\.\\d+(Z|[+-]\\d\\d:\\d\\d)?)";

    private Values() {
    }

    /**
     * Numbers and booleans as they are, by value, everything else as text. A context has no entry for a null: Camunda
     * leaves an output without a value out, Praecepta gives it as null. A date and time with a fraction of a second is the
     * time of evaluation, which no two evaluations share, and so is one in a zone, whose fraction may be zero and so not
     * written.
     */
    static Object comparable(Object value) {
        return switch (value) {
            case null -> null;
            case Map<?, ?> context -> {
                var entries = new TreeMap<String, Object>();
                context.forEach((name, entry) -> {
                    if (entry != null) {
                        entries.put(String.valueOf(name), comparable(entry));
                    }
                });
                yield entries;
            }
            case Collection<?> list -> {
                var elements = new ArrayList<Object>();
                list.forEach(element -> elements.add(comparable(element)));
                yield elements;
            }
            case Number number -> new BigDecimal(number.toString()).stripTrailingZeros();
            case Boolean bool -> bool;
            default -> value.toString().replaceAll(NOW, "<now>");
        };
    }

    /** {@link #comparable} values whose times have their seconds: Camunda writes {@code 16:00}, FEEL {@code 16:00:00}. */
    static Object withSeconds(Object comparable) {
        return switch (comparable) {
            case null -> null;
            case Map<?, ?> context -> {
                var entries = new TreeMap<String, Object>();
                context.forEach((name, entry) -> entries.put(String.valueOf(name), withSeconds(entry)));
                yield entries;
            }
            case List<?> list -> list.stream().map(Values::withSeconds).toList();
            case String text -> text.replaceAll("^((?:" + DATE + "T)?\\d\\d:\\d\\d)$", "$1:00");
            default -> comparable;
        };
    }

    /**
     * {@link #withSeconds} values without the times of a day: some tables give the time of evaluation to the minute, which
     * a recording and its replay do not share.
     */
    static Object withoutMinutesOf(LocalDate day, Object comparable) {
        return switch (withSeconds(comparable)) {
            case null -> "";
            case Map<?, ?> context -> {
                var entries = new TreeMap<String, Object>();
                context.forEach((name, entry) -> entries.put(String.valueOf(name), withoutMinutesOf(day, entry)));
                yield entries;
            }
            case List<?> list -> list.stream().map(element -> withoutMinutesOf(day, element)).toList();
            case String text -> text.replaceAll("^" + day + "T\\d\\d:\\d\\d:\\d\\d$", "<now>");
            case Object other -> other;
        };
    }
}
