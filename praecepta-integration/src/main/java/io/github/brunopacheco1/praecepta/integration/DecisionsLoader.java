/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.integration;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctionName;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.integration.TableLocations.Location;

/**
 * What every framework integration does with its settings: reads {@code locations} and {@code fail-on}, finds
 * the DMN files through the framework's own resource lookup, loads them, fails with every problem at once, and
 * logs what it loaded. So the Spring Boot starter, the Micronaut module and the Quarkus extension take the
 * same settings and word their problems alike; each supplies only its lookup and its logger.
 *
 * <pre>{@code
 * var decisions = new DecisionsLoader("praecepta", locations, "ERROR")   // locations: null when not set
 *         .load(location -> TableLocations.find(location, classLoader), log);
 * }</pre>
 *
 * The problems, all listed in one {@link DecisionsException}, are worded:
 * <ul>
 * <li>{@code <prefix>.fail-on must be ERROR, WARNING or NONE, not <value>}; the tables are then still loaded
 * and checked at ERROR, so their problems are listed too;</li>
 * <li>{@code <prefix>.external-functions: '<entry>' is not a Java function: ...}, and an entry that the application does not
 * provide ({@link #externalFunctions(List, Supplier)});</li>
 * <li>{@code <prefix>.external-functions is set in more than one part of the class path: ...}
 * ({@link #externalFunctionsSetIn}), or {@code ... is set in <file>, which is in an archive and takes the place of ...}
 * ({@link #externalFunctionsTakenFrom});</li>
 * <li>{@code <prefix>.locations is set but names no location};</li>
 * <li>{@code Location '<pattern>': ...}, for a malformed pattern ({@link Location#parse});</li>
 * <li>{@code <pattern>: no DMN file matches this location}, for a location set explicitly that finds nothing
 * (the default location may find nothing);</li>
 * <li>{@code <pattern>: cannot be searched (<why>)};</li>
 * <li>and what {@link Decisions#load} reports of the tables, as {@code <file>: <what>}.</li>
 * </ul>
 */
public final class DecisionsLoader {

    /** Finds the DMN files of one parsed location pattern, through the framework's resource lookup. */
    @FunctionalInterface
    public interface Finder {

        /**
         * @return the files found, each once
         * @throws IOException          if the location cannot be searched
         * @throws UncheckedIOException if a file found cannot be read; its message names the file
         */
        List<TableSource> find(Location location) throws IOException;
    }

    /** Where the loader reports what it loaded, through the framework's logging. */
    public interface Log {

        /**
         * One line: {@code Loaded 2 decision(s) from 1 DMN file(s): Discount, Fee}, or that none were found; then one
         * line per DMN file whose decision tables are loaded alone because its model uses what Praecepta does not
         * evaluate: {@code rules/fees.dmn: its decision tables are loaded alone, without its decision requirements
         * graph, which uses what Praecepta does not evaluate: ...}. If that is a Java function and there is no list, the line
         * names the setting. With a list, also one line that names the functions and says where the setting is, after the first.
         */
        void info(String message);

        /**
         * One line per validation issue below {@code fail-on}: {@code Discount: WARNING rule 3 can never be selected}, or of
         * a decision requirements graph, {@code Decision model Credit: ERROR ...}; also of a model whose tables are evaluated
         * alone, for a Java function it defines that is not on the list.
         */
        void warn(String message);
    }

    private final String prefix;
    private final @Nullable List<String> locations;
    private final @Nullable String failOn;
    private final List<TableSource> declared = new ArrayList<>();
    private final List<String> declaredProblems = new ArrayList<>();
    private @Nullable ExternalFunctions functions;
    private @Nullable ExternalFunctions functionsProvided;
    private boolean functionsOfBean;
    private List<String> functionProblems = List.of();
    private @Nullable String notProvided;
    private List<String> functionFiles = List.of();
    private List<String> functionPlaces = List.of();
    private @Nullable String functionsFrom;
    private Supplier<@Nullable String> application = () -> null;

    /**
     * @param prefix    the settings' prefix, as messages name them: {@code praecepta}, {@code quarkus.praecepta}
     * @param locations the {@code locations} setting: its patterns, each of which may itself be a comma-separated
     *                  list; null if it is not set, which is {@link TableLocations#DEFAULT}
     * @param failOn    the {@code fail-on} setting, as {@link Severity#failOn} reads it
     */
    public DecisionsLoader(String prefix, @Nullable List<String> locations, @Nullable String failOn) {
        this.prefix = Objects.requireNonNull(prefix, "prefix");
        this.locations = locations == null ? null : List.copyOf(locations);
        this.failOn = failOn;
    }

