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
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;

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
    void makes_the_directories_of_the_file() {
        var nested = directory.resolve("a/b/out.dmn");
        assertThat(run(file, nested)).isZero();
        assertThat(nested).content().isEqualTo(convert(DMN).dmn());
    }

    @Test
    void leaves_what_it_cannot_replace_as_it_was() throws IOException {
        assertThat(run(file, file.resolve("out.dmn"))).isEqualTo(2); // no directory
        assertThat(err()).startsWith("Cannot convert ");
        assertThat(file).content().isEqualTo(DMN);
        assertThat(run("--overwrite", file, Files.createDirectory(output))).isEqualTo(2);
        assertThat(err()).contains("out.dmn is no file to replace");
        assertThat(output).isEmptyDirectory();
    }

    @Test
    void replaces_the_file_a_link_leads_to() throws IOException {
        var link = Files.createSymbolicLink(output, file);
        assertThat(run("--overwrite", file, link)).isZero();
        assertThat(link).isSymbolicLink();
        assertThat(file).content().isEqualTo(convert(DMN).dmn());
    }

    @Test
    void replaces_no_link_that_leads_nowhere() throws IOException {
        var link = Files.createSymbolicLink(output, directory.resolve("nowhere.dmn"));
        assertThat(run("--overwrite", file, link)).isEqualTo(2);
        assertThat(err()).contains("out.dmn is no file to replace");
        assertThat(run(file, link)).isEqualTo(2);
        try (var files = Files.list(directory)) {
            assertThat(files).containsExactlyInAnyOrder(file, link);
        }
        assertThat(link).isSymbolicLink();
    }

    @ParameterizedTest
    @ValueSource(strings = {"rw-------", "rw-rw-r--", "r--r--r--"})
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void keeps_the_permissions_of_the_file_it_replaces(String permissions) throws IOException {
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(permissions));
        assertThat(run("--overwrite", file, file)).isZero();
        assertThat(file).content().isEqualTo(convert(DMN).dmn());
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo(permissions);
    }

    /** In a shell that lets a process write no file of more than a few blocks, as on a full disk. */
    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void a_write_that_fails_leaves_the_file_as_it_was() throws IOException, InterruptedException {
        Files.writeString(file, DMN.replace("Model", "m".repeat(20_000)));
        var before = Files.readAllBytes(file);
        var java = Path.of(System.getProperty("java.home"), "bin", "java");
        var command = new ProcessBuilder("/bin/sh", "-c", "ulimit -f 2; exec \"$0\" -XX:-UsePerfData -cp \"$1\" " + Main.class.getName()
                + " --overwrite \"$2\" \"$2\"", java.toString(), of(Main.class) + File.pathSeparator + of(InvalidDecisionTableException.class),
                file.toString());
        var process = command.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        assertThat(process.waitFor(60, TimeUnit.SECONDS)).isTrue();
        assertThat(process.exitValue()).isEqualTo(2);
        assertThat(file).hasBinaryContent(before);
        try (var left = Files.list(directory)) {
            assertThat(left).containsExactly(file);
        }
    }

    /** Where a class was loaded from, which the class path does not have where the tests run as a module. */
    private static String of(Class<?> loaded) {
        return Path.of(URI.create(loaded.getProtectionDomain().getCodeSource().getLocation().toString())).toString();
    }

    @Test
    void says_that_standard_output_does_not_take_the_file() {
        var full = new PrintStream(new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("no space left");
            }
        });
        assertThat(Main.run(List.of(file.toString()), full, new PrintStream(err, true, StandardCharsets.UTF_8))).isEqualTo(2);
        assertThat(err()).contains("standard output does not take it");
    }

    @Test
    void says_by_its_exit_code_that_something_was_not_converted() throws IOException {
        Files.writeString(file, model(literal("A", "a", "", "is empty(n)")));
        // not 1, with which Java ends when it cannot run the command
        assertThat(run(file, output)).isEqualTo(3);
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
        assertThat(out()).contains("Usage: java -p DIRECTORY -m io.github.brunopacheco1.praecepta.camunda7 [--overwrite] FILE [OUTPUT]",
                "Exit code: 0 if");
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
