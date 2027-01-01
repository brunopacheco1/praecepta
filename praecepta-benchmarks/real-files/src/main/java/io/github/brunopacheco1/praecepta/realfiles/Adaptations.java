/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.realfiles;

import static io.github.brunopacheco1.praecepta.realfiles.Dmn.all;
import static io.github.brunopacheco1.praecepta.realfiles.Dmn.children;
import static io.github.brunopacheco1.praecepta.realfiles.Dmn.text;

import java.io.ByteArrayInputStream;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.ValidationReport;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;

/**
 * What a file written for Camunda 7 needs changed, in memory, before {@link DecisionGraph} evaluates it. Each change says
 * what Camunda already does with the file, so that the engines are then compared on the same rules. {@link #applied()}
 * names the changes a file needed: each is something a user moving to Praecepta would have to do by hand.
 */
final class Adaptations {

    private static final Pattern MISSING = Pattern.compile("decision '(.*?)' reads '(.*?)', which none");

    private final Document document;
    private final List<Element> decisions;
    private final Set<String> applied = new TreeSet<>();

    Adaptations(Document document) {
        this.document = document;
        this.decisions = all(document, "decision");
    }

    Set<String> applied() {
        return applied;
    }

    /** The adapted file's graph. */
    DecisionGraph graph() throws Exception {
        emptyInputExpressions();
        types();
        lineBreaks();
        quotedBooleans();
        requiredDecisionNames();
        while (true) {
            var model = DmnReader.readModel(new ByteArrayInputStream(Dmn.bytes(document)));
            var graph = DecisionGraph.builder().model(model).logValidationReport(false).build();
            var missing = missing(graph.validationReport());
            if (missing.isEmpty()) {
                return graph;
            }
            missing.forEach((decision, names) -> names.forEach(name -> declare(decision, name)));
        }
    }

    /**
     * Camunda reads an empty input expression from the variable {@code camunda:inputVariable} names. Where no cell of the
     * column tests that variable, it stays null: such columns name the whole case, a structure, as a text.
     */
    private void emptyInputExpressions() {
        for (var table : all(document, "decisionTable")) {
            var inputs = children(table, "input");
            for (int i = 0; i < inputs.size(); i++) {
                var expression = Dmn.expression(inputs.get(i));
                if (!text(expression).isBlank()) {
                    continue;
                }
                var variable = Dmn.inputVariable(inputs.get(i));
                applied.add(variable.isEmpty() ? "an empty input expression" : "an input named only by camunda:inputVariable");
                // the comment tells the columns apart: no two may have the same expression
                text(expression, variable.isEmpty() || !tested(table, i, variable) ? "null /* " + i + " */" : variable);
            }
        }
    }

    private static boolean tested(Element table, int column, String variable) {
        return children(table, "rule").stream().map(rule -> Dmn.withoutStrings(text(children(rule, "inputEntry").get(column))).strip())
                .anyMatch(cell -> !cell.isEmpty() && !cell.equals("-") && !cell.contains(variable + "."));
    }

    /** Camunda takes a type it does not know, or an empty one, as no type. */
    private void types() {
        for (var name : List.of("inputExpression", "output", "variable")) {
            for (var element : all(document, name)) {
                var type = element.getAttribute("typeRef");
                if (element.hasAttribute("typeRef") && (type.isBlank() || type.equals("json"))) {
                    element.removeAttribute("typeRef");
                    applied.add(type.isBlank() ? "an empty typeRef" : "typeRef=\"json\"");
                }
            }
        }
    }

    private void lineBreaks() {
        for (var name : List.of("outputEntry", "inputEntry", "inputExpression", "literalExpression")) {
            for (var element : all(document, name)) {
                var escaped = Dmn.escapedLineBreaks(text(element));
                if (!escaped.equals(text(element))) {
                    text(element, escaped);
                    applied.add("a line break in a string");
                }
            }
        }
    }

    /** Camunda converts the text {@code "true"} to a boolean output's type. */
    private void quotedBooleans() {
        for (var table : all(document, "decisionTable")) {
            var outputs = children(table, "output");
            for (var rule : children(table, "rule")) {
                var entries = children(rule, "outputEntry");
                for (int i = 0; i < entries.size(); i++) {
                    var entry = text(entries.get(i)).strip();
                    if (outputs.get(i).getAttribute("typeRef").equals("boolean") && entry.matches("\"(true|false)\"")) {
                        text(entries.get(i), entry.replace("\"", ""));
                        applied.add("a boolean output written as a string");
                    }
                }
            }
        }
    }

