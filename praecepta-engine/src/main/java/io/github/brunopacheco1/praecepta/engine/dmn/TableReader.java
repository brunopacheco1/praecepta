/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.dmn;

import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.AGGREGATION;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.COUNT;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.DECISION;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.DECISION_TABLE;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.DEFAULT_OUTPUT_ENTRY;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.LABEL;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.TYPE_REF;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.checkFeel;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.child;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.children;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.descendants;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.feelText;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.nameOr;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.textOf;
import static io.github.brunopacheco1.praecepta.engine.dmn.DmnXml.variableTypeRef;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.w3c.dom.Element;

import io.github.brunopacheco1.praecepta.engine.beans.AggregationOperator;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable.InputColumn;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable.OutputColumn;
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy;
import io.github.brunopacheco1.praecepta.engine.dmn.ItemDefinitions.Type;
import io.github.brunopacheco1.praecepta.engine.dmn.Literals.LiteralOutput;
import io.github.brunopacheco1.praecepta.engine.dmn.ModelTypes.Entries;
import io.github.brunopacheco1.praecepta.engine.dmn.ModelTypes.Output;
import io.github.brunopacheco1.praecepta.engine.dmn.ModelTypes.OutputType;
import io.github.brunopacheco1.praecepta.engine.dmn.RuleReader.Columns;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.exceptions.UnsupportedFeatureException;
import io.github.brunopacheco1.praecepta.engine.feel.CellParser;
import io.github.brunopacheco1.praecepta.engine.feel.CellSyntaxException;
import io.github.brunopacheco1.praecepta.engine.feel.ExpressionSyntaxException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;
import io.github.brunopacheco1.praecepta.engine.feel.FeelLiterals;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;
import io.github.brunopacheco1.praecepta.engine.feel.FeelUnaryTests;
import io.github.brunopacheco1.praecepta.engine.feel.YearsAndMonths;
import io.github.brunopacheco1.praecepta.engine.feel.ZonedTime;

/**
 * Reads one decision table: its hit policy and aggregation, its input columns and its output columns, with their types,
 * value lists and default values. {@link RuleReader} reads its rules.
 */
final class TableReader {

    /** The namespace of Camunda Modeler's own attributes, written {@code camunda:}. */
    private static final String CAMUNDA = "http://camunda.org/schema/1.0/dmn";

    private TableReader() {
    }

    /** The model's decisions whose logic is a decision table, in document order. */
    static List<Element> decisionsWithTables(Element root) {
        return descendants(root, DECISION).stream().filter(decision -> child(decision, DECISION_TABLE) != null).toList();
    }

    /** The named decision, or the model's only decision with a table if no name is given. */
    static Element decisionToRead(Element root, @Nullable String decisionName) {
        var decisions = decisionsWithTables(root);
        var names = decisions.stream().map(decision -> decision.getAttribute("name")).toList();
        if (decisionName != null) {
            int at = names.indexOf(decisionName);
            if (at < 0) {
                throw new InvalidDecisionTableException("DMN model has no decision table named '%s'; it has %s".formatted(decisionName, names));
            }
            return decisions.get(at);
        }
        if (decisions.size() != 1) {
            throw new InvalidDecisionTableException(decisions.isEmpty()
                    ? "DMN model has no decision table"
                    : "DMN model has %d decision tables %s; name the one to read".formatted(decisions.size(), names));
        }
        return decisions.getFirst();
    }

    /**
     * The decision table of a decision, named after it, with the {@code typeRef} its {@code decisionTable} element declares
     * where it names another type than the decision's variable (DMN 1.5, 7.3.1, {@link ItemDefinitions#typeRefConflict}),
     * which the table's validation report has, whether it is read alone or as part of a model.
     *
     * @param model the types of the model's input data and decisions, which type the columns and outputs that declare
     *              none, when the table is read as part of a model; null when it is read alone
     */
    static DecisionTable decisionTable(Element decision, ItemDefinitions types, @Nullable ModelTypes model) {
        var name = nameOr(decision, "id");
        var where = decisionWhere(name);
        var element = Objects.requireNonNull(child(decision, DECISION_TABLE), "a decision read as a table has one");
        var table = decisionTable(decision, element, name, where, types, model, Set.of());
        var conflict = types.typeRefConflict(decision, element, where);
        return conflict == null ? table : new DecisionTable(table.name(), table.hitPolicy(), table.aggregation(), table.inputs(),
                table.outputs(), table.rules(), table.feelCells(), table.listInputs(), conflict);
    }

