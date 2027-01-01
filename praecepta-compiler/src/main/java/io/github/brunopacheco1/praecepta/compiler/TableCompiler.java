/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.OutputStrategy;
import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.ValidationReport;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable.InputColumn;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable.OutputColumn;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnWriter;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.feel.CellParser;
import io.github.brunopacheco1.praecepta.loader.csv.CsvLoader;
import io.github.brunopacheco1.praecepta.loader.excel.ExcelLoader;

/**
 * Compiles one table: loads it, validates it with the engine, renders it as DMN and generates the Java
 * sources that load that DMN at runtime. Independent of any build tool: the Maven plugin (and the Gradle
 * plugin and Quarkus extension) turn their configuration into a {@link TableDefinition} and write the
 * {@link CompiledTable} where their build expects it.
 *
 * <p>A DMN source whose decision requires other decisions, is a literal expression, or is a table that would take other
 * inputs alone than its model declares ({@code customer.age > 17} of a structured {@code customer}), compiles as a decision
 * requirements graph instead: the decision named by {@link TableDefinition#decision()}, or, when it names none,
 * every decision of the model, each with an input record of the input data it needs and a class whose
 * {@code evaluate} evaluates it through the model's {@code DecisionGraph}, held by a model class ({@code CreditModel}).
 * Any other source compiles as before.
 *
 * <pre>{@code
 * var options = CompilerOptions.of("com.acme.pricing", "praecepta-gradle-plugin").withFailOn(Severity.WARNING);
 * var compiled = TableCompiler.compile(TableDefinition.dmn(Path.of("src/main/rules/shipping.dmn")), options);
 * compiled.report().issues().forEach(issue -> log.warn(compiled.className() + ": " + issue));
 * compiled.write(generatedSources, generatedResources);
 * }</pre>
 */
public final class TableCompiler {
    /** A problem with a table, prefixed with the table's name. */
    private static final String TABLE_PROBLEM = "Table '%s': %s";


    private TableCompiler() {
    }

