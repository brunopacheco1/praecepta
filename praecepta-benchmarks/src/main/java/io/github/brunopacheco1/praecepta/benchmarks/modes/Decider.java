/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.benchmarks.modes;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import io.github.brunopacheco1.praecepta.benchmarks.generated.Mixed1000;
import io.github.brunopacheco1.praecepta.benchmarks.generated.Mixed1000Input;
import io.github.brunopacheco1.praecepta.benchmarks.generated.Mixed1000Output;
import io.github.brunopacheco1.praecepta.benchmarks.generated.MonthlyLimit;
import io.github.brunopacheco1.praecepta.benchmarks.generated.MonthlyLimitInput;
import io.github.brunopacheco1.praecepta.benchmarks.generated.RealEnums;
import io.github.brunopacheco1.praecepta.benchmarks.generated.RealEnumsInput;
import io.github.brunopacheco1.praecepta.benchmarks.generated.RealEnumsOutput;
import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;

/**
 * One model in one mode, as an application calls it: {@link #prepare} turns an input's values into what the mode
 * takes (a map, or a generated record), before any timing; {@link #evaluate} is what the harness times; {@link #answer}
 * turns its result into text, to compare modes.
 *
 * <p>The modes:
 * <ul>
 * <li>{@value #RUNTIME}: the DMN document read at startup with {@code DmnReader} (a table) or
 * {@code DecisionGraph.read} (a graph), inputs as maps;</li>
 * <li>{@value #GENERATED}: the classes praecepta-maven-plugin generates, inputs as their records;</li>
 * <li>{@value #NATIVE}: the same generated classes in a GraalVM native image.</li>
 * </ul>
 * The models: {@value #REAL} (the bundled 119-rule FIRST table), {@value #MIXED} (1,000 COLLECT rules over string,
 * number and date columns) and {@value #CREDIT} (the {@code MonthlyLimit} decision of a decision requirement graph).
 */
public interface Decider {

    String RUNTIME = "runtime";
    String GENERATED = "generated";
    String NATIVE = "native";
    String REAL = "real";
    String MIXED = "mixed-1000";
    String CREDIT = "credit";

    List<String> MODES = List.of(RUNTIME, GENERATED, NATIVE);
    List<String> MODELS = List.of(REAL, MIXED, CREDIT);

    /** The graph's decision the {@value #CREDIT} model evaluates. */
    String CREDIT_DECISION = MonthlyLimit.DECISION;
    /** The output of the tables that names the matched rule. */
    String RULE_ID = "ruleId";

    /** The input the mode takes, from the values of one row of a {@link ModeWorkload}. */
    Object prepare(Object[] values);

    /** One decision, as the application would make it. */
    Object evaluate(Object input);

    /** The result as text: the matched rule ids, sorted and comma-separated, or the number to 15 significant digits. */
    String answer(Object result);

    /**
     * @param mode    {@value #RUNTIME}, {@value #GENERATED} or {@value #NATIVE} (which runs the generated classes)
     * @param model   {@value #REAL}, {@value #MIXED} or {@value #CREDIT}
     * @param columns the workload's columns, in the order of its values
     * @param types   their types
     * @param dmn     the model's DMN document, read in the runtime mode only
     */
    static Decider create(String mode, String model, List<String> columns, List<ColumnType> types, Supplier<InputStream> dmn) {
        if (!MODELS.contains(model)) {
            throw new IllegalArgumentException("Unknown model '%s': use one of %s".formatted(model, MODELS));
        }
        return switch (mode) {
            case RUNTIME -> model.equals(CREDIT) ? new RuntimeGraph(read(dmn, DecisionGraph::read), columns)
                    : new RuntimeTable(read(dmn, stream -> PraeceptaEngine.<Map<String, Object>, String>builder().table(DmnReader.read(stream))),
                            columns, types);
            case GENERATED, NATIVE -> switch (model) {
                case REAL -> new GeneratedReal(columns);
                case MIXED -> new GeneratedMixed(columns);
                default -> new GeneratedCredit(columns);
            };
            default -> throw new IllegalArgumentException("Unknown mode '%s': use one of %s".formatted(mode, MODES));
        };
    }

