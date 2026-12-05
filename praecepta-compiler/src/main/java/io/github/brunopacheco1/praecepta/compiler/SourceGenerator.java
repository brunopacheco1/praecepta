/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;

/**
 * Generates the Java sources of a table ({@link TableModel}), for a table {@code Discount}:
 * <ul>
 * <li>{@code DiscountInput}: a record with one component per input column ({@code String},
 * {@code BigDecimal}, {@code LocalDate}, {@code Boolean}, {@code LocalTime} or {@code OffsetTime},
 * {@code LocalDateTime} or {@code ZonedDateTime} (see {@link TimeZones}; a time with a zone id is a {@code ZonedTime}), {@code Duration} or
 * {@code Period}), and one per other input the cells compare with;
 * a string column with a value list gets a nested enum,
 * bound to the engine's int-coded path, and an input that holds lists a {@code java.util.List} of its type;</li>
 * <li>{@code DiscountOutput}: a record with one component per output column;</li>
 * <li>{@code Discount}: loads {@code Discount.dmn} from the classpath once and evaluates it.</li>
 * </ul>
 * Every type outside the package is fully qualified, so table and column names cannot clash with imports.
 *
 * <p>Each file is written from the templates below: {@code ${Decision}}, {@code ${Input}} and
 * {@code ${Output}} stand for the generated class names, and every other {@code ${slot}} for the code
 * that depends on the table's columns.
 */
final class SourceGenerator {

    /** A {@code ${name}} slot in a template. */
    private static final Pattern SLOT = Pattern.compile("\\$\\{(\\w+)}");

    /** Starts each input binding: generated sources always use {@code \n}, whatever the platform. */
    private static final String BINDING_LINE = "\n                    ";

    // ---- templates ------------------------------------------------------------------------------

    private static final String INPUT_RECORD = """
            /**
             * Input of the {@link ${Decision}} decision.
             */
            public record ${Input}(${components}) {
            ${enums}}
            """;

    /** Nested in the input record for each string column with a value list. */
    private static final String VALUE_ENUM = """

                /** Values of column {@code ${column}}. */
                public enum ${Enum} {
            ${constants}

                    private final java.lang.String value;

                    ${Enum}(java.lang.String value) {
                        this.value = value;
                    }

                    /** The value as written in the table. */
                    public java.lang.String value() {
                        return value;
                    }
                }
            """;

    private static final String OUTPUT_RECORD = """
            /**
             * Output of a rule of the {@link ${Decision}} decision.
             */
            public record ${Output}(${components}) {

                static ${Output} of(io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput output) {
                    var values = output.values();
                    return new ${Output}(${arguments});
                }
            ${parsers}}
            """;

    /** Parses the output values of one column type in the output record. */
    private static final String OUTPUT_PARSER = """

                private static ${Type} ${method}(java.lang.${N}String value) {
                    return value == null ? null : ${parser}(value);
                }
            """;

