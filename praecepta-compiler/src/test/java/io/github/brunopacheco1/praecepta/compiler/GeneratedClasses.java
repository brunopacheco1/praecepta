/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.tools.ToolProvider;

import org.assertj.core.api.Assertions;

import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;

/** Generated Java sources, compiled and loaded for a test, and evaluated through reflection. */
final class GeneratedClasses {

    private GeneratedClasses() {
    }

    /** A generated decision class's {@code evaluate}, called with its input record's components. */
    interface Evaluation {
        Object evaluate(Object... components) throws Exception;
    }

    static Evaluation decision(ClassLoader loader, String packageName, String className) throws ReflectiveOperationException {
        var input = loader.loadClass(packageName + "." + className + "Input");
        var evaluate = loader.loadClass(packageName + "." + className).getMethod("evaluate", input);
        Constructor<?> constructor = input.getDeclaredConstructors()[0];
        return components -> {
            try {
                return evaluate.invoke(null, constructor.newInstance(components));
            } catch (InvocationTargetException e) {
                throw e.getCause() instanceof Exception cause ? cause : e;
            }
        };
    }

    /** Writes the generated sources and DMN, compiles them against the engine jar only, and loads them. */
    static URLClassLoader compileAndLoad(CompiledTable result, Path out) throws Exception {
        var classes = out.resolve("classes-" + result.className());
        var files = new ArrayList<String>();
        for (var file : result.write(out.resolve("src-" + result.className()), classes)) {
            if (file.toString().endsWith(".java")) {
                files.add(file.toString());
            }
        }
        var engineJar = Path.of(PraeceptaEngine.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var arguments = new ArrayList<>(List.of("-classpath", engineJar.toString(), "-d", classes.toString(), "-Xlint:all", "-Werror"));
        arguments.addAll(files);
        var errors = new java.io.ByteArrayOutputStream();
        int status = ToolProvider.getSystemJavaCompiler().run(null, null, errors, arguments.toArray(String[]::new));
        Assertions.assertThat(status).as("javac:\n%s\n%s", errors, result.sources()).isZero();
        // the platform class loader as parent: only the JDK and the engine are visible
        return new URLClassLoader(new URL[] {classes.toUri().toURL(), engineJar.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }
}