    /**
     * A decision table, a child of {@code decision}: a decision, or what holds a table within a boxed expression (a
     * context entry, whose variable types it as a decision's does, a function definition, or a list or relation, which
     * may hold several tables).
     *
     * @param table  the table to read: its holder may hold others
     * @param name   the table's name, its single unnamed output's
     * @param locals the names the enclosing constructs of a boxed expression bind, which its FEEL may read beside the
     *               model's input data and decisions
     */
    static DecisionTable decisionTable(Element decision, Element table, String name, String where, ItemDefinitions types,
            @Nullable ModelTypes model, Set<String> locals) {
        var hitPolicy = hitPolicy(table.getAttribute("hitPolicy"), where);
        var aggregation = aggregation(table.getAttribute(AGGREGATION), where);

        var lists = new HashSet<String>();
        var names = new DeclaredNames(types, model, locals, name);
        var inputs = inputColumns(children(table, "input"), types, model, names, lists, where);
        var outputElements = children(table, "output");
        if (outputElements.isEmpty()) {
            throw new InvalidDecisionTableException(where + ": the decision table has no output");
        }
        // a table read alone has no model, whose item definitions its FEEL could name
        var scope = new TableScope(types, inputs, model != null, locals, names);
        // a single unnamed output is the decision's result, named after the decision, and typed by it
        var single = outputElements.size() == 1;
        var unnamedOutput = single ? name : "";
        var ruleElements = children(table, "rule");
        var resultType = single ? resultType(decision, table, hitPolicy, aggregation, types, where) : ColumnType.STRING;
        boolean ranked = hitPolicy == HitPolicy.PRIORITY || hitPolicy == HitPolicy.OUTPUT_ORDER;
        boolean one = hitPolicy.isSingleHit() || aggregation != null;
        var outputs = new ArrayList<OutputColumn>();
        for (int o = 0; o < outputElements.size(); o++) {
            var element = outputElements.get(o);
            var column = outputName(element, unnamedOutput, where);
            var outputWhere = outputWhere(where, column);
            var output = new Output(decision, table, element, o, !single, ranked, one);
            var type = model == null ? aloneType(element, resultType, types, outputWhere)
                    : model.outputType(output, new Entries(ruleElements, inputs, lists, scope), types, outputWhere);
            outputs.add(outputColumn(output, column, type, scope, outputWhere));
        }

        var root = table.getOwnerDocument().getDocumentElement();
        var rules = RuleReader.rules(ruleElements, new Columns(inputs, outputs, lists, scope), root, types, where);
        return new DecisionTable(name, hitPolicy, aggregation, inputs, outputs, rules, true, lists);
    }

    /**
     * The names in scope for a table's entries: those of the model's input data and decisions, and of the table's inputs
     * that are names, found and indexed when an entry first needs them, so a table whose entries are all literals and
     * simple tests reads no names.
     */
    static final class TableScope {
        private final ItemDefinitions types;
        private final List<InputColumn> inputs;
        /** Whether the table is read as part of a model, whose item definitions its FEEL may name. */
        private final boolean model;
        /** The names a boxed expression around the table binds. */
        private final Set<String> locals;
        /** What the model declares here, which tells a name in a cell from an expression. */
        private final DeclaredNames declared;
        private FeelExpression.@Nullable Scope scope;

        TableScope(ItemDefinitions types, List<InputColumn> inputs, boolean model, Set<String> locals, DeclaredNames declared) {
            this.types = types;
            this.inputs = inputs;
            this.model = model;
            this.locals = locals;
            this.declared = declared;
        }

        DeclaredNames declared() {
            return declared;
        }

        FeelExpression.Scope get() {
            if (scope == null) {
                var names = new LinkedHashSet<>(types.elementNames());
                names.addAll(locals);
                // a column that is an expression is no name: its text would read as itself
                inputs.stream().filter(input -> CellParser.isName(input.name())).forEach(input -> names.add(input.name()));
                scope = FeelExpression.scope(names, model ? types.all() : Map.of());
            }
            return scope;
        }
    }

    private static HitPolicy hitPolicy(String value, String where) {
        if (value.isBlank()) {
            return HitPolicy.UNIQUE; // the DMN default
        }
        try {
            return HitPolicy.valueOf(value.strip().toUpperCase(Locale.ROOT).replace(' ', '_'));
        } catch (IllegalArgumentException e) {
            throw new InvalidDecisionTableException("%s: unknown hit policy '%s'".formatted(where, value));
        }
    }

