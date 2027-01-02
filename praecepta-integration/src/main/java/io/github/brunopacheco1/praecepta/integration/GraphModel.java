/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.integration;

import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.ValidationReport;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidInputException;
import io.github.brunopacheco1.praecepta.engine.feel.CellParser;
import io.github.brunopacheco1.praecepta.engine.feel.CellSyntaxException;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;
import io.github.brunopacheco1.praecepta.engine.feel.FeelLiterals;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;
import io.github.brunopacheco1.praecepta.engine.feel.UnaryTests;

/**
 * A DMN file whose decisions require one another, loaded by a framework integration: its decision requirements graph
 * ({@link DecisionGraph}, DMN 1.5, chapter 6), evaluated from maps of text, as the map-based engines of decision tables
 * are. {@link Decisions#load} loads a file as one when one of its decisions requires another decision, or is a literal
 * expression; every decision of the file is then evaluated through it ({@link Decision#evaluate}). Of any other file, a
 * table that needs its model to read its inputs ({@link DecisionModel.Decision#needsModel()}) is one of its own. Immutable
 * and thread-safe.
 *
 * <p><b>Input data</b> are given by name, as text, read with the type the model declares for them (or, for one it
 * declares none for, the type of the decision table columns that read it): {@code "42"}, {@code "2025-01-31"}, a list
 * as a list column takes it ({@code ["PT", "BR"]}), and a structured input data by its components, each under its path
 * ({@code Loan.principal}, {@code Loan.term.years}), as a decision table's column of that name reads it. An input data
 * of no known type is given as text under its name, a string, or by the paths a decision reads into it
 * ({@code Applicant.age}), each component then read as the column that reads it is typed; one of a context whose entries
 * the model does not declare ({@code typeRef="context"}), by those paths alone. Where a table needs its model, an input data
 * of no known type that only its FEEL reads has the type it has in that table alone ({@code amount} in {@code amount * 2} a
 * number), or is a string where that does not work, which the {@linkplain #report() report} says if a string does not either.
 * A missing value is missing, and so is blank text, except for a {@code string} input data, for which it is the empty string,
 * as FEEL has it (docs/DMN-CONFORMANCE.md, case 16). A list of structured values cannot be written as text.
 *
 * <p><b>A decision's value</b> is given as the maps a decision table's map-based engine gives: one map per value of a
 * list, the components of a context as text by name, any other value under the name of the table's one output, or of
 * the decision for a literal expression; none when the value is null. So a decision with a single result gives one map,
 * as its table's own engine does, which gives one also for an output that is null, and a list or a context as the table
 * has it written; a table whose value is bound to another type its decision declares (DMN 1.5,
 * 10.3.2.9.4) gives the bound value's maps, a single result as a list of one, one map either way.
 */
public final class GraphModel {

    /** The deepest components of a structured input data read from text: {@code DmnReader.MAX_TYPE_DEPTH}, with room. */
    private static final int MAX_DEPTH = 64;

    /** The types whose values have no properties FEEL reads by a path, as a date has its year (DMN 1.5, Table 65). */
    private static final Set<ColumnType> WITHOUT_PROPERTIES = Set.of(ColumnType.STRING, ColumnType.NUMBER, ColumnType.BOOLEAN);

    private static final System.Logger LOG = System.getLogger(GraphModel.class.getName());

    private final String location;
    private final DecisionGraph graph;
    private final boolean ofTables;
    /** The names of its tables' columns, if it is {@link #ofTables}. */
    private final Set<String> columns = new HashSet<>();
    private final ValidationReport report;
    /** The key of the one map a decision's single value is given under, by decision. */
    private final Map<String, String> valueNames;

    private GraphModel(String location, DecisionGraph graph, boolean ofTables, ValidationReport report) {
        this.location = location;
        this.graph = graph;
        this.ofTables = ofTables;
        this.report = report;
        var names = new HashMap<String, String>();
        for (var decision : graph.model().decisions()) {
            names.put(decision.name(), decision.logic() instanceof DecisionLogic.Table(var table, var type)
                    ? table.outputs().getFirst().name() : decision.name());
            if (ofTables && decision.logic() instanceof DecisionLogic.Table(var table, var type)) {
                table.inputs().forEach(column -> columns.add(column.name()));
            }
        }
        this.valueNames = Map.copyOf(names);
    }

