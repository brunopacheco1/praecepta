/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.dmn;

import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.AGGREGATION;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.COUNT;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.DECISION;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.DEFAULT_OUTPUT_ENTRY;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.INPUT_DATA;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.LABEL;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.OUTPUT_ENTRY;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.TYPE_REF;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.children;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.descendants;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.nameOr;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.nonBlankText;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.textOf;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.variableTypeRef;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.w3c.dom.Element;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable.InputColumn;
import io.github.brunopacheco1.praecepta.engine.dmn.ItemDefinitions.Type;
import io.github.brunopacheco1.praecepta.engine.dmn.TableReader.TableScope;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.feel.ExpressionSyntaxException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/**
 * Holds the types of a model's input data and decisions, as declared, by name, and reads from them the types of the
 * input expressions and outputs that declare none, in the decision tables of the model.
 */
final class ModelTypes {

    private final Map<String, FeelType> types = new HashMap<>();

    /** Declares the type of an input data or a decision; the first one declared for a name stays. */
    void declare(String name, FeelType type) {
        types.putIfAbsent(name, type);
    }

    /**
     * The declared types of a file's input data and decisions, those Praecepta can hold: what a table read alone, of
     * a file that need be no model Praecepta reads, types its columns that compute their value with.
     */
    static ModelTypes of(Element root, ItemDefinitions items) {
        var model = new ModelTypes();
        for (var input : descendants(root, INPUT_DATA)) {
            try {
                model.declare(nameOr(input, "id"), items.feelType(variableTypeRef(input), ""));
            } catch (InvalidDecisionTableException e) {
                // a type Praecepta cannot hold: what reads it is of any type
            }
        }
        for (var decision : descendants(root, DECISION)) {
            model.declare(nameOr(decision, "id"), items.declaredTableType(decision, ""));
        }
        return model;
    }

    /** These types, and those of the names a boxed expression binds, which hide the model's elements of their names. */
    ModelTypes with(Map<String, FeelType> locals) {
        if (locals.isEmpty()) {
            return this;
        }
        var inner = new ModelTypes();
        inner.types.putAll(types);
        inner.types.putAll(locals);
        return inner;
    }

    /**
     * The type of a column whose input expression is an expression, as FEEL types it from the types of the input data
     * and decisions it reads, when that is a simple type or a list of one.
     */
    Optional<Type> expressionType(FeelExpression expression) {
        return switch (expression.type(types::get)) {
            case FeelType.Simple(var simple) -> Optional.of(new Type(simple, null, false));
            case FeelType.ListOf(FeelType.Simple(var simple)) -> Optional.of(new Type(simple, null, true));
            default -> Optional.empty();
        };
    }

    /**
     * The type of a column that declares none, from what it reads: the input data or decision of its name, or of its
     * longest part before a dot, at the path the rest names, when that is a simple type or a list of one.
     */
    Optional<Type> columnType(String column) {
        var element = DecisionModel.elementOf(column, types::containsKey);
        var type = element == null ? null : types.get(element);
        if (element != null && element.length() < column.length()) {
            type = typeAt(type, column.substring(element.length() + 1), false);
        }
        return switch (type) {
            case FeelType.Simple(var simple) -> Optional.of(new Type(simple, null, false));
            case FeelType.ListOf(FeelType.Simple(var simple)) -> Optional.of(new Type(simple, null, true));
            case null, default -> Optional.empty();
        };
    }

    /** The declared type of an input data, a decision or a name a boxed expression binds; null if none of that name is known. */
    @Nullable FeelType type(String name) {
        return types.get(name);
    }

    /** Whether a path reads components that the type declares, all along it; not some that a value of any type may have. */
    static boolean declaresPath(@Nullable FeelType type, String path) {
        return typeAt(type, path, true) != null;
    }

    /**
     * The type of what a path reads in a value of the type; null if nothing is known of it.
     *
     * @param declared whether to take only components that the types declare
     */
    static @Nullable FeelType typeAt(@Nullable FeelType type, String path, boolean declared) {
        var at = type;
        for (var component : path.split("\\.")) {
            var holder = at instanceof FeelType.ListOf(var item) ? item : at;
            at = at == null || declared && !(holder instanceof FeelType.Context) ? null : at.component(component);
        }
        return at;
    }

    /**
     * A table's rules, as written, with its inputs, those that hold lists, and the names in scope, for typing its output
     * entries.
     */
    record Entries(List<Element> rules, List<InputColumn> inputs, Set<String> lists, TableScope scope) {

        /** The type of a name an entry reads: a column's, else an input data's or a decision's; null if unknown. */
        @Nullable FeelType type(String name, Map<String, FeelType> model) {
            for (var input : inputs) {
                if (input.name().equals(name)) {
                    return lists.contains(name) ? FeelType.listOf(input.type()) : FeelType.of(input.type());
                }
            }
            return model.get(name);
        }
    }

