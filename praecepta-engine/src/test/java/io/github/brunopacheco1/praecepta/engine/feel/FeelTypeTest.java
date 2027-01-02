/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;

/** The components FEEL types have, and which types conform to which (DMN 1.5, 10.3.2.5 and 10.3.2.9.2) (#151). */
class FeelTypeTest {

    private static final FeelType NUMBER = FeelType.of(ColumnType.NUMBER);
    private static final FeelType STRING = FeelType.of(ColumnType.STRING);
    private static final FeelType LOAN = new FeelType.Context(Map.of("principal", NUMBER, "purpose", STRING));

    @Test
    void a_path_reads_a_contexts_component_and_of_a_list_of_contexts_the_list_of_them() {
        Assertions.assertThat(LOAN.component("principal")).isEqualTo(NUMBER);
        Assertions.assertThat(LOAN.component("rate")).isNull();
        Assertions.assertThat(new FeelType.ListOf(LOAN).component("principal")).isEqualTo(new FeelType.ListOf(NUMBER));
        Assertions.assertThat(new FeelType.ListOf(LOAN).component("rate")).isNull();
        Assertions.assertThat(new FeelType.ListOf(FeelType.ANY).component("anything")).isEqualTo(new FeelType.ListOf(FeelType.ANY));
        Assertions.assertThat(FeelType.ANY.component("anything")).isEqualTo(FeelType.ANY);
        Assertions.assertThat(NUMBER.component("year")).isNull();
        Assertions.assertThat(new FeelType.ListOf(NUMBER).component("x")).isNull();
    }

    @Test
    void null_conforms_to_every_type_and_every_type_to_any_but_any_only_to_any() {
        Assertions.assertThat(FeelType.NULL.conformsTo(LOAN)).isTrue();
        Assertions.assertThat(LOAN.conformsTo(FeelType.ANY)).isTrue();
        Assertions.assertThat(FeelType.ANY.conformsTo(NUMBER)).isFalse();
        Assertions.assertThat(NUMBER.conformsTo(NUMBER)).isTrue();
        Assertions.assertThat(NUMBER.conformsTo(STRING)).isFalse();
    }

    @Test
    void lists_and_ranges_conform_by_their_elements() {
        Assertions.assertThat(new FeelType.ListOf(NUMBER).conformsTo(new FeelType.ListOf(FeelType.ANY))).isTrue();
        Assertions.assertThat(new FeelType.ListOf(NUMBER).conformsTo(new FeelType.ListOf(STRING))).isFalse();
        Assertions.assertThat(NUMBER.conformsTo(new FeelType.ListOf(NUMBER))).isFalse();
        Assertions.assertThat(new FeelType.RangeOf(NUMBER).conformsTo(new FeelType.RangeOf(NUMBER))).isTrue();
        Assertions.assertThat(new FeelType.RangeOf(NUMBER).conformsTo(new FeelType.RangeOf(STRING))).isFalse();
        Assertions.assertThat(new FeelType.ListOf(NUMBER).conformsTo(new FeelType.RangeOf(NUMBER))).isFalse();
    }

    @Test
    void a_context_conforms_to_one_each_of_whose_components_it_has_of_a_conforming_type() {
        Assertions.assertThat(LOAN.conformsTo(new FeelType.Context(Map.of("principal", NUMBER)))).isTrue();
        Assertions.assertThat(LOAN.conformsTo(new FeelType.Context(Map.of("principal", STRING)))).isFalse();
        Assertions.assertThat(LOAN.conformsTo(new FeelType.Context(Map.of("rate", NUMBER)))).isFalse();
        Assertions.assertThat(NUMBER.conformsTo(new FeelType.Context(Map.of()))).isFalse();
    }

    @Test
    void a_function_conforms_with_contravariant_parameters_and_a_covariant_result() {
        var anyToNumber = new FeelType.FunctionOf(List.of(FeelType.ANY), NUMBER);
        var numberToAny = new FeelType.FunctionOf(List.of(NUMBER), FeelType.ANY);
        Assertions.assertThat(anyToNumber.conformsTo(numberToAny)).isTrue();
        Assertions.assertThat(numberToAny.conformsTo(anyToNumber)).isFalse();
        Assertions.assertThat(anyToNumber.conformsTo(new FeelType.FunctionOf(List.of(NUMBER, NUMBER), FeelType.ANY))).isFalse();
        Assertions.assertThat(NUMBER.conformsTo(numberToAny)).isFalse();
    }

    @Test
    void types_are_equal_where_their_parts_are() {
        var types = List.<Supplier<FeelType>>of(
                () -> NUMBER, () -> STRING, () -> FeelType.ANY, () -> FeelType.ANY_CONTEXT,
                () -> new FeelType.ListOf(NUMBER), () -> new FeelType.ListOf(STRING), () -> new FeelType.ListOf(new FeelType.ListOf(NUMBER)),
                () -> new FeelType.RangeOf(NUMBER), () -> new FeelType.RangeOf(STRING),
                () -> new FeelType.Context(Map.of()), () -> new FeelType.Context(Map.of("a", NUMBER)),
                () -> new FeelType.Context(Map.of("b", NUMBER)),
                () -> new FeelType.Context(Map.of("a", new FeelType.ListOf(NUMBER), "b", new FeelType.ListOf(NUMBER))),
                () -> new FeelType.Context(Map.of("a", new FeelType.ListOf(NUMBER), "b", new FeelType.ListOf(STRING))),
                () -> new FeelType.FunctionOf(List.of(), NUMBER), () -> new FeelType.FunctionOf(List.of(NUMBER), NUMBER),
                () -> new FeelType.FunctionOf(List.of(STRING), NUMBER), () -> new FeelType.FunctionOf(List.of(NUMBER), STRING));

        for (int i = 0; i < types.size(); i++) {
            for (int j = 0; j < types.size(); j++) {
                Assertions.assertThat(types.get(i).get().equals(types.get(j).get())).as("%d and %d", i, j).isEqualTo(i == j);
            }
            Assertions.assertThat(types.get(i).get()).hasSameHashCodeAs(types.get(i).get()).isNotEqualTo(null).isNotEqualTo("a type");
        }
    }
}