    private static final String DECISION_CLASS = """
            /**
             * The {@code ${table}} decision table (hit policy ${hitPolicy}).
             *
             * <p>Rules are read once from {@code ${Decision}.dmn} on the classpath, written by
             * ${generator} from {@code ${source}} and validated at build time.
             * Instances are not needed: all methods are static and thread-safe.
             */
            public final class ${Decision} {

                /** The DMN resource, relative to this class. */
                public static final java.lang.String RESOURCE = ${resource};

                private static final io.github.brunopacheco1.praecepta.engine.PraeceptaEngine<${Input}, ${Output}> ENGINE = build();

                private ${Decision}() {
                }

            ${evaluate}
                /** The underlying engine, e.g. to pass around as a function. */
                public static io.github.brunopacheco1.praecepta.engine.PraeceptaEngine<${Input}, ${Output}> engine() {
                    return ENGINE;
                }

                /** Findings of the static analysis (overlaps, unreachable rules, gaps). */
                public static io.github.brunopacheco1.praecepta.engine.ValidationReport validationReport() {
                    return ENGINE.validationReport();
                }

                /**
                 * The decision {@code ${decision}} with its Java types, as the Spring Boot, Micronaut and Quarkus
                 * integrations inject it, and this table's engine, by the decision's name ({@code ${Decision}Decisions}).
                 */
                public static io.github.brunopacheco1.praecepta.engine.TypedDecision<${Input}, ${Result}> decision() {
                    return DECISION;
                }

                private static final io.github.brunopacheco1.praecepta.engine.TypedDecision<${Input}, ${Result}> DECISION =
                        new io.github.brunopacheco1.praecepta.engine.TypedDecision<>(${name}, ${Input}.class) {
                            @java.lang.Override
                            public java.lang.reflect.Type outputType() {
                                return parameterized(${Container}.class, ${Output}.class);
                            }

                            @java.lang.Override
                            public ${Result} evaluate(${Input} input) {
                                return ${Decision}.evaluate(input);
                            }

                            @java.lang.Override
                            public io.github.brunopacheco1.praecepta.engine.ValidationReport validationReport() {
                                return ENGINE.validationReport();
                            }

                            @java.lang.Override
                            public java.util.Optional<io.github.brunopacheco1.praecepta.engine.PraeceptaEngine<${Input}, ?>> engine() {
                                return java.util.Optional.of(ENGINE);
                            }

                            @java.lang.Override
                            public java.util.Optional<java.lang.reflect.Type> engineType() {
                                return java.util.Optional.of(parameterized(io.github.brunopacheco1.praecepta.engine.PraeceptaEngine.class,
                                        ${Input}.class, ${Output}.class));
                            }
                        };

                private static io.github.brunopacheco1.praecepta.engine.PraeceptaEngine<${Input}, ${Output}> build() {
                    try (var dmn = ${Decision}.class.getResourceAsStream(RESOURCE)) {
                        if (dmn == null) {
                            throw new java.lang.IllegalStateException("Missing resource " + RESOURCE + " next to " + ${Decision}.class.getName());
                        }
                        return io.github.brunopacheco1.praecepta.engine.PraeceptaEngine.<${Input}, ${Output}>builder()
                                .table(io.github.brunopacheco1.praecepta.engine.dmn.DmnReader.read(dmn))${bindings}
                                .output(${outputStrategy})
                                .build();
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }
            }
            """;

    /** {@code evaluate} of a table that selects one output: a single-hit policy, or an aggregation. */
    private static final String EVALUATE_ONE = """
                /**
                 * @return ${result}, or ${noMatch} if no rule matches
                 * @throws io.github.brunopacheco1.praecepta.engine.exceptions.HitPolicyViolationException if the hit policy is violated
                 * @throws io.github.brunopacheco1.praecepta.engine.exceptions.InvalidInputException if a value is outside its column's value list
                 */
                public static java.util.Optional<${Output}> evaluate(${Input} input) {
                    return java.util.Optional.ofNullable(ENGINE.evaluateOne(input));
                }
            """;

    /** {@code evaluate} of a table that returns the outputs of every matching rule. */
    private static final String EVALUATE_ALL = """
                /**
                 * @return the outputs of every matching rule, in hit-policy order; ${noMatch} if no rule matches
                 * @throws io.github.brunopacheco1.praecepta.engine.exceptions.InvalidInputException if a value is outside its column's value list
                 */
                public static java.util.List<${Output}> evaluate(${Input} input) {
                    return ENGINE.evaluate(input);
                }
            """;

    /**
     * The output strategy of an aggregating table, whose one NUMBER output is checked when compiling; sums
     * keep FEEL's 34 significant digits (DMN 1.5, 10.3.2.3.1), as the framework integrations' map-based engines
     * do. The engine never passes it a missing value: a matching rule whose output is missing is the result
     * (FEEL's {@code sum}, {@code min} and {@code max} are null for a list that holds null, 10.3.4.4). It is
     * pasted mid-line after {@code .output(} in the decision class, so its first line has no indentation and the
     * others carry the generated file's own.
     */
    private static final String AGGREGATING_OUTPUT = """
            new io.github.brunopacheco1.praecepta.engine.OutputStrategy<${Output}>() {
                                    @java.lang.Override
                                    public ${Output} transform(io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput output) {
                                        return ${Output}.of(output);
                                    }

                                    @java.lang.Override
                                    public ${Output} sum(${Output} a, ${Output} b) {
                                        return new ${Output}(a.${field}().add(b.${field}(), java.math.MathContext.DECIMAL128));
                                    }

                                    @java.lang.Override
                                    public ${Output} min(${Output} a, ${Output} b) {
                                        return a.${field}().compareTo(b.${field}()) <= 0 ? a : b;
                                    }

                                    @java.lang.Override
                                    public ${Output} max(${Output} a, ${Output} b) {
                                        return a.${field}().compareTo(b.${field}()) >= 0 ? a : b;
                                    }

                                    @java.lang.Override
                                    public ${Output} count(int matches) {
                                        return new ${Output}(java.math.BigDecimal.valueOf(matches));
                                    }
                                }""";

    // ---- generator ------------------------------------------------------------------------------

