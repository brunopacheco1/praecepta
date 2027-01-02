/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.GraphAnalysis.Resolution;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;
import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum;
import io.github.brunopacheco1.praecepta.engine.feel.CellParser;
import io.github.brunopacheco1.praecepta.engine.feel.CellSyntaxException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;
import io.github.brunopacheco1.praecepta.engine.feel.UnaryTests;

/**
 * Finds the FEEL of a graph's decisions that does not work on the values it reads ({@link FeelExpression#misreadParts}):
 * <ul>
 * <li>a part that never works on values of the types the model declares ({@link Kind#NEVER_WORKS}), such as {@code amount > 5}
 * where {@code amount} is a string;</li>
 * <li>where the input data are given as text ({@link DecisionGraph.Builder#inputDataFromText}), FEEL that reads input data of no
 * declared type wrongly ({@link Kind#NEEDS_MODEL}). Their text is a string to FEEL: {@code amount > 5} is then null, and
 * {@code amount > limit} compares characters. FEEL is read wrongly if, with each of them a string, a part of it does not work for a
 * reason that it does not have with all of them of any type. One issue then names them all: which of them the reason is of is not
 * told, and the remedy, to declare their types, is right for each. Input data that a decision table's column reads are converted to
 * its type, and a decision that only gives text on is text to those that require it (docs/DMN-CONFORMANCE.md, case 17).</li>
 * </ul>
 */
final class MisreadFeel {

    private static final FeelType STRING = FeelType.of(ColumnType.STRING);
    private static final String COMPARED = "it compares two values as text, where \"40\" is before \"5\"";
    /** How many parts of an input data an issue names. */
    private static final int MAX_PARTS = 20;
    /** How many types within one another are looked into: a model has a few, and a walk of very many would overflow the stack. */
    private static final int MAX_DEPTH = 100;

    /**
     * Some FEEL of a decision.
     *
     * @param names      what it reads
     * @param reasons    why it does not work on values of these types
     * @param expression the expression it is; null for a cell, one test of which may never hold by design, as in
     *                   {@code ? = 5 or ? = "5"}
     */
    private record Feel(String text, List<String> names, Function<Function<String, @Nullable FeelType>, List<String>> reasons,
            @Nullable FeelExpression expression) {
    }

    private final GraphAnalysis graph;
    private final boolean fromText;
    /** Each slot's type, as the graph has it but where the value is text, or holds text. */
    private final FeelType[] types;
    /** The input data whose text each slot's value is, or holds, as the issues name them; empty where it is not. */
    private final List<Set<String>> origins = new ArrayList<>();
    private final List<Issue> issues = new ArrayList<>();
    // What each type was found to be, by its identity. The types of decisions share their parts, as {x: D1, y: D1} does, so a walk that
    // does not remember them takes twice the time for each such level.
    private final Map<FeelType, FeelType> asText = new IdentityHashMap<>();
    private final Map<FeelType, FeelType> unknown = new IdentityHashMap<>();
    private final Map<FeelType, Map<FeelType, Boolean>> equal = new IdentityHashMap<>();
    private final Map<FeelType, Integer> levels = new IdentityHashMap<>();

    private MisreadFeel(GraphAnalysis graph, boolean fromText) {
        this.graph = graph;
        this.fromText = fromText;
        types = Arrays.copyOf(graph.types, graph.types.length);
        for (var type : types) {
            origins.add(Set.of());
        }
        if (!fromText) {
            return;
        }
        // a table that needs its model has its untyped input data read as its FEEL alone would: where that is a string, as text
        var read = new HashSet<String>();
        graph.model.decisions().forEach(decision -> read.addAll(decision.untypedInputs().keySet()));
        for (int i = 0; i < graph.slots.inputCount; i++) {
            var input = graph.model.inputData().get(i);
            if (input.type().equals(STRING) && read.contains(input.name())) {
                types[i] = FeelExpression.TEXT;
            } else if (!isDeep(types[i])) {
                types[i] = asText(types[i]);
            }
        }
    }

    /**
     * The issues of each decision that can be evaluated, required ones first: one for each FEEL that never works, and one for each
     * that reads text wrongly, unless all the input data it would name are named by others of the decision.
     */
    static List<Issue> find(GraphAnalysis graph, boolean fromText) {
        var feel = new MisreadFeel(graph, fromText);
        for (int d : graph.order) {
            if (graph.blocked[d] == null) {
                feel.check(d);
            }
        }
        return feel.issues;
    }

