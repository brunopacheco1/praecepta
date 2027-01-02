/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static java.util.stream.Collectors.joining;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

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
            for i in 1..amount return i * 2        | an iteration's range is of numbers or dates, not of a string
            some i in amount..9 satisfies i > 5    | an iteration's range is of numbers or dates, not of a string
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

    /** One issue names all the input data that misread FEEL reads, those that it reads rightly too, as they declare no type either. */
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
            a > 5 and b = "x" and c > 4                  | a b c
            a + b > "x" and upper case(c) > "x"          | a b c
            [a, b, c][item > 5]                          | a b c
            max([a, b, c])                               | a b c
            max([a, b, c, d])                            | a b c d
            sum([a, b])                                  | a b
            sum(a, b, c, d)                              | a b c d
            a + b + c                                    | a b c
            a * b * c * d                                | a b c d
            some x in [a, b, c] satisfies x > 5          | a b c
            {t: [a, b, c], r: sum(t)}.r                  | a b c
            [a, b, "x"][1] = c                           |
            """)
    void one_issue_names_all_such_values(String expression, String misread) {
        var graph = DecisionGraph.builder().inputDataFromText(true).logValidationReport(false);
        List.of("a", "b", "c", "d").forEach(name -> graph.inputData(name, FeelType.ANY));

        var found = warnings(graph.literalDecision("D", expression));
        if (misread == null) {
            assertThat(found).isEmpty();
        } else {
            assertThat(found).singleElement().asString().endsWith("; declare their types").startsWith("decision 'D' reads input data '"
                    + misread.replace(" ", "', '") + "', which declare no type, so a value given as text is a string: in '");
        }
    }

    /** A function of a list takes no list of values of another type, given as text or declared so. */
    @ParameterizedTest
    @CsvSource({"sum, number", "mean, number", "product, number", "median, number", "stddev, number", "all, boolean", "any, boolean"})
    void a_list_of_text_is_no_list_of_numbers_or_booleans(String function, String taken) {
        var graph = untyped().inputData("names", FeelType.listOf(ColumnType.STRING)).inputData("prices", FeelType.listOf(ColumnType.NUMBER))
                .inputData("flags", FeelType.listOf(ColumnType.BOOLEAN)).inputData("values", new FeelType.ListOf(FeelType.ANY));
        var why = function + " takes a " + taken + ", not a string";

        graph.literalDecision("A", function + "(names)").literalDecision("B", function + "([amount, limit])")
                .literalDecision("C", function + "(values)")
                .literalDecision("D", function + "(" + (taken.equals("number") ? "prices" : "flags") + ")");

        assertThat(graph.build().validationReport().issues()).extracting(issue -> issue.kind() + " " + issue.detail())
                .allMatch(detail -> detail.contains(why)).satisfiesExactly(detail -> assertThat(detail).startsWith("NEVER_WORKS decision 'A'"),
                        detail -> assertThat(detail).startsWith("NEEDS_MODEL decision 'B' reads input data 'amount', 'limit', which"),
                        detail -> assertThat(detail).startsWith("NEEDS_MODEL decision 'C' reads input data 'values' (an element), which"));
    }

    /** Of no element, {@code all} is true and {@code any} false, whatever a list is declared to hold. */
    @ParameterizedTest
    @CsvSource({"all, true", "any, false"})
    void an_empty_list_works_as_any_list_of_booleans(String function, boolean value) {
        var graph = untyped().inputData("names", FeelType.listOf(ColumnType.STRING)).literalDecision("D", function + "(names)").build();

        assertThat(graph.evaluate("D", Map.of("names", List.of()))).isEqualTo(value);
        assertThat(graph.validationReport().issues()).singleElement().satisfies(issue -> assertThat(issue.detail())
                .endsWith(function + " takes a boolean, not a string (an empty list aside)"));
    }

    /** The bounds of an iteration are numbers or dates, whatever gives them. */
    @Test
    void an_iteration_to_a_declared_string_never_works() {
        assertThat(untyped().inputData("day", ColumnType.DATE).literalDecision("D", "for i in 1..name return i")
                .literalDecision("E", "for i in 1..price return i").literalDecision("F", "for i in day..day return i").build()
                .validationReport().issues()).singleElement().satisfies(issue -> {
                    assertThat(issue.kind()).isEqualTo(Kind.NEVER_WORKS);
                    assertThat(issue.detail()).endsWith("an iteration's range is of numbers or dates, not of a string");
                });
    }

    /**
     * Each of 60 types has the one before it twice, so what walks them as trees, by far more than {@code 2^60} steps, never ends: what
     * each decision gives is one object, however many read it.
     */
    @ParameterizedTest
    @ValueSource(strings = {"amount", "\"x\" + amount", "string(amount)", "name"})
    void types_that_share_their_parts_are_walked_once(String first) {
        var graph = untyped().literalDecision("D0", first);
        var entries = new StringBuilder("{v0: " + first);
        for (int i = 1; i <= 60; i++) {
            graph.literalDecision("D" + i, "{x: D%d, y: D%1$d}".formatted(i - 1));
            entries.append(", v%d: {x: v%d, y: v%2$d}".formatted(i, i - 1));
        }
        graph.literalDecision("T0", "name");
        IntStream.rangeClosed(1, 60).forEach(i -> graph.literalDecision("T" + i, "{x: T%d, y: T%1$d}".formatted(i - 1)));
        graph.literalDecision("either", "if name = \"a\" then D60 else T60").literalDecision("both", "[{a: D60}, {a: D60}, {a: T60}]")
                .literalDecision("again", "D60").literalDecision("compared", "D60 > 5").literalDecision("tested", "5 in D60")
                .literalDecision("ranked", "max(D60, again, 5)").literalDecision("one", entries + ", z: \"s\" + amount}")
                .literalDecision("equal", "one.v60")
                .literalDecision("functions", nested("{x: function() v%1$d, y: function(a) v%1$d}", first, 60, ", s: \"s\" + amount}"))
                .literalDecision("ranges", nested("{x: (> v%1$d), y: (> v%1$d)}", first, 60, ", s: \"s\" + amount}"))
                .literalDecision("nested", "[".repeat(200) + first + "]".repeat(200)).literalDecision("size", "count(nested)");

        var issues = assertTimeoutPreemptively(Duration.ofMinutes(1), () -> graph.build().validationReport().issues());

        assertThat(issues).extracting(issue -> issue.detail().split("'")[1]).containsExactlyInAnyOrder("compared", "tested", "ranked");
        assertThat(issues).allSatisfy(issue -> assertThat(issue.detail()).hasSizeLessThan(500));
    }

    /** Types far within one another are no reason for a load to fail: what is that deep is not looked into. */
    @ParameterizedTest
    @ValueSource(strings = {"[v%d]", "{x: v%d}", "function() v%d", "(> v%d)"})
    void types_within_one_another_do_not_overflow_the_stack(String each) {
        var graph = untyped().literalDecision("last", nested(each, "amount", 1200, "}.v1200"));
        graph.literalDecision("D0", "amount");
        IntStream.rangeClosed(1, 3000).forEach(i -> graph.literalDecision("D" + i, each.replace("v%d", "D" + (i - 1))));
        graph.literalDecision("E", "{f: function() D3000, g: (> D3000), s: \"s\" + amount}").literalDecision("F", "amount > 5");
        // what compares such a value, which an issue would name
        graph.literalDecision("held", "5 in D3000").literalDecision("equal", "D3000 = 5").literalDecision("some", "some x in D3000 satisfies x = 1")
                .literalDecision("one", nested(each, "amount", 1200, ", last: [5 in v1200, v1200 = 5, some x in v1200 satisfies x = 1]}.last"));

        assertThat(warnings(graph)).filteredOn(detail -> !detail.startsWith("decision 'one'")).singleElement().asString().startsWith("decision 'F'");
    }

    /** Where text is too far within other types to be looked for, nothing is said of it, and no type is said never to work. */
    @Test
    void text_far_within_other_types_is_not_said_to_be_of_a_wrong_type() {
        for (int levels : new int[]{5, 97, 98, 99, 100, 101, 110}) {
            var graph = untyped().literalDecision("D", "{s: amount, d: " + "{x: ".repeat(levels) + "amount" + "}".repeat(levels + 1))
                    .literalDecision("E", "D.d" + ".x".repeat(levels) + " > 5").literalDecision("M", "D.d" + ".x".repeat(levels - 2))
                    .literalDecision("G", "{s: amount, t: M}").literalDecision("F", "G.t.x.x > 5");

            assertThat(graph.build().validationReport().issues()).as("%d levels", levels).extracting(Issue::kind)
                    .hasSizeGreaterThanOrEqualTo(levels < 98 ? 2 : 0).allMatch(kind -> kind == Kind.NEEDS_MODEL);
        }
    }

    /** A context of so many entries after the first, each made of the one before it. */
    private static String nested(String each, String first, int levels, String end) {
        return "{v0: " + first + IntStream.rangeClosed(1, levels).mapToObj(i -> ", v" + i + ": " + each.formatted(i - 1)).collect(joining()) + end;
    }

    /** An issue names so many parts of an input data, and not thousands. */
    @Test
    void of_very_many_parts_some_are_named() {
        var components = new LinkedHashMap<String, FeelType>();
        IntStream.rangeClosed(1, 30).forEach(i -> components.put("c" + i, FeelType.ANY));

        assertThat(warnings(untyped().inputData("form", new FeelType.Context(components)).literalDecision("D", "[form, form][1].c9 > 5")))
                .singleElement().asString().contains("'form' (component 'c1' or ", " or component 'c20' or others), which declares no type");
    }

    /** Input data of very many names cost no more than reading them. */
    @Test
    void a_thousand_such_values_are_checked_at_once() {
        var graph = DecisionGraph.builder().inputDataFromText(true).logValidationReport(false);
        var names = IntStream.range(0, 1000).mapToObj(i -> "n" + i).toList();
        names.forEach(name -> graph.inputData(name, FeelType.ANY));
        graph.literalDecision("D", "max(" + String.join(", ", names) + ")").literalDecision("E", "min([" + String.join(", ", names) + "])");

        assertThat(assertTimeout(Duration.ofSeconds(10), () -> warnings(graph))).hasSize(2).allMatch(detail -> detail.contains("'n999'"));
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
            amount in [limit..limit]                | it compares two values as text, where "40" is before "5"
            amount in (> limit)                     | it compares two values as text, where "40" is before "5"
            amount in (1, < limit)                  | it
            amount + limit                          | + joins two values as text, where "40" + "5" is "405"
            """)
    void two_such_values_are_compared_and_added_as_text(String expression, String why) {
        assertThat(warnings(untyped().literalDecision("D", expression))).isNotEmpty().allSatisfy(detail ->
                assertThat(detail).contains(why).endsWith("declare their types"));
    }

    /** What works on text, and what has a type or is wrong whatever the text is. */
    @ParameterizedTest
    @ValueSource(strings = {"amount", "amount = \"a\"", "amount in (\"a\", \"b\")", "amount = limit", "string length(amount)",
            "contains(amount, name)", "\"Fee \" + amount", "if amount = null then 1 else 2", "number(amount) > number(limit)",
            "date(amount) > date(limit)", "string(amount) + limit", "min(amount, \"b\")", "\"x\" in amount", "name in amount", "amount in (= limit)", "amount in (!= limit)", "amount in {r: (= limit)}.r", "amount in (> \"a\")",
            "amount in [name..limit]", "for i in 1..number(amount) return i", "count([amount, limit])", "mode(amount, limit)",
            "amount in (? != \"a\")", "upper case(amount) > \"M\"", "price > 5", "name > \"a\"",
            "customer.age = \"5\"", "order.code = 5", "not(\"a\")", "{a: amount}.a"})
    void text_that_works_as_text_is_not_reported(String expression) {
        assertThat(warnings(untyped().literalDecision("D", expression))).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            customer.age > 5                | 'customer' (a component)
            order.total * 2                 | 'order' (component 'total')
            order.total > customer.age      | 'order' (component 'total'), 'customer' (a component)
            amount > parcel.to.zip          | 'amount', 'parcel' (component 'to.zip' or an element of 'tags')
            """)
    void a_component_without_a_type_is_text_too(String expression, String inputs) {
        var to = new FeelType.Context(Map.of("zip", FeelType.ANY));
        var parcel = new LinkedHashMap<String, FeelType>();
        parcel.put("to", to);
        parcel.put("tags", new FeelType.ListOf(FeelType.ANY));
        parcel.put("weight", NUMBER);

        assertThat(warnings(untyped().inputData("parcel", new FeelType.Context(parcel)).literalDecision("D", expression))).singleElement().asString()
                .startsWith("decision 'D' reads input data " + inputs + ", which declare");
    }

    /** No text holds a list of contexts or lists, nor a context but by its components: only Java values are given for those. */
    @ParameterizedTest
    @ValueSource(strings = {"count(lines[qty > 3])", "sum(lines.qty)", "for line in lines return line.qty * 2", "count(rows[1])", "rows[1][1] > 3",
            "count(contexts)", "contexts[1].qty > 3", "count(customer)", "if customer = null then 1 else 2"})
    void what_no_text_is_read_for_is_not_text(String expression) {
        var line = new FeelType.Context(Map.of("sku", FeelType.of(ColumnType.STRING), "qty", FeelType.ANY));

        assertThat(untyped().inputData("lines", new FeelType.ListOf(line)).inputData("contexts", new FeelType.ListOf(FeelType.ANY_CONTEXT))
                .inputData("rows", new FeelType.ListOf(new FeelType.ListOf(FeelType.ANY))).literalDecision("D", expression)
                .build().validationReport().issues()).isEmpty();
    }

    /** A decision that gives the text on gives text, and one of another declared type cannot. */
    @Test
    void text_is_followed_through_decisions() {
        assertThat(warnings(untyped().literalDecision("A", "amount").literalDecision("B", "{net: A}").literalDecision("D", "B.net > 5")))
                .singleElement().asString().startsWith("decision 'D' reads input data 'amount'");
        assertThat(warnings(untyped().literalDecision("A", "[amount, limit]").literalDecision("B", "customer").literalDecision("D", "A[1] > B.age")))
                .singleElement().asString().startsWith("decision 'D' reads input data 'amount', 'limit', 'customer' (a component), which declare");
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
                   | amount | > limit                 | string | if limit then "a" else "b"     | in '> limit', it compares two values as text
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
