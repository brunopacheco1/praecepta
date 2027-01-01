/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable.InputColumn;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable.OutputColumn;
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnWriter;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;

/**
 * Words with FEEL's {@code and}, {@code or}, {@code in} or {@code between} among them in a decision table's input
 * expression or cell: an expression where the model declares the first name, as in a literal expression, unless the whole
 * is a name or a path in scope, and a name where it does not (docs/DMN-CONFORMANCE.md, case 48).
 */
class InputExpressionKeywordsTest {

    private static final String STRUCTURE = """
            <itemDefinition name="tC">
              <itemComponent name="vip"><typeRef>boolean</typeRef></itemComponent>
              <itemComponent name="employee"><typeRef>boolean</typeRef></itemComponent>
              <itemComponent name="age"><typeRef>number</typeRef></itemComponent>
              <itemComponent name="ages" isCollection="true"><typeRef>number</typeRef></itemComponent>
            </itemDefinition>""";

    private static InputStream dmn(String content) {
        return new ByteArrayInputStream("""
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="m" namespace="urn:m">%s</definitions>"""
                .formatted(content).getBytes(StandardCharsets.UTF_8));
    }

    private static DecisionGraph graph(String content) {
        return DecisionGraph.read(dmn(content));
    }

    /** An input data; its type is no attribute where it is empty. */
    private static String input(String name, String type) {
        return "<inputData id=\"i_%s\" name=\"%s\"><variable name=\"%2$s\"%s/></inputData>".formatted(name.replace(' ', '_'), name,
                type.isEmpty() ? "" : " typeRef=\"" + type + "\"");
    }

    private static String requires(String... names) {
        return Arrays.stream(names).map(name -> "<informationRequirement><requiredInput href=\"#i_%s\"/></informationRequirement>"
                .formatted(name.replace(' ', '_'))).collect(Collectors.joining());
    }

    /** A table of one input, 20 where its cell {@code cell} holds, else 0. */
    private static String logic(String expression, String typeRef, String cell) {
        return """
                <decisionTable hitPolicy="FIRST">
                <input><inputExpression%s><text>%s</text></inputExpression></input><output name="o" typeRef="number"/>
                <rule><inputEntry><text>%s</text></inputEntry><outputEntry><text>20</text></outputEntry></rule>
                <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>0</text></outputEntry></rule></decisionTable>"""
                .formatted(typeRef.isEmpty() ? "" : " typeRef=\"" + typeRef + "\"", expression, cell);
    }

    private static String table(String expression, String... required) {
        return decision("D", requires(required) + logic(expression, "boolean", "true"));
    }

    private static String decision(String name, String content) {
        return "<decision id=\"d_%s\" name=\"%1$s\"><variable name=\"%1$s\"/>%s</decision>".formatted(name, content);
    }

    private static List<String> columns(DecisionTable table) {
        return table.inputs().stream().map(InputColumn::name).toList();
    }

    private static DecisionTable tableOf(DecisionGraph graph, String decision) {
        return ((DecisionLogic.Table) graph.model().decision(decision).orElseThrow().logic()).table();
    }

    private static final Map<String, Object> CUSTOMER = Map.of("vip", true, "employee", false, "age", 30, "ages", List.of(18, 30));

    static Stream<Arguments> expressions() {
        return Stream.of("", "tC", "Any").flatMap(type -> Stream.of(
                Arguments.of(type, "customer.vip or customer.employee", 20),
                Arguments.of(type, "customer.vip and customer.employee", 0),
                Arguments.of(type, "customer.vip and customer.vip", 20),
                Arguments.of(type, "customer.age between 18 and 65", 20),
                Arguments.of(type, "customer.age between 31 and 65", 0),
                Arguments.of(type, "customer.age in customer.ages", 20),
                Arguments.of(type, "customer.employee or customer.age in customer.ages", 20),
                Arguments.of(type, "true and customer.employee", 0)));
    }

    @ParameterizedTest
    @MethodSource("expressions")
    void keywords_read_as_in_a_literal_expression(String type, String expression, int expected) {
        var model = STRUCTURE + input("customer", type);
        var graph = graph(model + table(expression, "customer"));
        var literal = graph(model + decision("D", requires("customer") + "<literalExpression><text>if " + expression
                + " then 20 else 0</text></literalExpression>"));
        var given = Map.<String, Object>of("customer", CUSTOMER);

        assertThat(graph.evaluate("D", given)).isEqualTo(BigDecimal.valueOf(expected)).isEqualTo(literal.evaluate("D", given));
        assertThat(graph.validationReport().issues()).isEmpty();
    }

