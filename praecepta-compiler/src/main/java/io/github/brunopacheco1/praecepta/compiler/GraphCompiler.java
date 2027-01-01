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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.ValidationReport;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnWriter;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.exceptions.UnsupportedFeatureException;

/**
 * Compiles a DMN source whose decisions need their model ({@link DecisionModel#needsGraph()}) as a decision requirements
 * graph: validates the graph as {@link DecisionGraph} does, writes the model as DMN, and generates its classes
 * ({@link GraphModel}, in the language's {@link Generator}). A DMN source compiles as a graph when the decision it
 * names requires another decision, is a literal expression, or is a table that would take other inputs alone than its
 * model declares, or when it names none and one of its decisions is such. So does one whose table only its model types,
 * as one whose output is a list; any other compiles as a table, as before.
 */
final class GraphCompiler {

    private GraphCompiler() {
    }

    /**
     * The model to compile as a graph, or null to compile the source as a table: one whose decisions do not need a
     * graph and whose table reads alone, or that Praecepta does not evaluate as a graph (it uses what Praecepta does not evaluate, or is not a
     * well-formed decision model, as a DMN file of tables never had to be) but whose table reads alone, as before. A
     * table compiled alone because the model uses what Praecepta does not evaluate is logged ({@link CompilerOptions#log()},
     * {@link #fallbackMessage}).
     *
     * @param source the source's path, as the line logged names it
     * @throws InvalidDecisionTableException if the model uses what Praecepta does not evaluate, or is not well formed,
     *                                       naming why, and its table cannot be read alone either
     */
    static @Nullable DecisionModel model(byte[] dmn, @Nullable String decision, String source, CompilerOptions options) {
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
            // a table of several must be named, which reading it alone says
            return model.needsGraph() || model.decisions().size() == 1 && !readsAlone(dmn, null) ? model : null;
        }
        return model.decision(decision).filter(named -> named.needsGraph() || !readsAlone(dmn, decision)).isPresent() ? model : null;
    }

    /**
     * Finds the models a DMN source imports beside it: by the import's {@code locationURI}, relative to the source's
     * directory, else among that directory's DMN files by namespace. A location outside the directory is not followed,
     * so a model cannot have the build read files it was not given.
     */
    private static DmnReader.ImportResolver imports(@Nullable Path parent) {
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
    private static @Nullable Path byLocation(Path directory, String location) {
        if (location.isEmpty()) {
            return null;
        }
        var file = directory.resolve(location).normalize();
        return file.startsWith(directory) && Files.isRegularFile(file) ? file : null;
    }

    /** The first DMN file of the directory, by name, whose model has the namespace; null if none has. */
    private static @Nullable Path byNamespace(Path directory, String namespace) throws IOException {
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
    private static boolean readsAlone(byte[] dmn, @Nullable String decision) {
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
    static CompiledTable compile(TableDefinition definition, Path source, DecisionModel model, CompilerOptions options) {
        var graph = graph(model, options);
        var naming = naming(definition, model, graph, options.language());
        checkClassNames(model, naming.modelClass(), naming.decisionClasses());
        var imports = Imports.of(naming.modelClass(), model);
        var generator = Generator.of(options.language());
        var sources = generator.graph(new GraphModel(graph, source.getFileName().toString(), naming.modelClass(), naming.decisionClasses(),
                imports.resources(), generator), options);
        var reports = new LinkedHashMap<String, ValidationReport>();
        reports.put(naming.modelClass(), graph.validationReport());
        naming.decisionClasses().forEach((decision, className) -> reports.put(className, graph.validationReport(decision)));
        return new CompiledTable(null, options.packageName(), naming.modelClass(), graph.validationReport(), DmnWriter.write(graph.model()),
                sources, graph.model(), reports, imports.dmn(), options.language());
    }

    /** The model's graph, failing at the options' severity; a model the graph rejects is a compile error. */
    private static DecisionGraph graph(DecisionModel model, CompilerOptions options) {
        var builder = DecisionGraph.builder().model(model).logValidationReport(false);
        var failOn = options.failOn();
        if (failOn != null) {
            builder.failOn(failOn);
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
    private static Naming naming(TableDefinition definition, DecisionModel model, DecisionGraph graph, Language language) {
        var decisionClasses = new LinkedHashMap<String, String>();
        var decision = definition.decision();
        var name = definition.name();
        if (decision != null) {
            requireEvaluable(graph, decision);
            var className = JavaNames.type(name != null ? name : decision);
            decisionClasses.put(decision, className);
            return new Naming(className + "Model", decisionClasses);
        }
        var evaluable = model.decisions().stream().map(DecisionModel.Decision::name).filter(graph::canEvaluate).toList();
        if (evaluable.isEmpty()) {
            throw new IllegalArgumentException("Decision model '%s': none of its decisions can be evaluated:%n%s"
                    .formatted(model.name(), graph.validationReport()));
        }
        var names = JavaNames.distinct(evaluable, JavaNames::type, "Decision model '" + model.name() + "' decisions", language);
        for (int i = 0; i < evaluable.size(); i++) {
            decisionClasses.put(evaluable.get(i), names.get(i));
        }
        return new Naming(JavaNames.type(name != null ? name : model.name()) + "Model", decisionClasses);
    }

    /**
     * The models a model imports, as resources beside its own: {@code CreditModel-0.dmn}, {@code CreditModel-1.dmn}...
     *
     * @param resources each imported model's resource, by its namespace, as the model class reads them
     * @param dmn       each resource's DMN, by its file name, to write
     */
    private record Imports(Map<String, String> resources, Map<String, String> dmn) {

        static Imports of(String modelClass, DecisionModel model) {
            var resources = new LinkedHashMap<String, String>();
            var dmn = new LinkedHashMap<String, String>();
            // every model of the imports by namespace, the root's too: an imported model on a cycle holds, for the import that
            // closes it, a model without elements, and its file names the elements of the model read (#211)
            var models = new LinkedHashMap<String, DecisionModel>();
            models.put(model.namespace(), model);
            models.putAll(model.importedModels());
            int k = 0;
            for (var importedModel : model.importedModels().values()) {
                var resource = modelClass + "-" + k++ + ".dmn";
                resources.put(importedModel.namespace(), resource);
                dmn.put(resource, DmnWriter.write(importedModel, models));
            }
            return new Imports(resources, dmn);
        }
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
        owners.put(modelClass + TypedSources.PROVIDER_SUFFIX, "the typed decisions' provider");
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