    private static @Nullable AggregationOperator aggregation(String value, String where) {
        if (value.isBlank()) {
            return null;
        }
        return switch (value.strip().toUpperCase(Locale.ROOT)) {
            case "SUM" -> AggregationOperator.SUM;
            case "MIN" -> AggregationOperator.MIN;
            case "MAX" -> AggregationOperator.MAX;
            case COUNT -> AggregationOperator.COUNT;
            default -> throw new InvalidDecisionTableException(
                    "%s: aggregation '%s' is not supported (SUM, MIN, MAX and COUNT are)".formatted(where, value));
        };
    }

    /**
     * The table's columns, those that hold lists added to {@code lists}. A column is named by what it reads, and each has
     * its own cells, so one that reads what an earlier one does is named by that expression in parentheses, which has the
     * same value: {@code (x)} beside {@code x} (docs/DMN-CONFORMANCE.md, case 46). So is one whose words are an expression
     * though they could be a name ({@link DeclaredNames}).
     *
     * @throws InvalidDecisionTableException if two columns read one input as values of two types
     */
    private static List<InputColumn> inputColumns(List<Element> elements, ItemDefinitions types, @Nullable ModelTypes model,
            DeclaredNames names, Set<String> lists, String where) {
        var read = new ArrayList<String>();
        for (var element : elements) {
            read.add(columnRead(element, types, model, names, where, read.size() + 1));
        }
        var taken = new HashSet<>(read);
        var inputs = new ArrayList<InputColumn>();
        for (int i = 0; i < elements.size(); i++) {
            var name = read.get(i);
            int first = read.indexOf(name);
            var columnLists = new HashSet<String>();
            var column = inputColumn(elements.get(i), name, declaredType(elements, read, name), types, model, names, columnLists, where);
            if (first < i) {
                var other = inputs.get(first);
                if (other.type() != column.type() || lists.contains(name) == columnLists.isEmpty()) {
                    throw new InvalidDecisionTableException("%s: inputs %d and %d read it as a %s and as a %s; one value is of one type"
                            .formatted(inputWhere(where, name), first + 1, i + 1, typeOf(other.type(), lists.contains(name)),
                                    typeOf(column.type(), !columnLists.isEmpty())));
                }
                while (!taken.add(name)) {
                    name = name.contains("//") ? "(" + name + "\n)" : "(" + name + ")"; // a comment ends with its line
                }
                column = new InputColumn(name, column.type(), column.allowedValues());
            }
            if (!columnLists.isEmpty()) {
                lists.add(name);
            }
            inputs.add(column);
        }
        return inputs;
    }

    /** The type some input that reads a value declares for it, which is that of those that declare none; empty if none does. */
    private static String declaredType(List<Element> elements, List<String> read, String name) {
        for (int i = 0; i < elements.size(); i++) {
            var typeRef = read.get(i).equals(name) ? typeRef(elements.get(i)) : "";
            if (!typeRef.isBlank()) {
                return typeRef;
            }
        }
        return "";
    }

    private static String typeRef(Element input) {
        var expression = child(input, "inputExpression");
        return expression == null ? "" : expression.getAttribute(TYPE_REF);
    }

    private static String typeOf(ColumnType type, boolean list) {
        return (list ? FeelType.listOf(type) : FeelType.of(type)).feelName();
    }

    /** What an input reads, as FEEL: its input expression, or, where it has none, what {@link #unwrittenInput} gives. */
    private static String columnRead(Element input, ItemDefinitions types, @Nullable ModelTypes model, DeclaredNames names, String where,
            int number) {
        var expression = child(input, "inputExpression");
        var text = expression == null ? "" : textOf(expression).strip();
        if (expression == null || text.isEmpty()) {
            return unwrittenInput(input, types, model, names, where, number);
        }
        checkFeel(expression, "input expression is", inputWhere(where, text));
        return names.read(text);
    }

