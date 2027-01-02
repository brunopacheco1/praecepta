/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.ValidationReport;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;

/**
 * A compiled table, or a compiled decision model: what a build tool writes and reports.
 *
 * @param table       the table as loaded; null for a decision model compiled as a decision requirements graph
 * @param packageName package of the generated classes and DMN resource
 * @param className   simple name of the generated decision class; of a decision model, of its model class
 *                    ({@code CreditModel}), which loads the DMN resource
 * @param report      the engine's static analysis of the table, to report as the tool's warnings; of a decision model, its
 *                    graph's validation report (cycles, missing requirements, type mismatches). With a list of Java functions
 *                    ({@link CompilerOptions#externalFunctions()}), either has those its file defines that are not on the list
 * @param dmn         the table, or the decision model, as DMN, to ship as {@link #resourcePath()} next to the classes
 * @param sources     generated sources by simple class name, in {@link #language()}
 * @param model       the decision model compiled as a graph; null for a table
 * @param reports     every report to give as the tool's warnings, by the generated class it concerns: the table's by
 *                    {@code className}; of a decision model, its graph's by the model class and each decision table's
 *                    by its decision's class
 * @param imports     the models a decision model imports (DMN 1.5, 6.3.3), as DMN, by their resource's file name, to ship
 *                    in the package's directory beside {@link #resourcePath()}, where the model class reads them; empty
 *                    for a model that imports none, and for a table
 * @param language    the language of {@link #sources()}, which names their files' extension
 */
public record CompiledTable(@Nullable DecisionTable table, String packageName, String className, ValidationReport report, String dmn,
        Map<String, String> sources, @Nullable DecisionModel model, Map<String, ValidationReport> reports, Map<String, String> imports,
        Language language) {

    public CompiledTable {
        sources = Collections.unmodifiableMap(new LinkedHashMap<>(sources));
        reports = Collections.unmodifiableMap(new LinkedHashMap<>(reports));
        imports = Collections.unmodifiableMap(new LinkedHashMap<>(imports));
        Objects.requireNonNull(language, "language");
    }

    /** A compiled table or decision model whose sources are Java. */
    public CompiledTable(@Nullable DecisionTable table, String packageName, String className, ValidationReport report, String dmn,
            Map<String, String> sources, @Nullable DecisionModel model, Map<String, ValidationReport> reports, Map<String, String> imports) {
        this(table, packageName, className, report, dmn, sources, model, reports, imports, Language.JAVA);
    }

    /** A compiled decision model that imports no other. */
    public CompiledTable(@Nullable DecisionTable table, String packageName, String className, ValidationReport report, String dmn,
            Map<String, String> sources, @Nullable DecisionModel model, Map<String, ValidationReport> reports) {
        this(table, packageName, className, report, dmn, sources, model, reports, Map.of());
    }

    /** A compiled table: its report is the only one, by its class. */
    public CompiledTable(DecisionTable table, String packageName, String className, ValidationReport report, String dmn,
            Map<String, String> sources) {
        this(table, packageName, className, report, dmn, sources, null, Map.of(className, report));
    }

    /** This table or decision model with another {@link #report}, in place of that of {@link #className()} in the {@link #reports} too. */
    CompiledTable withReport(ValidationReport other) {
        var all = new LinkedHashMap<>(reports);
        all.put(className, other);
        return new CompiledTable(table, packageName, className, other, dmn, sources, model, all, imports, language);
    }

    /**
     * The classes generated: {@link #className()} first, then the others, as a build tool checks that no two tables
     * generate one class.
     */
    public List<String> classNames() {
        var names = new ArrayList<String>();
        names.add(className);
        sources.keySet().stream().filter(name -> !name.equals(className)).forEach(names::add);
        return List.copyOf(names);
    }

    /**
     * What was compiled, for a build tool's log: {@code 3 rules, FIRST} for a table, {@code 3 decisions} for a decision
     * model (those of its model, of which the generated classes evaluate the ones compiled).
     */
    public String summary() {
        return table != null ? "%d rules, %s".formatted(table.rules().size(), table.hitPolicy())
                : "%d decisions".formatted(Objects.requireNonNull(model, "what is not a table is a decision model").decisions().size());
    }

    /**
     * The fully qualified name of the generated provider of the typed decisions ({@code com.acme.DiscountDecisions}),
     * which {@link TypedDecisionsServices} lists for the framework integrations (#191).
     */
    public String providerClass() {
        return (packageName.isEmpty() ? "" : packageName + ".") + className + TypedSources.PROVIDER_SUFFIX;
    }

    /**
     * Where the generated decision class reads the DMN from: {@code com/acme/rules/Discount.dmn}, a class path
     * resource (and so the file to list in a native image's resource configuration).
     */
    public String resourcePath() {
        return packagePath() + className + ".dmn";
    }

    /**
     * Writes the DMN resource under {@code resourceRoot} and the sources under {@code sourceRoot} ({@code .java} or
     * {@code .kt} files, as {@link #language()} says), each in the package's directory.
     *
     * @return the files written: the DMN resource, those of the models it imports, then the sources
     */
    public List<Path> write(Path sourceRoot, Path resourceRoot) throws IOException {
        var written = new ArrayList<Path>();
        written.add(write(resourceRoot.resolve(resourcePath()), dmn));
        for (var imported : imports.entrySet()) {
            written.add(write(resourceRoot.resolve(packagePath() + imported.getKey()), imported.getValue()));
        }
        for (var source : sources.entrySet()) {
            written.add(write(sourceRoot.resolve(packagePath() + source.getKey() + "." + language.extension()), source.getValue()));
        }
        return written;
    }

    private String packagePath() {
        return packageName.isEmpty() ? "" : packageName.replace('.', '/') + "/";
    }

    private static Path write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }
}
