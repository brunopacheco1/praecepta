/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.ValidationReport;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnWriter;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.exceptions.UnsupportedFeatureException;

/**
 * Compiles a DMN source whose decisions require other decisions, or are literal expressions, as a decision requirements
 * graph: validates the graph as {@link DecisionGraph} does, writes the model as DMN, and generates its classes
 * ({@link GraphSourceGenerator}). A DMN source compiles as a graph when the decision it names requires another decision
 * or is a literal expression, or when it names none and one of its decisions does; any other compiles as a table, as
 * before.
 */
final class GraphCompiler {

    private GraphCompiler() {
    }

    /**
     * The model to compile as a graph, or null to compile the source as a table: one whose decisions do not need a
     * graph, or that Praecepta does not evaluate as a graph (it uses what Praecepta does not evaluate, or is not a
     * well-formed decision model, as a DMN file of tables never had to be) but whose table reads alone, as before. A
     * table compiled alone because the model uses what Praecepta does not evaluate is logged ({@link CompilerOptions#log()},
     * {@link #fallbackMessage}).
     *
     * @param source the source's path, as the line logged names it
     * @throws InvalidDecisionTableException if the model uses what Praecepta does not evaluate, or is not well formed,
     *                                       naming why, and its table cannot be read alone either
     */
    static DecisionModel model(byte[] dmn, String decision, String source, CompilerOptions options) {
        DecisionModel model;
        try {
            model = DmnReader.readModel(new ByteArrayInputStream(dmn), imports(Path.of(source).toAbsolutePath().getParent()));
        } catch (UnsupportedFeatureException e) {
            if (!readsAlone(dmn, decision)) {
                throw e;
            }
            options.log().accept(fallbackMessage(source, e));
            return null;
        } catch (InvalidDecisionTableException e) {
            if (!readsAlone(dmn, decision)) {
                throw e; // no file of tables either: why the model was rejected, such as an import it cannot find, says more
            }
            return null;
        }
        if (decision == null) {
            return model.needsGraph() ? model : null;
        }
        return model.decision(decision).filter(DecisionModel.Decision::needsGraph).isPresent() ? model : null;
    }

    /**
     * Finds the models a DMN source imports beside it: by the import's {@code locationURI}, relative to the source's
     * directory, else among that directory's DMN files by namespace. A location outside the directory is not followed,
     * so a model cannot have the build read files it was not given.
     */
    private static DmnReader.ImportResolver imports(Path parent) {
        var directory = parent == null ? null : parent.normalize();
        return (namespace, location) -> {
            if (directory == null) {
                return null;
            }
            var file = byLocation(directory, location);
            if (file == null) {
                file = byNamespace(directory, namespace);
            }
            return file == null ? null : Files.newInputStream(file);
        };
    }

    /** The file an import's location names within the directory; null if it names none there, or a file outside it. */
    private static Path byLocation(Path directory, String location) {
        if (location.isEmpty()) {
            return null;
        }
        var file = directory.resolve(location).normalize();
        return file.startsWith(directory) && Files.isRegularFile(file) ? file : null;
    }

    /** The first DMN file of the directory, by name, whose model has the namespace; null if none has. */
    private static Path byNamespace(Path directory, String namespace) throws IOException {
        try (var files = Files.list(directory)) {
            for (var file : files.filter(f -> f.toString().endsWith(".dmn")).sorted().toList()) {
                if (hasNamespace(file, namespace)) {
                    return file;
                }
            }
        }
        return null;
    }

    private static boolean hasNamespace(Path file, String namespace) throws IOException {
        try (var dmn = Files.newInputStream(file)) {
            return namespace.equals(DmnReader.namespace(dmn));
        } catch (RuntimeException e) {
            return false; // not a DMN model: not the one imported
        }
    }

    /**
     * The line logged of a DMN source whose decision table is compiled alone because {@code DmnReader.readModel}
     * rejects its model with what Praecepta does not evaluate: {@code src/main/rules/fees.dmn: its decision table is
     * compiled alone, without its decision requirements graph, which uses what Praecepta does not evaluate: decision
     * 'Rate' uses an external function ...}.
     */
    static String fallbackMessage(String source, UnsupportedFeatureException rejected) {
        return ("%s: its decision table is compiled alone, without its decision requirements graph, which uses what Praecepta "
                + "does not evaluate: %s").formatted(source, rejected.getMessage());
    }

