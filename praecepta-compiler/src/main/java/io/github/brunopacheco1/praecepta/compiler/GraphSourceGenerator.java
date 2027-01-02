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

import io.github.brunopacheco1.praecepta.engine.DecisionGraph;

/**
 * Generates the Java classes of a decision model compiled as a decision requirements graph ({@link GraphModel}), for a model
 * {@code Credit} whose decisions are {@code Risk Category} and {@code Monthly Limit}:
 * <ul>
 * <li>{@code CreditModel}: loads {@code CreditModel.dmn} from the classpath once into a {@link DecisionGraph}, and holds
 * a record for each structured input data ({@code CreditModel.Loan});</li>
 * <li>per decision, {@code MonthlyLimitInput}: a record of the input data the decision needs, directly or through the
 * decisions it requires ({@link DecisionGraph#requiredInputData}), each of the Java type of its FEEL type;</li>
 * <li>per decision whose value is a context, or a list of contexts, {@code PricingOutput}: a record of its components;</li>
 * <li>per decision, {@code MonthlyLimit}: {@code evaluate(MonthlyLimitInput)} evaluates it through the graph and gives
 * its value as its Java type.</li>
 * </ul>
 * FEEL types become the Java types {@link GraphModel} gives, a context a record. Every type outside the package is fully
 * qualified, as {@link SourceGenerator} does.
 */
final class GraphSourceGenerator {

    /** The template slot of the model class's name. */
    private static final String MODEL_SLOT = "Model";
    /** A {@code ${name}} slot in a template. */
    private static final Pattern SLOT = Pattern.compile("\\$\\{(\\w+)}");

    private static final String GRAPH_TYPE = "io.github.brunopacheco1.praecepta.engine.DecisionGraph";
    private static final String REPORT_TYPE = "io.github.brunopacheco1.praecepta.engine.ValidationReport";
    private static final String EXCEPTIONS = "io.github.brunopacheco1.praecepta.engine.exceptions.";
    /** The suffix of the name of a decision's input record, and the template slot of that name. */
    private static final String INPUT = "Input";
    /** The simple name of the Java type of a value no closer type holds, in {@code java.lang}: one of any type, the null type or FEEL time. */
    private static final String OBJECT = "Object";

    // ---- templates ------------------------------------------------------------------------------

    private static final String MODEL_CLASS = """
            /**
             * The {@code ${model}} decision model: a decision requirements graph of the decisions ${decisions}.
             *
             * <p>Read once from {@code ${Model}.dmn} on the classpath, written by ${generator} from
             * {@code ${source}} and validated at build time. Each decision has a class of its own, whose
             * {@code evaluate} evaluates it through {@link #graph()}, each decision it requires once.
             * Instances are not needed: all methods are static and thread-safe.
             */
            public final class ${Model} {

                /** The DMN resource, relative to this class. */
                public static final java.lang.String RESOURCE = ${resource};

                private static final ${Graph} GRAPH = build();

                private ${Model}() {
                }

                /** The graph, e.g. to evaluate several decisions at once from Java values. */
                public static ${Graph} graph() {
                    return GRAPH;
                }

                /** Findings of the graph's validation (cycles, missing requirements, type mismatches). */
                public static ${Report} validationReport() {
                    return GRAPH.validationReport();
                }

                /** A list the graph gives, each element converted; null for null. */
                static <T${Element}> java.util.${N}List<T> list(${Object} value, java.util.function.Function<${Object}, T> element) {
                    if (!(value instanceof java.util.List<?> values)) {
                        return null;
                    }
                    var list = new java.util.ArrayList<T>(values.size());
                    values.forEach(item -> list.add(element.apply(item)));
                    return java.util.Collections.unmodifiableList(list);
                }

                /** A list for the graph, each element converted; null for null. */
                static <T${Element}> java.util.${N}List<${Object}> values(java.util.${N}List<T> list, ${Function}<T, ${Object}> element) {
                    if (list == null) {
                        return null;
                    }
                    var values = new java.util.ArrayList<${Object}>(list.size());
                    list.forEach(item -> values.add(element.apply(item)));
                    return values;
                }

                /** A years and months duration the graph gives, as a {@code Period}; null for null. */
                static java.time.${N}Period period(${Object} value) {
                    return value instanceof io.github.brunopacheco1.praecepta.engine.feel.YearsAndMonths duration
                            ? duration.toPeriod() : (java.time.Period) value;
                }

            ${entries}${build}${records}}
            """;

