/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.realfiles;

import static io.github.brunopacheco1.praecepta.realfiles.Dmn.children;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.camunda.bpm.dmn.engine.DmnDecision;
import org.camunda.bpm.dmn.engine.DmnEngine;
import org.camunda.bpm.dmn.engine.DmnEngineConfiguration;
import org.camunda.bpm.dmn.engine.impl.DefaultDmnEngineConfiguration;
import org.w3c.dom.Element;

import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidInputException;

/**
 * The decision tables HMCTS (England and Wales' courts and tribunals) configures its task management with, on Camunda 7,
 * the engine they are written for, and on Praecepta. Camunda reads each file as published. Praecepta is first tried on the
 * file as published, then evaluates it with the {@link Adaptations} it needs.
 */
public final class CourtTables {

    /** Cases per rule of a table, and at least this many per table. */
    private static final double CASES_PER_RULE = 1.5;
    private static final int LEAST_CASES = 60;

    private final Map<String, Integer> totals = new LinkedHashMap<>();

    private CourtTables() {
        for (var name : List.of("files", "files read as tables, as published", "files read as a graph, as published", "files evaluated, adapted",
                "rules", "rules that fired", "cases", "same", "same but for a time's text", "different", "value outside the input values",
                "other rejected input", "rejected by Camunda")) {
            totals.put(name, 0);
        }
    }

    /** @param args a clone of one of HMCTS's repositories */
    public static void main(String[] args) throws Exception {
        List<Path> files;
        try (var walk = Files.walk(Path.of(args[0]))) {
            files = walk.filter(file -> file.toString().endsWith(".dmn")).sorted().toList();
        }
        var run = new CourtTables();
        for (var file : files) {
            run.compare(file);
        }
        run.totals.forEach((name, count) -> System.out.printf("TOTAL\t%s\t%d%n", name, count));
    }

    private void count(String name, int more) {
        totals.merge(name, more, Integer::sum);
    }

    private void compare(Path file) throws Exception {
        count("files", 1);
        count("files read as tables, as published", readsTables(file) ? 1 : 0);
        count("files read as a graph, as published", readsGraph(file) ? 1 : 0);
        var document = Dmn.parse(file);
        var decision = Dmn.all(document, "decision").getFirst();
        var table = children(decision, "decisionTable").getFirst();
        var inputs = new Inputs(document, table);
        var adaptations = new Adaptations(document);
        DecisionGraph graph;
        try {
            graph = adaptations.graph();
        } catch (RuntimeException e) {
            System.out.printf("FILE\t%s\tnot evaluated\tneeds %s\t%s%n", file.getFileName(), adaptations.applied(), oneLine(e.getMessage()));
            return;
        }
        count("files evaluated, adapted", 1);
        evaluate(file, decision, table, inputs, graph, adaptations);
    }

    private static boolean readsTables(Path file) throws IOException {
        try (var dmn = Files.newInputStream(file)) {
            DmnReader.readAll(dmn);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean readsGraph(Path file) throws IOException {
        try (var dmn = Files.newInputStream(file)) {
            var graph = DecisionGraph.builder().model(DmnReader.readModel(dmn)).logValidationReport(false).build();
            return graph.decisions().stream().allMatch(graph::canEvaluate);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void evaluate(Path file, Element decision, Element table, Inputs inputs, DecisionGraph graph, Adaptations adaptations) throws IOException {
        var matching = new ArrayList<String>();
        var camunda = camunda(matching);
        DmnDecision parsed;
        try (var dmn = Files.newInputStream(file)) {
            parsed = camunda.parseDecision(decision.getAttribute("id"), dmn);
        }
        var rules = children(table, "rule").stream().map(rule -> rule.getAttribute("id")).toList();
        var outputs = children(table, "output").stream().map(output -> output.getAttribute("name")).toList();
        var fired = new HashSet<String>();
        var outcomes = new LinkedHashMap<String, Integer>();
        String difference = null;
        int cases = (int) Math.max(LEAST_CASES, CASES_PER_RULE * rules.size());
        for (int i = 0; i < cases; i++) {
            var input = inputs.next();
            matching.clear();
            Object expected;
            try {
                expected = Values.comparable(camunda.evaluateDecisionTable(parsed, new HashMap<>(input)).getResultList());
            } catch (RuntimeException e) {
                outcomes.merge("rejected by Camunda", 1, Integer::sum);
                continue;
            }
            fired.addAll(matching);
            String outcome;
            try {
                var given = Values.comparable(rows(graph.evaluate(decision.getAttribute("name"), input), outputs));
                outcome = expected.equals(given) ? "same"
                        : Values.withSeconds(expected).equals(Values.withSeconds(given)) ? "same but for a time's text" : "different";
                if (outcome.equals("different") && difference == null) {
                    difference = "input %s, Camunda %s, Praecepta %s".formatted(input, expected, given);
                }
            } catch (InvalidInputException e) {
                outcome = String.valueOf(e.getMessage()).contains("is not one of") ? "value outside the input values" : "other rejected input";
            }
            outcomes.merge(outcome, 1, Integer::sum);
        }
        fired.retainAll(rules);
        count("rules", rules.size());
        count("rules that fired", fired.size());
        count("cases", cases);
        outcomes.forEach(this::count);
        System.out.printf("FILE\t%s\t%d rules, %d fired\t%d cases: %s\tneeds %s%n", file.getFileName(), rules.size(), fired.size(), cases, outcomes,
                adaptations.applied());
        if (difference != null) {
            System.out.printf("DIFFERENT\t%s\t%s%n", file.getFileName(), oneLine(difference));
        }
    }

    /** Camunda 7 with FEEL, as HMCTS's own tests set it up, noting the rules each evaluation matches. */
    private static DmnEngine camunda(List<String> matching) {
        var configuration = (DefaultDmnEngineConfiguration) DmnEngineConfiguration.createDefaultDmnEngineConfiguration();
        configuration.getCustomPostDecisionTableEvaluationListeners()
                .add(event -> event.getMatchingRules().forEach(rule -> matching.add(rule.getId())));
        return configuration.buildEngine();
    }

    /** A table's value as Camunda gives it: a context per matching rule. */
    private static List<?> rows(Object value, List<String> outputs) {
        var results = value == null ? List.of() : value instanceof List<?> list ? list : List.of(value);
        return outputs.size() > 1 ? results : results.stream().map(result -> Collections.singletonMap(outputs.getFirst(), result)).toList();
    }

    private static String oneLine(String text) {
        var line = String.valueOf(text).replaceAll("\\s+", " ");
        return line.length() > 1500 ? line.substring(0, 1500) + "…" : line;
    }
}
