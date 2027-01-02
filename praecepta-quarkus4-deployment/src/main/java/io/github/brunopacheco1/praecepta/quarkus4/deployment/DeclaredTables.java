/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import io.github.brunopacheco1.praecepta.compiler.ColumnDefinition;
import io.github.brunopacheco1.praecepta.compiler.CompilerOptions;
import io.github.brunopacheco1.praecepta.compiler.ExternalFunctionList;
import io.github.brunopacheco1.praecepta.compiler.JavaOptions;
import io.github.brunopacheco1.praecepta.compiler.TableCompiler;
import io.github.brunopacheco1.praecepta.compiler.TableDefinition;
import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.ValidationReport;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.quarkus4.deployment.PraeceptaBuildTimeConfig.ColumnConfig;
import io.github.brunopacheco1.praecepta.quarkus4.deployment.PraeceptaBuildTimeConfig.TableConfig;
import io.github.brunopacheco1.praecepta.quarkus4.deployment.PraeceptaTablesBuildItem.Table;

/**
 * Compiles the tables declared under {@code quarkus.praecepta.tables} with {@code praecepta-compiler}, as the
 * Maven and Gradle plugins do, and keeps the DMN each one compiles to. No classes are generated: the
 * application gets the same map-based engines as for DMN files.
 */
final class DeclaredTables {

    /** The tool named in the compiler's output. */
    static final String GENERATOR = "praecepta-quarkus4";

    /** The configuration's spelling of the compiler's settings (the Maven plugin's names, in kebab-case). */
    private static final Map<String, String> SETTINGS = Map.of(
            "table", "table",
            "hitPolicy", "hit-policy",
            "allowedValues", "allowed-values",
            "fileHeader", "file-header",
            "externalFunctions", "external-functions");

    /** What the compiler reports of a Java function that is not listed. */
    private static final Set<Kind> UNLISTED = Set.of(Kind.EXTERNAL_FUNCTION, Kind.UNUSED_EXTERNAL_FUNCTION);

    private static final UnaryOperator<String> KEBAB_CASE = setting -> "'" + SETTINGS.getOrDefault(setting, setting) + "'";

    /**
     * A declared table, compiled.
     *
     * @param setting  the setting that declares it, as messages name it
     * @param table    its DMN
     * @param decisions the names of the decisions its DMN holds
     * @param unlisted the issues of the Java functions that its file defines and the application does not list, which the DMN
     *                 of a table, compiled alone or with its model, no longer has; none for a whole decision model, whose DMN has
     *                 them, and without a list
     */
    record Compiled(String setting, Table table, Set<String> decisions, List<Issue> unlisted) {
    }

    /**
     * Those to load: of the tables declared from one file, whose DMN each has the decision declared, or the file's whole model
     * where it needs that, each that has no decision that one before it has.
     */
    static List<Compiled> distinct(List<Compiled> tables) {
        var distinct = new ArrayList<Compiled>();
        for (var table : tables) {
            if (distinct.stream().noneMatch(other -> other.table().location().equals(table.table().location())
                    && !Collections.disjoint(other.decisions(), table.decisions()))) {
                distinct.add(table);
            }
        }
        return distinct;
    }

    /** What to log of a table some of whose decisions were not loaded, as another declared from the same file has the others. */
    static Optional<String> notLoaded(Compiled table, Set<String> loaded) {
        var missing = table.decisions().stream().filter(decision -> !loaded.contains(decision)).sorted().toList();
        return missing.isEmpty() ? Optional.empty() : Optional.of(("%s: not loaded, as another table declared from %s has one of its decisions: %s. "
                + "To load all the decisions of the file, name it in quarkus.praecepta.locations instead")
                        .formatted(table.setting(), table.table().location(), String.join(", ", missing)));
    }

    private DeclaredTables() {
    }

    /** Where a configured source is: absolute, or relative to the project's directory. */
    static Path resolve(String source, Path projectDirectory) {
        var path = Path.of(source);
        return path.isAbsolute() ? path : projectDirectory.resolve(path).normalize();
    }

    /**
     * Compiles one declared table. Validation issues never fail here: the build step judges them on the
     * engine the application gets, as for DMN files.
     *
     * @param key              the table's key under {@code quarkus.praecepta.tables}
     * @param projectDirectory what relative sources are resolved against
     * @param functions        the Java functions that models may call; null without a list
     * @param log              where the compiler's informational lines go ({@code CompilerOptions.log}): a DMN source
     *                         compiled as its decision table alone, as its model uses what Praecepta does not evaluate
     * @throws IllegalArgumentException naming the table's key, for any configuration or table mistake
     */
    static Compiled compile(String key, TableConfig config, Path projectDirectory, ExternalFunctionList functions,
            Consumer<String> log) {
        var source = config.source().map(path -> resolve(path, projectDirectory)).orElse(null);
        var definition = new TableDefinition(source, null, config.decision().orElse(null), config.hitPolicy().orElse(null),
                config.aggregation().orElse(null), columns(config.inputs().orElse(List.of())),
                columns(config.outputs().orElse(List.of())));
        var options = CompilerOptions.of("", GENERATOR).withFailOn(null).withSettingNames(KEBAB_CASE).withLog(log)
                .withLanguage(config.language()).withJava(config.java().nullMarked().map(JavaOptions::new).orElse(null))
                .withExternalFunctions(functions);
        try {
            var compiled = TableCompiler.compile(definition, options);
            var unlisted = unlisted(compiled.report());
            if (!unlisted.isEmpty() && compiled.model() != null && functions != null) {
                // a whole decision model's DMN has them; that of one table that needs its model has not
                unlisted.removeAll(unlisted(DecisionGraph.builder().model(compiled.model()).logValidationReport(false)
                        .externalFunctions(functions.uncalled()).build().validationReport()));
            }
            var model = compiled.model();
            var decisions = model == null ? Set.of(compiled.table().name())
                    : model.decisions().stream().map(DecisionModel.Decision::name).collect(Collectors.toUnmodifiableSet());
            return new Compiled(setting(key), new Table(source.toString(), compiled.dmn().getBytes(StandardCharsets.UTF_8)), decisions, unlisted);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(setting(key) + ": " + e.getMessage(), e);
        }
    }

    private static List<Issue> unlisted(ValidationReport report) {
        return new ArrayList<>(report.issues().stream().filter(issue -> UNLISTED.contains(issue.kind())).toList());
    }

    /** The setting of a declared table, as messages name it. */
    private static String setting(String key) {
        return "quarkus.praecepta.tables.\"%s\"".formatted(key);
    }

    private static List<ColumnDefinition> columns(List<ColumnConfig> columns) {
        return columns.stream()
                .map(column -> new ColumnDefinition(column.name(), column.type(), column.allowedValues().orElse(null),
                        column.priority().orElse(List.of()), column.list()))
                .toList();
    }
}
