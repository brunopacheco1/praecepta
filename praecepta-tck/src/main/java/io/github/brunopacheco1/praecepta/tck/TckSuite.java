/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.tck;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.w3c.dom.Element;
import org.jspecify.annotations.NullUnmarked;

/**
 * The result nodes of the kit's test files, read from a copy of its {@code TestCases} directory: the one the module's
 * tests carry (src/test/resources/tck), or a checkout of dmn-tck/tck.
 */
// internal, and not null-checked: it carries the null values that DMN and the kit's files have (package-info)
@NullUnmarked
final class TckSuite {

    /** What a test case invokes, from its {@code type}. */
    enum Invocable {
        DECISION,
        DECISION_SERVICE,
        KNOWLEDGE_MODEL;

        static Invocable of(String type) {
            return switch (type) {
                case "decisionService" -> DECISION_SERVICE;
                case "bkm" -> KNOWLEDGE_MODEL;
                default -> DECISION;
            };
        }
    }

    /**
     * One result node: a decision evaluated with a test case's inputs (or, for a test case of another
     * {@link Invocable}, that decision service or knowledge model invoked with them).
     *
     * @param testCase  the TCK test case directory, {@code compliance-level-3/0004-lending}
     * @param testFile  the test file's name, {@code 0004-lending-test-01.xml}
     * @param id        the id of the test case in its file
     * @param kind      what the test case invokes
     * @param invocable the decision service or knowledge model the test case invokes; empty for a decision
     * @param decision  the result node's name: a decision, or what the test case invokes
     * @param model     the DMN file the test file names
     */
    record Check(String testCase, String testFile, String id, Invocable kind, String invocable, String decision, Path model,
                 Map<String, TckValue> inputs, TckValue expected, boolean expectsError) {

        String label() {
            return testFile + " #" + id + " " + decision;
        }

        /** The same check, of the node under the name the graph gives it. */
        Check named(String name) {
            return new Check(testCase, testFile, id, kind, invocable, name, model, inputs, expected, expectsError);
        }

        /** The node's key in the baseline: unique in the kit, and stable while the kit's files are. */
        String key() {
            return testCase + "/" + label();
        }

        /** The compliance level, 2 or 3. */
        int level() {
            return testCase.startsWith("compliance-level-2/") ? 2 : 3;
        }
    }

    private TckSuite() {
    }

    /**
     * The key of an input of an imported model among a test case's inputs, or the name of a result node of one: its
     * namespace and its name.
     */
    static String imported(String namespace, String name) {
        return "{" + namespace + "}" + name;
    }

    /**
     * Every result node of the test files below a directory, by TCK test case directory
     * ({@code compliance-level-2/0004-simpletable-U}), in name order.
     *
     * @param root the kit's {@code TestCases} directory, or a copy of it
     */
    static Map<String, List<Check>> load(Path root) {
        var byCase = new LinkedHashMap<String, List<Check>>();
        try (Stream<Path> files = Files.walk(root)) {
            for (var file : files.filter(f -> f.getFileName().toString().matches(".*-test-\\d+\\.xml")).sorted().toList()) {
                var testCase = root.relativize(file.getParent()).toString().replace('\\', '/');
                var checks = byCase.computeIfAbsent(testCase, c -> new ArrayList<>());
                read(file, testCase, checks);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        byCase.values().removeIf(List::isEmpty);
        return byCase;
    }

    /**
     * The result nodes of one test file, in the file's order. The test case directory is named, as the kit names it, by
     * the file's directory and the one that holds it ({@code compliance-level-3/0004-lending}).
     */
    static List<Check> read(Path file) {
        var directory = file.toAbsolutePath().getParent();
        var parent = directory.getParent();
        var testCase = (parent == null ? "" : parent.getFileName() + "/") + directory.getFileName();
        var checks = new ArrayList<Check>();
        read(file, testCase, checks);
        return checks;
    }

    private static void read(Path file, String testCase, List<Check> checks) {
        var root = TckXml.parse(file);
        var model = file.resolveSibling(TckXml.children(root, "modelName").getFirst().getTextContent().strip());
        var testFile = file.getFileName().toString();
        for (var test : TckXml.children(root, "testCase")) {
            var kind = Invocable.of(test.getAttribute("type"));
            var inputs = new LinkedHashMap<String, TckValue>();
            for (var input : TckXml.children(test, "inputNode")) {
                // an input of a model the test file's model imports names that model's namespace
                var namespace = input.getAttribute("namespace").strip();
                inputs.put(namespace.isEmpty() ? input.getAttribute("name") : imported(namespace, input.getAttribute("name")),
                        TckValue.read(input));
            }
            for (var result : TckXml.children(test, "resultNode")) {
                checks.add(check(testCase, testFile, test, kind, result, model, inputs));
            }
        }
    }

    private static Check check(String testCase, String testFile, Element test, Invocable kind, Element result, Path model,
                               Map<String, TckValue> inputs) {
        var expected = TckXml.children(result, "expected");
        // a result node of a model the test file's model imports names that model's namespace, as an input does
        var namespace = result.getAttribute("namespace").strip();
        var name = namespace.isEmpty() ? result.getAttribute("name") : imported(namespace, result.getAttribute("name"));
        return new Check(testCase, testFile, test.getAttribute("id"), kind, test.getAttribute("invocableName"), name, model, inputs,
                expected.isEmpty() ? TckValue.NIL : TckValue.read(expected.getFirst()),
                "true".equals(result.getAttribute("errorResult")));
    }
}