    /**
     * A column; one whose type is a collection is added to {@code lists}, and its allowed values (those of
     * its item type) apply to the list's elements. Its input expression is its name: a name of an input variable, or
     * any FEEL expression ({@code Age * 12}), whose value the engine computes from the inputs it reads, typed, where it
     * declares no type, as FEEL types it in a model; the names of the model's input data and decisions are in scope for
     * it.
     *
     * @param column   what it reads ({@link #columnRead})
     * @param declared the type it has where neither it nor the model declares one ({@link #declaredType}); empty for none
     */
    private static InputColumn inputColumn(Element input, String column, String declared, ItemDefinitions types, @Nullable ModelTypes model,
            DeclaredNames names, Set<String> lists, String where) {
        var computed = CellParser.isName(column) ? null : inputExpression(column, names.scope(), where);
        var typeRef = typeRef(input);
        var type = typeRef.isBlank()
                ? untypedColumnType(column, computed, model, types).orElseGet(() -> types.resolve(declared, inputWhere(where, column)))
                : types.resolve(typeRef, inputWhere(where, column));
        var values = feelText(input, "inputValues", "input values are", inputWhere(where, column));
        if (type.list()) {
            if (values != null) {
                throw new InvalidDecisionTableException(("%s, input '%s': input values of a list are not supported; "
                        + "declare the allowed values of its items in their item definition").formatted(where, column));
            }
            lists.add(column);
        }
        if (values == null) {
            return new InputColumn(column, type.columnType(), type.allowedValues());
        }
        var allowed = values.strip();
        Literals.parseCell(allowed, type.columnType(), where + ", input values of '" + column + "'");
        return new InputColumn(column, type.columnType(), allowed);
    }

    /**
     * What a column whose input expression is empty reads: the variable Camunda Modeler's own attribute names
     * ({@code camunda:inputVariable}), by which Camunda 7 reads such a column, else the input's label. Both are extensions:
     * DMN 1.5 gives every input an expression (docs/DMN-CONFORMANCE.md, case 43).
     *
     * @throws InvalidDecisionTableException if neither names anything, or the variable's name is no FEEL name, which would
     *                                       read as an expression ({@code my-var} as a subtraction), nor, in a model, that
     *                                       of an input data or a decision, which FEEL then reads by it
     */
    private static String unwrittenInput(Element input, ItemDefinitions types, @Nullable ModelTypes model, DeclaredNames names, String where,
            int number) {
        var variable = input.getAttributeNS(CAMUNDA, "inputVariable").strip();
        if (!variable.isEmpty() && !CellParser.isName(variable) && (model == null || !types.elementNames().contains(variable))) {
            throw new InvalidDecisionTableException(("%s: input %d has no input expression, and its camunda:inputVariable '%s' is not a name "
                    + "FEEL can read; rename the variable, or write the input expression").formatted(where, number, variable));
        }
        var name = variable.isEmpty() ? names.read(input.getAttribute(LABEL).strip()) : variable;
        if (name.isEmpty()) {
            throw new InvalidDecisionTableException("%s: input %d has no input expression".formatted(where, number));
        }
        return name;
    }

    /**
     * The type of a column whose input expression declares none: in a model, that of what it reads, or of its expression
     * as FEEL types it; in a table read alone, that of an expression, typed from the file's input data and decisions as
     * in a model, and none for a column that names what it reads; empty where nothing gives one.
     *
     * @param computed its input expression, if it is an expression rather than a name; else null
     */
    private static Optional<Type> untypedColumnType(String column, @Nullable FeelExpression computed, @Nullable ModelTypes model,
            ItemDefinitions types) {
        if (model != null) {
            return computed == null ? model.columnType(column) : model.expressionType(computed);
        }
        return computed == null ? Optional.empty()
                : types.modelTypes().expressionType(computed);
    }

    /**
     * An input expression that is not a name: a FEEL expression, checked.
     *
     * @throws UnsupportedFeatureException  if it defines an external function
     * @throws InvalidDecisionTableException if it is not FEEL
     */
    private static FeelExpression inputExpression(String text, FeelExpression.Scope scope, String where) {
        FeelExpression expression;
        try {
            expression = FeelExpression.parse(text, scope);
        } catch (ExpressionSyntaxException e) {
            throw new InvalidDecisionTableException("%s: input expression '%s' is neither a name nor a FEEL expression: %s"
                    .formatted(where, text, e.getMessage()));
        }
        rejectUnsupported(where + ", input expression '" + text + "'", expression.unsupported());
        return expression;
    }

