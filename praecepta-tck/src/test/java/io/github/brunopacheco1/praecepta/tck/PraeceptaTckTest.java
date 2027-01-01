/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.tck;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.tck.PraeceptaTck.TestCaseResult;
import io.github.brunopacheco1.praecepta.tck.PraeceptaTck.Verdict;
import io.github.brunopacheco1.praecepta.tck.TckRunner.Result;

/** The published entry point, which the kit's Praecepta runner calls: one test file at a time. */
class PraeceptaTckTest {

    private static Path testFile(String testCase, String name) {
        return VendoredKit.root().resolve(testCase).resolve(name);
    }

    @Test
    void scores_each_test_case_of_a_test_file_in_the_files_order() {
        var results = new PraeceptaTck().run(testFile("compliance-level-3/0004-lending", "0004-lending-test-01.xml"));

        assertThat(results).extracting(TestCaseResult::id).containsExactly("001");
        // one test case, with 11 result nodes: the loan payment, which the kit states as a double computes it, fails
        // (README, Known failures)
        assertThat(results.getFirst().verdict()).isEqualTo(Verdict.ERROR);
        assertThat(results.getFirst().message()).startsWith("FAILURE: ").doesNotContain("\"");
    }

    private static final String JAVA_FUNCTIONS = "compliance-level-3/0076-feel-external-java";

    @Test
    void without_a_list_a_model_with_a_java_function_is_ignored_with_the_reason() {
        var results = new PraeceptaTck(null).run(testFile(JAVA_FUNCTIONS, "0076-feel-external-java-test-01.xml"));

        assertThat(results).hasSize(18).allSatisfy(result -> {
            assertThat(result.verdict()).isEqualTo(Verdict.IGNORED);
            assertThat(result.message()).isNotBlank();
        });
    }

    @Test
    void the_kits_model_of_java_functions_passes_with_the_functions_it_calls_on_the_list() {
        var results = new PraeceptaTck().run(testFile(JAVA_FUNCTIONS, "0076-feel-external-java-test-01.xml"));

        assertThat(results).hasSize(18).allSatisfy(result -> assertThat(result.verdict()).isEqualTo(Verdict.SUCCESS));
    }

    /** With an empty list no function runs: the test cases that pass are those the kit expects an error of. */
    @Test
    void with_an_empty_list_no_java_function_is_called() {
        var results = new PraeceptaTck(ExternalFunctions.builder().build()).run(testFile(JAVA_FUNCTIONS, "0076-feel-external-java-test-01.xml"));

        assertThat(results).filteredOn(result -> result.verdict() == Verdict.SUCCESS).extracting(TestCaseResult::id)
                .containsExactly("incorrect_001", "incorrect_002", "incorrect_003", "literal_007_a");
        assertThat(results).filteredOn(result -> result.verdict() != Verdict.SUCCESS).hasSize(14)
                .allSatisfy(result -> assertThat(result.message()).contains("which the application has not registered"));
    }

    /** Without a list, the results of every other model of the kit are the same, and 3,518 result nodes pass, as before. */
    @Test
    void without_a_list_the_rest_of_the_kit_scores_the_same() {
        var listed = new TckRunner();
        var none = new TckRunner(null);
        int passed = 0;
        for (var model : VendoredKit.load().entrySet()) {
            for (var check : model.getValue()) {
                var outcome = none.run(check);
                passed += outcome.status() == TckRunner.Status.PASSED ? 1 : 0;
                if (model.getKey().equals(JAVA_FUNCTIONS)) {
                    assertThat(outcome.status()).as(check.key()).isEqualTo(TckRunner.Status.UNSUPPORTED);
                } else {
                    assertThat(outcome).as(check.key()).isEqualTo(listed.run(check));
                }
            }
        }
        assertThat(passed).isEqualTo(3_518);
    }

    @Test
    void a_test_file_that_passes_has_only_successes() {
        var results = new PraeceptaTck().run(testFile("compliance-level-2/0001-input-data-string", "0001-input-data-string-test-01.xml"));

        assertThat(results).isNotEmpty().allSatisfy(result -> {
            assertThat(result.verdict()).isEqualTo(Verdict.SUCCESS);
            assertThat(result.message()).isEmpty();
        });
    }

    /**
     * Run a test file at a time, as the kit's runner runs them, the kit gives each test case the result this module's
     * export (-Dtck.results) writes from the whole run.
     */
    @Test
    void gives_every_test_case_of_the_kit_the_result_the_export_writes() throws IOException {
        var tck = new PraeceptaTck();
        var fromApi = new ArrayList<String>();
        try (Stream<Path> files = Files.walk(VendoredKit.root())) {
            for (var file : files.filter(f -> f.getFileName().toString().matches(".*-test-\\d+\\.xml")).sorted().toList()) {
                tck.run(file).forEach(result -> fromApi.add(String.join("|", file.getFileName().toString(), result.id(),
                        result.verdict().name(), result.message())));
            }
        }
        var runner = new TckRunner();
        List<Result> run = VendoredKit.load().values().stream().flatMap(List::stream).map(check -> new Result(check, runner.run(check))).toList();
        var fromExport = TckExport.rows(run).stream()
                .map(row -> String.join("|", row.testFile() + ".xml", row.testCase(), row.result().name(), TckExport.field(row.message())))
                .toList();

        assertThat(fromApi).hasSize(3_439).isEqualTo(fromExport);
    }
}