    /**
     * The type of what is read from text for an input data of a type (the integrations' {@code GraphModel}): text wherever the type says
     * nothing of a value, but within a list of lists or contexts, which no text holds. The same type, and not one equal to it, where
     * nothing is text.
     */
    private FeelType asText(FeelType type) {
        return switch (type) {
            case FeelType.Any any -> FeelExpression.TEXT;
            case FeelType.AnyContext any -> FeelExpression.TEXT_CONTEXT;
            case FeelType.ListOf(FeelType.Any any) -> new FeelType.ListOf(FeelExpression.TEXT);
            case FeelType.Context context -> changed(context, this::asText, asText);
            default -> type;
        };
    }

    /** A type that is or holds text, with any type in its place; the same type, and not one equal to it, where nothing is text. */
    private FeelType unknown(FeelType type) {
        return switch (type) {
            case FeelType.Simple text when text == FeelExpression.TEXT -> FeelType.ANY;
            case FeelType.AnyContext text when text == FeelExpression.TEXT_CONTEXT -> FeelType.ANY_CONTEXT;
            default -> changed(type, this::unknown, unknown);
        };
    }

    /** A list or a context with the type of each part changed; the same one if none is another, as any other type. */
    private static FeelType changed(FeelType type, UnaryOperator<FeelType> change, Map<FeelType, FeelType> done) {
        var known = done.get(type);
        if (known == null) {
            known = switch (type) {
                case FeelType.ListOf(var element) -> {
                    var other = change.apply(element);
                    yield other == element ? type : new FeelType.ListOf(other);
                }
                case FeelType.Context(var components) -> {
                    var others = new LinkedHashMap<>(components);
                    others.replaceAll((name, component) -> change.apply(component));
                    yield others.entrySet().stream().allMatch(other -> other.getValue() == components.get(other.getKey())) ? type
                            : new FeelType.Context(others);
                }
                default -> type;
            };
            done.put(type, known);
        }
        return known;
    }

    /** Whether two types are equal, as {@code equals} has it. */
    private boolean equal(FeelType a, @Nullable FeelType b) {
        if (a == b || b == null) {
            return a == b;
        }
        var results = equal.computeIfAbsent(a, type -> new IdentityHashMap<>());
        var known = results.get(b);
        if (known == null) {
            known = switch (a) {
                case FeelType.ListOf(var x) when b instanceof FeelType.ListOf(var y) -> equal(x, y);
                case FeelType.RangeOf(var x) when b instanceof FeelType.RangeOf(var y) -> equal(x, y);
                case FeelType.FunctionOf(var x, var given) when b instanceof FeelType.FunctionOf(var y, var other) -> x.size() == y.size()
                        && equal(given, other) && IntStream.range(0, x.size()).allMatch(i -> equal(x.get(i), y.get(i)));
                case FeelType.Context(var x) when b instanceof FeelType.Context(var y) -> x.keySet().equals(y.keySet())
                        && x.entrySet().stream().allMatch(component -> equal(component.getValue(), y.get(component.getKey())));
                default -> a.equals(b); // of no parts, or of two kinds
            };
            results.put(b, known);
        }
        return known;
    }

    /** Whether a type has so many others within one another that it is not looked into. */
    private boolean isDeep(FeelType type) {
        return levels(type, 0) > MAX_DEPTH;
    }

    /** How many types are within one another in a type that is itself within so many; {@link #MAX_DEPTH} and one if they are more. */
    private int levels(FeelType type, int within) {
        var known = levels.get(type);
        if (known != null) {
            return known;
        }
        int most = 0;
        for (var part : parts(type)) {
            int inner = within == MAX_DEPTH ? MAX_DEPTH : levels(part, within + 1);
            if (inner >= MAX_DEPTH) {
                return MAX_DEPTH + 1; // not remembered, as it may be less within fewer
            }
            most = Math.max(most, inner + 1);
        }
        levels.put(type, most);
        return most;
    }

    private static Collection<FeelType> parts(FeelType type) {
        return switch (type) {
            case FeelType.ListOf(var element) -> List.of(element);
            case FeelType.RangeOf(var element) -> List.of(element);
            case FeelType.Context(var components) -> components.values();
            case FeelType.FunctionOf(var parameters, var result) -> Stream.concat(parameters.stream(), Stream.of(result)).toList();
            default -> List.of();
        };
    }

