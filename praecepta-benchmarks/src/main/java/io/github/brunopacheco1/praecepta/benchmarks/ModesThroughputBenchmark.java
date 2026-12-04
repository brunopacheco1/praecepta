/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.benchmarks;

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
import org.openjdk.jmh.infra.ThreadParams;

import io.github.brunopacheco1.praecepta.benchmarks.modes.Decider;

/**
 * The throughput of the modes harness's JVM modes under JMH, for checking the harness's {@code --threads} runs: one
 * decider shared by every benchmark thread ({@code -t}), each thread walking the workload from its own offset, as the
 * harness does. Decisions per millisecond. The native mode has no JMH counterpart: JMH does not run in a native image.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(1) // the JVM's default heap, as the harness runs with
public class ModesThroughputBenchmark {

    @Param({Decider.RUNTIME, Decider.GENERATED})
    public String mode;

    @Param({Decider.REAL, Decider.MIXED, Decider.CREDIT})
    public String model;

    private Decider decider;
    private Object[] inputs;

    /** The position of one thread in the workload, from the same offset as the harness's threads. */
    @State(Scope.Thread)
    public static class Cursor {
        int next;

        @Setup(Level.Trial)
        public void start(ThreadParams thread) {
            next = (thread.getThreadIndex() * 997) & (ModeFixtures.WORKLOAD_SIZE - 1);
        }
    }

    @Setup(Level.Trial)
    public void setUp() {
        var fixture = ModeFixtures.fixture(model);
        decider = fixture.decider(mode);
        var rows = fixture.workload().rows();
        inputs = new Object[rows.size()];
        for (int i = 0; i < inputs.length; i++) {
            inputs[i] = decider.prepare(rows.get(i));
            var answer = decider.answer(decider.evaluate(inputs[i]));
            if (!answer.equals(fixture.answers().get(i))) {
                throw new IllegalStateException("The %s mode disagrees with runtime loading on input %d of %s: %s, not %s"
                        .formatted(mode, i, model, answer, fixture.answers().get(i)));
            }
        }
    }

    @Benchmark
    public Object evaluate(Cursor cursor) {
        var input = inputs[cursor.next];
        cursor.next = (cursor.next + 1) & (ModeFixtures.WORKLOAD_SIZE - 1);
        return decider.evaluate(input);
    }
}
