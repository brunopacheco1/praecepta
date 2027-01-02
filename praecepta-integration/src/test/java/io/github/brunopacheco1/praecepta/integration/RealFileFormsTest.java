/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.integration;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidInputException;

/**
 * What public DMN files write and other engines read (docs/DMN-CONFORMANCE.md, cases 43 to 45), loaded as the framework
 * integrations load it: a file gives what its {@link DecisionGraph} gives, whether its one decision is evaluated alone or
 * beside another that needs a graph.
 */
class RealFileFormsTest {

    /** A decision that is no table, so a file that has it is evaluated through its graph. */
    private static final String OTHER = "<decision id=\"other\" name=\"Other\"><literalExpression><text>1</text></literalExpression></decision>";
    private static final String X = "<inputData id=\"x\" name=\"x\"><variable name=\"x\" typeRef=\"number\"/></inputData>";

    private static String model(String elements) {
        return """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" xmlns:camunda="http://camunda.org/schema/1.0/dmn"
                    id="m" name="M" namespace="https://example.com/m">
                %s
                </definitions>""".formatted(elements);
    }

    private static Decisions load(String elements) {
        var dmn = model(elements).getBytes(StandardCharsets.UTF_8);
        return Decisions.load(List.of(TableSource.of("m.dmn", dmn)), Severity.ERROR);
    }

    private static DecisionGraph graph(String elements) {
        return DecisionGraph.builder().model(DmnReader.readModel(new ByteArrayInputStream(model(elements).getBytes(StandardCharsets.UTF_8))))
                .logValidationReport(false).build();
    }

    /** Case 43: the variable {@code camunda:inputVariable} names is what the caller gives, not the label. */
    @ParameterizedTest
    @ValueSource(strings = {"", OTHER})
    void an_empty_input_expression_is_given_by_camundas_input_variable(String other) {
        var decisions = load("""
                <inputData id="i" name="state"><variable name="state" typeRef="string"/></inputData>
                <decision id="d" name="D"><informationRequirement><requiredInput href="#i"/></informationRequirement><decisionTable>
                  <input label="Case Label" camunda:inputVariable="state"><inputExpression typeRef="string"><text/></inputExpression></input>
                  <output name="o" typeRef="string"/>
                  <rule><inputEntry><text>"x"</text></inputEntry><outputEntry><text>"hit"</text></outputEntry></rule>
                </decisionTable></decision>""" + other);

        Assertions.assertThat(decisions.evaluate("D", Map.of("state", "x"))).containsExactly(Map.of("o", "hit"));
        Assertions.assertThat(decisions.evaluate("D", Map.of("Case Label", "x"))).isEmpty();
    }

    /** Two such inputs of one variable, whose labels told them apart before, both read it. */
    @ParameterizedTest
    @ValueSource(strings = {"", OTHER})
    void two_inputs_of_one_camunda_variable_both_test_it(String other) {
        var decisions = load(X + """
                <decision id="d" name="D"><informationRequirement><requiredInput href="#x"/></informationRequirement><decisionTable>
                  <input label="From" camunda:inputVariable="x"><inputExpression typeRef="number"><text/></inputExpression></input>
                  <input label="To" camunda:inputVariable="x"><inputExpression typeRef="number"><text/></inputExpression></input>
                  <output name="o" typeRef="string"/>
                  <rule><inputEntry><text>&gt; 5</text></inputEntry><inputEntry><text>&lt; 10</text></inputEntry>
                    <outputEntry><text>"in"</text></outputEntry></rule>
                </decisionTable></decision>""" + other);

        Assertions.assertThat(decisions.evaluate("D", Map.of("x", "7"))).containsExactly(Map.of("o", "in"));
        Assertions.assertThat(decisions.evaluate("D", Map.of("x", "3"))).isEmpty();
        Assertions.assertThat(decisions.evaluate("D", Map.of("x", "12"))).isEmpty();
    }

