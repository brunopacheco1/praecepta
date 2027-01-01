/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.gradle;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import javax.inject.Inject;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileSystemOperations;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.TaskAction;

import io.github.brunopacheco1.praecepta.compiler.ColumnDefinition;
import io.github.brunopacheco1.praecepta.compiler.CompiledTable;
import io.github.brunopacheco1.praecepta.compiler.CompilerOptions;
import io.github.brunopacheco1.praecepta.compiler.ExternalFunctionList;
import io.github.brunopacheco1.praecepta.compiler.ExternalFunctionSources;
import io.github.brunopacheco1.praecepta.compiler.Language;
import io.github.brunopacheco1.praecepta.compiler.TableCompiler;
import io.github.brunopacheco1.praecepta.compiler.TypedDecisionsServices;
import io.github.brunopacheco1.praecepta.compiler.TableDefinition;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.beans.AggregationOperator;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;

/**
 * Compiles decision tables, as the Maven plugin's {@code generate} goal does. For each table it:
 * <ol>
 * <li>loads it from Excel, CSV or DMN;</li>
 * <li>validates it with the engine (overlaps, unreachable rules, gaps), failing the build at {@code failOn}
 * severity and logging the rest as warnings;</li>
 * <li>writes it as a DMN resource ({@code <package>/<Name>.dmn}) under {@link #getResourceDirectory()};</li>
 * <li>generates {@code <Name>Input} and {@code <Name>Output} records and a {@code <Name>} class that evaluates the
 * DMN resource under {@link #getSourceDirectory()}, so applications need only {@code praecepta-engine} at
 * runtime; with {@code language = "KOTLIN"}, data classes and an object in Kotlin.</li>
 * </ol>
 * With {@code externalFunctions}, the Java functions that models may call, it also writes {@code PraeceptaFunctions}, a class that
 * calls each of them.
 *
 * <p>The task is cacheable: its inputs are the table files (by name and content) and the settings, so moving the
 * project does not invalidate it. Each run first empties both output directories, so a table that was removed
 * leaves no class behind.
 */
@CacheableTask
public abstract class GeneratePraecepta extends DefaultTask {

    /** The tool the generated sources name. */
    static final String GENERATOR = "praecepta-gradle-plugin";

    private static final String TABLE = "table";

    static final String EXTERNAL_FUNCTIONS = "externalFunctions";

    /**
     * How messages name the settings: quoted, with the Maven plugin's {@code <name>} as {@code 'className'}, since
     * {@code name} is the table's name in its container.
     */
    static final UnaryOperator<String> SETTING_NAMES = setting -> switch (setting) {
        case "name" -> "'className'";
        case TABLE -> TABLE;
        default -> "'" + setting + "'";
    };

    /** Creates the task; Gradle does when the plugin registers it. */
    // Gradle creates its managed types through public constructors only, and implements the property, which needs nothing of this class
    @SuppressWarnings({"java:S5993", "java:S1699", "this-escape"})
    public GeneratePraecepta() {
        // for a task registered by hand too: a list property is empty by default, and an empty list allows no function
        getExternalFunctions().convention((Iterable<String>) null);
    }

    /**
     * Package of the generated classes and DMN resources; empty for the default package.
     *
     * @return the package name
     */
    @Input
    public abstract Property<String> getPackageName();

    /**
     * The validation severity that fails the build: {@code ERROR}, {@code WARNING} or {@code NONE}, in any case.
     *
     * @return the severity
     */
    @Input
    public abstract Property<String> getFailOn();

    /**
     * Text put first in every generated source, as {@code //} comments; none when absent.
     *
     * @return the header
     */
    @Input
    @Optional
    public abstract Property<String> getFileHeader();

    /**
     * The language of the generated sources: {@code JAVA} or {@code KOTLIN}, in any case.
     *
     * @return the language
     */
    @Input
    public abstract Property<String> getLanguage();

    /**
     * The options of Java sources.
     *
     * @return the options
     */
    @Nested
    public abstract JavaSpec getJava();

    /**
     * The options of Kotlin sources.
     *
     * @return the options
     */
    @Nested
    public abstract KotlinSpec getKotlin();

