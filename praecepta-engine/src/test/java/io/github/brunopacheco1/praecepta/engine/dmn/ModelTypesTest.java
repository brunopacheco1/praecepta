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
}
