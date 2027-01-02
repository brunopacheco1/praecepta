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
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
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
 * <li>where the input data are given as text ({@link DecisionGraph.Builder#inputDataFromText}), input data that declare no type
 * and that a decision reads wrongly ({@link Kind#NEEDS_MODEL}). Their text is a string to FEEL: {@code amount > 5} is then null,
 * and {@code amount > limit} compares characters. Input data that a decision table's column reads are converted to its type, and a
 * decision that only gives text on is text to those that require it (docs/DMN-CONFORMANCE.md, case 17).</li>
 * </ul>
 */
final class MisreadFeel {

    private static final FeelType STRING = FeelType.of(ColumnType.STRING);
    private static final int MOST_OTHERS = 100;
    private static final String COMPARED = "it compares two values as text, where \"40\" is before \"5\"";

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
    /** The input data whose text each slot's value is, or holds; null where it is not. */
    private final @Nullable String[] origins;
    private final List<Issue> issues = new ArrayList<>();

    private MisreadFeel(GraphAnalysis graph, boolean fromText) {
        this.graph = graph;
        this.fromText = fromText;
        types = Arrays.copyOf(graph.types, graph.types.length);
        origins = new @Nullable String[types.length];
        if (!fromText) {
            return;
        }
        // a table that needs its model has its untyped input data read as its FEEL alone would: where that is a string, as text
        var read = new HashSet<String>();
        graph.model.decisions().forEach(decision -> read.addAll(decision.untypedInputs().keySet()));
        for (int i = 0; i < graph.slots.inputCount; i++) {
            var input = graph.model.inputData().get(i);
            types[i] = input.type().equals(STRING) && read.contains(input.name()) ? FeelExpression.TEXT : asText(types[i]);
            origins[i] = types[i] == graph.types[i] ? null : input.name();
        }
    }

    /**
     * The issues of each decision that can be evaluated, required ones first: one for each FEEL that never works, and one for each
     * input data that it reads wrongly as text.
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
            if (fromText) {
                comparedCells(d, table, reported);
            }
            table.inputs().forEach(column -> {
                textual.remove(column.name()); // converted to the column's type
                given.put(column.name(), columnType(table, column));
            });
        }
        Function<Set<String>, Function<String, @Nullable FeelType>> asText = names ->
                read -> textual.containsKey(read) && !names.contains(read) ? known.get(read) : given.get(read);
        for (var feel : feel(d, logic)) {
            var texts = feel.names().stream().filter(textual::containsKey).toList();
            if (added(feel, asText.apply(Set.copyOf(texts)), asText.apply(Set.of())).isEmpty()) {
                texts = List.of(); // it reads them all as the text they are
            }
            for (var name : texts) {
                var origin = Objects.requireNonNull(textual.get(name), "a name that is text has an origin");
                if (!reported.contains(origin)) {
                    misread(feel, name, texts, asText).ifPresent(reason -> report(d, origin, feel.text(), reason, reported));
                }
            }
            neverWorks(d, feel, asText.apply(Set.of()));
        }
        if (textual.isEmpty()) {
            return;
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

    /**
     * Why some FEEL reads a name wrongly as text, though it may read a value of another type: by itself, or beside one other name
     * that is text, as in {@code amount > limit}: one of the first hundred, which bounds the time that FEEL of very many names takes.
     * Every further one is of any type meanwhile, as the same may be wrong with it.
     *
     * @param texts  the names that are text
     * @param asText the types of what the FEEL reads, where only these of them are text
     */
    private static Optional<String> misread(Feel feel, String name, List<String> texts,
            Function<Set<String>, Function<String, @Nullable FeelType>> asText) {
        var others = texts.stream().filter(other -> !other.equals(name)).limit(MOST_OTHERS);
        return Stream.concat(added(feel, asText.apply(Set.of(name)), asText.apply(Set.of())).stream(),
                others.flatMap(other -> added(feel, asText.apply(Set.of(name, other)), asText.apply(Set.of(other))).stream())).findFirst();
    }

    /** Why some FEEL does not work on values of some types, beyond why it does not on those of others. */
    private static Set<String> added(Feel feel, Function<String, @Nullable FeelType> types, Function<String, @Nullable FeelType> others) {
        var reasons = new LinkedHashSet<>(feel.reasons().apply(types));
        feel.reasons().apply(others).forEach(reasons::remove);
        return reasons;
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
