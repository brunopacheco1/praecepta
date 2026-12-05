/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import io.github.brunopacheco1.praecepta.engine.beans.AggregationOperator;
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum;
import io.github.brunopacheco1.praecepta.engine.exceptions.HitPolicyViolationException;

/**
 * {@link PraeceptaEngine#evaluateOne}: the one output of a single-hit policy or an aggregation, without the list
 * {@link PraeceptaEngine#evaluate} gives (#208); null when no rule matches and there is no default output.
 */
class EvaluateOneTest {

    record Order(String country, String segment) {
    }

    record Discount(String grade, int percent) {
    }

    //            country  segment  → grade  percent
    // rule 10:   PT       -          A       10
    // rule 20:   PT,ES    SMB        B        5
    // rule 30:   -        SMB        A        1
    private static final List<Praeceptum> RULES = List.of(
            rule(10, "PT", null, "A", "10"),
            rule(20, "PT,ES", "SMB", "B", "5"),
            rule(30, null, "SMB", "A", "1"));

    private static final Order PT_SMB = new Order("PT", "SMB");     // rules 10, 20, 30
    private static final Order ES_SMB = new Order("ES", "SMB");     // rules 20, 30
    private static final Order PT_CORP = new Order("PT", "CORP");   // rule 10
    private static final Order FR_CORP = new Order("FR", "CORP");   // none
    private static final Order MISSING_SMB = new Order(null, "SMB"); // rule 30

    private static final List<Order> ORDERS = List.of(PT_SMB, ES_SMB, PT_CORP, FR_CORP, MISSING_SMB);

    @Test
    void first_gives_the_first_matching_rule_or_null() {
        var engine = engine(HitPolicy.FIRST).build();
        assertThat(engine.evaluateOne(PT_SMB)).isEqualTo(new Discount("A", 10));
        assertThat(engine.evaluateOne(ES_SMB)).isEqualTo(new Discount("B", 5));
        assertThat(engine.evaluateOne(FR_CORP)).isNull();
    }

    @Test
    void priority_gives_the_highest_priority_rule_or_null() {
        var engine = engine(HitPolicy.PRIORITY).build();
        assertThat(engine.evaluateOne(PT_SMB)).isEqualTo(new Discount("B", 5));
        assertThat(engine.evaluateOne(MISSING_SMB)).isEqualTo(new Discount("A", 1));
        assertThat(engine.evaluateOne(FR_CORP)).isNull();
    }

    @Test
    void unique_gives_the_only_match_or_null_and_rejects_overlaps() {
        var engine = engine(HitPolicy.UNIQUE).build();
        assertThat(engine.evaluateOne(PT_CORP)).isEqualTo(new Discount("A", 10));
        assertThat(engine.evaluateOne(FR_CORP)).isNull();
        assertThatThrownBy(() -> engine.evaluateOne(ES_SMB))
                .isInstanceOfSatisfying(HitPolicyViolationException.class, e -> assertThat(e.getRuleIds()).containsExactly(20, 30));
    }

    @Test
    void any_gives_the_agreed_output_or_null_and_rejects_disagreement() {
        var gradeOnly = RULES.stream()
                .map(r -> new Praeceptum(r.priority(), r.input(),
                        new PraeceptaOutput(Map.of("grade", r.output().values().get("grade"), "percent", "0"))))
                .toList();
        var engine = engine(HitPolicy.ANY).rules(gradeOnly).build();
        assertThat(engine.evaluateOne(MISSING_SMB)).isEqualTo(new Discount("A", 0));
        assertThat(engine.evaluateOne(FR_CORP)).isNull();
        assertThatThrownBy(() -> engine.evaluateOne(ES_SMB)).isInstanceOf(HitPolicyViolationException.class); // B vs A
    }

