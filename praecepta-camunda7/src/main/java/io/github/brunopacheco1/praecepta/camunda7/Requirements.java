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
import static io.github.brunopacheco1.praecepta.camunda7.ModelConverter.DECISION_TABLE;
import static io.github.brunopacheco1.praecepta.camunda7.ModelConverter.LITERAL_EXPRESSION;
import static io.github.brunopacheco1.praecepta.camunda7.ModelConverter.decisionName;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.w3c.dom.Element;

import io.github.brunopacheco1.praecepta.camunda7.ModelConverter.Place;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.feel.ExpressionSyntaxException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;
import io.github.brunopacheco1.praecepta.engine.feel.FeelUnaryTests;

/**
 * What the decisions of a model read. Camunda 7 evaluates the decisions a decision requires, one after the other, and adds
 * the outputs of each, by their names, to the variables it was given, all of which the decision may read. DMN lets a
 * decision read what it requires alone, by the name of each (DMN 1.5, 7.3.4).
 */
final class Requirements {

    private static final String DECISION = "decision";
    private static final String INPUT_DATA = "inputData";

    /** What comes after a decision's information requirements, in the order DMN's schema has it. */
    private static final Set<String> AFTER_REQUIREMENTS = Set.of("knowledgeRequirement", "authorityRequirement", "supportedObjective",
            "impactedPerformanceIndicator", "decisionMaker", "decisionOwner", "usingProcess", "usingTask", DECISION_TABLE,
            LITERAL_EXPRESSION, "context", "invocation", "relation", "list", "functionDefinition", "conditional", "for", "some", "every",
            "filter");

    /** What comes after a model's input data and decisions. */
    private static final Set<String> AFTER_ELEMENTS = Set.of("textAnnotation", "association", "group", "elementCollection",
            "performanceIndicator", "organizationUnit", "DMNDI");

    private final Element root;
    private final Changes changes;
    private final Map<String, Element> byId = new HashMap<>();
    private final Map<String, Element> byName = new HashMap<>();
    /** The ids of all the model's elements, its tables' rules and its diagrams' shapes included, which XML has differ. */
    private final Set<String> ids = new HashSet<>();
    /** The last number that made an id of each of those that were taken. */
    private final Map<String, Integer> numbers = new HashMap<>();
    /** What new input data and decisions go before, and each decision's new requirements. */
    private final Map<Element, Optional<Element>> places = new HashMap<>();
    private final Map<Element, List<Element>> requiredDecisions = new HashMap<>();
    /** The decisions converted so far. */
    private final Set<Element> converted = new HashSet<>();
    /** The decisions added for an output's name, with the one that gives the output. */
    private final Map<Element, Element> outputs = new HashMap<>();
    /** The input data added. */
    private final Set<Element> declared = new HashSet<>();
    /** The functions each decision calls. */
    private final Map<Element, Set<String>> called = new HashMap<>();
    /** The names read anywhere but within a filter, whose list's elements may have entries of a name. */
    private final Set<String> variables = new HashSet<>();