    /**
     * Compiles one table.
     *
     * @return the loaded table, its validation report, its DMN and the generated sources; for a decision model
     *         compiled as a graph, the model, its graph's report, its DMN and the generated sources
     * @throws IllegalArgumentException with a readable message, naming settings as
     *                                  {@link CompilerOptions#settingNames()} does, if the definition, the options (a
     *                                  language's options set for another language) or the
     *                                  table is invalid, or if validation finds issues at least as severe as
     *                                  {@link CompilerOptions#failOn()}; one whose cause is the
     *                                  {@code InvalidDecisionTableException} (or {@code UnsupportedFeatureException},
     *                                  which names what the source uses that Praecepta does not evaluate) that the
     *                                  engine rejected the source with
     */
    public static CompiledTable compile(TableDefinition definition, CompilerOptions options) {
        options.checkLanguageOptions();
        var source = definition.source();
        if (source == null) {
            throw new IllegalArgumentException("Every %s needs a %s".formatted(options.setting("table"), options.setting("source")));
        }
        try {
            return compileSource(definition, source, options);
        } catch (InvalidDecisionTableException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
    }

    private static CompiledTable compileSource(TableDefinition definition, Path source, CompilerOptions options) {
        var model = graphModel(definition, source, options);
        if (model != null) {
            return GraphCompiler.compile(definition, source, model, options);
        }
        var table = load(definition, source, options);
        var name = definition.name();
        var className = JavaNames.type(name != null ? name : table.name());
        var report = validate(table, options.failOn());
        var dmn = DmnWriter.write(table);
        var generator = Generator.of(options.language());
        var sources = generator.table(new TableModel(className, table, fileName(source), generator), options);
        return new CompiledTable(table, options.packageName(), className, report, dmn, sources, null, Map.of(className, report), Map.of(),
                options.language());
    }

    // ---- loading ----------------------------------------------------------------------------------

    /** The decision model of a DMN source to compile as a graph; null for every other source, compiled as a table. */
    private static @Nullable DecisionModel graphModel(TableDefinition definition, Path file, CompilerOptions options) {
        if (!extension(file).equals("dmn") || !Files.isRegularFile(file)) {
            return null;
        }
        checkDmnDefinition(definition, options);
        try {
            return GraphCompiler.model(Files.readAllBytes(file), definition.decision(), file.toString(), options);
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot read table source " + file + ": " + e.getMessage(), e);
        }
    }

    private static DecisionTable load(TableDefinition definition, Path file, CompilerOptions options) {
        if (!Files.isRegularFile(file)) {
            throw new IllegalArgumentException("Table source " + file + " does not exist");
        }
        try (var stream = Files.newInputStream(file)) {
            return switch (extension(file)) {
                case "dmn" -> dmn(definition, stream, options);
                case "xlsx", "xls" -> spreadsheet(definition, file, stream, false, options);
                case "csv" -> spreadsheet(definition, file, stream, true, options);
                default -> throw new IllegalArgumentException("Table source %s: expected a .xlsx, .csv or .dmn file".formatted(file));
            };
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot read table source " + file + ": " + e.getMessage(), e);
        }
    }

    private static String fileName(Path file) {
        return file.getFileName().toString();
    }

    private static String extension(Path file) {
        var fileName = fileName(file);
        return fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    private static DecisionTable dmn(TableDefinition definition, InputStream stream, CompilerOptions options) {
        checkDmnDefinition(definition, options);
        return DmnReader.read(stream, definition.decision());
    }

    private static void checkDmnDefinition(TableDefinition definition, CompilerOptions options) {
        if (definition.hitPolicy() != null || definition.aggregation() != null || !definition.inputs().isEmpty()
                || !definition.outputs().isEmpty()) {
            throw new IllegalArgumentException(("Table source %s: a DMN model declares its own hit policy and columns; "
                    + "remove %s, %s, %s and %s").formatted(definition.source(), options.setting("hitPolicy"),
                            options.setting("aggregation"), options.setting("inputs"), options.setting("outputs")));
        }
    }

    /** An Excel or CSV table: the build declares its hit policy and columns, the file holds its rules. */
    private static DecisionTable spreadsheet(TableDefinition definition, Path file, InputStream stream, boolean csv,
            CompilerOptions options) {
        var where = "Table source " + definition.source();
        checkSpreadsheetDefinition(definition, where, options);
        var inputs = definition.inputs().stream()
                .map(column -> new InputColumn(requiredName(column, where, options), column.type(), column.allowedValues()))
                .toList();
        var outputs = definition.outputs().stream()
                .map(column -> new OutputColumn(requiredName(column, where, options), column.type(), column.priority()))
                .toList();
        var inputNames = new LinkedHashSet<>(inputs.stream().map(InputColumn::name).toList());
        var outputNames = new LinkedHashSet<>(outputs.stream().map(OutputColumn::name).toList());
        var fileName = fileName(file);
        var rules = csv
                ? new CsvLoader(stream, fileName, inputNames, outputNames).getPraecepta()
                : new ExcelLoader(stream, fileName, inputNames, outputNames).getPraecepta();
        var tableName = fileName.substring(0, fileName.lastIndexOf('.'));
        var lists = definition.inputs().stream().filter(ColumnDefinition::list).map(ColumnDefinition::name)
                .collect(Collectors.toSet());
        if (definition.outputs().stream().anyMatch(ColumnDefinition::list)) {
            throw new IllegalArgumentException(where + ": %s only applies to inputs".formatted(options.setting("list")));
        }
        var hitPolicy = Objects.requireNonNull(definition.hitPolicy(), "a spreadsheet's definition is checked to have a hit policy");
        return new DecisionTable(tableName, hitPolicy, definition.aggregation(), inputs, outputs, rules, false, lists);
    }

    private static void checkSpreadsheetDefinition(TableDefinition definition, String where, CompilerOptions options) {
        if (definition.decision() != null) {
            throw new IllegalArgumentException(where + ": %s only applies to DMN sources".formatted(options.setting("decision")));
        }
        if (definition.hitPolicy() == null) {
            throw new IllegalArgumentException(where + ": %s is required for Excel and CSV tables".formatted(options.setting("hitPolicy")));
        }
        if (definition.inputs().isEmpty() || definition.outputs().isEmpty()) {
            throw new IllegalArgumentException(where + ": declare the %s and %s columns"
                    .formatted(options.setting("inputs"), options.setting("outputs")));
        }
    }

    private static String requiredName(ColumnDefinition column, String where, CompilerOptions options) {
        var name = column.name();
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException(where + ": every column needs a %s".formatted(options.setting("name")));
        }
        return name;
    }

    // ---- validation ---------------------------------------------------------------------------

    /**
     * Builds the engine as the generated code will: each input bound with the getter of its generated
     * Java type, so that times and date-times with a time zone, or without, are analysed as the record
     * gives them, and inputs that hold lists as lists. The getters are never called, so no classes are
     * needed yet. A string column with a value list is bound as a string: the table's value list is the
     * generated enum's constants.
     */
    private static ValidationReport validate(DecisionTable table, @Nullable Severity failOn) {
        checkAggregation(table);
        var builder = validationEngine(table);
        bindInputs(builder, table);
        if (failOn != null) {
            builder.failOn(failOn);
        }
        try {
            return builder.build().validationReport();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(TABLE_PROBLEM.formatted(table.name(), e.getMessage()), e);
        }
    }

    /**
     * Checks an aggregating table's outputs as DMN does, and that its one output is a number: the generated classes
     * aggregate a BigDecimal component, though DMN also counts any output and takes the minimum or maximum of any
     * ordered one, as the framework integrations do.
     */
    private static void checkAggregation(DecisionTable table) {
        if (table.aggregation() == null) {
            return;
        }
        try {
            table.aggregation().check(table.outputs());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(TABLE_PROBLEM.formatted(table.name(), e.getMessage()), e);
        }
        if (table.outputs().getFirst().type() != ColumnType.NUMBER) {
            throw new IllegalArgumentException("Table '%s': the generated code supports %s aggregation over a number output only, not a %s"
                    .formatted(table.name(), table.aggregation(), table.outputs().getFirst().type().feelName()));
        }
    }

    /**
     * The engine of a table, its inputs still to bind, whose outputs are as the rules give them. The build tool logs the
     * report's issues, one line each (CompiledTable.report()): the engine does not log it too.
     */
    private static PraeceptaEngine.Builder<Object, PraeceptaOutput> validationEngine(DecisionTable table) {
        return PraeceptaEngine.<Object, PraeceptaOutput>builder()
                .table(table)
                .logValidationReport(false)
                .output(new OutputStrategy<>() {
                    @Override
                    public PraeceptaOutput transform(PraeceptaOutput output) {
                        return output;
                    }

                    // a COUNT engine checks when built that its strategy counts; the generated strategy does
                    @Override
                    public PraeceptaOutput count(int matches) {
                        return new PraeceptaOutput(Map.of());
                    }
                });
    }

    /**
     * Binds the columns that name what they read, and the inputs the cells compare with, with the getters of their
     * generated Java types ({@link #bind}); a column whose input expression is an expression is computed from the
     * inputs it reads.
     */
    private static void bindInputs(PraeceptaEngine.Builder<Object, PraeceptaOutput> builder, DecisionTable table) {
        try {
            var zoned = TimeZones.of(table);
            var lists = table.listInputs();
            table.inputs().stream().filter(column -> CellParser.isName(column.name()))
                    .forEach(column -> bind(builder, column.name(), column.type(), zoned.input(column.name()), lists.contains(column.name())));
            table.namedInputs().forEach((name, type) -> bind(builder, name, type, zoned.input(name), lists.contains(name)));
        } catch (IllegalArgumentException e) {
            var message = e.getMessage();
            throw new IllegalArgumentException(message != null && message.startsWith("Table '") ? message
                    : TABLE_PROBLEM.formatted(table.name(), message), e);
        }
    }

    /**
     * Binds an input with a getter of the Java type generated code gives it, a {@code java.util.List} of
     * that type for an input that holds lists; validation never calls it.
     */
    private static void bind(PraeceptaEngine.Builder<Object, PraeceptaOutput> builder, String name, ColumnType type,
            TimeZones.Kind zoned, boolean list) {
        if (list) {
            if (type == ColumnType.STRING) {
                builder.listInput(name, input -> List.<String>of());
            } else {
                builder.listInput(name, type, input -> List.of());
            }
            return;
        }
        switch (type) {
            case STRING -> builder.input(name, input -> null);
            case NUMBER -> builder.numberInput(name, input -> null);
            case DATE -> builder.dateInput(name, input -> null);
            case BOOLEAN -> builder.booleanInput(name, input -> null);
            case TIME -> {
                switch (zoned) {
                    case ZONED -> builder.offsetTimeInput(name, input -> null);
                    case ZONE_ID -> builder.zonedTimeInput(name, input -> null);
                    case LOCAL -> builder.timeInput(name, input -> null);
                }
            }
            case DATE_TIME -> {
                if (zoned == TimeZones.Kind.ZONED) {
                    builder.zonedDateTimeInput(name, input -> null);
                } else {
                    builder.dateTimeInput(name, input -> null);
                }
            }
            case DAY_TIME_DURATION -> builder.durationInput(name, input -> null);
            case YEAR_MONTH_DURATION -> builder.periodInput(name, input -> null);
        }
    }
}