    /** What makes a map of a context of no declared entries, in a model that has one. */
    private static final String ENTRIES = """
                /** A context the graph gives, as a map of its entries by name; null for null. */
                static java.util.${N}Map<java.lang.String, ${Object}> entries(${Object} value) {
                    if (!(value instanceof java.util.Map<?, ?> context)) {
                        return null;
                    }
                    var entries = new java.util.LinkedHashMap<java.lang.String, ${Object}>();
                    context.forEach((name, entry) -> entries.put((java.lang.String) name, entry));
                    return java.util.Collections.unmodifiableMap(entries);
                }

            """;

    /** The Java functions that models may call, with a list of them ({@link ExternalFunctionSources}). */
    private static final String FUNCTIONS = ExternalFunctionSources.CLASS_NAME + ".functions()";

    /** How the model class builds its graph: from its DMN resource alone. */
    private static final String BUILD = """
                private static ${Graph} build() {
                    try (var dmn = ${Model}.class.getResourceAsStream(RESOURCE)) {
                        if (dmn == null) {
                            throw new java.lang.IllegalStateException("Missing resource " + RESOURCE + " next to " + ${Model}.class.getName());
                        }
                        return ${Graph}.read(dmn${functions});
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }
            """;

    /** How the model class builds its graph from its DMN resource and those of the models it imports (DMN 1.5, 6.3.3). */
    private static final String BUILD_WITH_IMPORTS = """
                private static ${Graph} build() {
                    // the DMN resources of the models the model imports, relative to this class, by namespace
                    var imports = java.util.Map.of(${imports});
                    try (var dmn = open(RESOURCE)) {
                        var model = io.github.brunopacheco1.praecepta.engine.dmn.DmnReader.readModel(dmn,
                                (namespace, location) -> imports.containsKey(namespace) ? open(imports.get(namespace)) : null${functions});
                        return ${Graph}.builder()${allowed}.model(model).build();
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }

                private static java.io.InputStream open(java.lang.String resource) {
                    var dmn = ${Model}.class.getResourceAsStream(resource);
                    if (dmn == null) {
                        throw new java.lang.IllegalStateException("Missing resource " + resource + " next to " + ${Model}.class.getName());
                    }
                    return dmn;
                }
            """;

    private static final String INPUT_RECORD = """
            /**
             * Input data of the {@link ${Decision}} decision: those it needs, directly or through the decisions it requires.
             */
            public record ${Input}(${components}) {
            }
            """;

    private static final String DECISION_CLASS = """
            /**
             * The {@code ${decision}} decision of the {@code ${model}} decision model: ${logic}.
             *
             * <p>Evaluated through the model's graph ({@link ${Model}}), from the input data of {@link ${Input}}, each
             * decision it requires once. Instances are not needed: all methods are static and thread-safe.
             */
            public final class ${Decision} {

                /** The decision's name in the model. */
                public static final java.lang.String DECISION = ${name};

                private ${Decision}() {
                }

                /**
                 * @return the decision's value, ${type}; null for FEEL's null${noMatch}
                 * @throws ${Exceptions}HitPolicyViolationException if a decision table's hit policy is violated
                 * @throws ${Exceptions}InvalidInputException if a value is outside its column's value list
                 */
                public static ${Value} evaluate(${Input} input) {
                    var inputData = new java.util.HashMap<java.lang.String, ${Object}>();${puts}
                    return ${result};
                }

                /** Findings of the static analysis of the decision's table (overlaps, unreachable rules, gaps); empty for other logic. */
                public static ${Report} validationReport() {
                    return ${Model}.graph().validationReport(DECISION);
                }

                /**
                 * The decision with its Java types, as the Spring Boot, Micronaut and Quarkus integrations inject it by its
                 * name ({@code ${Model}Decisions}).
                 */
                public static ${Typed}<${Input}, ${Value}> decision() {
                    return TYPED;
                }

                private static final ${Typed}<${Input}, ${Value}> TYPED =
                        new ${Typed}<>(DECISION, ${Input}.class) {
                            @java.lang.Override
                            public java.lang.reflect.Type outputType() {
                                return ${valueType};
                            }

                            @java.lang.Override
                            public ${Value} evaluate(${Input} input) {
                                return ${Decision}.evaluate(input);
                            }

                            @java.lang.Override
                            public ${Report} validationReport() {
                                return ${Decision}.validationReport();
                            }
                        };
            }
            """;

