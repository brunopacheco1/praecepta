/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import static io.github.brunopacheco1.praecepta.camunda7.Files7.convert;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.decision;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.evaluate;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.graph;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.input;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.literal;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.model;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.output;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.requiring;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.rule;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.table;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Each kind of change, with the result Camunda 7.24 gives for the file as it was. */
class Camunda7ConverterTest {

    private static final List<String> ANY = List.of("-");
    private static final String IGNORED = ": Camunda 7 ignores it, and DMN takes no value of another type";
    private static final String CONVERTED = ": it is now converted to one, as in Camunda 7";

    // ---- a file that needs nothing --------------------------------------------------------------------

    private static final String VALID = model(
            "<inputData id=\"amount\" name=\"amount\"><variable name=\"amount\" typeRef=\"number\" /></inputData>",
            decision("Fee", "<informationRequirement><requiredInput href=\"#amount\" /></informationRequirement>"
                    + "<decisionTable hitPolicy=\"FIRST\">" + input("amount", "number") + output("fee", "string")
                    + rule(List.of("> 100"), "\"high\"") + rule(ANY, "\"low\"") + "</decisionTable>"));

    @Test
    void a_file_that_needs_nothing_has_no_changes_and_keeps_its_meaning() {
        var conversion = convert(VALID);
        assertThat(conversion.changes()).isEmpty();
        assertThat(conversion.isComplete()).isTrue();
        assertThat(conversion.dmn()).isEqualTo(VALID);
        assertThat(graph(conversion).evaluate("Fee", Map.of("amount", 200))).isEqualTo("high");
    }

    @Test
    void comments_CDATA_and_escapes_are_kept() {
        var dmn = model("<!-- a > b -->", "<?tool a=\"1\"?>", literal("A", "A", "", "1").replace("1</text>", "<![CDATA[1 < 2]]></text>"),
                "<textAnnotation id=\"n\" label=\"&lt;&amp;&quot;&#10;\"><text>1 &lt; 2 &amp; \"q\" &gt;</text></textAnnotation>");
        assertThat(convert(dmn).dmn()).isEqualTo(dmn);
    }

    @Test
    void comments_and_CDATA_sections_are_kept_where_the_text_changes() {
        var dmn = model(table("A", input("v", "string"), output("r", ""), rule(List.of("w > 1"), "1"))).replace("w &gt; 1",
                "<!-- a --><![CDATA[w > 1]]><!-- b -->");
        assertThat(convert(dmn).dmn()).contains("<text><![CDATA[list contains([true, ?], w > 1)]]><!-- a --><!-- b --></text>");
        assertThat(convert(dmn.replace("<!-- b -->", "&#13;+ 1")).dmn()).contains("w &gt; 1&#13;+ 1)<!-- a --></text>");
        // what would end the section is written as text
        assertThat(convert(dmn.replace("w > 1]]>", "l[m[1]]]]><![CDATA[>1]]>")).dmn()).contains(", l[m[1]]&gt;1)<!-- a --><!-- b --></text>");
    }

    @Test
    void converting_a_converted_file_changes_nothing() {
        var conversion = convert(everything());
        var again = convert(conversion.dmn());
        assertThat(conversion.changes()).hasSizeGreaterThan(15);
        assertThat(again.dmn()).isEqualTo(conversion.dmn());
        assertThat(again.changes()).isEmpty();
    }

    private static String everything() {
        return model(
                requiring(table("Main", input("", "state", "string").replace("</input>", "<inputValues><text>\"a\"</text></inputValues></input>"),
                        input("kind", "", "json"), input("caseData", "", "string"), input("", "", ""), input("state", "", "string"),
                        input("docs", "if caseData.docs = null then [] else caseData.docs", "string"),
                        input("dates", "if caseData.docs = null then [] else [1, \"a\"]", ""), input("", "flag", "boolean"),
                        output("r", "boolean"), output("n", "integer"),
                        rule(List.of("caseData.x = 1", "1", "caseData.y = 2", "-", "not(\"b\")", "contains(docs, \"a\")", "count(dates) > 0",
                                "not(true)"),
                                "\"true\"", "\"12\""),
                        rule(List.of("code = \"c\"", "not(2)", "not(caseData.z)", "", "\"a\", caseData.x = 1", "docs = \"b\"", "-",
                                "caseData.flag"),
                                "code = \"a\nb\"", "1")), "Codes"),
                table("Codes", input("state", "string"), output("code", "string"), output("name", ""), rule(ANY, "\"c\"", "state")));
    }

    // ---- strings, types and literals ------------------------------------------------------------------

    @Test
    void a_line_break_within_a_string_is_written_as_FEEL_has_it() {
        var dmn = model(table("A", input("v", "string"), output("r", "string"),
                rule(List.of("\"p\nq\""), "/* \"a\nb\" */ \"say \\\"a\nb\\\"\" + \"c&#13;\"".replace("&#13;", "\r"))));
        var conversion = convert(dmn.replace("\r", "&#13;"));
        assertThat(conversion.dmn()).contains("\"p\\nq\"", "/* \"a\nb\" */ \"say \\\"a\\nb\\\"\" + \"c\\r\"");
        assertThat(conversion.changes()).contains(
                "decision 'A', rule 1, input 1 'v': a line break within a string is now written as \\n, as FEEL has it",
                "decision 'A', rule 1, output 1: a line break within a string is now written as \\n, as FEEL has it");
        assertThat(graph(conversion).evaluate("A", Map.of("v", "p\nq"))).isEqualTo(List.of("say \"a\nb\"c\r"));
    }

    @Test
    void a_type_the_file_does_not_define_goes() {
        var dmn = model("<inputData id=\"v\" name=\"v\"><variable name=\"v\" typeRef=\"foo\" /></inputData>",
                table("A", input("v", "json"), output("r", "json"), rule(List.of("\"x\""), "12")),
                literal("B", "b", "json", "\"b\""));
        var conversion = convert(dmn);
        assertThat(conversion.dmn()).doesNotContain("json", "foo");
        assertThat(conversion.changes()).contains(
                "input data 'v': removed the type 'foo'" + IGNORED, "decision 'A', input 1 'v': removed the type 'json'" + IGNORED,
                "decision 'A', output 1 'r': removed the type 'json'" + IGNORED, "decision 'B': removed the type 'json'" + IGNORED);
        assertThat(graph(conversion).evaluate("A", Map.of("v", "x"))).isEqualTo(List.of(new BigDecimal(12)));
    }

    @Test
    void a_type_the_file_defines_stays_without_its_allowed_values() {
        var conversion = convert(model(
                "<itemDefinition name=\"json\"><typeRef>string</typeRef><allowedValues><text>\"a\"</text></allowedValues></itemDefinition>",
                table("A", input("v", "json"), output("r", "string"), rule(ANY, "\"any\""))));
        assertThat(conversion.dmn()).contains("<inputExpression typeRef=\"json\">");
        assertThat(conversion.changes()).contains("type 'json': removed its allowed values '\"a\"': Camunda 7 ignores them, and DMN rejects "
                + "other values of an input");
        assertThat(graph(conversion).evaluate("A", Map.of("v", "b"))).isEqualTo(List.of("any"));
    }

    @ParameterizedTest
    @CsvSource(quoteCharacter = '`', textBlock = """
            boolean, "true",  true
            boolean, "True",  true
            boolean, "FALSE", false
            integer, "12",    12
            long,    "+5",    5
            double,  "2.5",   2.5
            date,    "2020-01-02T10:00:00", date and time("2020-01-02T10:00:00")
            """)
    void a_string_Camunda_converts_to_its_outputs_type_is_written_as_a_literal(String type, String written, String literal) {
        var table = convert(model(table("A", input("v", "string"), output("r", type), rule(ANY, written))));
        assertThat(table.dmn()).contains("<outputEntry><text>" + literal + "</text>");
        assertThat(table.changes()).contains("decision 'A', rule 1, output 1 'r': the string '" + written + "' is now '" + literal
                + "', as Camunda 7 converts it to the type '" + (type.equals("date") ? "dateTime" : type) + "'");
        assertThat(table.isComplete()).isTrue();
        assertThat(convert(model(literal("B", "b", type, written))).dmn()).contains("<literalExpression><text>" + literal + "</text>");
    }

