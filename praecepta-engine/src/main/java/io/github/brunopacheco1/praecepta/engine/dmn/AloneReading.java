/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.dmn;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.w3c.dom.Element;

import io.github.brunopacheco1.praecepta.engine.beans.AggregationOperator;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;
import io.github.brunopacheco1.praecepta.engine.dmn.TableReader.TableScope;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.feel.CellParser;
import io.github.brunopacheco1.praecepta.engine.feel.CellSyntaxException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;
import io.github.brunopacheco1.praecepta.engine.feel.FeelUnaryTests;
import io.github.brunopacheco1.praecepta.engine.feel.UnaryTests;

/**
 * Compares what a decision table reads alone with what it reads in its model, which tells whether the table needs its model
 * ({@link DecisionModel.Decision#needsModel()}; docs/DMN-CONFORMANCE.md, case 25). Alone, a table does not know the input data
 * its decision requires: it takes a column without a {@code typeRef} for strings, the words its FEEL reads for names, and each
 * of those for one simple value, of the type of the column or output whose entry reads it first.
 *
 * @param differs       whether the table reads other names alone, or values of other types where its FEEL reads more of them
 *                      than the text they are written as, or cannot be read alone
 * @param untypedInputs {@link DecisionModel.Decision#untypedInputs()}
 */
record AloneReading(boolean differs, Map<String, FeelType> untypedInputs) {

    /** That of a decision that is no table, or requires more than input data: only its model evaluates it in any case. */
    static final AloneReading NONE = new AloneReading(false, Map.of());

    private static final FeelType STRING = FeelType.of(ColumnType.STRING);

    /**
     * Some FEEL of a table: an input expression, a cell beyond the simple unary tests, or an output entry.
     *
     * @param reader     the type of its column or output, which a name that it is the first to read has alone
     * @param read       those of its names that it reads for more than their text, which a string output or column passes on
     * @param mismatches why it does not work on values of the types its names are given, comparisons and arithmetic alone
     * @param misread    that, and its conditions and what its functions take, by which no table is found to need its model, as
     *                   a file that works would then take other inputs
     */
    private record Feel(String text, List<String> names, FeelType reader, Set<String> read, Mismatches mismatches, Mismatches misread) {

        /** Whether it only passes a value, or a component of one, on as text. */
        boolean passesTextOn() {
            return reader.equals(STRING) && CellParser.isName(text);
        }
    }

    /** Why FEEL does not work on values of the types given. */
    private interface Mismatches extends Function<Function<String, @Nullable FeelType>, List<String>> {
    }

    /**
     * What a table reads.
     *
     * @param typed  the names whose types do not depend on what reads them first: its columns', and those its simple cells
     *               compare with
     * @param feel   its FEEL by its place in the table, in the order an engine reads it
     * @param valued the type of each column whose cells test its value, by its place: {@code -} and {@code null} do not; after
     *               them, that of an output whose values an aggregation adds or compares
     */
    private record Reads(Map<String, FeelType> typed, Map<String, Feel> feel, Map<Integer, FeelType> valued) {
    }

