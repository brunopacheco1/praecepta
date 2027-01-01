/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.dmn;

import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.DECISION_TABLE;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.child;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.children;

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

import org.jspecify.annotations.Nullable;
import org.w3c.dom.Element;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable.InputColumn;
import io.github.brunopacheco1.praecepta.engine.dmn.TableReader.TableScope;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.feel.CellParser;
import io.github.brunopacheco1.praecepta.engine.feel.CellSyntaxException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;
import io.github.brunopacheco1.praecepta.engine.feel.FeelUnaryTests;
import io.github.brunopacheco1.praecepta.engine.feel.UnaryTests;

/**
 * Compares the inputs a decision table takes when it is read alone with those its model gives it, which tells whether the
 * table needs its model to give the model's answer ({@link DecisionModel.Decision#needsModel()}; docs/DMN-CONFORMANCE.md,
 * case 25). Alone, a table knows neither the names nor the types of the input data its decision requires: it takes a column
 * without a {@code typeRef} for strings, the words its FEEL reads for names, and each of those for one simple value, of the
 * type of the column or output whose entry reads it first.
 */
final class AloneReading {

    private final DecisionTable inModel;
    private final DeclaredNames names;
    private final Set<String> required;
    private boolean differs;
    private boolean evaluable = true;

    private AloneReading(DecisionTable inModel, DeclaredNames names, Collection<String> required) {
        this.inModel = inModel;
        this.names = names;
        this.required = Set.copyOf(required);
    }

    /**
     * Whether a decision's table takes other inputs alone than its model gives it, in name or in type, and so may give another
     * answer, where its model gives one. A table that reads what its decision does not require, or whose column declares
     * another type than its input data, has no answer from its model to differ from. False too for a table that cannot be read
     * alone, which its callers evaluate through its model in any case.
     *
     * @param inModel  the table as its model reads it
     * @param names    the names the decision may read, with their types, which the table was read with
     * @param required the input data it requires
     */
    static boolean differs(Element decision, DecisionTable inModel, DeclaredNames names, Collection<String> required) {
        var reading = new AloneReading(inModel, names, required);
        // simple tests of columns that declare their types read the same alone
        var table = Objects.requireNonNull(child(decision, DECISION_TABLE), "a decision read as a table has one");
        boolean alike = !names.readByFeel() && children(table, "input").stream().noneMatch(input -> TableReader.typeRef(input).isBlank());
        try {
            inModel.inputs().stream().filter(column -> CellParser.isName(column.name()))
                    .forEach(column -> reading.compareRead(column.name(), column.type(), inModel.listInputs().contains(column.name())));
            if (!alike && reading.evaluable) {
                reading.compareEntries(TableReader.decisionTable(decision, DeclaredNames.alone(decision, names.types())));
            }
            return reading.differs && reading.evaluable;
        } catch (InvalidDecisionTableException e) {
            return false;
        } catch (IllegalArgumentException e) {
            return true; // FEEL that only the model's names make readable, such as a name with a parenthesis
        }
    }

    /**
     * Compares a name that a column reads, or that a simple cell compares with, as a value of {@code type}: that of something
     * the decision requires, or a path into its value. A component is given by that path alone as in the model; a property of
     * a date, a time or a duration is an input of its own alone, where the model takes the date.
     *
     * @param list whether the value may be a list of the type
     */
    private void compareRead(String name, ColumnType type, boolean list) {
        var element = DecisionModel.elementOf(name, required::contains);
        var declared = element == null ? null : names.type(element);
        if (element != null && element.length() < name.length()) {
            var path = name.substring(element.length() + 1);
            if (declared instanceof FeelType.Simple) {
                differs = true;
                declared = FeelExpression.parse("x." + path, List.of("x")).type(Map.of("x", declared)::get);
            } else {
                declared = ModelTypes.typeAt(declared, path, false);
            }
        }
        evaluable &= declared instanceof FeelType.Any || FeelType.of(type).equals(declared)
                || list && declared instanceof FeelType.ListOf(var item) && (item instanceof FeelType.Any || item.equals(FeelType.of(type)));
    }

    /**
     * Some FEEL of the table read alone: an input expression, a cell beyond the simple unary tests, or an output entry.
     *
     * @param own       the names it reads alone
     * @param read      the names it reads in the model
     * @param reader    the type of its column or output, which a name that it is the first to read has alone
     * @param nullParts why parts of it are null for the types its names are given
     */
    private record Feel(List<String> own, List<String> read, FeelType reader,
            Function<Function<String, @Nullable FeelType>, List<String>> nullParts) {
    }

