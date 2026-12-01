/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidInputException;

/** How the engine works out its columns, their types and their input value lists when it is built. */
class PraeceptaEngineColumnsTest {

    record Order(String country, String segment) {
    }

    //   country   segment   → discount
    // 1 PT        -           10
    // 2 -         "SMB"       5
    private static final List<Praeceptum> RULES = List.of(
            rule(1, Map.of("country", "PT", "segment", "-"), "10"),
            rule(2, Map.of("country", "-", "segment", "\"SMB\""), "5"));

    @Test
    void rules_may_test_only_bound_columns() {
        var builder = byCountry().rules(RULES);
        Assertions.assertThatThrownBy(builder::build)
                .isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Rule 2 tests column 'segment', which has no declared input");
    }

    @Test
    void a_wildcard_on_an_unbound_column_is_not_a_test() {
        var engine = byCountry().rules(List.of(RULES.getFirst())).build();
        Assertions.assertThat(engine.inputs()).containsExactly("country");
        Assertions.assertThat(engine.evaluate(new Order("PT", "SMB"))).containsExactly("10");
    }

    @Test
    void input_values_need_a_bound_column() {
        var builder = byCountry().rules(List.of(RULES.getFirst())).allowedValues("region", List.of("EU"));
        Assertions.assertThatThrownBy(builder::build)
                .isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Input values declared for unknown column 'region'");
    }

    @Test
    void unbound_columns_in_rules_are_reported_before_unknown_input_value_columns() {
        var builder = byCountry().rules(RULES).allowedValues("region", List.of("EU"));
        Assertions.assertThatThrownBy(builder::build)
                .isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Rule 2 tests column 'segment', which has no declared input");
    }

    @Test
    void map_inputs_take_the_rules_columns_then_those_with_input_values() {
        var engine = byMap()
                .allowedValues("region", List.of("EU"))
                .columnType("age", ColumnType.NUMBER)
                .build();
        Assertions.assertThat(engine.inputs()).containsExactly("country", "segment", "region", "age");
        Assertions.assertThat(engine.evaluate(Map.of("country", "PT", "region", "EU", "age", "40"))).containsExactly("10");
    }

    @Test
    void string_input_values_must_be_a_list_of_values() {
        var builder = byMap().allowedValues("country", "not(\"FR\")");
        Assertions.assertThatThrownBy(builder::build)
                .isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Input values of string column 'country' must be a list of values");
    }

    @Test
    void invalid_input_values_name_the_column() {
        var builder = byMap().columnType("age", ColumnType.NUMBER).allowedValues("age", "[120..0]");
        Assertions.assertThatThrownBy(builder::build)
                .isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageStartingWith("Input values of column 'age': ")
                .hasMessageContaining("interval starts after it ends");
    }

    private static PraeceptaEngine<Order, String> withInputValues(List<Praeceptum> rules) {
        return PraeceptaEngine.<Order, String>builder()
                .hitPolicy(HitPolicy.FIRST)
                .input("country", Order::country)
                .input("segment", Order::segment)
                .allowedValues("country", List.of("PT", "ES"))
                .allowedValues("segment", List.of("SMB", "CORP"))
                .output(output -> output.values().get("discount"))
                .logValidationReport(false)
                .rules(rules)
                .build();
    }

    @Test
    void a_value_outside_its_columns_input_values_is_rejected_though_no_rule_is_left_to_match() {
        // whichever column is read first, the other is still checked once the first leaves no rule
        var engine = withInputValues(List.of(rule(1, Map.of("country", "PT", "segment", "\"SMB\""), "10")));

        Assertions.assertThat(engine.evaluate(new Order("PT", "SMB"))).containsExactly("10");
        Assertions.assertThat(engine.evaluate(new Order("ES", "CORP"))).isEmpty();
        var government = new Order("ES", "GOV");
        Assertions.assertThatThrownBy(() -> engine.evaluate(government)).isInstanceOf(InvalidInputException.class)
                .hasMessage("Input segment=GOV is not one of the column's allowed input values");
        var inFrance = new Order("FR", "CORP");
        Assertions.assertThatThrownBy(() -> engine.evaluate(inFrance)).isInstanceOf(InvalidInputException.class)
                .hasMessage("Input country=FR is not one of the column's allowed input values");
    }

    @Test
    void a_value_outside_its_input_values_is_rejected_though_the_columns_read_before_it_leave_no_rule() {
        // two columns that each match another rule leave none: the third is still checked, whichever the engine reads last
        var builder = PraeceptaEngine.<Map<String, String>, String>builder()
                .hitPolicy(HitPolicy.FIRST)
                .output(output -> output.values().get("discount"))
                .logValidationReport(false)
                .rules(List.of(rule(1, Map.of("a", "x", "b", "x", "c", "x"), "10"), rule(2, Map.of("a", "y", "b", "y", "c", "y"), "5")));
        for (var column : List.of("a", "b", "c")) {
            builder.input(column, input -> input.get(column)).allowedValues(column, List.of("x", "y"));
        }
        var engine = builder.build();

        Assertions.assertThat(engine.evaluate(Map.of("a", "y", "b", "y", "c", "y"))).containsExactly("5");
        Assertions.assertThat(engine.evaluate(Map.of("a", "x", "b", "y", "c", "x"))).isEmpty();
        for (var column : List.of("a", "b", "c")) {
            var input = new HashMap<>(Map.of("a", "x", "b", "y", "c", "x"));
            if (column.equals("b")) {
                input.put("c", "y"); // the two others still differ
            }
            input.put(column, "z");
            Assertions.assertThatThrownBy(() -> engine.evaluate(input)).as(column).isInstanceOf(InvalidInputException.class)
                    .hasMessage("Input %s=z is not one of the column's allowed input values", column);
        }
    }

    @Test
    void a_table_without_rules_still_rejects_a_value_outside_its_columns_input_values() {
        var engine = withInputValues(List.of());

        Assertions.assertThat(engine.evaluate(new Order("ES", "CORP"))).isEmpty();
        var government = new Order("ES", "GOV");
        Assertions.assertThatThrownBy(() -> engine.evaluate(government)).isInstanceOf(InvalidInputException.class)
                .hasMessage("Input segment=GOV is not one of the column's allowed input values");
    }

    // ---- fixtures ------------------------------------------------------------------------------

    private static PraeceptaEngine.Builder<Order, String> byCountry() {
        return PraeceptaEngine.<Order, String>builder()
                .hitPolicy(HitPolicy.FIRST)
                .input("country", Order::country)
                .output(output -> output.values().get("discount"));
    }

    private static PraeceptaEngine.Builder<Map<String, String>, String> byMap() {
        return PraeceptaEngine.<Map<String, String>, String>builder()
                .hitPolicy(HitPolicy.FIRST)
                .inputs(PraeceptaInput::new)
                .output(output -> output.values().get("discount"))
                .rules(RULES);
    }

    private static Praeceptum rule(int id, Map<String, String> cells, String discount) {
        return new Praeceptum(id, new PraeceptaInput(cells), new PraeceptaOutput(Map.of("discount", discount)));
    }
}
