/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidInputException;

/**
 * The tables of a file whose decisions require no other decision: each evaluated through a graph of its own where it would read
 * its inputs otherwise alone than the model declares them, and alone, as before, where it would not (docs/DMN-CONFORMANCE.md,
 * case 25).
 */
class AloneOrGraphTest {

    private static final String CUSTOMER = """
            <itemDefinition name="tCustomer">
              <itemComponent name="age"><typeRef>number</typeRef></itemComponent>
              <itemComponent name="vip"><typeRef>boolean</typeRef></itemComponent>
              <itemComponent name="employee"><typeRef>boolean</typeRef></itemComponent>
            </itemDefinition>
            """ + input("customer", "tCustomer");
    private static final String AGE = input("age", "number");

    private static String input(String name, String type) {
        return "<inputData id=\"%s\" name=\"%1$s\"><variable name=\"%1$s\"%s/></inputData>".formatted(name,
                type.isEmpty() ? "" : " typeRef=\"" + type + "\"");
    }

    private static String requires(String id) {
        return "<informationRequirement><requiredInput href=\"#" + id + "\"/></informationRequirement>";
    }

    /** A decision that gives {@code yes} where the cell of its one input holds, else {@code no}. */
    private static String decision(String name, String requirements, String column, String type, String cell) {
        return """
                <decision id="d%s" name="%1$s">%s<decisionTable hitPolicy="FIRST">
                  <input><inputExpression typeRef="%s"><text>%s</text></inputExpression></input><output name="o" typeRef="string"/>
                  <rule><inputEntry><text>%s</text></inputEntry><outputEntry><text>"yes"</text></outputEntry></rule>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"no"</text></outputEntry></rule>
                </decisionTable></decision>""".formatted(name, requirements, type, column, cell);
    }

    private static TableSource file(String name, String elements) {
        return TableSource.of(name + ".dmn", content(name, elements));
    }

    /** A decision that needs its model, as it reads {@code age} as a number, and gives {@code output} where that is 18 to 65. */
    private static String between(String name, String requirements, String output) {
        return decision(name, requires("age") + requirements, "age between 18 and 65", "boolean", "true").replace("\"yes\"", output);
    }

    /** A decision's table with a second column. */
    private static String second(String decision, String column, String typeRef, String cell) {
        return decision.replace("</input>", "</input><input><inputExpression" + typeRef + "><text>" + column + "</text></inputExpression></input>")
                .replace("</inputEntry>", "</inputEntry><inputEntry><text>" + cell + "</text></inputEntry>");
    }

    private static byte[] content(String name, String elements) {
        return """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="%1$s" name="%1$s" namespace="urn:%1$s">%2$s</definitions>"""
                .formatted(name, elements).getBytes(StandardCharsets.UTF_8);
    }

    private static Decisions load(String elements) {
        return Decisions.load(List.of(file("m", elements)), Severity.ERROR, false);
    }

    private static final Map<String, String> YES = Map.of("o", "yes");
    private static final Map<String, String> NO = Map.of("o", "no");

