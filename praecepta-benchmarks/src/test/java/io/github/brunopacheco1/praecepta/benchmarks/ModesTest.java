/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.benchmarks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.benchmarks.modes.Decider;
import io.github.brunopacheco1.praecepta.benchmarks.modes.ModeWorkload;
import io.github.brunopacheco1.praecepta.benchmarks.modes.ModesHarness;

/** Guards the modes harness (#222): every mode gives the answers of runtime loading, and the harness runs end to end. */
class ModesTest {

    @Test
    void the_mixed_table_csv_is_the_generated_table() throws IOException {
        var committed = Files.readAllLines(Path.of("src/main/rules/mixed-1000.csv"), StandardCharsets.UTF_8);

        assertThat(committed).as("rewrite it with: ModeFixtures csv src/main/rules/mixed-1000.csv")
                .isEqualTo(ModeFixtures.csv(Table.named(Decider.MIXED)));
    }

    @ParameterizedTest
    @ValueSource(strings = {Decider.REAL, Decider.MIXED, Decider.CREDIT})
    void the_generated_classes_give_the_answers_of_runtime_loading(String model) {
        var fixture = ModeFixtures.fixture(model);
        var generated = fixture.decider(Decider.GENERATED);

        var answers = fixture.workload().rows().stream().map(row -> generated.answer(generated.evaluate(generated.prepare(row)))).toList();

        assertThat(answers).isEqualTo(fixture.answers());
    }

    @Test
    void the_answers_are_not_all_alike() {
        for (var model : Decider.MODELS) {
            assertThat(ModeFixtures.fixture(model).answers().stream().distinct().count()).as(model).isGreaterThan(50);
        }
    }

    @Test
    void the_workload_reads_back_as_written() {
        var workload = ModeFixtures.fixture(Decider.MIXED).workload();

        var read = ModeWorkload.parse(workload.lines(), Integer.MAX_VALUE);

        assertThat(read.columns()).isEqualTo(workload.columns());
        assertThat(read.types()).isEqualTo(workload.types());
        assertThat(read.rows()).usingRecursiveFieldByFieldElementComparator().containsExactlyElementsOf(workload.rows());
        assertThat(ModeWorkload.parse(workload.lines(), 1).rows()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {Decider.RUNTIME, Decider.GENERATED})
    void the_harness_prints_its_measurements(String mode, @TempDir Path fixtures) throws IOException, InterruptedException {
        ModeFixtures.main(new String[] {fixtures.toString(), Decider.REAL, Decider.CREDIT});

        var steady = harness(mode, Decider.CREDIT, fixtures.toString(), "--warmup-seconds", "0", "--decisions", "2000");
        var first = harness(mode, Decider.REAL, fixtures.toString(), "--first");

        assertThat(steady).startsWith("result mode=" + mode + " model=credit main_us=")
                .contains(" answer_us=", " decisions=2000 ", " mean_ns=", " p50_ns=", " p999_ns=", " max_ns=", " timer_ns=", " rss_kb=");
        assertThat(first).startsWith("result mode=" + mode + " model=real ").contains(" answer_us=", " rss_kb=").doesNotContain("mean_ns");
    }

    @ParameterizedTest
    @ValueSource(strings = {Decider.RUNTIME, Decider.GENERATED})
    void the_harness_measures_throughput_with_shared_deciders(String mode, @TempDir Path fixtures) throws IOException, InterruptedException {
        ModeFixtures.main(new String[] {fixtures.toString(), Decider.MIXED, Decider.CREDIT});

        for (var model : new String[] {Decider.MIXED, Decider.CREDIT}) {
            var line = harness(mode, model, fixtures.toString(), "--threads", "4", "--warmup-seconds", "0", "--seconds", "0.2");

            assertThat(line).startsWith("result mode=" + mode + " model=" + model + " main_us=")
                    .contains(" threads=4 ", " seconds=0.2 ", " ops_ms=", " rss_kb=").doesNotContain("mean_ns");
            var opsPerMilli = number(field(line, "ops_ms"));
            assertThat(opsPerMilli).isPositive();
        }
    }

    @Test
    void the_harness_refuses_no_threads(@TempDir Path fixtures) throws IOException {
        ModeFixtures.main(new String[] {fixtures.toString(), Decider.REAL});
        var arguments = new String[] {Decider.RUNTIME, Decider.REAL, fixtures.toString(), "--threads", "0"};

        assertThrows(IllegalArgumentException.class, () -> ModesHarness.main(arguments));
    }

    @Test
    void the_native_mode_runs_in_a_native_image_only(@TempDir Path fixtures) {
        var arguments = new String[] {Decider.NATIVE, Decider.REAL, fixtures.toString(), "--first"};

        assertThrows(IllegalArgumentException.class, () -> ModesHarness.main(arguments));
    }

    /** The value of one {@code key=value} field of the harness's output line. */
    private static String field(String line, String key) {
        for (var pair : line.split(" ")) {
            if (pair.startsWith(key + "=")) {
                return pair.substring(key.length() + 1);
            }
        }
        throw new AssertionError("No " + key + " in " + line);
    }

    private static double number(String text) {
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            throw new AssertionError("Not a number: " + text, e);
        }
    }

    /** The harness's output line. */
    private static String harness(String... arguments) throws IOException, InterruptedException {
        var out = new ByteArrayOutputStream();
        var original = System.out;
        System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
        try {
            ModesHarness.main(arguments);
        } finally {
            System.setOut(original);
        }
        return out.toString(StandardCharsets.UTF_8).strip();
    }
}
