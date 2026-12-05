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

/**
 * Generates the Kotlin sources of a table ({@link TableModel}), for a table {@code Discount}:
 * <ul>
 * <li>{@code DiscountInput}: a data class with a nullable property per input field, as any input may be missing; a
 * string column with a value list gets a nested enum class, and an input that holds lists a
 * {@code kotlin.collections.List} of its type;</li>
 * <li>{@code DiscountOutput}: a data class with a nullable property per output column;</li>
 * <li>{@code Discount}: an object that loads {@code Discount.dmn} from the classpath once and evaluates it:
 * {@code evaluate} gives a single-hit table's output or null (where Java gives an {@code Optional}), and a multi-hit
 * table's outputs as a list;</li>
 * <li>{@code DiscountDecisions}: the provider of the typed decision, a class with a constructor for
 * {@code java.util.ServiceLoader}.</li>
 * </ul>
 * The JVM types are those of the Java output, so a Kotlin and a Java project see the same classes of values.
 */
final class KotlinSourceGenerator {

    /** A {@code ${name}} slot in a template. */
    private static final Pattern SLOT = Pattern.compile("\\$\\{(\\w+)}");

    /** Starts each input binding. */
    private static final String BINDING_LINE = "\n                    .";

    private static final String INPUT_CLASS = """
            /**
             * Input of the [${Decision}] decision.
             */
            ${declaration}${enums}
            """;

    /** Nested in the input class for each string column with a value list. */
    private static final String VALUE_ENUM = """

                /** Values of column ${column}. */
                enum class ${Enum}(
                    /** The value as written in the table. */
                    val value: kotlin.String,
                ) {
            ${constants}
                }
            """;

    private static final String OUTPUT_CLASS = """
            /**
             * Output of a rule of the [${Decision}] decision.
             */
            ${declaration}
            """;

    private static final String DECISION_OBJECT = """
            /**
             * The ${table} decision table (hit policy ${hitPolicy}).
             *
             * Rules are read once from `${Decision}.dmn` on the classpath, written by
             * ${generator} from ${source} and validated at build time.
             * All functions are thread-safe.
             */
            object ${Decision} {

                /** The DMN resource, relative to this class. */
                const val RESOURCE: kotlin.String = ${resource}

                private val ENGINE: ${Engine}<${Input}, ${Output}> = build()

            ${evaluate}
                /** The underlying engine, e.g. to pass around as a function. */
                fun engine(): ${Engine}<${Input}, ${Output}> = ENGINE

                /** Findings of the static analysis (overlaps, unreachable rules, gaps). */
                fun validationReport(): ${Report} = ENGINE.validationReport()

                /**
                 * The decision ${decision} with its types, as the Spring Boot, Micronaut and Quarkus
                 * integrations inject it, and this table's engine, by the decision's name (`${Decision}Decisions`).
                 */
                fun decision(): ${Typed}<${Input}, ${Result}> = DECISION

                private val DECISION: ${Typed}<${Input}, ${Result}> =
                    object : ${Typed}<${Input}, ${Result}>(${name}, ${Input}::class.java) {
                        override fun outputType(): java.lang.reflect.Type = ${outputType}

                        override fun evaluate(input: ${Input}): ${Result} = ${Decision}.evaluate(input)

                        override fun validationReport(): ${Report} = ENGINE.validationReport()

                        override fun engine(): java.util.Optional<${Engine}<${Input}, *>> = java.util.Optional.of(ENGINE)

                        override fun engineType(): java.util.Optional<java.lang.reflect.Type> =
                            java.util.Optional.of(parameterized(${Engine}::class.java, ${Input}::class.java, ${Output}::class.java))
                    }

                private fun build(): ${Engine}<${Input}, ${Output}> {
                    val dmn = ${Decision}::class.java.getResourceAsStream(RESOURCE)
                        ?: throw kotlin.IllegalStateException("Missing resource $RESOURCE next to " + ${Decision}::class.java.name)
                    try {
                        return dmn.use {
                            ${Engine}.builder<${Input}, ${Output}>()
                                .table(io.github.brunopacheco1.praecepta.engine.dmn.DmnReader.read(it))${bindings}
                                .output(${outputStrategy})
                                .build()
                        }
                    } catch (e: java.io.IOException) {
                        throw java.io.UncheckedIOException(e)
                    }
                }

                private fun toOutput(output: ${PraeceptaOutput}): ${Output} {
                    val values = output.values()
                    return ${Output}(
            ${arguments}
                    )
                }
            ${parsers}}
            """;

    /** {@code evaluate} of a table that selects one output: a single-hit policy, or an aggregation. */
    private static final String EVALUATE_ONE = """
                /**
                 * Evaluates the table: ${result}, or ${noMatch} if no rule matches.
                 *
                 * @throws ${Exceptions}HitPolicyViolationException if the hit policy is violated
                 * @throws ${Exceptions}InvalidInputException if a value is outside its column's value list
                 */
                fun evaluate(input: ${Input}): ${Output}? = ENGINE.evaluateOne(input)
            """;

