/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable.InputColumn;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable.OutputColumn;
import io.github.brunopacheco1.praecepta.engine.feel.CellParser;

/**
 * What the generated classes of a decision table {@code Discount} hold, in any {@link Language}: the names of the decision,
 * input and output classes, an input field per column the table reads by name and per other input its cells compare
 * with (a column whose input expression is an expression, {@code Age * 12}, is computed from those), an output field per
 * output column, each with its JVM type, and the table's result: one output or every matching rule's.
 *
 * <p>A JVM type is written as Java names it ({@code java.lang.String}, {@code java.math.BigDecimal},
 * {@code java.util.List<java.time.LocalDate>}); each language's generator spells it its own way.
 */
final class TableModel {

    /** The static method that parses a temporal type's text: {@code LocalTime.parse}. */
    private static final String PARSE = "parse";

    private final String className;
    private final DecisionTable table;
    private final String sourceFile;
    private final List<InputField> inputs;
    private final List<OutputField> outputs;

    /**
     * @param naming the generator, which names the field of a column ({@link Generator#member})
     * @throws IllegalArgumentException if two inputs, or two outputs, get one name
     */
    TableModel(String className, DecisionTable table, String sourceFile, Generator naming) {
        this.className = className;
        this.table = table;
        this.sourceFile = sourceFile;
        var where = "Table '" + table.name() + "'";
        var inputColumns = new ArrayList<>(table.inputs().stream().filter(column -> CellParser.isName(column.name())).toList());
        table.namedInputs().forEach((name, type) -> inputColumns.add(new InputColumn(name, type)));
        var language = naming.language();
        var inputMembers = JavaNames.distinct(inputColumns.stream().map(InputColumn::name).toList(), naming::member, where + " inputs",
                language);
        var outputMembers = JavaNames.distinct(table.outputs().stream().map(OutputColumn::name).toList(), naming::member,
                where + " outputs", language);
        var zoned = TimeZones.of(table);
        this.inputs = new ArrayList<>();
        for (int c = 0; c < inputColumns.size(); c++) {
            var column = inputColumns.get(c);
            inputs.add(InputField.of(column, inputMembers.get(c), zoned.input(column.name()), table.listInputs().contains(column.name())));
        }
        this.outputs = new ArrayList<>();
        for (int c = 0; c < table.outputs().size(); c++) {
            var column = table.outputs().get(c);
            outputs.add(new OutputField(column, outputMembers.get(c), Converter.of(column.type(), zoned.output(column.name()))));
        }
    }

    /** The decision class: {@code Discount}. */
    String className() {
        return className;
    }

    /** The input class: {@code DiscountInput}. */
    String inputType() {
        return className + "Input";
    }

    /** The output class: {@code DiscountOutput}. */
    String outputType() {
        return className + "Output";
    }

    /** The provider of the table's typed decision: {@code DiscountDecisions}. */
    String providerClass() {
        return className + TypedSources.PROVIDER_SUFFIX;
    }

    DecisionTable table() {
        return table;
    }

    /** The source file's name: {@code discount.csv}. */
    String sourceFile() {
        return sourceFile;
    }

    List<InputField> inputs() {
        return inputs;
    }

    List<OutputField> outputs() {
        return outputs;
    }

    /** Whether {@code evaluate} gives one output (a single-hit policy, or an aggregation) rather than a list. */
    boolean singleResult() {
        return table.hitPolicy().isSingleHit() || table.aggregation() != null;
    }

    /** The hit policy as the documentation gives it: {@code FIRST}, {@code COLLECT, SUM}. */
    String hitPolicy() {
        return table.aggregation() == null ? String.valueOf(table.hitPolicy()) : table.hitPolicy() + ", " + table.aggregation();
    }

    /**
     * What {@code evaluate} of a single result gives when a rule matches: the selected output or, for an
     * aggregation, what it aggregates.
     */
    String result() {
        var aggregation = table.aggregation();
        if (aggregation == null) {
            return "the selected output";
        }
        return switch (aggregation) {
            case SUM -> "the sum of the matching rules' outputs (null if one of them is null)";
            case MIN -> "the smallest of the matching rules' outputs (null if one of them is null)";
            case MAX -> "the largest of the matching rules' outputs (null if one of them is null)";
            case COUNT -> "the number of matching rules";
        };
    }

    /**
     * Whether the table has a default output, which {@code evaluate} gives when no rule matches (DMN's default output
     * values), whatever the hit policy and aggregation (COUNT included: DMN 1.5, 10.3.2.10, step 2).
     */
    boolean hasDefaultOutput() {
        return !table.defaultOutput().isEmpty();
    }

    /** The converters of the output types that are parsed from text, each once, sorted by helper name so sources are stable. */
    List<Converter> parsedConverters() {
        return outputs.stream().map(OutputField::converter).filter(converter -> converter.parserType() != null).distinct()
                .sorted(Comparator.comparing(Converter::helper)).toList();
    }

