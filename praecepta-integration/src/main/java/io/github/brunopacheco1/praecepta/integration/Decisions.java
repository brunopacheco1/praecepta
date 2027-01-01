/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.integration;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.System.Logger.Level;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;
import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.ValidationReport;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.UnsupportedFeatureException;

/**
 * The decisions an application loaded at startup, by name: what the Spring Boot starter, the Micronaut
 * module and the Quarkus extension register as a bean, and what their management endpoints report. Each decision
 * table of a file is a decision, evaluated alone, or, where it needs its model to read its inputs ({@code customer.age > 17}
 * of a structured {@code customer}), through that; in a file whose decisions require other decisions, that has literal
 * expressions, or whose tables only a model types (an output of a list, a context or any type), every decision is one,
 * evaluated through the file's decision requirements graph ({@link GraphModel}, {@link #models()}). Immutable and
 * thread-safe.
 *
 * <pre>{@code
 * var decisions = Decisions.load(TableLocations.find(List.of("classpath:rules/*.dmn"), loader), Severity.ERROR);
 * List<Map<String, String>> discount = decisions.evaluate("Discount", Map.of("country", "PT", "age", "42"));
 * }</pre>
 */
public final class Decisions {

    private static final System.Logger LOG = System.getLogger(Decisions.class.getName());

    private final Map<String, Decision> byName;
    private final List<GraphModel> models;

    private Decisions(Map<String, Decision> byName, List<GraphModel> models) {
        this.byName = Collections.unmodifiableMap(byName);
        this.models = List.copyOf(models);
    }

    /** No decisions. */
    public static Decisions empty() {
        return new Decisions(new TreeMap<>(), List.of());
    }

    /**
     * Reads every decision of every source (a DMN file may hold several) and builds their engines, which log their
     * validation reports as {@code PraeceptaEngine} does by default; see {@link #load(Collection, Severity, boolean)}.
     *
     * @param failOn the validation severity that fails loading: ERROR, WARNING, or null for none (unreadable
     *               or invalid tables always fail)
     * @throws DecisionsException listing every problem: a source that cannot be read, or that holds no decision and
     *                            that no model with decisions imports, a table that is not valid DMN or cannot be
     *                            built, two decisions with the same name, and validation issues at least as severe as
     *                            {@code failOn}
     */
    public static Decisions load(Collection<TableSource> sources, @Nullable Severity failOn) {
        return load(sources, failOn, true);
    }

    /**
     * Reads every decision of every source and builds their engines. Each source is read as a decision model
     * ({@code DmnReader.readModel}): if one of its decisions requires another decision or business knowledge, or is not
     * a decision table, its decisions are evaluated through its decision requirements graph ({@link GraphModel}), whose
     * validation report is checked too; otherwise each of its decision tables is a decision of its own, evaluated alone,
     * unless its tables cannot be read so and the model evaluates them all: an output of a list, a context or any type
     * holds what a table read alone does not. Of those evaluated alone, a table that
     * {@linkplain DecisionModel.Decision#needsModel() needs its model} is evaluated through a graph of its own, of that one
     * decision. If that graph has an ERROR, the table is evaluated alone all the same, and its report says why
     * ({@code NEEDS_MODEL}, a WARNING).
     * The models a source imports are found among the sources, by namespace. A model without decisions, a library of
     * business knowledge models, decision services or types, gives none, and is no problem when a model with decisions
     * among the sources imports it, directly or through another; one that none imports is. A model that uses what
     * Praecepta does not evaluate (external functions), or that is not a well-formed decision model (two elements of one
     * name, such as a table with a column of its own name as {@code DmnWriter} writes it), which a file of decision
     * tables need not be, has its decision tables read alone ({@code DmnReader.readAll}), and nothing else of it is
     * evaluated; one that has no decision table is rejected, naming the feature. A file whose tables are read alone
     * because the model uses what Praecepta does not evaluate is logged, one line at INFO, naming the file and the
     * feature ({@link #fallbackMessage}), so that its graph is not left out unseen.
     *
     * @param failOn     the validation severity that fails loading: ERROR, WARNING, or null for none
     *                   (unreadable or invalid tables always fail)
     * @param logReports whether each engine, and each graph, logs its validation report
     *                   ({@code PraeceptaEngine.Builder.logValidationReport}), and this class each file whose
     *                   decision tables are read alone (logger {@code io.github.brunopacheco1.praecepta.integration.Decisions},
     *                   at INFO); false when the caller reports the decisions' {@link Decision#report() reports}
     *                   and the models' {@link GraphModel#report() reports} itself, as {@link DecisionsLoader} does,
     *                   which logs those files through the framework's logging
     * @throws DecisionsException listing every problem: a source that cannot be read, or that holds no decision and
     *                            that no model with decisions imports, a model Praecepta cannot evaluate, a table that
     *                            is not valid DMN or cannot be built, two decisions with the same name, and validation
     *                            issues at least as severe as {@code failOn}, a graph's included
     */
    public static Decisions load(Collection<TableSource> sources, @Nullable Severity failOn, boolean logReports) {
        return load(sources, failOn, logReports, logReports ? message -> LOG.log(Level.INFO, message) : message -> {
            // the caller does not log
        });
    }

