/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.EdgeCasesMode;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.ShrinkingMode;

/**
 * A cell that {@link FeelUnaryTests#mismatch} says no value of a column satisfies is satisfied by none, whatever the values
 * of the names it reads: checked on random cells, of every kind of expression, against values of every column type.
 */
class CellTypesPropertiesTest {

    /** The values tried for a cell and a column type it does not match. */
    private static final int BINDINGS = 25;

    private static final Map<ColumnType, List<Object>> VALUES = values();
    private static final Map<String, FeelType> NAMES = new LinkedHashMap<>();
    private static final Map<String, List<Object>> NAMED = new HashMap<>();

    static {
        VALUES.forEach((type, values) -> name(type.name().toLowerCase(java.util.Locale.ROOT).charAt(0) + "v" + type.ordinal(),
                FeelType.of(type), values));
        name("any", FeelType.ANY, List.of("a", BigDecimal.ONE, true, LocalDate.of(2025, 1, 31), Duration.ofDays(1), List.of("a"),
                List.of(BigDecimal.ONE, BigDecimal.TWO), Map.of("a", "a")));
        name("ss", FeelType.listOf(ColumnType.STRING), List.of(List.of("a", "b"), List.of(), List.of("b"), Collections.singletonList(null)));
        name("ns", FeelType.listOf(ColumnType.NUMBER), List.of(List.of(BigDecimal.ONE, BigDecimal.TWO), List.of(), List.of(BigDecimal.TWO)));
        name("bs", FeelType.listOf(ColumnType.BOOLEAN), List.of(List.of(true), List.of(false, true)));
        name("as", new FeelType.ListOf(FeelType.ANY), List.of(List.of("a", BigDecimal.ONE), List.of(true)));
        name("cx", new FeelType.Context(Map.of("s", FeelType.of(ColumnType.STRING), "n", FeelType.of(ColumnType.NUMBER))),
                List.of(Map.of("s", "a", "n", BigDecimal.ONE), Collections.singletonMap("s", null)));
    }

    private static final FeelExpression.Scope SCOPE = FeelExpression.scope(List.copyOf(NAMES.keySet()), Map.of());

    private static final List<String> LITERALS = List.of("\"a\"", "\"b\"", "1", "2", "-3", "true", "false", "null", "date(\"2025-01-31\")",
            "time(\"08:30:00\")", "time(\"08:30:00@Europe/Paris\")", "time(\"08:30:00Z\")", "date and time(\"2025-01-31T00:00:00\")",
            "duration(\"P0D\")", "duration(\"P1D\")", "duration(\"P0M\")", "duration(\"P2M\")");

    /** Expressions of one to three others. */
    private static final List<String> FORMS = List.of("(%s = %s)", "(%s = %s)", "(%s = %s)", "(%s != %s)", "(%s != %s)", "(%s < %s)", "(%s >= %s)",
            "(%s and %s)", "(%s and %s)", "(%s or %s)", "(%s + %s)", "(%s - %s)", "(%s * %s)", "(-%s)", "(if %s then %s else %s)", "[%s, %s]", "[%s]",
            "(%s)[%s]", "(%s)[item = %s]", "(%s in (%s, < %s))", "(%s in [%s..%s])", "(%s between %s and %s)", "(function(x) x = %s)",
            "(function(x) %s)", "(function(x: number) x + %s)(%s)", "not(%s)", "{k: %s}.k", "{k: %s}", "min(%s, %s)", "max(%s)", "sum(%s, %s)",
            "count(%s)", "(%s instance of string)", "upper case(%s)", "string(%s)", "contains(%s, %s)", "list contains(%s, %s)", "split(%s, %s)",
            "floor(%s)", "abs(%s)", "date(%s)", "years and months duration(%s, %s)", "append(%s, %s)", "flatten([%s, %s])",
            "distinct values([%s, %s])", "(for x in %s return x)", "(for x in [%s, %s] return x = %s)", "(some x in %s satisfies x = %s)",
            "(every x in [%s] satisfies x != %s)", "[%s..%s]", "(%s).year", "(%s).s", "is(%s, %s)", "before(%s, %s)", "string join(%s)", "any(%s)");

