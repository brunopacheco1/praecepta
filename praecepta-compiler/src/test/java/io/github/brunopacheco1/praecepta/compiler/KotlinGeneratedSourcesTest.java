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
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;
import java.util.stream.Stream;

import org.assertj.core.api.Assertions;
import org.jetbrains.kotlin.cli.common.ExitCode;
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.brunopacheco1.praecepta.engine.TypedDecision;
import io.github.brunopacheco1.praecepta.engine.TypedDecisions;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy;

/**
 * The Kotlin output compiles and evaluates (#105): the sources of every Kotlin golden file's table or model are compiled
 * with the Kotlin compiler, warnings as errors, against the engine and Kotlin's standard library alone, with a program of
 * {@code src/test/resources/kotlin/evaluate} that evaluates them; the program's result is checked, and the provider of
 * the typed decisions is found through {@link ServiceLoader}, as the framework integrations find it.
 */
class KotlinGeneratedSourcesTest {

    @TempDir
    Path directory;

    static Stream<Arguments> evaluations() {
        return Stream.of(
                Arguments.of("kotlin-discount", "", "DiscountOutput(discount=0.15, tier=gold); null; 1.15", List.of("discount")),
                Arguments.of("kotlin-fees", "com.acme.rules", "FeesOutput(fee=17.5); 5", List.of("fees")),
                Arguments.of("kotlin-keywords", "com.acme.in", "early P1Y true true, always P2M false true; [always]", List.of("keywords")),
                Arguments.of("kotlin-credit", "com.acme.credit", "High; 2400; 200; 0",
                        List.of("Risk Category", "Credit Limit", "Monthly Limit")),
                Arguments.of("kotlin-pricing", "", "PricingOutput(discount=0.2, grade=A); Standard; 80", List.of("Pricing", "Shipping", "Total")),
                Arguments.of("kotlin-orders", "com.acme.orders", "[300, 20]; SummaryOutput(count=2, total=320); "
                        + "[BigItemsOutput(price=150, quantity=2)]; P2Y; express; standard; {}",
                        List.of("Line Totals", "Summary", "Big Items", "Renewal", "Label", "Extras")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("evaluations")
    void the_generated_kotlin_compiles_and_evaluates(String golden, String packageName, String expected, List<String> decisions)
            throws Exception {
        var arguments = GeneratedSourcesGoldenTest.tables().stream().filter(table -> table.get()[0].equals(golden)).findFirst().orElseThrow()
                .get();
        var options = GeneratedSourcesGoldenTest.options(packageName, (String) arguments[3], Language.KOTLIN, null);
        var classes = compile((TableDefinition) arguments[1], options, Path.of(KotlinGeneratedSourcesTest.class
                .getResource("/kotlin/evaluate/" + golden + ".kt").toURI()));

        try (var loader = new URLClassLoader(new URL[] {classes.toUri().toURL(), directory.resolve("resources").toUri().toURL()},
                KotlinGeneratedSourcesTest.class.getClassLoader())) {
            var check = loader.loadClass((packageName.isEmpty() ? "" : packageName + ".") + "Check").getMethod("check");
            Assertions.assertThat(check.invoke(null)).isEqualTo(expected);
            var typed = ServiceLoader.load(TypedDecisions.class, loader).stream()
                    .flatMap(provider -> provider.get().decisions().stream()).map(TypedDecision::name).toList();
            Assertions.assertThat(typed).as("the typed decisions the services file lists").containsExactlyElementsOf(decisions);
        }
    }

    @Test
    void a_single_hit_decision_gives_its_output_type_as_the_output_class_and_a_multi_hit_one_a_list() throws Exception {
        var keywords = (TableDefinition) GeneratedSourcesGoldenTest.tables().stream().filter(table -> table.get()[0].equals("kotlin-keywords"))
                .findFirst().orElseThrow().get()[1];
        var options = CompilerOptions.of("com.acme.types", "praecepta-gradle-plugin").withLanguage(Language.KOTLIN);
        var discount = new TableDefinition(GeneratedSourcesGoldenTest.table("discount.csv"), "Discount", null, HitPolicy.FIRST, null,
                List.of(new ColumnDefinition("country", ColumnType.STRING, null, List.of())),
                List.of(new ColumnDefinition("tier", ColumnType.STRING, null, List.of())));
        compile(discount, options, null);
        var classes = compile(keywords, options, null);

        try (var loader = new URLClassLoader(new URL[] {classes.toUri().toURL(), directory.resolve("resources").toUri().toURL()},
                KotlinGeneratedSourcesTest.class.getClassLoader())) {
            var types = ServiceLoader.load(TypedDecisions.class, loader).stream().flatMap(provider -> provider.get().decisions().stream())
                    .map(decision -> decision.type().getTypeName()).toList();
            Assertions.assertThat(types).containsExactlyInAnyOrder(
                    "io.github.brunopacheco1.praecepta.engine.TypedDecision<com.acme.types.DiscountInput, com.acme.types.DiscountOutput>",
                    "io.github.brunopacheco1.praecepta.engine.TypedDecision<com.acme.types.KeywordsInput, "
                            + "java.util.List<com.acme.types.KeywordsOutput>>");
        }
    }

    /** A model that imports another reads both resources; its decision, needing no input data, takes an empty input class. */
    @Test
    void a_model_that_imports_another_compiles_and_evaluates() throws Exception {
        var rules = Files.createDirectories(directory.resolve("rules"));
        Files.copy(GeneratedSourcesGoldenTest.table("graph/imports/people.dmn"), rules.resolve("people.dmn"));
        var main = Files.writeString(rules.resolve("main.dmn"), """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="https://example.com/m">
                  <import name="people" namespace="https://example.com/people" importType="https://www.omg.org/spec/DMN/20230324/MODEL/"/>
                  <decision id="d" name="D">
                    <knowledgeRequirement><requiredKnowledge href="https://example.com/people#greet"/></knowledgeRequirement>
                    <literalExpression><text>people.Greet({name: "Ada", age: 36})</text></literalExpression>
                  </decision>
                </definitions>""");
        var program = Files.writeString(directory.resolve("Check.kt"), """
                package com.acme.imports

                fun check(): String? = D.evaluate(DInput())
                """);
        var classes = compile(TableDefinition.dmn(main), CompilerOptions.of("com.acme.imports", "praecepta-gradle-plugin")
                .withLanguage(Language.KOTLIN), program);

        try (var loader = new URLClassLoader(new URL[] {classes.toUri().toURL(), directory.resolve("resources").toUri().toURL()},
                KotlinGeneratedSourcesTest.class.getClassLoader())) {
            Assertions.assertThat(loader.loadClass("com.acme.imports.CheckKt").getMethod("check").invoke(null)).isEqualTo("Hello Ada");
        }
    }

    /** A context of no declared entries is a map of them, whose keys are not null and whose values may be (case 44). */
    @Test
    void a_context_of_no_declared_entries_compiles_and_evaluates() throws Exception {
        var model = Files.writeString(directory.resolve("open.dmn"), """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="https://example.com/m">
                  <inputData id="x" name="x"><variable name="x" typeRef="context"/></inputData>
                  <decision id="d" name="D"><variable name="D" typeRef="context"/>
                    <informationRequirement><requiredInput href="#x"/></informationRequirement>
                    <literalExpression><text>context put(x, "b", null)</text></literalExpression></decision>
                </definitions>""");
        var program = Files.writeString(directory.resolve("Check.kt"), """
                package com.acme.open

                fun check(): String {
                    val value: Map<String, Any?>? = D.evaluate(DInput(mapOf("a" to 1)))
                    return "$value; ${D.evaluate(DInput(null))}; ${D.decision().type().typeName}"
                }
                """);
        var classes = compile(TableDefinition.dmn(model), CompilerOptions.of("com.acme.open", "praecepta-gradle-plugin")
                .withLanguage(Language.KOTLIN), program);

        try (var loader = new URLClassLoader(new URL[] {classes.toUri().toURL(), directory.resolve("resources").toUri().toURL()},
                KotlinGeneratedSourcesTest.class.getClassLoader())) {
            Assertions.assertThat(loader.loadClass("com.acme.open.CheckKt").getMethod("check").invoke(null)).isEqualTo("{a=1, b=null}; null; "
                    + "io.github.brunopacheco1.praecepta.engine.TypedDecision<com.acme.open.DInput, java.util.Map<java.lang.String, java.lang.Object>>");
        }
    }

    /** Kotlin names are the Java ones, a hard keyword with a trailing underscore; a package's keywords take backticks. */
    @Test
    void kotlin_names_clear_kotlin_keywords() {
        Assertions.assertThat(KotlinNames.member("in")).isEqualTo("in_");
        Assertions.assertThat(KotlinNames.member("class")).isEqualTo("class_");
        Assertions.assertThat(KotlinNames.member("value")).isEqualTo("value");
        Assertions.assertThat(KotlinNames.member("customer.age")).isEqualTo("customerAge");
        Assertions.assertThat(KotlinNames.packageName("com.acme.fun.var")).isEqualTo("com.acme.`fun`.`var`");
        Assertions.assertThat(CompilerOptions.XML_ELEMENTS.apply("java.nullMarked")).isEqualTo("<java><nullMarked>");
    }

    @Test
    void the_options_of_another_language_fail_the_compile() {
        var discount = new TableDefinition(GeneratedSourcesGoldenTest.table("discount.csv"), "Discount", null, HitPolicy.FIRST, null,
                List.of(new ColumnDefinition("country", ColumnType.STRING, null, List.of())),
                List.of(new ColumnDefinition("tier", ColumnType.STRING, null, List.of())));
        var kotlin = new CompilerOptions("", Severity.ERROR, null, "praecepta-maven-plugin", CompilerOptions.XML_ELEMENTS)
                .withLanguage(Language.KOTLIN).withJava(new JavaOptions(true));
        Assertions.assertThatThrownBy(() -> TableCompiler.compile(discount, kotlin)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("<java> applies only when <language> is JAVA, not KOTLIN");
        var java = CompilerOptions.of("", "praecepta-gradle-plugin").withKotlin(KotlinOptions.DEFAULTS);
        Assertions.assertThatThrownBy(() -> TableCompiler.compile(discount, java)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("'kotlin' applies only when 'language' is KOTLIN, not JAVA");
    }

    /**
     * Compiles a table or model's Kotlin sources, and a program that uses them if any, into the directory {@code classes},
     * and writes its resources (the DMN and the services file) to {@code resources}; fails on any diagnostic.
     *
     * @return the classes' directory
     */
    private Path compile(TableDefinition definition, CompilerOptions options, Path program) throws IOException, URISyntaxException {
        var sources = directory.resolve("sources");
        var resources = directory.resolve("resources");
        var compiled = TableCompiler.compile(definition, options);
        var files = new ArrayList<String>();
        for (var file : compiled.write(sources, resources)) {
            if (file.toString().endsWith(".kt")) {
                files.add(file.toString());
            }
        }
        TypedDecisionsServices.write(resources, sources, List.of(compiled));
        if (program != null) {
            files.add(program.toString());
        }
        var classes = Files.createDirectories(directory.resolve("classes"));
        kotlinc(List.of(NullMarkedClasses.engine(), classes), classes, files);
        return classes;
    }

    /** Compiles Kotlin sources against a class path and Kotlin's standard library, with every warning an error; fails on any diagnostic. */
    static void kotlinc(List<Path> classPath, Path classes, List<String> files) throws URISyntaxException {
        var libraries = new ArrayList<>(classPath);
        libraries.add(codeSource(kotlin.Unit.class));
        var arguments = new ArrayList<>(List.of("-no-stdlib", "-no-reflect", "-jvm-target", "21", "-Werror",
                "-classpath", NullMarkedClasses.join(libraries),
                "-d", classes.toString()));
        arguments.addAll(files);
        var output = new ByteArrayOutputStream();
        var status = kotlinc(arguments, output);
        Assertions.assertThat(output.toString(StandardCharsets.UTF_8)).as("the Kotlin compiler's messages").isEmpty();
        Assertions.assertThat(status).as("the Kotlin compiler's exit code").isEqualTo(ExitCode.OK);
    }

    private static Path codeSource(Class<?> type) throws URISyntaxException {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    /** Runs the Kotlin compiler with these arguments, writing its messages to {@code output}. */
    private static ExitCode kotlinc(List<String> arguments, ByteArrayOutputStream output) {
        try (var messages = new PrintStream(output, true, StandardCharsets.UTF_8)) {
            return new K2JVMCompiler().exec(messages, arguments.toArray(String[]::new));
        }
    }
}
