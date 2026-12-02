/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.io.ByteArrayOutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.tools.ToolProvider;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.brunopacheco1.praecepta.engine.TypedDecision;

/**
 * The class path resources a native image keeps for the generated classes: every DMN file in the package of the class
 * that declares each typed decision (#219, #191). A plain unit test of {@link TypedBeans#resourceGlobs}, which is
 * package-private, with no application to boot.
 */
class ResourceGlobsTest {

    /** A typed decision as a build plugin generates it for a table in no package: a class in the default package. */
    private static final String UNPACKAGED = """
            import java.lang.reflect.Type;
            import io.github.brunopacheco1.praecepta.engine.TypedDecision;
            import io.github.brunopacheco1.praecepta.engine.ValidationReport;

            public final class Unpackaged extends TypedDecision<String, String> {
                public Unpackaged() {
                    super("Unpackaged", String.class);
                }

                @Override
                public Type outputType() {
                    return String.class;
                }

                @Override
                public String evaluate(String input) {
                    return input;
                }

                @Override
                public ValidationReport validationReport() {
                    return new ValidationReport(java.util.List.of());
                }
            }
            """;

    @TempDir
    Path temp;

    /**
     * A decision declared in a package gives that package's DMN files, once for all the decisions of one declaring
     * class, as anonymous classes are read by the class that encloses them (#219, #191).
     */
    @Test
    void a_decision_in_a_package_gives_the_dmn_files_of_its_declaring_class_package() {
        List<TypedDecision<?, ?>> typed = List.of(ZoneDecisions.ZONE, ZoneDecisions.DISCOUNT, ZoneDecisions.LIMIT);

        Assertions.assertThat(TypedBeans.resourceGlobs(typed)).containsExactly("io/github/brunopacheco1/praecepta/quarkus4/deployment/*.dmn");
    }

    /**
     * A decision declared in the default package gives the DMN files at the root of the class path, sorted before those
     * of a package (#219, #191).
     */
    @Test
    void a_decision_in_the_default_package_gives_the_dmn_files_at_the_class_path_root() throws Exception {
        try (var loader = compileAndLoad("Unpackaged", UNPACKAGED)) {
            var unpackaged = (TypedDecision<?, ?>) loader.loadClass("Unpackaged").getConstructor().newInstance();
            Assertions.assertThat(unpackaged.getClass().getPackageName()).isEmpty();

            Assertions.assertThat(TypedBeans.resourceGlobs(List.of(unpackaged))).containsExactly("*.dmn");
            Assertions.assertThat(TypedBeans.resourceGlobs(List.of(ZoneDecisions.ZONE, unpackaged)))
                    .containsExactly("*.dmn", "io/github/brunopacheco1/praecepta/quarkus4/deployment/*.dmn");
        }
    }

    /** Compiles a class of the default package against the engine and loads it beside this test's classes. */
    private URLClassLoader compileAndLoad(String className, String source) throws Exception {
        var file = temp.resolve(className + ".java");
        Files.writeString(file, source, StandardCharsets.UTF_8);
        var classes = Files.createDirectories(temp.resolve("classes"));
        var engine = Path.of(TypedDecision.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var errors = new ByteArrayOutputStream();
        int status = ToolProvider.getSystemJavaCompiler()
                .run(null, null, errors, "-classpath", engine.toString(), "-d", classes.toString(), file.toString());
        Assertions.assertThat(status).as("javac:%n%s", errors).isZero();
        // this test's class loader as parent, so that the class extends the same TypedDecision as TypedBeans reads
        return new URLClassLoader(new URL[] {classes.toUri().toURL()}, ResourceGlobsTest.class.getClassLoader());
    }
}
