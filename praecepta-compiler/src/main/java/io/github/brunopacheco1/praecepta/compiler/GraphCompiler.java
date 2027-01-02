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
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.ValidationReport;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnWriter;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.exceptions.UnsupportedFeatureException;

/**
 * Compiles a DMN source whose decisions require other decisions, or are literal expressions, as a decision requirements
 * graph: validates the graph as {@link DecisionGraph} does, writes the model as DMN, and generates its classes
 * ({@link GraphModel}, in the language's {@link Generator}). A DMN source compiles as a graph when the decision it
 * names requires another decision or is a literal expression, or when it names none and one of its decisions does; so does
 * one whose table only its model types, as one whose output is a list. A table that needs its model to read its inputs
 * ({@link DecisionModel.Decision#needsModel()}) compiles as a graph of that one decision; any other compiles as a table.
 */
final class GraphCompiler {

    /** The setting of the list of Java functions, as messages name it. */
    private static final String FUNCTIONS = "externalFunctions";

    private GraphCompiler() {
    }

    /**
    /**
     * A DMN source read as a decision model.
     *
     * @param model the model, whole: it says which Java functions the source defines
     * @param graph the graph to compile; null for a source whose table is compiled alone
     */
    record Read(DecisionModel model, @Nullable Graph graph) {
    }

    /**
     * A graph to compile.
     *
     * @param model    its model: the source's whole, or the part of it that evaluates one table ({@link DecisionModel#forDecision})
     * @param decision the one decision to compile; null for every decision of the model
     */
    record Graph(DecisionModel model, @Nullable String decision) {
    }