    /** An import typed as older versions of DMN name a model, found among the files loaded. */
    @ParameterizedTest
    @ValueSource(strings = {"http://www.omg.org/spec/DMN1-2Alpha/20160929/MODEL", "http://www.omg.org/spec/DMN/20151101/dmn.xsd"})
    void a_model_imported_by_an_old_import_type_is_read(String importType) {
        var library = model("<decision id=\"base\" name=\"Base\"><literalExpression><text>20</text></literalExpression></decision>")
                .replace("https://example.com/m", "https://example.com/lib");
        var main = model("""
                <import name="lib" namespace="https://example.com/lib" importType="%s"/>
                <decision id="t" name="Total"><informationRequirement><requiredDecision href="https://example.com/lib#base"/></informationRequirement>
                  <literalExpression><text>lib.Base + 1</text></literalExpression></decision>""".formatted(importType));

        var decisions = Decisions.load(List.of(TableSource.of("lib.dmn", library.getBytes(StandardCharsets.UTF_8)),
                TableSource.of("main.dmn", main.getBytes(StandardCharsets.UTF_8))), Severity.ERROR);

        Assertions.assertThat(decisions.evaluate("Total", Map.of())).containsExactly(Map.of("Total", "21"));
    }

    /** Without the model it imports, such a file's tables are read alone, as they were. */
    @ParameterizedTest
    @ValueSource(strings = {"http://www.omg.org/spec/DMN1-2Alpha/20160929/MODEL", "http://www.omg.org/spec/DMN/20151101/dmn.xsd"})
    void a_file_whose_old_import_is_not_found_has_its_tables_read_alone(String importType) {
        var decisions = load("<import name=\"lib\" namespace=\"https://example.com/lib\" importType=\"" + importType + "\"/>" + X + """
                <decision id="d" name="D"><informationRequirement><requiredInput href="#x"/></informationRequirement><decisionTable>
                  <input><inputExpression typeRef="number"><text>x</text></inputExpression></input><output name="o" typeRef="string"/>
                  <rule><inputEntry><text>1</text></inputEntry><outputEntry><text>"one"</text></outputEntry></rule>
                </decisionTable></decision>""" + OTHER);

        Assertions.assertThat(decisions.names()).containsExactly("D");
        Assertions.assertThat(decisions.evaluate("D", Map.of("x", "1"))).containsExactly(Map.of("o", "one"));
    }

    /** Case 44: a context of no declared entries is given by the paths of its entries, and given back entry by entry. */
    @Test
    void a_context_of_no_declared_entries_is_given_by_their_paths() {
        var context = "<inputData id=\"c\" name=\"c\"><variable name=\"c\" typeRef=\"context\"/></inputData>";
        var decisions = load(context + """
                <decision id="d" name="D"><variable name="D" typeRef="context"/><informationRequirement><requiredInput href="#c"/>
                  </informationRequirement><literalExpression><text>c</text></literalExpression></decision>""");

        Assertions.assertThat(decisions.evaluate("D", Map.of("c.name", "Ada", "c.home.city", "Lisbon")))
                .containsExactly(Map.of("name", "Ada", "home", "{city: \"Lisbon\"}"));
        Assertions.assertThat(decisions.evaluate("D", Map.of())).isEmpty();
        var text = Map.of("c", "Ada");
        Assertions.assertThatThrownBy(() -> decisions.evaluate("D", text)).isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("is a context; give its components by path, such as 'c.entry'");
        Assertions.assertThat(decisions.models().getFirst().describe()).extracting("inputData").asString().contains("type=context");
    }