    /**
     * Adds DMN found elsewhere, such as the tables the Quarkus extension compiles from spreadsheets, and the
     * problems met while producing them, which are listed with the others. Of a file that the locations find too, only that is
     * loaded; several sources declared with one location, as two decisions of a file, are each loaded.
     */
    public DecisionsLoader declared(List<TableSource> sources, List<String> problems) {
        declared.addAll(sources);
        declaredProblems.addAll(problems);
        return this;
    }

    /**
     * Sets the Java functions that the models may call ({@link Decisions#load(java.util.Collection, Severity, boolean,
     * ExternalFunctions)}), where the caller has checked the setting itself. Only these can run.
     *
     * @param listed the functions, an empty list for none; null, the default, where the application sets no list
     */
    public DecisionsLoader externalFunctions(@Nullable ExternalFunctions listed) {
        functions = listed;
        functionsProvided = null;
        functionsOfBean = false;
        functionProblems = List.of();
        notProvided = null;
        return this;
    }

    /**
     * Sets the Java functions that the models may call from the {@code external-functions} setting, which is the list, and
     * from what the application provides, which has the calls: a function runs only if it is in both. The setting's entries
     * are only compared with those provided, so nothing is found by its name.
     *
     * <p>An entry that does not follow the grammar of {@link ExternalFunctionName}, and one that the application does not
     * provide, are problems that {@link #load} lists with the others. A function provided that is not in the setting cannot
     * be called.
     *
     * @param setting  the setting: its entries, which a framework may have split at the commas between an entry's
     *                 parameters; an empty list, or blank text, allows no function; null if it is not set, and then there is
     *                 no list, as without this call
     * @param provided gives the functions of the application's bean, or null if it has none. It is asked only for a setting
     *                 with entries, so a bean alone, such as one that a library brings, allows nothing. A
     *                 {@link DecisionsException} that it throws, as where there are two such beans, adds its problems to the others
     */
    public DecisionsLoader externalFunctions(@Nullable List<String> setting, Supplier<@Nullable ExternalFunctions> provided) {
        externalFunctions(null);
        functionsOfBean = true;
        if (setting == null) {
            return this;
        }
        var problems = new ArrayList<String>();
        functions = listed(setting, provided, problems);
        functionProblems = problems;
        return this;
    }

    /**
     * Says where the {@code external-functions} setting is set, for a framework that reads settings from files of every jar
     * on the class path, so that no dependency changes unseen what the application allows. The line that names the functions
     * says where too. A file of the application and one of a dependency that both set it are a problem that {@link #load}
     * lists, whichever of them counts: so are any two files in different archives, or in an archive and a directory, unless the
     * archive is known to be the application's ({@link #externalFunctionsTakenFrom}).
     *
     * @param classPathFiles the files of the class path that set it, as URLs
     * @param elsewhere      the other places that set it, such as an environment variable, as the log names them
     */
    public DecisionsLoader externalFunctionsSetIn(Collection<String> classPathFiles, Collection<String> elsewhere) {
        functionFiles = List.copyOf(classPathFiles);
        functionPlaces = Stream.concat(elsewhere.stream(), classPathFiles.stream()).toList();
        return this;
    }

    /**
     * Says which of the places given to {@link #externalFunctionsSetIn} the whole list comes from, for a framework that knows
     * the order in which they count. The log and the problems then name that one. If it is a file in an archive, which may be
     * a dependency's, no other place may set the list, or it is a problem that {@link #load} lists: a dependency would take
     * the place of what the application set. Another place, such as an environment variable, may take the place of a file.
     *
     * @param place       the place that counts, as {@link #externalFunctionsSetIn} names it
     * @param application gives the URL of a file that is the application's, such as its main class: what is in the same archive
     *                    is the application's too, as what is in a directory is. Null if it is not known. It is asked only if it matters
     */
    public DecisionsLoader externalFunctionsTakenFrom(String place, Supplier<@Nullable String> application) {
        functionsFrom = place;
        this.application = application;
        return this;
    }

    /** That a dependency sets the list beside the application, if one does. */
    private Optional<String> severalLists() {
        if (functions == null) {
            return Optional.empty();
        }
        String problem;
        if (functionFiles.size() > 1 && functionFiles.stream().map(this::othersArchive).distinct().count() > 1) {
            problem = "%s is set in more than one part of the class path: %s".formatted(functionsSetting(), String.join(", ", functionFiles));
        } else if (functionsFrom != null && functionFiles.contains(functionsFrom) && functionPlaces.size() > functionFiles.size()
                && !othersArchive(functionsFrom).isEmpty()) {
            problem = "%s is set in %s, which is in an archive and takes the place of the list set in %s".formatted(functionsSetting(), functionsFrom,
                    functionPlaces.stream().filter(place -> !functionFiles.contains(place)).collect(Collectors.joining(", ")));
        } else {
            return Optional.empty();
        }
        return Optional.of(problem + ". What a dependency sets must not change which Java functions models may call: set it in the application's "
                + "own configuration alone");
    }