    /**
     * As {@link #load(Collection, Severity, boolean)}, giving {@code fallbacks} the line to log of each file whose
     * decision tables are read alone ({@link #fallbackMessage}), whether or not loading then fails.
     */
    static Decisions load(Collection<TableSource> sources, @Nullable Severity failOn, boolean logReports, Consumer<String> fallbacks) {
        var problems = new ArrayList<String>();
        var byName = new TreeMap<String, Decision>();
        var models = new ArrayList<GraphModel>();
        var imports = new ImportedSources(sources);
        var reads = new ArrayList<Read>();
        for (var source : sources) {
            reads.add(read(source, imports, logReports));
        }
        var used = usedSources(reads, imports);
        for (var read : reads) {
            var source = read.source();
            problems.addAll(read.problems());
            if (read.library() != null && !used.contains(source)) {
                problems.add(source.location() + ": " + unused(read.library()));
            }
            var fallback = read.fallback();
            if (fallback != null) {
                fallbacks.accept(fallback);
            }
            for (var model : read.models()) {
                models.add(model);
                check(model, failOn, problems);
            }
            for (var decision : read.decisions()) {
                var other = byName.putIfAbsent(decision.name(), decision);
                if (other != null) {
                    problems.add("%s: decision '%s' is also defined in %s".formatted(source.location(), decision.name(), other.location()));
                } else if (failOn != null && decision.report().hasIssuesAtLeast(failOn)) {
                    problems.add("%s: decision '%s' has validation issues at %s or above:%n  %s".formatted(source.location(),
                            decision.name(), failOn, decision.report().toString().replace("\n", "\n  ")));
                }
            }
        }
        if (!problems.isEmpty()) {
            throw new DecisionsException(problems);
        }
        return new Decisions(byName, models);
    }

    /**
     * The sources of the models that those with decisions import, and those that cannot be loaded, whose own problem is
     * the one to report; directly or through the models they import. None is looked for where no source is a library.
     */
    private static Set<TableSource> usedSources(List<Read> reads, ImportedSources imports) {
        if (reads.stream().allMatch(read -> read.library() == null)) {
            return Set.of();
        }
        return imports.reachedFrom(reads.stream().filter(read -> read.library() == null).map(Read::source).toList());
    }

    /** Adds to {@code problems} the issues of a model's graph at least as severe as {@code failOn}. */
    private static void check(GraphModel model, @Nullable Severity failOn, List<String> problems) {
        if (failOn != null && model.report().hasIssuesAtLeast(failOn)) {
            problems.add("%s: decision model '%s' has validation issues at %s or above:%n  %s".formatted(model.location(),
                    model.name(), failOn, model.report().toString().replace("\n", "\n  ")));
        }
    }

    /**
     * What a source holds.
     *
     * @param source    the source
     * @param decisions its decisions
     * @param fallback  the line to log if its decision tables are read alone because its model uses what Praecepta does
     *                  not evaluate, else null
     * @param library   its model, if it has no decisions: a library of functions, services or types for the models that
     *                  import it, else null
     * @param problems  what is wrong with it
     */
    private record Read(TableSource source, List<Decision> decisions, @Nullable String fallback, @Nullable DecisionModel library,
            List<String> problems) {

        /** The graphs its decisions are evaluated through. */
        List<GraphModel> models() {
            return decisions.stream().map(Decision::model).filter(Objects::nonNull).distinct().toList();
        }

        /** A source that gives nothing, for the one problem given. */
        static Read failed(TableSource source, String problem) {
            return new Read(source, List.of(), null, null, List.of(source.location() + ": " + problem));
        }
    }

