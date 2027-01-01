/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.realfiles;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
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
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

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
    /** A function in Java that one model of the toolkit's API uses, and no benefit does. */
    private static final Pattern JAVA_FUNCTION = Pattern.compile(
            "(?s)<dmn:businessKnowledgeModel id=\"_INVOKE-DECISION-SERVICE-BKM\".*?</dmn:businessKnowledgeModel>");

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
        run.praecepta("as published", cases, false, false);
        run.praecepta("adapted", cases, true, false);
        run.praecepta("adapted, missing entries given as null", cases, true, true);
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

    private void praecepta(String stage, List<Case> cases, boolean adapted, boolean missingAsNull) throws IOException {
        int read = 0;
        int met = 0;
        for (var file : files) {
            try {
                var graph = graph(file, adapted);
                read += graph.validationReport().issues().stream().anyMatch(issue -> issue.severity() == Severity.ERROR) ? 0 : 1;
            } catch (RuntimeException e) {
                System.out.printf("NOT READ\t%s\t%s\t%s%n", stage, models.relativize(file), e.getMessage());
            }
        }
        for (var one : cases) {
            DecisionGraph graph;
            try {
                graph = graph(file(one), adapted);
            } catch (RuntimeException e) {
                continue; // reported above
            }
            var input = new LinkedHashMap<String, Object>();
            one.input().forEach((name, value) -> input.put(name, missingAsNull ? withMissing(value, graph.inputData().get(name)) : value));
            var service = graph.decisionServices().stream().filter(name -> !name.contains(".") && name.endsWith("Service")).findFirst().orElseThrow();
            var outcome = graph.evaluateService(service, input);
            met += met("Praecepta, " + stage, one, outcome.value(), outcome.errors().toString());
        }
        total("models read by Praecepta, " + stage, read);
        total("expected results met by Praecepta, " + stage, met);
    }

    private DecisionGraph graph(Path file, boolean adapted) throws IOException {
        try (var dmn = open(file, adapted)) {
            var model = DmnReader.readModel(dmn, (namespace, location) -> byNamespace.containsKey(namespace)
                    ? open(byNamespace.get(namespace), adapted) : null);
            return DecisionGraph.builder().model(model).logValidationReport(false).build();
        }
    }

    /** A model without the function in Java that it does not use, and without {@code typeRef="context"}. */
    private static InputStream open(Path file, boolean adapted) throws IOException {
        if (!adapted) {
            return Files.newInputStream(file);
        }
        var dmn = JAVA_FUNCTION.matcher(Files.readString(file)).replaceAll("").replace(" typeRef=\"context\"", "");
        return new ByteArrayInputStream(dmn.getBytes(StandardCharsets.UTF_8));
    }

    /** A value whose contexts have every entry their type declares, null where the request leaves one out. */
    private static Object withMissing(Object value, FeelType type) {
        if (type instanceof FeelType.Context(var components) && value instanceof Map<?, ?> context) {
            var entries = new LinkedHashMap<String, Object>();
            components.keySet().forEach(name -> entries.put(name, null));
            context.forEach((name, entry) -> entries.put(String.valueOf(name), withMissing(entry, components.get(name))));
            return entries;
        }
        if (type instanceof FeelType.ListOf(var element) && value instanceof List<?> list) {
            var elements = new ArrayList<Object>();
            list.forEach(one -> elements.add(withMissing(one, element)));
            return elements;
        }
        return value;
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