    /** Camunda 7 looks a whole type name up in lower case, in every version of DMN: a prefix or a space makes it one it ignores. */
    @ParameterizedTest
    @ValueSource(strings = {"Integer", "INTEGER", "Long", "Double"})
    void a_type_is_one_Camunda_converts_to_whatever_its_case(String type) {
        var level = table("Level", input("score", type), output("level", type), rule(List.of("> 5"), "\"2\""), rule(ANY, "\"1\""))
                .replace("COLLECT", "FIRST");
        var dmn = model(level, requiring(table("A", input("level", type), output("r", ""), rule(List.of("> 1"), "1")), "Level"));
        assertThat(convert(dmn).isComplete()).isTrue();
        assertThat(evaluate(dmn, "A", Map.of("score", 9))).isEqualTo(numbers(1));
        assertThat(evaluate(model(literal("A", "a", "String", "v")), "A", Map.of("v", 5))).isEqualTo("5");
        assertThat(evaluate(model(literal("A", "a", "Boolean", "v")), "A", Map.of("v", "True"))).isEqualTo(true);
        var day = LocalDateTime.of(2020, 1, 2, 10, 0);
        assertThat(evaluate(model(table("A", input("v", "Date"), output("r", ""), rule(ANY, "1"))), "A", Map.of("v", day))).isEqualTo(numbers(1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"feel:%s", " %s", "%s "})
    void a_type_with_a_prefix_or_a_space_is_one_Camunda_ignores(String written) {
        assertThat(evaluate(model(literal("A", "a", written.formatted("string"), "v")), "A", Map.of("v", 5))).isEqualTo(new BigDecimal(5));
        assertThat(evaluate(model(literal("A", "a", written.formatted("date"), "v")), "A", Map.of("v", LocalDate.EPOCH))).isEqualTo(LocalDate.EPOCH);
        var output = model(table("A", input("v", "string"), output("r", written.formatted("integer")), rule(ANY, "\"5\"")));
        assertThat(convert(output).changes()).contains("decision 'A', output 1 'r': removed the type '" + written.formatted("integer").strip() + "'"
                + IGNORED);
        assertThat(evaluate(output, "A", Map.of())).isEqualTo(List.of("5"));
    }

    /** There a type is an XML name, which a parser that has the schema reads without the space around it. */
    @Test
    void a_type_of_DMN_1_1_may_have_space_around_it() {
        var dmn = model(literal("A", "a", " Integer ", "v")).replace(Files7.DMN_1_3, "http://www.omg.org/spec/DMN/20151101/dmn.xsd");
        assertThat(evaluate(dmn, "A", Map.of("v", "5"))).isEqualTo(new BigDecimal(5));
    }

    @ParameterizedTest
    @CsvSource(quoteCharacter = '`', textBlock = """
            string,  "true"
            number,  "12"
            boolean, "yes"
            boolean, " true"
            integer, "2.5"
            """)
    void any_other_string_is_left(String type, String written) {
        assertThat(convert(model(table("A", input("v", "string"), output("r", type), rule(ANY, written)))).dmn()).contains(written);
    }

    @Test
    void a_literal_Camunda_rejects_for_its_type_is_reported() {
        for (var conversion : List.of(convert(model(table("A", input("v", "string"), output("r", "boolean"), rule(ANY, "\"yes\"")))),
                convert(model(literal("A", "a", "boolean", "12"))))) {
            assertThat(conversion.isComplete()).isFalse();
        }
    }

    /**
     * Each type Camunda 7 converts to, and a value of each kind, of no type that the file tells, with what Camunda 7.24 gives:
     * an error where it is none.
     */
    @ParameterizedTest
    @CsvSource(quoteCharacter = '`', textBlock = """
            string,  5,                   5
            string,  true,                true
            string,  x,                   x
            integer, 5,                   5
            integer, `"5"`,               5
            long,    `"+5"`,              5
            double,  `"5.5"`,             5.5
            integer, x,                   null
            boolean, true,                true
            boolean, `"False"`,           false
            boolean, x,                   null
            date,    2020-01-02T10:00,    2020-01-02T10:00
            date,    2020-01-02T10:00:00, 2020-01-02T10:00
            date,    x,                   null
            string,  null,                null
            integer, null,                null
            boolean, null,                null
            date,    null,                null
            """)
    void a_value_of_unknown_type_is_converted_to_the_type_it_goes_to(String type, String given, String expected) {
        var value = switch (given) {
            case "null" -> null;
            case "true" -> true;
            case "5" -> 5;
            case "2020-01-02T10:00" -> LocalDateTime.parse(given);
            default -> given.replace("\"", "");
        };
        var input = new HashMap<String, Object>(Map.of("w", Map.of()));
        input.put("v", value);
        var literal = literal("A", "a", type, "v");
        assertThat(String.valueOf(evaluate(model(literal), "A", input))).isEqualTo(expected);
        assertThat(convert(model(literal)).changes()).contains("decision 'A': may give a value that is no '"
                + (type.equals("date") ? "dateTime" : type)
                + "'" + CONVERTED);
        var table = table("A", input("w.x", ""), output("r", type), rule(ANY, "if 1 = 1 then v else 1")).replace("COLLECT", "FIRST");
        assertThat(String.valueOf(evaluate(model(table), "A", input))).isEqualTo(expected);
    }

    @Test
    void a_computed_value_is_converted_to_the_type_of_the_input() {
        var text = model(table("A", input("n + 1", "string"), output("r", ""), rule(List.of("\"6\""), "1"), rule(ANY, "2")));
        assertThat(convert(text).changes()).contains("decision 'A', input 1 'n + 1': may give a value that is no 'string'" + CONVERTED);
        assertThat(evaluate(text, "A", Map.of("n", 5))).isEqualTo(numbers(1, 2));
        var number = model(table("A", input("if v = null then 0 else v", "integer"), output("r", ""), rule(List.of("> 5"), "1")));
        assertThat(evaluate(number, "A", Map.of("v", "6"))).isEqualTo(numbers(1));
        // the caller's own value is the caller's to give: no such input is rewritten
        assertThat(convert(model(table("A", input("a.b", "string"), output("r", ""), rule(ANY, "2")))).changes()).hasSize(1);
    }

    /** Camunda 7 converts a variable's value for each input that reads it, DMN has one type for it in all of the model. */
    @Test
    void a_variable_that_two_decisions_read_as_two_types_is_converted_for_one() {
        var band = table("Band", input("amount", "integer"), output("band", "string"), rule(List.of("> 100"), "\"high\""), rule(ANY, "\"low\""))
                .replace("COLLECT", "FIRST");
        var review = table("A", input("band", "string"), input("amount", "string"), output("r", ""),
                rule(List.of("\"high\"", "not(\"999\")"), "1"), rule(List.of("-", "\"200\""), "2"));
        for (var dmn : List.of(model(band, requiring(review, "Band")), model(requiring(review, "Band"), band))) {
            var conversion = convert(dmn);
            assertThat(conversion.isComplete()).isTrue();
            assertThat(conversion.changes()).contains("decision 'A', input 2 'amount': may give a value that is no 'string'" + CONVERTED);
            assertThat(graph(conversion).evaluate("A", Map.of("amount", 200))).isEqualTo(numbers(1, 2));
            assertThat(graph(conversion).evaluate("Band", Map.of("amount", 5))).isEqualTo("low");
            assertThat(convert(conversion.dmn()).changes()).isEmpty();
        }
        var flag = model(table("N", input("flag", "boolean"), output("x", ""), rule(List.of("true"), "1")),
                table("A", input("flag", "string"), output("r", ""), rule(List.of("\"true\""), "1")));
        assertThat(evaluate(flag, "A", Map.of("flag", true))).isEqualTo(numbers(1));
        // without a type, by what the entries test: the caller's value has to be of the first
        var code = model(table("N", input("code", ""), output("x", ""), rule(List.of("5"), "1")),
                table("A", input("code", ""), output("r", ""), rule(List.of("\"K\""), "1")));
        assertThat(evaluate(code, "A", Map.of("code", 5))).isNull();
        assertThat(evaluate(code, "N", Map.of("code", 5))).isEqualTo(numbers(1));
    }

    /** The value of another decision is the file's, whose type an input's may not be: Camunda 7 converts that or compares it as it is. */
    @Test
    void the_value_of_another_decision_is_converted_or_read_as_any() {
        var count = literal("n", "n", "", "if 1 = 1 then m else 0");
        var typed = model(count, requiring(table("A", input("n", "string"), output("r", ""), rule(List.of("\"5\""), "1")), "n"));
        assertThat(evaluate(typed, "A", Map.of("m", 5))).isEqualTo(numbers(1));
        var untyped = model(count, requiring(table("A", input("n", ""), output("r", ""), rule(List.of("not(\"x\")"), "1"), rule(ANY, "2")), "n"));
        assertThat(evaluate(untyped, "A", Map.of("m", 5))).isEqualTo(numbers(2));
    }

    /** The type of a decision that may go says nothing of what reads the decision, wherever it is in the file. */
    @Test
    void a_type_is_judged_after_those_it_depends_on() {
        var dmn = model(requiring(literal("A", "a", "integer", "b"), "b"), requiring(literal("b", "b", "number", "c"), "c"),
                literal("c", "c", "number", "m"));
        var conversion = convert(dmn);
        assertThat(conversion.changes()).contains("decision 'c': removed the type 'number'" + IGNORED, "decision 'b': removed the type 'number'"
                + IGNORED, "decision 'A': may give a value that is no 'integer'" + CONVERTED);
        assertThat(graph(conversion).evaluate("A", Map.of("m", "5"))).isEqualTo(new BigDecimal(5));
        assertThat(convert(conversion.dmn()).changes()).isEmpty();
    }

    /** As values whose type only the evaluation tells, those of an input without a type may be any. */
    @Test
    void an_input_whose_type_nothing_tells_takes_any_value() {
        var dmn = model(table("A", input("amount", ""), output("r", ""), rule(List.of("> limit"), "1"), rule(List.of("null"), "2"),
                rule(List.of("count(l[amount = ?]) > 0"), "3")));
        var conversion = convert(dmn);
        assertThat(conversion.dmn()).contains("<text>true /* amount */</text>", "<text>amount in (&gt; limit)</text>",
                "<text>{cellInput: amount, test: (count(l[amount = cellInput]) &gt; 0)}.test</text>");
        assertThat(conversion.changes()).contains("decision 'A', input 1 'amount': its value may be of any type, which no input of DMN's "
                + "tables holds: it is now 'true', and each entry is true where Camunda 7 has it satisfied by 'amount'");
        assertThat(evaluate(dmn, "A", Map.of("amount", 5, "limit", 3))).isEqualTo(numbers(1));
        assertThat(evaluate(dmn, "A", Map.of("amount", "b", "limit", "a", "l", List.of(Map.of("amount", "b"))))).isEqualTo(numbers(1, 3));
        assertThat(evaluate(dmn, "A", Map.of())).isEqualTo(numbers(2));
        var mixed = model(table("A", input("v", ""), output("r", ""), rule(List.of("5"), "1"), rule(List.of("\"x\""), "2")));
        assertThat(evaluate(mixed, "A", Map.of("v", 5))).isEqualTo(numbers(1));
        assertThat(evaluate(mixed, "A", Map.of("v", "x"))).isEqualTo(numbers(2));
        var computed = model(table("A", input("iv", "if 1 = 1 then v else 1", ""), output("r", ""), rule(List.of("\"x\", iv = 5"), "1")));
        assertThat(evaluate(computed, "A", Map.of("v", 5))).isEqualTo(numbers(1));
    }

    @Test
    void the_sum_least_or_most_is_that_of_numbers() {
        var dmn = model(table("A", input("v", "string"), output("r", "string"), rule(ANY, "\"7\""), rule(ANY, "n")).replace("\"COLLECT\"",
                "\"COLLECT\" aggregation=\"SUM\""));
        assertThat(convert(dmn).changes()).contains(
                "decision 'A', output 1 'r': its type is now 'number', to which Camunda 7 converts what it takes the SUM of");
        assertThat(evaluate(dmn, "A", Map.of("n", "2"))).isEqualTo(new BigDecimal(9));
    }

    /** Camunda 7 leaves a blank entry out, so that its rule gives nothing, as if it were not there. */
    @ParameterizedTest
    @CsvSource({"SUM, 15, 5", "MIN, 5, 5", "MAX, 10, 5", "COUNT, 2, 1"})
    void a_rule_with_a_blank_entry_gives_nothing_to_an_aggregation(String aggregation, int all, int one) {
        var fees = table("Fees", input("kind", "string"), input("express", "boolean"), output("fee", "integer"),
                rule(List.of("not(\"none\")", "true"), "10"), rule(List.of("\"gift\", \"none\"", "-"), ""), rule(List.of("not(\"none\")", "-"), "5"))
                .replace("\"COLLECT\"", "\"COLLECT\" aggregation=\"" + aggregation + "\"");
        var dmn = model(fees, requiring(literal("A", "a", "", "if fee = null then -1 else fee"), "Fees"));
        var conversion = convert(dmn);
        assertThat(conversion.changes()).contains("decision 'Fees', rule 2: removed, as its output entry is blank: Camunda 7 leaves that out of the "
                + aggregation);
        assertThat(conversion.isComplete()).isTrue();
        assertThat(convert(conversion.dmn()).changes()).isEmpty();
        for (var decision : List.of("Fees", "A")) {
            assertThat(graph(conversion).evaluate(decision, Map.of("kind", "gift", "express", true))).isEqualTo(new BigDecimal(all));
            assertThat(graph(conversion).evaluate(decision, Map.of("kind", "gift", "express", false))).isEqualTo(new BigDecimal(one));
        }
        assertThat(graph(conversion).evaluate("A", Map.of("kind", "none", "express", true))).isEqualTo(new BigDecimal(-1));
    }

    @Test
    void a_type_Camunda_ignores_goes_where_the_value_may_be_of_another() {
        var table = table("A", input("v", "string"), output("r", "number"), rule(ANY, "1"), rule(List.of("\"x\""), "n"));
        assertThat(convert(model(table)).changes()).contains("decision 'A', output 1 'r': removed the type 'number'" + IGNORED);
        assertThat(evaluate(model(table), "A", Map.of("v", "x", "n", "a"))).isEqualTo(List.of(BigDecimal.ONE, "a"));
        assertThat(convert(model(table.replace("<text>n</text>", "<text></text>"))).dmn()).contains("<output name=\"r\" typeRef=\"number\" />");
        assertThat(evaluate(model(literal("A", "a", "number", "n")), "A", Map.of("n", "a"))).isEqualTo("a");
        assertThat(convert(model(literal("A", "a", "number", "1 + 1"))).changes()).isEmpty();
        assertThat(convert(model(literal("A", "a", "Any", "1 + 1"))).changes()).isEmpty();
    }

    /** What it reads without a literal to tell is a date and time as well. */
    @Test
    void a_date_of_Camundas_is_one_whatever_it_is_compared_or_computed_with() {
        var received = "<inputData id=\"i\" name=\"received\"><variable name=\"received\" typeRef=\"date\" /></inputData>";
        var day = LocalDateTime.of(2020, 1, 2, 10, 0);
        var output = model(received, table("A", input("v", "string"), output("r", "date"), rule(ANY, "received + duration(\"P5D\")")));
        assertThat(convert(output).changes()).contains("input data 'received': its type 'date' is now 'dateTime', as that of what reads it");
        assertThat(evaluate(output, "A", Map.of("received", day))).isEqualTo(List.of(day.plusDays(5)));
        var literal = model(received, literal("A", "a", "date", "received + duration(\"P5D\")"));
        assertThat(convert(literal).isComplete()).isTrue();
        assertThat(evaluate(literal, "A", Map.of("received", day))).isEqualTo(day.plusDays(5));
        var input = model(received, table("A", input("due", "date"), output("r", ""), rule(List.of("> received"), "1")));
        assertThat(evaluate(input, "A", Map.of("received", day, "due", day.plusDays(1)))).isEqualTo(numbers(1));
        var spaced = model(received.replace("\"received\"", "\"Received on\""), requiring(table("A", input("Received on", "date"), output("r", ""),
                rule(List.of("-"), "1"))).replace("<decisionTable", "<informationRequirement><requiredInput href=\"#i\" /></informationRequirement>"
                + "<decisionTable"));
        assertThat(evaluate(spaced, "A", Map.of("Received on", day))).isEqualTo(numbers(1));
        // what reads it takes dates
        assertThat(convert(model(received, literal("A", "a", "", "received"))).dmn()).contains("typeRef=\"date\"");
    }

    @Test
    void a_date_without_a_time_is_reported_where_Camunda_has_none() {
        var input = convert(model(table("A", input("v", "date"), output("r", ""), rule(List.of("> date(\"2020-01-01\")"), "1"))));
        assertThat(input.dmn()).contains("typeRef=\"date\"");
        assertThat(input.changes()).anyMatch(line -> line.startsWith("NOT CONVERTED: decision 'A', input 1 'v': its type 'date' is a date and time "
                + "in Camunda 7"));
        assertThat(convert(model(table("A", input("v", "string"), output("r", "date"), rule(ANY, "date(\"2020-01-01\")")))).isComplete()).isFalse();
        assertThat(convert(model(literal("A", "a", "date", "today()"))).changes()).singleElement().asString().startsWith("NOT CONVERTED: ");
        assertThat(convert(model(table("A", input("v", "date"), output("r", ""), rule(List.of("< now()"), "1")))).changes())
                .anyMatch(line -> line.startsWith("NOT CONVERTED: decision 'A', input 1 'v': its entries call now(), which has a time zone"));
    }

    /** Camunda 7 converts a value of type date to a {@code java.util.Date}, and FEEL reads that as a date and time. */
    @Test
    void a_date_of_Camundas_is_a_date_and_time() {
        var conversion = convert(model(table("A", input("v", "date"), output("r", "date"),
                rule(List.of("> date and time(\"2020-01-01T00:00:00\")"), "date and time(\"2021-02-03T04:05:06\")"))));
        assertThat(conversion.changes()).contains("decision 'A', input 1 'v': its type 'date' is now 'dateTime': Camunda 7's date has a time",
                "decision 'A', output 1 'r': its type 'date' is now 'dateTime': Camunda 7's date has a time");
        assertThat(graph(conversion).evaluate("A", Map.of("v", LocalDateTime.of(2021, 2, 3, 4, 5))))
                .isEqualTo(List.of(LocalDateTime.of(2021, 2, 3, 4, 5, 6)));
    }

    @Test
    void the_type_of_a_tables_variable_goes_where_the_table_gives_another() {
        var table = table("A", input("v", "string"), output("r", "string"), rule(ANY, "\"c\""));
        var conversion = convert(model(table.replace("<decisionTable", "<variable name=\"a\" typeRef=\"string\" /><decisionTable")));
        assertThat(conversion.changes()).contains(
                "decision 'A': removed the type 'string'" + IGNORED);
        assertThat(graph(conversion).evaluate("A", Map.of())).isEqualTo(List.of("c"));

        var single = table.replace("COLLECT", "FIRST");
        var other = convert(model(single.replace("<decisionTable", "<variable name=\"a\" typeRef=\"integer\" /><decisionTable")));
        assertThat(other.changes()).contains(
                "decision 'A': removed the type 'integer'" + IGNORED);
        assertThat(convert(model(single.replace("<decisionTable", "<variable name=\"a\" typeRef=\"string\" /><decisionTable"))).changes())
                .noneMatch(line -> line.contains("removed"));
    }

    @Test
    void a_literal_expressions_value_of_another_type_than_string_is_written_as_text() {
        var conversion = convert(model(literal("A", "a", "string", "1 + 2 // three")));
        assertThat(conversion.dmn()).contains("<text>string(1 + 2 /* three */)</text>");
        assertThat(conversion.changes()).containsExactly("decision 'A': may give a value that is no 'string'" + CONVERTED);
        assertThat(graph(conversion).evaluate("A", Map.of())).isEqualTo("3");
    }

    @Test
    void a_default_output_goes() {
        var dmn = model(table("A", input("v", "string"),
                "<output name=\"r\" typeRef=\"string\"><defaultOutputEntry><text>\"d\"</text></defaultOutputEntry></output>",
                rule(List.of("\"x\""), "\"r\"")));
        assertThat(convert(dmn).changes()).contains("decision 'A', output 1 'r': removed the default output '\"d\"': Camunda 7 ignores it");
        assertThat(evaluate(dmn, "A", Map.of("v", "q"))).isNull();
    }

    @Test
    void earlier_versions_of_DMN_become_1_3() {
        var old = VALID.replace(Files7.DMN_1_3, "http://www.omg.org/spec/DMN/20151101/dmn.xsd");
        var conversion = convert(old);
        assertThat(conversion.dmn()).isEqualTo(VALID);
        assertThat(conversion.changes()).containsExactly("the file: is now DMN 1.3; its namespace was "
                + "'http://www.omg.org/spec/DMN/20151101/dmn.xsd'");
        var prefixed = VALID.replace("xmlns=\"" + Files7.DMN_1_3, "xmlns:d=\"http://www.omg.org/spec/DMN/20180521/MODEL/")
                .replaceAll("<(/?)(?=[a-z])", "<$1d:");
        assertThat(convert(prefixed).dmn()).contains("<d:definitions xmlns:camunda=", "xmlns:d=\"" + Files7.DMN_1_3).doesNotContain("20180521");
    }

    // ---- inputs ---------------------------------------------------------------------------------------

    @Test
    void input_values_go() {
        var dmn = model(table("A", input("v", "string").replace("</input>", "<inputValues><text>\"a\",\"b\"</text></inputValues></input>"),
                output("r", "string"), rule(ANY, "\"any\""), rule(List.of("\"c\""), "\"c\""), rule(List.of("not(\"a\")"), "\"not a\"")));
        assertThat(convert(dmn).changes()).contains("decision 'A', input 1 'v': removed the list of input values '\"a\",\"b\"': Camunda 7 ignores "
                + "it, and DMN rejects other values");
        assertThat(evaluate(dmn, "A", Map.of("v", "c"))).isEqualTo(List.of("any", "c", "not a"));
    }

    @Test
    void an_input_without_an_expression_reads_camunda_inputVariable_whatever_its_label() {
        var dmn = model(table("A", input("state", "", "string").replace("<input ", "<input label=\"Case state\" "), output("r", "string"),
                rule(List.of("\"x\""), "\"x\""), rule(List.of("null"), "\"none\"")));
        var conversion = convert(dmn);
        assertThat(conversion.dmn()).contains("<text>state</text>");
        assertThat(conversion.changes()).containsExactly(
                "decision 'A', input 1 'Case state': has no expression: it now reads 'state', the variable Camunda 7 reads",
                "decision 'A': reads 'state', which the file does not declare: it is now input data, which it requires");
        assertThat(graph(conversion).evaluate("A", Map.of("state", "x"))).isEqualTo(List.of("x"));
        assertThat(graph(conversion).evaluate("A", Map.of())).isEqualTo(List.of("none"));
    }

    @Test
    void an_input_without_even_the_element_of_an_expression_gets_one() {
        var conversion = convert(model(table("A", "<input camunda:inputVariable=\"v\"><inputValues><text>\"a\"</text></inputValues></input>",
                output("r", ""), rule(List.of("\"b\""), "1"))));
        assertThat(conversion.dmn()).contains("<input camunda:inputVariable=\"v\"><inputExpression><text>v</text></inputExpression></input>");
    }

    /** Without an expression Camunda 7 ignores the type too: the Modeler writes string whatever the rules test. */
    @Test
    void its_type_is_that_of_the_literals_its_entries_test() {
        var conversion = convert(model(table("A", input("count", "", "string"), output("r", "string"), rule(List.of("> 5"), "\"many\""))));
        assertThat(conversion.changes()).contains(
                "decision 'A', input 1 'count': its type is now 'number', which its entries test: Camunda 7 ignores the type 'string' here");
        assertThat(graph(conversion).evaluate("A", Map.of("count", 6))).isEqualTo(List.of("many"));
        assertThat(convert(model(table("A", input("v", ""), output("r", "string"), rule(List.of("true"), "\"yes\"")))).changes())
                .contains("decision 'A', input 1 'v': its type is now 'boolean', which its entries test");
    }

    @Test
    void an_input_nothing_tests_becomes_null() {
        var dmn = model(table("A", input("caseData", "", "string"), input("", "", "string"), input("caseData", "", "string"), output("r", ""),
                rule(List.of("-", "", " - "), "caseData.x")));
        var conversion = convert(dmn);
        assertThat(conversion.dmn()).contains("<text>null /* caseData */</text>", "<text>null /* input 2 */</text>",
                "<text>caseData.x</text>");
        assertThat(conversion.changes()).contains("decision 'A', input 2: has no expression, and no rule tests it: it is now null");
        assertThat(graph(conversion).evaluate("A", Map.of("caseData", Map.of("x", "y")))).isEqualTo(List.of("y"));
    }

    @Test
    void an_input_whose_entries_are_conditions_alone_holds_no_value() {
        var dmn = model(table("A", input("caseData", "", "string"), output("r", ""),
                rule(List.of("caseData.x = \"y\""), "1"), rule(List.of("not(?.x = \"y\")"), "2"), rule(List.of("caseData.n > 5"), "3"),
                rule(List.of(""), "4")));
        var conversion = convert(dmn);
        assertThat(conversion.dmn()).contains("<inputExpression typeRef=\"boolean\"><text>true /* caseData "
                + "*/</text>").doesNotContain("camunda:inputV");
        assertThat(conversion.changes()).contains("decision 'A', input 1 'caseData': its value may be of any type, which no input of DMN's "
                + "tables holds: it is now 'true', and each entry is true where Camunda 7 has it satisfied by 'caseData'");
        assertThat(graph(conversion).evaluate("A", Map.of("caseData", Map.of("x", "y")))).isEqualTo(numbers(1, 4));
        assertThat(graph(conversion).evaluate("A", Map.of("caseData", Map.of("x", "z", "n", 6)))).isEqualTo(numbers(2, 3, 4));
        // in Camunda 7 null is null, so that the condition on a missing number is satisfied by the missing variable
        assertThat(graph(conversion).evaluate("A", Map.of())).isEqualTo(numbers(2, 3, 4));
    }

    @Test
    void a_variable_read_as_a_structure_is_one_whatever_else_the_entries_test() {
        var dmn = model(table("A", input("kind", "", "string"), output("r", ""), rule(List.of("kind.code = \"x\""), "1"),
                rule(List.of("\"x\""), "2")));
        assertThat(evaluate(dmn, "A", Map.of("kind", Map.of("code", "x")))).isEqualTo(numbers(1));
        assertThat(evaluate(dmn, "A", Map.of("kind", "x"))).isEqualTo(numbers(2));
    }

    @Test
    void no_type_is_given_that_the_value_cannot_have() {
        var conversion = convert(model(table("A", input("count(l)", "number"), output("r", ""), rule(List.of("\"x\""), "1"))));
        assertThat(conversion.changes()).noneMatch(line -> line.contains("its type is now"));
        assertThat(graph(conversion).evaluate("A", Map.of("l", List.of("x")))).isNull();
    }

    @Test
    void an_entry_may_test_the_value_and_read_it_by_its_name() {
        var conversion = convert(model(table("A", input("kind", "", "string"), output("r", ""), rule(List.of("\"x\", ends with(kind, "
                + "\"y\")"), "1"))));
        assertThat(convert(conversion.dmn()).changes()).isEmpty();
        assertThat(graph(conversion).evaluate("A", Map.of("kind", "ay"))).isEqualTo(numbers(1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "integer"})
    void an_input_may_have_the_name_of_the_variable_it_is_computed_from(String typeRef) {
        var dmn = model(table("A", input("n", "n * 2", typeRef), output("r", ""), rule(List.of("n > 5"), "1"), rule(List.of("-"), "2")));
        assertThat(evaluate(dmn, "A", Map.of("n", 4))).isEqualTo(numbers(1, 2));
        assertThat(evaluate(dmn, "A", Map.of("n", 1))).isEqualTo(numbers(2));
    }

    @Test
    void a_variable_FEEL_cannot_name_is_reported() {
        var conversion = convert(model(table("A", input("case-state", "", "string"), output("r", ""), rule(List.of("\"x\""), "1"))));
        assertThat(conversion.changes()).contains("NOT CONVERTED: decision 'A', input 1 'case-state': reads the variable 'case-state', which "
                + "FEEL cannot name: "
                + "give the input an expression");
    }

    /** In Camunda 7 a column of type string holds a list's text, [a, b]: the test files of a court search it. */
    @Test
    void a_list_in_an_input_of_type_string_is_its_text() {
        var dmn = model(table("A", input("docs", "if caseData.docs != null then caseData.docs else []", "string"), output("r", ""),
                rule(List.of("contains(docs, \"audio\")"), "1"), rule(List.of("not(contains(docs, \"audio\"))"), "2")));
        var conversion = convert(dmn);
        assertThat(conversion.dmn()).contains("<text>string(if caseData.docs != null then caseData.docs else [])</text>",
                "<text>{docs: ?, test: list contains([true, ?], contains(docs, \"audio\"))}.test</text>");
        assertThat(conversion.changes()).contains("decision 'A', input 1 'if caseData.docs != null then caseData.docs else []': "
                + "may give a value that is no 'string'" + CONVERTED);
        var graph = graph(conversion);
        assertThat(graph.evaluate("A", Map.of("caseData", Map.of("docs", List.of("audio", "video"))))).isEqualTo(numbers(1));
        assertThat(graph.evaluate("A", Map.of("caseData", Map.of("docs", List.of("video"))))).isEqualTo(numbers(2));
        assertThat(graph.evaluate("A", Map.of())).isEqualTo(numbers(2));
    }

    @Test
    void a_structure_or_a_date_in_an_input_of_type_string_is_its_text() {
        var structure = model(table("A", input("caseData.action", "string"), input("caseData.action.code", "string"), output("r", ""),
                rule(List.of("\"go\"", "-"), "1"), rule(List.of("-", "\"go\""), "2")));
        assertThat(evaluate(structure, "A", Map.of("caseData", Map.of("action", Map.of("code", "go"))))).isEqualTo(numbers(2));
        var date = model(table("A", input("day", "caseData.day", "string"), output("r", ""),
                rule(List.of("date(day) > date(\"2020-01-01\")"), "1")));
        assertThat(evaluate(date, "A", Map.of("caseData", Map.of("day", LocalDate.of(2021, 1, 1))))).isEqualTo(numbers(1));
    }

    private static final String CUSTOMER = """
            <itemDefinition name="Customer">
              <itemComponent name="vip"><typeRef>boolean</typeRef></itemComponent>
              <itemComponent name="employee"><typeRef>boolean</typeRef></itemComponent>
              <itemComponent name="age"><typeRef>number</typeRef></itemComponent>
              <itemComponent name="least"><typeRef>number</typeRef></itemComponent>
              <itemComponent name="most"><typeRef>number</typeRef></itemComponent>
              <itemComponent name="tier"><typeRef>string</typeRef></itemComponent>
              <itemComponent name="tiers" isCollection="true"><typeRef>string</typeRef></itemComponent>
            </itemDefinition>
            <inputData id="customer" name="customer"><variable name="customer" typeRef="Customer" /></inputData>
            """;

    /** Three customers, each given as a structure and as variables of their own; the last one's vip and age are missing. */
    private static List<Map<String, Object>> customers() {
        var tiers = List.of("gold", "silver");
        return Stream.<Map<String, Object>>of(
                Map.of("vip", true, "employee", false, "age", 18, "least", 1, "most", 10, "tier", "gold", "tiers", tiers),
                Map.of("vip", false, "employee", false, "age", 5, "least", 1, "most", 10, "tier", "none", "tiers", tiers),
                Map.of("employee", true, "least", 1, "most", 10, "tier", "gold", "tiers", List.of()))
                .map(customer -> {
                    var variables = new HashMap<>(customer);
                    variables.put("customer", customer);
                    return Map.copyOf(variables);
                }).toList();
    }

    /** Words that could be one name in DMN, which Camunda 7 always reads as an expression. */
    @ParameterizedTest
    @CsvSource({
            "vip or employee,                          true,  false, true",
            "vip and employee,                         false, false, null",
            "age between 18 and 65,                    true,  false, null",
            "age between least and most,               false, true,  null",
            "tier in tiers,                            true,  false, false",
            "customer.vip or customer.employee,        true,  false, true",
            "customer.vip and employee,                false, false, null",
            "customer.age between 18 and 65,           true,  false, null",
            "customer.age between customer.least and customer.most, false, true, null",
            "customer.tier in customer.tiers,          true,  false, false",
            "customer.vip or customer.age between 1 and 9 and tier in customer.tiers, true, false, null"})
    void an_expression_of_words_alone_is_no_name(String expression, String first, String second, String third) {
        var expected = List.of(first, second, third);
        for (var typeRef : List.of("", "boolean")) {
            for (var declared : List.of("", CUSTOMER)) {
                var conversion = convert(model(declared, table("A", input(expression, typeRef), output("r", "string"),
                        rule(List.of("true"), "\"true\""), rule(List.of("false"), "\"false\""), rule(List.of("null"), "\"null\""),
                        rule(List.of("? = true"), "\"true\""))));
                assertThat(conversion.isComplete()).isTrue();
                assertThat(conversion.dmn()).contains("<text>" + expression + "</text>");
                for (int i = 0; i < expected.size(); i++) {
                    var results = expected.get(i).equals("true") ? List.of("true", "true") : List.of(expected.get(i));
                    assertThat(graph(conversion).evaluate("A", customers().get(i))).isEqualTo(results);
                }
            }
        }
    }

    @ParameterizedTest
    @CsvSource({
            "vip or employee,                      true,  true",
            "customer.vip and customer.employee,   true,  false",
            "customer.age between 18 and 65,       true,  false",
            "customer.tier in customer.tiers,      true,  true",
            "not(customer.vip or employee),        false, false"})
    void nor_is_an_entry_of_words_alone(String entry, boolean first, boolean third) {
        var graph = graph(convert(model(table("A", input("x", "boolean"), output("r", ""), rule(List.of(entry), "1")))));
        var results = new ArrayList<Object>();
        for (var customer : List.of(customers().getFirst(), customers().getLast())) {
            var input = new HashMap<>(customer);
            input.put("x", false);
            results.add(graph.evaluate("A", input));
        }
        assertThat(results).isEqualTo(Arrays.asList(first ? numbers(1) : null, third ? numbers(1) : null));
    }

    /** Camunda 7 takes {@code tiers or vip} for the list, so that it gives what {@code vip} is. */
    @Test
    void more_after_in_and_a_list_is_reported_unless_it_is_told_apart() {
        var conversion = convert(model(literal("A", "a", "", "tier in tiers or vip")));
        assertThat(conversion.changes()).contains("NOT CONVERTED: decision 'A': 'tier in tiers or vip' has more after 'in' and a list, which "
                + "Camunda 7 reads as part of that list: put the test in parentheses, as '(a in list) or b', if it is not");
        var table = table("A", input("vip", "boolean"), output("r", ""), rule(List.of("customer.tier in tiers and vip"), "1"));
        assertThat(convert(model(table)).changes()).anyMatch(line -> line.startsWith("NOT CONVERTED: decision 'A', rule 1, input 1 'vip': "));
        var apart = model(table("A", input("(tier in tiers) or vip", "boolean"), output("r", ""), rule(List.of("true"), "1")));
        assertThat(convert(apart).isComplete()).isTrue();
        assertThat(evaluate(apart, "A", Map.of("tier", "gold", "tiers", List.of("gold"), "vip", false))).isEqualTo(numbers(1));
    }

    @Test
    void such_an_expression_reads_the_outputs_of_other_decisions() {
        var dmn = model(table("Kinds", input("kind", "string"), output("vip", "boolean"), output("employee", "boolean"),
                rule(List.of("\"v\""), "true", "false"), rule(List.of("not(\"v\")"), "false", "false")).replace("COLLECT", "FIRST"),
                requiring(table("A", input("vip or employee", ""), output("r", ""), rule(List.of("true"), "1"), rule(List.of("false"), "2")),
                        "Kinds"));
        assertThat(evaluate(dmn, "A", Map.of("kind", "v"))).isEqualTo(numbers(1));
        assertThat(evaluate(dmn, "A", Map.of("kind", "w"))).isEqualTo(numbers(2));
    }

    @Test
    void a_list_that_no_column_holds_is_read_by_the_entries() {
        var dmn = model(table("A", input("dates", "if first = null then [] else [first, second]", ""), output("r", ""),
                rule(List.of("some d in dates satisfies d > 5"), "1"), rule(List.of("-"), "2")));
        var conversion = convert(dmn);
        assertThat(conversion.dmn()).contains("<text>true /* dates */</text>", "{dates: if first = null then [] else [first, second], test: ");
        assertThat(conversion.changes()).contains("decision 'A', input 1 'if first = null then [] else [first, second]': its value may be of any "
                + "type, which no input of DMN's tables holds: it is now 'true', and each entry is true where Camunda 7 has it satisfied by "
                + "'if first = null then [] else [first, second]'");
        assertThat(graph(conversion).evaluate("A", Map.of("first", 1, "second", 6))).isEqualTo(numbers(1, 2));
        assertThat(graph(conversion).evaluate("A", Map.of("first", 1, "second", 2))).isEqualTo(numbers(2));
        assertThat(graph(conversion).evaluate("A", Map.of())).isEqualTo(numbers(2));
    }

    /** As Camunda 7 has an entry satisfied by what it equals, and by what its list holds. */
    @Test
    void a_list_matches_one_written_in_the_entry() {
        var dmn = model(table("A", input("v", ""), output("r", ""), rule(List.of("[1, 2]"), "1"), rule(List.of("not([1, 2])"), "2"),
                rule(List.of("count(v) = 2"), "3")));
        assertThat(evaluate(dmn, "A", Map.of("v", List.of(1, 2)))).isEqualTo(numbers(1, 3));
        assertThat(evaluate(dmn, "A", Map.of("v", 2))).isEqualTo(numbers(1));
        assertThat(evaluate(dmn, "A", Map.of("v", 3))).isEqualTo(numbers(2));
    }

    @Test
    void two_inputs_of_one_expression_each_test_it() {
        var dmn = model(table("A", input("v", "string"), input("v", "string"), output("r", ""), rule(List.of("not(\"a\")", "not(\"b\")"), "1")));
        assertThat(evaluate(dmn, "A", Map.of("v", "x"))).isEqualTo(numbers(1));
        assertThat(evaluate(dmn, "A", Map.of("v", "b"))).isNull();
        // as two types, which no table of Praecepta's reads one name as
        var types = model(table("A", input("v", "string"), input("v", "integer"), output("r", ""),
                rule(List.of("\"5\"", "> 4"), "1")));
        assertThat(evaluate(types, "A", Map.of("v", "5"))).isEqualTo(numbers(1));
    }

    // ---- conditions -----------------------------------------------------------------------------------

    /**
     * Entries that are conditions, with what Camunda 7.24 gave for each value of the input ({@code x}, {@code q} and null for a
     * string, true, false and null for a boolean) and of {@code w}: null, 5, 0, true, false and {@code x}. The input's value is
     * {@code iv} to Camunda; where the type is none, the input has no expression but that name.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            string  | w > 1                    | -1---- -1---- 11-111
            string  | w > 1 and w < 9          | -1---- -1---- 11-111
            string  | w > 1, "x"               | 111111 -1---- 11-111
            string  | not(w > 1)               | 1-1111 1-1111 --1---
            string  | not("x", w > 1)          | ------ 1-1111 --1---
            string  | (w > 1)                  | -1---- -1---- 11-111
            string  | w                        | ---1-1 ---1-- 1--1--
            string  | not(w)                   | 1---1- 1---11 -11-11
            string  | ? = "x"                  | 111111 ------ ------
            string  | not(? = "x")             | ------ 111111 111111
            string  | starts with(?, "x")      | 111111 ------ ------
            string  | iv = "x"                 | 111111 ------ ------
            string  | iv = "x" and w > 1       | -1---- ------ ------
            string  | not(iv = "x")            | ------ 111111 111111
            boolean | w > 1                    | -1---- -11--- 11-111
            boolean | w > 1 and w < 9          | -1---- -11--- 11-111
            boolean | not(w > 1)               | 1-1111 1--111 --1---
            boolean | w                        | ---1-- ---11- 1--1--
            boolean | not(w)                   | 1---1- 1----- -11-11
            boolean | ? and w > 1              | -1---- ------ ------
            boolean | not(?)                   | ------ 111111 ------
            boolean | not(true)                | ------ ------ ------
            boolean | not(false)               | 111111 ------ 111111
            boolean | iv or w > 1              | 111111 -11--- 111111
            boolean | true, w > 1              | 111111 111111 111111
            boolean | w > 1, true              | 111111 -11--- 11-111
            boolean | false, true              | 111111 111111 ------
            none    | w > 1                    | -1---- -1---- 11-111
            none    | w > 1 and w < 9          | -1---- -1---- 11-111
            none    | w > 1, "x"               | 111111 -1---- 11-111
            none    | not(w > 1)               | 1-1111 1-1111 --1---
            none    | not("x", w > 1)          | ------ 1-1111 --1---
            none    | w                        | ---1-1 ---1-- 1--1--
            none    | not(w)                   | 1---1- 1---11 -11-11
            none    | ? = "x"                  | 111111 ------ ------
            none    | not(? = "x")             | ------ 111111 111111
            none    | starts with(?, "x")      | 111111 ------ ------
            none    | iv = "x" and w > 1       | -1---- ------ ------
            none    | not(iv = "x")            | ------ 111111 111111
            """)
    void a_condition_is_satisfied_as_in_Camunda(String type, String entry, String expected) {
        boolean expression = !type.equals("none");
        var conversion = convert(model(table("A", input("iv", expression ? "v" : "", expression ? type : ""), output("r", "string"),
                rule(List.of(entry), "\"matches\""))));
        assertThat(conversion.isComplete()).as("%s", conversion.changes()).isTrue();
        var graph = graph(conversion);
        var given = new StringBuilder();
        for (var value : type.equals("boolean") ? Arrays.asList(true, false, null) : Arrays.asList("x", "q", null)) {
            for (var w : Arrays.asList(null, 5, 0, true, false, "x")) {
                var input = new HashMap<String, Object>();
                input.put(expression ? "v" : "iv", value);
                input.put("w", w);
                given.append(graph.evaluate("A", input) == null ? '-' : '1');
            }
            given.append(' ');
        }
        assertThat(given.toString().strip()).as(conversion.dmn()).isEqualTo(expected);
    }

    @Test
    void a_condition_is_named_by_its_rule_and_input() {
        var conversion = convert(model(table("A", input("v", "string"), output("r", ""), rule(ANY, "1"),
                rule(List.of("\"a,b\", w > 1 // c"), "2"))));
        assertThat(conversion.dmn()).contains("<text>\"a,b\", list contains([true, ?], w &gt; 1 /* c */)</text>");
        assertThat(conversion.changes()).contains("decision 'A', rule 2, input 1 'v': the condition '\"a,b\", w > 1 // c' is now satisfied when it "
                + "is true, as in Camunda 7; DMN compares its value with the input");
    }

