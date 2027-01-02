/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.beans;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * The output values of a rule, keyed by output column name. An {@code OutputStrategy} converts them
 * to the engine's output type.
 *
 * <p>An output may instead name an input column, as a DMN output entry {@code a} returns the input
 * {@code a}, or compute its value with a FEEL expression, as in {@code Symptom + " is listed"} (see
 * {@code FeelExpression}). The engine fills such outputs in from each evaluated input, with the text
 * of the input's value or of the expression's ({@code null} if it is missing), so the
 * {@code OutputStrategy} only ever sees {@link #values}.
 *
 * @param values      the output values by column name; null for a missing value
 * @param references  the outputs that name an input: output column name to input column name
 * @param expressions the outputs that are expressions: output column name to the expression, as written
 */
public record PraeceptaOutput(Map<String, @Nullable String> values, Map<String, String> references, Map<String, String> expressions) {

    // an explicit canonical constructor: javac drops a type argument's @Nullable from a compact one's parameters
    public PraeceptaOutput(Map<String, @Nullable String> values, Map<String, String> references, Map<String, String> expressions) {
        this.values = values;
        this.references = Map.copyOf(references);
        this.expressions = Map.copyOf(expressions);
    }

    /** Outputs that are values or name inputs, with no expression. */
    public PraeceptaOutput(Map<String, @Nullable String> values, Map<String, String> references) {
        this(values, references, Map.of());
    }

    /** Outputs that are all values, naming no input. */
    public PraeceptaOutput(Map<String, @Nullable String> values) {
        this(values, Map.of());
    }

    /**
     * The {@link #expressions} in the order of a table's columns, as what reads an input first gives the input its type;
     * the map itself has none, and not even the same in two runs of Java.
     *
     * @param columns the output columns, in table order; the expressions of other outputs come last
     */
    public Map<String, String> expressions(Collection<String> columns) {
        var ordered = new LinkedHashMap<String, String>();
        for (var column : columns) {
            var expression = expressions.get(column);
            if (expression != null) {
                ordered.put(column, expression);
            }
        }
        expressions.forEach(ordered::putIfAbsent);
        return ordered;
    }

    /** Whether some output names an input or is an expression, so it is only known once an input is evaluated. */
    public boolean readsInputs() {
        return !references.isEmpty() || !expressions.isEmpty();
    }
}