    /** The one-table files that took the wrong inputs: each now gives what its model gives. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            customer.age &gt; 17                 | customer.age | 20    | 2
            customer.vip or customer.employee    | customer.vip | true  | false
            """)
    void a_table_that_reads_a_component_is_evaluated_through_its_model(String column, String key, String holds, String fails) {
        var decisions = load(CUSTOMER + decision("D", requires("customer"), column, "boolean", "true"));

        assertThat(decisions.evaluate("D", Map.of(key, holds))).containsExactly(YES);
        assertThat(decisions.evaluate("D", Map.of(key, fails))).containsExactly(NO);
        assertThat(decisions.models()).singleElement().satisfies(model -> assertThat(model.report().issues()).isEmpty());
    }

    @Test
    void a_table_whose_feel_reads_another_type_than_its_column_has_is_evaluated_through_its_model() {
        var between = load(AGE + decision("D", requires("age"), "age between 18 and 65", "boolean", "true"));
        var condition = load(AGE + input("member", "boolean")
                + decision("D", requires("age") + requires("member"), "member", "boolean", "age &gt; 17"));

        assertThat(between.evaluate("D", Map.of("age", "30"))).containsExactly(YES);
        assertThat(between.evaluate("D", Map.of("age", "3"))).containsExactly(NO);
        assertThat(condition.evaluate("D", Map.of("age", "30", "member", "true"))).containsExactly(YES);
        assertThat(condition.evaluate("D", Map.of("age", "3", "member", "true"))).containsExactly(NO);
    }

    @Test
    void a_name_that_holds_a_keyword_is_one_input() {
        var decisions = load(input("terms and conditions", "boolean").replaceFirst("id=\"[^\"]*\"", "id=\"t\"")
                + input("flag", "boolean") + decision("D", requires("t") + requires("flag"), "terms and conditions or flag", "boolean", "true"));

        assertThat(decisions.evaluate("D", Map.of("terms and conditions", "true", "flag", "false"))).containsExactly(YES);
        assertThat(decisions.get("D").describe()).containsEntry("inputData", List.of("terms and conditions", "flag"));
    }

    /** A word such as {@code in} does not change a file whose table worked by a name that the file does not declare. */
    @ParameterizedTest
    @ValueSource(strings = {"customer in debt", "customer in", "customer.vip or gold"})
    void a_name_that_the_file_does_not_declare_stays_the_input_it_was(String column) {
        var decisions = load(CUSTOMER + decision("D", requires("customer"), column, "boolean", "true"));

        assertThat(decisions.models()).isEmpty();
        assertThat(decisions.evaluate("D", Map.of(column, "true"))).containsExactly(YES);
        assertThat(decisions.evaluate("D", Map.of(column, "false"))).containsExactly(NO);
        if (!column.equals("customer in")) { // which no model has, as FEEL cannot read it
            assertThat(decisions.get("D").report().issues()).extracting(Issue::toString).singleElement().asString()
                    .startsWith("WARNING decision 'D' is evaluated alone").contains("none of its information requirements provides");
        }
    }

    /** The other tables of a file are what they were: their inputs, their engine and the form of their answers. */
    @Test
    void a_table_beside_one_that_needs_its_model_is_evaluated_alone() {
        var decisions = load(CUSTOMER + AGE + input("member", "") + decision("D", requires("customer"), "customer.age &gt; 17", "boolean", "true")
                + decision("Fee", requires("member"), "not(member)", "boolean", "true")
                + decision("Task", requires("age"), "age", "number", "&gt; 17").replace("\"yes\"", "{\"delay\": 1, \"unit\": \"d\"}")
                + decision("None", requires("age"), "age", "number", "&gt; 17").replace("\"yes\"", "null"));

        assertThat(decisions.models()).singleElement().satisfies(model -> assertThat(model.graph().decisions()).containsExactly("D"));
        assertThat(decisions.evaluate("D", Map.of("customer.age", "20"))).containsExactly(YES);
        assertThat(decisions.evaluate("Fee", Map.of("member", "false"))).containsExactly(YES);
        assertThat(decisions.evaluate("Task", Map.of("age", "20"))).containsExactly(Map.of("o", "{\"delay\": 1, \"unit\": \"d\"}"));
        assertThat(decisions.evaluate("None", Map.of("age", "20"))).containsExactly(Collections.singletonMap("o", null));
        assertThat(List.of("Fee", "Task", "None")).allSatisfy(name -> {
            assertThat(decisions.get(name).model()).isNull();
            assertThat(decisions.get(name).engine()).isNotNull();
        });
    }

    /** Each table that needs its model has a graph of its own, so that no decision of the file changes another's types. */
    @Test
    void an_input_data_without_a_type_has_in_each_table_the_type_it_has_there_alone() {
        var decisions = load(AGE + input("amount", "")
                + between("Number", requires("amount"), "amount * 2").replace("typeRef=\"string\"", "typeRef=\"number\"").replace("\"no\"", "0")
                + between("Text", requires("amount"), "amount + \"!\""));

        assertThat(decisions.evaluate("Number", Map.of("age", "30", "amount", "60"))).containsExactly(Map.of("o", "120"));
        assertThat(decisions.evaluate("Text", Map.of("age", "30", "amount", "60"))).containsExactly(Map.of("o", "60!"));
        assertThat(decisions.models()).hasSize(2).allSatisfy(model -> assertThat(model.report().issues()).isEmpty());
    }

