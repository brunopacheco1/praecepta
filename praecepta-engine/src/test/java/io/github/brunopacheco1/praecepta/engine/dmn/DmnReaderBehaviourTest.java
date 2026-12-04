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

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable.InputColumn;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable.OutputColumn;
import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;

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
