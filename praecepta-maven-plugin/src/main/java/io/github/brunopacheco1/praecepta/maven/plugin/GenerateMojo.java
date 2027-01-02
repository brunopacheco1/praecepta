/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.maven.plugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.maven.model.Resource;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;

import io.github.brunopacheco1.praecepta.compiler.CompiledTable;
import io.github.brunopacheco1.praecepta.compiler.CompilerOptions;
import io.github.brunopacheco1.praecepta.compiler.ExternalFunctionList;
import io.github.brunopacheco1.praecepta.compiler.Language;
import io.github.brunopacheco1.praecepta.compiler.TableCompiler;
import io.github.brunopacheco1.praecepta.compiler.TypedDecisionsServices;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;

/**
 * Compiles decision tables at build time. For each configured table it:
 * <ol>
 * <li>loads it from Excel, CSV or DMN;</li>
 * <li>validates it with the engine (overlaps, unreachable rules, gaps), failing the build at
 * {@code failOn} severity and logging the rest;</li>
 * <li>writes it as a DMN resource ({@code <package>/<Name>.dmn});</li>
 * <li>generates {@code <Name>Input} and {@code <Name>Output} records and a {@code <Name>} class that
 * evaluates the DMN resource, so applications need only {@code praecepta-engine} at runtime; with
 * {@code <language>KOTLIN</language>}, data classes and an object in Kotlin.</li>
 * </ol>
 *
 * <pre>{@code
 * <plugin>
 *   <groupId>io.github.brunopacheco1</groupId>
 *   <artifactId>praecepta-maven-plugin</artifactId>
 *   <executions><execution><goals><goal>generate</goal></goals></execution></executions>
 *   <configuration>
 *     <packageName>com.acme.pricing</packageName>
 *     <tables>
 *       <table>
 *         <source>src/main/rules/discount.xlsx</source>
 *         <hitPolicy>FIRST</hitPolicy>
 *         <inputs>
 *           <input><name>country</name><allowedValues>"PT","ES","FR"</allowedValues></input>
 *           <input><name>age</name><type>NUMBER</type></input>
 *         </inputs>
 *         <outputs>
 *           <output><name>discount</name><type>NUMBER</type></output>
 *         </outputs>
 *       </table>
 *       <table>
 *         <source>src/main/rules/shipping.dmn</source>
 *       </table>
 *     </tables>
 *   </configuration>
 * </plugin>
 * }</pre>
 *
 * <p>With {@code <externalFunctions>}, the Java functions that models may call, it also writes {@code PraeceptaFunctions}, a
 * class that calls each of them, which the goal {@code check-functions} checks once it is compiled. Then {@code <tables>} may
 * be absent, as in an application whose framework loads its models when it starts.
 */
@Mojo(name = "generate", defaultPhase = LifecyclePhase.GENERATE_SOURCES, threadSafe = true)
public class GenerateMojo extends AbstractMojo {

    /** The tool the generated sources name. */
    private static final String GENERATOR = "praecepta-maven-plugin";

    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    @Parameter(defaultValue = "${mojoExecution}", readonly = true, required = true)
    private MojoExecution execution;

    /** Package of the generated classes and DMN resources. */
    @Parameter(required = true)
    private String packageName;

    /** The tables to compile: at least one, unless {@code <externalFunctions>} is set. */
    @Parameter
    private List<TableConfig> tables = new ArrayList<>();

    /** Fail the build if validation finds issues at least this severe: ERROR (default), WARNING, or NONE. */
    @Parameter(defaultValue = "ERROR")
    private String failOn;

    @Parameter(defaultValue = "${project.build.directory}/generated-sources/praecepta")
    private File outputDirectory;

    @Parameter(defaultValue = "${project.build.directory}/generated-resources/praecepta")
    private File resourceDirectory;

    /**
     * Text put first in every generated source, as {@code //} comments: typically the project's own
     * SPDX licence header. Generated code belongs to the project using the plugin, so there is none by
     * default.
     */
    @Parameter
    private String fileHeader;