    /** Text given for an input data without a type is a string, which the report says where FEEL cannot do with one. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            customer.age &gt; 17     | boolean | true
            age between 18 and 65    | boolean | customer &gt; 5
            age between 18 and 65    | boolean | customer.age &gt; 5
            """)
    void an_input_data_whose_type_is_not_known_is_reported(String column, String type, String cell) {
        var decisions = load(AGE + input("customer", "") + decision("D", requires("customer") + requires("age"), column, type, cell));

        assertThat(decisions.models()).singleElement().satisfies(model -> assertThat(model.report().issues()).singleElement().satisfies(issue -> {
            assertThat(issue.kind()).isEqualTo(Kind.NEEDS_MODEL);
            assertThat(issue.toString()).startsWith("WARNING decision 'D' reads input data 'customer', which declares no type")
                    .endsWith("declare its type");
        }));
    }

    @Test
    void an_input_data_without_a_type_that_is_only_passed_on_is_not_reported() {
        var decisions = load(AGE + input("customer", "") + between("D", requires("customer"), "customer.name"));

        assertThat(decisions.evaluate("D", Map.of("age", "30", "customer.name", "Ana"))).containsExactly(Map.of("o", "Ana"));
        assertThat(decisions.models()).singleElement().satisfies(model -> assertThat(model.report().issues()).isEmpty());
    }

    /** Text that FEEL compares with text needs no type, though the table alone takes it for a boolean (a file of Camunda 7, converted). */
    @Test
    void an_input_data_without_a_type_that_is_text_is_not_reported() {
        var decisions = load(input("task", "") + decision("D", requires("task"), "true /* task */", "boolean", "task in (\"a\", \"b\")"));

        assertThat(decisions.evaluate("D", Map.of("task", "b"))).containsExactly(YES);
        assertThat(decisions.evaluate("D", Map.of("task", "c"))).containsExactly(NO);
        assertThat(decisions.models()).singleElement().satisfies(model -> assertThat(model.report().issues()).isEmpty());
    }

    /** A value that is only given on, as text or as a list of an output without a type, is given as it is written. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            amount          | number | 5.50       | 5.50
            amount          | number | 1e3        | 1e3
            amount          | date   | 2020-01-02 | 2020-01-02
            string(amount)  | number | 5.50       | 5.50
            amount          | tItems | ["x", "y"] | ["x", "y"]
            """)
    void a_table_that_only_passes_a_value_on_is_evaluated_alone(String output, String type, String given, String result) {
        var table = decision("D", requires("kind") + requires("amount"), "kind", "string", "\"a\"").replace(" typeRef=\"string\"/>", "/>")
                .replace("\"yes\"", output).replace("\"no\"", "null");
        var decisions = load("<itemDefinition name=\"tItems\" isCollection=\"true\"><typeRef>string</typeRef></itemDefinition>"
                + input("kind", "string") + input("amount", type) + table);

        assertThat(decisions.models()).isEmpty();
        assertThat(decisions.evaluate("D", Map.of("kind", "a", "amount", given))).containsExactly(Map.of("o", result));
        assertThat(decisions.evaluate("D", Map.of("kind", "a"))).containsExactly(Collections.singletonMap("o", null));
        assertThat(decisions.evaluate("D", Map.of("kind", "b", "amount", given))).containsExactly(Collections.singletonMap("o", null));
    }

    /** Alone, an output without a type holds text, of which there is no sum, and 9 is after 10. */
    @ParameterizedTest
    @CsvSource(textBlock = """
            SUM, 19
            MAX, 10
            """)
    void an_aggregation_of_an_output_without_a_type_takes_its_numbers(String aggregation, String result) {
        var table = decision("D", requires("age"), "age", "number", "&gt; 17").replace(" typeRef=\"string\"/>", "/>")
                .replace("hitPolicy=\"FIRST\"", "hitPolicy=\"COLLECT\" aggregation=\"" + aggregation + "\"")
                .replace("\"yes\"", "9").replace("\"no\"", "10");

        assertThat(load(AGE + table).evaluate("D", Map.of("age", "20"))).containsExactly(Map.of("o", result));
    }