    private final String packageName;
    /** The tool named in the generated files, such as praecepta-maven-plugin. */
    private final String generator;
    private final TableModel model;
    private final String className;
    private final DecisionTable table;
    private final String sourceFile;
    private final String inputType;
    private final String outputType;

    /** Lines put first in every generated file as {@code //} comments, e.g. an SPDX header; empty for none. */
    private final List<String> fileHeader;
    /** Whether the generated files carry JSpecify's nullness annotations ({@link JavaOptions#nullMarked}). */
    private final boolean nullMarked;

    /** @param options the package, the tool named in the files, the file header and the {@link JavaOptions} */
    SourceGenerator(CompilerOptions options, TableModel model) {
        this.fileHeader = Generator.headerLines(options.fileHeader(), options.setting("fileHeader"));
        this.nullMarked = options.javaOptions().nullMarked();
        this.packageName = options.packageName();
        this.generator = options.generator();
        this.model = model;
        this.className = model.className();
        this.table = model.table();
        this.sourceFile = model.sourceFile();
        this.inputType = model.inputType();
        this.outputType = model.outputType();
    }

    Map<String, String> generate() {
        var sources = new LinkedHashMap<String, String>();
        sources.put(inputType, header() + TypedSources.nullMarked(inputRecord(), nullMarked));
        sources.put(outputType, header() + TypedSources.nullMarked(outputRecord(), nullMarked));
        sources.put(className, header() + TypedSources.nullMarked(decisionClass(), nullMarked));
        var provider = model.providerClass();
        sources.put(provider, header() + TypedSources.provider(sourceFile, provider, List.of(className), nullMarked));
        return sources;
    }

    // ---- input record ---------------------------------------------------------------------------

    private String inputRecord() {
        var components = new StringJoiner(", ");
        var enums = new StringBuilder();
        for (var input : model.inputs()) {
            // any input may be missing
            components.add(TypedSources.nullableType(input.javaType(), nullMarked) + " " + input.member());
            if (input.isEnum()) {
                enums.append(valueEnum(input));
            }
        }
        return fill(INPUT_RECORD, Map.of("components", components.toString(), "enums", enums.toString()));
    }

    private String valueEnum(TableModel.InputField input) {
        var values = input.enumValues();
        var names = input.enumConstants(Language.JAVA);
        var constants = new StringJoiner(",\n", "", ";");
        for (int v = 0; v < values.size(); v++) {
            constants.add("        " + names.get(v) + "(" + stringLiteral(values.get(v)) + ")");
        }
        return fill(VALUE_ENUM, Map.of(
                "column", javadoc(input.column().name()),
                "Enum", input.enumType(),
                "constants", constants.toString()));
    }

    // ---- output record --------------------------------------------------------------------------

    private String outputRecord() {
        var components = new StringJoiner(", ");
        var arguments = new StringJoiner(",\n                ");
        for (var output : model.outputs()) {
            var converter = output.converter();
            // an output is missing where a rule leaves it empty or it reads a missing input
            components.add(TypedSources.nullableType(converter.javaType(), nullMarked) + " " + output.member());
            var value = "values.get(" + stringLiteral(output.column().name()) + ")";
            arguments.add(converter.parserType() == null ? value : converter.helper() + "(" + value + ")");
        }
        return fill(OUTPUT_RECORD, Map.of(
                "components", components.toString(),
                "arguments", arguments.toString(),
                "parsers", outputParsers()));
    }

    /** One parsing helper per output type that needs it, sorted by name so the source is stable. */
    private String outputParsers() {
        var parsers = new StringBuilder();
        model.parsedConverters().forEach(converter -> parsers.append(fill(OUTPUT_PARSER, Map.of(
                "Type", TypedSources.nullableType(converter.javaType(), nullMarked),
                "method", converter.helper(),
                "parser", parser(converter)))));
        return parsers.toString();
    }

    /** The Java expression that parses a non-null output value, called with it: {@code new java.math.BigDecimal}. */
    private static String parser(TableModel.Converter converter) {
        var method = converter.parserMethod();
        return method == null ? "new " + converter.parser() : converter.parser() + "." + method;
    }

    // ---- decision class -------------------------------------------------------------------------

