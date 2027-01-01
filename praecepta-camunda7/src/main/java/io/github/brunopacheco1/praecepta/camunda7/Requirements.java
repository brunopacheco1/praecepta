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
import static io.github.brunopacheco1.praecepta.camunda7.DmnXml.text;
import static io.github.brunopacheco1.praecepta.camunda7.ModelConverter.decisionName;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.w3c.dom.Element;

import io.github.brunopacheco1.praecepta.camunda7.ModelConverter.Place;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.feel.ExpressionSyntaxException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;
import io.github.brunopacheco1.praecepta.engine.feel.FeelUnaryTests;

/**
 * What the decisions of a model read. Camunda 7 evaluates the decisions a decision requires, one after the other, and adds
 * the outputs of each, by their names, to the variables it was given, all of which the decision may read. DMN lets a
 * decision read what it requires alone, by the name of each (DMN 1.5, 7.3.4).
 */
final class Requirements {

    /** What comes after a decision's information requirements, in the order DMN's schema has it. */
    private static final Set<String> AFTER_REQUIREMENTS = Set.of("knowledgeRequirement", "authorityRequirement", "supportedObjective",
            "impactedPerformanceIndicator", "decisionMaker", "decisionOwner", "usingProcess", "usingTask", "decisionTable",
            "literalExpression", "context", "invocation", "relation", "list", "functionDefinition", "conditional", "for", "some", "every",
            "filter");

    /** What comes after a model's input data and decisions. */
    private static final Set<String> AFTER_ELEMENTS = Set.of("textAnnotation", "association", "group", "elementCollection",
            "performanceIndicator", "organizationUnit", "DMNDI");

    private final Element root;
    private final Changes changes;
    private final Map<String, Element> byId = new LinkedHashMap<>();
    private final Map<String, Element> byName = new HashMap<>();
    /** The decisions added for an output's name, by that name. */
    private final Map<String, Element> outputs = new HashMap<>();
    /** The input data added. */
    private final Set<Element> declared = new HashSet<>();
    /** The names read anywhere but within a filter, whose list's elements may have entries of a name. */
    private final Set<String> variables = new HashSet<>();

