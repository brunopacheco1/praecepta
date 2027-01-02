/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.beans.AggregationOperator;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy;

/**
 * Pins the generated sources and DMN byte for byte against files under {@code src/test/resources/golden}, so a
 * stray space or blank line in a template fails the build. After an intended change to the generated code,
 * regenerate them with:
 *
 * <pre>
 * mvn -pl praecepta-compiler -am test -Dtest=GeneratedSourcesGoldenTest -Dsurefire.failIfNoSpecifiedTests=false -Dgolden.update=true
 * </pre>
 */
class GeneratedSourcesGoldenTest {

    private static final Path GOLDEN = Path.of("src/test/resources/golden");

    static List<Arguments> tables() {
        // an aggregating COLLECT table with an enum column and a file header of two lines
        var fees = new TableDefinition(table("fees.csv"), "Fees", null, HitPolicy.COLLECT, AggregationOperator.SUM,
                List.of(new ColumnDefinition("zone", ColumnType.STRING, "\"islands\",\"mainland\"", List.of())),
                List.of(new ColumnDefinition("fee", ColumnType.NUMBER, null, List.of())));
        // a single-hit table with typed columns and an enum, in the default package, with no header
        var discount = new TableDefinition(table("discount.csv"), "Discount", null, HitPolicy.FIRST, null,
                List.of(new ColumnDefinition("country", ColumnType.STRING, "\"PT\",\"ES\",\"FR\"", List.of()),
                        new ColumnDefinition("age", ColumnType.NUMBER, "[0..120]", List.of()),
                        new ColumnDefinition("since", ColumnType.DATE, null, List.of())),
                List.of(new ColumnDefinition("discount", ColumnType.NUMBER, null, List.of()),
                        new ColumnDefinition("tier", ColumnType.STRING, null, List.of())));
        // decision requirements graphs: a chain of tables and a literal expression, and a table whose two outputs
        // make a context, read by path downstream
        var credit = TableDefinition.dmn(table("graph/chain.dmn"));
        var pricing = TableDefinition.dmn(table("graph/multi-output.dmn"));
        // a model that imports others, whose model class reads their resources too
        var imports = TableDefinition.dmn(table("graph/imports/main.dmn"));
        // Kotlin (#105): a multi-hit table whose columns are named by Kotlin keywords, with a list input and times and
        // date-times with zones, in a package named by a keyword too; and a model with structured input data, lists of
        // contexts and a years and months duration
        var keywords = new TableDefinition(table("keywords.csv"), "Keywords", null, HitPolicy.RULE_ORDER, null,
                List.of(new ColumnDefinition("when", ColumnType.STRING, "\"on\",\"off\"", List.of()),
                        ColumnDefinition.listInput("in", ColumnType.NUMBER, null),
                        new ColumnDefinition("fun", ColumnType.STRING, null, List.of()),
                        new ColumnDefinition("is", ColumnType.DAY_TIME_DURATION, null, List.of()),
                        new ColumnDefinition("at", ColumnType.TIME, null, List.of()),
                        new ColumnDefinition("val", ColumnType.DATE_TIME, null, List.of())),
                List.of(new ColumnDefinition("object", ColumnType.STRING, null, List.of()),
                        new ColumnDefinition("typealias", ColumnType.YEAR_MONTH_DURATION, null, List.of()),
                        new ColumnDefinition("as", ColumnType.BOOLEAN, null, List.of()),
                        new ColumnDefinition("until", ColumnType.TIME, null, List.of())));
        var orders = TableDefinition.dmn(table("graph/orders.dmn"));
        var java = new JavaOptions(true);
        return List.of(
                Arguments.of("fees", fees, "com.acme.rules", "Golden test header\nsecond line", Language.JAVA, null),
                Arguments.of("discount", discount, "", null, Language.JAVA, null),
                Arguments.of("credit", credit, "com.acme.credit", "Golden test header", Language.JAVA, null),
                Arguments.of("pricing", pricing, "", null, Language.JAVA, null),
                Arguments.of("imports", imports, "com.acme.imports", null, Language.JAVA, null),
                // the same with JSpecify's nullness annotations (#104)
                Arguments.of("fees-null-marked", fees, "com.acme.rules", null, Language.JAVA, java),
                Arguments.of("discount-null-marked", discount, "", null, Language.JAVA, java),
                Arguments.of("credit-null-marked", credit, "com.acme.credit", null, Language.JAVA, java),
                Arguments.of("pricing-null-marked", pricing, "", null, Language.JAVA, java),
                Arguments.of("kotlin-fees", fees, "com.acme.rules", "Golden test header\nsecond line", Language.KOTLIN, null),
                Arguments.of("kotlin-discount", discount, "", null, Language.KOTLIN, null),
                Arguments.of("kotlin-keywords", keywords, "com.acme.in", null, Language.KOTLIN, null),
                Arguments.of("kotlin-credit", credit, "com.acme.credit", "Golden test header", Language.KOTLIN, null),
                Arguments.of("kotlin-pricing", pricing, "", null, Language.KOTLIN, null),
                Arguments.of("kotlin-imports", imports, "com.acme.imports", null, Language.KOTLIN, null),
                Arguments.of("kotlin-orders", orders, "com.acme.orders", null, Language.KOTLIN, null));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("tables")
    void generated_files_match_the_golden_files(String name, TableDefinition config, String packageName, String header,
            Language language, JavaOptions java) throws IOException {
        var result = TableCompiler.compile(config, options(packageName, header, language, java));
        var generated = new TreeMap<String, String>();
        result.sources().forEach((className, source) -> generated.put(className + "." + language.extension() + ".txt", source));
        generated.put(result.className() + ".dmn.txt", result.dmn());

        var directory = GOLDEN.resolve(name);
        if (Boolean.getBoolean("golden.update")) {
            write(directory, generated);
        }
        Assertions.assertThat(read(directory)).as("files in %s", directory).isEqualTo(generated);
    }

    /** The options the golden files are generated with, as the Maven plugin gives them. */
    static CompilerOptions options(String packageName, String header, Language language, JavaOptions java) {
        return new CompilerOptions(packageName, Severity.ERROR, header, "praecepta-maven-plugin", CompilerOptions.XML_ELEMENTS)
                .withLanguage(language).withJava(java);
    }

    private static void write(Path directory, Map<String, String> files) throws IOException {
        Files.createDirectories(directory);
        try (var old = Files.list(directory)) {
            for (var file : old.toList()) {
                Files.delete(file);
            }
        }
        for (var file : files.entrySet()) {
            Files.writeString(directory.resolve(file.getKey()), file.getValue(), StandardCharsets.UTF_8);
        }
    }

    private static Map<String, String> read(Path directory) throws IOException {
        var files = new TreeMap<String, String>();
        try (var stream = Files.list(directory)) {
            for (var file : stream.toList()) {
                files.put(file.getFileName().toString(), Files.readString(file, StandardCharsets.UTF_8));
            }
        }
        return files;
    }

    static Path table(String name) {
        try {
            return Path.of(GeneratedSourcesGoldenTest.class.getResource("/tables/" + name).toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }
}