    /**
     * The language of the generated sources: {@code JAVA} (default) or {@code KOTLIN}. Kotlin sources ({@code .kt}) go to
     * the same directory, which the project's compile source roots list, where {@code kotlin-maven-plugin} compiles them.
     */
    @Parameter(defaultValue = "JAVA")
    private Language language = Language.JAVA;

    /** The options of Java sources ({@link JavaConfig}): only with {@code <language>JAVA</language>}. */
    @Parameter
    private JavaConfig java;

    /** The options of Kotlin sources ({@link KotlinConfig}): only with {@code <language>KOTLIN</language>}. */
    @Parameter
    private KotlinConfig kotlin;

    /**
     * The Java functions that models may call (DMN 1.5, 10.3.2.13.3). <b>Only the functions on this list can run, and an empty
     * list allows none.</b> There is no wildcard: each {@code <externalFunction>} names one public static method with its class and
     * the types of its parameters, a nested class after a {@code $}:
     *
     * <pre>{@code
     * <externalFunctions>
     *   <externalFunction>java.lang.Math.max(double,double)</externalFunction>
     *   <externalFunction>com.acme.Fraud$Rules.score(java.lang.String,java.util.List)</externalFunction>
     * </externalFunctions>
     * }</pre>
     *
     * <p>Without this setting, which is the default, no model calls a Java function: a DMN file that defines one has its decision
     * table compiled alone, or is rejected. With a list, even an empty one, such a file is compiled as any other. So it may become
     * a decision requirements graph, with other classes, and a decision that needs a function that is not on the list is an
     * {@code ERROR}, which fails the build unless {@code <failOn>} is {@code NONE}.
     *
     * <p>A list with functions needs the goal {@code check-functions} in the build. To replace the list of a parent pom by an empty
     * one, write {@code <externalFunctions combine.self="override"/>}, in the same {@code <execution>} where the parent's list is
     * in one, as Maven merges the two otherwise, or takes the parent's, which fails the build.
     */
    @Parameter
    private List<String> externalFunctions;

    @Parameter(property = "praecepta.skip", defaultValue = "false")
    private boolean skip;

    @Override
    public void execute() throws MojoFailureException {
        if (skip) {
            getLog().info("Skipping Praecepta table generation");
            return;
        }
        if (tables.isEmpty() && externalFunctions == null) {
            throw new MojoFailureException("Configure at least one <table>");
        }
        // a DMN file compiled as its decision table alone, as its model uses what Praecepta does not evaluate: once per file
        var logged = new HashSet<String>();
        var options = options()
                .withLanguage(language)
                .withJava(java == null ? null : java.options())
                .withKotlin(kotlin == null ? null : kotlin.options())
                .withExternalFunctions(functions())
                .withLog(line -> {
                    if (logged.add(line)) {
                        getLog().info(line);
                    }
                });
        var classNames = new HashSet<String>();
        var compiled = new ArrayList<CompiledTable>();
        try {
            writeFunctions(options);
            for (var table : tables) {
                resolveSource(table);
                var result = compile(table, options);
                addDistinct(result.classNames(), classNames);
                result.reports().forEach((className, report) -> report.issues().forEach(issue -> getLog().warn(className + ": " + issue)));
                result.write(outputDirectory.toPath(), resourceDirectory.toPath());
                compiled.add(result);
                getLog().info("Compiled %s %s (%s) into %s.%s".formatted(result.table() != null ? "table" : "decision model",
                        table.source.getName(), result.summary(), packageName, result.className()));
            }
            // the typed decisions, for the framework integrations (#191)
            if (!compiled.isEmpty()) {
                TypedDecisionsServices.write(resourceDirectory.toPath(), outputDirectory.toPath(), compiled);
            }
        } catch (IOException e) {
            throw new MojoFailureException("Cannot write generated files: " + e.getMessage(), e);
        }
        project.addCompileSourceRoot(outputDirectory.getPath());
        var resource = new Resource();
        resource.setDirectory(resourceDirectory.getPath());
        project.addResource(resource);
    }