    @Test
    void a_column_that_declares_no_type_has_the_type_of_its_expression() {
        var graph = graph(STRUCTURE + input("customer", "tC")
                + decision("D", requires("customer") + logic("customer.vip or customer.employee", "", "true")));

        assertThat(tableOf(graph, "D").inputs()).singleElement().extracting(InputColumn::type).isEqualTo(ColumnType.BOOLEAN);
        assertThat(graph.evaluate("D", Map.of("customer", CUSTOMER))).isEqualTo(BigDecimal.valueOf(20));
    }

    @Test
    void an_input_data_whose_name_is_the_whole_text_is_read() {
        var graph = graph(input("days", "number") + input("days in weekend", "boolean") + table("days in weekend", "days", "days in weekend"));

        assertThat(columns(tableOf(graph, "D"))).containsExactly("days in weekend");
        assertThat(graph.evaluate("D", Map.of("days", 3, "days in weekend", true))).isEqualTo(BigDecimal.valueOf(20));
        assertThat(graph.validationReport().issues()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"false", "true"})
    void a_component_whose_name_is_the_rest_of_the_text_is_read(String collection) {
        var types = """
                <itemDefinition name="tP" isCollection="%s"><itemComponent name="days"><typeRef>number</typeRef></itemComponent>
                  <itemComponent name="days in weekend"><typeRef>number</typeRef></itemComponent></itemDefinition>""".formatted(collection);
        var content = types + input("period", "tP") + decision("D", requires("period") + logic("period.days in weekend", "number", "2"));
        assertThat(columns(DmnReader.read(dmn(content)))).containsExactly("period.days in weekend");
        if (collection.equals("true")) {
            return; // the components of a list's elements, which are no single number
        }
        var graph = graph(content);

        assertThat(graph.evaluate("D", Map.of("period", Map.of("days", 7, "days in weekend", 2)))).isEqualTo(BigDecimal.valueOf(20));
        assertThat(graph.validationReport().issues()).isEmpty();
    }

    @Test
    void a_name_the_model_does_not_declare_after_the_keyword_is_reported() {
        var graph = graph(STRUCTURE + input("customer", "tC") + table("customer.vip or gold", "customer"));

        assertThat(graph.canEvaluate("D")).isFalse();
        assertThat(graph.validationReport().issues(ValidationReport.Kind.MISSING_REQUIREMENT)).singleElement().asString()
                .contains("reads 'gold'");
    }

    @Test
    void an_input_data_not_required_is_reported_by_its_own_name() {
        var graph = graph(input("customer", "") + table("customer.vip or customer.employee"));

        assertThat(graph.validationReport().issues(ValidationReport.Kind.MISSING_REQUIREMENT)).singleElement().asString()
                .contains("reads 'customer'");
    }

    /** As Camunda's files of one table have them: no input data, whose names the file could declare. */
    @ParameterizedTest
    @ValueSource(strings = {"days in weekend", "customer.vip or customer.employee", "D or E", "check in", "between jobs and school"})
    void a_text_whose_names_the_file_does_not_declare_is_a_name(String text) {
        var table = DmnReader.read(dmn(table(text)));

        assertThat(columns(table)).containsExactly(text);
        assertThat(engine(table).evaluate(Collections.singletonMap(text, "true"))).contains("20");
    }

