/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.realfiles;

import static io.github.brunopacheco1.praecepta.realfiles.Dmn.children;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.camunda.bpm.dmn.engine.DmnDecision;
import org.camunda.bpm.dmn.engine.DmnEngine;
import org.camunda.bpm.dmn.engine.DmnEngineConfiguration;
import org.camunda.bpm.dmn.engine.impl.DefaultDmnEngineConfiguration;
import org.w3c.dom.Element;

import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.ValidationReport;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.integration.Decisions;
import io.github.brunopacheco1.praecepta.integration.DecisionsException;
import io.github.brunopacheco1.praecepta.integration.TableSource;

/**
 * The decision tables HMCTS (England and Wales' courts and tribunals) configures its task management with, on Camunda 7,
 * the engine they are written for, and on Praecepta. Camunda reads each file as published. Praecepta is first tried on the
 * file as published, then evaluates it as {@code praecepta-camunda7} converts it ({@link Converted}).
 */
public final class CourtTables {

    /** Cases per rule of a table, and at least this many per table. */
    private static final double CASES_PER_RULE = 1.5;
    private static final int LEAST_CASES = 60;

    private final Map<String, Integer> totals = new LinkedHashMap<>();
    private final Map<String, Integer> kinds = new TreeMap<>();

    private CourtTables() {
        for (var name : List.of("files", "files read as tables, as published", "files read as a graph, as published",
                "files an application loads, as published", "of them with a warning of a cell that matches nothing",
                "such cells", "files converted", "files converted completely", "files an application loads, converted",
                "files evaluated, converted", "rules", "rules that fired", "cases", "same", "same but for a time's text", "different",
                "value outside the input values", "other rejected input", "rejected by Camunda")) {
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
        run.kinds.forEach((kind, count) -> System.out.printf("NEEDS\t%s\t%d%n", kind, count));
        run.totals.forEach((name, count) -> System.out.printf("TOTAL\t%s\t%d%n", name, count));
    }

    private void count(String name, int more) {
        totals.merge(name, more, Integer::sum);
    }

    private void compare(Path file) throws Exception {
        count("files", 1);
        count("files read as tables, as published", readsTables(file) ? 1 : 0);
        count("files read as a graph, as published", readsGraph(file) ? 1 : 0);
        load(file);
        var document = Dmn.parse(file);
        var decision = Dmn.all(document, "decision").getFirst();
        var table = children(decision, "decisionTable").getFirst();
        var inputs = new Inputs(document, table);
        var converted = Converted.of(file);
        converted.kinds().forEach(kind -> kinds.merge(kind, 1, Integer::sum));
        converted.notConverted().forEach(line -> System.out.printf("LINE\t%s\t%s%n", file.getFileName(), line));
        count("files converted", 1);
        count("files converted completely", converted.complete() ? 1 : 0);
        var loaded = decisions(file.getFileName() + " converted", converted.dmn().getBytes(StandardCharsets.UTF_8));
        count("files an application loads, converted", loaded == null ? 0 : 1);
        if (!converted.evaluates(decision)) {
            System.out.printf("FILE\t%s\tnot evaluated\tneeds %s%n", file.getFileName(), converted.kinds());
            return;
        }
        count("files evaluated, converted", 1);
        evaluate(file, decision, table, inputs, converted);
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

    /** What the framework modules load of a file; null if they reject it. */
    private static Decisions decisions(String name, byte[] dmn) {
        try {
            return Decisions.load(List.of(TableSource.of(name, dmn)), ValidationReport.Severity.ERROR, false);
        } catch (DecisionsException e) {
            System.out.printf("NOT LOADED\t%s\t%s%n", name, oneLine(e.getMessage()));
            return null;
        }
    }

    /** The file as published, as an application loads it: its warnings of cells that match nothing, if it loads. */
    private void load(Path file) throws IOException {
        var decisions = decisions(file.getFileName().toString(), Files.readAllBytes(file));
        if (decisions == null) {
            return;
        }
        count("files an application loads, as published", 1);
        var unmatchable = decisions.all().stream().flatMap(decision -> decision.report().issues().stream())
                .filter(issue -> issue.kind() == ValidationReport.Kind.UNMATCHABLE_CELL).toList();
        unmatchable.forEach(issue -> System.out.printf("WARNING\t%s\t%s%n", file.getFileName(), oneLine(issue.detail())));
        count("of them with a warning of a cell that matches nothing", unmatchable.isEmpty() ? 0 : 1);
        count("such cells", unmatchable.size());
    }

    private void evaluate(Path file, Element decision, Element table, Inputs inputs, Converted converted) throws IOException {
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
        var differences = new ArrayList<String>();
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
            var comparison = Comparison.of(expected, converted.graph(), Converted.name(decision), input, outputs);
            var outcome = comparison.outcome();
            if (outcome.equals(Comparison.DIFFERENT)) {
                differences.add("input %s, Camunda %s, Praecepta %s".formatted(input, expected, comparison.given()));
            }
            outcomes.merge(outcome, 1, Integer::sum);
        }
        fired.retainAll(rules);
        count("rules", rules.size());
        count("rules that fired", fired.size());
        count("cases", cases);
        outcomes.forEach(this::count);
        System.out.printf("FILE\t%s\t%d rules, %d fired\t%d cases: %s\tneeds %s%n", file.getFileName(), rules.size(), fired.size(), cases, outcomes,
                converted.kinds());
        differences.forEach(difference -> System.out.printf("DIFFERENT\t%s\t%s%n", file.getFileName(), oneLine(difference)));
    }

    /** Camunda 7 with FEEL, as HMCTS's own tests set it up, noting the rules each evaluation matches. */
    private static DmnEngine camunda(List<String> matching) {
        var configuration = (DefaultDmnEngineConfiguration) DmnEngineConfiguration.createDefaultDmnEngineConfiguration();
        configuration.getCustomPostDecisionTableEvaluationListeners()
                .add(event -> event.getMatchingRules().forEach(rule -> matching.add(rule.getId())));
        return configuration.buildEngine();
    }

    static String oneLine(String text) {
        var line = String.valueOf(text).replaceAll("\\s+", " ");
        return line.length() > 1500 ? line.substring(0, 1500) + "…" : line;
    }
}
