/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.IntFunction;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum;
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;

/**
 * Whether rules give the same outputs, as the ANY hit policy asks of those that match, when an input is evaluated
 * ({@link #compared}) and in the static analysis ({@link #analysed}). An output a column type holds is compared by its text,
 * a number's by value ({@link OutputText#comparable}). One that no column type holds (a list, a context, or a value of any
 * type) is compared by its value, as FEEL's {@code =} compares values: {@code [1.0]} is {@code [1]}, a context's entries
 * have no order, and the string {@code "10"} is not the number 10 (docs/DMN-CONFORMANCE.md, case 47).
 *
 * @param numeric the outputs that hold numbers ({@link ComputedOutputs#numericOutputs})
 * @param byValue the outputs compared by value, each with the type its text is of, where a rule gives one
 */
record SameOutputs(Set<String> numeric, Map<String, ColumnType> byValue) {

    /** A rule's outputs, as they are compared: the entries of those compared by value, and the others. */
    record Compared(PraeceptaOutput others, Map<String, Entry> entries) {

        boolean sameAs(Compared other) {
            return others.equals(other.others) && entries.entrySet().stream().allMatch(entry -> entry.getValue()
                    .sameAs(Objects.requireNonNull(other.entries.get(entry.getKey()), "every rule has an entry for each output")));
        }
    }

    /**
     * An output compared by value. Entries written alike are the same whatever they give, as they read the same inputs: the
     * functions two entries define, too, though FEEL's {@code =} tells them apart, as each has a scope of its own.
     *
     * @param written how it is {@linkplain ComputedOutputs.Computed#written() written}; null for a literal
     * @param known   whether its value is known: always when an input is evaluated, and in the analysis if it reads none
     */
    private record Entry(@Nullable Object written, boolean known, @Nullable Object value) {

        boolean sameAs(Entry other) {
            return written != null && written.equals(other.written) || known && other.known && FeelExpression.areEqual(value, other.value);
        }
    }

    /** The outputs of a matching rule that reads no input. */
    Compared compared(PraeceptaOutput output) {
        return new Compared(others(OutputText.comparable(output, numeric)), literals(output));
    }

    /** The outputs of a matching rule that reads inputs, computed. */
    Compared compared(ComputedOutputs.Output output) {
        var texts = OutputText.comparable(new PraeceptaOutput(output.texts(byValue.keySet())), numeric);
        if (byValue.isEmpty()) {
            return new Compared(texts, Map.of());
        }
        var entries = literals(output.outputs.literals);
        var values = output.values();
        for (var computed : output.outputs.computed) {
            if (byValue.containsKey(computed.output())) {
                entries.put(computed.output(), new Entry(computed.written(), true, values.get(computed.output())));
            }
        }
        return new Compared(others(texts), entries);
    }

    /**
     * For the analysis, whether two rules, by their indexes, give the same outputs whatever the input, as far as the table
     * tells: entries compared by value are the same where they are written alike, or read no input and give equal values.
     *
     * @param computed by rule, its outputs that are names or expressions; null for a rule that has none
     */
    BiPredicate<Integer, Integer> analysed(List<Praeceptum> rules, @Nullable ComputedOutputs[] computed) {
        var compared = new @Nullable Compared[rules.size()]; // each worked out once, when first asked for
        IntFunction<Compared> analysed = rule -> {
            var outputs = compared[rule];
            if (outputs == null) {
                outputs = analysed(rules.get(rule).output(), computed[rule]);
                compared[rule] = outputs;
            }
            return outputs;
        };
        return (first, second) -> analysed.apply(first).sameAs(analysed.apply(second));
    }

    private Compared analysed(PraeceptaOutput output, @Nullable ComputedOutputs computed) {
        var outputs = compared(output);
        if (computed != null && !byValue.isEmpty()) {
            for (var part : computed.computed) {
                if (byValue.containsKey(part.output())) {
                    var expression = part.expression();
                    outputs.entries.put(part.output(), expression != null && expression.names().isEmpty()
                            ? new Entry(part.written(), true, ComputedOutputs.bound(expression.evaluate(name -> null), part, null))
                            : new Entry(part.written(), false, null));
                }
            }
        }
        return outputs;
    }

    /** The entries of the outputs compared by value, those the rule computes as if they were null. */
    private Map<String, Entry> literals(PraeceptaOutput output) {
        var entries = new HashMap<String, Entry>();
        byValue.forEach((name, type) -> entries.put(name, new Entry(null, true, GraphValues.outputValue(output.values().get(name), type))));
        return entries;
    }

    /** The outputs but for those compared by value. */
    private PraeceptaOutput others(PraeceptaOutput output) {
        if (byValue.isEmpty()) {
            return output;
        }
        var values = new HashMap<String, @Nullable String>(output.values());
        var references = new HashMap<>(output.references());
        var expressions = new HashMap<>(output.expressions());
        List.of(values, references, expressions).forEach(part -> part.keySet().removeAll(byValue.keySet()));
        return new PraeceptaOutput(values, references, expressions);
    }
}