    /**
     * The type of an output.
     *
     * @param type  its column type: its own if it is {@code typed}, else that of its list's elements, or null for one that
     *              its output values may give
     * @param typed whether a column type holds its values
     * @param value the type its values are bound to where no column type holds them, null for none
     */
    record OutputType(@Nullable ColumnType type, boolean typed, @Nullable FeelType value) {

        static OutputType typed(ColumnType type) {
            return new OutputType(type, true, null);
        }

        /** One that holds values of a type no column type holds: a list, whose elements may be of one, a context... */
        static OutputType of(FeelType value) {
            return new OutputType(elementOf(value), false, value);
        }

        /** One whose entries each give a value of their own type. */
        static final OutputType UNTYPED = new OutputType(null, false, null);

        /** The type of a list's elements where a column type holds it. */
        private static @Nullable ColumnType elementOf(FeelType type) {
            return type instanceof FeelType.ListOf(FeelType.Simple(var simple)) ? simple : null;
        }
    }

    /**
     * An output clause of a table of the model.
     *
     * @param decision the decision whose variable types the table's value, or what holds the table in a boxed expression
     * @param index    its position among the table's outputs
     * @param several  whether the table has several outputs, whose values are the components of its own
     * @param ranked   whether the table's hit policy ranks the output by its output values
     * @param one      whether the table gives one rule's output: a single-hit policy, or an aggregation
     */
    record Output(Element decision, Element table, Element clause, int index, boolean several, boolean ranked, boolean one) {

        boolean aggregated() {
            return !table.getAttribute(AGGREGATION).isBlank();
        }

        boolean counted() {
            return COUNT.equalsIgnoreCase(table.getAttribute(AGGREGATION).strip());
        }
    }

    /**
     * The type of an output: the one its clause declares, else the one its decision gives it ({@link #decisionType}), else
     * that of its literal entries ({@link #literalType}), else the one type its entries give, as FEEL types them
     * ({@link #entriesType}). Where they give several, or one Praecepta's columns do not hold (a list, a context), each
     * entry gives a value of its own type (DMN 1.5, 10.3.2.10, step 3c). A clause of type {@code Any} says nothing of
     * them and is read as one that declares none, but that its entries are never text because of its default or its output
     * values. A COUNT's output, which says nothing of its value, is a string.
     *
     * @param where the output, as errors name it
     */
    OutputType outputType(Output output, Entries entries, ItemDefinitions items, String where) {
        var typeRef = output.clause().getAttribute(TYPE_REF);
        var declared = typeRef.isBlank() ? FeelType.ANY : items.clauseType(typeRef, where);
        if (declared instanceof FeelType.Simple(var simple)) {
            return OutputType.typed(simple);
        }
        if (!(declared instanceof FeelType.Any)) {
            return OutputType.of(declared);
        }
        var given = output.counted() && !output.several() ? null : decisionType(output, items);
        if (given instanceof FeelType.Simple(var simple)) {
            return OutputType.typed(simple);
        }
        var texts = entryTexts(entries.rules(), output.index(), output.clause());
        var byDecision = given == null || given instanceof FeelType.Any ? null : typeWithin(given, output, texts, entries);
        if (byDecision != null) {
            return byDecision;
        }
        var shared = literalType(texts).or(() -> output.counted() ? Optional.of(ColumnType.STRING) : entriesType(texts, entries));
        if (shared.isPresent()) {
            return OutputType.typed(shared.get());
        }
        return typeRef.isBlank() && isKeptAsText(output, texts, entries) ? OutputType.typed(ColumnType.STRING) : OutputType.UNTYPED;
    }

    /** Whether the entries of an output whose clause declares no type are text because of its default or its output values. */
    private boolean isKeptAsText(Output output, List<@Nullable String> texts, Entries entries) {
        return (hasText(output.clause(), "outputValues") || hasText(output.clause(), DEFAULT_OUTPUT_ENTRY))
                && (output.ranked() || output.aggregated() || types(texts, entries).allMatch(ModelTypes::isSingle));
    }

    private static boolean hasText(Element clause, String child) {
        return nonBlankText(clause, child) != null;
    }

    /**
     * The type of an output that declares none, as its decision gives it: for a single output, the type of the decision's
     * variable, or of its elements where the table gives several results, or combines them; for several, the type of the
     * variable's component of the output's name, or of its elements' component. Null where the decision gives it none
     * Praecepta can hold.
     */
    private static @Nullable FeelType decisionType(Output output, ItemDefinitions items) {
        // the decision's variable types the table's value (DMN 1.5, 10.3.2.9.4); the table's own typeRef only where the
        // variable declares none, as 7.3.1 requires them to be the same
        var typeRef = variableTypeRef(output.decision());
        if (typeRef.isBlank()) {
            typeRef = output.table().getAttribute(TYPE_REF);
        }
        FeelType declared;
        try {
            declared = items.feelType(typeRef, "");
        } catch (InvalidDecisionTableException e) {
            return null;
        }
        if (output.several()) {
            return (declared instanceof FeelType.ListOf(var element) ? element : declared).component(nameOr(output.clause(), LABEL));
        }
        boolean oneRules = output.one() && !output.aggregated();
        return !oneRules && declared instanceof FeelType.ListOf(FeelType.Simple single) ? single : declared;
    }

