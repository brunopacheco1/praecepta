/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.benchmarks;

import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Latency of one decision of a {@link FeatureModel}, per engine, on one thread: the decision logic beyond a single
 * decision table (business knowledge models, boxed contexts, relations, FEEL over lists, string and date built-ins,
 * and the boxed filter, iterator, quantifiers and conditional). Run with {@code -prof gc} for the memory allocated
 * per decision.
 *
 * <p>Before timing, the benchmark checks the selected engine against the model's answers computed in plain Java, on
 * the whole workload. A disagreement aborts the run. An engine that cannot evaluate a model is not in
 * {@link FeatureModel#engines()}: select only those engines ({@code run-benchmarks.sh} does).
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(value = 1, jvmArgsAppend = {"-Xms1g", "-Xmx2g"})
public class FeatureBenchmark {

    static final int WORKLOAD_SIZE = 4096;

    @Param({"bkm", "context", "relation", "lists", "strings", "dates", "boxed"})
    public String model;

    @Param({"praecepta", "camunda", "drools"})
    public String engine;

    private FeatureContender contender;
    private Map<String, Object>[] inputs;
    private int cursor;

    @Setup(Level.Trial)
    public void setUp() {
        var feature = FeatureModel.of(model);
        var workload = feature.workload(WORKLOAD_SIZE, 7);
        contender = FeatureContender.create(engine, feature);
        feature.assertAgreement(workload, contender);
        @SuppressWarnings("unchecked") // a generic array cannot be created otherwise
        Map<String, Object>[] array = workload.toArray(Map[]::new);
        inputs = array;
    }

    @Benchmark
    public Object evaluate() {
        var input = inputs[cursor];
        cursor = (cursor + 1) & (WORKLOAD_SIZE - 1);
        return contender.evaluate(input);
    }
}