    /** What both engines read alike stays as it is, for the reader and for the table's index. */
    @ParameterizedTest
    @ValueSource(strings = {"\"a\", \"b\"", "not(\"a\")", "null", "-", "[\"a\"..\"c\"]", "]\"a\"..\"c\"[", "> \"a\"", "? = \"a\"",
        "if w > 1 then \"a\" else \"b\"", "[\"a\", \"b\"]"})
    void a_test_of_the_input_is_left(String entry) {
        var conversion = convert(model(table("A", input("v", "string"), output("r", ""), rule(List.of(entry), "1"))));
        assertThat(conversion.changes()).noneMatch(line -> line.contains("condition"));
        assertThat(conversion.isComplete()).isTrue();
    }

    // ---- required decisions ---------------------------------------------------------------------------

    private static final String NO_VARIABLE = "NOT CONVERTED: decision '%s': reads '%s', a variable in Camunda 7, where a decision's value has the "
            + "name of its output: in DMN it is the value of the decision of that name";

    @Test
    void an_output_read_by_its_name_gets_a_decision_of_that_name() {
        var dmn = model(
                requiring(table("Main", input("code", "string"), output("r", ""), rule(List.of("\"c\""), "name")), "Work out codes"),
                table("Work out codes", input("v", "string"), output("code", "string"), output("name", "string"), rule(ANY, "\"c\"", "v"))
                        .replace("COLLECT", "FIRST"));
        var conversion = convert(dmn);
        assertThat(conversion.changes()).contains("decision 'Main': reads 'code', an output of decision 'Work out codes': it now requires a "
                + "decision of that name, added to the file, which gives it");
        assertThat(conversion.dmn()).contains("<decision id=\"decision_code\" name=\"code\">", "<text>Work out codes.code</text>",
                "<requiredDecision href=\"#decision_name\" />");
        assertThat(graph(conversion).decisions()).containsExactly("Main", "Work out codes", "code", "name");
        assertThat(convert(conversion.dmn()).changes()).isEmpty();
        assertThat(graph(conversion).evaluate("Main", Map.of("v", "x"))).isEqualTo(List.of("x"));
    }

