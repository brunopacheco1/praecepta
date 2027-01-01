/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;

/**
 * A file whose decisions are all tables that require no other decision: loaded through its graph where a table alone would
 * read its inputs otherwise than the model declares them, and table by table, as before, where it would not
 * (docs/DMN-CONFORMANCE.md, case 25).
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
        return "<inputData id=\"%s\" name=\"%1$s\"><variable name=\"%1$s\" typeRef=\"%s\"/></inputData>".formatted(name, type);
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
        return TableSource.of(name + ".dmn", """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="%1$s" name="%1$s" namespace="urn:%1$s">%2$s</definitions>"""
                .formatted(name, elements).getBytes(StandardCharsets.UTF_8));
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
                + "<itemDefinition name=\"tItems\" isCollection=\"true\"><typeRef>string</typeRef></itemDefinition>" + input(name, type).replaceFirst("id=\"[^\"]*\"", "id=\"i\"") + decision("D", requires("i"), column, "boolean", "true"));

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
            assertThat(decisions.get("D").report().issues()).extracting(issue -> issue.kind()).containsExactly(Kind.ALWAYS_NULL);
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
                Severity.ERROR, false, fallbacks::add);

        assertThat(decisions.models()).isEmpty();
        assertThat(fallbacks).singleElement().asString().startsWith("m.dmn: its decision tables are loaded alone");
    }
}
