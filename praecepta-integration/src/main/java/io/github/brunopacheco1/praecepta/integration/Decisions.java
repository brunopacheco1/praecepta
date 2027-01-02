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
import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.ValidationReport;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.exceptions.UnsupportedFeatureException;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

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
     * ({@code NEEDS_MODEL}, a WARNING). The whole rule, which the build plugins follow too, is in docs/INTEGRATIONS.md,
     * <i>Alone, or through a graph</i>.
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
        return load(sources, failOn, logReports, null);
    }

    /**
     * As {@link #load(Collection, Severity, boolean)}, with a list of the Java functions that the models may call (DMN 1.5,
     * 10.3.2.13.3). Every model loaded may call every function on the list, and no other function can run. None runs while
     * the files are loaded. Without a list, this is {@link #load(Collection, Severity, boolean)}.
     *
     * <p>With a list, even an empty one, a file that defines functions in Java is a decision model as any other, where
     * without one its decision tables are read alone, or it is rejected. So one of its decisions that is not a table is
     * loaded too, and its decisions are evaluated through its graph, from the model's input data. A function that is not on
     * the list is a validation issue: an ERROR where a decision needs it, which then cannot be evaluated, while the others
     * can, and a WARNING where none does. So files that load without a list may fail to load with one, if {@code failOn} is
     * not null. The problem then says so, and what to change.
     *
     * <p>In a file whose tables are evaluated each on its own, no table needs a function. One that is not on the list is then a
     * WARNING once for the file: in the {@link GraphModel#report() report} of the first graph of one decision or, where every
     * table is evaluated alone, in no report. It fails loading at {@code failOn} WARNING, and is logged as a warning by this
     * class if {@code logReports} is true.
     *
     * @param functions the functions, an empty list for none; null for no list
     */
    public static Decisions load(Collection<TableSource> sources, @Nullable Severity failOn, boolean logReports,
            @Nullable ExternalFunctions functions) {
        Consumer<String> silent = message -> {
            // the caller does not log
        };
        return load(sources, failOn, functions, new Reporting(logReports, logReports ? message -> LOG.log(Level.INFO, message) : silent,
                logReports ? message -> LOG.log(Level.WARNING, message) : silent,
                "the list of Java functions", "the list of Java functions", "a null failOn"));
    }

    /**
     * What a load gives its caller beside the decisions, and how its messages name the settings.
     *
     * @param engines   whether each engine, and each graph, logs its validation report
     * @param info      takes the line to log of each file whose decision tables are read alone ({@link #fallbackMessage}), or
     *                  whose graph cannot be checked for Java functions, whether or not loading then fails
     * @param warning   takes the line to log of each issue below {@code failOn} that no decision's or model's report has
     * @param functions the setting of the list of Java functions
     * @param add       what to add a Java function to, for models to call it
     * @param noFailure the setting with which no validation issue fails loading
     */
    record Reporting(boolean engines, Consumer<String> info, Consumer<String> warning, String functions, String add, String noFailure) {
    }

    static Decisions load(Collection<TableSource> sources, @Nullable Severity failOn, @Nullable ExternalFunctions functions,
            Reporting reporting) {
        var problems = new ArrayList<String>();
        var byName = new TreeMap<String, Decision>();
        var models = new ArrayList<GraphModel>();
        var imports = new ImportedSources(sources);
        var loading = new Loading(imports, failOn, functions, reporting, problems);
        var reads = new ArrayList<Read>();
        for (var source : sources) {
            reads.add(read(source, loading));
        }
        var used = usedSources(reads, imports);
        for (var read : reads) {
            var source = read.source();
            problems.addAll(read.problems());
            var library = read.library();
            if (library != null && !used.contains(source)) {
                problems.add(source.location() + ": " + unused(library));
            }
            var fallback = read.fallback();
            if (fallback != null) {
                reporting.info().accept(fallback);
            }
            for (var model : read.models()) {
                models.add(model);
                loading.fails(source, model.name(), model.report());
            }
            var unlisted = read.unlisted();
            if (unlisted != null && !loading.fails(source, unlisted.model(), unlisted.report())) {
                unlisted.report().issues().forEach(issue -> reporting.warning().accept(issueMessage(unlisted.model(), issue)));
            }
            for (var decision : read.decisions()) {
                loading.add(source, decision, byName);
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

    /**
     * What the files loaded together share.
     *
     * @param imports   the files, among which those a model imports are found
     * @param failOn    the validation severity that fails loading, or null for none
     * @param functions the list of the Java functions that the models may call, or null for none
     * @param reporting what the load gives its caller beside the decisions
     * @param problems  what is wrong so far
     */
    private record Loading(ImportedSources imports, @Nullable Severity failOn, @Nullable ExternalFunctions functions, Reporting reporting,
            List<String> problems) {

        /** Adds a decision to those loaded; to the problems, if another has its name or an issue is at least as severe as {@code failOn}. */
        void add(TableSource source, Decision decision, Map<String, Decision> byName) {
            var other = byName.putIfAbsent(decision.name(), decision);
            if (other != null) {
                problems.add("%s: decision '%s' is also defined in %s".formatted(source.location(), decision.name(), other.location()));
            } else if (failOn != null && decision.report().hasIssuesAtLeast(failOn)) {
                problems.add("%s: decision '%s' has validation issues at %s or above:%n  %s".formatted(source.location(),
                        decision.name(), failOn, decision.report().toString().replace("\n", "\n  ")));
            }
        }

        /**
         * Adds to the problems what a model's graph reports, if an issue is at least as severe as {@code failOn}.
         *
         * @return whether there was such an issue
         */
        boolean fails(TableSource source, String model, ValidationReport report) {
            var severity = failOn;
            if (severity == null || !report.hasIssuesAtLeast(severity)) {
                return false;
            }
            boolean unlisted = report.issues().stream().anyMatch(issue -> isUnlisted(issue) && issue.severity().compareTo(severity) >= 0);
            problems.add("%s: decision model '%s' has validation issues at %s or above:%n  %s%s".formatted(source.location(), model, severity,
                    report.toString().replace("\n", "\n  "), explanation(source, unlisted)));
            return true;
        }

        /**
         * What follows the issues that fail a file where there is a list of Java functions: how to allow a function, where one
         * that is not on the list is among them; and that without the list the file's tables would be loaded alone, as an
         * application that set one may find that it no longer starts for a file that loaded before. Nothing without a list.
         */
        private String explanation(TableSource source, boolean unlisted) {
            if (functions == null) {
                return "";
            }
            var allow = unlisted ? "%n  %s.".formatted(toAllow()) : "";
            return isTablesWithoutList(source) ? allow + ("%n  The file is checked as a decision requirements graph, and not only as "
                    + "its decision tables, because of %s; with %s, what can be evaluated is loaded.")
                            .formatted(reporting.functions(), reporting.noFailure()) : allow;
        }

        /** How to let models call a Java function. */
        private String toAllow() {
            return "To let models call a Java function, add it to " + reporting.add();
        }

        /**
         * What follows the line logged of a file whose tables are read alone: how to allow a Java function, if the file is one
         * that a list, even an empty one, has read as a model. So nobody has to find in the documents what the setting is.
         */
        private String toReadWithList(TableSource source) {
            if (functions == null) {
                try (var dmn = source.opener().open()) {
                    DmnReader.readModel(dmn, imports, ExternalFunctions.builder().build());
                    return ". " + toAllow();
                } catch (IOException | RuntimeException e) {
                    return ""; // it uses something else too, which its own line names
                }
            }
            return "";
        }

        /** Whether a file that is read as a model with a list of Java functions has its decision tables read alone without one. */
        private boolean isTablesWithoutList(TableSource source) {
            try (var dmn = source.opener().open()) {
                DmnReader.readModel(dmn, imports);
                return false;
            } catch (UnsupportedFeatureException e) {
                return hasTables(source);
            } catch (IOException | RuntimeException e) {
                return false; // it was read before, and there is nothing to add to its issues
            }
        }

        /** Whether a file has decision tables that can be read alone. */
        private static boolean hasTables(TableSource source) {
            try (var dmn = source.opener().open()) {
                return !DmnReader.readAll(dmn).isEmpty();
            } catch (IOException | RuntimeException e) {
                return false;
            }
        }
    }

    /** Whether an issue is that of a Java function that is not on the list. */
    private static boolean isUnlisted(Issue issue) {
        return issue.kind() == Kind.EXTERNAL_FUNCTION || issue.kind() == Kind.UNUSED_EXTERNAL_FUNCTION;
    }

    /** The line logged of an issue of a decision model. */
    static String issueMessage(String model, Issue issue) {
        return "Decision model " + model + ": " + issue;
    }

    /**
     * What a source holds.
     *
     * @param source    the source
     * @param decisions its decisions
     * @param models    the graphs they are evaluated through
     * @param fallback  the line to log if its decision tables are read alone because its model uses what Praecepta does
     *                  not evaluate, else null
     * @param unlisted  the Java functions of its model that are not on the list, if every one of its decision tables is
     *                  evaluated alone, as a graph's report names them otherwise; null if there are none
     * @param library   its model, if it has no decisions: a library of functions, services or types for the models that
     *                  import it, else null
     * @param problems  what is wrong with it
     */
    private record Read(TableSource source, List<Decision> decisions, List<GraphModel> models, @Nullable String fallback,
            @Nullable Unlisted unlisted, @Nullable DecisionModel library, List<String> problems) {

        /** A source whose decisions are tables, each evaluated on its own: alone, or through a graph of that one decision. */
        static Read ofTables(TableSource source, List<Decision> decisions, @Nullable String fallback, @Nullable Unlisted unlisted,
                List<String> problems) {
            return new Read(source, decisions, decisions.stream().map(Decision::model).filter(Objects::nonNull).toList(), fallback, unlisted,
                    null, problems);
        }

        /** A source that gives nothing, for the one problem given. */
        static Read failed(TableSource source, @Nullable String problem) {
            return failed(source, List.of(source.location() + ": " + problem));
        }

        /** A source that gives nothing, for these problems. */
        static Read failed(TableSource source, List<String> problems) {
            return new Read(source, List.of(), List.of(), null, null, null, problems);
        }
    }

    /** What the graph of a model of this name reports of the Java functions that are not on the list. */
    private record Unlisted(String model, ValidationReport report) {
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

    private static Read read(TableSource source, Loading loading) {
        DecisionModel model = null;
        RuntimeException rejected = null;
        try (var dmn = source.opener().open()) {
            model = DmnReader.readModel(dmn, loading.imports(), loading.functions());
        } catch (IOException e) {
            return Read.failed(source, "cannot be read (%s)".formatted(e.getMessage()));
        } catch (RuntimeException e) {
            // not a decision model Praecepta evaluates as a graph: one with what Praecepta does not evaluate, or not well
            // formed (two elements of one name, an import it cannot find...), which a file of decision tables read alone
            // need not be; its tables are read alone, and if it has none, why the model was rejected is the problem
            rejected = e;
        }
        if (model != null && model.decisions().isEmpty()) {
            return new Read(source, List.of(), List.of(), null, null, model, List.of());
        }
        if (model != null && GraphModel.needed(model)) {
            return graph(source, model, loading, loading.reporting().engines());
        }
        var problems = new ArrayList<String>();
        var tables = tables(source, model, loading, problems);
        if (model != null && tables.isEmpty()) {
            // tables that only their model types, such as one whose output is a list, or ones no one can read
            return graphInstead(source, model, loading, problems);
        }
        if (!(rejected instanceof UnsupportedFeatureException unsupported)) {
            if (rejected != null && tables.isEmpty()) {
                // a model that is no file of tables either: why it was rejected, such as an import it cannot find, says more
                return Read.failed(source, rejected.getMessage());
            }
            return model == null ? Read.ofTables(source, tables, null, null, problems) : each(source, tables, model, loading, problems);
        }
        if (tables.isEmpty()) {
            return Read.failed(source, unsupported.getMessage());
        }
        return Read.ofTables(source, tables, fallbackMessage(source.location(), unsupported) + loading.toReadWithList(source), null, problems);
    }

    /**
     * The decision tables of a model, each evaluated on its own, with the Java functions the model defines that are not on
     * the list, once for the file, as no table needs them: in the report of the first graph of one decision, whose model has
     * no others, or on their own where every table is evaluated alone.
     */
    private static Read each(TableSource source, List<Decision> decisions, DecisionModel model, Loading loading, List<String> problems) {
        var issues = unlisted(source, model, loading);
        if (issues.isEmpty()) {
            return Read.ofTables(source, decisions, null, null, problems);
        }
        var reported = new ArrayList<>(decisions);
        for (int i = 0; i < reported.size(); i++) {
            var decision = reported.get(i);
            var graph = decision.model();
            if (graph != null) {
                reported.set(i, new Decision(decision.name(), decision.location(), decision.table(), decision.engine(), decision.report(),
                        graph.withIssues(issues)));
                if (loading.reporting().engines()) { // as the graph has logged its own
                    issues.forEach(issue -> loading.reporting().warning().accept(issueMessage(model.name(), issue)));
                }
                return Read.ofTables(source, reported, null, null, problems);
            }
        }
        return Read.ofTables(source, decisions, null, new Unlisted(model.name(), new ValidationReport(issues)), problems);
    }

    /**
     * The Java functions that are not on the list, of a model whose decision tables are evaluated each on its own. Its graph is
     * built for them alone, as what else it reports does not concern the tables. If it cannot be built, one line is logged.
     */
    private static List<Issue> unlisted(TableSource source, DecisionModel model, Loading loading) {
        if (loading.functions() == null) {
            return List.of();
        }
        try {
            return GraphModel.of(source.location(), model, false, loading.functions()).report().issues().stream().filter(Decisions::isUnlisted)
                    .toList();
        } catch (IllegalArgumentException e) {
            loading.reporting().info().accept(("%s: whether it defines Java functions that are not in %s is not checked, because its decision "
                    + "requirements graph cannot be built: %s").formatted(source.location(), loading.reporting().functions(), e.getMessage()));
            return List.of();
        }
    }

    /**
     * Each decision table of a source, read alone, as {@code DmnReader.readAll} reads them, or through its model where it
     * needs that.
     *
     * @param model the source's model; null if it is none that Praecepta evaluates
     */
    private static List<Decision> tables(TableSource source, @Nullable DecisionModel model, Loading loading, List<String> problems) {
        try (var dmn = source.opener().open()) {
            var decisions = new ArrayList<Decision>();
            for (var table : DmnReader.readAll(dmn)) {
                decision(source, table.name(), () -> table, model, loading, problems).ifPresent(decisions::add);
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
    private static Read graphInstead(TableSource source, DecisionModel model, Loading loading, List<String> tableProblems) {
        var read = graph(source, model, loading, false);
        var graphProblems = new ArrayList<>(read.problems());
        if (!read.decisions().isEmpty() && graphProblems.isEmpty()) {
            var graph = read.models().getFirst();
            if (graph.graph().decisions().stream().allMatch(graph.graph()::canEvaluate)) {
                return loading.reporting().engines() ? graph(source, model, loading, true) : read;
            }
            graphProblems.add("%s: decision model '%s': %s".formatted(source.location(), model.name(), graph.report()));
        }
        var apart = new ArrayList<String>();
        var decisions = new ArrayList<Decision>();
        model.decisions().forEach(decision -> decision(source, decision.name(), () -> alone(source, decision.name()), model, loading, apart)
                .ifPresent(decisions::add));
        if (apart.isEmpty()) {
            return each(source, decisions, model, loading, apart);
        }
        var problems = new ArrayList<>(tableProblems);
        graphProblems.stream().filter(problem -> !tableProblems.contains(problem)).forEach(problems::add);
        return Read.failed(source, problems);
    }

    /** The decisions of a model that needs its graph, each evaluated through it. */
    private static Read graph(TableSource source, DecisionModel model, Loading loading, boolean logReports) {
        GraphModel graph;
        try {
            graph = GraphModel.of(source.location(), model, logReports, loading.functions());
        } catch (IllegalArgumentException e) {
            return Read.failed(source, e.getMessage());
        }
        var problems = new ArrayList<String>();
        var decisions = new ArrayList<Decision>();
        for (var decision : model.decisions()) {
            try {
                // the graph's tables log their reports when asked to: their engines evaluated alone do not log them again
                decisions.add(withIssues(Decision.of(graph, decision.name(), false), EngineInputs.unlikeModel(graph, decision), logReports));
            } catch (IllegalArgumentException e) {
                problems.add(source.location() + ": " + e.getMessage());
            }
        }
        return new Read(source, decisions, List.of(graph), null, null, null, problems);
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
            Loading loading, List<String> problems) {
        boolean logReports = loading.reporting().engines();
        String refused = null;
        if (model != null && model.decision(name).filter(DecisionModel.Decision::needsModel).isPresent()) {
            var own = model.forDecision(name);
            try {
                var graph = GraphModel.of(source.location(), own, false, loading.functions());
                var decision = Decision.of(graph, name, false);
                var error = Stream.of(graph.report(), decision.report()).flatMap(report -> report.issues().stream())
                        .filter(issue -> issue.severity() == Severity.ERROR).findFirst();
                if (error.isEmpty()) {
                    return Optional.of(logReports
                            ? Decision.of(GraphModel.of(source.location(), own, true, loading.functions()), name, false) : decision);
                }
                refused = error.get().toString();
            } catch (IllegalArgumentException e) {
                refused = e.getMessage();
            }
        }
        try {
            var misread = refused == null ? misreadText(name, model) : List.<Issue>of();
            var alone = Decision.of(source.location(), table.get(), logReports && misread.isEmpty());
            if (!misread.isEmpty()) {
                return Optional.of(withMisread(alone, name, misread, logReports));
            }
            return Optional.of(refused == null ? alone : withIssues(alone, List.of(new Issue(Kind.NEEDS_MODEL, List.of(),
                    ("decision '%s' is evaluated alone, where it does not read its inputs as its model declares them, because the model does not "
                            + "evaluate it: %s").formatted(name, refused), Map.of())), logReports));
        } catch (RuntimeException e) {
            problems.add(source.location() + ": " + e.getMessage());
            return Optional.empty();
        }
    }

    /** A table evaluated alone, with what it misreads in its report, which is logged here as its engine has not logged its own. */
    private static Decision withMisread(Decision alone, String name, List<Issue> misread, boolean log) {
        // where the model lacks types only, what never works in the table alone is the same fault
        boolean untyped = misread.stream().allMatch(issue -> issue.kind() == Kind.NEEDS_MODEL);
        var own = alone.report().issues().stream().filter(issue -> !untyped || issue.kind() != Kind.NEVER_WORKS);
        var report = new ValidationReport(Stream.concat(own, misread.stream().filter(issue -> issue.kind() == Kind.NEEDS_MODEL)).toList());
        if (log) {
            LOG.log(Level.WARNING, "Decision table ''{0}'' has {1} validation issue(s):\n{2}", name, report.issues().size(), report);
        }
        return withReport(alone, report);
    }

    /** A decision with more issues in its report, each of which is logged if its engine's are. */
    private static Decision withIssues(Decision decision, List<Issue> more, boolean log) {
        if (more.isEmpty()) {
            return decision;
        }
        if (log) {
            more.forEach(issue -> LOG.log(Level.WARNING, issue.toString()));
        }
        return withReport(decision, new ValidationReport(Stream.concat(decision.report().issues().stream(), more.stream()).toList()));
    }

    private static Decision withReport(Decision decision, ValidationReport report) {
        return new Decision(decision.name(), decision.location(), decision.table(), decision.engine(), report, decision.model());
    }

    /**
     * What a table evaluated alone reads wrongly, as its model's graph finds it, where the decision requires input data that declare
     * no type: the table itself does not know that they declare none.
     */
    private static List<Issue> misreadText(String name, @Nullable DecisionModel model) {
        var decision = model == null ? null : model.decision(name).orElse(null);
        if (model == null || decision == null || decision.requiredInputs().stream().noneMatch(required -> model.inputData().stream()
                .anyMatch(input -> input.name().equals(required) && input.type() instanceof FeelType.Any))) {
            return List.of();
        }
        try {
            return DecisionGraph.misreadText(model.forDecision(name));
        } catch (IllegalArgumentException | InvalidDecisionTableException e) {
            return List.of(); // the table is evaluated alone, whatever its model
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
