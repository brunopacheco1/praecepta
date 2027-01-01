/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.gradle;

import org.gradle.api.Action;
import org.gradle.api.NamedDomainObjectContainer;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Nested;

/**
 * The {@code praecepta} extension: the settings of {@code praecepta-maven-plugin}, with the same names and values.
 *
 * <pre>{@code
 * praecepta {
 *     packageName = "com.acme.pricing"
 *     failOn = "WARNING"
 *     fileHeader = "SPDX-FileCopyrightText: Acme"
 *     language = "JAVA"
 *     java { nullMarked = true }
 *     tables {
 *         register("shipping") { source = file("src/main/rules/shipping.dmn") }
 *     }
 * }
 * }</pre>
 */
public abstract class PraeceptaExtension {

    /** Creates the extension; Gradle does when the plugin is applied. */
    @SuppressWarnings("java:S5993") // Gradle creates its managed types through public constructors only
    public PraeceptaExtension() {
        // Gradle implements the properties
    }

    /**
     * Package of the generated classes and DMN resources (required); empty for the default package.
     *
     * @return the package name
     */
    public abstract Property<String> getPackageName();

    /**
     * Fail the build if validation finds issues at least this severe: {@code ERROR} (default), {@code WARNING} or
     * {@code NONE}, in any case. Unreadable or invalid tables fail whatever this says.
     *
     * @return the severity
     */
    public abstract Property<String> getFailOn();

    /**
     * Text put first in every generated source, as {@code //} comments: typically the project's own SPDX licence
     * header. Generated code belongs to the project, so there is none by default.
     *
     * @return the header
     */
    public abstract Property<String> getFileHeader();

    /**
     * The language of the generated sources: {@code JAVA} (default) or {@code KOTLIN}, in any case. With the Kotlin
     * plugin ({@code org.jetbrains.kotlin.jvm}), Kotlin sources join the {@code main} source set's {@code kotlin}
     * sources.
     *
     * @return the language
     */
    public abstract Property<String> getLanguage();

    /**
     * The Java functions that models may call (DMN 1.5, 10.3.2.13.3). <b>Only the functions on this list can run, and an empty
     * list allows none.</b> There is no wildcard: each entry names one public static method with its class and the types of its
     * parameters. A nested class follows a {@code $}, which is written {@code \$} between double quotes, in Kotlin and in Groovy:
     *
     * <pre>{@code
     * externalFunctions = listOf("java.lang.Math.max(double,double)", "com.acme.Fraud\$Rules.score(java.lang.String,java.util.List)")
     * }</pre>
     *
     * <p>Without this setting, which is the default, no model calls a Java function: a DMN file that defines one has its decision
     * table compiled alone, or is rejected. With a list, even an empty one, such a file is compiled as any other. So it may become
     * a decision requirements graph, with other classes, and a decision that needs a function that is not on the list is an
     * {@code ERROR}, which fails the build unless {@link #getFailOn() failOn} is {@code NONE}.
     *
     * <p>With a list, the generated class {@code PraeceptaFunctions}, always in Java, calls each function. The Java compilation
     * then fails for a function that does not exist as listed, where Java would call another overload without a word.
     * {@link #getTables() tables} may be empty, as in an application whose framework loads its models when it starts.
     *
     * @return the functions; absent for no list
     */
    public abstract ListProperty<String> getExternalFunctions();

    /**
     * The options of Java sources, only with {@code language = "JAVA"}.
     *
     * @return the options
     */
    @Nested
    public abstract JavaSpec getJava();

    /**
     * Configures the options of Java sources: {@code java { nullMarked = true }}.
     *
     * @param action the configuration
     */
    public void java(Action<? super JavaSpec> action) {
        getJava().getConfigured().set(true);
        action.execute(getJava());
    }

    /**
     * The options of Kotlin sources, only with {@code language = "KOTLIN"}; there are none yet.
     *
     * @return the options
     */
    @Nested
    public abstract KotlinSpec getKotlin();

    /**
     * Configures the options of Kotlin sources: {@code kotlin { }}.
     *
     * @param action the configuration
     */
    public void kotlin(Action<? super KotlinSpec> action) {
        getKotlin().getConfigured().set(true);
        action.execute(getKotlin());
    }

    /**
     * Whether to skip generation: the task then writes nothing. Defaults to the Gradle property
     * {@code praecepta.skip} ({@code -Ppraecepta.skip=true}), or false.
     *
     * @return whether to skip
     */
    public abstract Property<Boolean> getSkip();

    /**
     * The tables to compile, each registered under a name of its own, used in Gradle's messages. The name of the
     * generated class is {@link TableSpec#getClassName() className}, by default the DMN decision's name or the
     * file name.
     *
     * @return the tables
     */
    public abstract NamedDomainObjectContainer<TableSpec> getTables();

    /**
     * Configures the tables: {@code tables { register("discount") { ... } }}.
     *
     * @param action what to do with them
     */
    public void tables(Action<? super NamedDomainObjectContainer<TableSpec>> action) {
        action.execute(getTables());
    }
}