    private void check(int d) {
        if (graph.reads.get(d).values().stream().anyMatch(resolution -> isDeep(types[resolution.slot()]))) {
            return;
        }
        var given = new HashMap<String, FeelType>();
        var textual = new LinkedHashMap<String, Set<String>>(); // the names it reads whose values are or hold text, and whose text that is
        var known = new HashMap<String, FeelType>(); // the types of all the names, without those
        graph.reads.get(d).forEach((name, resolution) -> {
            var type = typeAt(resolution);
            given.put(name, type);
            boolean text = unknown(type) != type;
            var from = text && graph.slots.isInputData(resolution.slot()) ? Set.of(named(resolution, type)) : origins.get(resolution.slot());
            if (!from.isEmpty() && (text || !equal(type, resolution.type()))) {
                textual.put(name, from);
            }
            known.put(name, text ? unknown(type) : Objects.requireNonNullElse(resolution.type(), FeelType.ANY));
        });
        var logic = graph.model.decisions().get(d).logic();
        var reported = new HashSet<String>();
        if (logic instanceof DecisionLogic.Table(var table, var type)) {
            if (fromText) {
                comparedCells(d, table, reported);
            }
            table.inputs().forEach(column -> {
                textual.remove(column.name()); // converted to the column's type
                given.put(column.name(), columnType(table, column));
                known.put(column.name(), columnType(table, column));
            });
        }
        for (var feel : feel(d, logic)) {
            var texts = new LinkedHashSet<String>();
            feel.names().forEach(name -> texts.addAll(textual.getOrDefault(name, Set.of())));
            if (!reported.containsAll(texts)) {
                var reasons = new LinkedHashSet<>(feel.reasons().apply(given::get));
                feel.reasons().apply(known::get).forEach(reasons::remove);
                reasons.stream().findFirst().ifPresent(reason -> report(d, texts, feel.text(), reason, reported));
            }
            neverWorks(d, feel, known::get);
        }
        var expression = graph.expressions[d];
        int slot = graph.slots.ofDecision(d);
        if (!textual.isEmpty() && expression != null && logic.type() instanceof FeelType.Any) {
            var value = expression.type(given::get);
            if (!(value instanceof FeelType.Null) && !isDeep(value)
                    && (unknown(value) != value || !equal(value, types[slot]))) { // text, or what it makes of it
                types[slot] = value;
                var from = new LinkedHashSet<String>();
                textual.values().forEach(from::addAll);
                origins.set(slot, from);
            }
        }
    }

    /** An input data that declares no type, or whose value at a path holds some of no declared type, as an issue names it. */
    private String named(Resolution resolution, FeelType type) {
        var parts = new ArrayList<String>();
        if (types[resolution.slot()] != FeelExpression.TEXT) {
            addParts(type, String.join(".", resolution.path()), parts);
            if (parts.size() > MAX_PARTS) {
                parts.set(MAX_PARTS, "others");
            }
        }
        return "'" + graph.model.inputData().get(resolution.slot()).name() + "'" + (parts.isEmpty() ? "" : " (" + String.join(" or ", parts) + ")");
    }

    /** Adds the parts of a type that are text, each by its path: {@link #MAX_PARTS} of them, and one more if there are more. */
    private void addParts(FeelType type, String path, List<String> parts) {
        if (unknown(type) == type || parts.size() > MAX_PARTS) {
            return;
        }
        var of = path.isEmpty() ? "" : " of '" + path + "'";
        switch (type) {
            case FeelType.Context(var components) ->
                components.forEach((name, component) -> addParts(component, path.isEmpty() ? name : path + "." + name, parts));
            case FeelType.Simple text when text == FeelExpression.TEXT -> parts.add("component '" + path + "'");
            case FeelType.AnyContext text when text == FeelExpression.TEXT_CONTEXT -> parts.add("a component" + of);
            case FeelType.ListOf(var element) when element == FeelExpression.TEXT -> parts.add("an element" + of);
            default -> {
                // of a declared type
            }
        }
    }

    /** Reports an expression of which a part never works, whatever text it is given, unless it is null as a whole, which is reported otherwise. */
    private void neverWorks(int d, Feel feel, Function<String, @Nullable FeelType> types) {
        var expression = feel.expression();
        var reasons = expression == null ? List.<String>of() : expression.misreadParts(types);
        if (!reasons.isEmpty() && !(expression.type(types) instanceof FeelType.Null)) {
            var decision = graph.model.decisions().get(d);
            var text = UnmatchableCells.shortened(feel.text());
            var where = switch (decision.logic()) {
                case DecisionLogic.Table table -> "'" + text + "'";
                case DecisionLogic.LiteralExpression literal -> "literal expression '" + text + "'";
                default -> text; // it names the boxed expression
            };
            issues.add(new Issue(Kind.NEVER_WORKS, List.of(), "decision '%s': %s never works in part, whatever its inputs: %s"
                    .formatted(decision.name(), where, reasons.getFirst()), Map.of()));
        }
    }

    /** The type of a table's column: its type, or a list of it for a column of lists. */
    private static FeelType columnType(DecisionTable table, DecisionTable.InputColumn column) {
        return table.listInputs().contains(column.name()) ? FeelType.listOf(column.type()) : FeelType.of(column.type());
    }