    /** A record of a context's components, nested at {@code ${indent}}. */
    private static final String CONTEXT_RECORD = """

            ${indent}/** ${description} */
            ${indent}public record ${Record}(${components}) {

            ${indent}    static ${N}${Record} of(${Object} value) {
            ${indent}        if (!(value instanceof java.util.Map<?, ?> context)) {
            ${indent}            return null;
            ${indent}        }
            ${indent}        return new ${Record}(${arguments});
            ${indent}    }

            ${indent}    java.util.Map<java.lang.String, ${Object}> toMap() {
            ${indent}        var context = new java.util.LinkedHashMap<java.lang.String, ${Object}>();${puts}
            ${indent}        return context;
            ${indent}    }
            ${records}${indent}}
            """;

    // ---- generator ------------------------------------------------------------------------------

    private final String packageName;
    private final String generator;
    private final List<String> fileHeader;
    private final GraphModel model;
    private final String modelClass;
    /** Whether the generated files carry JSpecify's nullness annotations ({@link JavaOptions#nullMarked}). */
    private final boolean nullMarked;
    /** Whether models may call listed Java functions, which the model class then gives its graph. */
    private final boolean callsFunctions;

    /** @param options the package, the tool named in the files, the file header and the {@link JavaOptions} */
    GraphSourceGenerator(CompilerOptions options, GraphModel model) {
        this.packageName = options.packageName();
        this.generator = options.generator();
        this.fileHeader = Generator.headerLines(options.fileHeader(), options.setting("fileHeader"));
        this.nullMarked = options.javaOptions().nullMarked();
        this.callsFunctions = options.externalFunctions() != null;
        this.model = model;
        this.modelClass = model.modelClass();
    }

    /** How the model class builds its graph, reading the resources of the models its model imports, if any. */
    private String build() {
        var argument = callsFunctions ? ", " + FUNCTIONS : "";
        if (model.imports().isEmpty()) {
            return fill(BUILD, Map.of(MODEL_SLOT, modelClass, "functions", argument));
        }
        var entries = new StringJoiner(", ");
        model.imports().forEach((namespace, resource) -> entries.add(SourceGenerator.stringLiteral(namespace) + ", "
                + SourceGenerator.stringLiteral(resource)));
        return fill(BUILD_WITH_IMPORTS, Map.of(MODEL_SLOT, modelClass, "imports", entries.toString(), "functions", argument,
                "allowed", callsFunctions ? ".externalFunctions(" + FUNCTIONS + ")" : ""));
    }

    /** The generated sources by class name: the model class, then for each decision its input, output and class. */
    Map<String, String> generate() {
        var sources = new LinkedHashMap<String, String>();
        sources.put(modelClass, header() + TypedSources.nullMarked(modelClass(), nullMarked));
        for (var decision : model.decisions()) {
            sources.put(decision.inputType(), header() + TypedSources.nullMarked(inputRecord(decision), nullMarked));
            var records = records(decision.value());
            if (!records.isEmpty()) {
                sources.put(decision.className() + "Output", header() + TypedSources.nullMarked(records.strip() + "\n", nullMarked));
            }
            sources.put(decision.className(), header() + TypedSources.nullMarked(decisionClass(decision), nullMarked));
        }
        var provider = model.providerClass();
        sources.put(provider, header() + TypedSources.provider(model.sourceFile(), provider, model.decisionClasses(), nullMarked));
        return sources;
    }