    /** As the same text in a literal expression is, in a model; a table read alone keeps it as a name. */
    @ParameterizedTest
    @ValueSource(strings = {"check in", "check between shops", "check.in progress", "check out in or", "check.age between 18", "check.a or",
            "check.a or or check.b", "check.a or check.age between 18 to 30", "true or check.a and"})
    void a_text_that_feel_cannot_read_is_rejected_where_its_first_name_is_declared(String text) {
        var inputs = input("check", "") + input("check out", "") + input("flag", "boolean");
        var column = table(text, "check", "check out");
        var cell = decision("D", requires("check", "check out", "flag") + logic("flag", "boolean", "false, " + text));
        var reason = "'" + text + "' is not a valid FEEL expression: ";

        for (var decision : List.of(column, cell, column.replaceAll("<informationRequirement>.*</informationRequirement>", ""))) {
            var where = decision.equals(cell) ? "Decision 'D', rule 1, column 'flag': '" : "Decision 'D': input expression '";
            var rejected = assertThatThrownBy(() -> graph(inputs + decision)).isInstanceOf(InvalidDecisionTableException.class)
                    .hasMessageStartingWith(where + text + "' is neither a name nor a FEEL expression: " + reason);
            var hint = "; a component whose name holds 'and', 'or', 'in' or 'between' needs its type declared";
            if (text.contains(".")) {
                rejected.hasMessageEndingWith(hint);
            } else {
                rejected.hasMessageNotContaining(hint); // it reads no component
            }
            var alone = DmnReader.read(dmn(inputs + decision));
            assertThat(decision.equals(cell) ? alone.namedInputs().keySet() : columns(alone)).containsExactly(text);
        }
    }

    /** A name that the file does not declare makes the text one input of a table read alone, as it was: {@code customer} is declared. */
    @ParameterizedTest
    @ValueSource(strings = {"customer in debt", "customer in good standing", "customer and partner", "customer.vip or gold",
            "customer.age between 18 and limit", "terms and conditions or customer"})
    void a_table_read_alone_reads_an_expression_only_of_names_its_file_declares(String text) {
        var inputs = input("customer", "") + input("terms and conditions", "boolean") + input("flag", "boolean");
        var label = "<input label=\"" + text + "\"><inputExpression typeRef=\"boolean\"><text/></inputExpression></input>";
        for (var column : List.of(table(text, "customer", "terms and conditions"), table(text),
                table("x", "customer").replaceFirst("<input>.*</input>", label))) {
            var table = DmnReader.read(dmn(inputs + column));

            assertThat(columns(table)).containsExactly(text);
            assertThat(engine(table).evaluate(Map.of(text, "true"))).contains("20");
        }
        var cell = DmnReader.read(dmn(inputs + decision("D", requires("customer", "flag") + logic("flag", "boolean", text))));

        assertThat(cell.namedInputs()).containsExactly(Map.entry(text, ColumnType.BOOLEAN));
        assertThat(engine(cell).evaluate(Map.of("flag", "true", text, "true"))).contains("20");
    }

    /** An input data that has the whole text for its name, though the decision does not require it, is still that one input. */
    @Test
    void a_table_read_alone_keeps_the_name_of_an_input_data_it_does_not_require() {
        var inputs = input("customer", "string") + input("customer in debt", "boolean");

        assertThat(columns(DmnReader.read(dmn(inputs + table("customer in debt", "customer"))))).containsExactly("customer in debt");
    }

    @Test
    void a_declared_component_is_read_by_its_name_where_feel_cannot_read_the_text() {
        var type = """
                <itemDefinition name="tP"><itemComponent name="check in"><typeRef>number</typeRef></itemComponent></itemDefinition>""";
        var graph = graph(type + input("period", "tP") + decision("D", requires("period") + logic("period.check in", "number", "2")));

        assertThat(graph.evaluate("D", Map.of("period", Map.of("check in", 2)))).isEqualTo(BigDecimal.valueOf(20));
    }

    /** The names a decision does not require, its own among them, which hold the whole text. */
    static Stream<Arguments> names_out_of_reach() {
        var inputs = input("vip", "boolean") + input("employee", "boolean");
        var reads = requires("vip", "employee");
        var column = logic("vip or employee", "boolean", "true");
        return Stream.of(
                Arguments.of("vip or employee", inputs + decision("vip or employee", reads + column)),
                Arguments.of("vip or employee", inputs + decision("vip or employee", reads + logic("vip", "boolean", "true, vip or employee"))),
                Arguments.of("D", inputs + decision("vip or employee", reads + logic("vip", "boolean", "true")) + decision("D", reads + column)),
                Arguments.of("D", inputs + input("vip or employee", "boolean") + decision("D", reads + column)),
                Arguments.of("D", inputs + input("vip or employee", "boolean")
                        + decision("D", reads + logic("vip", "boolean", "true, vip or employee"))));
    }