    @ParameterizedTest
    @EnumSource(names = {"RULE_ORDER", "OUTPUT_ORDER", "COLLECT"})
    void a_multi_hit_policy_without_aggregation_is_rejected_whatever_the_input(HitPolicy policy) {
        var engine = engine(policy).build();
        assertThatThrownBy(() -> engine.evaluateOne(PT_CORP)) // one rule matches, but the table gives a list
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(policy.toString())
                .hasMessageContaining("evaluate");
        assertThatThrownBy(() -> engine.evaluateOne(FR_CORP)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void an_aggregation_gives_its_one_output() {
        assertThat(aggregating(AggregationOperator.SUM).evaluateOne(PT_SMB)).isEqualTo(new Discount("*", 16));
        assertThat(aggregating(AggregationOperator.MIN).evaluateOne(PT_SMB)).isEqualTo(new Discount("A", 1));
        assertThat(aggregating(AggregationOperator.MAX).evaluateOne(PT_SMB)).isEqualTo(new Discount("A", 10));
        assertThat(aggregating(AggregationOperator.COUNT).evaluateOne(ES_SMB)).isEqualTo(new Discount("#", 2));
    }

    /** DMN 1.5, 10.3.2.10, step 2: with no match and no default output the result is null, before any aggregation. */
    @ParameterizedTest
    @EnumSource(AggregationOperator.class)
    void every_aggregation_gives_null_when_no_rule_matches(AggregationOperator aggregation) {
        assertThat(aggregating(aggregation).evaluateOne(FR_CORP)).isNull();
    }

    @ParameterizedTest
    @EnumSource(names = {"FIRST", "UNIQUE", "ANY", "PRIORITY", "COLLECT"})
    void no_match_gives_the_default_output_if_there_is_one(HitPolicy policy) {
        var builder = engine(policy)
                .defaultOutput(new PraeceptaOutput(Map.of("grade", "Z", "percent", "0")));
        if (policy == HitPolicy.COLLECT) {
            builder.aggregation(AggregationOperator.COUNT);
        }
        assertThat(builder.build().evaluateOne(FR_CORP)).isEqualTo(new Discount("Z", 0));
    }

    @Test
    void an_output_that_names_an_input_is_computed() {
        // country → where: rule 1 "PT" gives "home", rule 2 any other gives the country
        var engine = PraeceptaEngine.<Order, Map<String, String>>builder()
                .hitPolicy(HitPolicy.FIRST)
                .input("country", Order::country)
                .output(PraeceptaOutput::values)
                .rules(List.of(
                        new Praeceptum(1, new PraeceptaInput(Map.of("country", "\"PT\"")), new PraeceptaOutput(Map.of("where", "home"))),
                        new Praeceptum(2, new PraeceptaInput(Map.of()), new PraeceptaOutput(Map.of(), Map.of("where", "country")))))
                .build();
        assertThat(engine.evaluateOne(PT_SMB)).isEqualTo(Map.of("where", "home"));
        assertThat(engine.evaluateOne(ES_SMB)).isEqualTo(Map.of("where", "ES"));
    }

    @ParameterizedTest
    @EnumSource(names = {"FIRST", "UNIQUE", "PRIORITY"})
    void it_gives_what_evaluate_gives_in_a_list(HitPolicy policy) {
        var engine = engine(policy).build();
        for (var order : ORDERS) {
            if (policy == HitPolicy.UNIQUE && (order == PT_SMB || order == ES_SMB)) {
                continue; // overlapping rules, which UNIQUE rejects either way
            }
            var outputs = engine.evaluate(order);
            assertThat(engine.evaluateOne(order)).as("%s", order).isEqualTo(outputs.isEmpty() ? null : outputs.getFirst());
        }
    }

    // ---- fixtures ------------------------------------------------------------------------------

    private static PraeceptaEngine<Order, Discount> aggregating(AggregationOperator aggregation) {
        return engine(HitPolicy.COLLECT).aggregation(aggregation).build();
    }

    /** An engine of {@link #RULES}; one of a priority policy takes grade B before A, and Z, a default output, last. */
    private static PraeceptaEngine.Builder<Order, Discount> engine(HitPolicy policy) {
        var builder = PraeceptaEngine.<Order, Discount>builder();
        if (policy == HitPolicy.PRIORITY || policy == HitPolicy.OUTPUT_ORDER) {
            builder.outputPriority("grade", List.of("B", "A", "Z"));
        }
        return builder
                .hitPolicy(policy)
                .input("country", Order::country)
                .input("segment", Order::segment)
                .logValidationReport(false)
                .output(new OutputStrategy<>() {
                    @Override
                    public Discount transform(PraeceptaOutput output) {
                        return new Discount(output.values().get("grade"), percent(output.values().get("percent")));
                    }

                    @Override
                    public Discount sum(Discount a, Discount b) {
                        return new Discount("*", a.percent() + b.percent());
                    }

                    @Override
                    public Discount min(Discount a, Discount b) {
                        return a.percent() <= b.percent() ? a : b;
                    }

                    @Override
                    public Discount max(Discount a, Discount b) {
                        return a.percent() >= b.percent() ? a : b;
                    }

                    @Override
                    public Discount count(int matches) {
                        return new Discount("#", matches);
                    }
                })
                .rules(RULES);
    }

    /**
     * An output strategy that gives null fails, naming itself and the rule: when the engine is built for an output that
     * reads no input, rather than evaluateOne reading as no rule matching and evaluate failing in List.of.
     */
    @Test
    void an_output_strategy_that_gives_null_for_a_constant_output_fails_the_build() {
        var rules = List.of(new Praeceptum(7, new PraeceptaInput(Map.of()), new PraeceptaOutput(Map.of("other", "1"))));
        var builder = PraeceptaEngine.<String, String>builder().hitPolicy(HitPolicy.FIRST).input("s", s -> s).logValidationReport(false)
                .output(NullGrade.INSTANCE).rules(rules);
        assertThatThrownBy(builder::build).isInstanceOf(IllegalStateException.class)
                .hasMessage("The output strategy %s converted the output of rule 7 to null; OutputStrategy.transform must give an output",
                        NullGrade.class.getName());
    }

    /** ... and on each evaluation that selects it for an output that reads inputs, from evaluateOne and evaluate alike. */
    @Test
    void an_output_strategy_that_gives_null_for_a_computed_output_fails_the_evaluation() {
        var computed = new PraeceptaOutput(Map.of(), Map.of(), Map.of("grade", "if s = \"x\" then null else s"));
        var rules = List.of(new Praeceptum(3, new PraeceptaInput(Map.of()), computed));
        var engine = PraeceptaEngine.<String, String>builder().hitPolicy(HitPolicy.FIRST).input("s", s -> s).logValidationReport(false)
                .output(NullGrade.INSTANCE).rules(rules).build();
        assertThat(engine.evaluateOne("y")).isEqualTo("y");
        var message = "The output strategy %s converted the output of rule 3 to null; OutputStrategy.transform must give an output"
                .formatted(NullGrade.class.getName());
        assertThatThrownBy(() -> engine.evaluateOne("x")).isInstanceOf(IllegalStateException.class).hasMessage(message);
        assertThatThrownBy(() -> engine.evaluate("x")).isInstanceOf(IllegalStateException.class).hasMessage(message);
    }

    /** Gives a rule's grade output, which may be null, as an output strategy must not. */
    private enum NullGrade implements OutputStrategy<String> {
        INSTANCE;

        @Override
        public String transform(PraeceptaOutput output) {
            return output.values().get("grade");
        }
    }

    private static Praeceptum rule(int id, String country, String segment, String grade, String percent) {
        var cells = new HashMap<String, String>();
        cells.put("country", country);
        cells.put("segment", segment);
        return new Praeceptum(id, new PraeceptaInput(cells), new PraeceptaOutput(Map.of("grade", grade, "percent", percent)));
    }

    /** The table's percent output as a number; its rules write whole numbers only. */
    private static int percent(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new IllegalStateException("the table gives a percent that is not a whole number: " + text, e);
        }
    }
}