    /** The URL of the archive that a file is in, which is before the last {@code !/}; empty for one in a directory. */
    private static String archive(String file) {
        return file.substring(0, Math.max(0, file.lastIndexOf("!/")));
    }

    /** The archive that a file is in, empty for a file of the application: in a directory, as in a build, or in the archive of its class. */
    private String othersArchive(String file) {
        var archive = archive(file);
        var own = archive.isEmpty() ? null : application.get();
        return own != null && archive.equals(archive(own)) ? "" : archive;
    }

    /** The place that sets the list, or those that do where it is not known which counts; empty if none is known. */
    private String functionsPlace() {
        return functionsFrom != null ? functionsFrom : String.join(", ", functionPlaces);
    }

    /** The functions of a setting, adding to {@code problems} the entries that are wrong or that the application does not provide. */
    private ExternalFunctions listed(List<String> setting, Supplier<@Nullable ExternalFunctions> provided, List<String> problems) {
        List<String> names;
        try {
            names = ExternalFunctionName.parseAll(setting).stream().map(ExternalFunctionName::toString).toList();
        } catch (IllegalArgumentException e) {
            String.valueOf(e.getMessage()).lines().forEach(problem -> problems.add(functionsSetting() + ": " + problem));
            // loading fails for it, and calls no function: with all of them, no model is a problem for one that is listed
            var provides = ask(provided, problems);
            return provides != null ? provides : ExternalFunctions.builder().build();
        }
        return names.isEmpty() ? ExternalFunctions.builder().build() : provided(names, provided, problems);
    }

    /** What the application provides, adding to {@code problems} what is wrong with it. */
    private static @Nullable ExternalFunctions ask(Supplier<@Nullable ExternalFunctions> provided, List<String> problems) {
        try {
            return provided.get();
        } catch (DecisionsException e) {
            problems.addAll(e.problems());
            return null;
        }
    }

    /** The functions listed, keeping in {@link #notProvided} those that the application does not provide, unless there is a problem with it. */
    private ExternalFunctions provided(List<String> names, Supplier<@Nullable ExternalFunctions> provided, List<String> problems) {
        var provides = ask(provided, problems);
        var calls = Objects.requireNonNullElseGet(provides, () -> ExternalFunctions.builder().build());
        functionsProvided = calls;
        var missing = names.stream().filter(name -> !calls.names().contains(name)).toList();
        if (missing.isEmpty()) {
            return calls.only(names);
        }
        if (problems.isEmpty()) {
            notProvided = (provides == null
                    ? "%s lists what no bean of type ExternalFunctions provides: %s. List it in externalFunctions of the Maven or Gradle "
                            + "plugin too, and declare a bean that returns PraeceptaFunctions.functions()"
                    : "%s lists what the application's ExternalFunctions bean does not provide: %s. List it in externalFunctions of the Maven "
                            + "or Gradle plugin too, if the bean returns PraeceptaFunctions.functions(), or add it to the bean")
                    .formatted(functionsSetting(), String.join(", ", missing));
        }
        // loading fails for it: it is on the list all the same, so that no model is a problem for calling it
        var listed = ExternalFunctions.builder().addAll(calls.only(names.stream().filter(calls.names()::contains).toList()));
        missing.forEach(name -> listed.add(name, arguments -> {
            throw new IllegalStateException("The application does not provide " + name);
        }));
        return listed.build();
    }

    private String functionsSetting() {
        return prefix + ".external-functions";
    }

    /**
     * That the application does not provide a function, and where the setting that lists it is: a dependency's file may have
     * taken the place of the application's. Where several set it, that is the one problem, so that nobody provides what a
     * dependency lists.
     */
    private Optional<String> notProvided() {
        var place = functionsPlace().isEmpty() ? "" : ". The list is set in " + functionsPlace();
        return Optional.ofNullable(notProvided).map(problem -> problem + place);
    }

    /** What to add a function to, for the models to call it: also to what the application's bean has, if it has the calls. */
    private String whereToAdd() {
        return functionsOfBean ? functionsSetting() + ", and to externalFunctions of the Maven or Gradle plugin, which writes its call"
                : functionsSetting();
    }

    /** The location patterns the settings name, in order: the default one when {@code locations} is not set. */
    public List<String> patterns() {
        if (locations == null) {
            return List.of(TableLocations.DEFAULT);
        }
        return locations.stream().flatMap(location -> TableLocations.split(location).stream()).toList();
    }