    /**
     * Builds a model's graph. Validation never fails here; {@link Decisions#load} decides what fails.
     *
     * @param location  where the model was read from ({@link TableSource#location()})
     * @param logReport whether the graph logs its validation report, and each of its tables its own
     *                  ({@code DecisionGraph.Builder.logValidationReport})
     * @throws IllegalArgumentException if one of its decision tables cannot be built into an engine
     */
    public static GraphModel of(String location, DecisionModel model, boolean logReport) {
        return of(location, model, logReport, null);
    }

    /**
     * As {@link #of(String, DecisionModel, boolean)}, for a model read with a list of the Java functions that it may call
     * ({@code DmnReader.readModel(dmn, imports, functions)}). Only those on the list can run, and none does while the graph is
     * built. The {@link #report() report} names each other one that a decision needs, an ERROR, as the decision then cannot be
     * evaluated, and each that none needs, a WARNING.
     *
     * @param functions the functions, an empty list for none; null for no list, as for a model read without one
     * @throws IllegalArgumentException if one of its decision tables cannot be built into an engine
     */
    public static GraphModel of(String location, DecisionModel model, boolean logReport, @Nullable ExternalFunctions functions) {
        Objects.requireNonNull(location, "location");
        try {
            var graph = DecisionGraph.builder().model(model).logValidationReport(logReport).externalFunctions(functions).build();
            boolean ofTables = !needed(model);
            var untyped = ofTables ? untyped(graph) : List.<Issue>of();
            if (logReport) {
                untyped.forEach(issue -> LOG.log(Level.WARNING, issue.toString()));
            }
            return new GraphModel(location, graph, ofTables, graph.validationReport()).withIssues(untyped);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Decision model '%s': %s".formatted(model.name(), e.getMessage()), e);
        }
    }

    /** This graph with more issues in its {@link #report}: what the graph itself does not know. */
    GraphModel withIssues(List<Issue> more) {
        return more.isEmpty() ? this : new GraphModel(location, graph, ofTables,
                new ValidationReport(Stream.concat(report.issues().stream(), more.stream()).toList()));
    }

    /**
     * Whether a model is evaluated as a whole through its graph: one of its decisions requires another decision, or is not
     * a decision table. The decision tables of any other model are evaluated each on its own: alone, from its columns, or
     * through a graph of that decision where it needs its model ({@link DecisionModel.Decision#needsModel()}). The whole rule is
     * in docs/INTEGRATIONS.md, <i>Alone, or through a graph</i>.
     */
    public static boolean needed(DecisionModel model) {
        return model.decisions().stream().anyMatch(decision -> decision.needsGraph() && !decision.needsModel());
    }

    /** Whether it is one of decision tables that require input data only, and whose engines would read them otherwise alone. */
    boolean ofTables() {
        return ofTables;
    }

    /** An issue of each input data without a type that a decision's FEEL cannot do with as text. */
    private static List<Issue> untyped(DecisionGraph graph) {
        var issues = new ArrayList<Issue>();
        graph.model().decisions().forEach(decision -> decision.untypedInputs().forEach((name, type) -> {
            if (type instanceof FeelType.Any || graph.inputData().get(name) instanceof FeelType.Any) {
                issues.add(new Issue(Kind.NEEDS_MODEL, List.of(), ("decision '%s' reads input data '%s', which declares no type, so a value given "
                        + "as text is a string, which its FEEL may not combine or compare with other values; declare its type")
                        .formatted(decision.name(), name), Map.of()));
            }
        }));
        return issues;
    }

    /** The model's name: the DMN {@code definitions} element's. */
    public String name() {
        return graph.model().name();
    }

    /** Where the model was read from. */
    public String location() {
        return location;
    }

    /** The graph: the model's decisions, ready to evaluate with Java values, and its validation reports. */
    public DecisionGraph graph() {
        return graph;
    }

    /**
     * The graph's validation report: decisions that require one another in a cycle, requirements the model does not
     * have, and values that do not fit where they go, all ERRORs; and, for a table that needs its model, the input data whose
     * values cannot be given as text, as they declare no type ({@code NEEDS_MODEL}, a WARNING). Where {@link Decisions#load} was
     * given a list of Java functions, the first such graph of a file also has those that the file defines and the list does
     * not have ({@code UNUSED_EXTERNAL_FUNCTION}, a WARNING). Each decision table's own analysis is its {@link Decision#report()}.
     */
    public ValidationReport report() {
        return report;
    }