    private static Map<ColumnType, List<Object>> values() {
        var values = new EnumMap<ColumnType, List<Object>>(ColumnType.class);
        for (var type : ColumnType.values()) {
            values.put(type, switch (type) {
                case STRING -> List.of("a", "b", "A", "");
                case NUMBER -> List.of(BigDecimal.ONE, BigDecimal.TWO, BigDecimal.valueOf(-3), BigDecimal.ZERO);
                case BOOLEAN -> List.of(true, false);
                case DATE -> List.of(LocalDate.of(2025, 1, 31), LocalDate.of(2024, 2, 29));
                case TIME -> List.of(LocalTime.of(8, 30), OffsetTime.of(8, 30, 0, 0, ZoneOffset.UTC),
                        new ZonedTime(LocalTime.of(8, 30), ZoneId.of("Europe/Paris")));
                case DATE_TIME -> List.of(LocalDateTime.of(2025, 1, 31, 0, 0), ZonedDateTime.of(2025, 1, 31, 0, 0, 0, 0, ZoneOffset.UTC));
                case DAY_TIME_DURATION -> List.of(Duration.ZERO, Duration.ofDays(1));
                case YEAR_MONTH_DURATION -> List.of(new YearsAndMonths(0), new YearsAndMonths(2));
            });
        }
        return values;
    }

    private static void name(String name, FeelType type, List<Object> values) {
        NAMES.put(name, type);
        var withMissing = new ArrayList<>(values);
        withMissing.add(null);
        NAMED.put(name, withMissing);
    }

    @Property(tries = 8_000, edgeCases = EdgeCasesMode.NONE, shrinking = ShrinkingMode.OFF)
    void no_value_satisfies_a_cell_whose_types_do_not_match(@ForAll("cells") String cell, @ForAll Random random) {
        FeelUnaryTests tests;
        try {
            tests = FeelUnaryTests.parse(cell, SCOPE);
        } catch (ExpressionSyntaxException e) {
            return; // nested too deeply, or - before a string
        }
        for (var type : ColumnType.values()) {
            check(tests, FeelType.of(type), random, () -> pick(random, VALUES.get(type)));
            check(tests, FeelType.listOf(type), random, () -> list(random, VALUES.get(type)));
        }
    }

    private static void check(FeelUnaryTests tests, FeelType column, Random random, java.util.function.Supplier<Object> values) {
        var reason = tests.mismatch(column, NAMES::get);
        if (reason == null) {
            return;
        }
        for (int i = 0; i < BINDINGS; i++) {
            var names = new HashMap<String, Object>();
            NAMED.forEach((name, named) -> names.put(name, pick(random, named)));
            var value = values.get();
            assertThat(tests.matches(value, names::get, null)).as("%s in a column of %s: %s; but %s matches with %s", tests.text(),
                    column.feelName(), reason, value, names).isFalse();
        }
    }

    private static Object list(Random random, List<Object> elements) {
        var list = new ArrayList<Object>();
        for (int size = random.nextInt(3); size > 0; size--) {
            list.add(random.nextInt(8) == 0 ? null : pick(random, elements));
        }
        return list;
    }

    // ---- random cells ---------------------------------------------------------------------------

    @Provide
    Arbitrary<String> cells() {
        return Arbitraries.randomValue(CellTypesPropertiesTest::cell);
    }

    private static String cell(Random random) {
        var cell = new StringBuilder(test(random));
        while (random.nextInt(3) == 0) {
            cell.append(", ").append(test(random));
        }
        return random.nextInt(4) == 0 ? "not(" + cell + ")" : cell.toString();
    }

    private static String test(Random random) {
        int depth = random.nextInt(4);
        return switch (random.nextInt(9)) {
            case 0 -> "= " + expression(random, depth, false);
            case 1 -> "!= " + expression(random, depth, false);
            case 2 -> "< " + expression(random, depth, false);
            case 3 -> "[" + expression(random, depth, false) + ".." + expression(random, depth, false) + "]";
            case 4, 5, 6 -> expression(random, depth, true);
            default -> expression(random, depth, false);
        };
    }

    private static String expression(Random random, int depth, boolean questionMark) {
        if (depth == 0) {
            return questionMark && random.nextInt(3) == 0 ? "?" : random.nextInt(2) == 0 ? pick(random, LITERALS)
                    : pick(random, List.copyOf(NAMES.keySet()));
        }
        var form = pick(random, FORMS);
        var parts = new Object[3];
        for (int i = 0; i < parts.length; i++) {
            parts[i] = expression(random, depth - 1, questionMark);
        }
        return form.formatted(parts);
    }

    private static <T> T pick(Random random, List<T> from) {
        return from.get(random.nextInt(from.size()));
    }
}