    /** A table reads a context's entries alike, alone and beside a decision that needs a graph. */
    @ParameterizedTest
    @ValueSource(strings = {"", OTHER})
    void a_table_reads_an_entry_of_a_context(String other) {
        var decisions = load("""
                <inputData id="c" name="c"><variable name="c" typeRef="context"/></inputData>
                <decision id="d" name="D"><informationRequirement><requiredInput href="#c"/></informationRequirement><decisionTable>
                  <input><inputExpression typeRef="number"><text>c.age</text></inputExpression></input><output name="o" typeRef="string"/>
                  <rule><inputEntry><text>&gt;= 18</text></inputEntry><outputEntry><text>"adult"</text></outputEntry></rule>
                </decisionTable></decision>""" + other);

        Assertions.assertThat(decisions.evaluate("D", Map.of("c.age", "20"))).containsExactly(Map.of("o", "adult"));
        Assertions.assertThat(decisions.evaluate("D", Map.of("c.age", "10"))).isEmpty();
    }

    /** Case 50: words with a keyword among them are an expression where the file declares the first name, alone or in a graph. */
    @ParameterizedTest
    @ValueSource(strings = {"", OTHER})
    void an_input_expression_that_holds_a_keyword_is_given_the_inputs_it_reads(String other) {
        var decisions = load("""
                <inputData id="v" name="vip"><variable name="vip" typeRef="boolean"/></inputData>
                <inputData id="e" name="employee"><variable name="employee" typeRef="boolean"/></inputData>
                <decision id="d" name="D"><informationRequirement><requiredInput href="#v"/></informationRequirement>
                  <informationRequirement><requiredInput href="#e"/></informationRequirement><decisionTable>
                  <input><inputExpression typeRef="boolean"><text>vip or employee</text></inputExpression></input><output name="o" typeRef="string"/>
                  <rule><inputEntry><text>true</text></inputEntry><outputEntry><text>"less"</text></outputEntry></rule>
                </decisionTable></decision>""" + other);

        Assertions.assertThat(decisions.evaluate("D", Map.of("vip", "false", "employee", "true"))).containsExactly(Map.of("o", "less"));
        Assertions.assertThat(decisions.evaluate("D", Map.of("vip", "false", "employee", "false"))).isEmpty();
    }

    @Test
    void an_input_expression_that_holds_a_keyword_is_given_the_components_it_reads_by_path() {
        var decisions = load("""
                <inputData id="c" name="customer"><variable name="customer"/></inputData>
                <decision id="d" name="D"><informationRequirement><requiredInput href="#c"/></informationRequirement><decisionTable>
                  <input><inputExpression typeRef="boolean"><text>customer.state in customer.states</text></inputExpression></input>
                  <output name="o" typeRef="string"/>
                  <rule><inputEntry><text>true</text></inputEntry><outputEntry><text>"home"</text></outputEntry></rule>
                </decisionTable></decision>""" + OTHER);

        Assertions.assertThat(decisions.evaluate("D", Map.of("customer.state", "PA", "customer.states", "PA")))
                .containsExactly(Map.of("o", "home"));
        Assertions.assertThat(decisions.evaluate("D", Map.of("customer.state", "NY", "customer.states", "PA"))).isEmpty();
    }

    private static final String LISTS = """
            <itemDefinition name="tStrings" isCollection="true"><typeRef>string</typeRef></itemDefinition>
            <itemDefinition name="tPerson"><itemComponent name="name"><typeRef>string</typeRef></itemComponent></itemDefinition>
            """ + X;

    /** A UNIQUE table of x, whose one output clause has this type and default, and whose decision has that type. */
    private static String table(String type, String clause, String defaultValue, String first, String second) {
        return LISTS + """
                <decision id="d" name="D"><variable name="D"%s/><informationRequirement><requiredInput href="#x"/></informationRequirement>
                  <decisionTable><input><inputExpression typeRef="number"><text>x</text></inputExpression></input>
                  <output name="o"%s>%s</output>
                  <rule><inputEntry><text>1</text></inputEntry><outputEntry><text>%s</text></outputEntry></rule>
                  <rule><inputEntry><text>2</text></inputEntry><outputEntry><text>%s</text></outputEntry></rule>
                  </decisionTable></decision>""".formatted(typeRef(type), typeRef(clause), defaultValue.isEmpty() ? ""
                        : "<defaultOutputEntry><text>" + defaultValue + "</text></defaultOutputEntry>", first, second);
    }

