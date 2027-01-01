/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.maven.plugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.project.MavenProject;

import io.github.brunopacheco1.praecepta.compiler.CompilerOptions;
import io.github.brunopacheco1.praecepta.compiler.ExternalFunctionSources;

/**
 * The classes {@code PraeceptaFunctions} of a project, which call the Java functions that models may call. The executions of
 * one build each write one, or none, and know from Maven's plugin context which of them this build wrote: any other is of an
 * earlier build, whose list no longer holds.
 */
final class FunctionsClasses {

    private static final String FILE = ExternalFunctionSources.CLASS_NAME + ".java";

    /** The execution that wrote each file, by the file's path: types of the JDK, as the plugin's own may differ between its executions. */
    private final Map<String, String> written;

    /** @param context what the executions of the plugin share in a project's build; null outside a build */
    FunctionsClasses(Map<?, ?> context) {
        written = written(context);
    }

    @SuppressWarnings("unchecked") // Maven's map has no types, and only this method writes under this key
    private static Map<String, String> written(Map<?, ?> context) {
        return context == null ? new HashMap<>()
                : (Map<String, String>) ((Map<Object, Object>) context).computeIfAbsent(FunctionsClasses.class.getName(), key -> new HashMap<>());
    }

    /** The directory of a project's class files. */
    static Path compiled(MavenProject project) {
        return Path.of(project.getBuild().getOutputDirectory());
    }

    /** The class of a package, which is empty for the default one. */
    static String className(String packageName) {
        return (packageName.isEmpty() ? "" : packageName + ".") + ExternalFunctionSources.CLASS_NAME;
    }

    /** The files of that name under a source root, an application's own included; none if there is no such directory. */
    static List<Path> in(Path sourceRoot) throws IOException {
        if (!Files.isDirectory(sourceRoot)) {
            return List.of();
        }
        try (var files = Files.find(sourceRoot, Integer.MAX_VALUE, (file, attributes) -> attributes.isRegularFile() && file.endsWith(FILE))) {
            return files.map(file -> file.toAbsolutePath().normalize()).toList();
        }
    }

    /**
     * Deletes the sources that an earlier build generated under {@code sourceRoot}, with their class files, which the compiler
     * plugin leaves when it does not compile incrementally.
     *
     * @return the names of the classes deleted
     */
    List<String> deleteOld(Path sourceRoot, MavenProject project) throws IOException {
        var deleted = new ArrayList<String>();
        for (var file : in(sourceRoot)) {
            var source = written.containsKey(file.toString()) ? null : ExternalFunctionSources.read(file);
            if (source != null) {
                Files.delete(file);
                Files.deleteIfExists(source.classFile(compiled(project)));
                deleted.add(className(source.packageName()));
            }
        }
        return deleted;
    }

    /**
     * Writes the class.
     *
     * @return its name
     * @throws MojoFailureException if another execution of this build wrote it from a list with other functions
     */
    String write(Path sourceRoot, CompilerOptions options, String execution) throws IOException, MojoFailureException {
        var className = className(options.packageName());
        for (var file : in(sourceRoot)) {
            var other = written.get(file.toString());
            var source = other == null || other.equals(execution) ? null : ExternalFunctionSources.read(file);
            if (source != null && source.packageName().equals(options.packageName())
                    && !new HashSet<>(source.functions().functions()).equals(new HashSet<>(options.externalFunctions().functions()))) {
                throw new MojoFailureException(("The executions '%s' and '%s' of praecepta-maven-plugin both write %s, and their "
                        + "<externalFunctions> are not the same: give both the same list, or one of them another <packageName>")
                        .formatted(other, execution, className));
            }
        }
        written.put(ExternalFunctionSources.write(sourceRoot, options).toAbsolutePath().normalize().toString(), execution);
        return className;
    }
}