    // ---- the model class --------------------------------------------------------------------------

    private String modelClass() {
        var records = new StringBuilder();
        model.inputData().forEach(input -> records.append(records(input.type())));
        return fill(MODEL_CLASS, Map.of(
                "model", SourceGenerator.javadoc(model.modelName()),
                "decisions", GraphModel.names(model.decisionNames(), GraphSourceGenerator::code),
                MODEL_SLOT, modelClass,
                "generator", SourceGenerator.javadoc(generator),
                "source", SourceGenerator.javadoc(model.sourceFile()),
                "resource", SourceGenerator.stringLiteral(modelClass + ".dmn"),
                "entries", model.givesEntries() ? fill(ENTRIES, Map.of()) : "",
                "build", build(),
                "records", records.toString()));
    }

    /** Text as Javadoc marks code: {@code {@code text}}. */
    private static String code(String text) {
        return "{@code " + SourceGenerator.javadoc(text) + "}";
    }

    // ---- a decision's classes ---------------------------------------------------------------------

    private String inputRecord(GraphModel.Decision decision) {
        var components = new StringJoiner(", ");
        for (var input : decision.inputs()) {
            // any input data may be missing
            components.add(TypedSources.nullableType(input.type().javaType(), nullMarked) + " " + input.member());
        }
        return fill(INPUT_RECORD, Map.of("Decision", decision.className(), INPUT, decision.inputType(), "components", components.toString()));
    }

    private String decisionClass(GraphModel.Decision decision) {
        var puts = new StringBuilder();
        for (var input : decision.inputs()) {
            puts.append("\n        inputData.put(").append(SourceGenerator.stringLiteral(input.name())).append(", ")
                .append(toValue(input.type(), "input." + input.member() + "()", 0)).append(");");
        }
        var logic = decision.logic();
        var code = logic.code();
        var value = decision.value();
        var slots = new HashMap<String, String>();
        slots.put("decision", SourceGenerator.javadoc(decision.name()));
        slots.put("model", SourceGenerator.javadoc(model.modelName()));
        slots.put("logic", code == null ? logic.format() : logic.format().formatted(code(code)));
        slots.put(MODEL_SLOT, modelClass);
        slots.put("Decision", decision.className());
        slots.put(INPUT, decision.inputType());
        slots.put("name", SourceGenerator.stringLiteral(decision.name()));
        slots.put("type", "a " + code(decision.feelType()));
        slots.put("noMatch", decision.table() ? ", as when no rule matches and the table has no default output" : "");
        slots.put("Exceptions", EXCEPTIONS);
        // a decision's value may be FEEL's null
        slots.put("Value", TypedSources.nullableType(value.javaType(), nullMarked));
        slots.put("puts", puts.toString());
        slots.put("result", fromValue(value, modelClass + ".graph().evaluate(DECISION, inputData)", 0));
        slots.put("Report", REPORT_TYPE);
        slots.put("Typed", TypedSources.TYPED_DECISION);
        slots.put("valueType", TypedSources.typeExpression(value.javaType()));
        return fill(DECISION_CLASS, slots);
    }

    // ---- types --------------------------------------------------------------------------------------

    /** The code that turns {@code value}, an {@code Object} of the graph, into the Java type. */
    private String fromValue(GraphModel.Type type, String value, int depth) {
        return switch (type) {
            case GraphModel.Simple(var javaType, var conversion) -> switch (conversion) {
                case AS_IS -> value;
                case CAST -> "(" + javaType + ") " + value;
                case PERIOD -> "%s.period(%s)".formatted(modelClass, value);
                case ENTRIES -> "%s.entries(%s)".formatted(modelClass, value);
            };
            case GraphModel.ListOf(var element) -> "%s.list(%s, e%d -> %s)".formatted(modelClass, value, depth, fromValue(element, "e" + depth,
                    depth + 1));
            case GraphModel.Context context -> context.name().qualified() + ".of(" + value + ")";
        };
    }

