/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.assertj.core.api.Assertions;
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Kotlin sees the engine's API and the generated classes with their nullness (#104): a type JSpecify marks
 * {@code @Nullable} is nullable ({@code String?}), and every other type of a {@code @NullMarked} package or class is
 * not ({@code String}), rather than a platform type ({@code String!}) that Kotlin checks neither way. The Kotlin compiler
 * compiles the Kotlin files of {@code src/test/resources/kotlin} against them, and each line marked {@code // ERROR} or
 * {@code // WARNING} must get that diagnostic, and no other line any: an annotation lost makes a marked line pass
 * unnoticed, and a wrong one flags a line that is not marked.
 *
 * <p>JSpecify is optional in the engine, so an application may have the engine without the JSpecify jar: Kotlin reads
 * the annotations from the class files by name, and gives the same diagnostics either way.
 */
class KotlinNullnessTest {

    /** A diagnostic of the Kotlin compiler: {@code Errors.kt:12:5: error: ...}. */
    private static final Pattern DIAGNOSTIC = Pattern.compile("(\\w+\\.kt):(\\d+):\\d+: (error|warning): ");

    @TempDir
    static Path directory;

    private static Path generated;

    @BeforeAll
    static void compile_the_generated_classes() throws IOException {
        generated = NullMarkedClasses.compile(directory.resolve("generated-sources"), directory.resolve("generated-classes"));
    }

    /**
     * {@code Errors.kt} holds the lines Kotlin must reject, and {@code Warnings.kt} the others, compiled on their own as
     * the Kotlin compiler does not report every warning of a file with errors.
     */
    @ParameterizedTest(name = "{0}, with the JSpecify jar: {1}")
    @CsvSource({"Errors.kt, true", "Errors.kt, false", "Warnings.kt, true", "Warnings.kt, false"})
    void kotlin_sees_what_may_be_null_and_what_may_not(String file, boolean withJSpecify) throws IOException, URISyntaxException {
        var source = Path.of(KotlinNullnessTest.class.getResource("/kotlin/" + file).toURI());
        // the engine, the generated classes and Kotlin's standard library
        var classPath = new ArrayList<>(List.of(NullMarkedClasses.engine(), generated, codeSource(kotlin.Unit.class)));
        if (withJSpecify) {
            classPath.add(NullMarkedClasses.jspecify());
        }
        var output = new ByteArrayOutputStream();
        try (var messages = new PrintStream(output, true, StandardCharsets.UTF_8)) {
            new K2JVMCompiler().exec(messages, "-no-stdlib", "-no-reflect", "-jvm-target", "21",
                    "-classpath", NullMarkedClasses.join(classPath),
                    "-d", directory.resolve("kotlin-classes-" + file + "-" + withJSpecify).toString(),
                    source.toString());
        }
        var log = output.toString(StandardCharsets.UTF_8);

        Assertions.assertThat(diagnostics(log, file)).as("the Kotlin compiler's diagnostics:\n%s", log).isEqualTo(expected(source));
    }

    /** The diagnostic each line gets, error or warning, by line number (as text: it is only compared). */
    private static Map<String, String> diagnostics(String log, String file) {
        var found = new TreeMap<String, String>();
        log.lines().map(DIAGNOSTIC::matcher).filter(diagnostic -> diagnostic.find() && diagnostic.group(1).equals(file))
                .forEach(diagnostic -> found.merge(diagnostic.group(2), diagnostic.group(3).toUpperCase(Locale.ROOT),
                        (first, second) -> first + "," + second));
        return found;
    }

    /** The diagnostic each line is marked with, by line number. */
    private static Map<String, String> expected(Path source) throws IOException {
        var expected = new TreeMap<String, String>();
        var lines = Files.readAllLines(source);
        for (int i = 0; i < lines.size(); i++) {
            var line = lines.get(i);
            if (line.endsWith("// ERROR") || line.endsWith("// WARNING")) {
                expected.put(String.valueOf(i + 1), line.substring(line.lastIndexOf("// ") + 3));
            }
        }
        return expected;
    }

    private static Path codeSource(Class<?> type) throws URISyntaxException {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
    }
}