    /** Why a model without decisions, which no model with decisions imports, is a problem: it gives the application nothing. */
    private static String unused(DecisionModel library) {
        boolean isLibrary = !library.knowledgeModels().isEmpty() || !library.decisionServices().isEmpty() || !library.types().isEmpty()
                || !library.imports().isEmpty();
        return isLibrary ? "no decision table, and no model with decisions that is loaded with it imports it" : "no decision table";
    }

    /**
     * The line logged, at INFO, of a DMN file whose decision tables are loaded alone because {@code DmnReader.readModel}
     * rejects its model with what Praecepta does not evaluate: {@code rules/fees.dmn: its decision tables are loaded alone,
     * without its decision requirements graph, which uses what Praecepta does not evaluate: decision 'Rate' uses an
     * external function ...}.
     */
    static String fallbackMessage(String location, UnsupportedFeatureException rejected) {
        return ("%s: its decision tables are loaded alone, without its decision requirements graph, which uses what Praecepta "
                + "does not evaluate: %s").formatted(location, rejected.getMessage());
    }

    /**
     * The sources loaded together, among which the models a model imports are found, by namespace (DMN 1.5, 6.3.3): a
     * model and the models it imports are loaded together, as {@code locations} finds them.
     */
    private static final class ImportedSources implements DmnReader.ImportResolver {
        private final Collection<TableSource> sources;
        private final Map<String, TableSource> byNamespace = new HashMap<>();

        ImportedSources(Collection<TableSource> sources) {
            this.sources = sources;
        }

        @Override
        public @Nullable InputStream open(String namespace, String locationUri) throws IOException {
            var source = find(namespace);
            return source == null ? null : source.opener().open();
        }

        /**
         * The sources of the models some sources import, directly or through the models they import. They are found by
         * each file's {@code import} elements alone, not as its model is read: reading stops at the first import it
         * rejects, and a file whose tables are then read alone still imports the others.
         */
        Set<TableSource> reachedFrom(Collection<TableSource> importing) {
            var reached = new HashSet<TableSource>();
            var pending = new ArrayDeque<>(importing);
            while (!pending.isEmpty()) {
                for (var namespace : importedNamespaces(pending.pop())) {
                    var source = find(namespace);
                    if (source != null && reached.add(source)) {
                        pending.push(source);
                    }
                }
            }
            return reached;
        }

        private static Set<String> importedNamespaces(TableSource source) {
            try (var dmn = source.opener().open()) {
                return DmnReader.importedNamespaces(dmn);
            } catch (IOException | RuntimeException e) {
                return Set.of(); // not a model that imports another: reading it on its own reports why
            }
        }

        private @Nullable TableSource find(String namespace) {
            if (byNamespace.isEmpty()) {
                for (var source : sources) {
                    try (var dmn = source.opener().open()) {
                        byNamespace.putIfAbsent(DmnReader.namespace(dmn), source);
                    } catch (IOException | RuntimeException e) {
                        // not a model another can import: reading it on its own reports why
                    }
                }
            }
            return byNamespace.get(namespace);
        }
    }

    private static Read read(TableSource source, ImportedSources imports, boolean logReports) {
        DecisionModel model = null;
        RuntimeException rejected = null;
        try (var dmn = source.opener().open()) {
            model = DmnReader.readModel(dmn, imports);
        } catch (IOException e) {
            return Read.failed(source, "cannot be read (%s)".formatted(e.getMessage()));
        } catch (RuntimeException e) {
            // not a decision model Praecepta evaluates as a graph: one with what Praecepta does not evaluate, or not well
            // formed (two elements of one name, an import it cannot find...), which a file of decision tables read alone
            // need not be; its tables are read alone, and if it has none, why the model was rejected is the problem
            rejected = e;
        }
        if (model != null && model.decisions().isEmpty()) {
            return new Read(source, List.of(), null, model, List.of());
        }
        if (model != null && GraphModel.needed(model)) {
            return graph(source, model, logReports);
        }
        var problems = new ArrayList<String>();
        var tables = tables(source, model, logReports, problems);
        if (model != null && tables.isEmpty()) {
            // tables that only their model types, such as one whose output is a list, or ones no one can read
            return graphInstead(source, model, logReports, problems);
        }
        if (!(rejected instanceof UnsupportedFeatureException unsupported)) {
            if (rejected != null && tables.isEmpty()) {
                // a model that is no file of tables either: why it was rejected, such as an import it cannot find, says more
                return Read.failed(source, rejected.getMessage());
            }
            return new Read(source, tables, null, null, problems);
        }
        if (tables.isEmpty()) {
            return Read.failed(source, unsupported.getMessage());
        }
        return new Read(source, tables, fallbackMessage(source.location(), unsupported), null, problems);
    }

