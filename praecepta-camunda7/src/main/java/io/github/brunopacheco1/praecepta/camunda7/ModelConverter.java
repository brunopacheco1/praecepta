/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import static io.github.brunopacheco1.praecepta.camunda7.Changes.quoted;
import static io.github.brunopacheco1.praecepta.camunda7.DmnXml.child;
import static io.github.brunopacheco1.praecepta.camunda7.DmnXml.children;
import static io.github.brunopacheco1.praecepta.camunda7.DmnXml.nameOf;
import static io.github.brunopacheco1.praecepta.camunda7.DmnXml.setText;
import static io.github.brunopacheco1.praecepta.camunda7.DmnXml.text;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.w3c.dom.Attr;
import org.w3c.dom.Element;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/** Converts a model, one kind of change after the other: each step reads what the ones before it wrote. */
final class ModelConverter {

    private static final String DMN_1_3 = "https://www.omg.org/spec/DMN/20191111/MODEL/";

    /** The namespaces of the earlier versions of DMN that Camunda 7 reads, and those of DMN 1.3 in their place. */
    private static final Map<String, String> NAMESPACES = Map.of(
            "http://www.omg.org/spec/DMN/20151101/dmn.xsd", DMN_1_3,
            "http://www.omg.org/spec/DMN/20151101/dmn11.xsd", DMN_1_3,
            "http://www.omg.org/spec/DMN/20180521/MODEL/", DMN_1_3,
            "http://www.omg.org/spec/DMN/20180521/DMNDI/", "https://www.omg.org/spec/DMN/20191111/DMNDI/");

    static final String DECISION_TABLE = "decisionTable";
    static final String LITERAL_EXPRESSION = "literalExpression";
    private static final String VARIABLE = "variable";
    private static final String AGGREGATION = "aggregation";
    private static final String TYPE_REF = TableConverter.TYPE_REF;

    private final Element root;
    private final Changes changes;
    private final Requirements requirements;

    ModelConverter(Element root, Changes changes) {
        this.root = root;
        this.changes = changes;
        this.requirements = new Requirements(root, changes);
    }

    /**
     * An expression of a decision.
     *
     * @param where the expression, as the lines name it
     * @param tests whether it is an input entry, which holds unary tests
     */
    record Place(Element element, String where, boolean tests) {
    }

    /** A decision, as the lines name it. */
    static String decisionName(Element decision) {
        return "decision " + quoted(nameOf(decision));
    }

    void convert() {
        namespaces();
        var feel = new LinkedHashSet<>(children(root, "decision"));
        feel.removeIf(decision -> !isFeel(decision));
        feel.forEach(this::lineBreaks);
        types(feel);
        var paths = new TreeSet<String>();
        var given = children(root, "decision").stream()
                .flatMap(decision -> Stream.concat(Stream.of(nameOf(decision)), GivenOutputs.names(decision).stream())).collect(Collectors.toSet());
        var types = new HashMap<String, ColumnType>();
        var tables = new LinkedHashMap<Element, TableConverter>();
        for (var decision : feel) {
            places(decision).forEach(place -> {
                var text = text(place.element());
                paths.addAll(FeelText.paths(text));
                readOtherwise(place, text);
            });
            var table = child(decision, DECISION_TABLE);
            if (table != null) {
                tables.put(decision, new TableConverter(table, decisionName(decision), requirements.cells(decision), given, types, changes));
            }
        }
        for (var decision : feel) {
            var table = tables.get(decision);
            (table == null ? dates(decision) : table.dates()).forEach(this::dateAndTime);
        }
        // what a value may be depends on the types of the decisions it is computed from, which may go
        for (var decision : requirements.inOrder(feel)) {
            var table = tables.get(decision);
            if (!feel.contains(decision)) {
                continue;
            }
            if (table == null) {
                literal(decision);
            } else {
                table.convert(paths);
                variableType(decision, Objects.requireNonNull(child(decision, DECISION_TABLE)));
            }
            requirements.converted(decision);
        }
        requirements.complete(feel);
        feel.forEach(this::blankRules); // the last step, as the lines tell a rule by its number in the file
    }

    /** Says what of an expression Camunda 7 reads in another way than DMN, which the file alone does not tell how to write. */
    private void readOtherwise(Place place, String text) {
        if (place.tests() && FeelText.readsInputWithinQuantifier(text)) {
            changes.notConverted(place.where(), quoted(text) + " reads the input only if the list has an element: where it has none, "
                    + "Camunda 7 compares the value of the entry with the input");
        }
        if (FeelText.readsOnAfterIn(text)) {
            changes.notConverted(place.where(), quoted(text) + " has more after 'in' and a list, which Camunda 7 reads as part of that "
                    + "list: put the test in parentheses, as '(a in list) or b', if it is not");
        }
    }

