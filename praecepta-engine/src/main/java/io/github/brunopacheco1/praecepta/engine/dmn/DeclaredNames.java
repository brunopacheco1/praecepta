/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.dmn;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.feel.CellParser;
import io.github.brunopacheco1.praecepta.engine.feel.ExpressionSyntaxException;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/**
 * The names a decision's or a business knowledge model's logic may read, at one place in it, with their types: its
 * requirements, and what the boxed expression around that place binds. They decide whether words with FEEL's {@code and},
 * {@code or}, {@code in} or {@code between} among them are a name or an expression (DMN 1.5, 10.3.1.2 and 10.3.2.11;
 * docs/DMN-CONFORMANCE.md, case 50), for a table's input expressions and for its cells.
 *
 * <p>This is the one place that decides it. Everything after the reader knows a column, or a name a cell compares with, by
 * its text alone ({@link CellParser#isName(String)}), so words that are an expression are given to it in parentheses, which
 * no name has and which do not change their value.
 */
final class DeclaredNames {

    /** An operator a name may hold as a word after its first; {@link CellParser#isName(String)} knows the other keywords. */
    private static final Pattern OPERATOR = Pattern.compile("[ .](and|or|in|between)(?![^ .])");

    private final ItemDefinitions types;
    private final @Nullable ModelTypes elements;
    private final String own;
    private final Collection<String> required;
    private final Map<String, FeelType> locals;
    private final @Nullable ExternalFunctions functions;
    private @Nullable ModelTypes model;
    private @Nullable Set<String> names;
    private FeelExpression.@Nullable Scope scope;

    private DeclaredNames(ItemDefinitions types, @Nullable ModelTypes elements, String own, Collection<String> required,
            Map<String, FeelType> locals, @Nullable ExternalFunctions functions) {
        this.types = types;
        this.elements = elements;
        this.own = own.strip();
        this.required = required;
        this.locals = locals;
        this.functions = functions;
    }

    /**
     * The names of a decision or a business knowledge model of a model.
     *
     * @param elements  the types of the model's input data and decisions
     * @param own       a decision's name, which it does not read; empty for a business knowledge model, which may invoke itself
     * @param required  the names of what it requires; for a business knowledge model, its own beside them
     * @param functions the Java functions its logic may call; null for no list
     */
    static DeclaredNames of(ItemDefinitions types, ModelTypes elements, String own, Collection<String> required,
            @Nullable ExternalFunctions functions) {
        return new DeclaredNames(types, elements, own, required, Map.of(), functions);
    }

    /** The names of a table read alone: every element of its file, as it knows no requirements, and no Java function. */
    static DeclaredNames alone(ItemDefinitions types) {
        return new DeclaredNames(types, null, "", List.of(), Map.of(), null);
    }

    /** These names within a construct that binds {@code local}, of {@code type}. */
    DeclaredNames with(String local, FeelType type) {
        var inner = new LinkedHashMap<>(locals);
        inner.put(local, type);
        return new DeclaredNames(types, elements, own, required, inner, functions);
    }

    /** The item definitions of the model. */
    ItemDefinitions types() {
        return types;
    }

    /**
     * The Java functions that the boxed and literal expressions of the logic may call, an empty list for none; null where the
     * application gives no list, and a function in Java is rejected. They are never in the {@link #scope}: a table's own
     * text, its input expressions and cells, defines none, whatever the list.
     */
    @Nullable ExternalFunctions functions() {
        return functions;
    }

    /** The types of the model's input data and decisions, and of what the constructs around bind; null for a table read alone. */
    @Nullable ModelTypes model() {
        if (model == null && elements != null) {
            model = elements.with(locals);
        }
        return model;
    }

    /**
     * The names in scope: what it requires, and what the constructs around bind. A decision that states no requirement may
     * read every element of the file but itself: a table read alone is given what it reads, and a graph reports it.
     */
    Set<String> names() {
        if (names == null) {
            names = new LinkedHashSet<>();
            (required.isEmpty() ? types.readableNames() : required).forEach(name -> names.add(name.strip()));
            names.remove(own);
            names.addAll(locals.keySet());
        }
        return names;
    }

    /** The {@link #names} in scope for an input expression; indexed once. */
    FeelExpression.Scope scope() {
        if (scope == null) {
            scope = FeelExpression.scope(names(), Map.of());
        }
        return scope;
    }

    /**
     * What an input expression or a cell reads: its text, in parentheses where it is an expression though its words could be
     * a name.
     *
     * @param where the text, as errors name it before quoting it
     * @throws InvalidDecisionTableException if it is such an expression but FEEL cannot read it
     */
    String read(String text, String where) {
        if (!isExpression(text)) {
            return text;
        }
        try {
            FeelExpression.parse(text, scope());
        } catch (ExpressionSyntaxException e) {
            var hint = text.contains(".") ? "; a component whose name holds 'and', 'or', 'in' or 'between' needs its type declared" : "";
            throw notFeel(text, where, e.getMessage() + hint);
        }
        return "(" + text + ")";
    }

    /** The error of a text that is neither a name nor FEEL. */
    static InvalidDecisionTableException notFeel(String text, String where, @Nullable String reason) {
        return new InvalidDecisionTableException("%s '%s' is neither a name nor a FEEL expression: %s".formatted(where, text, reason));
    }

    /**
     * Whether words that could be a name are an expression: where the first name FEEL reads in them is declared, by the model
     * or by what is around, and neither a name in scope nor a component of that first name's type has the whole for its name.
     * A table read alone, which knows no model, reads them as the name of one input.
     */
    boolean isExpression(String text) {
        return elements != null && CellParser.isName(text) && OPERATOR.matcher(text).find()
                && !CellParser.isName(text, scope(), first -> isDeclared(first) && !isComponent(first, text));
    }

    private boolean isDeclared(String name) {
        return locals.containsKey(name) || types.readableNames().contains(name) && !name.equals(own);
    }

    /** Whether the text is a path into {@code name}'s value that its type declares, as {@code period.days in weekend} may be. */
    private boolean isComponent(String name, String text) {
        return text.startsWith(name + ".") && ModelTypes.declaresPath(type(name), text.substring(name.length() + 1));
    }

    /** The declared type of a name; null if none is known. */
    @Nullable FeelType type(String name) {
        var inModel = model();
        var type = (inModel == null ? types.modelTypes() : inModel).type(name);
        return type == null ? types.importedType(name) : type;
    }

    /**
     * The type of the elements that an iterator's variable or a filter's {@code item} takes, from the list's own declared type,
     * else as FEEL types the list from the declared types of what it reads; any type where neither tells.
     */
    FeelType elementOf(DecisionLogic list) {
        var type = list.type();
        if (type instanceof FeelType.Any) {
            try {
                type = FeelExpression.compose(list, scope().externalFunctions(functions), site -> ModelReader.NO_TABLE).type(this::type);
            } catch (ExpressionSyntaxException e) {
                return FeelType.ANY; // reported when the whole logic is checked
            }
        }
        return type instanceof FeelType.ListOf(var element) ? element : type; // a filter takes a single value as a list of it
    }
}
