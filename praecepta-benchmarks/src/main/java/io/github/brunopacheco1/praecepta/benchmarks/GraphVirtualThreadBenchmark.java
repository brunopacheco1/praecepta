/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.benchmarks;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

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
 * {@link GraphBenchmark}'s decision, each evaluated on a virtual thread of its own, as a server that starts one per
 * request evaluates it: every evaluation is its thread's first, so per-thread state an engine keeps is made again for
 * each (#208). {@link #startOnly} starts and joins a virtual thread that evaluates nothing, the part of
 * {@link #evaluate} that is not the decision. Run with {@code -prof gc} for the memory allocated per decision.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(value = 1, jvmArgsAppend = {"-Xms1g", "-Xmx2g"})
public class GraphVirtualThreadBenchmark {

    @Param({"praecepta"})
    public String engine;

    private GraphContender contender;
    private Map<String, Object>[] inputs;
    private int cursor;

    @Setup(Level.Trial)
    public void setUp() {
        var workload = GraphContender.workload(GraphBenchmark.WORKLOAD_SIZE, 7);
        contender = GraphContender.create(engine);
        GraphContender.assertAgreement(workload, contender);
        @SuppressWarnings("unchecked") // a generic array cannot be created otherwise
        Map<String, Object>[] array = workload.toArray(Map[]::new);
        inputs = array;
    }

    @Benchmark
    public BigDecimal evaluate() throws InterruptedException {
        var input = inputs[cursor];
        cursor = (cursor + 1) & (GraphBenchmark.WORKLOAD_SIZE - 1);
        var result = new AtomicReference<BigDecimal>();
        Thread.ofVirtual().start(() -> result.set(contender.evaluate(input))).join();
        return result.get();
    }

    @Benchmark
    public Object startOnly() throws InterruptedException {
        var result = new AtomicReference<Object>();
        Thread.ofVirtual().start(() -> result.set(this)).join();
        return result.get();
    }
}