    /** The type of what a name reads, at its path in the value of its requirement. */
    private FeelType typeAt(Resolution resolution) {
        var type = types[resolution.slot()];
        for (var component : resolution.path()) {
            boolean text = type == FeelExpression.TEXT || type == FeelExpression.TEXT_CONTEXT;
            var next = text ? FeelExpression.TEXT : type == null ? null : type.component(component);
            if (next == null) {
                return Objects.requireNonNullElse(resolution.type(), FeelType.ANY);
            }
            type = next;
        }
        return type == null ? FeelType.ANY : type;
    }

    /** The FEEL of a decision, each text once. */
    private List<Feel> feel(int d, DecisionLogic logic) {
        var feel = new ArrayList<Feel>();
        if (!(logic instanceof DecisionLogic.Table(var table, var type))) {
            add(feel, graph.expressions[d], logic.type());
            return feel;
        }
        var parsed = graph.tableReads[d].parsed();
        graph.tableReads[d].computed().values().forEach(expression -> add(feel, expression, FeelType.ANY));
        for (var column : table.inputs()) {
            var tested = columnType(table, column);
            texts(table, rule -> rule.input().values().get(column.name())).forEach(text -> {
                var tests = parsed.cells().get(text);
                if (tests != null) {
                    feel.add(new Feel(text, tests.names(), types -> tests.misreadParts(tested, types), null));
                }
            });
        }
        for (var output : table.outputs()) {
            var column = output.typed() && output.type() != ColumnType.STRING ? FeelType.of(output.type()) : FeelType.ANY;
            texts(table, rule -> rule.output().expressions().get(output.name())).forEach(text -> add(feel, parsed.expressions().get(text), column));
        }
        return feel;
    }

    /** The entries of the rules in one column, each text once. */
    private static Set<String> texts(DecisionTable table, Function<Praeceptum, @Nullable String> entry) {
        var texts = new LinkedHashSet<String>();
        for (var rule : table.rules()) {
            var text = entry.apply(rule);
            if (text != null) {
                texts.add(text);
            }
        }
        return texts;
    }

    /** Adds an expression, whose value goes where a value of a type does. */
    private static void add(List<Feel> feel, @Nullable FeelExpression expression, FeelType target) {
        if (expression == null) {
            return;
        }
        feel.add(new Feel(expression.text().strip(), expression.names(), types -> {
            var reasons = new ArrayList<>(expression.misreadParts(types));
            if (target instanceof FeelType.Simple && expression.type(types) instanceof FeelType.Simple given && !given.equals(target)) {
                reasons.add("it gives a %s where a %s goes".formatted(given.feelName(), target.feelName()));
            }
            return reasons;
        }, expression));
    }

    /**
     * Reports the input data without a type that a simple cell compares by order, as in {@code > limit}, where nothing else
     * gives the column a type: all are then strings.
     */
    private void comparedCells(int d, DecisionTable table, Set<String> reported) {
        for (var column : table.inputs()) {
            if (column.type() != ColumnType.STRING || !isUntyped(d, column.name())) {
                continue;
            }
            for (var text : texts(table, rule -> rule.input().values().get(column.name()))) {
                try {
                    var texts = new LinkedHashSet<>(List.of("'" + column.name() + "'"));
                    CellParser.parseFeel(text, column.type()).tests().stream()
                            .filter(test -> test instanceof UnaryTests.Compare || test instanceof UnaryTests.Range)
                            .flatMap(test -> UnaryTests.names(test).stream()).filter(name -> isUntyped(d, name))
                            .forEach(name -> texts.add("'" + name + "'"));
                    if (texts.size() > 1) {
                        report(d, texts, text, COMPARED, reported);
                    }
                } catch (CellSyntaxException e) {
                    // beyond the simple tests
                }
            }
        }
    }

    private boolean isUntyped(int d, String name) {
        var resolution = graph.reads.get(d).get(name);
        return resolution != null && resolution.path().length == 0 && graph.slots.isInputData(resolution.slot())
                && graph.model.inputData().get(resolution.slot()).type() instanceof FeelType.Any;
    }

    /** Reports some FEEL that reads text of these input data wrongly, unless all of them are reported already. */
    private void report(int d, Set<String> inputs, String feel, String reason, Set<String> reported) {
        if (reported.addAll(inputs)) {
            boolean one = inputs.size() == 1;
            issues.add(new Issue(Kind.NEEDS_MODEL, List.of(), ("decision '%s' reads input data %s, which %s no type, so a value given as "
                    + "text is a string: in '%s', %s; declare %s")
                    .formatted(graph.model.decisions().get(d).name(), String.join(", ", inputs),
                            one ? "declares" : "declare", UnmatchableCells.shortened(feel), reason, one ? "its type" : "their types"), Map.of()));
        }
    }
}
