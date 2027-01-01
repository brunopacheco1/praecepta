/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Tells the application's own configuration from that of its dependencies, by the name that Quarkus gives each source of
 * settings: a file's name holds its URL. Only what is known to be the application's is taken, so a source that is not known
 * counts as a dependency's.
 *
 * <p>The application's are the files in its own classes and resources (in a test, the test's too), {@code .env} and the
 * directory {@code config} where it is built, system properties, environment variables, and the properties of the build tool,
 * as of its {@code pom.xml}.
 */
final class OwnConfiguration {

    /** A source read from a file, such as {@code PropertiesConfigSource[source=file:/app/target/classes/application.properties]}. */
    private static final Pattern FILE = Pattern.compile("\\w+\\[source=((?:file|jar):.*)]");

    /** The sources that are not files, by what messages call them. */
    private static final Map<String, String> OTHERS = Map.of(
            "SysPropConfigSource", "the system properties",
            "EnvConfigSource", "the environment variables",
            "PropertiesConfigSource[source=Build system]", "the build tool's properties",
            // JBang's //Q:CONFIG lines
            "PropertiesConfigSource[source=Runtime Properties]", "the build tool's runtime properties");

    private static final String JAR = "jar:";

    private final List<Path> roots;
    private final List<Path> directories;

    /**
     * @param roots       where the application's own classes and resources are: directories, or its jar
     * @param directories where the application is built: the project's directory, and the working directory
     */
    OwnConfiguration(Collection<Path> roots, Collection<Path> directories) {
        this.roots = roots.stream().map(OwnConfiguration::real).toList();
        this.directories = directories.stream().map(OwnConfiguration::real).toList();
    }

    /** Whether the source of settings of this name is the application's own. */
    boolean has(String source) {
        return OTHERS.containsKey(source) || url(source).filter(url -> url.startsWith(JAR) ? isInOwnJar(url) : isOwnFile(url)).isPresent();
    }

    /** Whether a jar is the application itself: one that only is in a directory of the application, as a dependency may be, is not. */
    private boolean isInOwnJar(String url) {
        return path(url.substring(JAR.length(), Math.max(JAR.length(), url.lastIndexOf("!/")))).filter(roots::contains).isPresent();
    }

    private boolean isOwnFile(String url) {
        return path(url).filter(file -> roots.stream().anyMatch(file::startsWith) || directories.stream().anyMatch(in -> isBeside(file, in)))
                .isPresent();
    }

    /** What messages call a source: a file by its URL. */
    static String describe(String source) {
        return url(source).orElseGet(() -> OTHERS.getOrDefault(source, source));
    }

    /** Whether the file is one that Quarkus reads in the directory where it runs: {@code .env} or {@code .env-<profile>}, or in {@code config}. */
    private static boolean isBeside(Path file, Path directory) {
        var name = file.getFileName().toString();
        return directory.resolve("config").equals(file.getParent())
                || directory.equals(file.getParent()) && (name.equals(".env") || name.startsWith(".env-"));
    }

    private static Optional<String> url(String source) {
        var file = FILE.matcher(source);
        return file.matches() ? Optional.of(file.group(1)) : Optional.empty();
    }

    /** The path of a {@code file:} URL. */
    private static Optional<Path> path(String url) {
        try {
            return Optional.of(real(Path.of(URI.create(url))));
        } catch (IllegalArgumentException | FileSystemNotFoundException e) {
            return Optional.empty(); // no file that is known, so not the application's
        }
    }

    /** The path without links, as one of two that are compared may have them. */
    private static Path real(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException e) {
            return path.toAbsolutePath().normalize(); // there is none
        }
    }
}