    /** {@code evaluate} of a table that returns the outputs of every matching rule. */
    private static final String EVALUATE_ALL = """
                /**
                 * Evaluates the table: the outputs of every matching rule, in hit-policy order; ${noMatch} if no rule matches.
                 *
                 * @throws ${Exceptions}InvalidInputException if a value is outside its column's value list
                 */
                fun evaluate(input: ${Input}): ${List}<${Output}> = ENGINE.evaluate(input)
            """;

    /** Parses the output values of one column type. */
    private static final String OUTPUT_PARSER = """

                private fun ${method}(value: kotlin.String?): ${Type}? = value?.let { ${parse} }
            """;

    /**
     * The output strategy of an aggregating table, whose one NUMBER output is checked when compiling; sums keep FEEL's 34
     * significant digits, as the Java output does. The engine never passes it a missing value: a matching rule whose
     * output is missing is the result, so {@code !!} never throws.
     */
    private static final String AGGREGATING_OUTPUT = """
            object : io.github.brunopacheco1.praecepta.engine.OutputStrategy<${Output}> {
                                    override fun transform(output: ${PraeceptaOutput}): ${Output} = toOutput(output)

                                    override fun sum(a: ${Output}, b: ${Output}): ${Output} =
                                        ${Output}(a.${field}!!.add(b.${field}!!, java.math.MathContext.DECIMAL128))

                                    override fun min(a: ${Output}, b: ${Output}): ${Output} = if (a.${field}!! <= b.${field}!!) a else b

                                    override fun max(a: ${Output}, b: ${Output}): ${Output} = if (a.${field}!! >= b.${field}!!) a else b

                                    override fun count(matches: kotlin.Int): ${Output} = ${Output}(java.math.BigDecimal.valueOf(matches.toLong()))
                                }""";

    private final String packageName;
    private final String generator;
    private final List<String> fileHeader;
    private final TableModel model;

    /** @param options the package, the tool named in the files and the file header; Kotlin has no options of its own yet */
    KotlinSourceGenerator(CompilerOptions options, TableModel model) {
        this.packageName = options.packageName();
        this.generator = options.generator();
        this.fileHeader = Generator.headerLines(options.fileHeader(), options.setting("fileHeader"));
        this.model = model;
    }

    Map<String, String> generate() {
        var sources = new LinkedHashMap<String, String>();
        sources.put(model.inputType(), header() + inputClass());
        sources.put(model.outputType(), header() + outputClass());
        sources.put(model.className(), header() + decisionObject());
        sources.put(model.providerClass(), header() + KotlinSyntax.provider(model.sourceFile(), model.providerClass(),
                List.of(model.className())));
        return sources;
    }

    // ---- the input and output classes ---------------------------------------------------------------

    private String inputClass() {
        var properties = new StringJoiner("\n");
        var enums = new StringBuilder();
        for (var input : model.inputs()) {
            // any input may be missing; an enum is nested in the input class, which names it unqualified
            var type = input.isEnum() ? input.enumType() + "?" : KotlinSyntax.nullable(input.javaType());
            properties.add("    val " + input.member() + ": " + type + ",");
            if (input.isEnum()) {
                enums.append(valueEnum(input));
            }
        }
        return fill(INPUT_CLASS, Map.of("declaration", dataClass(model.inputType(), properties.toString()),
                "enums", enums.isEmpty() ? "" : " {\n" + enums + "}"));
    }

    private String valueEnum(TableModel.InputField input) {
        var values = input.enumValues();
        var names = input.enumConstants(Language.KOTLIN);
        var constants = new StringJoiner("\n");
        for (int v = 0; v < values.size(); v++) {
            constants.add("        " + names.get(v) + "(" + KotlinSyntax.stringLiteral(values.get(v)) + "),");
        }
        return fill(VALUE_ENUM, Map.of(
                "column", KotlinSyntax.code(input.column().name()),
                "Enum", input.enumType(),
                "constants", constants.toString()));
    }

    private String outputClass() {
        var properties = new StringJoiner("\n");
        for (var output : model.outputs()) {
            // an output is missing where a rule leaves it empty or it reads a missing input
            properties.add("    val " + output.member() + ": " + KotlinSyntax.nullable(output.converter().javaType()) + ",");
        }
        return fill(OUTPUT_CLASS, Map.of("declaration", dataClass(model.outputType(), properties.toString())));
    }

    /**
     * The declaration of a data class of these properties, one per line; a plain class without them, as a data class
     * needs one at least (a table whose inputs are all expressions has none).
     */
    private static String dataClass(String name, String properties) {
        return properties.isEmpty() ? "class " + name : "data class " + name + "(\n" + properties + "\n)";
    }

    // ---- the decision object ------------------------------------------------------------------------

    /** The {@code evaluate} function: the selected output or null, or every output. */
    private String evaluate(boolean single) {
        if (single) {
            var noMatch = model.hasDefaultOutput() ? "the table's default output" : "null";
            return fill(EVALUATE_ONE, Map.of("result", model.result(), "noMatch", noMatch));
        }
        var noMatch = model.hasDefaultOutput() ? "the table's default output alone" : "an empty list";
        return fill(EVALUATE_ALL, Map.of("noMatch", noMatch));
    }

