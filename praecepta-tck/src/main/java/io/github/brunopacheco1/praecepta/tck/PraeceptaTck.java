/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.tck;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;

/**
 * Runs test files of the <a href="https://github.com/dmn-tck/tck">DMN Technology Compatibility Kit</a> against
 * Praecepta, and scores each test case as the kit's results site does. It is how Praecepta runs the kit in its own
 * build, and what the kit's Praecepta runner ({@code runners/dmn-tck-runner-praecepta} of dmn-tck/tck) calls, so both
 * give the same results.
 *
 * <p>Each result node of a test case is evaluated through its model's decision requirements graph, with the models
 * of its directory that it imports, and compared with the value the test file expects. A test case is
 * {@link Verdict#SUCCESS} when every one of its result nodes passes, {@link Verdict#ERROR} when at least one fails,
 * and {@link Verdict#IGNORED} when none fails and at least one is of a model that uses what Praecepta rejects by
 * design: an external function in PMML.
 *
 * <p>Praecepta calls only the Java functions that an application lists. This run is an application that lists the
 * functions of {@code java.lang} that the kit's model of Java functions, {@code 0076-feel-external-java}, calls: overloads
 * of {@code Math.max}, {@code Math.cos}, the {@code valueOf} of several classes and {@code String.format}.
 *
 * <p>An instance keeps every model it reads, so that the test files of one model read it once. It is not safe for
 * use by several threads at once.
 *
 * <p>Every value it takes or gives is non-null (JSpecify's {@code @NullMarked}).
 */
public final class PraeceptaTck {

    /** A test case's result, as the kit names it. */
    public enum Verdict {
        /** Every result node of the test case passes. */
        SUCCESS,
        /** At least one result node fails, or Praecepta does not evaluate it. */
        ERROR,
        /** No result node fails, and at least one is of a model that uses what Praecepta rejects by design. */
        IGNORED,
    }

    /**
     * One test case of a test file, scored.
     *
     * @param id      the test case's id in its file
     * @param verdict how it scored
     * @param message for {@link Verdict#ERROR}, each failing result node with what the kit expects and what Praecepta
     *                gives; for {@link Verdict#IGNORED}, the reason; else empty. It is one line, without double
     *                quotes, and at most 500 characters long, so that it can be written as a field of the kit's
     *                {@code tck_results.csv} as it is.
     */
    public record TestCaseResult(String id, Verdict verdict, String message) {

        /**
         * A test case's result.
         *
         * @param id      the test case's id in its file
         * @param verdict how it scored
         * @param message what failed, or why the test case is ignored; empty for a success
         */
        public TestCaseResult {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(verdict, "verdict");
            Objects.requireNonNull(message, "message");
        }
    }

    private final TckRunner runner;

    /** A runner with no model read yet. */
    public PraeceptaTck() {
        runner = new TckRunner(); // models are read on first use
    }

    /** As {@link #PraeceptaTck()}, with another list of Java functions, or none. */
    PraeceptaTck(@Nullable ExternalFunctions functions) {
        runner = new TckRunner(functions);
    }

    /**
     * Runs every test case of a test file of the kit ({@code 0004-lending-test-01.xml}), whose model and the models
     * it imports are DMN files in the same directory.
     *
     * @param testFile the test file
     * @return each test case that has a result node, in the file's order
     */
    public List<TestCaseResult> run(Path testFile) {
        var results = TckSuite.read(testFile).stream()
                .map(check -> new TckRunner.Result(check, runner.run(check)))
                .toList();
        return TckExport.rows(results).stream()
                .map(row -> new TestCaseResult(row.testCase(), Verdict.valueOf(row.result().name()), TckExport.field(row.message())))
                .toList();
    }
}