    /**
     * Evaluates a decision from input data as text, through the decisions it requires.
     *
     * @param decision  the decision's name
     * @param inputData the input data's values as text, by name (a structured one's components by path)
     * @return the decision's value as maps of text (see the class description); empty for null
     * @throws java.util.NoSuchElementException if the model has no decision of that name
     * @throws io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException if the decision cannot
     *         be evaluated: the graph's report has an issue that concerns it or a decision it requires
     * @throws InvalidInputException if a value is not one of its input data's type, or outside a column's value list, or is
     *         given for an input that only the table alone has ({@code birth.year} for {@code birth})
     * @throws io.github.brunopacheco1.praecepta.engine.exceptions.HitPolicyViolationException if a table's hit policy
     *         is violated
     */
    public List<Map<String, @Nullable String>> evaluate(String decision, Map<String, @Nullable String> inputData) {
        var needed = graph.requiredInputData(decision);
        rejectWords(needed, inputData);
        var types = graph.inputData();
        var values = new HashMap<String, @Nullable Object>();
        for (var name : needed) {
            values.put(name, value(name, Objects.requireNonNull(types.get(name), "each input data has a type"), inputData, 0));
        }
        // every decision of the model has a value name; requiredInputData has rejected any other name
        return maps(graph.evaluate(decision, values), Objects.requireNonNull(valueNames.get(decision), decision));
    }

    /**
     * The model as plain maps, lists and strings, for a management endpoint: {@code name}, {@code location},
     * {@code decisions} (their names, in the model's order), {@code inputData} (each {@code name} and {@code type}, as
     * FEEL writes it) and {@code issues}, as {@link Decision#describe()} describes a table's.
     */
    public Map<String, @Nullable Object> describe() {
        var description = new LinkedHashMap<String, @Nullable Object>();
        description.put("name", name());
        description.put("location", location);
        description.put("decisions", graph.decisions());
        description.put("inputData", graph.inputData().entrySet().stream()
                .map(input -> Map.<String, Object>of("name", input.getKey(), "type", input.getValue().feelName()))
                .toList());
        description.put("issues", report().issues().stream().map(Decision::describe).toList());
        return Collections.unmodifiableMap(description);
    }

    /**
     * A decision as {@link Decision#describe()} adds it for a decision of a model: {@code model}, {@code logic}
     * (the DMN element that holds it, {@link DecisionLogic#element()}: {@code decisionTable}, {@code literalExpression},
     * {@code context}...), its {@code expression} for a literal expression, its value's
     * {@code type} as FEEL writes it, {@code requiredDecisions}, {@code inputData} (what it reads, directly or through
     * the decisions it requires; empty if it cannot be evaluated) and {@code canEvaluate}.
     */
    Map<String, Object> describe(String decision) {
        var element = graph.model().decision(decision).orElseThrow();
        var description = new LinkedHashMap<String, Object>();
        description.put("model", name());
        description.put("logic", element.logic().element());
        if (element.logic() instanceof DecisionLogic.LiteralExpression literal) {
            description.put("expression", literal.text().strip());
        }
        description.put("type", graph.type(decision).feelName());
        description.put("requiredDecisions", element.requiredDecisions());
        boolean evaluable = graph.canEvaluate(decision);
        description.put("inputData", evaluable ? graph.requiredInputData(decision) : List.of());
        description.put("canEvaluate", evaluable);
        return description;
    }

    @Override
    public String toString() {
        return "GraphModel[%s at %s: %s]".formatted(name(), location, String.join(", ", graph.decisions()));
    }

    // ---- input data from text ----------------------------------------------------------------------