    /**
     * Finds and loads the tables, then logs how many decisions were loaded, each DMN file whose decision tables are
     * loaded alone because its model uses what Praecepta does not evaluate (one line at INFO naming the file and the
     * feature), and every validation issue below {@code fail-on} as a warning, once: the
     * engines do not log their reports themselves ({@link Decisions#load(java.util.Collection, Severity, boolean)}).
     *
     * @throws DecisionsException listing every problem with the settings, the locations or the tables
     */
    public Decisions load(Finder finder, Log log) {
        var problems = new ArrayList<String>();
        var severity = severity(problems);
        var patterns = patterns();
        var sources = sources(finder, patterns, problems);
        var decisions = Decisions.empty();
        problems.addAll(functionProblems);
        var several = severalLists();
        several.or(this::notProvided).ifPresent(problems::add);
        // where it is not clear whose list counts, no model is a problem for a function that is not on the one that does
        var listed = several.isPresent() && functionsProvided != null ? functionsProvided : functions;
        var fallbacks = new ArrayList<String>();
        var warnings = new ArrayList<String>();
        try {
            // the issues are logged below, through the framework's logger, once each: not by the engines too
            decisions = Decisions.load(sources.values(), severity, listed,
                    new Decisions.Reporting(false, fallbacks::add, warnings::add, functionsSetting(), whereToAdd(), prefix + ".fail-on NONE"));
        } catch (DecisionsException e) {
            problems.addAll(e.problems());
        }
        if (!problems.isEmpty()) {
            throw new DecisionsException(problems);
        }
        logLoaded(decisions, sources.size(), patterns, log);
        logFunctions(log);
        fallbacks.forEach(log::info);
        warnings.forEach(log::warn);
        logIssues(decisions, log);
        return decisions;
    }

    /** The severity {@code fail-on} names; ERROR, with a problem, if it names none. */
    private @Nullable Severity severity(List<String> problems) {
        try {
            return Severity.failOn(failOn);
        } catch (IllegalArgumentException e) {
            problems.add(prefix + ".fail-on " + e.getMessage());
            return Severity.ERROR;
        }
    }

    /**
     * The DMN files the patterns find, each once, and the tables declared beside them, in the order of their locations; adding to
     * {@code problems} a location set explicitly that names nothing, finds nothing or cannot be searched.
     */
    private Map<String, TableSource> sources(Finder finder, List<String> patterns, List<String> problems) {
        boolean explicit = locations != null;
        if (explicit && patterns.isEmpty()) {
            problems.add(prefix + ".locations is set but names no location");
        }
        var sources = new TreeMap<String, TableSource>();
        for (var pattern : patterns) {
            find(finder, pattern, explicit, problems).forEach(source -> sources.putIfAbsent(source.location(), source));
        }
        var found = Set.copyOf(sources.keySet());
        for (int i = 0; i < declared.size(); i++) {
            var source = declared.get(i);
            if (!found.contains(source.location())) {
                sources.put(source.location() + "#" + i, source);
            }
        }
        problems.addAll(declaredProblems);
        return sources;
    }

    /** Logs what was loaded. */
    private static void logLoaded(Decisions decisions, int files, List<String> patterns, Log log) {
        if (decisions.isEmpty()) {
            log.info("No decision tables found at " + String.join(", ", patterns));
        } else {
            log.info("Loaded %d decision(s) from %d DMN file(s): %s".formatted(decisions.names().size(), files,
                    String.join(", ", decisions.names())));
        }
    }

    /** Logs the Java functions that the models may call, where there is a list. */
    private void logFunctions(Log log) {
        var listed = functions;
        if (listed != null) {
            var allowed = listed.names().isEmpty() ? "Models may call no Java function: %s is empty".formatted(functionsSetting())
                    : "Models may call the Java functions of %s: %s".formatted(functionsSetting(), String.join(", ", listed.names()));
            log.info(functionsPlace().isEmpty() ? allowed : "%s (set in %s)".formatted(allowed, functionsPlace()));
        }
    }

    /** Logs each issue of a model or a decision below {@code fail-on}, once. */
    private static void logIssues(Decisions decisions, Log log) {
        for (var model : decisions.models()) {
            model.report().issues().forEach(issue -> log.warn(Decisions.issueMessage(model.name(), issue)));
        }
        for (var decision : decisions.all()) {
            decision.report().issues().forEach(issue -> log.warn(decision.name() + ": " + issue));
        }
    }

    /** The files one location finds, or none, adding to problems what goes wrong. */
    private static List<TableSource> find(Finder finder, String pattern, boolean explicit, List<String> problems) {
        try {
            var found = finder.find(Location.parse(pattern));
            if (found.isEmpty() && explicit) {
                problems.add(pattern + ": no DMN file matches this location");
            }
            return found;
        } catch (IllegalArgumentException e) {
            problems.add(e.getMessage());
        } catch (IOException | UncheckedIOException e) {
            problems.add("%s: cannot be searched (%s)".formatted(pattern, e.getMessage()));
        }
        return List.of();
    }
}