    /** Whether the source has the decision table to compile, as {@code DmnReader.read} reads it alone. */
    private static boolean readsAlone(byte[] dmn, String decision) {
        try {
            DmnReader.read(new ByteArrayInputStream(dmn), decision);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Compiles a model as a graph: one decision's classes, if the definition names one, else every decision's that can
     * be evaluated, and the model class, named after that decision, or the definition's name, or the model's.
     *
     * @throws IllegalArgumentException if the graph has validation issues at the options' {@code failOn} severity, a
     *                                  decision to compile cannot be evaluated, or two generated classes have one name
     */
    static CompiledTable compile(TableDefinition definition, DecisionModel model, CompilerOptions options) {
        var graph = graph(model, options);
        var naming = naming(definition, model, graph);
        checkClassNames(model, naming.modelClass(), naming.decisionClasses());
        var imports = Imports.of(naming.modelClass(), imported(model));
        var sources = new GraphSourceGenerator(options, definition.source().getFileName().toString(), graph, naming.modelClass(),
                naming.decisionClasses(), imports.resources()).generate();
        var reports = new LinkedHashMap<String, ValidationReport>();
        reports.put(naming.modelClass(), graph.validationReport());
        naming.decisionClasses().forEach((decision, className) -> reports.put(className, graph.validationReport(decision)));
        return new CompiledTable(null, options.packageName(), naming.modelClass(), graph.validationReport(), DmnWriter.write(graph.model()),
                sources, graph.model(), reports, imports.dmn());
    }

    /** The model's graph, failing at the options' severity; a model the graph rejects is a compile error. */
    private static DecisionGraph graph(DecisionModel model, CompilerOptions options) {
        var builder = DecisionGraph.builder().model(model).logValidationReport(false);
        if (options.failOn() != null) {
            builder.failOn(options.failOn());
        }
        try {
            return builder.build();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
    }

    /**
     * The generated classes' names: the model class, and a class per decision compiled by the decision's name.
     *
     * @param modelClass      the model class, which loads the DMN resource
     * @param decisionClasses the class of each decision compiled, by its name, in the model's order
     */
    private record Naming(String modelClass, Map<String, String> decisionClasses) {
    }

    /**
     * Names the classes: of the one decision the definition names, or of every decision of the model's own that can be
     * evaluated (those of the models it imports are theirs, compiled from their own files).
     */
    private static Naming naming(TableDefinition definition, DecisionModel model, DecisionGraph graph) {
        var decisionClasses = new LinkedHashMap<String, String>();
        if (definition.decision() != null) {
            var decision = definition.decision();
            requireEvaluable(graph, decision);
            var className = JavaNames.type(definition.name() != null ? definition.name() : decision);
            decisionClasses.put(decision, className);
            return new Naming(className + "Model", decisionClasses);
        }
        var evaluable = model.decisions().stream().map(DecisionModel.Decision::name).filter(graph::canEvaluate).toList();
        if (evaluable.isEmpty()) {
            throw new IllegalArgumentException("Decision model '%s': none of its decisions can be evaluated:%n%s"
                    .formatted(model.name(), graph.validationReport()));
        }
        var names = JavaNames.distinct(evaluable, JavaNames::type, "Decision model '" + model.name() + "' decisions");
        for (int i = 0; i < evaluable.size(); i++) {
            decisionClasses.put(evaluable.get(i), names.get(i));
        }
        return new Naming(JavaNames.type(definition.name() != null ? definition.name() : model.name()) + "Model", decisionClasses);
    }

    /**
     * The models a model imports, as resources beside its own: {@code CreditModel-0.dmn}, {@code CreditModel-1.dmn}...
     *
     * @param resources each imported model's resource, by its namespace, as the model class reads them
     * @param dmn       each resource's DMN, by its file name, to write
     */
    private record Imports(Map<String, String> resources, Map<String, String> dmn) {

        static Imports of(String modelClass, List<DecisionModel> imported) {
            var resources = new LinkedHashMap<String, String>();
            var dmn = new LinkedHashMap<String, String>();
            int k = 0;
            for (var importedModel : imported) {
                var resource = modelClass + "-" + k++ + ".dmn";
                resources.put(importedModel.namespace(), resource);
                dmn.put(resource, DmnWriter.write(importedModel));
            }
            return new Imports(resources, dmn);
        }
    }

    /**
     * The models a model imports, directly or not, each once, by namespace, in the order first imported; not the model
     * itself, which an import that closes a cycle back to it names (#211).
     */
    private static List<DecisionModel> imported(DecisionModel model) {
        var byNamespace = new LinkedHashMap<String, DecisionModel>();
        var pending = new ArrayDeque<>(model.imports());
        while (!pending.isEmpty()) {
            var next = pending.poll().model();
            if (!next.namespace().equals(model.namespace()) && byNamespace.putIfAbsent(next.namespace(), next) == null) {
                pending.addAll(next.imports());
            }
        }
        return List.copyOf(byNamespace.values());
    }

    /** Fails if a decision to compile does not exist or cannot be evaluated, saying why. */
    private static void requireEvaluable(DecisionGraph graph, String decision) {
        try {
            graph.requiredInputData(decision);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Decision model '%s': %s".formatted(graph.model().name(), e.getMessage()), e);
        }
    }

    /** Fails if two generated classes would have one name. */
    private static void checkClassNames(DecisionModel model, String modelClass, Map<String, String> decisionClasses) {
        var owners = new HashMap<String, String>();
        owners.put(modelClass, "the model class");
        decisionClasses.forEach((decision, className) -> {
            for (var name : List.of(className, className + "Input", className + "Output")) {
                var previous = owners.putIfAbsent(name, "decision '" + decision + "'");
                if (previous != null) {
                    throw new IllegalArgumentException("Decision model '%s': %s and decision '%s' both generate the class %s; rename one"
                            .formatted(model.name(), previous, decision, name));
                }
            }
        });
    }
}