    /**
     * An input field.
     *
     * @param member     its name in the input class
     * @param enumName   for a string column with a value list, its nested enum; else null
     * @param enumValues the values of that enum's constants, in order; else empty
     * @param zoned      for a time or date-time, whether its values (a list's elements) have a time zone
     * @param list       whether it holds lists, a {@code java.util.List} (of strings, even with a value list)
     */
    record InputField(InputColumn column, String member, @Nullable String enumName, List<String> enumValues, TimeZones.Kind zoned,
            boolean list) {

        static InputField of(InputColumn column, String member, TimeZones.Kind zoned, boolean list) {
            var values = list ? List.<String>of() : valueListOf(column);
            return new InputField(column, member, values.isEmpty() ? null : JavaNames.type(column.name()), values, zoned, list);
        }

        Converter converter() {
            return Converter.of(column.type(), zoned);
        }

        boolean isEnum() {
            return !enumValues.isEmpty();
        }

        /** The nested enum of a column that {@link #isEnum() is one}. */
        String enumType() {
            return Objects.requireNonNull(enumName, "enumName");
        }

        /** The names of the enum's constants, in the order of {@link #enumValues()}. */
        List<String> enumConstants(Language language) {
            return JavaNames.distinct(enumValues, JavaNames::constant, "Values of column '" + column.name() + "'", language);
        }

        /**
         * The values of a string column's value list, or an empty list if it has none (it then stays a
         * String). A value list always holds at least one value.
         */
        private static List<String> valueListOf(InputColumn column) {
            var allowed = column.allowedValues();
            if (column.type() != ColumnType.STRING || allowed == null) {
                return List.of();
            }
            // the engine has already checked that a string column's value list is a list of values
            var values = new LinkedHashSet<String>();
            for (var value : CellParser.parse(allowed, ColumnType.STRING).values().orElseThrow()) {
                values.add((String) value);
            }
            return List.copyOf(values);
        }

        /** The JVM type of the field: its enum (as the input class nests it), its column's type, or a list of that. */
        String javaType() {
            if (list) {
                return "java.util.List<" + converter().javaType() + ">";
            }
            return enumName != null ? enumName : converter().javaType();
        }
    }

    /**
     * An output field.
     *
     * @param member    its name in the output class
     * @param converter how its text value becomes its JVM type
     */
    record OutputField(OutputColumn column, String member, Converter converter) {
    }

    /**
     * How generated code handles a column type.
     *
     * @param javaType     the JVM type of its fields
     * @param binding      the engine builder method that binds an input column of the type
     * @param method       the name of the generated helper that parses an output value, or null for strings
     * @param parserType   the type whose constructor or static method parses a non-null output value, or null for strings
     * @param parserMethod that static method, or null for the constructor
     */
    record Converter(String javaType, String binding, @Nullable String method, @Nullable String parserType, @Nullable String parserMethod) {

        private static final String TEMPORALS = "io.github.brunopacheco1.praecepta.engine.feel.FeelTemporals";

        /** The name of the generated helper of a type whose outputs are parsed ({@link #parserType} not null). */
        String helper() {
            return Objects.requireNonNull(method, "method");
        }

        /** The type that parses output values, of a type whose outputs are parsed. */
        String parser() {
            return Objects.requireNonNull(parserType, "parserType");
        }

        /** @param zoned for a time or date-time, whether its values have a time zone, or for a time a zone id */
        static Converter of(ColumnType type, TimeZones.Kind zoned) {
            if (zoned == TimeZones.Kind.ZONE_ID && type == ColumnType.TIME) {
                // the engine writes a time in a zone with one fixed offset, or at an offset, with that offset
                return new Converter("io.github.brunopacheco1.praecepta.engine.feel.ZonedTime", "zonedTimeInput", "zonedTime", TEMPORALS,
                        "parseZonedTime");
            }
            if (zoned == TimeZones.Kind.ZONED && type == ColumnType.TIME) {
                // an output written as a time in a zone with one fixed offset (00:01:00@Etc/UTC) is the time at that offset
                return new Converter("java.time.OffsetTime", "offsetTimeInput", "offsetTime", TEMPORALS, "parseOffsetTime");
            }
            if (zoned == TimeZones.Kind.ZONED && type == ColumnType.DATE_TIME) {
                // FEEL writes a zone id as @Europe/Paris, which ZonedDateTime.parse does not read
                return new Converter("java.time.ZonedDateTime", "zonedDateTimeInput", "zonedDateTime", TEMPORALS, "parseZonedDateTime");
            }
            return switch (type) {
                case STRING -> new Converter("java.lang.String", "input", null, null, null);
                case NUMBER -> new Converter("java.math.BigDecimal", "numberInput", "number", "java.math.BigDecimal", null);
                // a year of more than four digits is written without Java's '+' (99999-12-31), which LocalDate.parse wants
                case DATE -> new Converter("java.time.LocalDate", "dateInput", "date", TEMPORALS, "parseDate");
                case BOOLEAN -> new Converter("java.lang.Boolean", "booleanInput", "bool", "java.lang.Boolean", "valueOf");
                case TIME -> new Converter("java.time.LocalTime", "timeInput", "time", "java.time.LocalTime", PARSE);
                case DATE_TIME -> new Converter("java.time.LocalDateTime", "dateTimeInput", "dateTime", TEMPORALS, "parseLocalDateTime");
                case DAY_TIME_DURATION -> new Converter("java.time.Duration", "durationInput", "duration", "java.time.Duration", PARSE);
                case YEAR_MONTH_DURATION -> new Converter("java.time.Period", "periodInput", "period", "java.time.Period", PARSE);
            };
        }
    }
}