    /** An output's name: its clause's, else its label, else {@code unnamed}, a single output's. */
    private static String outputName(Element output, String unnamed, String where) {
        var named = nameOr(output, LABEL);
        var column = named.isBlank() ? unnamed : named;
        if (column.isBlank()) {
            throw new InvalidDecisionTableException(where + ": every output of a multi-output table needs a name");
        }
        return column;
    }

    /**
     * The type of an output of a table read alone, which holds simple values: the one its clause declares, else a single
     * output's {@link #resultType}, or a string.
     */
    private static OutputType aloneType(Element output, ColumnType untypedAs, ItemDefinitions types, String where) {
        var typeRef = output.getAttribute(TYPE_REF);
        if (typeRef.isBlank()) {
            return OutputType.typed(untypedAs);
        }
        var resolved = types.resolve(typeRef, where);
        if (resolved.list()) {
            throw new InvalidDecisionTableException("%s: type '%s' is a collection, which is not supported for outputs".formatted(where, typeRef));
        }
        return OutputType.typed(resolved.columnType());
    }

    /**
     * An output column: its values and its default, as plain text where a column type holds its values, else its default as
     * a FEEL expression, as its entries are.
     */
    private static OutputColumn outputColumn(Output output, String column, OutputType outputType, TableScope scope, String where) {
        var valueList = feelText(output.clause(), "outputValues", "output values are", where);
        if (!outputType.typed()) {
            checkSingleValues(output, outputType, valueList != null, where);
        }
        var type = outputType.type();
        if (type == null) {
            type = valueList == null ? ColumnType.STRING : valuesType(valueList, where);
        }
        List<String> values = List.of();
        if (valueList != null) {
            values = Literals.parseCell(valueList, type, where + " value list").values()
                    .orElseThrow(() -> new InvalidDecisionTableException(where + ": the output value list must be a list of values"))
                    .stream().map(FeelLiterals::text).toList();
        }
        var defaultValue = outputType.typed() ? defaultValue(output.clause(), type, values, scope, where)
                : untypedDefault(output.clause(), type, outputType.value(), values, scope, where);
        return new OutputColumn(column, type, values, defaultValue == null ? null : defaultValue.text(), defaultValue != null,
                outputType.typed(), outputType.value());
    }

    /**
     * Rejects an output that no column type holds where its table needs single values of one type: a hit policy that ranks
     * the output by its values, and an aggregation, but for COUNT.
     */
    private static void checkSingleValues(Output output, OutputType type, boolean hasValues, String where) {
        var value = type.value();
        String what;
        if (output.ranked() && hasValues) {
            what = output.table().getAttribute("hitPolicy").strip() + " ranks single values by its output values";
        } else if (output.aggregated() && !output.counted() && (value != null || hasValues)) {
            what = output.table().getAttribute(AGGREGATION).strip() + " combines single values";
        } else {
            return;
        }
        throw new InvalidDecisionTableException("%s: %s, but %s".formatted(where, what,
                value == null ? "its entries are of several types" : "its type is a " + value.feelName()));
    }

    /** The type of the output values of an output that has none of its own: the one they all are of. */
    private static ColumnType valuesType(String valueList, String where) {
        for (var type : ColumnType.values()) {
            try {
                if (CellParser.parseFeel(valueList, type).values().isPresent()) {
                    return type;
                }
            } catch (CellSyntaxException e) {
                // not values of this type
            }
        }
        throw new InvalidDecisionTableException(where + ": the output value list must be a list of values of one type");
    }

    /**
     * The type of a single output whose {@code OutputClause} names none, which DMN 1.5 requires of a single output
     * (Table 34: "The OutputClause of a single output decision table SHALL NOT specify a typeRef"): the type of the
     * decision's result, named by the decision's {@code variable}, to whose type its value is bound (10.3.2.9.4), else
     * by the decision table's own {@code typeRef}, which 7.3.1 requires to be the same.
     * That is the output's type, except that a multi-hit table without aggregation results in a list of outputs,
     * whose item type is then the output's, and that COUNT results in the number of outputs, which says nothing of
     * them. Where nothing names a type the output can take (none is given, it is not one Praecepta can hold, or it
     * is a list for a single result or not a list for a list of results), the output is untyped: a string.
     */
    private static ColumnType resultType(Element decision, Element table, HitPolicy hitPolicy, @Nullable AggregationOperator aggregation,
            ItemDefinitions types, String where) {
        if (aggregation == AggregationOperator.COUNT) {
            return ColumnType.STRING;
        }
        var typeRef = variableTypeRef(decision);
        if (typeRef.isBlank()) {
            typeRef = table.getAttribute(TYPE_REF);
        }
        if (typeRef.isBlank()) {
            return ColumnType.STRING;
        }
        boolean listOfOutputs = !hitPolicy.isSingleHit() && aggregation == null;
        return types.typeIfSupported(typeRef, where + ", output")
                .filter(type -> type.list() == listOfOutputs)
                .map(Type::columnType)
                .orElse(ColumnType.STRING);
    }