    /**
     * Each decision table of a source, read alone, as {@code DmnReader.readAll} reads them, or through its model where it
     * needs that.
     *
     * @param model the source's model; null if it is none that Praecepta evaluates
     */
    private static List<Decision> tables(TableSource source, @Nullable DecisionModel model, boolean logReports, List<String> problems) {
        try (var dmn = source.opener().open()) {
            var decisions = new ArrayList<Decision>();
            for (var table : DmnReader.readAll(dmn)) {
                decision(source, table.name(), () -> table, model, logReports, problems).ifPresent(decisions::add);
            }
            return decisions;
        } catch (IOException e) {
            problems.add("%s: cannot be read (%s)".formatted(source.location(), e.getMessage()));
        } catch (RuntimeException e) {
            problems.add(source.location() + ": " + e.getMessage());
        }
        return List.of();
    }

    /**
     * The decisions of a model some of whose tables cannot be read alone, evaluated through its graph where it evaluates them
     * all; else each on its own, as the tables of other files are, if that gives every one; else why the tables cannot be
     * read, and what the graph reports of them, are the problems.
     */
    private static Read graphInstead(TableSource source, DecisionModel model, boolean logReports, List<String> tableProblems) {
        var read = graph(source, model, logReports);
        var graphProblems = new ArrayList<>(read.problems());
        if (!read.decisions().isEmpty() && graphProblems.isEmpty()) {
            var graph = read.models().getFirst();
            if (graph.graph().decisions().stream().allMatch(graph.graph()::canEvaluate)) {
                return read;
            }
            graphProblems.add("%s: decision model '%s': %s".formatted(source.location(), model.name(), graph.report()));
        }
        var apart = new ArrayList<String>();
        var decisions = new ArrayList<Decision>();
        model.decisions().forEach(decision -> decision(source, decision.name(), () -> alone(source, decision.name()), model, logReports, apart)
                .ifPresent(decisions::add));
        if (apart.isEmpty()) {
            return new Read(source, decisions, null, null, apart);
        }
        var problems = new ArrayList<>(tableProblems);
        graphProblems.stream().filter(problem -> !tableProblems.contains(problem)).forEach(problems::add);
        return new Read(source, List.of(), null, null, problems);
    }

    /** The decisions of a model that needs its graph, each evaluated through it. */
    private static Read graph(TableSource source, DecisionModel model, boolean logReports) {
        GraphModel graph;
        try {
            graph = GraphModel.of(source.location(), model, logReports);
        } catch (IllegalArgumentException e) {
            return Read.failed(source, e.getMessage());
        }
        var problems = new ArrayList<String>();
        var decisions = new ArrayList<Decision>();
        for (var decision : model.decisions()) {
            try {
                // the graph's tables log their reports when asked to: their engines evaluated alone do not log them again
                decisions.add(Decision.of(graph, decision.name(), false));
            } catch (IllegalArgumentException e) {
                problems.add(source.location() + ": " + e.getMessage());
            }
        }
        return new Read(source, decisions, null, null, problems);
    }