    private String decisionClass() {
        var singleResult = model.singleResult();
        var hitPolicy = model.hitPolicy();
        var bindings = new StringBuilder();
        for (var input : model.inputs()) {
            bindings.append(inputBinding(input));
        }
        var container = singleResult ? "java.util.Optional" : "java.util.List";
        return fill(DECISION_CLASS, Map.ofEntries(
                Map.entry("decision", javadoc(table.name())),
                Map.entry("name", stringLiteral(table.name())),
                Map.entry("Container", container),
                Map.entry("Result", container + "<" + outputType + ">"),
                Map.entry("table", javadoc(table.name())),
                Map.entry("hitPolicy", hitPolicy),
                Map.entry("source", javadoc(sourceFile)),
                Map.entry("generator", javadoc(generator)),
                Map.entry("resource", stringLiteral(className + ".dmn")),
                Map.entry("evaluate", singleResult
                        ? fill(EVALUATE_ONE, Map.of("result", model.result(), "noMatch", noMatch(true)))
                        : fill(EVALUATE_ALL, Map.of("noMatch", noMatch(false)))),
                Map.entry("bindings", bindings.toString()),
                Map.entry("outputStrategy", outputStrategy())));
    }

    /**
     * What {@code evaluate} gives when no rule matches: nothing, or the table's default output (DMN's default
     * output values), which the engine gives whatever the hit policy and aggregation (COUNT included: DMN 1.5,
     * 10.3.2.10, step 2).
     */
    private String noMatch(boolean singleResult) {
        if (!model.hasDefaultOutput()) {
            return "empty";
        }
        return singleResult ? "the table's default output" : "the table's default output alone";
    }

    /**
     * The engine builder call that reads an input column from the input record. It starts with a newline
     * and the call's indentation, so the bindings follow {@code .table(...)} directly in the template and a
     * table without inputs adds nothing there.
     */
    private String inputBinding(TableModel.InputField input) {
        var column = stringLiteral(input.column().name());
        var getter = inputType + "::" + input.member();
        if (input.list()) {
            var type = input.column().type();
            return type == ColumnType.STRING
                    ? BINDING_LINE + ".listInput(%s, %s)".formatted(column, getter)
                    : BINDING_LINE + ".listInput(%s, io.github.brunopacheco1.praecepta.engine.beans.ColumnType.%s, %s)"
                            .formatted(column, type.name(), getter);
        }
        if (!input.isEnum()) {
            return BINDING_LINE + ".%s(%s, %s)".formatted(input.converter().binding(), column, getter);
        }
        var enumType = inputType + "." + input.enumType();
        return BINDING_LINE + ".enumInput(%s, %s.class, %s::value, %s)".formatted(column, enumType, enumType, getter);
    }

    private String outputStrategy() {
        if (table.aggregation() == null) {
            return outputType + "::of";
        }
        return fill(AGGREGATING_OUTPUT, Map.of("field", model.outputs().getFirst().member()));
    }

    // ---- helpers --------------------------------------------------------------------------------

    private String header() {
        var java = new StringBuilder();
        for (var line : fileHeader) {
            java.append(line.isEmpty() ? "//" : "// " + line).append('\n');
        }
        java.append("// Generated by ").append(generator).append(" from ").append(javadoc(sourceFile)).append(". Do not edit.\n");
        if (!packageName.isEmpty()) {
            java.append("package ").append(packageName).append(";\n");
        }
        return java.append('\n').toString();
    }

    /**
     * The template with every slot replaced by its value. One pass over the template: a value is
     * never searched for slots, so a column named {@code ${Output}} stays as it is.
     */
    private String fill(String template, Map<String, String> slots) {
        return SLOT.matcher(template).replaceAll(slot -> Matcher.quoteReplacement(switch (slot.group(1)) {
            case "Decision" -> className;
            case "Input" -> inputType;
            case "Output" -> outputType;
            case "N" -> nullMarked ? TypedSources.NULLABLE : "";
            default -> Objects.requireNonNull(slots.get(slot.group(1)), slot.group());
        }));
    }

    static String stringLiteral(String value) {
        var java = new StringBuilder("\"");
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> java.append("\\\"");
                case '\\' -> java.append("\\\\");
                case '\n' -> java.append("\\n");
                case '\r' -> java.append("\\r");
                case '\t' -> java.append("\\t");
                default -> {
                    if (c < 0x20) {
                        java.append("\\u%04x".formatted((int) c));
                    } else {
                        java.append(c);
                    }
                }
            }
        }
        return java.append('"').toString();
    }

    static String javadoc(String text) {
        // backslashes too: javac decodes unicode escapes (backslash, 'u', hex digits) even inside comments
        return text.replace("\\", "&#92;").replace("*/", "*&#47;").replace("@", "&#64;").replace("{", "&#123;").replace("}", "&#125;")
                .replaceAll("[\\r\\n]", " ");
    }
}
