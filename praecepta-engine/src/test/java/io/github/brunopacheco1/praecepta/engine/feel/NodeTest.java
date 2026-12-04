/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;

/**
 * What the nodes of a FEEL tree give a caller beside their values (#203): the error each null reports
 * (docs/DMN-CONFORMANCE.md, case 20), the type each gives without evaluating, with the reason a type is always null, the
 * literals a tree holds, and where an evaluation stops once its value is decided.
 */
class NodeTest {

    private static final FeelType NUMBER = FeelType.of(ColumnType.NUMBER);
    private static final FeelExpression.Scope NO_NAMES = FeelExpression.namesScope(List.of());

    /** The errors an evaluation reports, with no names given. */
    private static List<String> errors(String expression) {
        var errors = new ArrayList<String>();
        FeelExpression.parse(expression).evaluate(name -> null, errors::add);
        return errors;
    }

    /** The type of an expression whose names are of no known type, and the reasons it gives for a type always null. */
    private static List<Object> typeAndReasons(String expression) {
        var reasons = new ArrayList<String>();
        var type = FeelExpression.parse(expression).type(name -> null, reasons::add);
        return List.of(type.feelName(), reasons);
    }

    /** The literals, as text. */
    private static List<String> text(List<Object> literals) {
        return literals.stream().map(String::valueOf).toList();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
        "-\"a\"                      | -\"a\": FEEL negates numbers and durations, not a string",
        "1 < \"a\"                   | 1 < \"a\": FEEL does not compare a number and a string",
        "1 between \"a\" and 2       | between compares values FEEL does not order: 1",
        "\"a\" in (1, 2)             | in tests \"a\" against values FEEL does not compare it with",
        "< null                      | the endpoint of < is null",
        "null.a                      | null has no 'a'",
        "{a: 1}.b                    | the context has no entry 'b'",
        "date(\"2020-01-01\").foo    | a date has no property 'foo'",
        "1(2)                        | 1 is not a function, and cannot be invoked",
        "(function(a) a)(b: 1)       | the function has no parameter 'b'",
        "[1..\"a\"]                  | a range's endpoints 1 and \"a\" are not of one type FEEL orders, in order",
        "[2..1]                      | a range's endpoints 2 and 1 are not of one type FEEL orders, in order",
        "[null..1]                   | a range's included endpoint is null",
        "[1..null]                   | a range's included endpoint is null",
        "null[1]                     | null cannot be filtered",
    })
    void a_null_says_why_it_is_null(String expression, String error) {
        assertThat(FeelExpression.parse(expression).evaluate(name -> null)).isNull();
        assertThat(errors(expression)).containsExactly(error);
    }

    @Test
    void a_range_open_at_a_null_endpoint_is_a_range() {
        assertThat(FeelExpression.parse("(null..1]").evaluate(name -> null)).isInstanceOf(FeelRange.class);
        assertThat(FeelExpression.parse("[1..null)").evaluate(name -> null)).isInstanceOf(FeelRange.class);
        assertThat(errors("(null..1]")).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "1 in (1, 1 + \"a\")                          | true",
        "some x in [1, \"a\"] satisfies x > 0         | true",
        "every x in [0, \"a\"] satisfies x > 0        | false",
    })
    void an_evaluation_decided_stops_before_what_would_report_an_error(String expression, boolean expected) {
        assertThat(FeelExpression.parse(expression).evaluate(name -> null)).isEqualTo(expected);
        assertThat(errors(expression)).isEmpty();
    }

    @Test
    void the_partial_results_of_a_for_are_lists_equal_to_any_of_their_elements() {
        var partials = FeelExpression.parse("for i in [1, 2, 3] return partial").evaluate(name -> null);
        List<Object> none = List.of();
        var expected = List.of(none, List.of(none), List.of(none, List.of(none)));

        assertThat(partials).isEqualTo(expected).hasSameHashCodeAs(expected);
        assertThat(((List<?>) partials).get(2)).isNotEqualTo(List.of(none));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
        "null                        | Null   | [it is null]",
        "1 + null                    | Null   | [it is null, + has a null operand]",
        "x between 1 + \"a\" and 3   | boolean | [+ combines a number and a string, which gives null in FEEL]",
        "abs(1 + \"a\")              | Any    | [+ combines a number and a string, which gives null in FEEL]",
        "[]                          | list<Any> | []",
        "[{a: 1}].a                  | list<number> | []",
        "[{a: 1}][a]                 | context<a: number> | []",
        "[{a: 1}][a > 0]             | list<context<a: number>> | []",
        "x[item > 1]                 | Any    | []",
        "null[item > 1]              | Null   | [it is null]",
    })
    void a_tree_is_typed_without_evaluating_it(String expression, String type, String reasons) {
        assertThat(typeAndReasons(expression)).hasToString("[%s, %s]".formatted(type, reasons));
    }

    @Test
    void a_boxed_context_types_its_result_from_its_entries_and_a_declared_type_binds_unless_always_null() {
        var context = new DecisionLogic.Context(List.of(new DecisionLogic.ContextEntry("a", new DecisionLogic.LiteralExpression("1"))),
                new DecisionLogic.LiteralExpression("a"), FeelType.ANY);
        assertThat(FeelExpression.compose(context, NO_NAMES).type(name -> null)).isEqualTo(NUMBER);

        var declared = new DecisionLogic.BoxedList(List.of(new DecisionLogic.LiteralExpression("null", NUMBER)), FeelType.ANY);
        assertThat(FeelExpression.compose(declared, NO_NAMES).type(name -> null)).isEqualTo(new FeelType.ListOf(FeelType.NULL));
        var number = new DecisionLogic.BoxedList(List.of(new DecisionLogic.LiteralExpression("x", NUMBER)), FeelType.ANY);
        assertThat(FeelExpression.compose(number, FeelExpression.namesScope(List.of("x"))).type(name -> null))
                .isEqualTo(new FeelType.ListOf(NUMBER));
    }

    @Test
    void the_literals_of_a_tree_are_found_in_every_kind_of_node() {
        assertThat(text(FeelExpression.parse("1 < 2 and 3 = 4 or 5 between 6 and 7").literals()))
                .containsExactly("1", "2", "3", "4", "5", "6", "7");
        assertThat(text(FeelExpression.parse("if 1 instance of number then {a: 2}.a else [3].b").literals()))
                .containsExactly("1", "2", "3");
        assertThat(text(FeelExpression.parse("for i in 1..2 return i").literals())).containsExactly("1", "2");
        assertThat(text(FeelExpression.parse("function(x) external {java: {class: \"C\"}}").literals())).containsExactly("C");
        assertThat(text(FeelUnaryTests.parse("= 1, != 2", NO_NAMES).literals())).containsExactly("1", "2");

        var context = new DecisionLogic.Context(List.of(new DecisionLogic.ContextEntry("a", new DecisionLogic.LiteralExpression("1", NUMBER))),
                new DecisionLogic.Conditional(new DecisionLogic.LiteralExpression("a > 2"), new DecisionLogic.LiteralExpression("3"),
                        new DecisionLogic.LiteralExpression("4"), FeelType.ANY), FeelType.ANY);
        assertThat(text(FeelExpression.compose(context, NO_NAMES).literals())).containsExactly("1", "2", "3", "4");
        var relation = new DecisionLogic.Relation(List.of(new DecisionLogic.Parameter("c", NUMBER)),
                List.of(List.of(new DecisionLogic.LiteralExpression("5"))), FeelType.ANY);
        assertThat(text(FeelExpression.compose(relation, NO_NAMES).literals())).containsExactly("5");
    }

    @ParameterizedTest
    @CsvSource({"false, 149", "true, 149"})
    void a_boxed_expression_nests_at_most_as_deeply_as_an_expression(boolean result, int deepest) {
        assertThat(FeelExpression.compose(boxedContexts(deepest, result), NO_NAMES).evaluate(name -> null)).isNotNull();
        var deeper = boxedContexts(deepest + 1, result);
        assertThatThrownBy(() -> FeelExpression.compose(deeper, NO_NAMES))
                .isInstanceOf(ExpressionSyntaxException.class).hasMessageEndingWith("nests more than 300 levels");
    }

    /**
     * A boxed context nested n levels, each holding the next in its entry {@code a}, the innermost {@code a: 1}; with a
     * result, each gives its entry {@code a} as its value.
     */
    private static DecisionLogic boxedContexts(int n, boolean result) {
        DecisionLogic logic = new DecisionLogic.LiteralExpression("1");
        for (int i = 0; i < n; i++) {
            logic = new DecisionLogic.Context(List.of(new DecisionLogic.ContextEntry("a", logic)),
                    result ? new DecisionLogic.LiteralExpression("a") : null, FeelType.ANY);
        }
        return logic;
    }
}