    /**
     * Whether the project applies the Kotlin JVM plugin ({@value PraeceptaPlugin#KOTLIN_PLUGIN_ID}), which compiles Kotlin
     * sources; the plugin sets it. When it is false, {@code language = "KOTLIN"} fails the task, as nothing would compile
     * the sources; when it is unset, as for a task registered by hand, the task does not check.
     *
     * @return whether the Kotlin JVM plugin is applied
     */
    @Input
    @Optional
    public abstract Property<Boolean> getKotlinPluginApplied();

    /**
     * The Java functions that models may call, as {@link PraeceptaExtension#getExternalFunctions()} has them: an empty list allows
     * none, and there is no list when it is absent, also for a task registered by hand. With a list, the task writes
     * {@code PraeceptaFunctions}, which the plugin checks at the end of the Java compilation that compiles it.
     *
     * @return the functions
     */
    @Input
    @Optional
    public abstract ListProperty<String> getExternalFunctions();

    /**
     * Whether to write nothing.
     *
     * @return whether to skip
     */
    @Input
    public abstract Property<Boolean> getSkip();

    /**
     * The tables to compile: at least one, unless {@link #getExternalFunctions() externalFunctions} is set.
     *
     * @return the tables
     */
    @Nested
    public abstract ListProperty<TableSpec> getTables();

    /**
     * Where the sources go: {@code build/generated/sources/praecepta/java/main} by default, or
     * {@code build/generated/sources/praecepta/kotlin/main} for Kotlin.
     *
     * @return the directory
     */
    @OutputDirectory
    public abstract DirectoryProperty getSourceDirectory();

    /**
     * Where the DMN resources go; {@code build/generated/resources/praecepta/main} by default.
     *
     * @return the directory
     */
    @OutputDirectory
    public abstract DirectoryProperty getResourceDirectory();

    /**
     * Empties the output directories.
     *
     * @return Gradle's file operations
     */
    @Inject
    protected abstract FileSystemOperations getFileSystemOperations();

    /** Compiles every table and writes the results; a table that cannot be compiled fails the build. */
    @TaskAction
    public void generate() {
        var sourceRoot = getSourceDirectory().get().getAsFile().toPath();
        var resourceRoot = getResourceDirectory().get().getAsFile().toPath();
        getFileSystemOperations().delete(spec -> spec.delete(sourceRoot.toFile(), resourceRoot.toFile()));
        if (getSkip().get().booleanValue()) {
            getLogger().lifecycle("Skipping Praecepta table generation");
            return;
        }
        var tables = getTables().get();
        if (tables.isEmpty() && !getExternalFunctions().isPresent()) {
            throw new GradleException("Register at least one table: praecepta { tables { register(\"discount\") { ... } } }");
        }
        var packageName = getPackageName().get();
        var language = parse(Language.class, getLanguage().get(), "Praecepta", "language");
        if (language == Language.KOTLIN && !getKotlinPluginApplied().getOrElse(true).booleanValue()) {
            throw new GradleException("language = \"KOTLIN\" generates Kotlin sources, but the project does not apply the Kotlin JVM "
                    + "plugin (" + PraeceptaPlugin.KOTLIN_PLUGIN_ID + "), so nothing would compile them: apply it, or set language = \"JAVA\"");
        }
        // a DMN file compiled as its decision table alone, as its model uses what Praecepta does not evaluate: once per file
        var logged = new HashSet<String>();
        var options = CompilerOptions.of(packageName, GENERATOR)
                .withFailOn(severity(getFailOn().get()))
                .withFileHeader(getFileHeader().getOrNull())
                .withLanguage(language)
                .withJava(getJava().options())
                .withKotlin(getKotlin().options())
                .withExternalFunctions(functions())
                .withSettingNames(SETTING_NAMES)
                .withLog(line -> {
                    if (logged.add(line)) {
                        getLogger().lifecycle(line);
                    }
                });
        writeFunctions(options, sourceRoot);
        var classNames = new HashSet<String>();
        var all = new ArrayList<CompiledTable>();
        for (var table : tables) {
            var compiled = compile(table, options);
            all.add(compiled);
            for (var className : compiled.classNames()) {
                if (!classNames.add(className)) {
                    throw new GradleException("Two tables generate the class %s; set %s on one".formatted(className, SETTING_NAMES.apply("name")));
                }
            }
            compiled.reports().forEach((className, report) -> report.issues().forEach(issue -> getLogger().warn(className + ": " + issue)));
            write(compiled, sourceRoot, resourceRoot);
            logCompiled(compiled, table, packageName);
        }
        if (all.isEmpty()) {
            return;
        }
        // the typed decisions, for the framework integrations (#191)
        try {
            TypedDecisionsServices.write(resourceRoot, sourceRoot, all);
        } catch (IOException e) {
            throw new GradleException("Cannot write generated files: " + e.getMessage(), e);
        }
    }

