/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.dmn;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable.InputColumn;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable.OutputColumn;
import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/** Pins how the reader names tables and columns, treats blank value lists and reads output entries. */
class DmnReaderBehaviourTest {

    @Test
    void a_decision_without_a_name_is_named_by_its_id_and_an_output_by_its_label() {
        var table = DmnReader.read(stream(model("", """
                <decision id="pricing"><decisionTable>
                  <input label="age"><inputExpression typeRef="number"/></input>
                  <output label="Price" typeRef="number"/><output name="Tier"/>
                </decisionTable></decision>""")));

        Assertions.assertThat(table.name()).isEqualTo("pricing");
        Assertions.assertThat(table.inputs()).containsExactly(new InputColumn("age", ColumnType.NUMBER));
        Assertions.assertThat(table.outputs()).containsExactly(
                new OutputColumn("Price", ColumnType.NUMBER), new OutputColumn("Tier", ColumnType.STRING));
    }

    /** Camunda's own attribute names the variable an empty input expression tests (docs/DMN-CONFORMANCE.md, case 43). */
    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
        "label=\"Task ID\" camunda:inputVariable=\"taskId\"><inputExpression typeRef=\"string\"><text> </text></inputExpression> | taskId",
        "label=\"Task ID\" camunda:inputVariable=\" taskId \"> | taskId",
        "label=\"Task ID\" camunda:inputVariable=\" \"><inputExpression typeRef=\"string\"/> | Task ID",
        "label=\"Task ID\" camunda:inputVariable=\"taskId\"><inputExpression typeRef=\"string\"><text>id</text></inputExpression> | id",
    })
    void an_empty_input_expression_is_read_from_camundas_input_variable_before_the_label(String input, String column) {
        var table = DmnReader.read(stream(model("", """
                <decision id="d" name="d"><decisionTable xmlns:camunda="http://camunda.org/schema/1.0/dmn">
                  <input %s</input><output name="o"/>
                </decisionTable></decision>""".formatted(input))));

        Assertions.assertThat(table.inputs()).containsExactly(new InputColumn(column, ColumnType.STRING));
    }

    @Test
    void an_input_that_nothing_names_is_rejected_by_its_position() {
        var dmn = stream(model("", """
                <decision id="d" name="d"><decisionTable>
                  <input><inputExpression><text>a</text></inputExpression></input><input label=" "><inputExpression/></input><output name="o"/>
                </decisionTable></decision>"""));

        Assertions.assertThatThrownBy(() -> DmnReader.read(dmn)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Decision 'd': input 2 has no input expression");
    }

    /** A variable is read by a FEEL name; another one, which Camunda 7 would read, is rejected rather than read as an expression. */
    @ParameterizedTest
    @ValueSource(strings = {"my-var", "a + b", "1st", "x[1]", "a..b", "\"x\"", "-"})
    void an_input_variable_that_is_no_name_is_rejected(String variable) {
        var dmn = stream(model("", camunda("<input label=\"L\" camunda:inputVariable=\"" + variable.replace("\"", "&quot;") + "\"/>")));

        Assertions.assertThatThrownBy(() -> DmnReader.read(dmn)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Decision 'd': input 1 has no input expression, and its camunda:inputVariable '" + variable
                        + "' is not a name FEEL can read; rename the variable, or write the input expression");
    }

    /** Unless the model has an input data or a decision of that name, which FEEL then reads by it. */
    @Test
    void an_input_variable_of_an_input_datas_name_is_read_by_it() {
        var elements = "<inputData id=\"i\" name=\"my-var\"><variable name=\"my-var\" typeRef=\"number\"/></inputData>"
                + camunda("<input camunda:inputVariable=\"my-var\"/>").replace("<decisionTable",
                        "<informationRequirement><requiredInput href=\"#i\"/></informationRequirement><decisionTable")
                        .replace("</decisionTable>", "<rule><inputEntry><text>1</text></inputEntry><outputEntry><text>\"y\"</text>"
                                + "</outputEntry></rule></decisionTable>");

        var graph = DecisionGraph.builder().model(DmnReader.readModel(stream(model("", elements)))).logValidationReport(false).build();

        Assertions.assertThat(graph.evaluate("d", Map.of("my-var", 1))).isEqualTo("y");
        Assertions.assertThat(graph.evaluate("d", Map.of("my-var", 2))).isNull();
        var alone = stream(model("", elements));
        Assertions.assertThatThrownBy(() -> DmnReader.read(alone)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("camunda:inputVariable 'my-var'");
    }

    private static String camunda(String inputs) {
        return "<decision id=\"d\" name=\"d\"><decisionTable xmlns:camunda=\"http://camunda.org/schema/1.0/dmn\">" + inputs
                + "<output name=\"o\"/></decisionTable></decision>";
    }

    private static String input(String expression, String variable, String label) {
        return "<input label=\"" + label + "\"" + (variable.isEmpty() ? "" : " camunda:inputVariable=\"" + variable + "\"")
                + "><inputExpression typeRef=\"number\"><text>" + expression + "</text></inputExpression></input>";
    }

    /** A second column that tests what another does is that expression in parentheses, which has its value. */
    @Test
    void columns_of_one_input_are_each_a_column() {
        var table = DmnReader.read(stream(model("", camunda(input("", "a.b", "1") + input("", "a.b", "2") + input("(a.b)", "", "3")
                + input("a.b", "", "4") + input("Case Id", "", "") + input("", "", "Case Id") + input("x * 2", "", "") + input("x * 2", "", "")
                + input("y // y", "", "") + input("y // y", "", "")))));

        Assertions.assertThat(table.inputs()).extracting(InputColumn::name).containsExactly("a.b", "((a.b))", "(a.b)", "(((a.b)))", "Case Id",
                "(Case Id)", "x * 2", "(x * 2)", "y // y", "(y // y\n)");
        Assertions.assertThat(table.inputs()).extracting(InputColumn::type).containsOnly(ColumnType.NUMBER);
    }

    /** Each column keeps its own cells and input values, in a table read alone and in a model, whichever way each names the input. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"'' | a | '' | a", "a | '' | '' | a", "'' | a | a | ''", "a | '' | a | ''",
        "a + 1 - 1 | '' | a + 1 - 1 | ''"})
    void columns_of_one_input_each_test_it(String first, String firstVariable, String second, String secondVariable) {
        var rules = "<rule><inputEntry><text>&gt; 5</text></inputEntry><inputEntry><text>&lt; 10</text></inputEntry>"
                + "<outputEntry><text>\"in\"</text></outputEntry></rule><rule><inputEntry><text>-</text></inputEntry>"
                + "<inputEntry><text>20</text></inputEntry><outputEntry><text>\"twenty\"</text></outputEntry></rule>";
        var elements = "<inputData id=\"i\" name=\"a\"><variable name=\"a\" typeRef=\"number\"/></inputData>"
                + camunda(input(first, firstVariable, "L1") + input(second, secondVariable, "L2")).replace("<decisionTable",
                        "<informationRequirement><requiredInput href=\"#i\"/></informationRequirement><decisionTable")
                        .replace("</decisionTable>", rules + "</decisionTable>");
        var model = DmnReader.readModel(stream(model("", elements)));
        var graph = DecisionGraph.builder().model(model).logValidationReport(false).build();
        var engine = PraeceptaEngine.<Map<String, String>, Map<String, String>>builder().table(DmnReader.read(stream(model("", elements))))
                .inputs(PraeceptaInput::new).output(PraeceptaOutput::values).logValidationReport(false).build();

        Assertions.assertThat(graph.validationReport().issues()).isEmpty();
        Assertions.assertThat(DmnReader.readModel(stream(DmnWriter.write(model)))).isEqualTo(model);
        for (var expected : Map.of(3, "", 7, "in", 12, "", 20, "twenty").entrySet()) {
            var output = expected.getValue();
            Assertions.assertThat(graph.evaluate("d", Map.of("a", expected.getKey()))).isEqualTo(output.isEmpty() ? null : output);
            Assertions.assertThat(engine.evaluate(Map.of("a", String.valueOf(expected.getKey()))))
                    .isEqualTo(output.isEmpty() ? List.of() : List.of(Map.of("o", output)));
        }
    }

    /** A list, and a column whose type only its input data gives, alike. */
    @Test
    void columns_of_one_list_each_test_it() {
        var list = "<input camunda:inputVariable=\"l\"><inputExpression typeRef=\"tStrings\"/></input>";
        var elements = "<itemDefinition name=\"tStrings\" isCollection=\"true\"><typeRef>string</typeRef></itemDefinition>"
                + "<inputData id=\"i\" name=\"l\"><variable name=\"l\" typeRef=\"tStrings\"/></inputData>"
                + camunda(list + list.replace(" typeRef=\"tStrings\"", "") + list).replace("<decisionTable",
                        "<informationRequirement><requiredInput href=\"#i\"/></informationRequirement><decisionTable").replace("</decisionTable>",
                                "<rule><inputEntry><text>list contains(?, \"p\")</text></inputEntry><inputEntry><text>list contains(?, \"q\")</text>"
                                + "</inputEntry><inputEntry><text>-</text></inputEntry><outputEntry><text>\"both\"</text></outputEntry></rule>"
                                + "</decisionTable>");
        var graph = DecisionGraph.builder().model(DmnReader.readModel(stream(model("", elements)))).logValidationReport(false).build();

        Assertions.assertThat(graph.evaluate("d", Map.of("l", List.of("p", "q")))).isEqualTo("both");
        Assertions.assertThat(graph.evaluate("d", Map.of("l", List.of("p")))).isNull();
    }

    /** An input expression that computes a list is a column of lists in a graph too, where it was taken for a single value. */
    @Test
    void a_column_that_computes_a_list_holds_lists_in_a_graph() {
        var elements = "<itemDefinition name=\"tStrings\" isCollection=\"true\"><typeRef>string</typeRef></itemDefinition>"
                + "<inputData id=\"i\" name=\"l\"><variable name=\"l\" typeRef=\"tStrings\"/></inputData>"
                + camunda(input("append(l, \"z\")", "", "").replace("number", "tStrings")).replace("<decisionTable",
                        "<informationRequirement><requiredInput href=\"#i\"/></informationRequirement><decisionTable").replace("</decisionTable>",
                                "<rule><inputEntry><text>list contains(?, \"p\")</text></inputEntry><outputEntry><text>\"hit\"</text></outputEntry>"
                                + "</rule></decisionTable>");
        var graph = DecisionGraph.builder().model(DmnReader.readModel(stream(model("", elements)))).logValidationReport(false).build();

        Assertions.assertThat(graph.evaluate("d", Map.of("l", List.of("p", "q")))).isEqualTo("hit");
        Assertions.assertThat(graph.evaluate("d", Map.of("l", List.of("q")))).isNull();
    }

    /** One value is of one type. */
    @Test
    void columns_of_one_input_declared_of_two_types_are_rejected() {
        var dmn = stream(model("", camunda(input("", "a", "1") + input("", "a", "2").replace("number", "string"))));

        Assertions.assertThatThrownBy(() -> DmnReader.read(dmn)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Decision 'd', input 'a': inputs 1 and 2 read it as a number and as a string; one value is of one type");
    }

    /** An input that declares no type has the type another input declares for the value they both read. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void a_column_without_a_type_takes_that_of_another_that_reads_the_same_value(boolean declaredFirst) {
        var declared = input("", "a", "1");
        var undeclared = declared.replace(" typeRef=\"number\"", "");
        var table = DmnReader.read(stream(model("", camunda(declaredFirst ? declared + undeclared : undeclared + declared))));

        Assertions.assertThat(undeclared).isNotEqualTo(declared);
        Assertions.assertThat(table.inputs()).extracting(DecisionTable.InputColumn::name).containsExactly("a", "(a)");
        Assertions.assertThat(table.inputs()).extracting(DecisionTable.InputColumn::type).containsOnly(ColumnType.NUMBER);
    }

    /** A blank {@code typeRef}, as some modelers write one, is none. */
    @Test
    void a_blank_type_ref_counts_as_none() {
        var model = DmnReader.readModel(stream(model("", """
                <inputData id="i" name="a"><variable name="a" typeRef=" "/></inputData>
                <decision id="d" name="d"><variable name="d" typeRef=" "/>
                  <informationRequirement><requiredInput href="#i"/></informationRequirement><decisionTable>
                  <input><inputExpression typeRef=" "><text>a</text></inputExpression></input><output name="o" typeRef=" "/>
                </decisionTable></decision>""")));

        Assertions.assertThat(model.inputData().getFirst().type()).isEqualTo(FeelType.ANY);
        var logic = (DecisionLogic.Table) model.decisions().getFirst().logic();
        Assertions.assertThat(logic.type()).isEqualTo(FeelType.ANY);
        Assertions.assertThat(logic.table().inputs()).containsExactly(new InputColumn("a", ColumnType.STRING));
        Assertions.assertThat(logic.table().outputs()).extracting(OutputColumn::type).containsExactly(ColumnType.STRING);
    }

    @Test
    void blank_value_lists_count_as_none() {
        var table = DmnReader.read(stream(model("""
                <itemDefinition name="tAge"><typeRef>number</typeRef><allowedValues><text>[0..150]</text></allowedValues></itemDefinition>
                <itemDefinition name="tAdult"><typeRef>tns:tAge</typeRef><allowedValues><text> </text></allowedValues></itemDefinition>""", """
                <decision id="d" name="d"><decisionTable>
                  <input><inputExpression typeRef="tAdult"><text>age</text></inputExpression><inputValues><text> </text></inputValues></input>
                  <input><inputExpression typeRef="string"><text>country</text></inputExpression><inputValues/></input>
                  <output name="o"><outputValues><text>
                  </text></outputValues></output>
                </decisionTable></decision>""")));

        Assertions.assertThat(table.inputs()).containsExactly(
                new InputColumn("age", ColumnType.NUMBER, "[0..150]"), // from the base type, through a prefixed name
                new InputColumn("country", ColumnType.STRING));
        Assertions.assertThat(table.outputs()).containsExactly(new OutputColumn("o", ColumnType.STRING));
    }

    @Test
    void unquoted_entries_of_a_string_output_keep_the_text_of_their_literal() {
        var table = DmnReader.read(stream(model("", """
                <decision id="d" name="d"><decisionTable hitPolicy="RULE ORDER">
                  <input><inputExpression><text>a</text></inputExpression></input>
                  <output name="o"/>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>1.50</text></outputEntry></rule>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>true</text></outputEntry></rule>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>date("2025-01-31")</text></outputEntry></rule>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>time("08:30")</text></outputEntry></rule>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>date and time("2025-01-31T08:30")</text></outputEntry></rule>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"quoted"</text></outputEntry></rule>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry><text> null </text></outputEntry></rule>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry/></rule>
                </decisionTable></decision>""")));

        var values = table.rules().stream().map(rule -> rule.output().values().get("o")).toList();
        Assertions.assertThat(values).containsExactly("1.50", "true", "2025-01-31", "08:30:00", "2025-01-31T08:30:00", "quoted", null, null);
    }

    @Test
    void output_entries_that_are_neither_literals_nor_an_input_name_nor_an_expression_are_rejected() {
        // an unquoted word is a FEEL name (DMN 1.5, 10.3.1.2), which the engine reads as an input of the table
        var word = DmnReader.read(stream(model("", table("string", "PT"))));
        Assertions.assertThat(word.rules().getFirst().output().expressions()).containsEntry("o", "PT");
        Assertions.assertThat(word.namedInputs()).containsEntry("PT", ColumnType.STRING);
        var list = stream(model("", table("number", "1, 2")));
        Assertions.assertThatThrownBy(() -> DmnReader.read(list))
                .isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageStartingWith("Decision 'd', rule 1, output 'o': '1, 2' is not a FEEL expression");
        var literal = stream(model("", table("number", "\"one\"")));
        Assertions.assertThatThrownBy(() -> DmnReader.read(literal))
                .isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Decision 'd', rule 1, output 'o': '\"one\"' is not a literal number");
    }

    @Test
    void an_output_entry_naming_an_input_refers_to_it() {
        var table = DmnReader.read(stream(model("", table("string", " a "))));
        Assertions.assertThat(table.rules().getFirst().output())
                .isEqualTo(new PraeceptaOutput(Map.of(), Map.of("o", "a")));
        // the input must be of the output's type; a string output takes any input as text
        var mismatch = stream(model("", table("number", "a")));
        Assertions.assertThatThrownBy(() -> DmnReader.read(mismatch))
                .isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Decision 'd', rule 1, output 'o': names input 'a', a string, but the output is a number");
    }

    @Test
    void a_rule_keeps_its_input_entries_as_written() {
        var table = DmnReader.read(stream(model("", """
                <decision id="d" name="d"><decisionTable>
                  <input><inputExpression typeRef="number"><text>a</text></inputExpression></input>
                  <output name="o"/>
                  <rule><inputEntry><text>  [1..2), &gt; 5 </text></inputEntry><outputEntry><text>"x"</text></outputEntry></rule>
                </decisionTable></decision>""")));

        Assertions.assertThat(table.rules().getFirst().input().values()).isEqualTo(Map.of("a", "[1..2), > 5"));
        Assertions.assertThat(table.rules().getFirst().priority()).isEqualTo(1);
        Assertions.assertThat(table.outputs()).isEqualTo(List.of(new OutputColumn("o", ColumnType.STRING)));
    }

    @Test
    void decisions_without_a_table_are_not_counted() {
        var xml = model("", """
                <decision id="x" name="Lookup"><literalExpression><text>1</text></literalExpression></decision>
                """ + table("string", "\"a\""));
        Assertions.assertThat(DmnReader.read(stream(xml)).name()).isEqualTo("d");
        var named = stream(xml);
        Assertions.assertThatThrownBy(() -> DmnReader.read(named, "Lookup"))
                .isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("DMN model has no decision table named 'Lookup'; it has [d]");
        var none = stream(model("", "<decision id=\"x\" name=\"Lookup\"/>"));
        Assertions.assertThatThrownBy(() -> DmnReader.read(none))
                .isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("DMN model has no decision table");
    }

    @Test
    void a_table_read_alone_without_outputs_is_rejected_and_its_single_untyped_output_takes_the_tables_type_ref() {
        var noOutput = stream(model("", """
                <decision id="d" name="D"><decisionTable><input><inputExpression><text>a</text></inputExpression></input>
                </decisionTable></decision>"""));
        Assertions.assertThatThrownBy(() -> DmnReader.read(noOutput))
                .isInstanceOf(InvalidDecisionTableException.class).hasMessage("Decision 'D': the decision table has no output");

        var typed = DmnReader.read(stream(model("", """
                <decision id="d" name="D"><decisionTable typeRef="number">
                  <input><inputExpression><text>a</text></inputExpression></input><output/>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>1</text></outputEntry></rule>
                </decisionTable></decision>""")));
        Assertions.assertThat(typed.outputs().getFirst().type()).isEqualTo(ColumnType.NUMBER);
    }

    /** An output entry of a table read alone reads a column by its name, though the name holds a keyword. */
    @Test
    void an_entry_of_a_table_read_alone_reads_its_columns_by_their_names() {
        var table = DmnReader.read(stream(model("", """
                <decision id="d" name="D"><decisionTable>
                  <input><inputExpression typeRef="number"><text>Days in Week</text></inputExpression></input><output name="o" typeRef="number"/>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>Days in Week + 1</text></outputEntry></rule>
                </decisionTable></decision>""")));
        var engine = PraeceptaEngine.<Map<String, String>, PraeceptaOutput>builder()
                .table(table).inputs(PraeceptaInput::new).output(output -> output).logValidationReport(false).build();

        Assertions.assertThat(engine.inputs()).containsExactly("Days in Week");
        Assertions.assertThat(engine.evaluate(Map.of("Days in Week", "7")).getFirst().values().get("o")).hasToString("8");
    }

    private static String table(String outputType, String outputEntry) {
        return """
                <decision id="d" name="d"><decisionTable>
                  <input><inputExpression><text>a</text></inputExpression></input>
                  <output name="o" typeRef="%s"/>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>%s</text></outputEntry></rule>
                </decisionTable></decision>""".formatted(outputType, outputEntry);
    }

    private static String model(String itemDefinitions, String decisions) {
        return """
                <definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/" xmlns:tns="n" id="m" name="m" namespace="n">
                %s
                %s
                </definitions>""".formatted(itemDefinitions, decisions);
    }

    private static InputStream stream(String xml) {
        return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
    }
}
