/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.gradle;

import java.util.List;
import java.util.Locale;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.file.SourceDirectorySet;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.compile.JavaCompile;

import io.github.brunopacheco1.praecepta.compiler.Language;

/**
 * The Gradle plugin {@value #ID}: compiles decision tables at build time, as {@code praecepta-maven-plugin} does.
 * It adds the {@value #EXTENSION_NAME} extension ({@link PraeceptaExtension}) and the {@value #TASK_NAME} task
 * ({@link GeneratePraecepta}). With the {@code java} plugin, the task's generated sources and DMN resources join
 * the {@code main} source set, so {@code compileJava} and {@code processResources} run it first; with the Kotlin plugin
 * ({@value #KOTLIN_PLUGIN_ID}), the sources join the {@code main} source set's {@code kotlin} sources too, so
 * {@code compileKotlin} runs it first, and {@code language = "KOTLIN"} generates Kotlin. At its end, a Java compilation checks
 * that the Java functions that models may call exist as {@link PraeceptaExtension#getExternalFunctions() externalFunctions}
 * lists them.
 *
 * <pre>{@code
 * plugins {
 *     java
 *     id("io.github.brunopacheco1.praecepta") version "0.7.0"
 * }
 *
 * praecepta {
 *     packageName = "com.acme.pricing"
 *     tables {
 *         register("discount") {
 *             source = file("src/main/rules/discount.csv")
 *             hitPolicy = "FIRST"
 *             inputs {
 *                 column("country") { allowedValues = "\"PT\",\"ES\",\"FR\"" }
 *                 column("age") { type = "NUMBER" }
 *             }
 *             outputs {
 *                 column("discount") { type = "NUMBER" }
 *             }
 *         }
 *         register("shipping") { source = file("src/main/rules/shipping.dmn") }
 *     }
 * }
 * }</pre>
 */
public class PraeceptaPlugin implements Plugin<Project> {

    /** The plugin's id. */
    public static final String ID = "io.github.brunopacheco1.praecepta";

    /** The extension's name in build scripts. */
    public static final String EXTENSION_NAME = "praecepta";

    /** The name of the task that compiles the tables. */
    public static final String TASK_NAME = "generatePraecepta";

    /** The Kotlin JVM plugin's id, with which the generated sources join the {@code kotlin} sources too. */
    public static final String KOTLIN_PLUGIN_ID = "org.jetbrains.kotlin.jvm";

    /** The Gradle property that skips generation, as {@code -Dpraecepta.skip} does in Maven. */
    public static final String SKIP_PROPERTY = "praecepta.skip";

    /** Creates the plugin; Gradle does when the plugin is applied. */
    public PraeceptaPlugin() {
        // nothing to set up before apply
    }

    @Override
    public void apply(Project project) {
        var extension = project.getExtensions().create(EXTENSION_NAME, PraeceptaExtension.class);
        var providers = project.getProviders();
        extension.getFailOn().convention("ERROR");
        extension.getLanguage().convention(Language.JAVA.name());
        // a list property is empty by default, and an empty list allows no function: absent, there is no list
        extension.getExternalFunctions().convention((Iterable<String>) null);
        extension.getSkip().convention(providers.gradleProperty(SKIP_PROPERTY).map(Boolean::parseBoolean).orElse(false));

        var buildDirectory = project.getLayout().getBuildDirectory();
        var task = project.getTasks().register(TASK_NAME, GeneratePraecepta.class, generate -> {
            generate.setGroup("build");
            generate.setDescription("Validates the Praecepta decision tables and generates their DMN resources and Java classes.");
            generate.getPackageName().set(extension.getPackageName());
            generate.getFailOn().set(extension.getFailOn());
            generate.getFileHeader().set(extension.getFileHeader());
            generate.getLanguage().set(extension.getLanguage());
            generate.getJava().getNullMarked().set(extension.getJava().getNullMarked());
            generate.getJava().getConfigured().set(extension.getJava().getConfigured());
            generate.getKotlin().getConfigured().set(extension.getKotlin().getConfigured());
            generate.getKotlinPluginApplied().convention(false);
            generate.getExternalFunctions().set(extension.getExternalFunctions());
            generate.getSkip().set(extension.getSkip());
            // in the order of their names (as a NamedDomainObjectContainer iterates), read when the task runs, so
            // tables registered after this are included
            generate.getTables().set(providers.provider(() -> List.copyOf(extension.getTables())));
            // build/generated/sources/praecepta/java/main, or .../kotlin/main
            generate.getSourceDirectory().convention(buildDirectory.dir(extension.getLanguage()
                    .map(language -> "generated/sources/praecepta/" + language.strip().toLowerCase(Locale.ROOT) + "/main")));
            generate.getResourceDirectory().convention(buildDirectory.dir("generated/resources/praecepta/main"));
        });

        // each Java compilation, as a task registered by hand may write into any source set
        project.getTasks().withType(JavaCompile.class).configureEach(compile -> compile.doLast(CheckFunctions.NAME, new CheckFunctions()));

        project.getPluginManager().withPlugin("java", java -> {
            var main = project.getExtensions().getByType(SourceSetContainer.class).getByName(SourceSet.MAIN_SOURCE_SET_NAME);
            // directories given as the task's outputs carry the dependency on it
            main.getJava().srcDir(task.flatMap(GeneratePraecepta::getSourceDirectory));
            main.getResources().srcDir(task.flatMap(GeneratePraecepta::getResourceDirectory));
        });
        // Kotlin sources join the main source set's Kotlin sources, which the Kotlin plugin adds to every source set as
        // an extension named kotlin: no compile dependency on the Kotlin Gradle plugin
        project.getPluginManager().withPlugin(KOTLIN_PLUGIN_ID, kotlin -> {
            var main = project.getExtensions().getByType(SourceSetContainer.class).getByName(SourceSet.MAIN_SOURCE_SET_NAME);
            ((SourceDirectorySet) main.getExtensions().getByName("kotlin")).srcDir(task.flatMap(GeneratePraecepta::getSourceDirectory));
            task.configure(generate -> generate.getKotlinPluginApplied().set(true));
        });
    }
}