    /**
     * An input data's value from the text under its name, or for a context, under the paths of its components. Simple
     * values stay text, which the graph reads with their type; blank text is missing, but for a string. A value of no
     * known type is the text under its name, or else a context of the text under the paths into it.
     *
     * @param depth how many contexts enclose it, bounded so that no input recurses without limit
     * @throws InvalidInputException if it is not one of the type, or, for a table that alone takes the property of a date as an
     *                               input ({@code birth.year}), is given by such a part only
     */
    private @Nullable Object value(String name, FeelType type, Map<String, @Nullable String> text, int depth) {
        if (depth > MAX_DEPTH) {
            throw new InvalidInputException(name, null, "nests more than %d components".formatted(MAX_DEPTH));
        }
        var part = ofTables ? partOf(name, text) : null;
        if (part != null && present(text.get(name)) == null && type instanceof FeelType.Simple(var simple) && !WITHOUT_PROPERTIES.contains(simple)) {
            throw new InvalidInputException(part, text.get(part),
                    "is a part of '%s', which is a %s; give '%s' itself".formatted(name, type.feelName(), name));
        }
        return switch (type) {
            case FeelType.Context(var components) -> contextValue(name, components, text, depth);
            case FeelType.ListOf(FeelType.Simple(var element)) -> listValue(name, element, text.get(name));
            case FeelType.ListOf(FeelType.Any any) -> listValue(name, ColumnType.STRING, text.get(name));
            case FeelType.Simple(var simple) -> simple == ColumnType.STRING ? text.get(name) : present(text.get(name));
            case FeelType.Any any -> {
                // a table alone takes the components its columns name by their paths, whatever else is given
                boolean byPath = part != null && columns.stream().anyMatch(column -> column.startsWith(name + "."));
                yield text.get(name) != null && !byPath ? present(text.get(name)) : paths(name, text);
            }
            case FeelType.AnyContext any -> {
                requirePaths(name, text, "entry");
                yield paths(name, text);
            }
            default -> {
                // a list of lists or contexts, a range, a function: no text holds one
                if (text.get(name) != null && !text.get(name).isBlank()) {
                    throw new InvalidInputException(name, text.get(name), "is a %s, which cannot be given as text".formatted(type.feelName()));
                }
                yield null;
            }
        };
    }