    /**
     * An output's default value ({@code defaultOutputEntry}), the value when no rule matches, as plain text like
     * a literal output entry, whose text is null for a default of {@code null}; null if the output has none (no
     * {@code defaultOutputEntry}, or a blank one). A {@code null} default is a default: in a table with several
     * outputs, the default output is then a context with that output null (DMN 1.5, 10.3.2.10 and Table 46), where
     * a table whose outputs have no default gives null. It is a literal of the output's type, or a FEEL expression that
     * reads no input ({@code -1}, {@code "N/" + "A"}), whose value, the same whatever the inputs, is taken when the table
     * is read (DMN 1.5, 10.3.2.10, step 2: "DTI=FEEL(d)"), bound to the output's type as an output entry's is: a string
     * output takes any value as its text, and another one a value of its type, else null. A default that reads an input
     * is rejected: Table 46 has the default output value "one of the output values", which no input changes. When the
     * output has a value list, a default other than {@code null} must be one of its values.
     *
     * @param values the output's value list, as plain text; empty if it has none
     */
    private static @Nullable LiteralOutput defaultValue(Element output, ColumnType type, List<String> values, TableScope scope,
            String where) {
        var text = feelText(output, DEFAULT_OUTPUT_ENTRY, "default output is", where);
        if (text == null) {
            return null;
        }
        var literal = Literals.literalOutput(text, type);
        if (literal == null && isSimple(text.strip(), scope.get())) {
            // a literal of another type, or a name: no value of the output's type
            throw notOfType(text.strip(), type, where);
        }
        if (literal == null) {
            literal = constantOutput(text.strip(), type, scope.get(), where);
        }
        var given = literal;
        if (given.text() != null && !values.isEmpty() && values.stream().noneMatch(value -> sameValue(value, given.text(), type))) {
            throw notInValues(text.strip(), values, where);
        }
        return given;
    }

    /**
     * The default value of an output that no column type holds, as a FEEL expression that reads no input, whose text is null
     * for a default of {@code null}; null if the output has none. For a list of a simple type, a default that is a single
     * literal is one of that type, as an entry is. When the output has a value list, each element of a list must be one of
     * its values, or the default itself where it is no list.
     *
     * @param type   the type of the output's values, or of its list's elements
     * @param output the type the output's values are bound to, or null
     */
    private static @Nullable LiteralOutput untypedDefault(Element clause, ColumnType type, @Nullable FeelType output, List<String> values,
            TableScope scope, String where) {
        var written = feelText(clause, DEFAULT_OUTPUT_ENTRY, "default output is", where);
        if (written == null) {
            return null;
        }
        var text = FeelType.listOf(ColumnType.STRING).equals(output) ? Literals.asStringElement(written.strip()) : written.strip();
        if (output instanceof FeelType.ListOf(FeelType.Simple element) && Literals.literalOutput(text, type) == null
                && isSimple(text, scope.get())) {
            throw notOfType(text, type, where);
        }
        var value = constant(text, scope.get(), where);
        if (value == null) {
            return new LiteralOutput(null);
        }
        var given = value instanceof List<?> list ? list : List.of(value);
        if (!values.isEmpty() && !given.stream().allMatch(element -> element == null || isAmong(element, values, type))) {
            throw notInValues(text, values, where);
        }
        return new LiteralOutput(text);
    }

    /** Whether a value is one of an output's values, of their type, as plain text. */
    private static boolean isAmong(Object value, List<String> values, ColumnType type) {
        var ofType = value instanceof List<?> ? null : bound(value, type);
        return ofType != null && values.stream().anyMatch(allowed -> sameValue(allowed, FeelLiterals.text(ofType), type));
    }

    private static InvalidDecisionTableException notOfType(String text, ColumnType type, String where) {
        return new InvalidDecisionTableException("%s: default output '%s' is not supported; a default output must be a literal %s"
                .formatted(where, text, type.feelName()));
    }

