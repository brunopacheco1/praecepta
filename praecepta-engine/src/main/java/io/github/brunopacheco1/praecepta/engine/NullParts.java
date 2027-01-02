/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/**
 * Finds the FEEL of a table evaluated alone that is null in part whatever its inputs ({@link Kind#ALWAYS_NULL}), because
 * every input of such a table is one simple value, or a list of them: {@code customer.age > 17} reads a component, which
 * none has (docs/DMN-CONFORMANCE.md, case 25). Also that of which a part never works on the types of its inputs
 * ({@link Kind#NEVER_WORKS}), such as {@code amount > 5} for a string.
 * An output entry that is null as a whole is {@link ComputedOutputs}'s to report.
 */
final class NullParts {

    private final Map<String, FeelType> types;
    private final List<Issue> issues = new ArrayList<>();

    private NullParts(Map<String, FeelType> types) {
        this.types = types;
    }

    /**
     * One issue for each input expression, input entry and output entry of which a part never works, in that order.
     *
     * @param types the type of each name the table's FEEL reads, which every value given for it has
     */
    static List<Issue> find(List<Praeceptum> rules, TableColumns columns, Map<String, FeelType> types) {
        var found = new NullParts(types);
        var expressions = columns.expressions();
        expressions.columns().forEach((column, expression) -> found.add(List.of(), "input expression '%s'".formatted(column),
                expression.nullParts(types::get), expression.misreadParts(types::get)));
        for (int r = 0; r < rules.size(); r++) {
            int rule = rules.get(r).priority();
            // a cell may have such parts by design, one test of several for each type its input may be of: only their nulls are said
            expressions.cells(r).forEach((column, tests) -> found.add(List.of(rule),
                    "rule %s, column '%s': '%s'".formatted(rule, column, tests.text()), tests.nullParts(columns.type(column), types::get), List.of()));
            expressions.outputs(r).forEach((output, expression) -> {
                if (!(expression.type(found.types::get) instanceof FeelType.Null)) {
                    found.add(List.of(rule), "rule %s, output '%s': '%s'".formatted(rule, output, expression.text().strip()),
                            expression.nullParts(types::get), expression.misreadParts(types::get));
                }
            });
        }
        return found.issues;
    }

    /**
     * @param nulls   why parts are null
     * @param misread why parts never work, those that are null among them
     */
    private void add(List<Integer> rules, String where, List<String> nulls, List<String> misread) {
        if (!nulls.isEmpty() || !misread.isEmpty()) {
            var why = nulls.isEmpty() ? "never works in part, whatever its inputs: " + misread.getFirst()
                    : "is null in part whatever its inputs: " + nulls.getFirst();
            issues.add(new Issue(nulls.isEmpty() ? Kind.NEVER_WORKS : Kind.ALWAYS_NULL, rules, ("%s %s. Each input of a table evaluated "
                    + "alone is one simple value, of its column's type or of that of what reads it first: read a component by its own "
                    + "input expression, such as customer.age, or evaluate the table with its model, where its decision requires an input "
                    + "data that declares its type")
                    .formatted(where, why), Map.of()));
        }
    }
}
