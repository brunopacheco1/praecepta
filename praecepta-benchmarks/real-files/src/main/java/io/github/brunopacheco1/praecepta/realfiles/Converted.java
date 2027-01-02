/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.realfiles;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.w3c.dom.Element;

import io.github.brunopacheco1.praecepta.camunda7.Camunda7Converter;
import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;

/**
 * A file written for Camunda 7 as {@code praecepta-camunda7} converts it, with nothing else done to it.
 *
 * @param dmn     the converted file
 * @param graph   the converted file's graph; null if Praecepta does not read it
 * @param changes what the converter says it changed, and could not
 */
record Converted(String dmn, DecisionGraph graph, List<String> changes) {

    /** What the lines of each kind of change hold. */
    private static final Map<String, String> KINDS = new LinkedHashMap<>();

    static {
        KINDS.put("NOT CONVERTED", "something not converted");
        KINDS.put("which the file does not declare", "data the file does not declare");
        KINDS.put("the variable Camunda 7 reads", "an input named only by camunda:inputVariable");
        KINDS.put("has no expression, and no rule tests it", "an input without an expression that no rule tests");
        KINDS.put("removed the list of input values", "a list of input values, which Camunda 7 ignores");
        KINDS.put("removed the type", "a type Camunda 7 ignores");
        KINDS.put("a line break within a string", "a line break within a string");
        KINDS.put("it now requires a decision of that", "a required decision read by its variable's or output's name");
        KINDS.put("the condition", "a condition that does not name ?");
        KINDS.put("its value may be of any type", "an input whose value may be of any type");
        KINDS.put("it is now converted to one", "a value the file does not show to have its declared type");
        KINDS.put("as Camunda 7 converts it to the type", "a text where the type is a boolean or a number");
    }

    static Converted of(Path file) throws IOException {
        Camunda7Converter.Conversion conversion;
        try (var dmn = Files.newInputStream(file)) {
            conversion = Camunda7Converter.convert(dmn);
        }
        DecisionGraph graph = null;
        try (var dmn = new ByteArrayInputStream(conversion.dmn().getBytes(StandardCharsets.UTF_8))) {
            graph = DecisionGraph.builder().model(DmnReader.readModel(dmn)).logValidationReport(false).build();
        } catch (InvalidDecisionTableException e) {
            // a line of the changes says so
        }
        return new Converted(conversion.dmn(), graph, conversion.changes());
    }

    /** The name a decision has in the graph. */
    static String name(Element decision) {
        var name = decision.getAttribute("name").strip();
        return name.isEmpty() ? decision.getAttribute("id") : name;
    }

    boolean evaluates(Element decision) {
        return graph != null && graph.canEvaluate(name(decision));
    }

    boolean complete() {
        return notConverted().isEmpty();
    }

    List<String> notConverted() {
        return changes.stream().filter(change -> change.startsWith("NOT CONVERTED")).toList();
    }

    /** The kinds of change the file needed; a line of no known kind is its own. */
    Set<String> kinds() {
        var kinds = new TreeSet<String>();
        changes.forEach(change -> kinds.add(KINDS.entrySet().stream().filter(kind -> change.contains(kind.getKey()))
                .map(Map.Entry::getValue).findFirst().orElse(change)));
        return kinds;
    }
}