    /**
     * Camunda gives a required decision's value under its variable's name, and a required decision table's under its
     * outputs', one value each; DMN gives it under the decision's own name.
     */
    private void requiredDecisionNames() {
        var feel = new StringBuilder();
        for (var name : List.of("outputEntry", "inputEntry", "inputExpression", "literalExpression")) {
            all(document, name).forEach(element -> feel.append(Dmn.withoutStrings(text(element))).append('\n'));
        }
        for (var decision : decisions.subList(1, decisions.size())) {
            var names = new LinkedHashSet<String>();
            children(decision, "variable").forEach(variable -> names.add(variable.getAttribute("name")));
            children(decision, "decisionTable").forEach(table -> children(table, "output")
                    .forEach(output -> names.add(output.getAttribute("name"))));
            names.removeIf(name -> name.isEmpty() || name.equals(decision.getAttribute("name"))
                    || !Pattern.compile("(?<![\\w.])" + Pattern.quote(name) + "\\b").matcher(feel).find());
            if (names.isEmpty()) {
                continue;
            }
            applied.add("a required decision read by its variable's or output's name");
            if (children(decision, "decisionTable").stream().anyMatch(table -> children(table, "output").size() > 1)) {
                names.forEach(name -> component(decision, name));
            } else {
                var name = names.iterator().next();
                decision.setAttribute("name", name);
                children(decision, "variable").forEach(variable -> variable.setAttribute("name", name));
            }
        }
    }

    /** A decision of the name of one output of a table, whose value it is, required wherever the table is. */
    private void component(Element table, String output) {
        var namespace = document.getDocumentElement().getNamespaceURI();
        var id = table.getAttribute("id") + "_" + output;
        var decision = document.createElementNS(namespace, "decision");
        decision.setAttribute("id", id);
        decision.setAttribute("name", output);
        var variable = document.createElementNS(namespace, "variable");
        variable.setAttribute("name", output);
        decision.appendChild(variable);
        decision.appendChild(requirement("requiredDecision", table.getAttribute("id")));
        var logic = document.createElementNS(namespace, "literalExpression");
        decision.appendChild(logic);
        text(logic, table.getAttribute("name") + "." + output);
        for (var required : all(document, "requiredDecision")) {
            if (required.getAttribute("href").equals("#" + table.getAttribute("id"))) {
                required.getParentNode().getParentNode().insertBefore(requirement("requiredDecision", id), required.getParentNode());
            }
        }
        document.getDocumentElement().appendChild(decision);
    }

    private Element requirement(String kind, String id) {
        var namespace = document.getDocumentElement().getNamespaceURI();
        var requirement = document.createElementNS(namespace, "informationRequirement");
        var required = document.createElementNS(namespace, kind);
        required.setAttribute("href", "#" + id);
        requirement.appendChild(required);
        return requirement;
    }

    /** The names each decision reads that the file does not declare; once it declares them all, an exception for any other error. */
    private static Map<String, Set<String>> missing(ValidationReport report) {
        var missing = new LinkedHashMap<String, Set<String>>();
        String other = null;
        for (var issue : report.issues()) {
            if (issue.severity() != Severity.ERROR) {
                continue;
            }
            var name = MISSING.matcher(issue.toString());
            if (name.find()) {
                missing.computeIfAbsent(name.group(1), decision -> new LinkedHashSet<>()).add(name.group(2));
            } else {
                other = issue.toString();
            }
        }
        if (missing.isEmpty() && other != null) {
            throw new IllegalStateException(other);
        }
        return missing;
    }

    /** Camunda reads any variable it is given; DMN only what the decision requires. */
    private void declare(String decisionName, String name) {
        applied.add("input data the file does not declare");
        var namespace = document.getDocumentElement().getNamespaceURI();
        var id = "input_" + name.replaceAll("\\W", "_");
        if (all(document, "inputData").stream().noneMatch(input -> input.getAttribute("id").equals(id))) {
            var input = document.createElementNS(namespace, "inputData");
            input.setAttribute("id", id);
            input.setAttribute("name", name);
            var variable = document.createElementNS(namespace, "variable");
            variable.setAttribute("name", name);
            input.appendChild(variable);
            document.getDocumentElement().appendChild(input);
        }
        for (var decision : decisions) {
            if (decision.getAttribute("name").equals(decisionName)) {
                var logic = children(decision, "decisionTable").isEmpty() ? children(decision, "literalExpression")
                        : children(decision, "decisionTable");
                decision.insertBefore(requirement("requiredInput", id), logic.getFirst());
            }
        }
    }
}