    /**
     * A value of no known type from the text under the paths into it ({@code Applicant.age}, {@code Applicant.address.city}):
     * a context of each path's text, a path of several components nested as contexts, as a decision reads a path into it
     * (docs/DMN-CONFORMANCE.md, case 15); null if no path is given. Built with a loop, so a long path takes no stack.
     *
     * @throws InvalidInputException if a path both holds text and continues ({@code A.b} and {@code A.b.c})
     */
    private static @Nullable Map<String, @Nullable Object> paths(String name, Map<String, @Nullable String> text) {
        var prefix = name + ".";
        Map<String, @Nullable Object> root = null;
        for (var entry : new TreeMap<>(text).entrySet()) {
            if (!entry.getKey().startsWith(prefix) || entry.getKey().length() == prefix.length()) {
                continue;
            }
            if (root == null) {
                root = new HashMap<>();
            }
            var components = entry.getKey().substring(prefix.length()).split("\\.", -1);
            var context = root;
            for (int i = 0; i < components.length - 1; i++) {
                var next = context.computeIfAbsent(components[i], component -> new HashMap<String, Object>());
                if (!(next instanceof Map<?, ?>)) {
                    throw new InvalidInputException(entry.getKey(), entry.getValue(), "continues the path '%s', which is given as text"
                            .formatted(name + "." + String.join(".", Arrays.copyOf(components, i + 1))));
                }
                context = cast(next);
            }
            if (context.putIfAbsent(components[components.length - 1], present(entry.getValue())) instanceof Map<?, ?>) {
                throw new InvalidInputException(entry.getKey(), entry.getValue(), "is given as text, but a longer path continues it");
            }
        }
        return root;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, @Nullable Object> cast(Object context) {
        return (Map<String, @Nullable Object>) context;
    }

    /** Text, or null where it is blank: a missing value, as for a decision table's map-based inputs. */
    private static @Nullable String present(@Nullable String text) {
        return text == null || text.isBlank() ? null : text;
    }

    /** A context's value: missing (null) if none of its components' paths is given, else the context of them. */
    private @Nullable Object contextValue(String name, Map<String, FeelType> components, Map<String, @Nullable String> text,
            int depth) {
        requirePaths(name, text, components.keySet().stream().findFirst().orElse("component"));
        var prefix = name + ".";
        return text.keySet().stream().anyMatch(key -> key.startsWith(prefix)) ? context(prefix, components, text, depth) : null;
    }

    /** A path into a value, such as the year of a date, that text is given for; null if there is none. */
    private static @Nullable String partOf(String name, Map<String, @Nullable String> text) {
        return text.keySet().stream().filter(key -> key.startsWith(name + ".") && present(text.get(key)) != null).findFirst().orElse(null);
    }

    /** Rejects text given for the words of an input expression ({@code vip or employee}), an input of the table alone, and not for what it reads. */
    private void rejectWords(List<String> needed, Map<String, @Nullable String> text) {
        for (var column : columns) {
            var words = column.startsWith("(") ? column.substring(1, column.length() - 1) : "";
            if (present(text.get(words)) != null) {
                var expression = FeelExpression.parse(words, needed);
                var names = expression.names();
                if (!expression.isPath() && !names.stream().allMatch(name -> text.keySet().stream()
                        .anyMatch(key -> !key.equals(words) && (key.equals(name) || key.startsWith(name + "."))))) {
                    throw new InvalidInputException(words, text.get(words),
                            "is an expression; give the input data it reads: " + String.join(", ", names));
                }
            }
        }
    }

    /** Rejects text given under a context's own name, rather than under the paths of its components. */
    private static void requirePaths(String name, Map<String, @Nullable String> text, String component) {
        if (text.get(name) != null && !text.get(name).isBlank()) {
            throw new InvalidInputException(name, text.get(name), "is a context; give its components by path, such as '%s.%s'"
                    .formatted(name, component));
        }
    }

    /** A context from the text under its components' paths, each starting with {@code prefix}. */
    private Map<String, @Nullable Object> context(String prefix, Map<String, FeelType> components, Map<String, @Nullable String> text,
            int depth) {
        var values = new HashMap<String, @Nullable Object>();
        components.forEach((component, type) -> values.put(component, value(prefix + component, type, text, depth + 1)));
        return values;
    }

    /** A list's value: missing (null) for null or blank text, else the list the text gives ({@link #list}). */
    private static @Nullable Object listValue(String name, ColumnType type, @Nullable String text) {
        return text == null || text.isBlank() ? null : list(name, type, text);
    }

    /**
     * A list as a list column takes it as text: {@code ["PT", "BR"]}, {@code PT, BR} or {@code []}, {@code null} for a
     * missing element.
     */
    private static List<Object> list(String name, ColumnType type, String text) {
        var elements = text.strip();
        boolean bracketed = elements.startsWith("[") && elements.endsWith("]");
        if (bracketed) {
            elements = elements.substring(1, elements.length() - 1);
            if (elements.isBlank()) {
                return List.of();
            }
        }
        try {
            if (CellParser.parse(elements, type) instanceof UnaryTests.Positive(var tests)
                    && tests.stream().allMatch(test -> test instanceof UnaryTests.NullTest || isLiteral(test))) {
                var values = new ArrayList<>(tests.size());
                tests.forEach(test -> values.add(test instanceof UnaryTests.Equals(var value, var explicit) ? value : null));
                return values;
            }
        } catch (CellSyntaxException e) {
            // reported below
        }
        throw new InvalidInputException(name, text, "is not a list of %s values, such as [%s]".formatted(type.feelName(),
                type == ColumnType.STRING ? "\"PT\", \"BR\"" : "1, 2"));
    }

    private static boolean isLiteral(UnaryTests.Test test) {
        return test instanceof UnaryTests.Equals(var value, var explicit) && !(value instanceof UnaryTests.Name);
    }

    // ---- values as maps of text --------------------------------------------------------------------

    /** A decision's value as maps of text: one per element of a list, none for null. */
    private static List<Map<String, @Nullable String>> maps(@Nullable Object value, String valueName) {
        return switch (value) {
            case null -> List.of();
            case List<?> list -> list.stream().map(element -> map(element, valueName)).toList();
            default -> List.of(map(value, valueName));
        };
    }

    /** One value as a map of text: a context's components by name, any other value under {@code valueName}. */
    private static Map<String, @Nullable String> map(@Nullable Object value, String valueName) {
        if (value instanceof Map<?, ?> context) {
            var map = new LinkedHashMap<String, @Nullable String>();
            context.forEach((component, componentValue) -> map.put(String.valueOf(component), text(componentValue)));
            return Collections.unmodifiableMap(map);
        }
        return Collections.singletonMap(valueName, text(value));
    }

    /** A value as text, as a decision table's outputs are: a list or a context as FEEL writes them; null for null. */
    private static @Nullable String text(@Nullable Object value) {
        return switch (value) {
            case null -> null;
            case List<?> list -> list.stream().map(FeelLiterals::literal).collect(Collectors.joining(", ", "[", "]"));
            case Map<?, ?> context -> context.entrySet().stream()
                    .map(component -> component.getKey() + ": " + FeelLiterals.literal(component.getValue()))
                    .collect(Collectors.joining(", ", "{", "}"));
            case Object other -> FeelLiterals.text(other);
        };
    }
}
