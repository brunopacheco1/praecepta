/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.realfiles;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidInputException;

/**
 * What Praecepta gives for an input whose result on Camunda is known.
 *
 * @param outcome whether they agree, or why not
 * @param given   Praecepta's result; null if it rejects the input
 */
record Comparison(String outcome, Object given) {

    static final String DIFFERENT = "different";

    /** @param expected Camunda's result, as {@link Values#comparable} gives it */
    static Comparison of(Object expected, DecisionGraph graph, String decision, Map<String, Object> input, List<String> outputs) {
        Object given;
        try {
            given = Values.comparable(rows(graph.evaluate(decision, input), outputs));
        } catch (InvalidInputException e) {
            return new Comparison(String.valueOf(e.getMessage()).contains("is not one of") ? "value outside the input values"
                    : "other rejected input", null);
        }
        if (expected.equals(given)) {
            return new Comparison("same", given);
        }
        return new Comparison(Values.withSeconds(expected).equals(Values.withSeconds(given)) ? "same but for a time's text" : DIFFERENT, given);
    }

    /** A table's value as Camunda gives it: a context per matching rule. */
    private static List<?> rows(Object value, List<String> outputs) {
        var results = value == null ? List.of() : value instanceof List<?> list ? list : List.of(value);
        return outputs.size() > 1 ? results : results.stream().map(result -> Collections.singletonMap(outputs.getFirst(), result)).toList();
    }
}