    /**
     * The type of an output whose decision gives it {@code value}, a type no column type holds: that type, which each
     * entry's value is bound to, but where its entries are single values that the decision's own binding takes as they are:
     * <ol>
     * <li>those of a table's one output that is a list, each bound to the decision as a list of one, are typed by the
     * list's elements;</li>
     * <li>those of a table with several results, the list of which is bound to the decision as a whole, or that combines
     * them, by what the entries give: null here;</li>
     * <li>those of one simple type, where the output is no list of a simple type, by that type: the decision's value does
     * not conform to its own type, or is a list of them.</li>
     * </ol>
     */
    private @Nullable OutputType typeWithin(FeelType value, Output output, List<@Nullable String> texts, Entries entries) {
        var element = OutputType.elementOf(value);
        if ((!output.several() || output.ranked()) && element != null && types(texts, entries).allMatch(FeelType.Simple.class::isInstance)) {
            return OutputType.typed(element);
        }
        if (!output.several() && (!output.one() || output.aggregated())) {
            return null;
        }
        if (element == null && !(output.several() && value instanceof FeelType.ListOf)) {
            var shared = literalType(texts).or(() -> entriesType(texts, entries));
            if (shared.isPresent()) {
                return OutputType.typed(shared.get());
            }
        }
        return OutputType.of(value);
    }

    /** Whether values of a type may be single ones, as a column holds them: of a simple type, or of any. */
    private static boolean isSingle(FeelType type) {
        return type instanceof FeelType.Simple || type instanceof FeelType.Any;
    }

    /**
     * The one simple type an output's entries and default give, each as FEEL types it from the types of the table's
     * inputs and of the model's input data and decisions ({@code a + 1} is a number where {@code a} is one); empty
     * where they give several, or another type, or one that only their values tell.
     */
    private Optional<ColumnType> entriesType(List<@Nullable String> texts, Entries entries) {
        var found = types(texts, entries).distinct().toList();
        return found.size() == 1 && found.getFirst() instanceof FeelType.Simple(var simple) ? Optional.of(simple) : Optional.empty();
    }

    /** The type each entry gives ({@link #entryType}), but for those that say nothing of it. */
    private Stream<FeelType> types(List<@Nullable String> texts, Entries entries) {
        return texts.stream().filter(Objects::nonNull).map(text -> entryType(text.strip(), entries)).filter(Objects::nonNull);
    }

    /**
     * The texts of an output's entries, in rule order, then of its default, if it has one; null for a rule that lacks
     * the entry, which is reported when the rule is read.
     *
     * @param index the output's position among the table's outputs
     */
    private static List<@Nullable String> entryTexts(List<Element> rules, int index, Element output) {
        var texts = new ArrayList<@Nullable String>();
        for (var rule : rules) {
            var entries = children(rule, OUTPUT_ENTRY);
            texts.add(index < entries.size() ? textOf(entries.get(index)) : null);
        }
        var defaultEntry = nonBlankText(output, DEFAULT_OUTPUT_ENTRY);
        if (defaultEntry != null) {
            texts.add(defaultEntry);
        }
        return texts;
    }

    /** An entry's type: a literal's, else its expression's; null for a {@code null} or blank entry, and one that is no FEEL. */
    private @Nullable FeelType entryType(String text, Entries entries) {
        if (Literals.isNullEntry(text, ColumnType.STRING)) {
            return null;
        }
        var literal = Literals.typeOf(text);
        if (literal.isPresent()) {
            return FeelType.of(literal.get());
        }
        try {
            var type = FeelExpression.parse(text, entries.scope().get()).type(name -> entries.type(name, types));
            return type instanceof FeelType.Null ? null : type;
        } catch (ExpressionSyntaxException e) {
            return null; // reported when the rule is read
        }
    }

    /**
     * The type of an output from its entries, for a table of a model whose output declares no type: the type of its
     * literal output entries and default, when all of them that are not {@code null} are literals of one type (a quoted
     * string, or an unquoted number, boolean, date, time or date and time, as FEEL reads {@code 10} as the number 10);
     * empty when one names an input or computes a value, or they differ.
     */
    private static Optional<ColumnType> literalType(List<@Nullable String> texts) {
        var found = new HashSet<ColumnType>();
        for (var text : texts) {
            if (text == null) {
                return Optional.empty();
            }
            var literal = text.strip();
            if (Literals.isNullEntry(literal, ColumnType.STRING)) {
                continue;
            }
            var type = Literals.typeOf(literal);
            if (type.isEmpty()) {
                return Optional.empty();
            }
            found.add(type.get());
        }
        return found.size() == 1 ? Optional.of(found.iterator().next()) : Optional.empty();
    }
}