    @Test
    void a_table_of_several_matches_gives_a_list_and_none_gives_null() {
        var dmn = model(requiring(table("Main", input("v", "string"), output("r", ""), rule(ANY, "code")), "Codes"),
                table("Codes", input("v", "string"), output("code", "string"), rule(List.of("\"x\""), "\"1\""), rule(List.of("\"x\""), "\"2\"")));
        assertThat(evaluate(dmn, "Main", Map.of("v", "x"))).isEqualTo(List.of(List.of("1", "2")));
        assertThat((List<?>) evaluate(dmn, "Main", Map.of("v", "q"))).containsOnlyNulls().hasSize(1);
    }

    @Test
    void a_literal_expression_is_read_by_its_variables_name() {
        var dmn = model(requiring(literal("Main", "main", "", "doubled + 1"), "Double it"), literal("Double it", "doubled", "", "n * 2"));
        assertThat(evaluate(dmn, "Main", Map.of("n", 4))).isEqualTo(new BigDecimal(9));
    }

    @Test
    void an_output_of_a_decision_required_indirectly_is_read_too() {
        var dmn = model(requiring(literal("Main", "main", "", "a + b"), "Middle"), requiring(literal("Middle", "b", "", "a * 10"), "First"),
                literal("First", "a", "", "n"));
        var conversion = convert(dmn);
        assertThat(conversion.changes()).contains("decision 'Main': reads 'a', an output of decision 'First': it now requires a decision of that "
                + "name, added to the file, which gives it");
        assertThat(graph(conversion).evaluate("Main", Map.of("n", 2))).isEqualTo(new BigDecimal(22));
    }