    /**
     * Reads the source as a model, and decides how it compiles (docs/INTEGRATIONS.md, <i>Alone, or through a graph</i>, has
     * the one rule that this and the framework integrations follow): through the graph of the whole model, through that of one
     * table that needs its model, or as a table alone. Null for a source that is no model Praecepta evaluates (it uses what
     * Praecepta does not evaluate, or is not a well-formed decision model, as a DMN file of tables never had to be) but
     * whose table reads alone, and so compiles alone. With a list of Java functions
     * ({@link CompilerOptions#externalFunctions()}), a model that defines one is read, whatever the list has on it.
     *
     * <p>A table compiled alone because the model uses what Praecepta does not evaluate, or though it needs its model, because
     * the graph of its decision has an ERROR, is logged ({@link CompilerOptions#log()}, {@link #fallbackMessage}).
     *
     * @param source the source's path, as the line logged names it
     * @throws InvalidDecisionTableException if the model uses what Praecepta does not evaluate, or is not well formed,
     *                                       naming why, and its table cannot be read alone either
     */
    static @Nullable Read read(byte[] dmn, @Nullable String decision, String source, CompilerOptions options) {
        DecisionModel model;
        try {
            model = readModel(dmn, source, options.externalFunctions());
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
        return new Read(model, toCompile(model, dmn, decision, source, options));
    }

    /** Reads a model and those it imports beside it, with the calls of no function: none runs in a build. */
    private static DecisionModel readModel(byte[] dmn, String source, @Nullable ExternalFunctionList functions) {
        return DmnReader.readModel(new ByteArrayInputStream(dmn), imports(Path.of(source).toAbsolutePath().getParent()),
                functions == null ? null : functions.uncalled());
    }

    /** The graph to compile of a model; null for none, and its table is compiled alone ({@link #read}). */
    private static @Nullable Graph toCompile(DecisionModel model, byte[] dmn, @Nullable String decision, String source, CompilerOptions options) {
        var whole = new Graph(model, decision);
        if (decision == null && model.decisions().stream().anyMatch(GraphCompiler::needsGraph)) {
            return whole;
        }
        if (decision == null && model.decisions().size() != 1) {
            return null; // a table of several must be named, which reading it alone says
        }
        var table = decision == null ? model.decisions().getFirst() : model.decision(decision).orElse(null);
        if (table == null) {
            return null;
        }
        if (needsGraph(table)) {
            return whole;
        }
        if (!table.needsModel()) {
            return null;
        }
        boolean alone = readsAlone(dmn, decision);
        if (!alone && refused(model, options) == null) {
            return whole;
        }
        var own = model.forDecision(table.name());
        var refused = refused(own, options);
        if (refused == null) {
            return new Graph(own, table.name());
        }
        if (!alone) {
            return whole; // whose errors say why
        }
        options.log().accept(("%s: its decision table is compiled alone, where it does not read its inputs as its model declares them, "
                + "because the model does not evaluate it: %s").formatted(source, refused));
        return null;
    }

    /** Whether only a graph evaluates a decision, whatever its table would read alone. */
    private static boolean needsGraph(DecisionModel.Decision decision) {
        return decision.needsGraph() && !decision.needsModel();
    }

    /** Why a graph of the model cannot be built without an ERROR, or the model not be written as DMN; null if both can. */
    private static @Nullable String refused(DecisionModel model, CompilerOptions options) {
        try {
            graph(model, options.withFailOn(Severity.ERROR));
            DmnWriter.write(model);
            return null;
        } catch (RuntimeException e) {
            return String.valueOf(e.getMessage()).replaceAll("\\s+", " "); // one line, to log
        }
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
     * Compiles a model as a graph: one decision's classes, if it names one, else every decision's that can
     * be evaluated, and the model class, named after that decision, or the definition's name, or the model's.
     *
     * @throws IllegalArgumentException if the graph has validation issues at the options' {@code failOn} severity, a
     *                                  decision to compile cannot be evaluated, or two generated classes have one name
     */
    static CompiledTable compile(TableDefinition definition, Path source, Graph compiled, CompilerOptions options) {
        var model = compiled.model();
        var graph = graph(model, options);
        var naming = naming(definition.name(), compiled, graph, options.language());
        checkClassNames(model, naming.modelClass(), naming.decisionClasses());
        var imports = Imports.of(naming.modelClass(), model);
        var generator = Generator.of(options.language());
        var sources = generator.graph(new GraphModel(graph, source.getFileName().toString(), naming.modelClass(), naming.decisionClasses(),
                imports.resources(), generator, options.externalFunctions() != null), options);
        var reports = new LinkedHashMap<String, ValidationReport>();
        reports.put(naming.modelClass(), graph.validationReport());
        naming.decisionClasses().forEach((decision, className) -> reports.put(className, graph.validationReport(decision)));
        return new CompiledTable(null, options.packageName(), naming.modelClass(), graph.validationReport(), DmnWriter.write(graph.model()),
                sources, graph.model(), reports, imports.dmn(), options.language());
    }

    /** The model's graph, failing at the options' severity; a model the graph rejects is a compile error. */
    private static DecisionGraph graph(DecisionModel model, CompilerOptions options) {
        var functions = options.externalFunctions();
        var builder = DecisionGraph.builder().model(model).logValidationReport(false)
                .externalFunctions(functions == null ? null : functions.uncalled());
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
     * The Java functions a model defines that the options' list does not have: an ERROR for each that a decision needs, and
     * a WARNING for each other. Its graph is built for them alone, as a model compiled as a table needs none: what else the
     * graph reports does not concern the table. None without a list. One line is logged where the graph cannot be built, as
     * for a file that holds another table that is not valid.
     */
    static List<Issue> unlistedFunctions(DecisionModel model, Path source, CompilerOptions options) {
        if (options.externalFunctions() == null) {
            return List.of();
        }
        try {
            return unlistedFunctions(model, options);
        } catch (IllegalArgumentException e) {
            options.log().accept(("%s: whether it defines Java functions that %s does not list is not checked, because its decision "
                    + "requirements graph cannot be built: %s").formatted(source, options.setting(FUNCTIONS), e.getMessage()));
            return List.of();
        }
    }

    private static List<Issue> unlistedFunctions(DecisionModel model, CompilerOptions options) {
        return graph(model, options.withFailOn(null)).validationReport().issues().stream()
                .filter(issue -> issue.kind() == Kind.EXTERNAL_FUNCTION || issue.kind() == Kind.UNUSED_EXTERNAL_FUNCTION).toList();
    }

    /**
     * A failure to compile a model with a list of Java functions, with what the list has to do with it: how to allow a
     * function that is not on it, and that the source would have its table compiled alone without a list, which is how a
     * build that set one may find an error in a file it compiled before. The same failure without a list, or where the
     * list has nothing to do with it.
     */
    static IllegalArgumentException explained(IllegalArgumentException failure, DecisionModel model, Path source, @Nullable String decision,
            CompilerOptions options) {
        if (options.externalFunctions() == null) {
            return failure;
        }
        var failOn = options.failOn();
        var message = new StringBuilder(String.valueOf(failure.getMessage()));
        if (failsFor(model, options)) {
            message.append("%nTo let models call a Java function, add it to %s.".formatted(options.setting(FUNCTIONS)));
        }
        if (isTableWithoutList(source, decision)) {
            message.append("%n%s is checked as a decision requirements graph, and not only as its decision table, because %s is set"
                    .formatted(source, options.setting(FUNCTIONS)))
                    .append(failOn == null ? "." : "; with %s NONE, what can be evaluated is compiled.".formatted(options.setting("failOn")));
        }
        return new IllegalArgumentException(message.toString(), Objects.requireNonNullElse(failure.getCause(), failure));
    }

    /** Whether a function that is not on the list is among what fails a model, or is why its decisions cannot be evaluated. */
    private static boolean failsFor(DecisionModel model, CompilerOptions options) {
        var failOn = Objects.requireNonNullElse(options.failOn(), Severity.ERROR);
        try {
            return unlistedFunctions(model, options).stream().anyMatch(issue -> issue.severity().compareTo(failOn) >= 0);
        } catch (IllegalArgumentException e) {
            return false; // the graph cannot be built, which is the failure
        }
    }

    /** Whether a source that compiles as a graph with a list has its decision table compiled alone without one. */
    private static boolean isTableWithoutList(Path source, @Nullable String decision) {
        try {
            var dmn = Files.readAllBytes(source);
            try {
                readModel(dmn, source.toString(), null);
                return false;
            } catch (UnsupportedFeatureException e) {
                return readsAlone(dmn, decision);
            }
        } catch (IOException e) {
            return false; // it was read before: nothing to add to the failure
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
     * Names the classes: of the one decision to compile, or of every decision of the model's own that can be
     * evaluated (those of the models it imports are theirs, compiled from their own files).
     *
     * @param name the definition's name, or null
     */
    private static Naming naming(@Nullable String name, Graph compiled, DecisionGraph graph, Language language) {
        var model = compiled.model();
        var decisionClasses = new LinkedHashMap<String, String>();
        var decision = compiled.decision();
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