    Requirements(Element root, Changes changes) {
        this.root = root;
        this.changes = changes;
        for (var node = root.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && Set.of("inputData", "decision", "businessKnowledgeModel", "decisionService")
                    .contains(element.getLocalName())) {
                if (!element.getAttribute("id").isBlank()) {
                    byId.putIfAbsent(element.getAttribute("id").strip(), element);
                }
                byName.putIfAbsent(nameOf(element), element);
            }
        }
    }

    /** The elements a decision requires, each once. */
    private Set<Element> required(Element decision) {
        var required = new LinkedHashSet<Element>();
        for (var kind : List.of("informationRequirement", "knowledgeRequirement")) {
            for (var requirement : children(decision, kind)) {
                for (var node = requirement.getFirstChild(); node != null; node = node.getNextSibling()) {
                    var element = node instanceof Element reference ? referred(reference) : null;
                    if (element != null) {
                        required.add(element);
                    }
                }
            }
        }
        return required;
    }

    private @Nullable Element referred(Element reference) {
        var href = reference.getAttribute("href").strip();
        return byId.get(href.substring(href.indexOf('#') + 1));
    }

    /** What reads a decision's input entries: the names of what it requires, with their types, and those of the input data. */
    Cells cells(Element decision) {
        var types = new HashMap<String, FeelType>();
        // a decision may read input data that it does not require yet
        children(root, "inputData").forEach(input -> types.put(nameOf(input), ModelConverter.declaredType(input)));
        var names = new LinkedHashSet<String>();
        for (var element : required(decision)) {
            names.add(nameOf(element));
            types.put(nameOf(element), ModelConverter.declaredType(element));
        }
        return new Cells(List.copyOf(names), types::get);
    }

    /** Gives every decision what it reads: first the outputs of other decisions, then the input data nothing declares. */
    void complete(List<Element> decisions) {
        if (!children(root, "import").isEmpty()) {
            changes.notConverted("the file", "imports another model, which Camunda 7 does not do: what its decisions read is not checked");
            return;
        }
        var unknown = new LinkedHashMap<Element, Set<String>>();
        for (var decision : decisions) {
            unknown.put(decision, unknownNames(decision));
        }
        unknown.forEach((decision, names) -> names.removeIf(name -> outputOfAnother(decision, name)));
        unknown.forEach((decision, names) -> names.forEach(name -> declare(decision, name)));
    }

    /** The names a decision reads that nothing it requires has: of a path, its first part. */
    private Set<String> unknownNames(Element decision) {
        var scope = new HashSet<String>();
        required(decision).forEach(element -> scope.add(nameOf(element)));
        var parsed = FeelExpression.namesScope(scope);
        var unknown = new LinkedHashSet<String>();
        for (var place : ModelConverter.places(decision)) {
            var text = text(place.element());
            if (Cells.isAny(text)) {
                continue;
            }
            try {
                for (var name : names(place, text, scope, parsed)) {
                    if (DecisionModel.elementOf(name, scope::contains) == null) {
                        unknown.add(firstPart(name));
                    }
                }
            } catch (ExpressionSyntaxException e) {
                // the message quotes the expression, however long
                changes.notConverted(place.where(), String.valueOf(e.getMessage()).replace("'" + text + "'", quoted(text)));
            }
        }
        return unknown;
    }

    private static String firstPart(String name) {
        return name.contains(".") ? name.substring(0, name.indexOf('.')) : name;
    }

    /** The names an expression reads. */
    private List<String> names(Place place, String text, Set<String> names, FeelExpression.Scope scope) {
        var tests = place.tests() ? FeelText.unaryTests(text) : null;
        for (var part : tests == null ? List.of(text) : tests.tests()) {
            var expression = Cells.expression(part, scope);
            (expression == null ? List.<String>of() : expression.uninvocable()).forEach(function -> changes.notConverted(place.where(),
                    "calls " + quoted(function) + ", no function of DMN, which gives null or an error here: Camunda 7 may have it, or your "
                            + "application"));
        }
        if (FeelText.isName(text) && !place.tests()) {
            variables.add(text);
            return List.of(text); // an input named as a function is (date, count) is that input
        }
        var read = new ArrayList<>(names(place, text, scope));
        for (var function : read.stream().filter(name -> !names.contains(name) && isFunction(name)).toList()) {
            read.remove(function);
            changes.notConverted(place.where(), "reads " + quoted(function) + ", a function of FEEL: if it is a variable, give it another name");
        }
        read.forEach(name -> variables.add(firstPart(name)));
        var words = new HashSet<>(FeelText.names(text));
        words.removeIf(word -> read.contains(word) || isFunction(word));
        if (text.contains("[") && !words.isEmpty()) {
            // names within a filter, which the parser takes for entries of the list's elements unless they are in scope
            words.addAll(names);
            for (var name : names(place, text, FeelExpression.namesScope(words))) {
                if (!read.contains(name) && DecisionModel.elementOf(name, names::contains) == null) {
                    read.add(name);
                }
            }
        }
        return read;
    }

    private static List<String> names(Place place, String text, FeelExpression.Scope scope) {
        return place.tests() ? FeelUnaryTests.parse(text, scope).names() : FeelExpression.parse(text, scope).names();
    }

    /** Whether a word is the name of one of FEEL's functions, which an expression may pass to another. */
    private static boolean isFunction(String word) {
        return FeelText.isName(word) && FeelExpression.parse(word, FeelExpression.closedScope(List.of(), Map.of())).names().isEmpty();
    }

    // ---- outputs of other decisions -------------------------------------------------------------------

    /** The names Camunda 7 gives a decision's value: its table's outputs', or its literal expression's variable's. */
    private static List<String> outputNames(Element decision) {
        var table = child(decision, "decisionTable");
        return children(table == null ? decision : table, table == null ? "variable" : "output").stream()
                .map(output -> output.getAttribute("name").strip()).filter(name -> !name.isEmpty()).toList();
    }

    /**
     * The decisions Camunda 7 evaluates before one, in its order: those it requires, directly or not, each after those it
     * requires itself. Found without recursion.
     */
    private Set<Element> evaluatedBefore(Element decision) {
        var evaluated = new LinkedHashSet<Element>();
        var seen = new HashSet<Element>(Set.of(decision));
        var path = new ArrayDeque<Element>(List.of(decision));
        var pending = new ArrayDeque<Iterator<Element>>();
        pending.push(required(decision).iterator());
        while (!pending.isEmpty()) {
            if (pending.peek().hasNext()) {
                var next = pending.peek().next();
                if (next.getLocalName().equals("decision") && seen.add(next)) {
                    path.push(next);
                    pending.push(required(next).iterator());
                }
            } else {
                pending.pop();
                evaluated.add(path.pop());
            }
        }
        evaluated.remove(decision);
        return evaluated;
    }

    /** Requires the decision that gives an output read by its name; false if no decision evaluated before gives it. */
    private boolean outputOfAnother(Element decision, String name) {
        var given = evaluatedBefore(decision).stream().filter(other -> !outputs.containsValue(other) && outputNames(other).contains(name)).toList();
        if (given.isEmpty()) {
            return false;
        }
        var where = decisionName(decision);
        var source = given.getLast();
        var added = outputs.get(name);
        if (given.size() > 1) {
            changes.notConverted(where, "reads " + quoted(name) + ", which " + decisionName(given.getFirst()) + " and "
                    + decisionName(source) + " both give");
        } else if (added != null && !required(added).contains(source) || added == null && byName.containsKey(name)) {
            changes.notConverted(where, "reads " + quoted(name) + ", an output of " + decisionName(source) + ", but another element has that name");
        } else {
            if (added == null) {
                added = addOutput(source, name);
            }
            if (added == null) {
                changes.notConverted(where, "reads " + quoted(name) + ", an output of " + decisionName(source) + ", whose name FEEL cannot read");
            } else {
                require(decision, "requiredDecision", added);
                changes.changed(where, "reads " + quoted(name) + ", an output of " + decisionName(source) + ": it now requires a decision of "
                        + "that name, "
                        + "added to the file, which gives it");
            }
        }
        return true;
    }

    /** Adds a decision of an output's name, whose value is that output's; null if FEEL cannot read the decision that gives it. */
    private @Nullable Element addOutput(Element source, String name) {
        var table = child(source, "decisionTable");
        var sourceName = nameOf(source);
        var value = table != null && children(table, "output").size() > 1 ? sourceName + "." + name : sourceName;
        var expression = Cells.expression(value, FeelExpression.namesScope(List.of(sourceName)));
        if (!FeelText.isName(name) || expression == null || expression.names().size() != 1
                || !sourceName.equals(DecisionModel.elementOf(expression.names().getFirst(), sourceName::equals))) {
            return null;
        }
        var added = add("decision", name);
        require(added, "requiredDecision", source);
        var logic = DmnXml.create(root, "literalExpression");
        DmnXml.setText(logic, value);
        added.appendChild(logic);
        outputs.put(name, added);
        return added;
    }

    // ---- input data -----------------------------------------------------------------------------------

    private void declare(Element decision, String name) {
        var where = decisionName(decision);
        var element = byName.get(name);
        if (element != null && !element.getLocalName().equals("inputData")) {
            changes.notConverted(where, "reads " + quoted(name) + ", a variable in Camunda 7, but an element it does not require has that name");
            return;
        }
        if (!FeelText.isName(name) || ModelConverter.places(decision).stream().anyMatch(place -> FeelText.calls(text(place.element()), name))) {
            changes.notConverted(where, "reads " + quoted(name) + ", a name it also calls as a function, or that FEEL does not read");
            return;
        }
        var earlier = givenByAnother(decision, name);
        if (earlier != null) {
            changes.notConverted(where, "reads " + quoted(name) + ", which " + decisionName(earlier) + " gives in Camunda 7 when it is "
                    + "evaluated before, for "
                    + "a decision that requires both: require it, or name the variable otherwise");
            return;
        }
        if (element == null || declared.contains(element)) {
            element = element == null ? add("inputData", name) : element;
            declared.add(element);
            changes.changed(where, "reads " + quoted(name) + ", which the file does not declare: it is now input data, which it requires"
                    + (variables.contains(name) ? "" : "; within a filter it is first an entry of the list's elements, and if it is never "
                    + "anything else, "
                    + "remove the input data"));
        } else {
            changes.changed(where, "reads the input data " + quoted(name) + ", which it does not require: added the requirement");
        }
        require(decision, "requiredInput", element);
    }

    /**
     * A decision that gives a name to one that does not require it, only because Camunda 7 evaluates it before the other for
     * a third that requires both; null if there is none.
     */
    private @Nullable Element givenByAnother(Element decision, String name) {
        var givers = children(root, "decision").stream().filter(other -> other != decision && !outputs.containsValue(other)
                && outputNames(other).contains(name)).toList();
        if (givers.isEmpty()) {
            return null;
        }
        for (var other : children(root, "decision")) {
            var order = new ArrayList<>(evaluatedBefore(other));
            int at = order.indexOf(decision);
            for (var giver : at < 0 ? List.<Element>of() : givers) {
                int before = order.indexOf(giver);
                if (before >= 0 && before < at) {
                    return giver;
                }
            }
        }
        return null;
    }

    /** Adds an element of that name to the model, with its variable. */
    private Element add(String kind, String name) {
        var added = DmnXml.create(root, kind, "id", newId(kind, name), "name", name);
        added.appendChild(DmnXml.create(root, "variable", "name", name));
        DmnXml.insert(root, added, firstOf(root, AFTER_ELEMENTS));
        byId.put(added.getAttribute("id"), added);
        byName.put(name, added);
        return added;
    }

    private String newId(String kind, String name) {
        var id = kind + "_" + name.replaceAll("[^A-Za-z0-9_]", "_");
        var unique = id;
        for (int number = 2; byId.containsKey(unique); number++) {
            unique = id + "_" + number;
        }
        return unique;
    }

    private void require(Element decision, String kind, Element required) {
        if (required.getAttribute("id").isBlank()) {
            // DMN asks for no id, but a requirement names an element by it
            required.setAttribute("id", newId(required.getLocalName(), nameOf(required)));
            byId.put(required.getAttribute("id"), required);
            changes.changed(required.getLocalName() + " " + quoted(nameOf(required)), "had no id: it is now "
                    + quoted(required.getAttribute("id")));
        }
        var requirement = DmnXml.create(decision, "informationRequirement");
        requirement.appendChild(DmnXml.create(decision, kind, "href", "#" + required.getAttribute("id").strip()));
        DmnXml.insert(decision, requirement, firstOf(decision, AFTER_REQUIREMENTS));
    }

    private static @Nullable Element firstOf(Element parent, Set<String> names) {
        for (var node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && names.contains(element.getLocalName())) {
                return element;
            }
        }
        return null;
    }
}