    @Test
    void an_output_whose_name_another_element_has_is_reported() {
        var line = "NOT CONVERTED: decision 'Main': reads 'code', in Camunda 7 the output of decision 'Codes', but another element of the file has "
                + "that name";
        var codes = table("Codes", input("v", "string"), output("code", "string"), rule(ANY, "\"c\""));
        var conversion = convert(model(requiring(literal("Main", "main", "", "code"), "Codes"), codes, literal("code", "x", "", "1")));
        assertThat(conversion.changes()).contains(line);
        // the case of a decision that requires both: Camunda 7 reads the output, DMN the input data
        var data = "<inputData id=\"code\" name=\"code\" />";
        var both = literal("Main", "main", "", "code").replace("<literal", "<informationRequirement><requiredInput href=\"#code\" />"
                + "</informationRequirement><literal");
        assertThat(convert(model(data, requiring(both, "Codes"), codes)).changes()).contains(line);
        var two = codes.replace("\"Codes\"", "\"code\"").replace("<rule>", output("name", "") + "<rule>").replace("</rule>",
                "<outputEntry><text>1</text></outputEntry></rule>");
        assertThat(convert(model(requiring(literal("Main", "main", "", "code"), "code"), two)).changes()).contains("NOT CONVERTED: decision 'Main': "
                + "reads 'code', in Camunda 7 the output of decision 'code', but in DMN that decision's name is that of all its outputs together");
    }

