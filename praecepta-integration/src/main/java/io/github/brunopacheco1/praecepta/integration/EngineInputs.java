/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.integration;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;
import io.github.brunopacheco1.praecepta.engine.feel.CellParser;
import io.github.brunopacheco1.praecepta.engine.feel.CellSyntaxException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;
import io.github.brunopacheco1.praecepta.engine.feel.FeelUnaryTests;

/**
 * Compares what the engine of a table takes beside its columns with what the table's model declares, where the file is
 * evaluated through its graph: the engine evaluates the table alone, where a name its FEEL reads is one simple value, of the type of
 * the column or output that reads it first ({@link DecisionTable#namedInputs()}; docs/DMN-CONFORMANCE.md, case 25).
 */
final class EngineInputs {

    private EngineInputs() {
    }

    /** The issue of the inputs that the decision's engine takes and its model does not; none for a decision without a table. */
    static List<Issue> unlikeModel(GraphModel model, DecisionModel.Decision decision) {
        if (!(decision.logic() instanceof DecisionLogic.Table(var table, var type))) {
            return List.of();
        }
        var taken = new ArrayList<String>();
        var read = table.namedInputs().containsValue(ColumnType.STRING) ? read(table) : Set.<String>of();
        table.namedInputs().forEach((name, alone) -> {
            var declared = declared(model, decision, name);
            boolean alike = declared != null && (declared instanceof FeelType.Any || declared.equals(FeelType.of(alone))
                    || alone == ColumnType.STRING && declared instanceof FeelType.Simple && !read.contains(name));
            if (!alike) {
                taken.add("'%s' as a %s".formatted(name, alone.feelName()));
            }
        });
        return taken.isEmpty() ? List.of() : List.of(new Issue(Kind.NEEDS_MODEL, List.of(), ("decision '%s': its engine evaluates the table alone "
                + "and takes %s, which the model does not declare so; evaluate the decision by its name, with Decisions.evaluate, from the "
                + "model's input data").formatted(decision.name(), String.join(", ", taken)), Map.of()));
    }

    /** The type of what the decision reads by a name; any type for a property, such as a date's year; null if it requires none of that name. */
    private static @Nullable FeelType declared(GraphModel model, DecisionModel.Decision decision, String name) {
        var graph = model.graph();
        var root = DecisionModel.elementOf(name, read -> decision.requiredInputs().contains(read) || decision.requiredDecisions().contains(read));
        if (root == null) {
            return null;
        }
        var type = decision.requiredInputs().contains(root) ? graph.inputData().get(root) : graph.type(root);
        if (type != null && name.length() > root.length()) {
            for (var component : name.substring(root.length() + 1).split("\\.")) {
                type = type == null ? null : type.component(component);
            }
        }
        return Objects.requireNonNullElse(type, FeelType.ANY);
    }

    /** The names that the table's FEEL reads for more than their text. */
    private static Set<String> read(DecisionTable table) {
        var names = new HashSet<>(table.namedInputs().keySet());
        table.inputs().stream().map(DecisionTable.InputColumn::name).filter(CellParser::isName).forEach(names::add);
        var scope = FeelExpression.namesScope(names);
        var read = new HashSet<String>();
        for (var input : table.inputs()) {
            if (!CellParser.isName(input.name())) {
                read.addAll(FeelExpression.parse(input.name(), scope).namesRead(input.type() == ColumnType.STRING));
            }
            for (var rule : table.rules()) {
                try {
                    table.cell(rule, input);
                } catch (CellSyntaxException beyondSimpleTests) {
                    read.addAll(FeelUnaryTests.parseCell(rule.input().values().get(input.name()), scope, beyondSimpleTests).namesRead());
                }
            }
        }
        for (var output : table.outputs()) {
            for (var rule : table.rules()) {
                var text = rule.output().expressions().get(output.name());
                if (text != null) {
                    read.addAll(FeelExpression.parse(text, scope).namesRead(output.type() == ColumnType.STRING));
                }
            }
        }
        return read;
    }
}
