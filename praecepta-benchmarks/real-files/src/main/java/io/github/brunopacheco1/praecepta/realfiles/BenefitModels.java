/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.realfiles;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import org.kie.dmn.api.core.DMNModel;
import org.kie.dmn.api.core.DMNRuntime;
import org.kie.dmn.core.internal.utils.DMNRuntimeBuilder;
import org.kie.internal.io.ResourceFactory;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;

/**
 * The benefit rules of Code for Philly's Benefit Decision Toolkit, which Philadelphia's property tax relief screener is
 * built with, on Drools, the engine they are written for, and on Praecepta. The toolkit's own API tests give the inputs
 * and the results expected; they are read as data, and none of its code runs.
 */
public final class BenefitModels {

    private static final Pattern URL = Pattern.compile("url: \\{\\{host}}/(\\S+)");
    private static final Pattern BODY = Pattern.compile("(?ms)^body:json \\{\\n(.*?)^}");
    private static final Pattern ASSERTIONS = Pattern.compile("(?ms)^assert \\{\\n(.*?)^}");
    private static final Pattern ASSERTION = Pattern.compile("(?m)^\\s*res\\.body\\.([\\w.]+): eq (.*)$");
    /** One request of the toolkit's tests. */
    private record Case(String name, String model, Map<String, Object> input, Map<String, String> expected) {
    }

    private final Path models;
    private final List<Path> files;
    private final Map<String, Path> byNamespace = new LinkedHashMap<>();

    private BenefitModels(Path library) throws IOException {
        models = library.resolve("src/main/resources");
        files = files(models, ".dmn");
        for (var file : files) {
            try (var dmn = Files.newInputStream(file)) {
                byNamespace.put(DmnReader.namespace(dmn), file);
            }
        }
    }

    /** @param args the toolkit's {@code library-api} directory */
    public static void main(String[] args) throws Exception {
        var library = Path.of(args[0]);
        var run = new BenefitModels(library);
        var cases = cases(library.resolve("test"));
        int expected = cases.stream().mapToInt(one -> one.expected().size()).sum();
        total("models", run.files.size());
        total("requests", cases.size());
        total("expected results", expected);
        total("expected results met by Drools", run.drools(cases));
        run.praecepta("without a list of Java functions", cases, null);
        run.praecepta("with an empty list", cases, ExternalFunctions.builder().build());
    }

    private static void total(String name, int count) {
        System.out.printf("TOTAL\t%s\t%d%n", name, count);
    }

    private static List<Path> files(Path directory, String extension) throws IOException {
        try (var walk = Files.walk(directory)) {
            return walk.filter(file -> file.toString().endsWith(extension)).sorted().toList();
        }
    }

    private static List<Case> cases(Path tests) throws IOException {
        var json = new ObjectMapper();
        var cases = new ArrayList<Case>();
        for (var file : files(tests, ".bru")) {
            var request = Files.readString(file);
            var url = URL.matcher(request);
            var body = BODY.matcher(request);
            if (!url.find() || !body.find()) {
                continue;
            }
            var expected = new LinkedHashMap<String, String>();
            var assertions = ASSERTIONS.matcher(request);
            if (assertions.find()) {
                ASSERTION.matcher(assertions.group(1)).results().forEach(one -> expected.put(one.group(1), one.group(2).strip()));
            }
            var input = new LinkedHashMap<String, Object>();
            json.readValue(body.group(1), Map.class).forEach((name, value) -> input.put(String.valueOf(name), feel(value)));
            cases.add(new Case(tests.relativize(file).toString(), url.group(1), input, expected));
        }
        return cases;
    }

    /** JSON as the toolkit's service gives it to its engine: numbers as decimals, dates as dates. */
    private static Object feel(Object json) {
        return switch (json) {
            case null -> null;
            case Map<?, ?> context -> {
                var entries = new LinkedHashMap<String, Object>();
                context.forEach((name, value) -> entries.put(String.valueOf(name), feel(value)));
                yield entries;
            }
            case List<?> list -> {
                var elements = new ArrayList<Object>();
                list.forEach(element -> elements.add(feel(element)));
                yield elements;
            }
            case Number number -> new BigDecimal(number.toString());
            case String text when text.matches("\\d{4}-\\d\\d-\\d\\d") -> LocalDate.parse(text);
            default -> json;
        };
    }

    private int drools(List<Case> cases) throws IOException {
        DMNRuntime runtime = DMNRuntimeBuilder.fromDefaults().buildConfiguration()
                .fromResources(files.stream().map(file -> ResourceFactory.newFileResource(file.toFile())).toList())
                .getOrElseThrow(IllegalStateException::new);
        int met = 0;
        for (var one : cases) {
            DMNModel model = runtime.getModels().stream().filter(candidate -> file(one).equals(byNamespace.get(candidate.getNamespace())))
                    .findFirst().orElseThrow();
            var context = runtime.newContext();
            one.input().forEach(context::set);
            met += met("Drools", one, runtime.evaluateDecisionService(model, context, model.getName() + "Service").getContext().getAll(), "");
        }
        return met;
    }

    private Path file(Case one) {
        return models.resolve(one.model() + ".dmn");
    }

    private void praecepta(String stage, List<Case> cases, ExternalFunctions functions) throws IOException {
        int loaded = 0;
        int read = 0;
        int met = 0;
        for (var file : files) {
            try {
                var errors = graph(file, functions).validationReport().issues().stream().filter(issue -> issue.severity() == Severity.ERROR).toList();
                loaded++;
                read += errors.isEmpty() ? 1 : 0;
                errors.forEach(error -> System.out.printf("ERROR\t%s\t%s\t%s%n", stage, models.relativize(file), error));
            } catch (RuntimeException e) {
                System.out.printf("NOT READ\t%s\t%s\t%s%n", stage, models.relativize(file), e.getMessage());
            }
        }
        for (var one : cases) {
            DecisionGraph graph;
            try {
                graph = graph(file(one), functions);
            } catch (RuntimeException e) {
                continue; // reported above
            }
            var service = graph.decisionServices().stream().filter(name -> !name.contains(".") && name.endsWith("Service")).findFirst().orElseThrow();
            var outcome = graph.evaluateService(service, one.input());
            met += met("Praecepta, " + stage, one, outcome.value(), outcome.errors().toString());
        }
        total("models loaded by Praecepta, " + stage, loaded);
        total("models without an error in Praecepta, " + stage, read);
        total("expected results met by Praecepta, " + stage, met);
    }

    /** @param functions the Java functions models may call; null for no list, as an application without the setting */
    private DecisionGraph graph(Path file, ExternalFunctions functions) throws IOException {
        try (var dmn = Files.newInputStream(file)) {
            var model = DmnReader.readModel(dmn, (namespace, location) -> byNamespace.containsKey(namespace)
                    ? Files.newInputStream(byNamespace.get(namespace)) : null, functions);
            return DecisionGraph.builder().externalFunctions(functions).model(model).logValidationReport(false).build();
        }
    }

    /** How many of a request's expected results an engine's value meets. */
    private static int met(String engine, Case one, Object value, String errors) {
        int met = 0;
        for (var expected : one.expected().entrySet()) {
            var given = value;
            for (var name : expected.getKey().split("\\.")) {
                given = given instanceof Map<?, ?> context ? context.get(name) : null;
            }
            if (Objects.equals(String.valueOf(given), expected.getValue())) {
                met++;
            } else {
                System.out.printf("DIFFERENT\t%s\t%s\t%s: expected %s, got %s\t%s%n", engine, one.name(), expected.getKey(), expected.getValue(),
                        given, errors);
            }
        }
        return met;
    }
}