    @ParameterizedTest
    @MethodSource("names_out_of_reach")
    void a_name_the_decision_does_not_require_is_no_name_in_it(String decision, String content) {
        var graph = graph(content);
        var engine = engine(DmnReader.read(dmn(content), decision));

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.evaluate(decision, Map.of("vip", true, "employee", false))).isEqualTo(BigDecimal.valueOf(20));
        assertThat(graph.evaluate(decision, Map.of("vip", false, "employee", false)))
                .isEqualTo(BigDecimal.valueOf(content.contains("true, vip or employee") ? 20 : 0));
        assertThat(engine.evaluate(Map.of("vip", "true", "employee", "false"))).contains("20");
    }

    @Test
    void a_business_knowledge_model_reads_its_parameters_not_the_model_s_elements() {
        var graph = graph(input("a or b", "boolean") + input("c", "boolean") + """
                <businessKnowledgeModel id="b" name="B"><variable name="B"/><encapsulatedLogic>
                  <formalParameter name="a"/><formalParameter name="b"/>%s</encapsulatedLogic></businessKnowledgeModel>"""
                .formatted(logic("a or b", "boolean", "true"))
                + decision("D", requires("c", "a or b") + "<knowledgeRequirement><requiredKnowledge href=\"#b\"/></knowledgeRequirement>"
                        + "<literalExpression><text>B(c, false)</text></literalExpression>"));

        assertThat(graph.evaluate("D", Map.of("c", true, "a or b", false))).isEqualTo(BigDecimal.valueOf(20));
    }

    @Test
    void a_decision_it_requires_whose_name_is_the_whole_text_is_read() {
        var requirement = "<informationRequirement><requiredDecision href=\"#d_vip or employee\"/></informationRequirement>";
        var content = input("vip", "boolean") + input("employee", "boolean")
                + decision("vip or employee", requires("vip") + "<literalExpression><text>not(vip)</text></literalExpression>")
                + decision("D", requirement + requires("vip", "employee") + logic("vip or employee", "boolean", "true"));

        assertThat(columns(DmnReader.read(dmn(content), "D"))).containsExactly("vip or employee");
        assertThat(graph(content).evaluate("D", Map.of("vip", true, "employee", true))).isEqualTo(BigDecimal.ZERO);
    }

    /** What a file that states no requirement leaves open: a table read alone may read all its elements. */
    @Test
    void a_decision_that_states_no_requirement_may_read_every_element() {
        var table = DmnReader.read(dmn(input("days", "number") + input("days in weekend", "boolean") + table("days in weekend")));

        assertThat(columns(table)).containsExactly("days in weekend");
    }

    private static final String PERIODS = """
            <itemDefinition name="tP"><itemComponent name="days"><typeRef>number</typeRef></itemComponent>
              <itemComponent name="days in weekend"><typeRef>number</typeRef></itemComponent></itemDefinition>
            <itemDefinition name="tPs" isCollection="true"><typeRef>tP</typeRef></itemDefinition>
            <itemDefinition name="tYear"><itemComponent name="periods"><typeRef>tPs</typeRef></itemComponent></itemDefinition>""";

    /**
     * The input expression's type, that of the iterator's {@code in} (DMN 1.5, Table 91), what a construct runs over, its type
     * and that of the input data {@code x} it reads. A filter's {@code in} declares no type.
     */
    static Stream<Arguments> domains() {
        return Stream.of("number", "").flatMap(type -> Stream.of(
                Arguments.of(type, "", " typeRef=\"tPs\"", "x", "", false),
                Arguments.of(type, "", "", "x", "tPs", false),
                Arguments.of(type, "", "", "x.periods", "tYear", true),
                Arguments.of(type, "", "", "x.periods[days > 1]", "tYear", true),
                Arguments.of(type, " typeRef=\"tPs\"", "", "x", "", false),
                Arguments.of(type, " typeRef=\"tPs\"", " typeRef=\"Any\"", "x", "", false),
                Arguments.of(type, " typeRef=\"tPs\"", "", "reverse(reverse(x))", "tPs", false),
                Arguments.of(type, " typeRef=\"tPs\"", "", "if x = null then [] else x", "tPs", false)));
    }

    @ParameterizedTest
    @MethodSource("domains")
    void what_a_boxed_iterator_or_filter_binds_is_of_the_type_of_the_elements(String typeRef, String inType, String domainType, String domain,
            String type, boolean inYear) {
        var in = "<in%s><literalExpression%s><text>%s</text></literalExpression></in>".formatted(inType, domainType, domain.replace(">", "&gt;"));
        var is20 = "<context><contextEntry><variable name=\"r\"/>%s</contextEntry><contextEntry><literalExpression><text>r = 20</text>"
                + "</literalExpression></contextEntry></context>";
        var table = logic("q.days in weekend", typeRef, "2");
        var periods = List.of(Map.of("days", 7, "days in weekend", 2), Map.of("days", 5, "days in weekend", 0));
        var given = Map.<String, Object>of("x", inYear ? Map.of("periods", periods) : periods);

        var boxed = Map.of(
                "<for iteratorVariable=\"q\">" + in + "<return>" + table + "</return></for>", List.of(BigDecimal.valueOf(20), BigDecimal.ZERO),
                "<some iteratorVariable=\"q\">" + in + "<satisfies>" + is20.formatted(table) + "</satisfies></some>", true,
                "<every iteratorVariable=\"q\">" + in + "<satisfies>" + is20.formatted(table) + "</satisfies></every>", false);
        boxed.forEach((content, expected) -> assertThat(
                graph(PERIODS + input("x", type) + decision("D", requires("x") + content)).evaluate("D", given)).as(content).isEqualTo(expected));
        if (!inType.isEmpty()) {
            return;
        }
        var filter = graph(PERIODS + input("x", type) + decision("D", requires("x") + "<filter>" + in + "<match>"
                + is20.formatted(table.replace("q.", "item.")) + "</match></filter>"));
        assertThat(filter.evaluate("D", given)).asInstanceOf(InstanceOfAssertFactories.LIST).hasSize(1);
    }

    @Test
    void the_type_of_an_iterator_s_in_is_written_and_read_back() {
        var model = DmnReader.readModel(dmn(PERIODS + input("x", "") + decision("D", requires("x") + "<for iteratorVariable=\"q\">"
                + "<in typeRef=\"tPs\"><literalExpression><text>reverse(x)</text></literalExpression></in><return>"
                + logic("q.days in weekend", "number", "2") + "</return></for>")));

        assertThat(DmnReader.readModel(new ByteArrayInputStream(DmnWriter.write(model).getBytes(StandardCharsets.UTF_8))).decisions())
                .isEqualTo(model.decisions());
    }

    @Test
    void a_table_read_alone_reads_the_input_data_of_its_file() {
        var table = DmnReader.read(dmn(input("vip", "boolean") + input("employee", "boolean") + table("vip or employee", "vip", "employee")));
        var engine = engine(table);

        assertThat(table.namedInputs()).containsExactly(Map.entry("vip", ColumnType.BOOLEAN), Map.entry("employee", ColumnType.BOOLEAN));
        assertThat(engine.evaluate(Map.of("vip", "false", "employee", "true"))).contains("20");
        assertThat(engine.evaluate(Map.of("vip", "false", "employee", "false"))).contains("0");
    }

    private static PraeceptaEngine<Map<String, String>, String> engine(DecisionTable table) {
        return PraeceptaEngine.<Map<String, String>, String>builder().table(table).inputs(PraeceptaInput::new)
                .output(output -> output.values().get("o")).build();
    }

    /** An input data and the decision that reads it may have one name in a file read as a table, but no decision reads itself. */
    @Test
    void the_decision_s_own_name_is_declared_only_by_an_input_data() {
        var own = input("progress", "") + decision("order", logic("order in progress", "boolean", "true"));

        assertThat(columns(DmnReader.read(dmn(own)))).containsExactly("order in progress");
        assertThat(columns(DmnReader.read(dmn(input("order", "") + own)))).containsExactly("(order in progress)");
    }

    @Test
    void a_label_that_names_what_an_input_reads_is_read_alike() {
        var label = "<input label=\"customer.vip or customer.employee\"><inputExpression typeRef=\"boolean\"><text/></inputExpression></input>";
        var graph = graph(input("customer", "") + table("x", "customer").replaceFirst("<input>.*</input>", label));

        assertThat(graph.evaluate("D", Map.of("customer", CUSTOMER))).isEqualTo(BigDecimal.valueOf(20));
    }

    @Test
    void camunda_s_input_variable_is_a_name_whatever_words_it_holds() {
        var variable = """
                <input xmlns:camunda="http://camunda.org/schema/1.0/dmn" camunda:inputVariable="order in progress">\
                <inputExpression typeRef="boolean"><text/></inputExpression></input>""";

        assertThat(columns(DmnReader.read(dmn(input("order", "") + table("x").replaceFirst("<input>.*</input>", variable)))))
                .containsExactly("order in progress");
    }

    @Test
    void the_parameters_of_a_business_knowledge_model_are_declared_within_it() {
        var graph = graph(STRUCTURE + input("c", "") + """
                <businessKnowledgeModel id="b" name="B"><variable name="B"/><encapsulatedLogic>
                  <formalParameter name="customer"%s/><formalParameter name="days in weekend"/>%s</encapsulatedLogic></businessKnowledgeModel>"""
                .formatted(" typeRef=\"tC\"", logic("customer.vip or customer.employee", "boolean", "true"))
                + decision("D", requires("c") + "<knowledgeRequirement><requiredKnowledge href=\"#b\"/></knowledgeRequirement>"
                        + "<literalExpression><text>B(c, 1)</text></literalExpression>"));

        assertThat(graph.evaluate("D", Map.of("c", CUSTOMER))).isEqualTo(BigDecimal.valueOf(20));
        assertThat(graph.validationReport().issues()).isEmpty();
    }

    @Test
    void the_entries_of_a_boxed_context_are_declared_to_the_ones_after_them() {
        var graph = graph(input("age", "number") + decision("D", requires("age") + """
                <context><contextEntry><variable name="adult"/><literalExpression><text>age >= 18</text></literalExpression></contextEntry>
                  <contextEntry>%s</contextEntry></context>""".formatted(logic("adult and age between 18 and 65", "boolean", "true"))));

        assertThat(graph.evaluate("D", Map.of("age", 30))).isEqualTo(BigDecimal.valueOf(20));
        assertThat(graph.evaluate("D", Map.of("age", 66))).isEqualTo(BigDecimal.ZERO);
    }

    /** An entry may not reference its own key (DMN 1.5, 10.3.2.6): the text reads the input data, in every kind of value. */
    @ParameterizedTest
    @ValueSource(strings = {"vip or employee", "vip and not(employee)", "level between 1 and 5", "level in levels"})
    void an_entry_of_a_context_is_not_in_the_scope_of_its_own_value(String text) {
        var content = input("vip", "boolean") + input("employee", "boolean") + input("level", "number") + input("levels", "");
        var given = Map.<String, Object>of("vip", true, "employee", false, "level", 3, "levels", List.of(3, 4));
        var requires = requires("vip", "employee", "level", "levels");
        var literal = "<literalExpression><text>if " + text + " then 20 else 0</text></literalExpression>";
        var entry = "<context><contextEntry><variable name=\"%s\"/>%s</contextEntry></context>";

        for (var value : List.of(logic(text, "boolean", "true"), logic("vip", "boolean", text), literal, entry.formatted("x", literal))) {
            var graph = graph(content + decision("D", requires + entry.formatted(text, value)));

            assertThat(graph.evaluate("D", given)).as(value).isEqualTo(
                    Map.of(text, value.startsWith("<context>") ? Map.of("x", BigDecimal.valueOf(20)) : BigDecimal.valueOf(20)));
            assertThat(graph.validationReport().issues()).isEmpty();
        }
        var feel = "<literalExpression><text>{\"" + text + "\": " + text + "}</text></literalExpression>";
        assertThat(graph(content + decision("D", requires + feel))
                .evaluate("D", given)).isEqualTo(Map.of(text, true));
    }

    @Test
    void an_entry_of_a_context_is_in_the_scope_of_the_entries_after_it() {
        var graph = graph(input("vip", "boolean") + input("employee", "boolean") + decision("D", requires("vip", "employee") + """
                <context><contextEntry><variable name="vip or employee"/><literalExpression><text>not(vip)</text></literalExpression></contextEntry>
                  <contextEntry>%s</contextEntry></context>""".formatted(logic("vip or employee", "boolean", "true"))));

        assertThat(graph.evaluate("D", Map.of("vip", true, "employee", true))).isEqualTo(BigDecimal.ZERO);
    }

    /** A function that an entry defines may invoke itself by the entry's name, wherever in the value it is defined. */
    @Test
    void a_function_in_an_entry_of_a_context_is_in_its_own_scope() {
        var body = "if n &lt;= 1 then 1 else n * count and up(n - 1)";
        var literal = "<literalExpression><text>" + body + "</text></literalExpression>";
        var table = """
                <decisionTable hitPolicy="FIRST"><input><inputExpression typeRef="number"><text>n</text></inputExpression></input>
                <output name="o" typeRef="number"/><rule><inputEntry><text>&lt;= 1</text></inputEntry><outputEntry><text>1</text></outputEntry></rule>
                <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>n * count and up(n - 1)</text></outputEntry></rule>
                </decisionTable>""";
        var function = "<functionDefinition><formalParameter name=\"n\" typeRef=\"number\"/>%s</functionDefinition>";
        var feel = "<literalExpression><text>function(n) " + body + "</text></literalExpression>";
        var either = "<conditional><if><literalExpression><text>true</text></literalExpression></if><then>%s</then>"
                + "<else><literalExpression><text>null</text></literalExpression></else></conditional>";

        for (var value : List.of(function.formatted(literal), function.formatted(table), feel, either.formatted(function.formatted(table)))) {
            var graph = graph(decision("D", "<context><contextEntry><variable name=\"count and up\"/>" + value + "</contextEntry><contextEntry>"
                    + "<literalExpression><text>count and up(5)</text></literalExpression></contextEntry></context>"));

            assertThat(graph.evaluate("D", Map.of())).as(value).isEqualTo(BigDecimal.valueOf(120));
            assertThat(graph.validationReport().issues()).isEmpty();
        }
        assertThat(graph(decision("D", "<literalExpression><text>{\"count and up\": function(n) " + body + ", r: count and up(5)}.r</text>"
                + "</literalExpression>")).evaluate("D", Map.of())).isEqualTo(BigDecimal.valueOf(120));
    }

    @Test
    void the_elements_of_an_imported_model_are_declared_by_their_qualified_names() {
        var library = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="l" name="l" namespace="urn:lib">
                <itemDefinition name="tP"><itemComponent name="days in weekend"><typeRef>number</typeRef></itemComponent></itemDefinition>
                <inputData id="c" name="customer"><variable name="customer"/></inputData>
                <inputData id="p" name="period"><variable name="period" typeRef="tP"/></inputData></definitions>""";
        var model = """
                <import name="Lib" namespace="urn:lib" importType="https://www.omg.org/spec/DMN/20230324/MODEL/"/>
                <decision id="D" name="D"><variable name="D"/>
                  <informationRequirement><requiredInput href="urn:lib#c"/></informationRequirement>%s</decision>
                <decision id="E" name="E"><variable name="E"/>
                  <informationRequirement><requiredInput href="urn:lib#p"/></informationRequirement>%s</decision>"""
                .formatted(logic("Lib.customer.vip or Lib.customer.employee", "boolean", "true"),
                        logic("Lib.period.days in weekend", "number", "2"));
        var graph = DecisionGraph.builder().model(DmnReader.readModel(dmn(model),
                (namespace, location) -> new ByteArrayInputStream(library.getBytes(StandardCharsets.UTF_8)))).build();

        assertThat(graph.evaluate("D", Map.of("Lib.customer", CUSTOMER))).isEqualTo(BigDecimal.valueOf(20));
        assertThat(graph.evaluate("E", Map.of("Lib.period", Map.of("days in weekend", 2)))).isEqualTo(BigDecimal.valueOf(20));
        assertThat(graph.validationReport().issues()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"customer.vip or customer.employee", "not(customer.employee and customer.vip)",
            "false, customer.vip or customer.employee"})
    void a_cell_is_read_alike(String cell) {
        var graph = graph(input("customer", "") + input("flag", "boolean")
                + decision("D", requires("customer", "flag") + logic("flag", "boolean", cell)));

        assertThat(graph.evaluate("D", Map.of("customer", CUSTOMER, "flag", true))).isEqualTo(BigDecimal.valueOf(20));
        assertThat(graph.evaluate("D", Map.of("customer", Map.of("vip", true, "employee", true), "flag", false)))
                .isEqualTo(BigDecimal.valueOf(cell.startsWith("customer") ? 0 : 20));
        assertThat(graph.validationReport().issues()).isEmpty();
    }

    @Test
    void a_cell_that_names_a_column_or_an_input_data_compares_with_it() {
        var content = input("days", "number") + input("days in month", "number") + decision("D", requires("days", "days in month") + """
                <decisionTable><input><inputExpression typeRef="number"><text>days</text></inputExpression></input><output name="o"/>
                <rule><inputEntry><text>&lt; days in month</text></inputEntry><outputEntry><text>1</text></outputEntry></rule></decisionTable>""");

        assertThat(tableOf(graph(content), "D").namedInputs()).containsExactly(Map.entry("days in month", ColumnType.NUMBER));
        assertThat(graph(content).evaluate("D", Map.of("days", 3, "days in month", 30))).isEqualTo(BigDecimal.ONE);
    }

    @Test
    void a_cell_that_compares_with_the_start_of_an_expression_is_rejected_as_in_feel() {
        var model = dmn(input("customer", "") + input("flag", "boolean")
                + decision("D", requires("customer", "flag") + logic("flag", "boolean", "= customer.vip or customer.employee")));

        assertThatThrownBy(() -> DecisionGraph.read(model)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("Decision 'D', rule 1, column 'flag'").hasMessageContaining("unexpected 'or customer.employee'");
    }

    @Test
    void an_expression_that_nests_too_deeply_is_rejected_not_read_as_a_name() {
        var model = dmn(input("customer", "") + table("customer.a" + " or customer.b".repeat(400), "customer"));

        assertThatThrownBy(() -> DecisionGraph.read(model)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("nests more than 300 levels");
    }

    @Test
    void two_inputs_of_one_such_expression_each_test_it() {
        var column = "<input><inputExpression typeRef=\"boolean\"><text>vip or employee</text></inputExpression></input>";
        var table = DmnReader.read(dmn(input("vip", "boolean") + input("employee", "boolean") + decision("D", """
                <decisionTable>%s%1$s<output name="o"/><rule><inputEntry><text>true</text></inputEntry>
                <inputEntry><text>not(false)</text></inputEntry><outputEntry><text>1</text></outputEntry></rule></decisionTable>"""
                .formatted(column))));

        assertThat(columns(table)).containsExactly("(vip or employee)", "((vip or employee))");
    }

    @Test
    void what_is_written_reads_back_the_same() {
        var content = input("customer", "") + input("days in weekend", "boolean") + requiresAll();
        var model = DmnReader.readModel(dmn(content));
        var table = ((DecisionLogic.Table) model.decisions().getFirst().logic()).table();
        var code = new DecisionTable("code", HitPolicy.FIRST, null,
                List.of(new InputColumn("days", ColumnType.NUMBER), new InputColumn("days in weekend", ColumnType.NUMBER)),
                List.of(new OutputColumn("o", ColumnType.STRING, List.of())), List.of());

        assertThat(DmnReader.readModel(new ByteArrayInputStream(DmnWriter.write(model).getBytes(StandardCharsets.UTF_8))).decisions())
                .isEqualTo(model.decisions());
        var read = DmnReader.read(new ByteArrayInputStream(DmnWriter.write(table).getBytes(StandardCharsets.UTF_8)));
        assertThat(read.inputs()).isEqualTo(table.inputs());
        assertThat(read.rules()).isEqualTo(table.rules());
        assertThat(columns(DmnReader.read(new ByteArrayInputStream(DmnWriter.write(code).getBytes(StandardCharsets.UTF_8)))))
                .containsExactly("days", "days in weekend");
    }

    private static String requiresAll() {
        return decision("D", requires("customer", "days in weekend") + """
                <decisionTable hitPolicy="FIRST"><input><inputExpression typeRef="boolean"><text>customer.vip or customer.employee</text>
                </inputExpression></input><input><inputExpression typeRef="boolean"><text>days in weekend</text></inputExpression></input>
                <output name="o" typeRef="string"/>
                <rule><inputEntry><text>true</text></inputEntry><inputEntry><text>customer.vip and customer.employee</text></inputEntry>
                <outputEntry><text>"a"</text></outputEntry></rule></decisionTable>""");
    }
}