    /** What loaded before still loads: a table whose graph has an error is evaluated alone, and its report says why. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            customer     | gold | boolean | 'gold'
            customer;age | age  | string  | 'age'
            """)
    void a_table_that_its_model_refuses_is_evaluated_alone(String required, String second, String type, String why) {
        var requirements = Stream.of(required.split(";")).map(AloneOrGraphTest::requires).collect(Collectors.joining());
        var table = second(decision("D", requirements, "customer.age &gt; 17", "boolean", "true"), second, " typeRef=\"" + type + "\"", "-");
        var decisions = load(CUSTOMER + AGE + table + decision("Plain", requires("age"), "age", "number", "&gt; 17"));

        assertThat(decisions.models()).isEmpty();
        assertThat(decisions.engine("D").evaluate(Map.of())).containsExactly(NO);
        assertThat(decisions.get("D").report().issues(Kind.NEEDS_MODEL)).singleElement().asString()
                .startsWith("WARNING decision 'D' is evaluated alone").contains(why);
        assertThat(decisions.get("Plain").report().issues()).isEmpty();
    }

    /** An ERROR of the model that the table alone does not have, though the model evaluates it, does not fail loading either. */
    @Test
    void a_table_whose_model_has_an_error_still_loads() {
        var file = CUSTOMER + input("for it", "number").replace("id=\"for it\"", "id=\"f\"")
                + decision("D", requires("customer") + requires("f"), "customer.age &gt; 17", "boolean", "true");
        var decisions = load(file);

        assertThat(decisions.models()).isEmpty();
        assertThat(decisions.get("D").report().issues(Kind.NEEDS_MODEL)).singleElement().asString().contains("ERROR input data 'for it' starts with");
        var sources = List.of(file("m", file));
        assertThatThrownBy(() -> Decisions.load(sources, Severity.WARNING, false)).isInstanceOf(DecisionsException.class);
    }

    private static final String DATED = """
            <itemDefinition name="tDated"><itemComponent name="since"><typeRef>date</typeRef></itemComponent></itemDefinition>
            """ + input("dated", "tDated") + input("birth", "date");

    /** A property of a date, at any depth, is an input of the table, as it was; its model takes the date itself, and says so. */
    @ParameterizedTest
    @ValueSource(strings = {"birth.year", "dated.since.year"})
    void a_property_of_a_date_is_an_input_of_a_table_alone(String property) {
        var decisions = load(DATED + decision("D", requires("dated") + requires("birth"), property, "number", "&gt; 2000"));
        var needing = load(DATED + AGE + decision("D", requires("dated") + requires("birth") + requires("age"), property, "number",
                "&gt; 2000").replace("\"yes\"", "if age &gt; 17 then \"yes\" else \"no\""));
        var date = property.substring(0, property.lastIndexOf('.'));

        assertThat(decisions.models()).isEmpty();
        assertThat(decisions.evaluate("D", Map.of(property, "2010"))).containsExactly(YES);
        assertThat(needing.evaluate("D", Map.of(date, "2010-01-01", "age", "20"))).containsExactly(YES);
        assertThat(needing.evaluate("D", Map.of(date, "2010-01-01", property, "2010", "age", "20"))).containsExactly(YES);
        var ofTheTable = Map.of(property, "2010", "age", "20");
        assertThatThrownBy(() -> needing.evaluate("D", ofTheTable)).isInstanceOf(InvalidInputException.class)
                .hasMessageContaining(property).hasMessageContaining("is a part of '" + date + "', which is a date; give '" + date + "' itself");
    }

    /** The words that were one input of the table alone are none of its model, which takes what they name, and says so. */
    @ParameterizedTest
    @ValueSource(strings = {"vip or employee", "customer.vip or customer.employee"})
    void the_words_of_an_expression_are_no_input_of_a_model(String column) {
        var decisions = load(CUSTOMER + input("vip", "boolean") + input("employee", "boolean")
                + decision("D", requires("customer") + requires("vip") + requires("employee"), column, "boolean", "true"));
        var first = column.substring(0, column.indexOf(' '));
        var second = column.substring(column.lastIndexOf(' ') + 1);

        assertThat(decisions.evaluate("D", Map.of(first, "true", second, "false", column, "false"))).containsExactly(YES);
        var ofTheTable = Map.of(column, "true");
        assertThatThrownBy(() -> decisions.evaluate("D", ofTheTable)).isInstanceOf(InvalidInputException.class)
                .hasMessageContaining(column).hasMessageContaining("is an expression; give the input data it reads");
    }

