/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/**
 * Reports the names of a decision model that start with a FEEL keyword ({@link ValidationReport.Kind#INVALID_NAME}): DMN
 * 1.5, 10.3.1.4, "A name start (grammar rule 26) SHALL NOT be a literal terminal symbol." The names are those FEEL reads:
 * of the input data, the decisions, the business knowledge models, the components of the item definitions that type them
 * or that their expressions name, and the entries of the contexts that are a decision's or a business knowledge model's
 * logic, or part of it.
 */
final class GraphNames {

    private final Consumer<Issue> issues;

    private GraphNames(Consumer<Issue> issues) {
        this.issues = issues;
    }

    /** Reports each name of the model that starts with a keyword, in the model's order of elements. */
    static void report(DecisionModel model, Consumer<Issue> issues) {
        var names = new GraphNames(issues);
        model.inputData().forEach(input -> names.check("input data", input.name(), ""));
        for (var decision : model.decisions()) {
            names.check("decision", decision.name(), "");
            names.contextEntries(decision.logic(), "decision '" + decision.name() + "'");
        }
        for (var knowledge : model.knowledgeModels()) {
            names.check("business knowledge model", knowledge.name(), "");
            names.contextEntries(knowledge.logic(), "business knowledge model '" + knowledge.name() + "'");
        }
        // the components of the types the model's elements are of, and its expressions name; one that several types hold,
        // as an item definition another one names, is reported once
        var components = new LinkedHashSet<String>();
        model.inputData().forEach(input -> components(input.type(), components));
        model.decisions().forEach(decision -> components(decision.logic().type(), components));
        model.knowledgeModels().forEach(knowledge -> components(knowledge.logic().type(), components));
        model.types().values().forEach(type -> components(type, components));
        components.forEach(component -> names.check("item definition component", component, ""));
    }

    /**
     * Reports the name if it starts with a keyword.
     *
     * @param element what the name is of, as the detail gives it before the name: {@code input data}
     * @param where   what the detail gives after the name, such as the decision a context entry is in; empty for nothing
     */
    private void check(String element, String name, String where) {
        var keyword = FeelExpression.keywordStart(name);
        if (keyword != null) {
            issues.accept(ValidationReport.keywordName(element + " '" + name + "'" + where, keyword));
        }
    }

    /**
     * The names of the components of a type's contexts, however deep, walked on a stack of its own, not the thread's, as
     * a model built in code may nest types beyond what the reader takes.
     */
    private static void components(FeelType root, Set<String> names) {
        var pending = new ArrayDeque<FeelType>();
        pending.push(root);
        while (!pending.isEmpty()) {
            switch (pending.pop()) {
                case FeelType.Context(var components) -> components.forEach((name, component) -> {
                    names.add(name);
                    pending.push(component);
                });
                case FeelType.ListOf(var element) -> pending.push(element);
                default -> {
                    // no components
                }
            }
        }
    }

    /**
     * Checks the entries of the contexts in a piece of logic, however deep, in the order they are written, on a stack of
     * its own, not the thread's, as a model built in code may nest boxed expressions beyond what the reader takes.
     */
    private void contextEntries(DecisionLogic root, String owner) {
        var pending = new ArrayDeque<DecisionLogic>();
        pending.push(root);
        while (!pending.isEmpty()) {
            var parts = new ArrayList<DecisionLogic>();
            switch (pending.pop()) {
                case DecisionLogic.Context context -> {
                    for (var entry : context.entries()) {
                        check("context entry", entry.name(), " of " + owner);
                        parts.add(entry.value());
                    }
                    var result = context.result();
                    if (result != null) {
                        parts.add(result);
                    }
                }
                case DecisionLogic.Invocation invocation -> invocation.bindings().forEach(binding -> {
                    var value = binding.value();
                    if (value != null) {
                        parts.add(value);
                    }
                });
                case DecisionLogic.FunctionDefinition function -> parts.add(function.body());
                case DecisionLogic.Relation relation -> relation.rows().forEach(parts::addAll);
                case DecisionLogic.BoxedList list -> parts.addAll(list.elements());
                case DecisionLogic.Conditional conditional -> parts.addAll(List.of(conditional.condition(), conditional.then(),
                        conditional.otherwise()));
                case DecisionLogic.Iteration iteration -> parts.addAll(List.of(iteration.domain(), iteration.body()));
                case DecisionLogic.Filter filter -> parts.addAll(List.of(filter.list(), filter.match()));
                default -> {
                    // a decision table, a literal expression or no logic, which name nothing
                }
            }
            // the first part on top, so that the entries are checked in the order they are written
            for (int i = parts.size() - 1; i >= 0; i--) {
                pending.push(parts.get(i));
            }
        }
    }
}