    private static String typeRef(String type) {
        return type.isEmpty() ? "" : " typeRef=\"" + type + "\"";
    }

    /**
     * Cases 13 and 45: an output clause of a list, a context or any type, which no table read alone holds, gives the values
     * the graph gives, in a file of that one table too: one map per element of a list, one of a context's entries.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
        "tStrings | tStrings | [\"z\"] | [\"a\",\"b\"] | \"c\" | [{o=a}, {o=b}] | [{o=c}] | [{o=z}]",
        "`` | tStrings | \"z\" | [\"a\",\"b\"] | \"c\" | [{o=a}, {o=b}] | [{o=c}] | [{o=z}]",
        "`` | tPerson | `{name: \"Z\"}` | `{name: \"Ada\"}` | null | [{name=Ada}] | [] | [{name=Z}]",
        "`` | context | `` | `{name: \"Ada\", age: 36}` | null | [{name=Ada, age=36}] | [] | []",
        "`` | Any | 10 | \"big\" | 5 | [{o=big}] | [{o=5}] | [{o=10}]",
    })
    void an_output_clause_no_column_type_holds_gives_the_graphs_values(String type, String clause, String defaultValue, String first,
            String second, String one, String two, String none) {
        var elements = table(type, clause, defaultValue, first, second);
        for (var file : List.of(elements, elements + OTHER)) {
            var decisions = load(file);
            Assertions.assertThat(decisions.evaluate("D", Map.of("x", "1"))).hasToString(one);
            Assertions.assertThat(decisions.evaluate("D", Map.of("x", "2"))).hasToString(two);
            Assertions.assertThat(decisions.evaluate("D", Map.of("x", "3"))).hasToString(none);
            Assertions.assertThat(decisions.models()).as("evaluated through its graph").hasSize(1);
        }
    }

    @Test
    void an_output_entry_that_names_a_list_input_gives_the_list() {
        var elements = LISTS + """
                <inputData id="l" name="l"><variable name="l" typeRef="tStrings"/></inputData>
                <decision id="d" name="D"><variable name="D" typeRef="tStrings"/>
                  <informationRequirement><requiredInput href="#l"/></informationRequirement>
                  <decisionTable><input><inputExpression typeRef="tStrings"><text>l</text></inputExpression></input><output name="o"/>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>l</text></outputEntry></rule></decisionTable></decision>""";
        for (var file : List.of(elements, elements + OTHER)) {
            Assertions.assertThat(load(file).evaluate("D", Map.of("l", "[\"a\", \"b\"]"))).containsExactly(Map.of("o", "a"), Map.of("o", "b"));
        }
    }

    /**
     * A single-hit table of a decision of a list gives one map per element of its list through the graph; in a file of that
     * one table, which reads alone as it always did, one map of the list as text (docs/INTEGRATIONS.md).
     */
    @Test
    void a_table_of_a_decision_of_a_list_gives_a_map_per_element_through_a_graph_and_one_map_alone() {
        var elements = table("tStrings", "", "", "[\"a\",\"b\"]", "\"c\"");

        Assertions.assertThat(graph(elements).evaluate("D", Map.of("x", 1))).isEqualTo(List.of("a", "b"));
        Assertions.assertThat(load(elements + OTHER).evaluate("D", Map.of("x", "1"))).containsExactly(Map.of("o", "a"), Map.of("o", "b"));
        Assertions.assertThat(load(elements).evaluate("D", Map.of("x", "1"))).containsExactly(Map.of("o", "[\"a\", \"b\"]"));
    }