    /** A name in parentheses is the input itself, and no words that stand for others. */
    @ParameterizedTest
    @CsvSource({"(amount), amount", "(customer.age), customer.age", "(Pre-tax), Pre-tax"})
    void a_name_in_parentheses_is_the_input_it_names(String column, String input) {
        var decisions = load(CUSTOMER + AGE + input("amount", "number") + input("Pre-tax", "number")
                + second(between("D", requires("customer") + requires("amount") + requires("Pre-tax"), "\"yes\""), column,
                        " typeRef=\"number\"", "&gt; 11"));

        assertThat(decisions.evaluate("D", Map.of("age", "20", input, "12"))).containsExactly(YES);
        assertThat(decisions.evaluate("D", Map.of("age", "20", input, "11"))).isEmpty();
    }

    /** A component that a column names is read from its path, as in the table alone, though the whole value is given beside it. */
    @Test
    void a_component_of_an_input_data_without_a_type_is_read_by_its_path() {
        var decisions = load(AGE + input("at", "") + second(between("D", requires("at"), "\"yes\""), "at.hour", " typeRef=\"number\"", "&gt; 11"));
        var given = Map.of("age", "30", "at", "2020-01-01T12:00:00", "at.hour", "12");

        assertThat(decisions.models()).singleElement().satisfies(model -> assertThat(model.report().issues()).isEmpty());
        assertThat(decisions.evaluate("D", given)).containsExactly(YES);
        assertThat(load(AGE + input("at", "") + between("D", requires("at"), "at")).evaluate("D", given))
                .containsExactly(Map.of("o", "2020-01-01T12:00:00"));
    }

    /** A table that no one can read without its model has no engine that takes the wrong inputs. */
    @Test
    void a_table_that_cannot_be_read_alone_has_no_engine_that_reads_it_otherwise() {
        var table = second(decision("D", requires("customer") + requires("age"), "customer.age &gt; 17", "boolean", "true"), "age", "", "&gt; 5");
        var decisions = load(CUSTOMER + AGE + table);

        assertThat(DmnReader.readModel(new ByteArrayInputStream(content("m", CUSTOMER + AGE + table))).needsGraph()).isTrue();
        assertThat(decisions.evaluate("D", Map.of("customer.age", "20", "age", "10"))).containsExactly(YES);
        assertThat(decisions.get("D").engine()).isNull();
    }

    /** Where a table of the file cannot be read alone, and the model refuses another, each is evaluated as it can be. */
    @Test
    void a_table_that_cannot_be_read_alone_does_not_keep_another_from_loading() {
        var decisions = load(CUSTOMER + AGE + decision("D", requires("age"), "age", "", "&gt; 17").replace(" typeRef=\"\"", "")
                + decision("Name", requires("customer"), "customer.vip or gold", "boolean", "true"));

        assertThat(decisions.evaluate("D", Map.of("age", "20"))).containsExactly(YES);
        assertThat(decisions.evaluate("Name", Map.of("customer.vip or gold", "true"))).containsExactly(YES);
        assertThat(decisions.get("Name").report().issues(Kind.NEEDS_MODEL)).singleElement().asString().contains("'gold'");
    }

    /** A file whose decisions require one another is evaluated as it was, each table's engine alone from its columns. */
    @Test
    void a_file_evaluated_through_its_graph_is_as_it_was() {
        var decisions = load(CUSTOMER + decision("D", requires("customer"), "customer.age &gt; 17", "boolean", "true")
                + "<decision id=\"e\" name=\"E\"><informationRequirement><requiredDecision href=\"#dD\"/></informationRequirement>"
                + "<literalExpression><text>D</text></literalExpression></decision>");

        assertThat(decisions.models()).singleElement().satisfies(model -> assertThat(model.graph().decisions()).containsExactly("D", "E"));
        assertThat(decisions.evaluate("E", Map.of("customer.age", "20"))).containsExactly(Map.of("E", "yes"));
        assertThat(decisions.engine("D")).isNotNull();
    }

