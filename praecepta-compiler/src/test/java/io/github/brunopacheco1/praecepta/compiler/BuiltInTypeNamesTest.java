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

import javax.tools.ToolProvider;

import org.assertj.core.api.Assertions;
import org.jetbrains.kotlin.cli.common.ExitCode;
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy;

/**
 * A table or decision named after a type of the JDK or of Kotlin ({@code String}, {@code Override}, {@code Any}) gives a
 * class of that name in the package, which would shadow the type for every file of the package that names it simply: the
 * generated sources write every such type fully qualified ({@code java.lang.String}, {@code @java.lang.Override},
 * {@code kotlin.String}), so that they compile beside it.
 */
class BuiltInTypeNamesTest {

    private static final String PACKAGE = "com.acme.names";

    @TempDir
    Path directory;

    /** A table named after a built-in type compiles beside another table of the same package, in either language. */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"String", "Override", "Object", "Boolean", "Integer", "List", "Map", "Optional", "IllegalStateException",
        "Any", "Unit", "Int", "Long", "Function", "Period"})
    void a_table_named_after_a_built_in_type_compiles(String name) throws Exception {
        for (var language : Language.values()) {
            var sources = Files.createDirectories(directory.resolve(language.name()));
            var options = GeneratedSourcesGoldenTest.options(PACKAGE, null, language, null);
            var files = new ArrayList<Path>();
            files.addAll(TableCompiler.compile(table(name, HitPolicy.FIRST), options).write(sources, sources));
            files.addAll(TableCompiler.compile(table("Other", HitPolicy.COLLECT), options).write(sources, sources));
            compile(language, files);
        }
    }

    /**
     * A decision named {@code object} (the class {@code Object}) and one named {@code Any}, whose values are contexts with a
     * component that is a context named {@code string} (a nested class {@code String}), compile in either language.
     */
    @ParameterizedTest
    @EnumSource(Language.class)
    void decisions_named_after_built_in_types_compile(Language language) throws Exception {
        var dmn = Files.writeString(directory.resolve("names.dmn"), """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="names" name="Names" namespace="https://example.com/names">
                  <inputData id="name" name="name"><variable name="name" typeRef="string"/></inputData>
                  <inputData id="flag" name="flag"><variable name="flag" typeRef="boolean"/></inputData>
                  <decision id="object" name="object">
                    <informationRequirement><requiredInput href="#name"/></informationRequirement>
                    <informationRequirement><requiredInput href="#flag"/></informationRequirement>
                    <literalExpression><text>{string: {any: name}, flag: flag, names: [name]}</text></literalExpression>
                  </decision>
                  <decision id="any" name="Any">
                    <informationRequirement><requiredDecision href="#object"/></informationRequirement>
                    <literalExpression><text>{string: object.string, flag: not(object.flag)}</text></literalExpression>
                  </decision>
                </definitions>""");
        var sources = Files.createDirectories(directory.resolve("sources"));
        var compiled = TableCompiler.compile(TableDefinition.dmn(dmn), GeneratedSourcesGoldenTest.options(PACKAGE, null, language, null));
        Assertions.assertThat(compiled.sources()).containsKeys("Object", "Any", "ObjectOutput", "AnyOutput");
        compile(language, compiled.write(sources, sources));
    }

    /**
     * A Kotlin class named {@code Nothing} would shadow Kotlin's bottom type in the package's own code, where qualifying the
     * generated code cannot help: refused, naming the table or decision. Java has no such type, so a Java class compiles.
     */
    @Test
    void a_kotlin_class_named_nothing_is_refused() throws Exception {
        var sources = Files.createDirectories(directory.resolve("java"));
        compile(Language.JAVA, TableCompiler.compile(table("Nothing", HitPolicy.FIRST),
                GeneratedSourcesGoldenTest.options(PACKAGE, null, Language.JAVA, null)).write(sources, sources));

        var kotlin = GeneratedSourcesGoldenTest.options(PACKAGE, null, Language.KOTLIN, null);
        var table = table("Nothing", HitPolicy.FIRST);
        Assertions.assertThatThrownBy(() -> TableCompiler.compile(table, kotlin)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Table 'discount' generates the Kotlin class Nothing, which would shadow kotlin.Nothing, the type of an "
                        + "expression that never completes, in all the code of its package; rename it");
        var dmn = TableDefinition.dmn(Files.writeString(directory.resolve("nothing.dmn"), """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="https://example.com/m">
                  <decision id="d" name="nothing"><literalExpression><text>1</text></literalExpression></decision>
                </definitions>"""));
        Assertions.assertThatThrownBy(() -> TableCompiler.compile(dmn, kotlin)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Decision model 'M': decision 'nothing' generates the Kotlin class Nothing");
    }

    /** Two values of a column that become one enum constant are reported with the language whose names they are. */
    @Test
    void values_that_become_one_kotlin_constant_are_reported_as_kotlin_names() {
        var table = new TableDefinition(GeneratedSourcesGoldenTest.table("discount.csv"), "Discount", null, HitPolicy.FIRST, null,
                List.of(new ColumnDefinition("country", ColumnType.STRING, "\"PT\",\"ES\",\"FR\",\"es\"", List.of())),
                List.of(new ColumnDefinition("tier", ColumnType.STRING, null, List.of())));
        var kotlin = GeneratedSourcesGoldenTest.options(PACKAGE, null, Language.KOTLIN, null);
        Assertions.assertThatThrownBy(() -> TableCompiler.compile(table, kotlin)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Values of column 'country': 'ES' and 'es' both become the Kotlin name ES; rename one");
    }

    private static TableDefinition table(String name, HitPolicy hitPolicy) {
        return new TableDefinition(GeneratedSourcesGoldenTest.table("discount.csv"), name, null, hitPolicy, null,
                List.of(new ColumnDefinition("country", ColumnType.STRING, null, List.of()),
                        new ColumnDefinition("age", ColumnType.NUMBER, null, List.of()),
                        new ColumnDefinition("since", ColumnType.DATE, null, List.of())),
                List.of(new ColumnDefinition("discount", ColumnType.NUMBER, null, List.of()),
                        new ColumnDefinition("tier", ColumnType.STRING, null, List.of())));
    }

    /** Compiles the generated files of a language together, warnings as errors, against the engine and Kotlin's library. */
    private void compile(Language language, List<Path> written) throws IOException, URISyntaxException {
        var files = written.stream().map(Path::toString).filter(file -> file.endsWith("." + language.extension())).toList();
        var classes = Files.createDirectories(directory.resolve("classes-" + language));
        var messages = new ByteArrayOutputStream();
        if (language == Language.JAVA) {
            var arguments = new ArrayList<>(List.of("-classpath", NullMarkedClasses.engine().toString(), "-d", classes.toString(),
                    "-Xlint:all", "-Werror"));
            arguments.addAll(files);
            int status = ToolProvider.getSystemJavaCompiler().run(null, null, messages, arguments.toArray(String[]::new));
            Assertions.assertThat(status).as("javac: %s", messages.toString(StandardCharsets.UTF_8)).isZero();
            return;
        }
        var kotlin = Path.of(kotlin.Unit.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var arguments = new ArrayList<>(List.of("-no-stdlib", "-no-reflect", "-jvm-target", "21", "-Werror",
                "-classpath", NullMarkedClasses.join(List.of(NullMarkedClasses.engine(), kotlin)), "-d", classes.toString()));
        arguments.addAll(files);
        ExitCode status;
        try (var out = new PrintStream(messages, true, StandardCharsets.UTF_8)) {
            status = new K2JVMCompiler().exec(out, arguments.toArray(String[]::new));
        }
        Assertions.assertThat(messages.toString(StandardCharsets.UTF_8)).as("the Kotlin compiler's messages").isEmpty();
        Assertions.assertThat(status).isEqualTo(ExitCode.OK);
    }
}