    private String decisionObject() {
        var table = model.table();
        var bindings = new StringBuilder();
        for (var input : model.inputs()) {
            bindings.append(inputBinding(input));
        }
        var arguments = new StringJoiner("\n");
        for (var output : model.outputs()) {
            var value = "values[" + KotlinSyntax.stringLiteral(output.column().name()) + "]";
            var converter = output.converter();
            arguments.add("            " + (converter.parserType() == null ? value : converter.helper() + "(" + value + ")") + ",");
        }
        var single = model.singleResult();
        var result = single ? model.outputType() + "?" : KotlinSyntax.LIST + "<" + model.outputType() + ">";
        var outputType = single ? model.outputType() + "::class.java"
                : "parameterized(" + KotlinSyntax.LIST + "::class.java, " + model.outputType() + "::class.java)";
        return fill(DECISION_OBJECT, Map.ofEntries(
                Map.entry("table", KotlinSyntax.code(table.name())),
                Map.entry("hitPolicy", model.hitPolicy()),
                Map.entry("generator", KotlinSyntax.kdoc(generator)),
                Map.entry("source", KotlinSyntax.code(model.sourceFile())),
                Map.entry("resource", KotlinSyntax.stringLiteral(model.className() + ".dmn")),
                Map.entry("evaluate", evaluate(single)),
                Map.entry("decision", KotlinSyntax.code(table.name())),
                Map.entry("Result", result),
                Map.entry("name", KotlinSyntax.stringLiteral(table.name())),
                Map.entry("outputType", outputType),
                Map.entry("bindings", bindings.toString()),
                Map.entry("outputStrategy", outputStrategy()),
                Map.entry("arguments", arguments.toString()),
                Map.entry("parsers", outputParsers())));
    }

    /** The engine builder call that reads an input field from the input class, on a line of its own. */
    private String inputBinding(TableModel.InputField input) {
        var column = KotlinSyntax.stringLiteral(input.column().name());
        var getter = model.inputType() + "::" + input.member();
        if (input.list()) {
            var type = input.column().type();
            return type == ColumnType.STRING
                    ? BINDING_LINE + "listInput(%s, %s)".formatted(column, getter)
                    : BINDING_LINE + "listInput(%s, io.github.brunopacheco1.praecepta.engine.beans.ColumnType.%s, %s)"
                            .formatted(column, type.name(), getter);
        }
        if (!input.isEnum()) {
            return BINDING_LINE + "%s(%s, %s)".formatted(input.converter().binding(), column, getter);
        }
        var enumType = model.inputType() + "." + input.enumType();
        return BINDING_LINE + "enumInput(%s, %s::class.java, %s::value, %s)".formatted(column, enumType, enumType, getter);
    }

    private String outputStrategy() {
        if (model.table().aggregation() == null) {
            return "::toOutput";
        }
        return fill(AGGREGATING_OUTPUT, Map.of("field", model.outputs().getFirst().member()));
    }

    /** One parsing helper per output type that needs it, sorted by name so the source is stable. */
    private String outputParsers() {
        var parsers = new StringBuilder();
        model.parsedConverters().forEach(converter -> parsers.append(fill(OUTPUT_PARSER, Map.of(
                "method", converter.helper(),
                "Type", KotlinSyntax.type(converter.javaType()),
                "parse", parse(converter)))));
        return parsers.toString();
    }

    /**
     * The Kotlin expression that parses {@code it}, a non-null output value: a constructor or static method call, or
     * {@code it.toBoolean()}, which reads {@code true} in any case as Java's {@code Boolean.valueOf} does.
     */
    private static String parse(TableModel.Converter converter) {
        var type = converter.parser();
        var method = converter.parserMethod();
        if (type.equals(KotlinSyntax.JAVA_BOOLEAN)) {
            return "it.toBoolean()";
        }
        return method == null ? type + "(it)" : type + "." + method + "(it)";
    }

    // ---- helpers --------------------------------------------------------------------------------

    private String header() {
        return KotlinSyntax.header(fileHeader, generator, model.sourceFile(), packageName);
    }

    /** The template with every slot replaced by its value, in one pass, so a value is never searched for slots. */
    private String fill(String template, Map<String, String> slots) {
        return SLOT.matcher(template).replaceAll(slot -> Matcher.quoteReplacement(switch (slot.group(1)) {
            case "Decision" -> model.className();
            case "Input" -> model.inputType();
            case "Output" -> model.outputType();
            case "Engine" -> KotlinSyntax.ENGINE + "PraeceptaEngine";
            case "Report" -> KotlinSyntax.ENGINE + "ValidationReport";
            case "Typed" -> TypedSources.TYPED_DECISION;
            case "PraeceptaOutput" -> KotlinSyntax.ENGINE + "beans.PraeceptaOutput";
            case "Exceptions" -> KotlinSyntax.ENGINE + "exceptions.";
            case "List" -> KotlinSyntax.LIST;
            default -> Objects.requireNonNull(slots.get(slot.group(1)), slot.group());
        }));
    }
}