    /** Input data of an imported model, which a table alone knows as little of. */
    @Test
    void a_table_that_reads_imported_input_data_is_evaluated_through_its_model() {
        var library = file("lib", CUSTOMER);
        var main = file("main", "<import name=\"lib\" namespace=\"urn:lib\" importType=\"https://www.omg.org/spec/DMN/20230324/MODEL/\"/>"
                + "<decision id=\"d\" name=\"D\">" + requires("customer").replace("#", "urn:lib#")
                + decision("x", "", "lib.customer.age &gt; 17", "boolean", "true").replaceAll("</?decision( [^>]*)?>", "") + "</decision>");

        var decisions = Decisions.load(List.of(library, main), Severity.ERROR, false);

        assertThat(decisions.evaluate("D", Map.of("lib.customer.age", "20"))).containsExactly(YES);
    }

    /** An import without a name gives the names of its model as they are, which the table alone takes for one. */
    @Test
    void a_table_that_reads_input_data_imported_without_a_name_is_evaluated_through_its_model() {
        var library = file("lib", input("vip", "boolean") + input("employee", "boolean"));
        var main = file("main", "<import name=\"\" namespace=\"urn:lib\" importType=\"https://www.omg.org/spec/DMN/20230324/MODEL/\"/>"
                + decision("D", requires("vip") + requires("employee"), "vip or employee", "boolean", "true").replace("#", "urn:lib#"));

        var decisions = Decisions.load(List.of(library, main), Severity.ERROR, false);

        assertThat(decisions.evaluate("D", Map.of("vip", "true", "employee", "false"))).containsExactly(YES);
        assertThat(decisions.evaluate("D", Map.of("vip", "false", "employee", "false"))).containsExactly(NO);
    }

    /** A table's engine, which applications inject, is given the names and types of the input data, where they are simple values. */
    @Test
    void the_engine_of_a_table_that_needs_its_model_takes_the_input_data_of_the_model() {
        var between = load(AGE + decision("D", requires("age"), "age between 18 and 65", "boolean", "true")).engine("D");
        var terms = load(input("terms and conditions", "boolean").replaceFirst("id=\"[^\"]*\"", "id=\"t\"") + input("flag", "boolean")
                + decision("D", requires("t") + requires("flag"), "terms and conditions or flag", "boolean", "true")).engine("D");

        assertThat(between.evaluate(Map.of("age", "30"))).containsExactly(YES);
        assertThat(between.evaluate(Map.of("age", "3"))).containsExactly(NO);
        assertThat(terms.evaluate(Map.of("terms and conditions", "true", "flag", "false"))).containsExactly(YES);
    }

    /** An engine cannot read an input data whose name is none to it, take the components of one, or a list that only FEEL reads. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Pre-tax  | number    | Pre-tax &gt; 17
            Net (EU) | number    | Net (EU) &gt; 17
            customer | tCustomer | customer.age &gt; 17
            customer | Any       | customer.age &gt; 17
            items    | tItems    | count(items) &gt; 1
            """)
    void a_table_that_only_its_model_evaluates_has_no_engine(String name, String type, String column) {
        var decisions = load(CUSTOMER.substring(0, CUSTOMER.indexOf("<inputData"))
                + "<itemDefinition name=\"tItems\" isCollection=\"true\"><typeRef>string</typeRef></itemDefinition>"
                + input(name, type).replaceFirst("id=\"[^\"]*\"", "id=\"i\"") + decision("D", requires("i"), column, "boolean", "true"));

        assertThat(decisions.get("D").engine()).isNull();
        assertThat(decisions.get("D").model()).isNotNull();
    }

    /** An engine of the table would take the wrong inputs, so there is none to inject: the error says what to call. */
    @Test
    void the_error_for_a_missing_engine_says_what_to_call() {
        var decisions = load(CUSTOMER + decision("D", requires("customer"), "customer.age &gt; 17", "boolean", "true")
                + decision("Plain", requires("customer"), "customer.age", "number", "&gt; 17"));

        assertThat(decisions.get("D").engine()).isNull();
        assertThat(decisions.get("D").table()).isNotNull();
        assertThat(decisions.get("D").describe()).containsEntry("hitPolicy", "FIRST").containsEntry("model", "m").containsEntry("canEvaluate", true);
        assertThatThrownBy(() -> decisions.engine("D")).isInstanceOf(NoSuchElementException.class)
                .hasMessage("Decision 'D' is a table that only its model evaluates, which has no engine of its own; "
                        + "evaluate it with evaluate(\"D\", inputData)");
        assertThat(decisions.engine("Plain").evaluate(Map.of("customer.age", "20"))).containsExactly(YES);
        assertThat(decisions.evaluate("Plain", Map.of("customer.age", "20"))).containsExactly(YES);
    }

