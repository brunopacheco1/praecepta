/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import static io.github.brunopacheco1.praecepta.camunda7.Files7.convert;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.literal;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.model;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MainTest {

    private static final String DMN = model(literal("A", "a", "", "n + 1"));
    private static final String CHANGE = "decision 'A': reads 'n', which the file does not declare: it is now input data, which it requires";

    @TempDir
    private Path directory;
    private Path file;
    private Path output;
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    @BeforeEach
    void writeTheFile() throws IOException {
        file = Files.writeString(directory.resolve("fee.dmn"), DMN);
        output = directory.resolve("out.dmn");
    }

    private int run(Object... args) {
        return Main.run(List.of(args).stream().map(String::valueOf).toList(), new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    private String out() {
        return out.toString(StandardCharsets.UTF_8);
    }

    private String err() {
        return err.toString(StandardCharsets.UTF_8);
    }

    @Test
    void writes_the_file_to_standard_output_and_the_changes_to_standard_error() throws IOException {
        Files.writeString(file, DMN.replace("Model", "Modèle"));
        assertThat(run(file)).isZero();
        assertThat(out()).isEqualTo(convert(DMN.replace("Model", "Modèle")).dmn());
        assertThat(err().lines()).containsExactly(CHANGE);
    }

    @Test
    void writes_a_new_file() throws IOException {
        assertThat(run(file, output)).isZero();
        assertThat(output).content().isEqualTo(convert(DMN).dmn());
        assertThat(out()).isEmpty();
        assertThat(err().lines()).containsExactly(CHANGE);
        assertThat(file).content().isEqualTo(DMN);
    }

    @Test
    void replaces_no_file_unless_told_to_the_source_least_of_all() throws IOException {
        assertThat(run(file, file)).isEqualTo(2);
        assertThat(err()).contains("exists; give another file, or --overwrite to replace it");
        assertThat(file).content().isEqualTo(DMN);
        assertThat(run("--overwrite", file, file)).isZero();
        assertThat(file).content().isEqualTo(convert(DMN).dmn());
    }

    @Test
    void says_by_its_exit_code_that_something_was_not_converted() throws IOException {
        Files.writeString(file, model(literal("A", "a", "", "is empty(n)")));
        assertThat(run(file, output)).isEqualTo(1);
        assertThat(output).exists();
        assertThat(err()).startsWith("NOT CONVERTED: ");
    }

    @Test
    void writes_nothing_for_what_is_no_DMN() throws IOException {
        Files.writeString(file, "<html/>");
        assertThat(run(file, output)).isEqualTo(2);
        assertThat(err().lines()).singleElement().asString().endsWith("fee.dmn: Not a DMN model: root element is <html>");
        assertThat(output).doesNotExist();
    }

    @Test
    void says_that_a_file_cannot_be_read_or_written() {
        assertThat(run(directory.resolve("none.dmn"))).isEqualTo(2);
        assertThat(err()).contains("none.dmn: no such file");
        assertThat(run(directory)).isEqualTo(2);
        assertThat(run("a\0b")).isEqualTo(2);
        assertThat(out()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"--help", "-h"})
    void prints_its_usage(String option) {
        assertThat(run("none.dmn", option)).isZero();
        assertThat(out()).contains("Usage: java -jar praecepta-camunda7-VERSION.jar [--overwrite] FILE [OUTPUT]", "Exit code: 0 if");
    }

    @Test
    void rejects_wrong_arguments() {
        assertThat(run()).isEqualTo(2);
        assertThat(run(file, output, output)).isEqualTo(2);
        assertThat(err()).contains("Usage: ");
        assertThat(run("--force", file)).isEqualTo(2);
        assertThat(err()).contains("Unknown option --force; see --help");
        assertThat(out()).isEmpty();
    }
}