    /** In Camunda 7 a decision's value has the name of its output, and its own name is that of a variable. */
    @Test
    void the_name_of_a_required_decision_that_is_not_its_outputs_is_reported() {
        var risk = table("risk", input("age", "integer"), output("level", "string"), rule(List.of("> 60"), "\"high\""));
        var conversion = convert(model(requiring(literal("A", "a", "", "if level = \"high\" then risk else level"), "risk"), risk));
        assertThat(conversion.changes()).contains(NO_VARIABLE.formatted("A", "risk", "risk"));
        assertThat(convert(model(requiring(literal("A", "a", "", "fee"), "fee"), literal("fee", "amount", "", "10"))).changes())
                .containsExactly(NO_VARIABLE.formatted("A", "fee", "fee"));
        assertThat(convert(model(requiring(literal("A", "a", "", "fee"), "fee"), literal("fee", "fee", "", "10"))).changes()).isEmpty();
        // though it is as the decisions are that the converter adds
        assertThat(convert(model(requiring(literal("amount", "amount", "", "fee"), "fee"), literal("fee", "amount", "", "10"))).changes())
                .containsExactly(NO_VARIABLE.formatted("amount", "fee", "fee"));
    }

    /** Camunda 7 gives the list of the entries that are not blank. */
    @Test
    void blank_entries_in_a_list_that_a_decision_reads_are_reported() {
        var docs = table("Docs", input("age", "integer"), output("doc", "string"), output("note", "string"), rule(List.of("> 10"), "\"id\"", ""),
                rule(List.of("> 20"), "\"passport\"", "\"bring it\""));
        var conversion = convert(model(requiring(literal("A", "a", "", "count(note) + count(doc)"), "Docs"), docs));
        assertThat(conversion.changes()).filteredOn(line -> line.startsWith("NOT CONVERTED")).containsExactly("NOT CONVERTED: decision 'A': reads "
                + "'note', a list that holds a null for each blank entry of decision 'Docs': Camunda 7 leaves those out");
        assertThat(convert(model(requiring(literal("A", "a", "", "note"), "Docs"), docs.replace("COLLECT", "FIRST"))).isComplete()).isTrue();
        var named = table("note", input("age", "integer"), output("note", "string"), rule(ANY, ""));
        assertThat(convert(model(requiring(literal("A", "a", "", "count(note)"), "note"), named)).isComplete()).isFalse();
    }