    /** Tables that read the same either way are loaded as they were, each evaluated by its engine, from the same inputs. */
    @Test
    void tables_that_read_alike_alone_are_loaded_alone() {
        var decisions = load(CUSTOMER + AGE + decision("Age", requires("age"), "age", "number", "&gt; 17")
                + decision("Twice", requires("age"), "age * 2", "number", "&gt; 34")
                + decision("Customer", requires("customer"), "customer.age", "number", "&gt; 17"));

        assertThat(decisions.models()).isEmpty();
        assertThat(decisions.all()).allSatisfy(decision -> assertThat(decision.engine()).isNotNull());
        assertThat(decisions.evaluate("Age", Map.of("age", "20"))).containsExactly(YES);
        assertThat(decisions.evaluate("Twice", Map.of("age", "20"))).containsExactly(YES);
        assertThat(decisions.evaluate("Customer", Map.of("customer.age", "20"))).containsExactly(YES);
    }

    /** A table whose model does not evaluate it is loaded alone, as it was, and its report says which part of it is null. */
    @Test
    void a_table_without_requirements_or_input_data_is_loaded_alone_with_a_warning() {
        var feel = decision("D", "", "customer.age &gt; 17", "boolean", "true");
        for (var elements : List.of(feel, CUSTOMER + feel)) {
            var warnings = new ArrayList<String>();
            var decisions = new DecisionsLoader("praecepta", null, "ERROR").declared(List.of(file("m", elements)), List.of())
                    .load(location -> List.of(), new DecisionsLoader.Log() {
                        @Override
                        public void info(String message) {
                            // not what this test reads
                        }

                        @Override
                        public void warn(String message) {
                            warnings.add(message);
                        }
                    });

            assertThat(decisions.models()).isEmpty();
            assertThat(decisions.evaluate("D", Map.of("customer.age", "20"))).containsExactly(NO);
            assertThat(decisions.get("D").report().issues()).extracting(Issue::kind).containsExactly(Kind.ALWAYS_NULL);
            assertThat(warnings).singleElement().asString().startsWith("D: WARNING input expression 'customer.age > 17' is null in part");
        }
    }

    /** A file that uses what Praecepta does not evaluate keeps its tables alone, and its line in the log. */
    @Test
    void a_file_with_an_external_function_keeps_its_fallback() {
        var external = "<businessKnowledgeModel id=\"b\" name=\"B\"><encapsulatedLogic kind=\"Java\"><context/></encapsulatedLogic>"
                + "</businessKnowledgeModel>";
        var fallbacks = new ArrayList<String>();

        var decisions = Decisions.load(List.of(file("m", external + AGE + decision("D", requires("age"), "age", "number", "&gt; 17"))),
                Severity.ERROR, null, new Decisions.Reporting(false, fallbacks::add, fallbacks::add, "", "the list", ""));

        assertThat(decisions.models()).isEmpty();
        assertThat(fallbacks).singleElement().asString().startsWith("m.dmn: its decision tables are loaded alone");
    }

    private static final String PASSED_ON = "<decision id=\"e\" name=\"E\"><informationRequirement><requiredDecision href=\"#dD\"/>"
            + "</informationRequirement><literalExpression><text>D</text></literalExpression></decision>";

