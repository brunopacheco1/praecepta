/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import io.github.brunopacheco1.praecepta.camunda7.Camunda7Converter.Conversion;
import io.github.brunopacheco1.praecepta.engine.DecisionGraph;

/** Small DMN files as Camunda's Modeler writes them, and what Praecepta makes of them converted. */
final class Files7 {

    static final String DMN_1_3 = "https://www.omg.org/spec/DMN/20191111/MODEL/";

    private Files7() {
    }

    static String model(String... elements) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="%s" xmlns:camunda="http://camunda.org/schema/1.0/dmn" id="model" name="Model" namespace="urn:model">
                  %s
                </definitions>
                """.formatted(DMN_1_3, String.join("\n  ", elements));
    }

    /** A decision table of every matching rule, named and identified by {@code name}. */
    static String table(String name, String... parts) {
        return decision(name, "<decisionTable hitPolicy=\"COLLECT\">" + String.join("\n", parts) + "</decisionTable>");
    }

    static String decision(String name, String content) {
        return "<decision id=\"%s\" name=\"%s\">%s</decision>".formatted(name, name, content);
    }

    /** A decision that requires others, which come before its own logic. */
    static String requiring(String decision, String... required) {
        var requirements = new StringBuilder();
        for (var name : required) {
            requirements.append("<informationRequirement><requiredDecision href=\"#").append(name).append("\" /></informationRequirement>");
        }
        return decision.replaceFirst(">", ">" + requirements);
    }

    static String literal(String name, String variable, String typeRef, String expression) {
        return decision(name, "<variable name=\"%s\"%s /><literalExpression><text>%s</text></literalExpression>"
                .formatted(variable, type(typeRef), escaped(expression)));
    }

    static String input(String expression, String typeRef) {
        return input("", expression, typeRef);
    }

    /** @param variable what {@code camunda:inputVariable} names; empty for none */
    static String input(String variable, String expression, String typeRef) {
        return "<input%s><inputExpression%s><text>%s</text></inputExpression></input>"
                .formatted(variable.isEmpty() ? "" : " camunda:inputVariable=\"" + variable + "\"", type(typeRef), escaped(expression));
    }

    static String output(String name, String typeRef) {
        return "<output name=\"%s\"%s />".formatted(name, type(typeRef));
    }

    /** A rule of its input entries, then its output entries. */
    static String rule(List<String> inputs, String... outputs) {
        var rule = new StringBuilder("<rule>");
        inputs.forEach(entry -> rule.append("<inputEntry><text>").append(escaped(entry)).append("</text></inputEntry>"));
        for (var entry : outputs) {
            rule.append("<outputEntry><text>").append(escaped(entry)).append("</text></outputEntry>");
        }
        return rule.append("</rule>").toString();
    }

    private static String type(String typeRef) {
        return typeRef.isEmpty() ? "" : " typeRef=\"" + typeRef + "\"";
    }

    private static String escaped(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static Conversion convert(String dmn) {
        return Camunda7Converter.convert(new ByteArrayInputStream(dmn.getBytes(StandardCharsets.UTF_8)));
    }

    static DecisionGraph graph(Conversion conversion) {
        return DecisionGraph.read(new ByteArrayInputStream(conversion.dmn().getBytes(StandardCharsets.UTF_8)));
    }

    /** A decision's value, from the file converted. */
    static Object evaluate(String dmn, String decision, Map<String, ?> input) {
        return graph(convert(dmn)).evaluate(decision, input);
    }
}
