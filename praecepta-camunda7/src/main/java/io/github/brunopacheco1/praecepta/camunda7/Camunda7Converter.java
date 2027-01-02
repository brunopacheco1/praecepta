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
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;

/**
 * Converts a DMN file written for Camunda 7 into DMN that Praecepta reads, and that gives Camunda 7's results:
 * <pre>{@code
 * var conversion = Camunda7Converter.convert(Files.newInputStream(Path.of("fee.dmn")));
 * conversion.changes().forEach(System.out::println);
 * var graph = DecisionGraph.read(new ByteArrayInputStream(conversion.dmn().getBytes(StandardCharsets.UTF_8)));
 * }</pre>
 *
 * <p>Camunda 7 evaluates files that DMN does not allow, or that mean something else in DMN. The converter writes what
 * Camunda 7.24 does with them into the file, and lists each change; the user guide, under "Files from Camunda 7", has a table of
 * them: an input without an expression gets one, a value goes through the conversion to its type, a condition on other data
 * ({@code amount > 5} in an input entry) is written as one in DMN, which would otherwise compare its value with the input, and
 * data that the file reads but does not declare is declared as input data.
 *
 * <p>It does not rewrite FEEL otherwise: where Camunda's FEEL differs from DMN's, as in functions of its own, the expression
 * stays as it is. What the converter knows it cannot convert, it says, in a line that starts with {@code NOT CONVERTED}. The
 * guide has what may differ all the same, such as blank text.
 *
 * <p>The converter reads the file with the settings of Praecepta's own reader, runs nothing from it and opens nothing it
 * names. What is stable between versions is this method and the module's command, not the text they write: a
 * later version may convert a file differently, and the lines are for people to read.
 */
public final class Camunda7Converter {

    /**
     * The problems that keep Praecepta from evaluating a decision, or make it null whatever its inputs. {@link Kind#NEVER_WORKS} is
     * none: such a part, as a list compared with a string, did not work in Camunda 7 either, and what is around it does.
     */
    private static final Set<Kind> PROBLEMS = EnumSet.of(Kind.MISSING_REQUIREMENT, Kind.TYPE_MISMATCH,
            Kind.UNSUPPORTED_FEATURE, Kind.INVALID_EXPRESSION, Kind.ALWAYS_NULL);

    /** How the engine's message starts where it refuses a file for what a decision holds. */
    private static final Pattern REFUSED_PLACE = Pattern.compile("Decision ('[^']*')(, rule \\d+,)?");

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
     * Converts a file. Do so once: converting the result again mostly changes nothing, but may write an input or a type in another
     * way, and lists that too.
     *
     * @param dmn the file, which the caller closes
     * @throws InvalidDecisionTableException if it is not a DMN model, if it has a DTD, which is never read, or if converting it
     *                                       takes more than 50,000,000 steps, which are mostly the characters it writes;
     *                                       limit the size of files that others give you, and the time and memory you allow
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
        } catch (InvalidDecisionTableException | IllegalArgumentException e) {
            // the engine rejects some models with the latter, such as a function with two parameters of one name
            var refusal = String.valueOf(e.getMessage());
            if (!changes.isIncomplete(Changes.THE_FILE) && !isSaid(refusal, changes)) {
                changes.notConverted(Changes.THE_FILE, "Praecepta does not read it: " + refusal);
            }
            return;
        }
        // the graph's issues name their decision first, those of a decision's table do not
        var issues = new TreeMap<String, Kind>();
        graph.validationReport().issues().forEach(issue -> issues.put(String.valueOf(issue.detail()), issue.kind()));
        issues.forEach((detail, kind) -> {
            if (kind == Kind.DECISION_CYCLE) {
                changes.notConverted(Changes.THE_FILE, detail);
            }
        });
        for (var name : graph.decisions()) {
            var decision = "decision " + Changes.quoted(name);
            if (changes.isIncomplete(decision)) {
                continue;
            }
            var start = "decision '" + name + "'";
            issues.subMap(start, start + Character.MAX_VALUE).forEach((detail, kind) -> problem(decision, kind, detail, changes));
            if (graph.canEvaluate(name)) {
                graph.validationReport(name).issues().forEach(issue -> problem(decision, issue.kind(), String.valueOf(issue.detail()), changes));
            } else if (!changes.isIncomplete(decision)) {
                try {
                    graph.evaluate(name, Map.of()); // which evaluates nothing, but says why
                } catch (InvalidDecisionTableException e) {
                    changes.notConverted(decision, String.valueOf(e.getMessage()).replace("Decision '" + name + "' cannot", "cannot"));
                }
            }
        }
    }

    /** Whether a line says that the rule, or the input or the literal expression, for which the engine refuses the file was not converted. */
    private static boolean isSaid(String refusal, Changes changes) {
        var place = REFUSED_PLACE.matcher(refusal);
        if (!place.lookingAt()) {
            return false;
        }
        var decision = "decision " + place.group(1);
        return place.group(2) == null ? changes.isIncomplete(decision + ":") || changes.isIncomplete(decision + ", input")
                : changes.isIncomplete(decision + place.group(2));
    }

    private static void problem(String decision, Kind kind, String detail, Changes changes) {
        if (PROBLEMS.contains(kind)) {
            changes.notConverted(decision, detail);
        }
    }
}
