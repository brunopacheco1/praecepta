/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.dmn;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;

/**
 * The types a decision table of a model gets for the columns and outputs that declare none: from what a column reads,
 * at its path or as a list, from its decision's variable, or from its literal entries (#150, survivors of ModelTypes).
 */
class ModelTypesTest {

    private static DecisionTable table(String elements) {
        var xml = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="https://example.com/m">
                %s
                </definitions>""".formatted(elements);
        var model = DmnReader.readModel(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        return ((DecisionLogic.Table) model.decisions().getLast().logic()).table();
    }

    /** A decision D whose table reads this input expression, with a string output. */
    private static String reading(String inputData, String expression) {
        return inputData + """
                <decision id="d" name="D"><informationRequirement><requiredInput href="#i"/></informationRequirement>
                  <decisionTable>
                    <input><inputExpression><text>%s</text></inputExpression></input><output name="o" typeRef="string"/>
                    <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"x"</text></outputEntry></rule>
                  </decisionTable>
                </decision>""".formatted(expression);
    }

    @Test
    void a_column_that_reads_a_path_has_the_type_of_the_component_it_reads() {
        var table = table(reading("""
                <itemDefinition name="tLoan"><itemComponent name="amount"><typeRef>number</typeRef></itemComponent></itemDefinition>
                <inputData id="i" name="Loan"><variable name="Loan" typeRef="tLoan"/></inputData>""", "Loan.amount"));

        assertThat(table.inputs().getFirst().type()).isEqualTo(ColumnType.NUMBER);
        assertThat(table.listInputs()).isEmpty();
    }

    @Test
    void a_column_that_reads_a_list_or_computes_one_is_a_column_of_lists() {
        var read = table(reading("""
                <itemDefinition name="tNumbers" isCollection="true"><typeRef>number</typeRef></itemDefinition>
                <inputData id="i" name="Scores"><variable name="Scores" typeRef="tNumbers"/></inputData>""", "Scores"));
        var computed = table(reading("""
                <inputData id="i" name="Age"><variable name="Age" typeRef="number"/></inputData>""", "[Age, Age]"));

        assertThat(read.inputs().getFirst().type()).isEqualTo(ColumnType.NUMBER);
        assertThat(read.listInputs()).containsExactly("Scores");
        assertThat(computed.inputs().getFirst().type()).isEqualTo(ColumnType.NUMBER);
        assertThat(computed.listInputs()).containsExactly("[Age, Age]");
    }

    /** An output that declares no type takes its literal entries' one type; entries of several types leave it untyped. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "\"a\" | \"b\" | STRING | true",
        "1     | 2     | NUMBER | true",
        "null  | 2     | NUMBER | true",
        "1     | \"b\" | STRING | false"
    })
    void an_untyped_output_takes_the_type_its_literal_entries_share(String first, String second, ColumnType type, boolean typed) {
        var table = table("""
                <decision id="d" name="D"><decisionTable hitPolicy="FIRST">
                  <input><inputExpression typeRef="number"><text>1</text></inputExpression></input><output name="o"/>
                  <rule><inputEntry><text>&lt; 0</text></inputEntry><outputEntry><text>%s</text></outputEntry></rule>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>%s</text></outputEntry></rule>
                </decisionTable></decision>""".formatted(first, second));

        assertThat(table.outputs().getFirst().type()).isEqualTo(type);
        assertThat(table.outputs().getFirst().typed()).isEqualTo(typed);
    }

    @Test
    void an_untyped_output_takes_its_decisions_type_or_the_component_of_its_name() {
        var single = table("""
                <decision id="d" name="D"><variable name="D" typeRef="date"/><decisionTable hitPolicy="FIRST">
                  <input><inputExpression typeRef="number"><text>1</text></inputExpression></input><output name="o"/>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>date("2024-01-01")</text></outputEntry></rule>
                </decisionTable></decision>""");
        var components = table("""
                <itemDefinition name="tOut">
                  <itemComponent name="a"><typeRef>number</typeRef></itemComponent>
                  <itemComponent name="b"><typeRef>boolean</typeRef></itemComponent>
                </itemDefinition>
                <decision id="d" name="D"><variable name="D" typeRef="tOut"/><decisionTable hitPolicy="FIRST">
                  <input><inputExpression typeRef="number"><text>1</text></inputExpression></input><output name="a"/><output name="b"/>
                  <rule><inputEntry><text>-</text></inputEntry>
                    <outputEntry><text>1</text></outputEntry><outputEntry><text>true</text></outputEntry></rule>
                </decisionTable></decision>""");

        assertThat(single.outputs().getFirst().type()).isEqualTo(ColumnType.DATE);
        assertThat(components.outputs()).extracting(DecisionTable.OutputColumn::type).containsExactly(ColumnType.NUMBER, ColumnType.BOOLEAN);
    }

    private static final String DEFINITIONS = """
            <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="https://example.com/m">
            %s
            </definitions>""";
    private static final String AGE = "<inputData id=\"i\" name=\"Age\"><variable name=\"Age\" typeRef=\"number\"/></inputData>";

    /**
     * A decision D that requires Age, of a variable of that typeRef (none if blank), whose table has an Age column,
     * these outputs and one rule of these output entries.
     */
    private static String decision(String variableType, String table, String outputs, String... entries) {
        var rule = new StringBuilder("<rule><inputEntry><text>-</text></inputEntry>");
        for (var entry : entries) {
            rule.append("<outputEntry><text>").append(entry).append("</text></outputEntry>");
        }
        return AGE + """
                <decision id="d" name="D"><variable name="D"%s/>
                  <informationRequirement><requiredInput href="#i"/></informationRequirement>
                  <decisionTable hitPolicy="FIRST"%s><input><inputExpression><text>Age</text></inputExpression></input>%s%s</rule>
                  </decisionTable></decision>""".formatted(variableType.isBlank() ? "" : " typeRef=\"" + variableType + "\"", table, outputs,
                rule);
    }

    @Test
    void a_table_read_alone_types_a_computed_column_from_the_decisions_of_its_file() {
        var xml = DEFINITIONS.formatted("""
                <decision id="r" name="Rate"><variable name="Rate" typeRef="number"/><literalExpression><text>2</text></literalExpression></decision>
                <decision id="d" name="D"><decisionTable>
                  <input><inputExpression><text>Rate * 2</text></inputExpression></input><output name="o" typeRef="string"/>
                  <rule><inputEntry><text>&gt; 1</text></inputEntry><outputEntry><text>"x"</text></outputEntry></rule>
                </decisionTable></decision>""");

        var table = DmnReader.read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), "D");

        assertThat(table.inputs().getFirst().type()).isEqualTo(ColumnType.NUMBER);
    }

    @Test
    void a_table_in_a_boxed_context_types_its_columns_from_the_entries_before_it_and_from_the_model() {
        var xml = DEFINITIONS.formatted(AGE + """
                <decision id="d" name="D"><informationRequirement><requiredInput href="#i"/></informationRequirement>
                  <context>
                    <contextEntry><variable name="Limit" typeRef="number"/><literalExpression><text>10</text></literalExpression></contextEntry>
                    <contextEntry><variable name="T"/><decisionTable>
                      <input><inputExpression><text>Limit</text></inputExpression></input>
                      <input><inputExpression><text>Age</text></inputExpression></input><output name="o" typeRef="string"/>
                      <rule><inputEntry><text>&gt; 1</text></inputEntry><inputEntry><text>&gt; 1</text></inputEntry>
                        <outputEntry><text>"x"</text></outputEntry></rule>
                    </decisionTable></contextEntry>
                  </context>
                </decision>""");
        var model = DmnReader.readModel(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        var context = (DecisionLogic.Context) model.decisions().getFirst().logic();
        var table = ((DecisionLogic.Table) context.entries().getLast().value()).table();

        assertThat(table.inputs()).extracting(DecisionTable.InputColumn::type).containsExactly(ColumnType.NUMBER, ColumnType.NUMBER);
    }

    @Test
    void a_column_that_reads_a_name_nothing_provides_is_read_untyped() {
        var table = table(reading(AGE.replace("Age", "Other"), "Unknown"));

        assertThat(table.inputs().getFirst().name()).isEqualTo("Unknown");
    }

    @Test
    void an_untyped_output_takes_its_decisions_type_where_its_entries_give_none() {
        var numbers = """
                <itemDefinition name="tNumbers" isCollection="true"><typeRef>number</typeRef></itemDefinition>""";
        var components = """
                <itemDefinition name="tOut">
                  <itemComponent name="a"><typeRef>date</typeRef></itemComponent>
                  <itemComponent name="b"><typeRef>boolean</typeRef></itemComponent>
                </itemDefinition>""";

        assertThat(table(decision("number", "", "<output name=\"o\"/>", "null")).outputs().getFirst().type()).isEqualTo(ColumnType.NUMBER);
        assertThat(table(numbers + decision("tNumbers", "", "<output name=\"o\"/>", "null")).outputs().getFirst().type())
                .isEqualTo(ColumnType.NUMBER);
        assertThat(table(decision("", " typeRef=\"date\"", "<output name=\"o\"/>", "null")).outputs().getFirst().type())
                .as("the table's typeRef, where the variable declares none").isEqualTo(ColumnType.DATE);
        assertThat(table(components + decision("tOut", "", "<output name=\"a\"/><output name=\"b\"/>", "null", "null")).outputs())
                .extracting(DecisionTable.OutputColumn::type).containsExactly(ColumnType.DATE, ColumnType.BOOLEAN);
        assertThat(table(decision("number", "", "<output name=\"o\" typeRef=\"string\"/>", "null")).outputs().getFirst().type())
                .as("an output's own typeRef").isEqualTo(ColumnType.STRING);
    }

    @Test
    void an_untyped_output_takes_the_type_its_computed_entries_and_default_give() {
        var computed = table(decision("", "", "<output name=\"o\"/>", "Age + 1"));
        var withDefault = table(decision("", "", "<output name=\"o\"><defaultOutputEntry><text>\"none\"</text></defaultOutputEntry></output>",
                "Age + 1"));
        var count = table(decision("", " aggregation=\"COUNT\" hitPolicy=\"COLLECT\"", "<output name=\"o\"/>", "Age + 1")
                .replace("hitPolicy=\"FIRST\" aggregation", "aggregation"));

        assertThat(computed.outputs().getFirst().type()).isEqualTo(ColumnType.NUMBER);
        assertThat(computed.outputs().getFirst().typed()).isTrue();
        // entries and default of two types give the output no type of their own: its default's literal types it
        assertThat(withDefault.outputs().getFirst().type()).as("a default of another type than the entries").isEqualTo(ColumnType.STRING);
        assertThat(count.outputs().getFirst().type()).as("COUNT's output says nothing of its value").isEqualTo(ColumnType.STRING);
    }

    @Test
    void an_untyped_output_whose_entry_reads_a_column_of_lists_is_typed_by_what_it_computes() {
        var table = table("""
                <itemDefinition name="tNumbers" isCollection="true"><typeRef>number</typeRef></itemDefinition>
                <inputData id="i" name="Scores"><variable name="Scores" typeRef="tNumbers"/></inputData>
                <decision id="d" name="D"><informationRequirement><requiredInput href="#i"/></informationRequirement>
                  <decisionTable><input><inputExpression><text>Scores</text></inputExpression></input><output name="o"/>
                    <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>count(Scores)</text></outputEntry></rule>
                  </decisionTable>
                </decision>""");

        assertThat(table.outputs().getFirst().type()).isEqualTo(ColumnType.NUMBER);
        assertThat(table.outputs().getFirst().typed()).isTrue();
    }

    @Test
    void a_column_that_reads_a_decision_has_the_decisions_type() {
        var table = table("""
                <decision id="r" name="Rate"><variable name="Rate" typeRef="number"/><literalExpression><text>2</text></literalExpression></decision>
                <decision id="d" name="D"><informationRequirement><requiredDecision href="#r"/></informationRequirement>
                  <decisionTable><input><inputExpression><text>Rate</text></inputExpression></input><output name="o" typeRef="string"/>
                    <rule><inputEntry><text>&gt; 1</text></inputEntry><outputEntry><text>"x"</text></outputEntry></rule>
                  </decisionTable>
                </decision>""");

        assertThat(table.inputs().getFirst().type()).isEqualTo(ColumnType.NUMBER);
    }
}
