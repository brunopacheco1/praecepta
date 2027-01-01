/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.realfiles;

import static io.github.brunopacheco1.praecepta.realfiles.Dmn.children;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.w3c.dom.Element;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.brunopacheco1.praecepta.engine.DecisionGraph;

/**
 * Gives Praecepta the inputs of HMCTS's own tests, which {@code record-hmcts.sh} recorded with their results on Camunda 7.
 * Praecepta reads each file with the {@link Adaptations} it needs, as in {@link CourtTables}.
 *
 * <p>Some results depend on the day ({@code today()}): replay a recording on the day it was made, or set the clock to it.
 */
public final class CourtRecordings {

    private static final List<String> OUTCOMES = List.of("same", "same but for a time's text", Comparison.DIFFERENT,
            "value outside the input values", "other rejected input", "rejected by Camunda", "file not evaluated by Praecepta");

    /** A decision table of a file, ready to evaluate; no graph if Praecepta does not evaluate the file. */
    private record Table(Path file, DecisionGraph graph, Element decision, String problem) {
    }

    private final Map<String, Integer> totals = new LinkedHashMap<>();

    private CourtRecordings() {
        List.of("evaluations recorded", "different inputs").forEach(name -> totals.put(name, 0));
        OUTCOMES.forEach(name -> totals.put(name, 0));
    }

    /** @param args the directory of HMCTS's clones, and that of the recordings, one {@code .jsonl} per clone */
    public static void main(String[] args) throws Exception {
        var run = new CourtRecordings();
        List<Path> clones;
        try (var list = Files.list(Path.of(args[0]))) {
            clones = list.filter(Files::isDirectory).sorted().toList();
        }
        for (var clone : clones) {
            var recording = Path.of(args[1]).resolve(clone.getFileName() + ".jsonl");
            if (Files.exists(recording)) {
                run.replay(tables(clone), recording);
            }
        }
        run.totals.forEach((name, count) -> System.out.printf("TOTAL\t%s\t%d%n", name, count));
    }

    /** The clone's decision tables, by their decisions' ids, which Camunda evaluates them by. */
    private static Map<String, Table> tables(Path clone) throws Exception {
        List<Path> files;
        try (var walk = Files.walk(clone.resolve("src/main/resources"))) {
            files = walk.filter(file -> file.toString().endsWith(".dmn")).sorted().toList();
        }
        var tables = new HashMap<String, Table>();
        for (var file : files) {
            var document = Dmn.parse(file);
            DecisionGraph graph = null;
            String problem = null;
            try {
                graph = new Adaptations(document).graph();
            } catch (RuntimeException e) {
                problem = CourtTables.oneLine(e.getMessage());
            }
            for (var decision : Dmn.all(document, "decision")) {
                // after the adaptations, which may have renamed it
                tables.put(decision.getAttribute("id"), new Table(file, graph, decision, problem));
            }
        }
        return tables;
    }

    private void replay(Map<String, Table> tables, Path recording) throws Exception {
        var json = new ObjectMapper();
        var recorded = LocalDate.ofInstant(Files.getLastModifiedTime(recording).toInstant(), ZoneId.systemDefault());
        var seen = new HashSet<String>();
        var outcomes = new LinkedHashMap<String, Map<String, Integer>>();
        var differences = new LinkedHashMap<String, String>();
        try (var lines = Files.newBufferedReader(recording)) {
            for (var line = lines.readLine(); line != null; line = lines.readLine()) {
                totals.merge("evaluations recorded", 1, Integer::sum);
                var evaluation = json.readValue(line, Map.class);
                var id = String.valueOf(evaluation.get("decision"));
                if (!seen.add(id + evaluation.get("input"))) {
                    continue;
                }
                totals.merge("different inputs", 1, Integer::sum);
                var outcome = outcome(tables.get(id), evaluation, id, recorded, differences);
                totals.merge(outcome, 1, Integer::sum);
                outcomes.computeIfAbsent(id, one -> new LinkedHashMap<>()).merge(outcome, 1, Integer::sum);
            }
        }
        outcomes.forEach((id, counts) -> {
            var table = tables.get(id);
            System.out.printf("DECISION\t%s\t%s\t%s%n", id, counts, table == null || table.problem() == null ? "" : table.problem());
        });
        differences.forEach((id, difference) -> System.out.printf("DIFFERENT\t%s\t%s%n", id, difference));
    }

    private static String outcome(Table table, Map<?, ?> evaluation, String id, LocalDate recorded, Map<String, String> differences) {
        if (evaluation.containsKey("error")) {
            return "rejected by Camunda";
        }
        if (table == null || table.graph() == null) {
            return "file not evaluated by Praecepta";
        }
        var outputs = children(children(table.decision(), "decisionTable").getFirst(), "output").stream()
                .map(output -> output.getAttribute("name")).toList();
        var input = new LinkedHashMap<String, Object>();
        ((Map<?, ?>) evaluation.get("input")).forEach((name, value) -> input.put(String.valueOf(name), value(value)));
        var expected = Values.comparable(value(evaluation.get("result")));
        var comparison = Comparison.of(expected, table.graph(), table.decision().getAttribute("name"), input, outputs);
        if (comparison.outcome().equals(Comparison.DIFFERENT)
                && Values.withoutMinutesOf(recorded, expected).equals(Values.withoutMinutesOf(LocalDate.now(), comparison.given()))) {
            return "same but for a time's text";
        }
        if (comparison.outcome().equals(Comparison.DIFFERENT)) {
            differences.putIfAbsent(id, CourtTables.oneLine("input %s, Camunda %s, Praecepta %s".formatted(input, expected, comparison.given())));
        }
        return comparison.outcome();
    }

    /** A recorded value as the test gave it. */
    private static Object value(Object json) {
        return switch (json) {
            case null -> null;
            case Map<?, ?> typed when typed.containsKey("$class") -> typed(String.valueOf(typed.get("$class")), String.valueOf(typed.get("text")));
            case Map<?, ?> map -> {
                var entries = new LinkedHashMap<String, Object>();
                map.forEach((name, entry) -> entries.put(String.valueOf(name), value(entry)));
                yield entries;
            }
            case List<?> list -> {
                var elements = new ArrayList<Object>();
                list.forEach(element -> elements.add(value(element)));
                yield elements;
            }
            default -> json;
        };
    }

    private static Object typed(String type, String text) {
        return switch (type) {
            case "number" -> new BigDecimal(text);
            case "LocalDate" -> LocalDate.parse(text);
            case "LocalTime" -> LocalTime.parse(text);
            case "LocalDateTime" -> LocalDateTime.parse(text);
            case "OffsetDateTime" -> OffsetDateTime.parse(text);
            case "ZonedDateTime" -> ZonedDateTime.parse(text);
            default -> text; // an enum or a class of the tests' own, whose text their tables read
        };
    }
}