    /**
     * Compares a decision's table with the same table read alone.
     *
     * @param inModel  the table as its model reads it
     * @param names    the names the decision may read, with their types, which the table was read with
     * @param required the input data it requires, which is all it requires
     */
    static AloneReading of(Element decision, DecisionTable inModel, DeclaredNames names, Collection<String> required) {
        var scope = new TableScope(inModel.inputs(), names);
        var model = reads(inModel, scope::get);
        Reads alone = null;
        Map<String, ColumnType> aloneByTable = Map.of();
        try {
            var table = TableReader.decisionTable(decision, DeclaredNames.alone(names.types().withoutImports()));
            // an engine reads it with its columns alone in scope
            alone = reads(table, () -> FeelExpression.namesScope(table.inputs().stream().map(DecisionTable.InputColumn::name)
                    .filter(CellParser::isName).toList()));
            aloneByTable = table.namedInputs();
        } catch (InvalidDecisionTableException | IllegalArgumentException e) {
            // not readable alone
        }
        boolean differs = alone == null || !alone.valued().equals(model.valued()) || !names(alone).equals(names(model));
        var readers = alone == null ? model : alone;

        // the types the names have alone: in an engine's order, and in that of the table's named inputs, by which classes are generated
        var byEngine = new HashMap<>(readers.typed());
        model.feel().forEach((place, feel) -> feel.names()
                .forEach(name -> byEngine.putIfAbsent(name, readers.feel().getOrDefault(place, feel).reader())));
        var byTable = new HashMap<>(readers.typed());
        aloneByTable.forEach((name, type) -> byTable.putIfAbsent(name, FeelType.of(type)));
        byEngine.forEach(byTable::putIfAbsent);

        var inputs = new HashMap<String, FeelType>();
        required.forEach(name -> inputs.put(name, Objects.requireNonNullElse(names.type(name), FeelType.ANY)));
        var types = new HashMap<>(inputs);
        inModel.inputs().forEach(column -> types.put(column.name(), typeOf(inModel, column.name(), column.type())));

        var readBy = new LinkedHashMap<String, List<Feel>>();
        var read = new HashSet<String>();
        model.feel().forEach((place, feel) -> {
            feel.names().forEach(name -> readBy.computeIfAbsent(name, first -> new ArrayList<>()).add(feel));
            read.addAll(readers.feel().getOrDefault(place, feel).read());
        });
        var untyped = new LinkedHashMap<String, FeelType>();
        for (var entry : readBy.entrySet()) {
            var name = entry.getKey();
            var feel = entry.getValue();
            var declared = types.get(name);
            var type = Objects.requireNonNull(byEngine.get(name), "a name read has a type");
            if (!(inputs.get(name) instanceof FeelType.Any)) {
                boolean more = read.contains(name);
                // without a type it is what the decision does not require, which its model refuses
                differs |= declared != null && !(alike(declared, type, more) && alike(declared, byTable.get(name), more));
                continue;
            }
            differs |= declared instanceof FeelType.Any
                    && !(works(feel, Feel::mismatches, name, type, types, byEngine)
                            && works(feel, Feel::mismatches, name, byTable.get(name), types, byTable));
            var readAs = Stream.<Function<Feel, Mismatches>>of(Feel::misread, Feel::mismatches).flatMap(why -> Stream.of(type, STRING)
                    .filter(given -> works(feel, why, name, given, types, byEngine))).findFirst();
            var notPassedOn = feel.stream().filter(reading -> !reading.passesTextOn()).toList();
            if (readAs.isPresent() || !works(notPassedOn, Feel::mismatches, name, STRING, types, byEngine)) {
                untyped.put(name, readAs.orElse(FeelType.ANY));
            }
        }
        return new AloneReading(differs, untyped);
    }

    /**
     * Whether a table gives the same for a value of the type declared as for what it takes alone: one of the same type, or
     * the text written for it, where it reads no more than that. The components of a context are given by other names.
     *
     * @param more whether its FEEL reads more than the text
     */
    private static boolean alike(FeelType declared, @Nullable FeelType alone, boolean more) {
        boolean givenAsText = declared instanceof FeelType.Simple || declared instanceof FeelType.ListOf;
        return declared.equals(alone) || STRING.equals(alone) && givenAsText && !more;
    }

    /** Whether FEEL works on values of a type that an input data that declares none is given. */
    private static boolean works(List<Feel> feel, Function<Feel, Mismatches> mismatches, String name, @Nullable FeelType given,
            Map<String, FeelType> declared, Map<String, FeelType> alone) {
        Function<String, @Nullable FeelType> types = read -> {
            var type = declared.get(read);
            return type != null && !(type instanceof FeelType.Any) ? type : read.equals(name) ? given : alone.get(read);
        };
        return feel.stream().allMatch(reading -> {
            var why = mismatches.apply(reading);
            return Set.copyOf(why.apply(read -> read.equals(name) ? null : types.apply(read))).containsAll(why.apply(types));
        });
    }