    @Test
    void an_output_that_two_decisions_give_is_reported() {
        var two = table("Two", input("v", "string"), output("code", ""), rule(List.of("\"x\""), "2"));
        var conversion = convert(model(requiring(literal("Main", "main", "", "code"), "One", "Two"), literal("One", "code", "", "1"), two));
        assertThat(conversion.changes()).contains("NOT CONVERTED: decision 'Main': reads 'code', an output of 2 decisions, the last of which is "
                + "decision 'Two': Camunda 7 reads the last that has a value");
        // a literal expression always has one
        assertThat(evaluate(model(requiring(literal("Main", "main", "", "code"), "Two", "One"), literal("One", "code", "", "1"), two), "Main",
                Map.of("v", "x"))).isEqualTo(BigDecimal.ONE);
    }

    @Test
    void an_output_of_a_decision_whose_name_FEEL_cannot_read_is_reported() {
        var conversion = convert(model(requiring(literal("Main", "main", "", "code"), "1st step"), literal("1st step", "code", "", "1")));
        assertThat(conversion.changes()).contains("NOT CONVERTED: decision 'Main': reads 'code', an output of decision '1st step', whose name FEEL "
                + "cannot read");
    }

    /** Camunda 7 evaluates One before Two for Main, and Two then reads One's output, which it reads in no other evaluation. */
    @Test
    void an_output_a_decision_reads_only_when_another_requires_both_is_reported() {
        var conversion = convert(model(requiring(literal("Main", "main", "", "b"), "One", "Two"), literal("One", "a", "", "1"),
                literal("Two", "b", "", "a")));
        assertThat(conversion.changes()).anyMatch(line -> line.startsWith("NOT CONVERTED: decision 'Two': reads 'a', which decision 'One' gives in "
                + "Camunda 7 when it is evaluated before"));
        var reversed = convert(model(requiring(literal("Main", "main", "", "b"), "Two", "One"), literal("One", "a", "", "1"),
                literal("Two", "b", "", "a")));
        assertThat(reversed.isComplete()).isTrue();
    }

    @Test
    void decisions_that_require_each_other_are_reported() {
        var conversion = convert(model(requiring(literal("A", "a", "", "b"), "B"), requiring(literal("B", "b", "", "a"), "A")));
        assertThat(conversion.changes()).anyMatch(line -> line.startsWith("NOT CONVERTED: the file: decisions 'A'"));
    }

    // ---- input data -----------------------------------------------------------------------------------

    @Test
    void what_nothing_declares_becomes_input_data_once() {
        var conversion = convert(model(table("A", input("caseData.status", "string"), output("r", ""),
                rule(ANY, "caseData.amount + extra")), literal("B", "b", "", "extra")));
        assertThat(conversion.dmn()).contains("""
                  <inputData id="inputData_extra" name="extra">
                    <variable name="extra" />
                  </inputData>
                """).containsOnlyOnce("<inputData id=\"inputData_caseData\" name=\"caseData\">");
        assertThat(conversion.changes()).containsExactly(
                "decision 'A': reads 'caseData', which the file does not declare: it is now input data, which it requires",
                "decision 'A': reads 'extra', which the file does not declare: it is now input data, which it requires",
                "decision 'B': reads 'extra', which the file does not declare: it is now input data, which it requires");
        assertThat(graph(conversion).evaluate("A", Map.of("caseData", Map.of("amount", 1), "extra", 2))).isEqualTo(numbers(3));
    }

    @Test
    void input_data_the_file_has_gets_the_requirement_missing() {
        var conversion = convert(model("<inputData id=\"i\" name=\"n\"><variable name=\"n\" typeRef=\"number\" /></inputData>",
                literal("A", "a", "", "n + 1")));
        assertThat(conversion.dmn()).contains("<requiredInput href=\"#i\" />").containsOnlyOnce("<inputData");
        assertThat(conversion.changes()).containsExactly("decision 'A': reads the input data 'n', which it does not require: added the "
                + "requirement");
    }

    @Test
    void input_data_without_an_id_gets_one_to_be_required_by() {
        var conversion = convert(model("<inputData name=\"the n\" />", "<inputData name=\"n\" />", literal("A", "a", "", "n")));
        assertThat(conversion.dmn()).contains("<inputData id=\"inputData_n\" name=\"n\" />", "<requiredInput href=\"#inputData_n\" />");
        assertThat(conversion.changes()).containsExactly(
                "decision 'A': reads the input data 'n', which it does not require: added the requirement",
                "inputData 'n': had no id: it is now 'inputData_n'");
        assertThat(graph(conversion).evaluate("A", Map.of("n", "x"))).isEqualTo("x");
    }

    @Test
    void the_type_of_input_data_counts_where_the_requirement_is_missing_too() {
        var conversion = convert(model("<inputData id=\"i\" name=\"n\"><variable name=\"n\" typeRef=\"date\" /></inputData>",
                literal("A", "a", "string", "n")));
        assertThat(conversion.dmn()).contains("<text>string(n)</text>");
        assertThat(convert(conversion.dmn()).changes()).isEmpty();
    }

    /** An id is that of one element in all of the file, rules and diagrams included. */
    @Test
    void new_ids_are_those_of_no_element_of_the_file() {
        var conversion = convert(model(table("A", input("v", "string"), output("r", ""), rule(ANY, "1").replace("<rule", "<rule id=\"inputData_v\"")),
                "<inputData id=\"inputData_v_2\" name=\"other\" />", "<inputData name=\"n\u00e9\" />", "<inputData name=\"n\u00e8\" />",
                literal("B", "b", "", "n\u00e9 + n\u00e8")));
        assertThat(conversion.dmn()).contains("<inputData id=\"inputData_v_3\" name=\"v\">", "<inputData id=\"inputData_n_\" name=\"n\u00e9\" />",
                "<inputData id=\"inputData_n__2\" name=\"n\u00e8\" />").containsOnlyOnce("id=\"inputData_v\"");
    }

    @Test
    void new_elements_go_where_the_schema_has_them_with_ids_of_their_own() {
        var conversion = convert(model(
                decision("inputData_n", "<variable name=\"a\" /><authorityRequirement><requiredAuthority href=\"#k\" /></authorityRequirement>"
                        + "<literalExpression><text>n</text></literalExpression>"),
                "<knowledgeSource id=\"k\" name=\"k\" />", "<textAnnotation id=\"t\"><text>n</text></textAnnotation>"));
        assertThat(conversion.dmn()).containsSubsequence("<variable name=\"a\" />", "<informationRequirement>", "#inputData_n_2",
                "<authorityRequirement>",
                "<knowledgeSource", "<inputData id=\"inputData_n_2\" name=\"n\">", "<textAnnotation");
        assertThat(conversion.isComplete()).isTrue();
    }

    /** A function, a parameter, a variable of for, some and every, a context's entry and item are names of their own. */
    @ParameterizedTest
    @ValueSource(strings = {"sort([2, 1], function(x, y) x < y)", "for i in [1, 2] return i", "some i in [1, 2] satisfies i > 1",
        "{a: 1, b: a}.b", "[1, 2][item > 1]", "{f: abs}.f(-1)", "\"n\" /* n */"})
    void a_name_an_expression_has_itself_is_not_declared(String expression) {
        assertThat(convert(model(literal("A", "a", "", expression))).dmn()).doesNotContain("inputData");
    }

