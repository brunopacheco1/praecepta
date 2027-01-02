/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/**
 * What a graph whose input data are given as text says of those that declare no type: text is a string to FEEL, which FEEL
 * reads wrongly where it may stand for a number, a boolean, a date or a list (docs/DMN-CONFORMANCE.md, case 17).
 */
class TextInputsTest {

    private static final FeelType NUMBER = FeelType.of(ColumnType.NUMBER);

    private static DecisionGraph.Builder untyped() {
        return DecisionGraph.builder().inputDataFromText(true).logValidationReport(false)
                .inputData("amount", FeelType.ANY).inputData("limit", FeelType.ANY).inputData("name", ColumnType.STRING)
                .inputData("price", NUMBER).inputData("customer", FeelType.ANY_CONTEXT)
                .inputData("order", new FeelType.Context(new LinkedHashMap<>(Map.of("total", FeelType.ANY, "code", FeelType.of(ColumnType.STRING)))));
    }

    private static List<String> warnings(DecisionGraph.Builder builder) {
        return builder.build().validationReport().issues().stream().filter(issue -> issue.kind() == Kind.NEEDS_MODEL).map(Issue::detail).toList();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            if amount then 1 else 2                | a condition takes a boolean, not a string
            amount and price > 5                   | a condition takes a boolean, not a string
            not(amount)                            | not takes a boolean, not a string
            some x in [1, 2] satisfies amount      | a condition takes a boolean, not a string
            amount > 5                             | it compares a string with a number
            price = amount                         | it compares a number with a string
            amount in [1..5]                       | it gives a range<number>, which FEEL compares with no string (DMN 1.5, 7.3.2)
            amount * 2                             | * combines a string and a number, which gives null in FEEL
            floor(amount)                          | floor takes a number, not a string
            floor(n: amount)                       | floor takes a number, not a string
            abs(amount)                            | abs takes a number, not a string
            day of week(amount)                    | day of week takes a date, not a string
            sum(amount)                            | sum takes a number, not a string
            count(amount)                          | count takes a list, not a string
            max(amount, 5)                         | it compares a string with a number
            max(amount)                            | max takes a list, not a string
            concatenate(amount, [1])               | concatenate takes a list, not a string
            list contains(amount, 5)               | list contains takes a list, not a string
            for x in amount return x               | an iteration takes a list, not a string
            amount[1]                              | a filter takes a list, not a string
            [1, 2][amount]                         | a filter takes an index, which is a number, or a condition, which is a boolean, not a string
            name in (floor(amount), 5)             | floor takes a number, not a string
            (function(x: number) x + 1)(amount)    | the parameter 1 of a function takes a number, not a string
            amount.net > 5                         | it compares a string with a number
            {a: amount, b: a > 5}.b                | it compares a string with a number
            """)
    void text_that_feel_takes_for_something_else_is_reported(String expression, String why) {
        assertThat(warnings(untyped().literalDecision("D", expression))).containsExactly("decision 'D' reads input data 'amount', which declares "
                + "no type, so a value given as text is a string: in '" + expression + "', " + why + "; declare its type");
    }

    /** Each input data that is misread is named, also where the same is wrong with another, or with a pair of them. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            a > 5 and b > 4                              | a b
            a > 5 and b > 4 and c > 3                    | a b c
            floor(a) + floor(b)                          | a b
            if a then 1 else if b then 2 else 3          | a b
            max(a, b)                                    | a b
            max([a, b])                                  | a b
            max(a, b, c)                                 | a b c
            a > b and b > c                              | a b c
            a > b and c > d                              | a b c d
            a > b and b > 5                              | a b
            a > 5 and b = "x" and c > 4                  | a c
            a + b > "x" and upper case(c) > "x"          | a b
            [a, b, c][item > 5]                          |
            """)
    void each_of_several_such_values_is_reported_once(String expression, String misread) {
        var graph = DecisionGraph.builder().inputDataFromText(true).logValidationReport(false);
        List.of("a", "b", "c", "d").forEach(name -> graph.inputData(name, FeelType.ANY));

        assertThat(warnings(graph.literalDecision("D", expression)).stream().map(detail -> detail.replaceAll(".* input data '(.)'.*", "$1")))
                .containsExactlyInAnyOrder(misread == null ? new String[0] : misread.split(" "));
    }

