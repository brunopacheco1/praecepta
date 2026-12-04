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

import io.github.brunopacheco1.praecepta.benchmarks.modes.Decider;

/**
 * The JVM modes of the modes harness ({@link io.github.brunopacheco1.praecepta.benchmarks.modes.ModesHarness}) under
 * JMH: the same deciders, models, workloads and answers ({@link ModeFixtures}), so that the harness's steady-state
 * latency can be checked against JMH's. The native mode has no JMH counterpart: JMH does not run in a native image.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(1) // the JVM's default heap, as the harness runs with
public class ModesBenchmark {

    @Param({Decider.RUNTIME, Decider.GENERATED})
    public String mode;

    @Param({Decider.REAL, Decider.MIXED, Decider.CREDIT})
    public String model;

    private Decider decider;
    private Object[] inputs;
    private int cursor;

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
    public Object evaluate() {
        var input = inputs[cursor];
        cursor = (cursor + 1) & (ModeFixtures.WORKLOAD_SIZE - 1);
        return decider.evaluate(input);
    }
}
