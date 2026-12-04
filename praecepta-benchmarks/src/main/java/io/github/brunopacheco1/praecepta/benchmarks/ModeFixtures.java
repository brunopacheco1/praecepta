/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.benchmarks;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import io.github.brunopacheco1.praecepta.benchmarks.modes.Decider;
import io.github.brunopacheco1.praecepta.benchmarks.modes.ModeWorkload;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnWriter;

/**
 * Writes what the modes harness ({@link io.github.brunopacheco1.praecepta.benchmarks.modes.ModesHarness}) reads, for
 * each model: its DMN document ({@code <model>.dmn}, which the runtime mode reads), its workload
 * ({@code <model>.inputs}) and the answers runtime loading gives on it ({@code <model>.answers}, one per line), which
 * every mode is checked against. Before writing the answers, it checks runtime loading against Praecepta built
 * straight from the rules (the tables) or against the model's answers computed in plain Java (the graph).
 *
 * <pre>
 * java -cp benchmarks.jar io.github.brunopacheco1.praecepta.benchmarks.ModeFixtures &lt;directory&gt; [model...]
 * java -cp benchmarks.jar io.github.brunopacheco1.praecepta.benchmarks.ModeFixtures csv src/main/rules/mixed-1000.csv
 * </pre>
 *
 * The second form rewrites the CSV the Maven plugin compiles into the {@code Mixed1000} class: the
 * {@code mixed-1000} table, as {@link Table} generates it.
 */
public final class ModeFixtures {

    /** The workload of every model: as many inputs as the JMH benchmarks take, from the same seed. */
    static final int WORKLOAD_SIZE = 4096;
    private static final long SEED = 7;

    private ModeFixtures() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 2 && args[0].equals("csv")) {
            Files.write(Path.of(args[1]), csv(Table.named(Decider.MIXED)));
            return;
        }
        var directory = Path.of(args.length > 0 ? args[0] : "modes-fixtures");
        var models = args.length > 1 ? List.of(args).subList(1, args.length) : Decider.MODELS;
        Files.createDirectories(directory);
        for (var model : models) {
            var fixture = fixture(model);
            Files.writeString(directory.resolve(model + ".dmn"), fixture.dmn());
            Files.write(directory.resolve(model + ".inputs"), fixture.workload().lines());
            Files.write(directory.resolve(model + ".answers"), fixture.answers());
        }
    }

    /**
     * A model's DMN document, workload and answers.
     *
     * @param answers the answer of runtime loading to each input, as {@link Decider#answer} writes it
     */
    public record Fixture(String model, String dmn, ModeWorkload workload, List<String> answers) {

        /** The model in a mode, on this DMN document. */
        public Decider decider(String mode) {
            return Decider.create(mode, model, workload.columns(), workload.types(),
                    () -> new ByteArrayInputStream(dmn.getBytes(StandardCharsets.UTF_8)));
        }
    }

    /** The fixture of a model, its answers checked as the class comment says. */
    public static Fixture fixture(String model) {
        if (model.equals(Decider.CREDIT)) {
            var inputs = GraphContender.workload(WORKLOAD_SIZE, SEED);
            var workload = ModeWorkload.of(List.of(GraphContender.AGE, GraphContender.INCOME), List.of(ColumnType.NUMBER, ColumnType.NUMBER),
                    inputs);
            var expected = inputs.stream().map(input -> Decider.number(GraphContender.expected(input))).toList();
            return answered(model, GraphContender.model(), workload, expected);
        }
        var table = Table.named(model);
        var inputs = Workload.generate(table, WORKLOAD_SIZE, SEED);
        var workload = ModeWorkload.of(table.inputs(), table.types(), inputs);
        var reference = Contender.reference(table);
        var expected = inputs.stream().map(input -> Decider.ruleIds(reference.evaluate(input))).toList();
        return answered(model, DmnWriter.write(table.decisionTable()), workload, expected);
    }

    /** The fixture with the answers of runtime loading, which must be the expected ones. */
    private static Fixture answered(String model, String dmn, ModeWorkload workload, List<String> expected) {
        var runtime = new Fixture(model, dmn, workload, List.of()).decider(Decider.RUNTIME);
        var answers = new ArrayList<String>(expected.size());
        for (int i = 0; i < expected.size(); i++) {
            var answer = runtime.answer(runtime.evaluate(runtime.prepare(workload.rows().get(i))));
            if (!answer.equals(expected.get(i))) {
                throw new IllegalStateException("Runtime loading of %s gives %s on input %d, not %s".formatted(model, answer, i, expected.get(i)));
            }
            answers.add(answer);
        }
        return new Fixture(model, dmn, workload, List.copyOf(answers));
    }

    /** The table as the CSV praecepta-maven-plugin reads: a header, then a rule per line, {@code -} for any value. */
    static List<String> csv(Table table) {
        var lines = new ArrayList<String>();
        var header = new ArrayList<>(table.inputs());
        header.addAll(table.outputs());
        lines.add(String.join(";", header));
        for (var rule : table.rules()) {
            var cells = new ArrayList<String>();
            for (var column : table.inputs()) {
                var cell = rule.input().values().get(column);
                cells.add(cell == null ? "-" : cell);
            }
            for (var column : table.outputs()) {
                cells.add(rule.output().values().get(column));
            }
            lines.add(String.join(";", cells));
        }
        return lines;
    }
}
