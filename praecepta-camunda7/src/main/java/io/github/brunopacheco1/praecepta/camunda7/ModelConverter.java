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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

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

    private static final String DECISION_TABLE = "decisionTable";
    private static final String LITERAL_EXPRESSION = "literalExpression";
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
        var feel = new ArrayList<Element>();
        for (var decision : children(root, "decision")) {
            if (isFeel(decision)) {
                feel.add(decision);
            }
        }
        feel.forEach(this::lineBreaks);
        types(feel);
        var paths = new TreeSet<String>();
        feel.forEach(decision -> places(decision).forEach(place -> paths.addAll(FeelText.paths(text(place.element())))));
        for (var decision : feel) {
            var table = child(decision, DECISION_TABLE);
            var literal = child(decision, LITERAL_EXPRESSION);
            if (table != null) {
                variableType(decision, table);
                new TableConverter(table, decisionName(decision), requirements.cells(decision), paths, changes).convert();
            } else if (literal != null) {
                var variable = child(decision, "variable");
                literal(literal, variable == null ? "" : variable.getAttribute(TYPE_REF), decision);
            }
        }
        requirements.complete(feel);
    }

    /** A literal expression's value, which Camunda 7 converts to its variable's type. */
    private void literal(Element literal, String typeRef, Element decision) {
        TableConverter.unquote(literal, typeRef, decisionName(decision), changes);
        var text = text(literal);
        if (Types.builtIn(typeRef) == ColumnType.STRING && requirements.cells(decision).isNoString(text)) {
            setText(literal, "string(" + FeelText.embedded(text) + ")");
            changes.changed(decisionName(decision), "gives a value that is no string: it is now that value's text, as its variable's type, "
                    + quoted(typeRef) + ", has Camunda 7 write it");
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
                var rule = name + ", rule " + (r + 1);
                var entries = children(rules.get(r), "inputEntry");
                for (int i = 0; i < entries.size(); i++) {
                    places.add(new Place(entries.get(i), rule + ", "
                            + (i < inputs.size() ? TableConverter.inputName(inputs.get(i), i) : "input " + (i + 1)), true));
                }
                var outputs = children(rules.get(r), "outputEntry");
                for (int o = 0; o < outputs.size(); o++) {
                    places.add(new Place(outputs.get(o), rule + ", output " + (o + 1), false));
                }
            }
        }
        return places;
    }

    /** Camunda 7 reads DMN 1.1, 1.2 and 1.3, which differ in their namespaces alone for what it evaluates. */
    private void namespaces() {
        var namespace = root.getNamespaceURI();
        if (namespace == null || !NAMESPACES.containsKey(namespace)) {
            return;
        }
        for (var element : DmnXml.descendants(root, "*")) {
            namespaces(element);
        }
        namespaces(root);
        changes.changed("the file", "is now DMN 1.3; its namespace was " + quoted(namespace));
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

    private void types(List<Element> decisions) {
        var defined = new HashSet<String>();
        for (var definition : children(root, "itemDefinition")) {
            defined.add(definition.getAttribute("name").strip());
            for (var values : children(definition, "allowedValues")) {
                changes.changed("type " + quoted(definition.getAttribute("name")), "removed its allowed values " + quoted(text(values))
                        + ": Camunda 7 ignores them, and DMN rejects other values of an input");
                DmnXml.remove(values);
            }
        }
        children(root, "inputData").forEach(input -> children(input, "variable")
                .forEach(variable -> unknownType(variable, "input data " + quoted(nameOf(input)), defined, true)));
        for (var decision : decisions) {
            var name = decisionName(decision);
            children(decision, "variable").forEach(variable -> unknownType(variable, name, defined, true));
            for (var table : children(decision, DECISION_TABLE)) {
                var inputs = children(table, "input");
                for (int i = 0; i < inputs.size(); i++) {
                    var where = name + ", " + TableConverter.inputName(inputs.get(i), i);
                    children(inputs.get(i), "inputExpression").forEach(expression -> unknownType(expression, where, defined, false));
                }
                var outputs = children(table, "output");
                for (int o = 0; o < outputs.size(); o++) {
                    unknownType(outputs.get(o), name + ", output " + (o + 1) + " " + quoted(outputs.get(o).getAttribute("name")), defined, false);
                }
            }
        }
    }

    /** @param any whether the element may be of the type Any, which a table's inputs and outputs may not */
    private void unknownType(Element element, String where, Set<String> defined, boolean any) {
        var type = element.getAttribute(TYPE_REF).strip();
        if (type.isEmpty() || Types.builtIn(type) != null || defined.contains(type) || defined.contains(Types.localName(type))
                || any && Types.localName(type).equals("Any") || !children(root, "import").isEmpty()) {
            return;
        }
        element.removeAttribute(TYPE_REF);
        changes.changed(where, "removed the type " + quoted(type) + ", which the file does not define: Camunda 7 ignores it");
    }

    /**
     * Camunda 7 ignores the type of a decision table's variable; DMN makes a value of another type null, such as the list a
     * table of several matches gives.
     */
    private void variableType(Element decision, Element table) {
        var variable = child(decision, "variable");
        var type = variable == null ? null : Types.builtIn(variable.getAttribute(TYPE_REF));
        if (variable == null || type == null) {
            return;
        }
        var given = valueOf(table, type);
        if (!given.isEmpty()) {
            var removed = variable.getAttribute(TYPE_REF);
            variable.removeAttribute(TYPE_REF);
            changes.changed(decisionName(decision), "removed the type " + quoted(removed) + " of its variable: Camunda 7 ignores it, and the table "
                    + "gives " + given);
        }
    }

    /** What a table gives that is not of a type; empty if it gives a value of it, or its output has no type. */
    private static String valueOf(Element table, ColumnType type) {
        var aggregation = table.getAttribute("aggregation").strip();
        if (aggregation.isEmpty() && Set.of("COLLECT", "RULE ORDER", "OUTPUT ORDER").contains(table.getAttribute("hitPolicy").strip())) {
            return "a list";
        }
        var outputs = children(table, "output");
        if (outputs.size() > 1) {
            return "a structure";
        }
        var typeRef = outputs.isEmpty() ? "" : outputs.getFirst().getAttribute(TYPE_REF);
        var given = aggregation.equals("COUNT") ? ColumnType.NUMBER : Types.builtIn(typeRef);
        return given == type || typeRef.isBlank() ? "" : "a value of another type";
    }

    /** The FEEL type an element's variable declares, as far as the lines need it: a built-in one, or any. */
    static FeelType declaredType(Element element) {
        var variable = child(element, "variable");
        var type = variable == null ? null : Types.builtIn(variable.getAttribute(TYPE_REF));
        return type == null ? FeelType.ANY : FeelType.of(type);
    }
}
