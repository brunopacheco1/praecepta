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
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Each kind of change, with the result Camunda 7.24 gives for the file as it was. */
class Camunda7ConverterTest {

    private static final List<String> ANY = List.of("-");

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
                "input data 'v': removed the type 'foo', which the file does not define: Camunda 7 ignores it",
                "decision 'A', input 1 'v': removed the type 'json', which the file does not define: Camunda 7 ignores it",
                "decision 'A', output 1 'r': removed the type 'json', which the file does not define: Camunda 7 ignores it",
                "decision 'B': removed the type 'json', which the file does not define: Camunda 7 ignores it");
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
            """)
    void a_string_Camunda_converts_to_its_outputs_type_is_written_as_a_literal(String type, String written, String literal) {
        var table = convert(model(table("A", input("v", "string"), output("r", type), rule(ANY, written))));
        assertThat(table.dmn()).contains("<outputEntry><text>" + literal + "</text>");
        assertThat(table.changes()).contains("decision 'A', rule 1, output 1 'r': the string '" + written + "' is now '" + literal
                + "', as Camunda 7 converts it to the output's type, " + type);
        assertThat(table.isComplete()).isTrue();
        assertThat(convert(model(literal("B", "b", type, written))).dmn()).contains("<literalExpression><text>" + literal + "</text>");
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
    void a_string_where_a_boolean_is_computed_is_reported() {
        var conversion = convert(model(table("A", input("v", "string"), output("r", "boolean"),
                rule(ANY, "if v = \"x\" then \"true\" else \"false\""))));
        assertThat(conversion.isComplete()).isFalse();
        assertThat(conversion.changes()).anyMatch(line -> line.startsWith("NOT CONVERTED: decision 'A': rule 1, output 'r'")
                && line.contains("gives a string, but the output is a boolean"));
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
                "decision 'A': removed the type 'string' of its variable: Camunda 7 ignores it, and the table gives a list");
        assertThat(graph(conversion).evaluate("A", Map.of())).isEqualTo(List.of("c"));

        var single = table.replace("COLLECT", "FIRST");
        var other = convert(model(single.replace("<decisionTable", "<variable name=\"a\" typeRef=\"integer\" /><decisionTable")));
        assertThat(other.changes()).contains(
                "decision 'A': removed the type 'integer' of its variable: Camunda 7 ignores it, and the table gives a value of another type");
        assertThat(convert(model(single.replace("<decisionTable", "<variable name=\"a\" typeRef=\"string\" /><decisionTable"))).changes())
                .noneMatch(line -> line.contains("variable:"));
    }

    @Test
    void a_literal_expressions_value_of_another_type_than_string_is_written_as_text() {
        var conversion = convert(model(literal("A", "a", "string", "1 + 2 // three")));
        assertThat(conversion.dmn()).contains("<text>string(1 + 2 /* three */)</text>");
        assertThat(conversion.changes()).containsExactly("decision 'A': gives a value that is no string: it is now that value's text, as its "
                + "variable's type, 'string', has Camunda 7 write it");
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
                "<text>null /* caseData */ /* input 3 */</text>");
        assertThat(conversion.changes()).contains("decision 'A', input 2: has no expression, and no rule tests it: it is now null",
                "decision 'A', input 3 'caseData': has the expression of another input, so that a comment now tells them apart");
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
        assertThat(conversion.changes()).contains("decision 'A', input 1 'caseData': has no expression, and its entries are conditions: it is "
                + "now 'true', "
                + "and each entry is true where Camunda 7 has it satisfied by 'caseData'");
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
        assertThat(conversion.isComplete()).isFalse();
    }

    @Test
    void its_type_goes_where_an_entry_reads_the_value_in_an_expression() {
        var conversion = convert(model(table("A", input("kind", "", "string"), output("r", ""), rule(List.of("\"x\", ends with(kind, "
                + "\"y\")"), "1"))));
        assertThat(conversion.changes()).contains("decision 'A', input 1 'kind': removed its type 'string', which Camunda 7 ignores here: its "
                + "entries read the value as it is");
        assertThat(convert(conversion.dmn()).changes()).isEmpty();
        assertThat(graph(conversion).evaluate("A", Map.of("kind", "ay"))).isEqualTo(numbers(1));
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
        assertThat(conversion.changes()).anyMatch(line -> line.contains("may give a value that is no string: it is now that value's text"));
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

    @Test
    void a_list_that_no_column_holds_is_read_by_the_entries() {
        var dmn = model(table("A", input("dates", "if first = null then [] else [first, second]", ""), output("r", ""),
                rule(List.of("some d in dates satisfies d > 5"), "1"), rule(List.of("-"), "2")));
        var conversion = convert(dmn);
        assertThat(conversion.dmn()).contains("<text>true /* dates */</text>", "{dates: if first = null then [] else [first, second], test: ");
        assertThat(conversion.changes()).contains("decision 'A', input 1 'if first = null then [] else [first, second]': gives a list or a "
                + "structure, which no input of a table holds: it is now 'true', and each entry is true where Camunda 7 has it satisfied by "
                + "'dates'");
        assertThat(graph(conversion).evaluate("A", Map.of("first", 1, "second", 6))).isEqualTo(numbers(1, 2));
        assertThat(graph(conversion).evaluate("A", Map.of("first", 1, "second", 2))).isEqualTo(numbers(2));
        assertThat(graph(conversion).evaluate("A", Map.of())).isEqualTo(numbers(2));
    }

    @Test
    void two_inputs_of_one_expression_are_told_apart() {
        var dmn = model(table("A", input("v", "string"), input("v", "string"), output("r", ""), rule(List.of("not(\"a\")", "not(\"b\")"), "1")));
        assertThat(convert(dmn).dmn()).contains("<text>v</text>", "<text>v /* input 2 */</text>");
        assertThat(evaluate(dmn, "A", Map.of("v", "x"))).isEqualTo(numbers(1));
        assertThat(evaluate(dmn, "A", Map.of("v", "b"))).isNull();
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
        var conversion = convert(model(requiring(literal("Main", "main", "", "code"), "Codes"),
                table("Codes", input("v", "string"), output("code", "string"), rule(ANY, "\"c\"")), literal("code", "x", "", "1")));
        assertThat(conversion.changes()).contains("NOT CONVERTED: decision 'Main': reads 'code', an output of decision 'Codes', but another "
                + "element has that name");
    }

    @Test
    void an_output_that_two_decisions_give_is_reported() {
        var conversion = convert(model(requiring(literal("Main", "main", "", "code"), "One", "Two"), literal("One", "code", "", "1"),
                literal("Two", "code", "", "2")));
        assertThat(conversion.changes()).contains("NOT CONVERTED: decision 'Main': reads 'code', which decision 'One' and decision 'Two' both "
                + "give");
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
        assertThat(conversion.changes()).containsExactly("NOT CONVERTED: decision 'A': reads 'B', a variable in Camunda 7, but an element it does "
                + "not require has that name");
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

    @ParameterizedTest
    @ValueSource(strings = {"is empty", "is defined", "trim"})
    void a_function_of_Camundas_FEEL_alone_is_left_and_reported(String function) {
        var conversion = convert(model(literal("A", "a", "", function + "(v)")));
        assertThat(conversion.dmn()).contains("<text>" + function + "(v)</text>");
        assertThat(conversion.isComplete()).isFalse();
        assertThat(conversion.changes()).contains("NOT CONVERTED: decision 'A': calls '" + function + "', no function of DMN, which gives null "
                + "or an error here: Camunda 7 may have it, or your application");
    }

    @Test
    void such_a_function_in_an_input_entry_is_reported_with_its_rule() {
        assertThat(convert(model(table("A", input("v", "string"), output("r", ""), rule(List.of("\"a\", trim(?) = \"b\""), "1")))).changes())
                .contains("NOT CONVERTED: decision 'A', rule 1, input 1 'v': calls 'trim', no function of DMN, which gives null or an error here: "
                        + "Camunda 7 may "
                        + "have it, or your application");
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

    @Test
    void a_table_Praecepta_does_not_read_is_reported() {
        var conversion = convert(model(table("A", input("v", "string"), output("r", ""), rule(List.of("-", "-"), "1"))));
        assertThat(conversion.changes()).anyMatch(line -> line.startsWith("NOT CONVERTED: the file: Praecepta does not read it: "));
    }

    private static List<BigDecimal> numbers(int... numbers) {
        return Arrays.stream(numbers).mapToObj(BigDecimal::new).toList();
    }
}