    @Test
    void the_name_of_a_decision_it_does_not_require_is_reported() {
        var conversion = convert(model(literal("A", "a", "", "B"), literal("B", "b", "", "1")));
        assertThat(conversion.dmn()).doesNotContain("inputData");
        assertThat(conversion.changes()).containsExactly(NO_VARIABLE.formatted("A", "B", "B"));
    }

    /** In both engines a name within a filter is an entry of the element, or else a variable, which DMN has to declare. */
    @Test
    void a_name_read_within_a_filter_is_declared_with_what_to_check() {
        var conversion = convert(model(literal("A", "a", "", "count(hearings[kind = wanted])")));
        assertThat(conversion.changes()).contains("decision 'A': reads 'wanted', which the file does not declare: it is now input data, which it "
                + "requires; within a filter it is first an entry of the list's elements, and if it is never anything else, remove the input data");
        assertThat(graph(conversion).evaluate("A", Map.of("wanted", "x", "hearings", List.of(Map.of("kind", "x"), Map.of("kind", "y")))))
                .isEqualTo(new BigDecimal(1));
    }

    @Test
    void an_input_may_have_a_functions_name_unless_the_decision_calls_the_function() {
        var dmn = model(table("A", input("count", "integer"), output("r", ""), rule(List.of("> 2"), "count + 1")));
        assertThat(evaluate(dmn, "A", Map.of("count", 3))).isEqualTo(numbers(4));
        var calls = convert(model(table("A", input("date", "string"), output("r", ""), rule(ANY, "string(date(\"2020-01-01\"))"))));
        assertThat(calls.changes()).contains("NOT CONVERTED: decision 'A': reads 'date', a name it also calls as a function, or that FEEL does not "
                + "read");
    }

    // ---- what is not converted ------------------------------------------------------------------------

    /**
     * Camunda 7 compares the value of an entry that did not come to read {@code ?} with the input: of no element at all,
     * {@code some} is false, which a false input is.
     */
    @Test
    void a_quantifier_that_may_not_come_to_read_the_input_is_reported() {
        for (var entry : List.of("some i in l satisfies i = ?", "not(every i in l satisfies ? > i)")) {
            for (var type : List.of("boolean", "")) {
                var dmn = model(table("A", input("v", type), output("r", ""), rule(List.of(entry), "1"), rule(List.of("x"), "1")));
                assertThat(convert(dmn).changes()).contains("NOT CONVERTED: decision 'A', rule 1, input 1 'v': '" + entry + "' reads the input "
                        + "only if the list has an element: where it has none, Camunda 7 compares the value of the entry with the input");
            }
        }
        for (var entry : List.of("some i in ? satisfies i = 1", "some i in l satisfies i = v", "\"satisfies\" = ?")) {
            assertThat(convert(model(table("A", input("v", "string"), output("r", ""), rule(List.of(entry), "1")))).isComplete()).isTrue();
        }
    }

    private static final String NO_FUNCTION = "no function of DMN, which gives null or an error here: the result differs if Camunda 7 has it, or "
            + "your application, and may still agree if neither does";

    @ParameterizedTest
    @ValueSource(strings = {"is empty", "is defined", "trim"})
    void a_function_of_Camundas_FEEL_alone_is_left_and_reported(String function) {
        var conversion = convert(model(literal("A", "a", "", function + "(v)")));
        assertThat(conversion.dmn()).contains("<text>" + function + "(v)</text>");
        assertThat(conversion.isComplete()).isFalse();
        assertThat(conversion.changes()).contains("NOT CONVERTED: decision 'A': calls '" + function + "', " + NO_FUNCTION);
    }

    @Test
    void such_a_function_in_an_input_entry_is_reported_with_its_rule() {
        assertThat(convert(model(table("A", input("v", "string"), output("r", ""), rule(List.of("\"a\", trim(?) = \"b\""), "1")))).changes())
                .contains("NOT CONVERTED: decision 'A', rule 1, input 1 'v': calls 'trim', " + NO_FUNCTION);
    }

    @Test
    void another_language_than_FEEL_is_left_and_reported() {
        var dmn = model(table("A", input("v", "string").replace("<inputExpression", "<inputExpression expressionLanguage=\"juel\""),
                output("r", ""),
                rule(List.of("w > 1"), "1")));
        var conversion = convert(dmn);
        assertThat(conversion.dmn()).isEqualTo(dmn);
        assertThat(conversion.changes()).containsExactly("NOT CONVERTED: decision 'A', input 1 'v': is in 'juel', not in FEEL: write it in FEEL");
        assertThat(convert(dmn.replace("\"juel\"", "\"feel\"")).isComplete()).isTrue();
        assertThat(convert(dmn.replace(" expressionLanguage=\"juel\"", "").replace("namespace=", "expressionLanguage=\"groovy\" "
                + "namespace=")).changes())
                .contains("NOT CONVERTED: decision 'A', rule 1, output 1: is in 'groovy', not in FEEL: write it in FEEL");
    }

    @Test
    void an_expression_that_is_not_FEEL_is_reported_and_the_rest_converted() {
        var conversion = convert(model(literal("A", "a", "", "`my name`"), literal("B", "b", "", "n")));
        assertThat(conversion.changes()).hasSize(2).first().asString().startsWith("NOT CONVERTED: decision 'A': ");
        assertThat(conversion.changes().getLast()).startsWith("decision 'B': reads 'n'");
    }

    @Test
    void an_import_is_reported_and_what_its_names_are_is_left_open() {
        var conversion = convert(model("<import name=\"lib\" namespace=\"urn:lib\" importType=\"" + Files7.DMN_1_3 + "\" />",
                literal("A", "a", "", "lib.x")));
        assertThat(conversion.dmn()).doesNotContain("inputData");
        assertThat(conversion.changes()).containsExactly("NOT CONVERTED: the file: imports another model, which Camunda 7 does not do: what its "
                + "decisions read is not checked");
    }

    /** The engine's reader throws an IllegalArgumentException for this one. */
    @Test
    void a_model_the_engine_does_not_take_is_reported() {
        var conversion = convert(model("<businessKnowledgeModel id=\"f\" name=\"f\"><encapsulatedLogic><formalParameter name=\"p\" />"
                + "<formalParameter name=\"p\" /><literalExpression><text>p</text></literalExpression></encapsulatedLogic>"
                + "</businessKnowledgeModel>"));
        assertThat(conversion.changes()).singleElement().asString().startsWith("NOT CONVERTED: the file: Praecepta does not read it: ")
                .contains("two parameters named 'p'");
    }

    /** Whatever keeps it from being evaluated: here a cycle of the decisions it requires, whose lines name those alone. */
    @Test
    void every_decision_that_Praecepta_does_not_evaluate_is_reported() {
        var dmn = model(requiring(literal("A", "a", "", "1"), "B"), requiring(literal("B", "b", "", "1"), "C"),
                requiring(literal("C", "c", "", "1"), "B"), literal("D", "d", "", "1"));
        var conversion = convert(dmn);
        var graph = graph(conversion);
        for (var decision : graph.decisions()) {
            assertThat(conversion.changes().stream().anyMatch(line -> line.startsWith("NOT CONVERTED: decision '" + decision + "'")))
                    .isNotEqualTo(graph.canEvaluate(decision));
        }
        assertThat(graph.canEvaluate("A")).isFalse();
        assertThat(conversion.changes()).anyMatch(line -> line.startsWith("NOT CONVERTED: decision 'A': cannot be evaluated: "));
        assertThat(graph.canEvaluate("D")).isTrue();
    }

    @Test
    void a_table_Praecepta_does_not_read_is_reported() {
        var conversion = convert(model(table("A", input("v", "string"), output("r", ""), rule(List.of("-", "-"), "1"))));
        assertThat(conversion.changes()).anyMatch(line -> line.startsWith("NOT CONVERTED: the file: Praecepta does not read it: "));
    }

    /** The engine refuses a file for one entry, whatever else of the file is not converted. */
    @Test
    void that_Praecepta_does_not_read_the_file_is_reported_beside_what_is_not_converted() {
        var refused = table("A", input("v", "string"), output("r", ""), rule(List.of("true"), "1"));
        var line = "NOT CONVERTED: the file: Praecepta does not read it: Decision 'A', rule 1, column 'v': ";
        assertThat(convert(model(refused, literal("B", "b", "", "is empty(v)"))).changes()).anyMatch(change -> change.startsWith(line));
        // the line of the entry itself is enough
        assertThat(convert(model(table("A", input("v", "string"), output("r", ""), rule(List.of("v between 1"), "1")))).changes())
                .anyMatch(change -> change.startsWith("NOT CONVERTED: decision 'A', rule 1, input 1 'v': 'v between 1' is not a valid "))
                .noneMatch(change -> change.startsWith(line));
    }

    /** As DMN reads it: such a text was the name of an input to the engine, which Camunda 7 does not evaluate either. */
    @ParameterizedTest
    @ValueSource(strings = {"customer.age between 18", "customer.vip or", "customer.check in"})
    void words_that_are_no_expression_are_reported(String words) {
        for (var declared : List.of("", CUSTOMER)) {
            for (var table : List.of(table("A", input(words, "boolean"), output("r", ""), rule(List.of("true"), "1")),
                    table("A", input("v", "string"), output("r", ""), rule(List.of(words), "1")))) {
                assertThat(convert(model(declared, table)).changes()).anyMatch(line -> line.startsWith("NOT CONVERTED: decision 'A', ")
                        && line.contains("'" + words + "' is not a valid FEEL expression"));
            }
        }
    }

    private static List<BigDecimal> numbers(int... numbers) {
        return Arrays.stream(numbers).mapToObj(BigDecimal::new).toList();
    }
}
