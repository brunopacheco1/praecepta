/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.tools.ToolProvider;

import org.assertj.core.api.Assertions;
import org.jspecify.annotations.NullMarked;

import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy;

/**
 * What the tests of the nullness annotations (#104) compile against: the engine's classes, the JSpecify jar, and the
 * classes generated with {@link JavaOptions#nullMarked()} from a decision table ({@code Discount}, with an enum,
 * a number and a date input) and a decision model ({@code PricingModel}, whose {@code Pricing} decision gives a
 * context), in the package {@link #PACKAGE}, compiled with javac against the engine and JSpecify.
 */
final class NullMarkedClasses {

    static final String PACKAGE = "com.acme.typed";

    private NullMarkedClasses() {
    }

    /** The engine's classes, as the reactor built them. */
    static Path engine() {
        return codeSource(PraeceptaEngine.class);
    }

    /** The JSpecify jar, on this module's class path as the optional dependency it is. */
    static Path jspecify() {
        return codeSource(NullMarked.class);
    }

    /** Generates the classes with nullness annotations, compiles them into {@code classes}, and gives that directory. */
    static Path compile(Path sources, Path classes) throws IOException {
        var discount = new TableDefinition(table("discount.csv"), "Discount", null, HitPolicy.FIRST, null,
                List.of(new ColumnDefinition("country", ColumnType.STRING, "\"PT\",\"ES\",\"FR\"", List.of()),
                        new ColumnDefinition("age", ColumnType.NUMBER, "[0..120]", List.of()),
                        new ColumnDefinition("since", ColumnType.DATE, null, List.of())),
                List.of(new ColumnDefinition("discount", ColumnType.NUMBER, null, List.of()),
                        new ColumnDefinition("tier", ColumnType.STRING, null, List.of())));
        var pricing = TableDefinition.dmn(table("graph/multi-output.dmn"));
        var options = CompilerOptions.of(PACKAGE, "praecepta-maven-plugin").withJava(new JavaOptions(true));
        var files = new ArrayList<String>();
        for (var definition : List.of(discount, pricing)) {
            for (var file : TableCompiler.compile(definition, options).write(sources, classes)) {
                if (file.toString().endsWith(".java")) {
                    files.add(file.toString());
                }
            }
        }
        javac(List.of(engine(), jspecify()), classes, files);
        return classes;
    }

    /** Compiles Java sources with every lint warning an error, as the build does; fails with javac's messages. */
    static void javac(List<Path> classPath, Path classes, List<String> files) {
        var arguments = new ArrayList<>(List.of("-classpath", join(classPath), "-d", classes.toString(), "-Xlint:all", "-Werror"));
        arguments.addAll(files);
        var messages = new ByteArrayOutputStream();
        int status = ToolProvider.getSystemJavaCompiler().run(null, messages, messages, arguments.toArray(String[]::new));
        Assertions.assertThat(messages.toString()).as("javac's messages").isEmpty();
        Assertions.assertThat(status).as("javac's exit status").isZero();
    }

    static String join(List<Path> paths) {
        return String.join(java.io.File.pathSeparator, paths.stream().map(Path::toString).toList());
    }

    private static Path codeSource(Class<?> type) {
        try {
            return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Path table(String name) {
        try {
            return Path.of(NullMarkedClasses.class.getResource("/tables/" + name).toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }
}
