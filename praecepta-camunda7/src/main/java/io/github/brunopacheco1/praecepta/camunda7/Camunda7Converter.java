/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;

/**
 * Converts a DMN file written for Camunda 7 into DMN 1.3 that Praecepta reads, and that gives Camunda 7's results:
 * <pre>{@code
 * var conversion = Camunda7Converter.convert(Files.newInputStream(Path.of("fee.dmn")));
 * conversion.changes().forEach(System.out::println);
 * var graph = DecisionGraph.read(new ByteArrayInputStream(conversion.dmn().getBytes(StandardCharsets.UTF_8)));
 * }</pre>
 *
 * <p>Camunda 7 evaluates files that DMN does not allow, or that mean something else in DMN. The converter writes what
 * Camunda 7.24 does with them into the file, and lists each change:
 * <ul>
 * <li>a line break within a string becomes {@code \n};</li>
 * <li>a type the file does not define goes, and a type Camunda ignores becomes the one the cells test;</li>
 * <li>{@code "true"} in a boolean output becomes {@code true}, and {@code "12"} in an integer output {@code 12};</li>
 * <li>an input without an expression reads the variable {@code camunda:inputVariable} names;</li>
 * <li>lists of allowed input values, and default outputs, which Camunda ignores, go;</li>
 * <li>a condition on other data ({@code amount > 5} in an input entry) is written as one in DMN, which would otherwise
 * compare its value with the input;</li>
 * <li>a required decision read by the name of one of its outputs, or of its variable, gets a decision of that name;</li>
 * <li>data the file reads but does not declare is declared as input data.</li>
 * </ul>
 * It does not rewrite FEEL otherwise: where Camunda's FEEL differs from DMN's, as in functions of its own, the expression
 * stays as it is. What the converter knows it cannot convert, it says, in a line that starts with {@code NOT CONVERTED}.
 *
 * <p>The converter reads the file with the settings of Praecepta's own reader, runs nothing from it and opens nothing it
 * names. What is stable between versions is this method and the command, {@code java -jar}, not the text they write: a
 * later version may convert a file differently, and the lines are for people to read.
 */
public final class Camunda7Converter {

    /** The problems that keep Praecepta from evaluating a decision, or make it null whatever its inputs. */
    private static final Set<Kind> PROBLEMS = EnumSet.of(Kind.MISSING_REQUIREMENT, Kind.TYPE_MISMATCH,
            Kind.UNSUPPORTED_FEATURE, Kind.INVALID_EXPRESSION, Kind.ALWAYS_NULL);

    private Camunda7Converter() {
    }

    /**
     * A converted file.
     *
     * @param dmn     the DMN, whose XML declaration says it is in UTF-8
     * @param changes what was changed, and what could not be, a line each, which names the decision, the rule or input,
     *                and why; empty if Praecepta reads the file as Camunda 7 does
     */
    public record Conversion(String dmn, List<String> changes) {
        public Conversion {
            changes = List.copyOf(changes);
        }

        /** Whether all of the file was converted: no line says that something was not. */
        public boolean isComplete() {
            return changes.stream().noneMatch(change -> change.startsWith(Changes.NOT_CONVERTED));
        }
    }

    /**
     * Converts a file. Converting the result again changes nothing.
     *
     * @param dmn the file, which the caller closes
     * @throws InvalidDecisionTableException if it is not a DMN model, or has a DTD, which is never read
     */
    public static Conversion convert(InputStream dmn) {
        var root = DmnXml.parse(dmn);
        var changes = new Changes();
        new ModelConverter(root, changes).convert();
        var converted = XmlWriter.write(root.getOwnerDocument());
        check(converted, changes);
        return new Conversion(converted, changes.lines());
    }

    /** Reads the converted file as an application does, and says what is still wrong with it, where no line does yet. */
    private static void check(String dmn, Changes changes) {
        DecisionGraph graph;
        try {
            var model = DmnReader.readModel(new ByteArrayInputStream(dmn.getBytes(StandardCharsets.UTF_8)));
            graph = DecisionGraph.builder().model(model).logValidationReport(false).build();
        } catch (InvalidDecisionTableException e) {
            if (!changes.isIncomplete("")) {
                changes.notConverted("the file", "Praecepta does not read it: " + e.getMessage());
            }
            return;
        }
        graph.validationReport().issues().stream().filter(issue -> issue.kind() == Kind.DECISION_CYCLE)
                .forEach(issue -> changes.notConverted("the file", issue.detail()));
        for (var name : graph.decisions()) {
            var decision = "decision " + Changes.quoted(name);
            if (changes.isIncomplete(decision)) {
                continue;
            }
            // the graph's issues name their decision first, those of a decision's table do not
            Stream.concat(graph.validationReport().issues().stream().filter(issue -> issue.detail().startsWith("decision '" + name + "'")),
                            graph.canEvaluate(name) ? graph.validationReport(name).issues().stream() : Stream.empty())
                    .filter(issue -> PROBLEMS.contains(issue.kind()))
                    .forEach(issue -> changes.notConverted(decision, issue.detail()));
        }
    }
}