    Requirements(Element root, Changes changes) {
        this.root = root;
        this.changes = changes;
        for (var element : DmnXml.descendants(root, "*")) {
            ids.add(element.getAttribute("id").strip());
        }
        for (var node = root.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && Set.of(INPUT_DATA, DECISION, "businessKnowledgeModel", "decisionService")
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

    /** What reads a decision's expressions: the names of what it requires, with their types, and those of the input data. */
    Cells cells(Element decision) {
        var required = new LinkedHashMap<String, Element>();
        required(decision).forEach(element -> required.putIfAbsent(nameOf(element), element));
        var inputVariables = children(decision, DECISION_TABLE).stream().flatMap(table -> children(table, "input").stream())
                .map(TableConverter::variable).toList();
        return new Cells(List.copyOf(required.keySet()), inputVariables, name -> {
            // a decision may read input data that it does not require yet
            var element = required.getOrDefault(name, inputData(name));
            return element == null || !isInputData(element) && !converted.contains(element) ? null : ModelConverter.declaredType(element);
        });
    }

    /** Says that a decision is converted, so that the type it declares is that of its value. */
    void converted(Element decision) {
        converted.add(decision);
    }

    /** The decisions a decision requires. */
    List<Element> requiredDecisions(Element decision) {
        return requiredDecisions.computeIfAbsent(decision, one -> required(one).stream().filter(element -> element.getLocalName().equals(DECISION))
                .toList());
    }

    /** The decisions Camunda 7 evaluates for these, in its order: each after those it requires. Found without recursion. */
    List<Element> inOrder(Collection<Element> asked) {
        var evaluated = new ArrayList<Element>();
        var seen = new HashSet<Element>();
        var path = new ArrayDeque<Element>();
        var pending = new ArrayDeque<>(List.of(asked.iterator()));
        int steps = 0;
        while (!pending.isEmpty()) {
            steps++;
            if (pending.peek().hasNext()) {
                var next = pending.peek().next();
                if (seen.add(next)) {
                    path.push(next);
                    pending.push(requiredDecisions(next).iterator());
                }
            } else {
                pending.pop();
                if (!path.isEmpty()) {
                    evaluated.add(path.pop());
                }
            }
        }
        DmnXml.spend(root, steps);
        return evaluated;
    }

    private static boolean isInputData(Element element) {
        return element.getLocalName().equals(INPUT_DATA);
    }

    /** Input data of that name, which the file declares; null if it declares none. */
    @Nullable Element inputData(String name) {
        var element = byName.get(name);
        return element != null && isInputData(element) ? element : null;
    }

    /**
     * Has every name a decision reads be what it is in Camunda 7, or says that it is not: an output of a decision evaluated
     * before it, or else a variable, which is input data. The name of a decision is no name of its value there.
     */
    void complete(Set<Element> decisions) {
        if (!children(root, "import").isEmpty()) {
            changes.notConverted(Changes.THE_FILE, "imports another model, which Camunda 7 does not do: what its decisions read is not checked");
            return;
        }
        var reads = new LinkedHashMap<Element, Map<String, Optional<Element>>>();
        decisions.forEach(decision -> reads.put(decision, namesRead(decision)));
        var given = new GivenOutputs(children(root, DECISION), reads, this);
        reads.forEach((decision, names) -> names.entrySet().removeIf(name -> isOutput(decision, name.getKey(), name.getValue().orElse(null), given)));
        reads.forEach((decision, names) -> names.forEach((name, element) -> variable(decision, name, element.orElse(null))));
    }

    /**
     * The names a decision reads, each with the element it requires that has the name, if any; of a path, its first part. What
     * it reads of business knowledge models is left out, as Camunda 7 has none, and so is what the decisions read that this
     * converter adds.
     */
    private Map<String, Optional<Element>> namesRead(Element decision) {
        var required = new HashMap<String, Element>();
        required(decision).forEach(element -> required.putIfAbsent(nameOf(element), element));
        var scope = FeelExpression.namesScope(required.keySet());
        var read = new LinkedHashMap<String, Optional<Element>>();
        for (var place : ModelConverter.places(decision)) {
            var text = text(place.element());
            if (Cells.isAny(text)) {
                continue;
            }
            called.computeIfAbsent(decision, one -> new HashSet<>()).addAll(FeelText.calls(text));
            try {
                for (var name : names(place, text, required.keySet(), scope)) {
                    var element = DecisionModel.elementOf(name, required::containsKey);
                    read.put(element == null ? FeelText.firstPart(name) : element, Optional.ofNullable(required.get(element)));
                }
            } catch (ExpressionSyntaxException e) {
                // the message quotes the expression, however long
                changes.notConverted(place.where(), String.valueOf(e.getMessage()).replace("'" + text + "'", quoted(text)));
            }
        }
        read.values().removeIf(element -> element.isPresent() && !isInputData(element.get())
                && (!element.get().getLocalName().equals(DECISION) || givesOutputOf(decision, element.get())));
        return read;
    }

    private static String reads(String name) {
        return "reads " + quoted(name);
    }

    /** The names an expression reads. */
    private Collection<String> names(Place place, String text, Set<String> names, FeelExpression.Scope scope) {
        unknownFunctions(place, text, scope);
        if (FeelText.isName(text) && !place.tests()) {
            variables.add(text);
            return List.of(text); // an input named as a function is (date, count) is that input
        }
        var read = new LinkedHashSet<>(names(place, text, scope));
        for (var function : read.stream().filter(name -> !names.contains(name) && isFunction(name)).toList()) {
            read.remove(function);
            changes.notConverted(place.where(), reads(function) + ", a function of FEEL: if it is a variable, give it another name");
        }
        read.forEach(name -> variables.add(FeelText.firstPart(name)));
        var words = new HashSet<>(FeelText.names(text));
        words.removeIf(word -> read.contains(word) || isFunction(word));
        if (text.contains("[") && !words.isEmpty()) {
            // names within a filter, which the parser takes for entries of the list's elements unless they are in scope
            words.addAll(names);
            DmnXml.spend(place.element(), 10L * words.size()); // to bring one into scope takes about as long as to write so many characters
            for (var name : names(place, text, FeelExpression.namesScope(words))) {
                if (!read.contains(name) && DecisionModel.elementOf(name, names::contains) == null) {
                    read.add(name);
                }
            }
        }
        return read;
    }

    /** Says which functions an expression calls that DMN does not have. */
    private void unknownFunctions(Place place, String text, FeelExpression.Scope scope) {
        var tests = place.tests() ? FeelText.unaryTests(text) : null;
        for (var part : tests == null ? List.of(text) : tests.tests()) {
            var expression = Cells.expression(part, scope);
            (expression == null ? List.<String>of() : expression.uninvocable()).forEach(function -> changes.notConverted(place.where(),
                    "calls " + quoted(function) + ", no function of DMN, which gives null or an error here: the result differs if Camunda 7 "
                            + "has it, or your application, and may still agree if neither does"));
        }
    }

    private static List<String> names(Place place, String text, FeelExpression.Scope scope) {
        return place.tests() ? FeelUnaryTests.parse(text, scope).names() : FeelExpression.parse(text, scope).names();
    }

    /** Whether a word is the name of one of FEEL's functions, which an expression may pass to another. */
    private static boolean isFunction(String word) {
        return FeelText.isName(word) && FeelExpression.parse(word, FeelExpression.closedScope(List.of(), Map.of())).names().isEmpty();
    }

    // ---- outputs of other decisions -------------------------------------------------------------------

    /**
     * Has a decision read an output Camunda 7 gives under a name; false if no decision gives it.
     *
     * @param element what the decision requires of that name
     */
    private boolean isOutput(Element decision, String name, @Nullable Element element, GivenOutputs given) {
        var where = decisionName(decision);
        var other = given.byAnother(decision, name);
        if (other != null) {
            changes.notConverted(where, reads(name) + ", which " + decisionName(other) + " gives in Camunda 7 when it is evaluated "
                    + "before, for a decision that requires both: require it, or name the variable otherwise");
            return true;
        }
        var output = given.toItself(decision, name);
        if (output == null) {
            return false;
        }
        var source = output.decision();
        if (output.decisions() > 1) {
            changes.notConverted(where, reads(name) + ", an output of " + output.decisions() + " decisions, the last of which is "
                    + decisionName(source) + ": Camunda 7 reads the last that has a value");
            return true;
        }
        var table = child(source, DECISION_TABLE);
        boolean several = table != null && children(table, "output").size() > 1;
        if ((element != source || several) && !requireOutput(decision, name, source, several)) {
            return true;
        }
        if (table != null && givesListWithBlanks(table, name)) {
            changes.notConverted(where, reads(name) + ", a list that holds a null for each blank entry of " + decisionName(source)
                    + ": Camunda 7 leaves those out");
        }
        return true;
    }

    /**
     * Has a decision require the decision of an output's name, which gives the output, and adds that one if need be; false if
     * there can be none, which a line then says.
     *
     * @param several whether the decision that has the output has others too
     */
    private boolean requireOutput(Element decision, String name, Element source, boolean several) {
        var where = decisionName(decision);
        var added = byName.get(name);
        if (added != null && outputs.get(added) != source) {
            changes.notConverted(where, reads(name) + ", in Camunda 7 the output of " + decisionName(source) + ", but "
                    + (added == source ? "in DMN that decision's name is that of all its outputs together"
                    : "another element of the file has that name"));
            return false;
        }
        if (added == null) {
            added = addOutput(source, several ? nameOf(source) + "." + name : nameOf(source), name);
        }
        var readsOutput = reads(name) + ", an output of " + decisionName(source);
        if (added == null) {
            changes.notConverted(where, readsOutput + ", whose name FEEL cannot read");
            return false;
        }
        require(decision, "requiredDecision", added);
        changes.changed(where, readsOutput + ": it now requires a decision of that name, added to the file, which gives it");
        return true;
    }

    private static boolean givesListWithBlanks(Element table, String name) {
        int column = children(table, "output").stream().map(output -> output.getAttribute("name").strip()).toList().indexOf(name);
        if (!ModelConverter.givesList(table)) {
            return false;
        }
        var rules = children(table, "rule");
        DmnXml.spend(table, rules.size());
        return rules.stream().map(rule -> children(rule, "outputEntry"))
                .anyMatch(entries -> column < entries.size() && text(entries.get(column)).isEmpty());
    }

    /** Adds a decision of an output's name, whose value is that output's; null if FEEL cannot read the decision that gives it. */
    private @Nullable Element addOutput(Element source, String value, String name) {
        DmnXml.spend(source, value.length()); // FEEL reads it for each decision that reads the output, if it cannot
        var sourceName = nameOf(source);
        var expression = Cells.expression(value, FeelExpression.namesScope(List.of(sourceName)));
        if (!FeelText.isName(name) || expression == null || expression.names().size() != 1
                || !sourceName.equals(DecisionModel.elementOf(expression.names().getFirst(), sourceName::equals))) {
            return null;
        }
        var added = add(DECISION, name);
        require(added, "requiredDecision", source);
        var logic = DmnXml.create(root, LITERAL_EXPRESSION);
        DmnXml.setText(logic, value);
        added.appendChild(logic);
        outputs.put(added, source);
        return added;
    }

    // ---- input data -----------------------------------------------------------------------------------

    /** Has a decision read a variable of a name, which no decision gives in Camunda 7. */
    private void variable(Element decision, String name, @Nullable Element required) {
        var where = decisionName(decision);
        var element = byName.get(name);
        if (required != null && isInputData(required)) {
            return;
        }
        if (element != null && !isInputData(element)) {
            changes.notConverted(where, reads(name) + ", a variable in Camunda 7, where a decision's value has the name of its output: "
                    + "in DMN it is the value of the " + (element.getLocalName().equals(DECISION) ? "decision" : "element") + " of that name");
            return;
        }
        if (!FeelText.isName(name) || called.getOrDefault(decision, Set.of()).contains(name)) {
            changes.notConverted(where, reads(name) + ", a name it also calls as a function, or that FEEL does not read");
            return;
        }
        if (element == null || declared.contains(element)) {
            element = element == null ? add(INPUT_DATA, name) : element;
            declared.add(element);
            changes.changed(where, reads(name) + ", which the file does not declare: it is now input data, which it requires"
                    + (variables.contains(name) ? "" : "; within a filter it is first an entry of the list's elements, and if it is never "
                    + "anything else, "
                    + "remove the input data"));
        } else {
            changes.changed(where, "reads the input data " + quoted(name) + ", which it does not require: added the requirement");
        }
        require(decision, "requiredInput", element);
    }

    /** Whether a decision is one this converter adds, by its id: it only gives another's output, under that output's name. */
    private static boolean givesOutputOf(Element decision, Element source) {
        var name = nameOf(decision);
        var value = text(child(decision, LITERAL_EXPRESSION));
        return decision.getAttribute("id").startsWith(id(DECISION, name)) && GivenOutputs.names(source).contains(name)
                && (value.equals(nameOf(source)) || value.equals(nameOf(source) + "." + name));
    }

    /** Adds an element of that name to the model, with its variable. */
    private Element add(String kind, String name) {
        var added = DmnXml.create(root, kind, "id", newId(kind, name), "name", name);
        added.appendChild(DmnXml.create(root, "variable", "name", name));
        insert(root, added, AFTER_ELEMENTS);
        byId.put(added.getAttribute("id"), added);
        byName.put(name, added);
        return added;
    }

    private static String id(String kind, String name) {
        return kind + "_" + name.replaceAll("\\W", "_");
    }

    private String newId(String kind, String name) {
        var id = id(kind, name);
        var unique = id;
        while (!ids.add(unique)) {
            unique = id + "_" + numbers.merge(id, 2, (number, first) -> number + 1);
        }
        return unique;
    }

    private void require(Element decision, String kind, Element required) {
        if (required.getAttribute("id").isBlank()) {
            // DMN asks for no id, but a requirement names an element by it
            DmnXml.setAttribute(required, "id", newId(required.getLocalName(), nameOf(required)));
            byId.put(required.getAttribute("id"), required);
            changes.changed(required.getLocalName() + " " + quoted(nameOf(required)), "had no id: it is now "
                    + quoted(required.getAttribute("id")));
        }
        var requirement = DmnXml.create(decision, "informationRequirement");
        requirement.appendChild(DmnXml.create(decision, kind, "href", "#" + required.getAttribute("id").strip()));
        insert(decision, requirement, AFTER_REQUIREMENTS);
    }

    /** Inserts an element before the first of these its parent has, or at the end. */
    private void insert(Element parent, Element added, Set<String> next) {
        DmnXml.insert(parent, added, places.computeIfAbsent(parent, one -> Optional.ofNullable(firstOf(one, next))).orElse(null));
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
