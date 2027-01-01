/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import static io.github.brunopacheco1.praecepta.camunda7.DmnXml.child;
import static io.github.brunopacheco1.praecepta.camunda7.DmnXml.children;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;

import org.jspecify.annotations.Nullable;
import org.w3c.dom.Element;

/**
 * The outputs each decision of a model finds under the names it reads. To evaluate a decision, Camunda 7 evaluates those it
 * requires, directly or not, each after those it requires itself, and adds the outputs of each to the variables it was given:
 * a name is that of the output given last. So what a decision finds may depend on which decision is asked for.
 */
final class GivenOutputs {

    /**
     * What Camunda 7 gives under a name.
     *
     * @param decision  the decision evaluated last that has an output of the name
     * @param decisions how many may give it: a table that no rule matches gives none, a literal expression always gives one
     */
    record Output(Element decision, int decisions) {
    }

    private record Read(Element decision, String name) {
    }

    private final Budget budget;
    private final Requirements requirements;
    private final Map<Element, List<String>> outputs = new HashMap<>();
    /** The names a decision reads that some decision has an output of. */
    private final Map<Element, List<String>> reads = new HashMap<>();
    private final Map<Read, Output> own = new HashMap<>();
    private final Map<Read, Element> others = new HashMap<>();

    /**
     * @param decisions all of the model's
     * @param reads     the names a decision reads
     */
    GivenOutputs(List<Element> decisions, Map<Element, ? extends Map<String, ?>> reads, Requirements requirements, Budget budget) {
        this.budget = budget;
        this.requirements = requirements;
        decisions.forEach(decision -> outputs.put(decision, names(decision)));
        var given = new HashSet<String>();
        outputs.values().forEach(given::addAll);
        decisions.forEach(decision -> this.reads.put(decision,
                reads.containsKey(decision) ? reads.get(decision).keySet().stream().filter(given::contains).toList() : List.of()));
        for (var asked : decisions) {
            if (!names(this.reads, asked).isEmpty()) {
                evaluate(asked, (read, output) -> {
                    if (read.decision() == asked) {
                        own.put(read, output);
                    }
                });
            }
        }
        for (var asked : decisions) {
            // one that requires a single decision has each find what it finds when that one is asked for
            if (requirements.requiredDecisions(asked).size() > 1) {
                evaluate(asked, (read, output) -> {
                    if (!output.equals(own.get(read))) {
                        others.putIfAbsent(read, output.decision());
                    }
                });
            }
        }
    }

    /** The names Camunda 7 gives a decision's value: its table's outputs', or its literal expression's variable's. */
    static List<String> names(Element decision) {
        var table = child(decision, "decisionTable");
        return children(table == null ? decision : table, table == null ? "variable" : "output").stream()
                .map(output -> output.getAttribute("name").strip()).filter(name -> !name.isEmpty()).toList();
    }

    private static Collection<String> names(Map<Element, List<String>> names, Element decision) {
        return Objects.requireNonNull(names.get(decision));
    }

    /** What a decision finds under a name when it is itself asked for; null if that is a variable, or nothing. */
    @Nullable Output toItself(Element decision, String name) {
        return own.get(new Read(decision, name));
    }

    /** A decision whose output a decision finds only when another is asked for, which requires both; null if there is none. */
    @Nullable Element byAnother(Element decision, String name) {
        return others.get(new Read(decision, name));
    }

    /** @param found what to do with each output that a decision evaluated for one finds under a name it reads */
    private void evaluate(Element asked, BiConsumer<Read, Output> found) {
        var given = new HashMap<String, Output>();
        for (var decision : requirements.inOrder(List.of(asked))) {
            var read = names(reads, decision);
            var gives = names(outputs, decision);
            budget.spend(read.size() + gives.size());
            for (var name : read) {
                var output = given.get(name);
                if (output != null) {
                    found.accept(new Read(decision, name), output);
                }
            }
            boolean always = child(decision, "decisionTable") == null;
            for (var name : gives) {
                given.compute(name, (one, before) -> new Output(decision, always || before == null ? 1 : before.decisions() + 1));
            }
        }
    }
}
