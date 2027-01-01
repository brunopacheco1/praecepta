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

    /** Where FEEL reads no expression in the text, a name it may be stays one. */
    @ParameterizedTest
    @ValueSource(strings = {"check in", "check between shops", "check.in progress", "check out in or"})
    void a_text_that_is_no_expression_stays_a_name(String text) {
        assertThat(columns(DmnReader.read(dmn(input("check", "") + input("check out", "") + table(text))))).containsExactly(text);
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
        var own = decision("order", logic("order in progress", "boolean", "true"));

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