    /**
     * Text given for an input data without a type is reported wherever FEEL misreads it: in a file evaluated as a whole, in a
     * table that needs its model, and in one evaluated alone, whose answers stay as they were.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            age between 18 and 65 | boolean | true | if amount then "yes" else "no"         | a condition takes a boolean, not a string
            age                   | number  | -    | if amount then "yes" else "no"         | a condition takes a boolean, not a string
            age between 18 and 65 | boolean | true | if amount &gt; limit then "yes" else "no" | it compares two values as text
            age                   | number  | -    | if amount &gt; limit then "yes" else "no" | it compares two values as text
            """)
    void text_that_feel_misreads_is_reported(String column, String type, String cell, String output, String why) {
        var file = AGE + input("amount", "") + input("limit", "")
                + decision("D", requires("age") + requires("amount") + requires("limit"), column, type, cell)
                        .replace("\"yes\"", output);
        for (var decisions : List.of(load(file), load(file + PASSED_ON))) {
            var issues = Stream.concat(decisions.get("D").report().issues().stream(), decisions.models().stream()
                    .flatMap(model -> model.report().issues().stream()))
                    .filter(issue -> issue.kind() == Kind.NEEDS_MODEL).map(Issue::detail).toList();

            assertThat(issues).anySatisfy(detail -> assertThat(detail).startsWith("decision 'D' reads input data 'amount'")
                    .contains(why).matches(".* (declares|declare) no type, .*; declare (its type|their types)"));
            assertThat(decisions.get("D").report().issues(Kind.NEVER_WORKS)).as("the same is said once").isEmpty();
            assertThat(decisions.models()).allSatisfy(model -> assertThat(model.report().issues(Kind.NEVER_WORKS)).isEmpty());
            assertThat(decisions.evaluate("D", Map.of("age", "20", "amount", "40", "limit", "5"))).containsExactly(NO);
        }
    }

    /** An input data without a type keeps the one that it has in the table alone, where FEEL that does not take that is reported. */
    @Test
    void an_input_data_without_a_type_keeps_its_type_where_a_function_takes_another() {
        var table = decision("D", requires("age") + requires("amount"), "age between 18 and 65", "boolean", "true")
                .replace("name=\"o\" typeRef=\"string\"", "name=\"o\" typeRef=\"number\"").replace("\"no\"", "1")
                .replace("\"yes\"", "if contains(amount, \"-\") then 0 else amount");
        var decisions = load(AGE + input("amount", "") + table);

        assertThat(decisions.evaluate("D", Map.of("age", "20", "amount", "7"))).containsExactly(Map.of("o", "7"));
        assertThat(decisions.models()).singleElement().satisfies(model -> assertThat(model.report().issues()).singleElement().satisfies(issue -> {
            assertThat(issue.kind()).isEqualTo(Kind.NEVER_WORKS);
            assertThat(issue.detail()).contains("contains takes a string, not a number");
        }));
    }

    /** The engine of a table of a whole graph stays, as an application may inject it, but the report says what it takes instead. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            customer.age &gt; 17     | 'customer' as a boolean
            age between 18 and 65    | 'age' as a boolean
            (terms and conditions)   | 'terms' as a boolean, 'conditions' as a boolean
            """)
    void an_engine_that_takes_other_inputs_than_its_model_is_reported(String column, String taken) {
        var decisions = load(CUSTOMER + AGE + input("terms and conditions", "boolean").replaceFirst("id=\"[^\"]*\"", "id=\"t\"")
                + decision("D", Stream.of("customer", "age", "t").map(AloneOrGraphTest::requires).collect(Collectors.joining()),
                        column, "boolean", "true") + PASSED_ON);

        assertThat(decisions.engine("D")).isNotNull();
        assertThat(decisions.get("D").report().issues(Kind.NEEDS_MODEL)).extracting(Issue::detail).containsExactly("decision 'D': its engine "
                + "evaluates the table alone and takes " + taken + ", which the model does not declare so; evaluate the decision by its name, with "
                + "Decisions.evaluate, from the model's input data");
    }

    /** An engine that reads its model's input data as they are declared, or only gives their text on, has no such issue. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            age          | number  | &gt; limit   | "yes"
            age * 2      | number  | &gt; 5       | "yes"
            customer.age | number  | &gt; 5       | string(age)
            age          | number  | &gt; 5       | "Fee " + string(limit)
            birth.year   | number  | &gt; 2000    | "yes"
            """)
    void an_engine_that_takes_the_inputs_of_its_model_is_not_reported(String column, String type, String cell, String output) {
        var decisions = load(CUSTOMER + AGE + input("limit", "number") + input("birth", "date")
                + decision("D", Stream.of("customer", "age", "limit", "birth").map(AloneOrGraphTest::requires).collect(Collectors.joining()),
                        column, type, cell).replace("\"yes\"", output) + PASSED_ON);

        assertThat(decisions.get("D").report().issues()).isEmpty();
    }
}