    /** The names a literal expression of Camunda 7's type {@code date} reads, a date and time. */
    private Stream<String> dates(Element decision) {
        var literal = child(decision, LITERAL_EXPRESSION);
        var variable = child(decision, VARIABLE);
        var cells = requirements.cells(decision);
        boolean isDate = literal != null && variable != null
                && TableConverter.dateAndTime(variable, List.of(text(literal)), List.of(), cells, decisionName(decision), changes);
        return isDate ? cells.namesRead(text(literal)) : Stream.of();
    }

    /** Makes input data of type {@code date} that is read where Camunda 7 has a date and time one too. */
    private void dateAndTime(String name) {
        var input = requirements.inputData(name);
        var variable = input == null ? null : child(input, VARIABLE);
        if (variable != null && Types.builtIn(variable.getAttribute(TYPE_REF)) == ColumnType.DATE) {
            DmnXml.setAttribute(variable, TYPE_REF, Types.typeRef(ColumnType.DATE_TIME));
            changes.changed("input data " + quoted(name), "its type 'date' is now 'dateTime', as that of what reads it");
        }
    }

    /** A literal expression's value, which Camunda 7 converts to its variable's type. */
    private void literal(Element decision) {
        var literal = child(decision, LITERAL_EXPRESSION);
        var variable = child(decision, VARIABLE);
        if (literal == null || variable == null) {
            return;
        }
        var type = TableConverter.converted(variable);
        if (type != null) {
            TableConverter.value(literal, type, variable.getAttribute(TYPE_REF), requirements.cells(decision), decisionName(decision), changes);
        } else {
            TableConverter.ignoredType(variable, List.of(text(literal)), requirements.cells(decision), decisionName(decision), changes);
        }
    }

    /** The expressions Camunda 7 evaluates of a decision: those of its table, or its literal expression. */
    static List<Place> places(Element decision) {
        var places = new ArrayList<Place>();
        var name = decisionName(decision);
        children(decision, LITERAL_EXPRESSION).forEach(literal -> places.add(new Place(literal, name, false)));
        for (var table : children(decision, DECISION_TABLE)) {
            var inputs = children(table, "input");
            for (int i = 0; i < inputs.size(); i++) {
                for (var expression : children(inputs.get(i), "inputExpression")) {
                    places.add(new Place(expression, name + ", " + TableConverter.inputName(inputs.get(i), i), false));
                }
            }
            var rules = children(table, "rule");
            for (int r = 0; r < rules.size(); r++) {
                places.addAll(places(rules.get(r), name + ", rule " + (r + 1), inputs));
            }
        }
        return places;
    }

    /** The entries of a rule of a table with these inputs. */
    private static List<Place> places(Element rule, String where, List<Element> inputs) {
        var places = new ArrayList<Place>();
        var entries = children(rule, "inputEntry");
        for (int i = 0; i < entries.size(); i++) {
            places.add(new Place(entries.get(i), where + ", "
                    + (i < inputs.size() ? TableConverter.inputName(inputs.get(i), i) : "input " + (i + 1)), true));
        }
        var outputs = children(rule, "outputEntry");
        for (int o = 0; o < outputs.size(); o++) {
            places.add(new Place(outputs.get(o), where + ", output " + (o + 1), false));
        }
        return places;
    }

    /**
     * Camunda 7 reads DMN 1.1 to 1.5, which differ in their namespaces alone for what it evaluates, but for the white space around
     * a type, which is no part of it in DMN 1.1.
     */
    private void namespaces() {
        var namespace = root.getNamespaceURI();
        if (namespace == null || !NAMESPACES.containsKey(namespace)) {
            return;
        }
        boolean isFirst = namespace.contains("/20151101/");
        for (var element : DmnXml.descendants(root, "*")) {
            namespaces(element);
            if (isFirst && element.hasAttribute(TYPE_REF)) {
                element.setAttribute(TYPE_REF, element.getAttribute(TYPE_REF).strip());
            }
        }
        namespaces(root);
        changes.changed(Changes.THE_FILE, "is now DMN 1.3; its namespace was " + quoted(namespace));
    }

    private static void namespaces(Element element) {
        for (int i = 0; i < element.getAttributes().getLength(); i++) {
            var attribute = (Attr) element.getAttributes().item(i);
            var namespace = NAMESPACES.get(attribute.getValue());
            if (namespace != null && attribute.getName().startsWith("xmlns")) {
                attribute.setValue(namespace);
            }
        }
    }