    private static <T> T read(Supplier<InputStream> dmn, Function<InputStream, T> reader) {
        try (var stream = dmn.get()) {
            return reader.apply(stream);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Rule ids, sorted (DMN leaves the order of COLLECT results open) and comma-separated. */
    static String ruleIds(List<String> ids) {
        return String.join(",", ids.stream().sorted().toList());
    }

    /** A number to 15 significant digits: engines may round a quotient that does not end to different lengths. */
    static String number(Object value) {
        return value == null ? "null" : ((BigDecimal) value).round(new MathContext(15)).stripTrailingZeros().toPlainString();
    }

    /** The values as a map from column to value, as an application holding a request would have them. */
    private static Map<String, Object> map(List<String> columns, Object[] values) {
        var map = new HashMap<String, Object>(columns.size() * 2);
        for (int c = 0; c < values.length; c++) {
            map.put(columns.get(c), values[c]);
        }
        return map;
    }

    /** The value of a column, by name, so that the order of the workload's columns does not matter. */
    private static Object column(List<String> columns, Object[] values, String column) {
        int index = columns.indexOf(column);
        if (index < 0) {
            throw new IllegalArgumentException("The workload has no column " + column + ": " + columns);
        }
        return values[index];
    }

    /** A decision table read from DMN at runtime, inputs as maps bound by column type. */
    final class RuntimeTable implements Decider {
        private final PraeceptaEngine<Map<String, Object>, String> engine;
        private final List<String> columns;

        RuntimeTable(PraeceptaEngine.Builder<Map<String, Object>, String> builder, List<String> columns, List<ColumnType> types) {
            this.columns = columns;
            builder.output(output -> output.values().get(RULE_ID));
            for (int c = 0; c < columns.size(); c++) {
                var column = columns.get(c);
                switch (types.get(c)) {
                    case STRING -> builder.input(column, input -> (String) input.get(column));
                    case NUMBER -> builder.numberInput(column, input -> (Number) input.get(column));
                    case DATE -> builder.dateInput(column, input -> (LocalDate) input.get(column));
                    default -> throw new IllegalArgumentException("Unsupported column type " + types.get(c));
                }
            }
            engine = builder.build();
        }

        @Override
        public Object prepare(Object[] values) {
            return map(columns, values);
        }

        @Override
        @SuppressWarnings("unchecked")
        public Object evaluate(Object input) {
            return engine.evaluate((Map<String, Object>) input);
        }

        @Override
        @SuppressWarnings("unchecked")
        public String answer(Object result) {
            return ruleIds((List<String>) result);
        }
    }

    /** A decision requirement graph read from DMN at runtime, input data as maps. */
    final class RuntimeGraph implements Decider {
        private final DecisionGraph graph;
        private final List<String> columns;

        RuntimeGraph(DecisionGraph graph, List<String> columns) {
            this.graph = graph;
            this.columns = columns;
        }

        @Override
        public Object prepare(Object[] values) {
            return map(columns, values);
        }

        @Override
        @SuppressWarnings("unchecked")
        public Object evaluate(Object input) {
            return graph.evaluate(CREDIT_DECISION, (Map<String, Object>) input);
        }

        @Override
        public String answer(Object result) {
            return number(result);
        }
    }

    /** The real table's generated class, with enums for its value lists. */
    final class GeneratedReal implements Decider {
        private final List<String> columns;
        private final Map<String, RealEnumsInput.InputA> inputA = byValue(RealEnumsInput.InputA.values(), RealEnumsInput.InputA::value);
        private final Map<String, RealEnumsInput.InputB> inputB = byValue(RealEnumsInput.InputB.values(), RealEnumsInput.InputB::value);
        private final Map<String, RealEnumsInput.InputC> inputC = byValue(RealEnumsInput.InputC.values(), RealEnumsInput.InputC::value);
        private final Map<String, RealEnumsInput.InputD> inputD = byValue(RealEnumsInput.InputD.values(), RealEnumsInput.InputD::value);
        private final Map<String, RealEnumsInput.InputE> inputE = byValue(RealEnumsInput.InputE.values(), RealEnumsInput.InputE::value);
        private final Map<String, RealEnumsInput.InputF> inputF = byValue(RealEnumsInput.InputF.values(), RealEnumsInput.InputF::value);
        private final Map<String, RealEnumsInput.InputG> inputG = byValue(RealEnumsInput.InputG.values(), RealEnumsInput.InputG::value);
        private final Map<String, RealEnumsInput.InputH> inputH = byValue(RealEnumsInput.InputH.values(), RealEnumsInput.InputH::value);
        private final Map<String, RealEnumsInput.InputI> inputI = byValue(RealEnumsInput.InputI.values(), RealEnumsInput.InputI::value);
        private final Map<String, RealEnumsInput.InputJ> inputJ = byValue(RealEnumsInput.InputJ.values(), RealEnumsInput.InputJ::value);
        private final Map<String, RealEnumsInput.InputK> inputK = byValue(RealEnumsInput.InputK.values(), RealEnumsInput.InputK::value);
        private final Map<String, RealEnumsInput.InputL> inputL = byValue(RealEnumsInput.InputL.values(), RealEnumsInput.InputL::value);
        private final Map<String, RealEnumsInput.InputM> inputM = byValue(RealEnumsInput.InputM.values(), RealEnumsInput.InputM::value);

        GeneratedReal(List<String> columns) {
            this.columns = columns;
        }

        @Override
        public Object prepare(Object[] values) {
            return new RealEnumsInput(
                    constant(inputA, values, "inputA"), constant(inputB, values, "inputB"), constant(inputC, values, "inputC"),
                    constant(inputD, values, "inputD"), constant(inputE, values, "inputE"), constant(inputF, values, "inputF"),
                    constant(inputG, values, "inputG"), constant(inputH, values, "inputH"), constant(inputI, values, "inputI"),
                    constant(inputJ, values, "inputJ"), constant(inputK, values, "inputK"), constant(inputL, values, "inputL"),
                    constant(inputM, values, "inputM"));
        }

        @Override
        public Object evaluate(Object input) {
            return RealEnums.evaluate((RealEnumsInput) input);
        }

        @Override
        @SuppressWarnings("unchecked")
        public String answer(Object result) {
            return ((Optional<RealEnumsOutput>) result).map(RealEnumsOutput::ruleId).orElse("");
        }

        /** The enum constant of a column's value; by {@code value()}, so that no reflection is needed in a native image. */
        private <E> E constant(Map<String, E> constants, Object[] values, String column) {
            var value = (String) column(columns, values, column);
            if (value == null) {
                return null;
            }
            var constant = constants.get(value);
            if (constant == null) {
                throw new IllegalArgumentException("No constant of " + column + " for " + value);
            }
            return constant;
        }

        private static <E> Map<String, E> byValue(E[] constants, Function<E, String> value) {
            return Arrays.stream(constants).collect(Collectors.toMap(value, constant -> constant));
        }
    }

    /** The mixed table's generated class. */
    final class GeneratedMixed implements Decider {
        private final List<String> columns;

        GeneratedMixed(List<String> columns) {
            this.columns = columns;
        }

        @Override
        public Object prepare(Object[] values) {
            return new Mixed1000Input(
                    (String) column(columns, values, "s0"), (BigDecimal) column(columns, values, "n0"), (LocalDate) column(columns, values, "d0"),
                    (String) column(columns, values, "s1"), (BigDecimal) column(columns, values, "n1"), (LocalDate) column(columns, values, "d1"),
                    (String) column(columns, values, "s2"), (BigDecimal) column(columns, values, "n2"), (LocalDate) column(columns, values, "d2"));
        }

        @Override
        public Object evaluate(Object input) {
            return Mixed1000.evaluate((Mixed1000Input) input);
        }

        @Override
        @SuppressWarnings("unchecked")
        public String answer(Object result) {
            return ruleIds(((List<Mixed1000Output>) result).stream().map(Mixed1000Output::ruleId).toList());
        }
    }

    /** The graph's generated class of the {@code MonthlyLimit} decision. */
    final class GeneratedCredit implements Decider {
        private final List<String> columns;

        GeneratedCredit(List<String> columns) {
            this.columns = columns;
        }

        @Override
        public Object prepare(Object[] values) {
            return new MonthlyLimitInput((BigDecimal) column(columns, values, "Age"), (BigDecimal) column(columns, values, "Income"));
        }

        @Override
        public Object evaluate(Object input) {
            return MonthlyLimit.evaluate((MonthlyLimitInput) input);
        }

        @Override
        public String answer(Object result) {
            return number(result);
        }
    }
}