    private static InvalidDecisionTableException notInValues(String text, List<String> values, String where) {
        return new InvalidDecisionTableException("%s: default output '%s' is not in its output values %s".formatted(where, text, values));
    }

    /** Whether an entry is a single literal or a name, as simple unary tests hold them, rather than an expression. */
    private static boolean isSimple(String text, FeelExpression.Scope scope) {
        try {
            var tests = FeelUnaryTests.parse(text, scope);
            FeelExpression.parse(text, scope); // one test, not several
            return !tests.isAny() && tests.isSimple();
        } catch (ExpressionSyntaxException e) {
            return false;
        }
    }

    /**
     * The value of a default output that is a FEEL expression reading no input.
     *
     * @throws InvalidDecisionTableException if it is not FEEL, or reads an input
     */
    private static @Nullable Object constant(String text, FeelExpression.Scope scope, String where) {
        FeelExpression expression;
        try {
            expression = FeelExpression.parse(text, scope);
        } catch (ExpressionSyntaxException e) {
            throw new InvalidDecisionTableException("%s: default output '%s' is not FEEL: %s".formatted(where, text, e.getMessage()));
        }
        rejectUnsupported(where + ", default output '" + text + "'", expression.unsupported());
        if (!expression.names().isEmpty()) {
            throw new InvalidDecisionTableException(("%s: default output '%s' reads '%s'; a default output is a value, which no input "
                    + "changes (DMN 1.5, Table 46)").formatted(where, text, expression.names().getFirst()));
        }
        return expression.evaluate(name -> null);
    }

    /** A default output that is a FEEL expression, its value ({@link #constant}) bound to the output's type, as plain text. */
    private static LiteralOutput constantOutput(String text, ColumnType type, FeelExpression.Scope scope, String where) {
        var value = constant(text, scope, where);
        if (value == null) {
            return new LiteralOutput(null);
        }
        if (type == ColumnType.STRING) {
            return new LiteralOutput(value instanceof String string ? string : FeelLiterals.text(value));
        }
        var bound = bound(value, type);
        return new LiteralOutput(bound == null ? null : FeelLiterals.text(bound));
    }

    /**
     * A value bound to a simple type (DMN 1.5, 10.3.2.9.4): a list of one as its element, a date as a date and time at UTC
     * midnight for a date and time, a value of the type as it is, and null for any other.
     */
    private static @Nullable Object bound(@Nullable Object value, ColumnType type) {
        var single = value instanceof List<?> list && list.size() == 1 ? list.getFirst() : value;
        if (single instanceof LocalDate date && type == ColumnType.DATE_TIME) {
            return date.atStartOfDay(ZoneOffset.UTC);
        }
        boolean ofType = switch (type) {
            case STRING -> single instanceof String;
            case NUMBER -> single instanceof BigDecimal;
            case BOOLEAN -> single instanceof Boolean;
            case DATE -> single instanceof LocalDate;
            case TIME -> single instanceof LocalTime || single instanceof OffsetTime || single instanceof ZonedTime;
            case DATE_TIME -> single instanceof LocalDateTime || single instanceof ZonedDateTime;
            case DAY_TIME_DURATION -> single instanceof Duration;
            case YEAR_MONTH_DURATION -> single instanceof YearsAndMonths;
        };
        return ofType ? single : null;
    }

    /** Whether two values of an output, as plain text, are the same: numbers by value ({@code 1.50} is {@code 1.5}). */
    private static boolean sameValue(String a, String b, ColumnType type) {
        if (type == ColumnType.NUMBER) {
            return new BigDecimal(a).compareTo(new BigDecimal(b)) == 0;
        }
        return a.equals(b);
    }

    /** Rejects an expression that uses what Praecepta does not evaluate: an external function. */
    static void rejectUnsupported(String where, List<FeelExpression.Unsupported> unsupported) {
        if (!unsupported.isEmpty()) {
            throw new UnsupportedFeatureException("%s uses %s".formatted(where, FeelExpression.Unsupported.describe(unsupported)));
        }
    }

    /** A decision, as errors name it. */
    static String decisionWhere(String name) {
        return "Decision '" + name + "'";
    }

    /** An input, as errors name it. */
    static String inputWhere(String where, String column) {
        return where + ", input '" + column + "'";
    }

    /** An output, as errors name it. */
    static String outputWhere(String where, String column) {
        return where + ", output '" + column + "'";
    }
}