    /** The names each part of the table's FEEL reads, by its place; a literal, which reads none, may be a value alone. */
    private static Map<String, List<String>> names(Reads reads) {
        var names = new HashMap<String, List<String>>();
        reads.feel().forEach((place, feel) -> names.put(place, feel.names()));
        names.values().removeIf(List::isEmpty);
        return names;
    }

    /** @throws IllegalArgumentException if FEEL cannot read some part of the table with the names in scope */
    private static Reads reads(DecisionTable table, Supplier<FeelExpression.Scope> scope) {
        var reads = new Reads(new HashMap<>(), new LinkedHashMap<>(), new HashMap<>());
        for (int c = 0; c < table.inputs().size(); c++) {
            var column = table.inputs().get(c);
            if (CellParser.isName(column.name())) {
                reads.typed().put(column.name(), typeOf(table, column.name(), column.type()));
            } else {
                reads.feel().put("column " + c, feel(column.name(), column.type(), scope));
            }
        }
        for (int c = 0; c < table.inputs().size(); c++) {
            var column = table.inputs().get(c);
            var type = typeOf(table, column.name(), column.type());
            var texts = new HashSet<@Nullable String>();
            for (int r = 0; r < table.rules().size(); r++) {
                var rule = table.rules().get(r);
                var text = rule.input().values().get(column.name());
                if (text == null || !texts.add(text)) {
                    continue;
                }
                try {
                    var cell = table.cell(rule, column);
                    UnaryTests.names(cell).forEach(name -> reads.typed().putIfAbsent(name, typeOf(table, name, column.type())));
                    if (cell.tests().stream().allMatch(AloneReading::testsNull)) {
                        continue;
                    }
                } catch (CellSyntaxException beyondSimpleTests) {
                    var tests = FeelUnaryTests.parse(text, scope.get());
                    reads.feel().put("rule " + r + ", column " + c,
                            new Feel(text, tests.names(), FeelType.of(column.type()), tests.namesRead(), types -> tests.mismatches(type, types),
                                    types -> tests.misreadParts(type, types)));
                    if (!tests.readsValue()) {
                        continue;
                    }
                }
                reads.valued().put(c, type);
            }
        }
        var outputs = new LinkedHashMap<String, ColumnType>();
        table.outputs().forEach(output -> outputs.put(output.name(), output.type()));
        if (table.aggregation() != null && table.aggregation() != AggregationOperator.COUNT) {
            reads.valued().put(table.inputs().size(), FeelType.of(table.outputs().getFirst().type()));
        }
        for (int r = 0; r < table.rules().size(); r++) {
            var rule = "rule " + r + ", output ";
            table.rules().get(r).output().expressions(outputs.keySet()).forEach((output, text) ->
                    reads.feel().put(rule + output, feel(text, Objects.requireNonNull(outputs.get(output), "an entry is of an output"), scope)));
        }
        return reads;
    }

    private static boolean testsNull(UnaryTests.Test test) {
        return test instanceof UnaryTests.NullTest || test instanceof UnaryTests.NotEqual(UnaryTests.NullTest none);
    }

    private static Feel feel(String text, ColumnType reader, Supplier<FeelExpression.Scope> scope) {
        var expression = FeelExpression.parse(text, scope.get());
        return new Feel(text, expression.names(), FeelType.of(reader), expression.namesRead(reader == ColumnType.STRING), expression::mismatches,
                expression::misreadParts);
    }

    private static FeelType typeOf(DecisionTable table, String name, ColumnType type) {
        return table.listInputs().contains(name) ? FeelType.listOf(type) : FeelType.of(type);
    }
}