    /** The code that turns {@code value}, of the Java type, into a value the graph takes. */
    private String toValue(GraphModel.Type type, String value, int depth) {
        return switch (type) {
            // a binding the case does not read: Java 21 needs its name; the LTS baseline after it, Java 25, has _ (#227)
            case GraphModel.Simple simple -> value;
            case GraphModel.ListOf(var element) -> element instanceof GraphModel.Simple ? value
                    : "%s.values(%s, e%d -> %s)".formatted(modelClass, value, depth, toValue(element, "e" + depth, depth + 1));
            case GraphModel.Context context -> value + " == null ? null : " + value + ".toMap()";
        };
    }

    /** The source of the records of the contexts a type holds. */
    private String records(GraphModel.Type type) {
        var records = new StringBuilder();
        type.contexts().forEach(context -> records.append(recordSource(context)));
        return records.toString();
    }

    /** A record of a context's components, nested records for the contexts among them. */
    private String recordSource(GraphModel.Context context) {
        var indent = "    ".repeat(context.name().level());
        var recordComponents = new StringJoiner(", ");
        var arguments = new StringJoiner(", ");
        var puts = new StringBuilder();
        var records = new StringBuilder();
        for (var component : context.components()) {
            var member = component.member();
            recordComponents.add(TypedSources.nullableType(component.type().javaType(), nullMarked) + " " + member);
            arguments.add(fromValue(component.type(), "context.get(" + SourceGenerator.stringLiteral(component.key()) + ")", 0));
            puts.append('\n').append(indent).append("        context.put(").append(SourceGenerator.stringLiteral(component.key()))
                .append(", ").append(toValue(component.type(), member, 0)).append(");");
            records.append(records(component.type()));
        }
        return fill(CONTEXT_RECORD, Map.of(
                "indent", indent,
                "description", "The context " + code(context.name().simple()) + ": its components, as the graph gives and takes them.",
                "Record", context.name().simple(),
                "components", recordComponents.toString(),
                "arguments", arguments.toString(),
                "puts", puts.toString(),
                "records", records.toString()));
    }

    // ---- helpers --------------------------------------------------------------------------------

    private String header() {
        var java = new StringBuilder();
        for (var line : fileHeader) {
            java.append(line.isEmpty() ? "//" : "// " + line).append('\n');
        }
        java.append("// Generated by ").append(generator).append(" from ").append(SourceGenerator.javadoc(model.sourceFile()))
            .append(". Do not edit.\n");
        if (!packageName.isEmpty()) {
            java.append("package ").append(packageName).append(";\n");
        }
        return java.append('\n').toString();
    }

    /** {@code java.lang.Object}, {@code @Nullable} if the files carry nullness annotations. */
    private String object() {
        return "java.lang." + (nullMarked ? TypedSources.NULLABLE : "") + OBJECT;
    }

    /** The template with every slot replaced by its value, in one pass, so a value is never searched for slots. */
    private String fill(String template, Map<String, String> slots) {
        return SLOT.matcher(template).replaceAll(slot -> Matcher.quoteReplacement(switch (slot.group(1)) {
            case "Graph" -> GRAPH_TYPE;
            case "Report" -> REPORT_TYPE;
            case "N" -> nullMarked ? TypedSources.NULLABLE : "";
            // the bound of a list's element type, whose elements may be null
            case "Function" -> "java.util.function.Function";
            case "Element" -> nullMarked ? " extends " + object() : "";
            // a value of the graph, which may be null
            case OBJECT -> object();
            default -> Objects.requireNonNull(slots.get(slot.group(1)), slot.group());
        }));
    }
}
