/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.dmn;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.feel.CellParser;
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;

/**
 * The names a model declares where a decision table is: its input data and decisions, those of the models it imports, and
 * what the boxed expression around the table binds. They decide whether words with FEEL's {@code and}, {@code or},
 * {@code in} or {@code between} among them are a name or an expression (DMN 1.5, 10.3.1.2 and 10.3.2.11;
 * docs/DMN-CONFORMANCE.md, case 48), for a table's input expressions and for its cells.
 *
 * <p>This is the one place that decides it. Everything after the reader knows a column, or a name a cell compares with, by
 * its text alone ({@link CellParser#isName(String)}), so words that are an expression are given to it in parentheses, which
 * no name has and which do not change their value.
 */
final class DeclaredNames {

    /** The operators a name may hold as words of its own; {@link CellParser#isName(String)} knows the other keywords. */
    private static final List<String> OPERATORS = List.of(" and ", " or ", " in ", " between ");

    private final ItemDefinitions types;
    private final @Nullable ModelTypes model;
    private final Set<String> locals;
    private final String table;
    private FeelExpression.@Nullable Scope scope;

    /**
     * @param model  the types of the model's input data and decisions, and of {@code locals}; null for a table read alone
     * @param locals the names the enclosing constructs of a boxed expression bind
     * @param table  the table's name: its decision's, which it does not read
     */
    DeclaredNames(ItemDefinitions types, @Nullable ModelTypes model, Set<String> locals, String table) {
        this.types = types;
        this.model = model;
        this.locals = locals;
        this.table = table;
    }

    /** The names, in scope for an input expression; indexed once. */
    FeelExpression.Scope scope() {
        if (scope == null) {
            if (locals.isEmpty()) {
                scope = types.expressionScope();
            } else {
                var names = new LinkedHashSet<>(types.readableNames());
                names.addAll(locals);
                scope = FeelExpression.scope(names, Map.of());
            }
        }
        return scope;
    }

    /** What an input expression reads: its text, in parentheses where it is an expression though its words could be a name. */
    String read(String text) {
        return isExpression(text) ? "(" + text + ")" : text;
    }

    /**
     * Whether words that could be a name are an expression: where the model declares the first name FEEL reads in them, and
     * neither an element of that name nor a component of its type has the whole for its name.
     */
    boolean isExpression(String text) {
        return CellParser.isName(text) && OPERATORS.stream().anyMatch(text::contains) && !isComponent(text)
                && !CellParser.isName(text, scope(), this::isDeclared);
    }

    private boolean isDeclared(String name) {
        return locals.contains(name) || types.readableNames().contains(name) && (!name.equals(table) || types.isInputData(name));
    }

    /** Whether the text is an element's name and a path its type declares, as {@code period.days in weekend} may be. */
    private boolean isComponent(String text) {
        return (model == null ? types.modelTypes() : model).declaresPath(text) || types.importDeclaresPath(text);
    }
}
