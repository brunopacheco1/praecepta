/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Generates the Kotlin sources of a decision model compiled as a decision requirements graph ({@link GraphModel}), for a
 * model {@code Credit} whose decisions are {@code Risk Category} and {@code Monthly Limit}:
 * <ul>
 * <li>{@code CreditModel}: an object that loads {@code CreditModel.dmn} from the classpath once into a
 * {@code DecisionGraph}, and holds a data class for each structured input data ({@code CreditModel.Loan});</li>
 * <li>per decision, {@code MonthlyLimitInput}: a data class of the input data the decision needs, each nullable;</li>
 * <li>per decision whose value is a context, or a list of contexts, {@code PricingOutput}: a data class of its
 * components;</li>
 * <li>per decision, {@code MonthlyLimit}: an object whose {@code evaluate(MonthlyLimitInput)} evaluates it through the
 * graph and gives its value, nullable as FEEL's null is any type's value.</li>
 * </ul>
 * A context's data class converts from and to the graph's maps in its companion object ({@code of}) and {@code toMap},
 * both internal, so a nested class is never named {@code Companion} ({@link KotlinGenerator#reservedTypeNames()}).
 */
final class KotlinGraphSourceGenerator {

    /** A {@code ${name}} slot in a template. */
    private static final Pattern SLOT = Pattern.compile("\\$\\{(\\w+)}");
    /** The template slot of the model object's name. */
    private static final String MODEL_SLOT = "Model";
    /** The template slot of a decision's input class's name. */
    private static final String INPUT = "Input";

    private static final String MODEL_OBJECT = """
            /**
             * The ${model} decision model: a decision requirements graph of the decisions ${decisions}.
             *
             * Read once from `${Model}.dmn` on the classpath, written by ${generator} from
             * ${source} and validated at build time. Each decision has an object of its own, whose
             * `evaluate` evaluates it through [graph], each decision it requires once.
             * All functions are thread-safe.
             */
            object ${Model} {

                /** The DMN resource, relative to this class. */
                const val RESOURCE: kotlin.String = ${resource}

                private val GRAPH: ${Graph} = build()

                /** The graph, e.g. to evaluate several decisions at once. */
                fun graph(): ${Graph} = GRAPH

                /** Findings of the graph's validation (cycles, missing requirements, type mismatches). */
                fun validationReport(): ${Report} = GRAPH.validationReport()

                /** A list the graph gives, each element converted; null for null. */
                internal fun <T> list(value: kotlin.Any?, element: (kotlin.Any?) -> T): ${List}<T>? = (value as? ${List}<*>)?.map(element)

                /** A list for the graph, each element converted; null for null. */
                internal fun <T> values(list: ${List}<T>?, element: (T) -> kotlin.Any?): ${List}<kotlin.Any?>? = list?.map(element)

                /** A years and months duration the graph gives, as a `Period`; null for null. */
                internal fun period(value: kotlin.Any?): java.time.Period? =
                    if (value is io.github.brunopacheco1.praecepta.engine.feel.YearsAndMonths) value.toPeriod() else value as java.time.Period?

            ${entries}${build}${records}}
            """;

    /** What makes a map of a context of no declared entries, in a model that has one. */
    private static final String ENTRIES = """
                /** A context the graph gives, as a map of its entries by name; null for null. */
                internal fun entries(value: kotlin.Any?): ${Map}<kotlin.String, kotlin.Any?>? =
                    (value as? ${Map}<*, *>)?.entries?.associate { it.key as kotlin.String to it.value }

            """;

    /** The Java functions that models may call, with a list of them ({@link ExternalFunctionSources}). */
    private static final String FUNCTIONS = ExternalFunctionSources.CLASS_NAME + ".functions()";

    /** How the model object builds its graph: from its DMN resource alone. */
    private static final String BUILD = """
                private fun build(): ${Graph} {
                    val dmn = ${Model}::class.java.getResourceAsStream(RESOURCE)
                        ?: throw kotlin.IllegalStateException("Missing resource $RESOURCE next to " + ${Model}::class.java.name)
                    try {
                        return dmn.use { ${Graph}.read(it${functions}) }
                    } catch (e: java.io.IOException) {
                        throw java.io.UncheckedIOException(e)
                    }
                }
            """;

    /** How the model object builds its graph from its DMN resource and those of the models it imports (DMN 1.5, 6.3.3). */
    private static final String BUILD_WITH_IMPORTS = """
                private fun build(): ${Graph} {
                    // the DMN resources of the models the model imports, relative to this class, by namespace
                    val imports = mapOf(${imports})
                    try {
                        return open(RESOURCE).use { dmn ->
                            val model = io.github.brunopacheco1.praecepta.engine.dmn.DmnReader.readModel(dmn${resolver} { namespace, _ ->
                                imports[namespace]?.let { open(it) }
                            }${functions}
                            ${Graph}.builder()${allowed}.model(model).build()
                        }
                    } catch (e: java.io.IOException) {
                        throw java.io.UncheckedIOException(e)
                    }
                }

                private fun open(resource: kotlin.String): java.io.InputStream =
                    ${Model}::class.java.getResourceAsStream(resource)
                        ?: throw kotlin.IllegalStateException("Missing resource $resource next to " + ${Model}::class.java.name)
            """;

    private static final String INPUT_CLASS = """
            /**
             * Input data of the [${Decision}] decision: those it needs, directly or through the decisions it requires.
             */
            ${declaration}
            """;

    private static final String DECISION_OBJECT = """
            /**
             * The ${decision} decision of the ${model} decision model: ${logic}.
             *
             * Evaluated through the model's graph ([${Model}]), from the input data of [${Input}], each
             * decision it requires once. All functions are thread-safe.
             */
            object ${Decision} {

                /** The decision's name in the model. */
                const val DECISION: kotlin.String = ${name}

                /**
                 * Evaluates the decision: its value, a ${type}; null for FEEL's null${noMatch}.
                 *
                 * @throws ${Exceptions}HitPolicyViolationException if a decision table's hit policy is violated
                 * @throws ${Exceptions}InvalidInputException if a value is outside its column's value list
                 */
                fun evaluate(input: ${Input}): ${Value} {
                    val inputData = java.util.HashMap<kotlin.String, kotlin.Any?>()${puts}
                    return ${result}
                }

                /** Findings of the static analysis of the decision's table (overlaps, unreachable rules, gaps); empty for other logic. */
                fun validationReport(): ${Report} = ${Model}.graph().validationReport(DECISION)

                /**
                 * The decision with its types, as the Spring Boot, Micronaut and Quarkus integrations inject it by its
                 * name (`${Model}Decisions`).
                 */
                fun decision(): ${Typed}<${Input}, ${Value}> = TYPED

                private val TYPED: ${Typed}<${Input}, ${Value}> =
                    object : ${Typed}<${Input}, ${Value}>(DECISION, ${Input}::class.java) {
                        override fun outputType(): java.lang.reflect.Type = ${valueType}

                        override fun evaluate(input: ${Input}): ${Value} = ${Decision}.evaluate(input)

                        override fun validationReport(): ${Report} = ${Decision}.validationReport()
                    }
            }
            """;

    /** A data class of a context's components, nested at {@code ${indent}}. */
    private static final String CONTEXT_CLASS = """

            ${indent}/** ${description} */
            ${indent}data class ${Record}(
            ${properties}
            ${indent}) {

            ${indent}    internal fun toMap(): ${Map}<kotlin.String, kotlin.Any?> {
            ${indent}        val context = java.util.LinkedHashMap<kotlin.String, kotlin.Any?>()${puts}
            ${indent}        return context
            ${indent}    }
            ${records}
            ${indent}    companion object {
            ${indent}        internal fun of(value: kotlin.Any?): ${Record}? {
            ${indent}            if (value !is ${Map}<*, *>) {
            ${indent}                return null
            ${indent}            }
            ${indent}            return ${Record}(${arguments})
            ${indent}        }
            ${indent}    }
            ${indent}}
            """;

    /** The class of a context without components, which a data class cannot be. */
    private static final String EMPTY_CONTEXT_CLASS = """

            ${indent}/** ${description} */
            ${indent}class ${Record} {

            ${indent}    internal fun toMap(): ${Map}<kotlin.String, kotlin.Any?> = java.util.LinkedHashMap()

            ${indent}    companion object {
            ${indent}        internal fun of(value: kotlin.Any?): ${Record}? = if (value is ${Map}<*, *>) ${Record}() else null
            ${indent}    }
            ${indent}}
            """;

    private final String packageName;
    private final String generator;
    private final List<String> fileHeader;
    private final GraphModel model;
    private final String modelClass;
    /** Whether models may call listed Java functions, which the model object then gives its graph. */
    private final boolean callsFunctions;

    /** @param options the package, the tool named in the files and the file header; Kotlin has no options of its own yet */
    KotlinGraphSourceGenerator(CompilerOptions options, GraphModel model) {
        this.packageName = options.packageName();
        this.generator = options.generator();
        this.fileHeader = Generator.headerLines(options.fileHeader(), options.setting("fileHeader"));
        this.callsFunctions = options.externalFunctions() != null;
        this.model = model;
        this.modelClass = model.modelClass();
    }

    /** The generated sources by class name: the model object, then for each decision its input, output and object. */
    Map<String, String> generate() {
        var sources = new LinkedHashMap<String, String>();
        sources.put(modelClass, header() + modelObject());
        for (var decision : model.decisions()) {
            sources.put(decision.inputType(), header() + inputClass(decision));
            var records = records(decision.value());
            if (!records.isEmpty()) {
                sources.put(decision.className() + "Output", header() + records.strip() + "\n");
            }
            sources.put(decision.className(), header() + decisionObject(decision));
        }
        var provider = model.providerClass();
        sources.put(provider, header() + KotlinSyntax.provider(model.sourceFile(), provider, model.decisionClasses()));
        return sources;
    }

    // ---- the model object -------------------------------------------------------------------------

    private String modelObject() {
        var records = new StringBuilder();
        model.inputData().forEach(input -> records.append(records(input.type())));
        return fill(MODEL_OBJECT, Map.of(
                "model", KotlinSyntax.code(model.modelName()),
                "decisions", GraphModel.names(model.decisionNames(), KotlinSyntax::code),
                "generator", KotlinSyntax.kdoc(generator),
                "source", KotlinSyntax.code(model.sourceFile()),
                "resource", KotlinSyntax.stringLiteral(modelClass + ".dmn"),
                "entries", model.givesEntries() ? fill(ENTRIES, Map.of()) : "",
                "build", build(),
                "records", records.toString()));
    }

    /** How the model object builds its graph, reading the resources of the models its model imports, if any. */
    private String build() {
        if (model.imports().isEmpty()) {
            return fill(BUILD, Map.of("functions", callsFunctions ? ", " + FUNCTIONS : ""));
        }
        var entries = new StringJoiner(", ");
        model.imports().forEach((namespace, resource) -> entries.add(KotlinSyntax.stringLiteral(namespace) + " to "
                + KotlinSyntax.stringLiteral(resource)));
        // the resolver is the last argument without the functions, and then follows the parentheses
        return fill(BUILD_WITH_IMPORTS, Map.of("imports", entries.toString(), "resolver", callsFunctions ? "," : ")",
                "functions", callsFunctions ? ", " + FUNCTIONS + ")" : "",
                "allowed", callsFunctions ? ".externalFunctions(" + FUNCTIONS + ")" : ""));
    }

    // ---- a decision's classes ---------------------------------------------------------------------

    private String inputClass(GraphModel.Decision decision) {
        var properties = new StringJoiner("\n");
        // any input data may be missing
        decision.inputs().forEach(input -> properties.add("    val " + input.member() + ": "
                + KotlinSyntax.nullable(input.type().javaType()) + ","));
        var declaration = properties.length() == 0 ? "class " + decision.inputType()
                : "data class " + decision.inputType() + "(\n" + properties + "\n)";
        return fill(INPUT_CLASS, Map.of("Decision", decision.className(), "declaration", declaration));
    }

    private String decisionObject(GraphModel.Decision decision) {
        var puts = new StringBuilder();
        for (var input : decision.inputs()) {
            puts.append("\n        inputData[").append(KotlinSyntax.stringLiteral(input.name())).append("] = ")
                .append(toValue(input.type(), "input." + input.member(), 0));
        }
        var logic = decision.logic();
        var code = logic.code();
        var value = decision.value();
        var slots = new HashMap<String, String>();
        slots.put("decision", KotlinSyntax.code(decision.name()));
        slots.put("model", KotlinSyntax.code(model.modelName()));
        slots.put("logic", code == null ? logic.format() : logic.format().formatted(KotlinSyntax.code(code)));
        slots.put("Decision", decision.className());
        slots.put(INPUT, decision.inputType());
        slots.put("name", KotlinSyntax.stringLiteral(decision.name()));
        slots.put("type", KotlinSyntax.code(decision.feelType()));
        slots.put("noMatch", decision.table() ? ", as when no rule matches and the table has no default output" : "");
        // a decision's value may be FEEL's null
        slots.put("Value", KotlinSyntax.nullable(value.javaType()));
        slots.put("puts", puts.toString());
        slots.put("result", fromValue(value, modelClass + ".graph().evaluate(DECISION, inputData)", 0));
        slots.put("valueType", KotlinSyntax.typeExpression(value.javaType()));
        return fill(DECISION_OBJECT, slots);
    }

    // ---- types --------------------------------------------------------------------------------------

    /** The code that turns {@code value}, an {@code Any?} of the graph, into the type, nullable. */
    private String fromValue(GraphModel.Type type, String value, int depth) {
        return switch (type) {
            case GraphModel.Simple(var javaType, var conversion) -> switch (conversion) {
                case AS_IS -> value;
                case CAST -> value + " as " + KotlinSyntax.nullable(javaType);
                case PERIOD -> "%s.period(%s)".formatted(modelClass, value);
                case ENTRIES -> "%s.entries(%s)".formatted(modelClass, value);
            };
            case GraphModel.ListOf(var element) -> "%s.list(%s) { e%d -> %s }".formatted(modelClass, value, depth,
                    fromValue(element, "e" + depth, depth + 1));
            case GraphModel.Context context -> context.name().qualified() + ".of(" + value + ")";
        };
    }

    /** The code that turns {@code value}, of the type, into a value the graph takes. */
    private String toValue(GraphModel.Type type, String value, int depth) {
        return switch (type) {
            // a binding the case does not read: Java 21 needs its name; the LTS baseline after it, Java 25, has _ (#227)
            case GraphModel.Simple simple -> value;
            case GraphModel.ListOf(var element) -> element instanceof GraphModel.Simple ? value
                    : "%s.values(%s) { e%d -> %s }".formatted(modelClass, value, depth, toValue(element, "e" + depth, depth + 1));
            case GraphModel.Context context -> value + "?.toMap()";
        };
    }

    /** The source of the classes of the contexts a type holds. */
    private String records(GraphModel.Type type) {
        var records = new StringBuilder();
        type.contexts().forEach(context -> records.append(contextClass(context)));
        return records.toString();
    }

    /** A data class of a context's components, nested classes for the contexts among them. */
    private String contextClass(GraphModel.Context context) {
        var indent = "    ".repeat(context.name().level());
        var description = "The context " + KotlinSyntax.code(context.name().simple()) + ": its components, as the graph gives and takes them.";
        if (context.components().isEmpty()) {
            return fill(EMPTY_CONTEXT_CLASS, Map.of("indent", indent, "description", description, "Record", context.name().simple()));
        }
        var properties = new StringJoiner("\n");
        var arguments = new StringJoiner(", ");
        var puts = new StringBuilder();
        var records = new StringBuilder();
        for (var component : context.components()) {
            var member = component.member();
            var key = KotlinSyntax.stringLiteral(component.key());
            properties.add(indent + "    val " + member + ": " + KotlinSyntax.nullable(component.type().javaType()) + ",");
            arguments.add(fromValue(component.type(), "value[" + key + "]", 0));
            puts.append('\n').append(indent).append("        context[").append(key).append("] = ").append(toValue(component.type(), member, 0));
            records.append(records(component.type()));
        }
        return fill(CONTEXT_CLASS, Map.of(
                "indent", indent,
                "description", description,
                "Record", context.name().simple(),
                "properties", properties.toString(),
                "arguments", arguments.toString(),
                "puts", puts.toString(),
                "records", records.toString()));
    }

    // ---- helpers --------------------------------------------------------------------------------

    private String header() {
        return KotlinSyntax.header(fileHeader, generator, model.sourceFile(), packageName);
    }

    /** The template with every slot replaced by its value, in one pass, so a value is never searched for slots. */
    private String fill(String template, Map<String, String> slots) {
        return SLOT.matcher(template).replaceAll(slot -> Matcher.quoteReplacement(switch (slot.group(1)) {
            case MODEL_SLOT -> modelClass;
            case "Graph" -> KotlinSyntax.ENGINE + "DecisionGraph";
            case "Report" -> KotlinSyntax.ENGINE + "ValidationReport";
            case "Typed" -> TypedSources.TYPED_DECISION;
            case "Exceptions" -> KotlinSyntax.ENGINE + "exceptions.";
            case "List" -> KotlinSyntax.LIST;
            case "Map" -> KotlinSyntax.MAP;
            default -> Objects.requireNonNull(slots.get(slot.group(1)), slot.group());
        }));
    }
}