    private static DecisionTable alone(TableSource source, String name) {
        try (var dmn = source.opener().open()) {
            return DmnReader.read(dmn, name);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * A decision table, evaluated through a graph of that one decision where it needs its model and that graph has no ERROR,
     * else alone; none, with a problem, if it cannot be.
     *
     * @param table the table read alone, which throws if it cannot be
     */
    private static Optional<Decision> decision(TableSource source, String name, Supplier<DecisionTable> table, @Nullable DecisionModel model,
            boolean logReports, List<String> problems) {
        String refused = null;
        if (model != null && model.decision(name).filter(DecisionModel.Decision::needsModel).isPresent()) {
            var own = model.forDecision(name);
            try {
                var graph = GraphModel.of(source.location(), own, false);
                var decision = Decision.of(graph, name, false);
                var error = Stream.of(graph.report(), decision.report()).flatMap(report -> report.issues().stream())
                        .filter(issue -> issue.severity() == Severity.ERROR).findFirst();
                if (error.isEmpty()) {
                    return Optional.of(logReports ? Decision.of(GraphModel.of(source.location(), own, true), name, false) : decision);
                }
                refused = error.get().toString();
            } catch (IllegalArgumentException e) {
                refused = e.getMessage();
            }
        }
        try {
            var alone = Decision.of(source.location(), table.get(), logReports);
            if (refused == null) {
                return Optional.of(alone);
            }
            var issues = new ArrayList<>(alone.report().issues());
            issues.add(new Issue(Kind.NEEDS_MODEL, List.of(), ("decision '%s' is evaluated alone, where it does not read its inputs as its "
                    + "model declares them, because the model does not evaluate it: %s").formatted(name, refused), Map.of()));
            if (logReports) {
                LOG.log(Level.WARNING, issues.getLast().toString());
            }
            return Optional.of(new Decision(name, alone.location(), alone.table(), alone.engine(), new ValidationReport(issues), null));
        } catch (RuntimeException e) {
            problems.add(source.location() + ": " + e.getMessage());
            return Optional.empty();
        }
    }

    /** The decision with this name, if loaded. */
    public Optional<Decision> find(String name) {
        return Optional.ofNullable(byName.get(name));
    }

    /**
     * The decision with this name.
     *
     * @throws NoSuchElementException naming the decisions there are, if there is none by this name
     */
    public Decision get(String name) {
        var decision = byName.get(name);
        if (decision == null) {
            throw new NoSuchElementException("No decision named '%s'; there are %s".formatted(name, byName.keySet()));
        }
        return decision;
    }

    /**
     * The engine of the decision with this name, which evaluates its table alone; see {@link #get(String)}.
     *
     * @throws NoSuchElementException if there is no decision by this name, or only its model evaluates it: it is no table, or
     *                                one that no engine evaluates as the model does ({@link Decision#engine()})
     */
    public PraeceptaEngine<Map<String, @Nullable String>, Map<String, @Nullable String>> engine(String name) {
        var engine = get(name).engine();
        if (engine == null) {
            throw new NoSuchElementException(("Decision '%s' is %s, which has no engine of its own; evaluate it with evaluate(\"%s\", inputData)")
                    .formatted(name, get(name).table() == null ? "a literal expression" : "a table that only its model evaluates", name));
        }
        return engine;
    }

    /**
     * The decision requirements graphs of the files whose decisions require other decisions, or have literal expressions, and
     * one of each other table that needs its model to read its inputs, by location.
     */
    public List<GraphModel> models() {
        return models;
    }

    /**
     * Evaluates the decision with this name: a table read alone from its columns, a decision of a model from the
     * model's input data; see {@link Decision#evaluate(Map)} and {@link #get(String)}.
     */
    public List<Map<String, @Nullable String>> evaluate(String name, Map<String, @Nullable String> input) {
        return get(name).evaluate(input);
    }

    /** The decisions' names, in order. */
    public Set<String> names() {
        return byName.keySet();
    }

    /** The decisions, ordered by name. */
    public Collection<Decision> all() {
        return byName.values();
    }

    public boolean isEmpty() {
        return byName.isEmpty();
    }

    /**
     * Every decision as {@link Decision#describe()} gives it, under {@code decisions} by name, for a
     * management endpoint ({@code /actuator/praecepta} and its Micronaut and Quarkus counterparts); and, when files
     * hold decision requirements graphs, each as {@link GraphModel#describe()} gives it, under {@code models}, in
     * the order of their locations.
     */
    public Map<String, Object> describe() {
        var decisions = new LinkedHashMap<String, Object>();
        byName.forEach((name, decision) -> decisions.put(name, decision.describe()));
        if (models.isEmpty()) {
            return Map.of("decisions", Collections.unmodifiableMap(decisions));
        }
        var description = new LinkedHashMap<String, Object>();
        description.put("decisions", Collections.unmodifiableMap(decisions));
        description.put("models", models.stream().map(GraphModel::describe).toList());
        return Collections.unmodifiableMap(description);
    }

    /**
     * Parses a {@code fail-on} setting: {@code ERROR}, {@code WARNING}, or {@code NONE} (null), in any case, as
     * {@link Severity#failOn} reads it for every integration.
     *
     * @throws IllegalArgumentException for any other value, null included:
     *                                  {@code fail-on must be ERROR, WARNING or NONE, not <value>}
     */
    public static @Nullable Severity failOn(@Nullable String value) {
        try {
            return Severity.failOn(value);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("fail-on " + e.getMessage(), e);
        }
    }

    @Override
    public String toString() {
        return "Decisions" + byName.keySet();
    }
}