    /** A decision typed as a context, or whose components are lists, contexts or functions, alike: each output is a text alone. */
    @Test
    void a_table_of_a_decision_of_a_context_gives_its_text_alone() {
        var context = table("context", "", "", "{a: 1, b: \"q\"}", "null");
        Assertions.assertThat(graph(context).evaluate("D", Map.of("x", 1))).isEqualTo(Map.of("a", BigDecimal.ONE, "b", "q"));
        Assertions.assertThat(load(context + OTHER).evaluate("D", Map.of("x", "1"))).containsExactly(Map.of("a", "1", "b", "q"));
        Assertions.assertThat(load(context).evaluate("D", Map.of("x", "1"))).containsExactly(Map.of("o", "{\"a\": 1, \"b\": \"q\"}"));

        var components = table("tHolder", "", "", "[1]</text></outputEntry><outputEntry><text>{a: 1}",
                "null</text></outputEntry><outputEntry><text>null").replace("<output name=\"o\"></output>", "<output name=\"l\"/><output name=\"c\"/>")
                .replace(X, """
                        <itemDefinition name="tHolder"><itemComponent name="l"><typeRef>list</typeRef></itemComponent>
                          <itemComponent name="c"><typeRef>context</typeRef></itemComponent></itemDefinition>""" + X);
        Assertions.assertThat(graph(components).evaluate("D", Map.of("x", 1)))
                .isEqualTo(Map.of("l", List.of(BigDecimal.ONE), "c", Map.of("a", BigDecimal.ONE)));
        Assertions.assertThat(load(components).evaluate("D", Map.of("x", "1"))).containsExactly(Map.of("l", "[1]", "c", "{\"a\": 1}"));
    }

    /** A management endpoint gives an output's own type, not that of the column that stands for it. */
    @Test
    void an_output_no_column_type_holds_is_described_by_its_type() {
        for (var clause : Map.of("tStrings", "list<string>", "Any", "Any").entrySet()) {
            var decisions = load(table("", clause.getKey(), "", "[\"a\"]", "5"));
            Assertions.assertThat(decisions.get("D").describe())
                    .containsEntry("outputs", List.of(Map.of("name", "o", "type", clause.getValue())));
        }
    }

    /** A table no one reads fails loading as before; one its graph cannot evaluate says both why. */
    @Test
    void a_table_neither_read_alone_nor_evaluated_by_its_graph_fails_loading() {
        var unknown = table("", "tNope", "", "1", "2");
        Assertions.assertThatThrownBy(() -> load(unknown)).isInstanceOf(DecisionsException.class)
                .hasMessageContaining("type 'tNope' is not supported");
        var missing = table("", "Any", "", "1", "\"a\"").replace("<informationRequirement><requiredInput href=\"#x\"/></informationRequirement>", "");
        Assertions.assertThatThrownBy(() -> load(missing)).isInstanceOf(DecisionsException.class)
                .hasMessageContaining("output 'o': type 'Any' is not supported").hasMessageContaining("decision 'D' reads 'x'");
    }

    /**
     * A column without a typeRef is a string where its table is read alone, so a cell that is a number, which the input data
     * it reads is, was rejected in a file of that one table only; its model reads it, and so evaluates it.
     */
    @Test
    void a_table_whose_column_only_its_model_types_is_evaluated_through_its_graph() {
        var decisions = load(X + """
                <decision id="d" name="D"><informationRequirement><requiredInput href="#x"/></informationRequirement><decisionTable>
                  <input><inputExpression><text>x</text></inputExpression></input><output name="o" typeRef="string"/>
                  <rule><inputEntry><text>5</text></inputEntry><outputEntry><text>"five"</text></outputEntry></rule>
                </decisionTable></decision>""");

        Assertions.assertThat(decisions.evaluate("D", Map.of("x", "5"))).containsExactly(Map.of("o", "five"));
        Assertions.assertThat(decisions.evaluate("D", Map.of("x", "6"))).isEmpty();
    }
}