    /** Compares what the input expressions, the cells and the output entries of the table read alone read. */
    private void compareEntries(DecisionTable alone) {
        // the inputs whose types do not depend on what reads them first: the columns, and the names that simple cells compare with
        var typed = new HashMap<String, FeelType>();
        alone.inputs().forEach(input -> typed.put(input.name(), typeOf(alone, input.name(), input.type())));
        var ownScope = FeelExpression.namesScope(alone.inputs().stream().map(InputColumn::name).filter(CellParser::isName).toList());
        var modelScope = new TableScope(inModel.inputs(), names).get();

        var feel = new ArrayList<Feel>(); // in the order an engine reads it
        for (int c = 0; c < alone.inputs().size(); c++) {
            var column = alone.inputs().get(c);
            var read = inModel.inputs().get(c).name(); // an expression where the same text may be a name alone
            if (!CellParser.isName(column.name()) || !CellParser.isName(read)) {
                feel.add(feel(column.name(), read, column.type(), ownScope, modelScope));
            }
        }
        for (int c = 0; c < alone.inputs().size(); c++) {
            var column = alone.inputs().get(c);
            var inModelColumn = inModel.inputs().get(c);
            var inModelType = inModelColumn.type();
            var type = typeOf(alone, column.name(), column.type());
            var texts = new HashSet<@Nullable String>();
            for (int r = 0; r < alone.rules().size(); r++) {
                var rule = alone.rules().get(r);
                var text = rule.input().values().get(column.name());
                var inModelText = inModel.rules().get(r).input().values().get(inModelColumn.name());
                if (text == null || inModelText == null || !texts.add(text)) {
                    continue;
                }
                try {
                    var cell = alone.cell(rule, column);
                    if (cell instanceof UnaryTests.Any) {
                        continue; // it does not read its column
                    }
                    if (!text.equals(inModelText)) { // a name alone that is an expression in the model
                        feel.add(new Feel(UnaryTests.names(cell), FeelUnaryTests.parse(inModelText, modelScope).names(), type, given -> List.of()));
                        continue;
                    }
                    UnaryTests.names(cell).stream().filter(name -> column(name) == null).forEach(name -> {
                        compareRead(name, inModelType, true);
                        typed.put(name, typeOf(alone, name, column.type()));
                    });
                } catch (CellSyntaxException beyondSimpleTests) {
                    var tests = FeelUnaryTests.parse(text, ownScope);
                    feel.add(new Feel(tests.names(), FeelUnaryTests.parse(inModelText, modelScope).names(), FeelType.of(column.type()),
                            given -> tests.nullParts(type, given)));
                }
                differs |= !type.equals(typeOf(inModel, column.name(), inModelType));
            }
        }
        var outputTypes = new LinkedHashMap<String, ColumnType>();
        alone.outputs().forEach(output -> outputTypes.put(output.name(), output.type()));
        alone.rules().forEach(rule -> rule.output().expressions(outputTypes.keySet()).forEach((output, text) ->
                feel.add(feel(text, text, Objects.requireNonNull(outputTypes.get(output), "an entry is of an output"), ownScope, modelScope))));

        // the other names have the type of what reads them first: in an engine's order, and in that of the table's named inputs,
        // by which classes are generated
        var byEngine = new HashMap<>(typed);
        feel.forEach(part -> part.own().forEach(name -> byEngine.putIfAbsent(name, part.reader())));
        var byTable = new HashMap<>(typed);
        alone.namedInputs().forEach((name, type) -> byTable.putIfAbsent(name, FeelType.of(type)));
        feel.forEach(part -> {
            compareNames(part, byEngine);
            compareNames(part, byTable);
        });
    }

    private static Feel feel(String text, String inModelText, ColumnType reader, FeelExpression.Scope ownScope, FeelExpression.Scope modelScope) {
        var expression = FeelExpression.parse(text, ownScope);
        return new Feel(expression.names(), FeelExpression.parse(inModelText, modelScope).names(), FeelType.of(reader), expression::nullParts);
    }

    /**
     * Compares the names some FEEL reads, and the type each has alone with the one the model declares. An input data that
     * declares none may hold any value, so it differs only where the FEEL is null for every value of the type it has alone,
     * as where it reads a component of it.
     *
     * @param types the type of each input of the table read alone
     */
    private void compareNames(Feel feel, Map<String, FeelType> types) {
        differs |= !feel.own().equals(feel.read());
        for (var name : feel.read()) {
            var column = column(name);
            var declared = column != null ? typeOf(inModel, name, column.type()) : required.contains(name) ? names.type(name) : null;
            if (declared == null) {
                evaluable = false;
            } else if (declared instanceof FeelType.Any) {
                differs |= !feel.nullParts().apply(types::get).isEmpty();
            } else {
                differs |= !declared.equals(types.get(name));
            }
        }
    }

    /** The table's column of that name, as its model types it; null if it has none. */
    private @Nullable InputColumn column(String name) {
        return inModel.inputs().stream().filter(input -> input.name().equals(name)).findFirst().orElse(null);
    }

    private static FeelType typeOf(DecisionTable table, String name, ColumnType type) {
        return table.listInputs().contains(name) ? FeelType.listOf(type) : FeelType.of(type);
    }
}
