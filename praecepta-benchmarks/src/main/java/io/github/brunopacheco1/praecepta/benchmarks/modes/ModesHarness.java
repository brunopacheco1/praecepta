/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.benchmarks.modes;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Times Praecepta in one mode on one model, in a plain {@code main}, so that the same code runs on the JVM and in a
 * GraalVM native image, where JMH cannot run (#222). {@code run-benchmarks.sh} (the {@code modes} suite) starts it
 * once per measurement, in a fresh process:
 *
 * <pre>
 * java -jar modes.jar &lt;runtime|generated&gt; &lt;model&gt; &lt;fixtures&gt; [--first] [--warmup-seconds S] [--decisions N]
 * praecepta-modes native &lt;model&gt; &lt;fixtures&gt; [...]
 * </pre>
 *
 * <ol>
 * <li>It notes the time {@code main} starts, reads the first input, builds the decision in the mode (reading the DMN
 * document in the runtime mode, loading the generated class in the others), evaluates it, and notes the time of the
 * answer. The script notes when it started the process, so it has the time from process start to the first answer.
 * The answer is then checked. With {@code --first}, the harness stops there.</li>
 * <li>Otherwise it reads the whole workload ({@code <model>.inputs}), prepares every input in the mode (maps or
 * records), and checks every answer against {@code <model>.answers}, which runtime loading gave
 * ({@code ModeFixtures}); a disagreement stops it.</li>
 * <li>It warms up for {@code S} seconds (default 10), cycling through the workload.</li>
 * <li>It times {@code N} decisions (default 10,000,000) in one loop, for the mean, with no clock read per decision,
 * as JMH's average time mode does; then {@code N} more, each timed on its own, for the percentiles, as JMH's sample
 * mode does. Those include the cost of reading the clock, which it prints ({@code timer_ns}).</li>
 * </ol>
 *
 * <p>It prints one line, {@code result} and then {@code key=value} pairs: the times as microseconds since the epoch
 * ({@code main_us}, {@code answer_us}), latencies in nanoseconds, and the peak resident memory ({@code rss_kb}) where
 * {@code /proc/self/status} has it (Linux); elsewhere the script measures it.
 */
public final class ModesHarness {

    /** Results the decisions are stored into, so that no compiler can drop a decision as unused. */
    private static final Object[] SINK = new Object[1024];
    private static final String FIRST = "--first";

    private ModesHarness() {
    }

    public static void main(String[] args) throws IOException {
        long mainMicros = micros(Instant.now());
        if (args.length < 3) {
            System.err.println("Usage: ModesHarness <runtime|generated|native> <real|mixed-1000|credit> <fixtures directory> "
                    + "[--first] [--warmup-seconds S] [--decisions N]");
            System.exit(2);
        }
        var mode = args[0];
        var model = args[1];
        var fixtures = Path.of(args[2]);
        var options = List.of(args).subList(3, args.length);
        checkMode(mode);
        var inputs = fixtures.resolve(model + ".inputs");
        Supplier<InputStream> dmn = () -> open(fixtures.resolve(model + ".dmn"));

        // the first decision, timed from process start (by the script) to the answer
        var first = ModeWorkload.readFirst(inputs);
        var decider = Decider.create(mode, model, first.columns(), first.types(), dmn);
        var firstResult = decider.evaluate(decider.prepare(first.rows().getFirst()));
        long answerMicros = micros(Instant.now());
        var answers = Files.readAllLines(fixtures.resolve(model + ".answers"), StandardCharsets.UTF_8);
        check(mode, model, 0, decider.answer(firstResult), answers.getFirst());

        var result = new StringBuilder("result mode=%s model=%s main_us=%d answer_us=%d".formatted(mode, model, mainMicros, answerMicros));
        if (!options.contains(FIRST)) {
            result.append(steadyState(mode, model, decider, ModeWorkload.read(inputs), answers,
                    doubleOption(options, "--warmup-seconds", "10"), longOption(options, "--decisions", "10000000")));
        }
        result.append(" rss_kb=").append(peakRssKb());
        System.out.println(result);
    }

    /** Refuses to label generated classes on the JVM as native, or the other way round. */
    private static void checkMode(String mode) {
        boolean inImage = System.getProperty("org.graalvm.nativeimage.imagecode") != null;
        if (inImage != mode.equals(Decider.NATIVE)) {
            throw new IllegalArgumentException(inImage ? "This native image runs the native mode only, not " + mode
                    : "The native mode runs in the native image (praecepta-modes), not on the JVM");
        }
    }

    private static String steadyState(String mode, String model, Decider decider, ModeWorkload workload, List<String> answers,
                                      double warmupSeconds, long decisions) {
        // inputs prepared before timing, as an application holding requests would have them; the count a power of 2
        int size = Integer.highestOneBit(workload.rows().size());
        var prepared = new Object[size];
        for (int i = 0; i < size; i++) {
            prepared[i] = decider.prepare(workload.rows().get(i));
            check(mode, model, i, decider.answer(decider.evaluate(prepared[i])), answers.get(i));
        }
        int mask = size - 1;

        long warmupEnd = System.nanoTime() + (long) (warmupSeconds * 1e9);
        long warmedUp = 0;
        while (System.nanoTime() < warmupEnd) {
            for (int i = 0; i < 1024; i++) {
                SINK[i] = decider.evaluate(prepared[(int) (warmedUp++ & mask)]);
            }
        }

        long start = System.nanoTime();
        for (long i = 0; i < decisions; i++) {
            SINK[(int) (i & 1023)] = decider.evaluate(prepared[(int) (i & mask)]);
        }
        double mean = (System.nanoTime() - start) / (double) decisions;

        var histogram = new LatencyHistogram();
        for (long i = 0; i < decisions; i++) {
            var input = prepared[(int) (i & mask)];
            long before = System.nanoTime();
            var output = decider.evaluate(input);
            histogram.record(System.nanoTime() - before);
            SINK[(int) (i & 1023)] = output;
        }
        return String.format(Locale.ROOT, " warmup_s=%s warmup_decisions=%d decisions=%d mean_ns=%.1f p50_ns=%.0f p90_ns=%.0f p99_ns=%.0f"
                        + " p999_ns=%.0f max_ns=%d timer_ns=%.1f",
                warmupSeconds, warmedUp, decisions, mean, histogram.percentile(50), histogram.percentile(90), histogram.percentile(99),
                histogram.percentile(99.9), histogram.max(), timerNanos());
    }

    private static void check(String mode, String model, int index, String actual, String expected) {
        if (!actual.equals(expected)) {
            throw new IllegalStateException("The %s mode disagrees with runtime loading on input %d of %s: %s, not %s"
                    .formatted(mode, index, model, actual, expected));
        }
    }

    /** The cost of one clock read, which every timed decision of the percentiles includes. */
    private static double timerNanos() {
        int reads = 1_000_000;
        long sink = 0;
        long start = System.nanoTime();
        for (int i = 0; i < reads; i++) {
            sink += System.nanoTime();
        }
        long elapsed = System.nanoTime() - start;
        SINK[0] = sink;
        return elapsed / (double) reads;
    }

    /** The peak resident set size in kB from {@code /proc/self/status} (Linux), or {@code -}. */
    private static String peakRssKb() {
        var status = Path.of("/proc/self/status");
        if (!Files.isReadable(status)) {
            return "-";
        }
        try {
            for (var line : Files.readAllLines(status)) {
                if (line.startsWith("VmHWM:")) {
                    return line.replaceAll("\\D", "");
                }
            }
        } catch (IOException e) {
            return "-";
        }
        return "-";
    }

    private static String option(List<String> options, String name, String defaultValue) {
        int index = options.indexOf(name);
        if (index < 0) {
            return defaultValue;
        }
        if (index + 1 >= options.size()) {
            throw new IllegalArgumentException(name + " needs a value");
        }
        return options.get(index + 1);
    }

    private static double doubleOption(List<String> options, String name, String defaultValue) {
        var value = option(options, name, defaultValue);
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " takes a number, not '" + value + "'", e);
        }
    }

    private static long longOption(List<String> options, String name, String defaultValue) {
        var value = option(options, name, defaultValue);
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " takes a whole number, not '" + value + "'", e);
        }
    }

    private static InputStream open(Path file) {
        try {
            return Files.newInputStream(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static long micros(Instant instant) {
        return instant.getEpochSecond() * 1_000_000 + instant.getNano() / 1_000;
    }
}