    /** Whether all of a decision is in FEEL; says what is not. */
    private boolean isFeel(Element decision) {
        boolean feel = true;
        var standard = root.getAttribute("expressionLanguage").strip();
        for (var place : places(decision)) {
            var own = place.element().getAttribute("expressionLanguage").strip();
            var language = own.isEmpty() ? standard : own;
            if (!language.isEmpty() && !language.toUpperCase(Locale.ROOT).contains("FEEL") && !text(place.element()).isEmpty()) {
                changes.notConverted(place.where(), "is in " + quoted(language) + ", not in FEEL: write it in FEEL");
                feel = false;
            }
        }
        return feel;
    }

    private void lineBreaks(Element decision) {
        for (var place : places(decision)) {
            var text = text(place.element());
            var escaped = FeelText.withoutLineBreaks(text);
            if (!escaped.equals(text)) {
                setText(place.element(), escaped);
                changes.changed(place.where(), "a line break within a string is now written as \\n, as FEEL has it");
            }
        }
    }

    // ---- types ----------------------------------------------------------------------------------------

    /** Removes the types that no element may have: those of inputs and input data that the file does not define, and allowed values. */
    private void types(Set<Element> decisions) {
        var defined = new HashSet<>(Set.of("Any", "context", "list", "function"));
        for (var definition : children(root, "itemDefinition")) {
            defined.add(definition.getAttribute("name").strip());
            for (var values : children(definition, "allowedValues")) {
                changes.changed("type " + quoted(definition.getAttribute("name")), "removed its allowed values " + quoted(text(values))
                        + ": Camunda 7 ignores them, and DMN rejects other values of an input");
                DmnXml.remove(values);
            }
        }
        if (!children(root, "import").isEmpty()) {
            return;
        }
        children(root, "inputData").forEach(input -> children(input, VARIABLE)
                .forEach(variable -> unknownType(variable, "input data " + quoted(nameOf(input)), defined)));
        for (var decision : decisions) {
            for (var table : children(decision, DECISION_TABLE)) {
                var inputs = children(table, "input");
                for (int i = 0; i < inputs.size(); i++) {
                    var where = decisionName(decision) + ", " + TableConverter.inputName(inputs.get(i), i);
                    children(inputs.get(i), "inputExpression").forEach(expression -> unknownType(expression, where, defined));
                }
            }
        }
    }

    private void unknownType(Element element, String where, Set<String> defined) {
        var type = element.getAttribute(TYPE_REF).strip();
        if (!type.isEmpty() && Types.builtIn(type) == null && !defined.contains(type) && !defined.contains(Types.localName(type))) {
            TableConverter.removeType(element, where, changes);
        }
    }

    /**
     * Camunda 7 ignores the type of a decision table's variable; DMN makes a value of another type null, such as the list a
     * table of several matches gives.
     */
    private void variableType(Element decision, Element table) {
        var variable = child(decision, VARIABLE);
        var outputs = children(table, "output");
        if (variable == null || variable.getAttribute(TYPE_REF).isBlank()) {
            return;
        }
        var type = Types.builtIn(variable.getAttribute(TYPE_REF));
        var output = outputs.size() == 1 && !givesList(table) ? outputs.getFirst().getAttribute(TYPE_REF) : "";
        var given = table.getAttribute(AGGREGATION).strip().equals("COUNT") ? ColumnType.NUMBER : Types.builtIn(output);
        if ((type == null || given != type) && !Types.localName(variable.getAttribute(TYPE_REF)).equals("Any")) {
            TableConverter.removeType(variable, decisionName(decision), changes);
        }
    }

    /** Removes the rules of an aggregated table that Camunda 7 aggregates nothing of. */
    private void blankRules(Element decision) {
        for (var table : children(decision, DECISION_TABLE)) {
            var aggregation = table.getAttribute(AGGREGATION).strip();
            var rules = children(table, "rule");
            for (int r = 0; !aggregation.isEmpty() && r < rules.size(); r++) {
                var entries = children(rules.get(r), "outputEntry");
                if (entries.size() == 1 && text(entries.getFirst()).isEmpty()) {
                    DmnXml.remove(rules.get(r));
                    changes.changed(decisionName(decision) + ", rule " + (r + 1), "removed, as its output entry is blank: Camunda 7 leaves that out "
                            + "of the " + aggregation);
                }
            }
        }
    }

    /** Whether a table gives a list of the values of all the rules that match. */
    static boolean givesList(Element table) {
        return table.getAttribute(AGGREGATION).isBlank()
                && Set.of("COLLECT", "RULE ORDER", "OUTPUT ORDER").contains(table.getAttribute("hitPolicy").strip());
    }

    /** The FEEL type an element's variable declares, as far as the lines need it: a built-in one, or any. */
    static FeelType declaredType(Element element) {
        var variable = child(element, VARIABLE);
        var type = variable == null ? null : Types.builtIn(variable.getAttribute(TYPE_REF));
        return type == null ? FeelType.ANY : FeelType.of(type);
    }
}