    /** The list of {@code externalFunctions}; null without the setting. Every entry that names no function is reported. */
    private ExternalFunctionList functions() {
        if (!getExternalFunctions().isPresent()) {
            return null;
        }
        try {
            return ExternalFunctionList.of(getExternalFunctions().get());
        } catch (IllegalArgumentException e) {
            throw new GradleException(e.getMessage().lines().map(line -> SETTING_NAMES.apply(EXTERNAL_FUNCTIONS) + ": " + line)
                    .collect(Collectors.joining("\n")), e);
        }
    }

    /** Writes the class that calls the listed functions, if there is a list, and logs, at info, what models may call. */
    private void writeFunctions(CompilerOptions options, Path sourceRoot) {
        var list = options.externalFunctions();
        if (list == null) {
            return;
        }
        try {
            ExternalFunctionSources.write(sourceRoot, options);
        } catch (IOException e) {
            throw new GradleException("Cannot write generated files: " + e.getMessage(), e);
        }
        getLogger().info("Models may call these Java functions: {}", list.functions());
    }

    /** Logs, at info, what a table or a decision model was compiled into. */
    private void logCompiled(CompiledTable compiled, TableSpec table, String packageName) {
        if (getLogger().isInfoEnabled()) {
            getLogger().info("Compiled {} {} ({}) into {}", compiled.table() != null ? TABLE : "decision model", table.getName(),
                    compiled.summary(), packageName.isEmpty() ? compiled.className() : packageName + "." + compiled.className());
        }
    }

    /** Compiles one table; a configuration or table mistake fails the build with the compiler's message. */
    private static CompiledTable compile(TableSpec table, CompilerOptions options) {
        try {
            return TableCompiler.compile(definition(table), options);
        } catch (IllegalArgumentException | InvalidDecisionTableException e) {
            throw new GradleException(e.getMessage(), e);
        }
    }

    private static void write(CompiledTable compiled, Path sourceRoot, Path resourceRoot) {
        try {
            compiled.write(sourceRoot, resourceRoot);
        } catch (IOException e) {
            throw new GradleException("Cannot write generated files: " + e.getMessage(), e);
        }
    }

    /** The table as praecepta-compiler takes it. */
    static TableDefinition definition(TableSpec table) {
        var where = "Table '" + table.getName() + "'";
        var source = table.getSource().isPresent() ? table.getSource().get().getAsFile().toPath() : null;
        return new TableDefinition(source, table.getClassName().getOrNull(), table.getDecision().getOrNull(),
                parse(HitPolicy.class, table.getHitPolicy().getOrNull(), where, "hitPolicy"),
                parse(AggregationOperator.class, table.getAggregation().getOrNull(), where, "aggregation"),
                columns(table.getInputs(), where), columns(table.getOutputs(), where));
    }

    private static List<ColumnDefinition> columns(Columns columns, String where) {
        return columns.getColumns().stream()
                .map(column -> new ColumnDefinition(column.getName(),
                        parse(ColumnType.class, column.getType().get(), where + ", column '" + column.getName() + "'", "type"),
                        column.getAllowedValues().getOrNull(), column.getPriority().get(), column.getList().get()))
                .toList();
    }

    /** A setting's value as one of the engine's constants, in any case; null when it is not set. */
    static <E extends Enum<E>> E parse(Class<E> type, String value, String where, String setting) {
        if (value == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            var names = Arrays.stream(type.getEnumConstants()).map(Enum::name).collect(Collectors.joining(", "));
            throw new GradleException("%s: %s must be one of %s, not %s".formatted(where, SETTING_NAMES.apply(setting), names, value), e);
        }
    }

    /** The severity {@code failOn} names, as every integration reads it ({@link Severity#failOn}); null for NONE. */
    static Severity severity(String value) {
        try {
            return Severity.failOn(value);
        } catch (IllegalArgumentException e) {
            throw new GradleException(SETTING_NAMES.apply("failOn") + " " + e.getMessage(), e);
        }
    }
}