    /** Adds a table's classes to those of the tables before it, none of which may have the same name. */
    private static void addDistinct(List<String> ofTable, Set<String> classNames) throws MojoFailureException {
        for (var className : ofTable) {
            if (!classNames.add(className)) {
                throw new MojoFailureException("Two tables generate the class " + className + "; set <name> on one");
            }
        }
    }

    /** The options without those of a language; a package name that is none fails the build as a wrong table does. */
    private CompilerOptions options() throws MojoFailureException {
        try {
            return new CompilerOptions(packageName, severity(failOn), fileHeader, GENERATOR, CompilerOptions.XML_ELEMENTS);
        } catch (IllegalArgumentException e) {
            throw new MojoFailureException(e.getMessage(), e);
        }
    }

    /** The list of {@code <externalFunctions>}; null without the setting. Every entry that names no function is reported. */
    private ExternalFunctionList functions() throws MojoFailureException {
        if (externalFunctions == null) {
            return null;
        }
        var merged = MergedList.problem(project, execution.getExecutionId(), externalFunctions);
        if (merged.isPresent()) {
            throw new MojoFailureException(merged.get());
        }
        try {
            return ExternalFunctionList.of(externalFunctions);
        } catch (IllegalArgumentException e) {
            // without the cause, as Maven would add its message, which says the same
            throw new MojoFailureException(e.getMessage().lines().map(line -> "<externalFunctions>: " + line).collect(Collectors.joining("\n")));
        }
    }

    /**
     * Writes the class that calls the listed functions, if there is a list, and deletes those that earlier builds left, with
     * or without one: Maven empties no directory, so a function taken off the list would stay callable.
     */
    private void writeFunctions(CompilerOptions options) throws IOException, MojoFailureException {
        var list = options.externalFunctions();
        if (list != null && !list.functions().isEmpty() && !CheckFunctionsMojo.isIn(project)) {
            throw new MojoFailureException("<externalFunctions> lists Java functions, and the build does not check that the compiled class calls "
                    + "them: add <execution><id>check-functions</id><goals><goal>check-functions</goal></goals></execution> to the <executions> of "
                    + "praecepta-maven-plugin, without another <phase> than process-classes, its default");
        }
        var classes = new FunctionsClasses(getPluginContext());
        var old = classes.deleteOld(outputDirectory.toPath(), project);
        var className = list == null ? null : classes.write(outputDirectory.toPath(), options, execution.getExecutionId());
        // the class of this build's list is deleted and written again in every build
        old.remove(className);
        for (var deleted : old) {
            getLog().info("Deleted %s, which an earlier build wrote from another <externalFunctions>. What that build generated to use it does not "
                    .formatted(deleted) + "compile any more: if the compiler reports it, run mvn clean");
        }
        if (list == null) {
            return;
        }
        getLog().info(list.functions().isEmpty() ? "Models may call no Java function: <externalFunctions> is empty"
                : "Models may call the Java functions of %s: %s".formatted(className,
                        list.functions().stream().map(Object::toString).collect(Collectors.joining(", "))));
    }

    /** Resolves a table's relative source against the project directory. */
    private void resolveSource(TableConfig table) {
        if (table.source != null && !table.source.isAbsolute()) {
            table.source = new File(project.getBasedir(), table.source.getPath());
        }
    }

    /** Compiles one table; a configuration or table mistake fails the build with its message. */
    private static CompiledTable compile(TableConfig table, CompilerOptions options) throws MojoFailureException {
        try {
            return TableCompiler.compile(table.definition(), options);
        } catch (IllegalArgumentException | InvalidDecisionTableException e) {
            throw new MojoFailureException(e.getMessage(), e);
        }
    }

    /** The severity {@code failOn} names, as every integration reads it ({@link Severity#failOn}); null for NONE. */
    private static Severity severity(String value) throws MojoFailureException {
        try {
            return Severity.failOn(value);
        } catch (IllegalArgumentException e) {
            throw new MojoFailureException("<failOn> " + e.getMessage(), e);
        }
    }
}