    /** What is wrong whatever the text is an issue of its own, and what is wrong with the text is no more than that. */
    @Test
    void one_fault_is_one_issue() {
        var graph = untyped().literalDecision("A", "amount > 5").literalDecision("B", "name > 5")
                .literalDecision("C", "if amount then 1 else if name > 5 then 2 else 3");

        assertThat(graph.build().validationReport().issues()).extracting(issue -> issue.kind() + issue.detail().substring(0, 12)).containsExactly(
                "NEEDS_MODELdecision 'A'", "NEVER_WORKSdecision 'B'", "NEEDS_MODELdecision 'C'", "NEVER_WORKSdecision 'C'");
        assertThat(DecisionGraph.misreadText(graph.build().model())).isEqualTo(graph.build().validationReport().issues());
        assertThat(graph.inputDataFromText(false).build().validationReport().issues()).extracting(Issue::kind)
                .containsExactly(Kind.NEVER_WORKS, Kind.NEVER_WORKS);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            amount > limit                          | it compares two values as text, where "40" is before "5"
            price > 5 and amount between 1 and limit | it compares
            amount + limit                          | + joins two values as text, where "40" + "5" is "405"
            """)
    void two_such_values_are_compared_and_added_as_text(String expression, String why) {
        assertThat(warnings(untyped().literalDecision("D", expression))).isNotEmpty().allSatisfy(detail ->
                assertThat(detail).contains(why).endsWith("declare its type"));
    }

    /** What works on text, and what has a type or is wrong whatever the text is. */
    @ParameterizedTest
    @ValueSource(strings = {"amount", "amount = \"a\"", "amount in (\"a\", \"b\")", "amount = limit", "string length(amount)",
            "contains(amount, name)", "\"Fee \" + amount", "if amount = null then 1 else 2", "number(amount) > number(limit)",
            "date(amount) > date(limit)", "string(amount) + limit", "min(amount, \"b\")", "\"x\" in amount", "name in amount", "count([amount, limit])", "mode(amount, limit)",
            "amount in (? != \"a\")", "upper case(amount) > \"M\"", "price > 5", "name > \"a\"",
            "customer.age = \"5\"", "order.code = 5", "not(\"a\")", "{a: amount}.a"})
    void text_that_works_as_text_is_not_reported(String expression) {
        assertThat(warnings(untyped().literalDecision("D", expression))).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"customer.age > 5, customer", "order.total * 2, order"})
    void a_component_without_a_type_is_text_too(String expression, String input) {
        assertThat(warnings(untyped().literalDecision("D", expression))).singleElement().asString().contains("reads input data '" + input + "'");
    }

    /** A decision that gives the text on gives text, and one of another declared type cannot. */
    @Test
    void text_is_followed_through_decisions() {
        assertThat(warnings(untyped().literalDecision("A", "amount").literalDecision("B", "{net: A}").literalDecision("D", "B.net > 5")))
                .singleElement().asString().startsWith("decision 'D' reads input data 'amount'");
        assertThat(warnings(untyped().literalDecision("A", "number(amount)").literalDecision("D", "A > 5"))).isEmpty();
        assertThat(warnings(untyped().literalDecision("D", NUMBER, "amount"))).singleElement().asString()
                .contains("in 'amount', it gives a string where a number goes");
        assertThat(warnings(untyped().literalDecision("D", FeelType.of(ColumnType.STRING), "amount"))).isEmpty();
    }

    private static DecisionModel table(String columns, String cells, String output, String entry) {
        var xml = new StringBuilder("<definitions xmlns=\"https://www.omg.org/spec/DMN/20230324/MODEL/\" id=\"m\" name=\"m\" namespace=\"urn:m\">");
        for (var input : List.of("amount", "limit")) {
            xml.append("<inputData id=\"%s\" name=\"%1$s\"><variable name=\"%1$s\"/></inputData>".formatted(input));
        }
        xml.append("<decision id=\"d\" name=\"D\">");
        for (var input : List.of("amount", "limit")) {
            xml.append("<informationRequirement><requiredInput href=\"#%s\"/></informationRequirement>".formatted(input));
        }
        xml.append("<decisionTable hitPolicy=\"FIRST\"><input><inputExpression").append(columns).append("<output name=\"o\"").append(output)
                .append("/><rule><inputEntry><text>").append(cells.replace(">", "&gt;")).append("</text></inputEntry><outputEntry><text>")
                .append(entry.replace(">", "&gt;")).append("</text></outputEntry></rule></decisionTable></decision></definitions>");
        return DmnReader.readModel(new ByteArrayInputStream(xml.toString().getBytes(StandardCharsets.UTF_8)));
    }

    /** A column converts what it reads, and what it is compared with; its FEEL and its outputs take the text as it is. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            number | amount | > limit                 | string | "a"                            |
            number | amount | -                       | number | limit                          | in 'limit', it gives a string where a number goes
            number | amount | -                       | string | limit                          |
            number | amount | -                       | string | if limit then "a" else "b"     | a condition takes a boolean, not a string
            number | amount | -                       | string | if amount > limit then "a" else "b" | it compares a number with a string
            number | amount | ? > limit * 2           | string | "a"                            | * combines a string and a number
                   | amount | > limit                 | string | "a"                            | in '> limit', it compares two values as text
                   | amount | [limit..limit]          | string | "a"                            | it compares two values as text
                   | amount | limit                   | string | "a"                            |
            boolean | amount * 2 > 5 | true           | string | "a"                            | * combines a string and a number
            """)
    void a_table_reads_text_by_its_columns(String type, String column, String cell, String output, String entry, String why) {
        var model = table((type == null ? "" : " typeRef=\"" + type + "\"") + "><text>" + column.replace(">", "&gt;")
                + "</text></inputExpression></input>", cell, " typeRef=\"" + output + "\"", entry);

        var found = warnings(DecisionGraph.builder().model(model).inputDataFromText(true).logValidationReport(false));

        if (why == null) {
            assertThat(found).isEmpty();
        } else {
            assertThat(found).singleElement().asString().startsWith("decision 'D' reads input data '").contains(why);
        }
    }

    /** Only who gives text asks for it: Java values have their types. A decision that cannot be evaluated is not checked. */
    @Test
    void nothing_is_said_where_the_values_are_not_text() {
        var values = DecisionGraph.builder().inputData("amount", FeelType.ANY).literalDecision("D", "amount > 5").build();
        assertThat(values.validationReport().issues()).isEmpty();
        assertThat(warnings(untyped().decision(new DecisionModel.Decision("D", List.of(), List.of("amount"),
                new DecisionLogic.LiteralExpression("amount > other", FeelType.ANY))))).isEmpty();
    }
}
