/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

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
 * Finds the input data of a graph that declare no type and that its decisions read wrongly where their values are given as
 * text ({@link DecisionGraph.Builder#inputDataFromText}), which is a string to FEEL: {@code amount > 5} is then null, and
 * {@code amount > limit} compares characters. One rule for every decision: what its FEEL does not do with text
 * ({@link FeelExpression#misreadParts}) and may do with a value of another type is reported ({@link Kind#NEEDS_MODEL}).
 * Input data that a decision table's column reads are converted to its type, and a decision that only gives text on is
 * text to those that require it (docs/DMN-CONFORMANCE.md, case 17).
 */
final class TextInputs {

    private static final FeelType STRING = FeelType.of(ColumnType.STRING);
    private static final String COMPARED = "it compares two values as text, where \"40\" is before \"5\"";

    /** Some FEEL of a decision: what it reads, and why it does not work on values of these types. */
    private record Feel(String text, List<String> names, Function<Function<String, @Nullable FeelType>, List<String>> reasons) {
    }

    private final GraphAnalysis graph;
    /** Each slot's type, as the graph has it but where the value is text, or holds text. */
    private final FeelType[] types;
    /** The input data whose text each slot's value is, or holds; null where it is not. */
    private final @Nullable String[] origins;
    private final List<Issue> issues = new ArrayList<>();

    private TextInputs(GraphAnalysis graph) {
        this.graph = graph;
        types = Arrays.copyOf(graph.types, graph.types.length);
        origins = new @Nullable String[types.length];
        // a table that needs its model has its untyped input data read as its FEEL alone would: where that is a string, as text
        var read = new HashSet<String>();
        graph.model.decisions().forEach(decision -> read.addAll(decision.untypedInputs().keySet()));
        for (int i = 0; i < graph.slots.inputCount; i++) {
            var input = graph.model.inputData().get(i);
            types[i] = input.type().equals(STRING) && read.contains(input.name()) ? FeelExpression.TEXT : asText(types[i]);
            origins[i] = types[i] == graph.types[i] ? null : input.name();
        }
    }

    /** One issue for each input data that a decision reads wrongly as text, required decisions first. */
    static List<Issue> find(GraphAnalysis graph) {
        var inputs = new TextInputs(graph);
        for (int d : graph.order) {
            if (graph.blocked[d] == null) {
                inputs.check(d);
            }
        }
        return inputs.issues;
    }

    /** A type with text wherever it says nothing of a value; the same type, and not one equal to it, where it does everywhere. */
    private static FeelType asText(FeelType type) {
        return switch (type) {
            case FeelType.Any any -> FeelExpression.TEXT;
            case FeelType.AnyContext any -> FeelExpression.TEXT; // its components, which are given by their paths
            case FeelType.ListOf(var element) when asText(element) != element -> new FeelType.ListOf(asText(element));
            case FeelType.Context(var components) when components.values().stream().anyMatch(component -> asText(component) != component) -> {
                var texts = new LinkedHashMap<String, FeelType>();
                components.forEach((name, component) -> texts.put(name, asText(component)));
                yield new FeelType.Context(texts);
            }
            default -> type;
        };
    }

    private void check(int d) {
        var given = new HashMap<String, FeelType>();
        var textual = new LinkedHashMap<String, String>(); // the names it reads whose values are or hold text, and whose text that is
        var known = new HashMap<String, FeelType>(); // what the model knows of those
        graph.reads.get(d).forEach((name, resolution) -> {
            var type = typeAt(resolution);
            given.put(name, type);
            var origin = origins[resolution.slot()];
            if (origin != null && (type == FeelExpression.TEXT || !type.equals(resolution.type()))) {
                textual.put(name, origin);
                known.put(name, type.equals(resolution.type()) ? FeelType.ANY : resolution.type());
            }
        });
        var logic = graph.model.decisions().get(d).logic();
        var reported = new HashSet<String>();
        if (logic instanceof DecisionLogic.Table(var table, var type)) {
            comparedCells(d, table, reported);
            table.inputs().forEach(column -> {
                textual.remove(column.name()); // converted to the column's type
                given.put(column.name(), GraphTypes.columnType(table, column));
            });
        }
        if (textual.isEmpty()) {
            return;
        }
        for (var feel : feel(d, logic)) {
            for (var name : feel.names()) {
                var origin = textual.get(name);
                if (origin != null && !reported.contains(origin)) {
                    var reasons = new LinkedHashSet<>(feel.reasons().apply(given::get));
                    feel.reasons().apply(read -> read.equals(name) ? known.get(read) : given.get(read)).forEach(reasons::remove);
                    reasons.stream().findFirst().ifPresent(reason -> report(d, origin, feel.text(), reason, reported));
                }
            }
        }
        var expression = graph.expressions[d];
        int slot = graph.slots.ofDecision(d);
        if (expression != null && logic.type() instanceof FeelType.Any) {
            var value = expression.type(given::get);
            if (!(value instanceof FeelType.Null) && !value.equals(types[slot])) { // it gives on text, or what it makes of text
                types[slot] = value;
                origins[slot] = textual.values().iterator().next();
            }
        }
    }

    /** The type of what a name reads, at its path in the value of its requirement. */
    private FeelType typeAt(Resolution resolution) {
        var type = types[resolution.slot()];
        for (var component : resolution.path()) {
            var next = type == null || type == FeelExpression.TEXT ? type : type.component(component);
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
            var tested = GraphTypes.columnType(table, column);
            texts(table, rule -> rule.input().values().get(column.name())).forEach(text -> {
                var tests = parsed.cells().get(text);
                if (tests != null) {
                    feel.add(new Feel(text, tests.names(), types -> tests.misreadParts(tested, types)));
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
        }));
    }

    /**
     * Reports two input data without a type that a simple cell compares by order, as in {@code > limit}, where nothing else
     * gives the column a type: both are then strings.
     */
    private void comparedCells(int d, DecisionTable table, Set<String> reported) {
        for (var column : table.inputs()) {
            if (column.type() != ColumnType.STRING || !isUntyped(d, column.name())) {
                continue;
            }
            for (var text : texts(table, rule -> rule.input().values().get(column.name()))) {
                try {
                    CellParser.parseFeel(text, column.type()).tests().stream()
                            .filter(test -> test instanceof UnaryTests.Compare || test instanceof UnaryTests.Range)
                            .flatMap(test -> UnaryTests.names(test).stream()).filter(name -> isUntyped(d, name))
                            .forEach(name -> report(d, column.name(), text, COMPARED, reported));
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

    private void report(int d, String input, String feel, String reason, Set<String> reported) {
        if (reported.add(input)) {
            issues.add(new Issue(Kind.NEEDS_MODEL, List.of(), ("decision '%s' reads input data '%s', which declares no type, so a value given as "
                    + "text is a string: in '%s', %s; declare its type")
                    .formatted(graph.model.decisions().get(d).name(), input, UnmatchableCells.shortened(feel), reason), Map.of()));
        }
    }
}
