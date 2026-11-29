/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;

/**
 * What compares times below the millisecond in a decision table (docs/DMN-CONFORMANCE.md, case 18): FEEL compares
 * them to the millisecond, but a table's simple cells, the cells that compare with another input, and the MIN and MAX
 * of a COLLECT compare them to the nanosecond.
 */
class SubMillisecondTablesTest {

    private static final String DEFINITIONS = "<definitions xmlns=\"https://www.omg.org/spec/DMN/20230324/MODEL/\" id=\"d\" name=\"d\""
            + " namespace=\"n\">%s</definitions>";

    private static PraeceptaEngine<Map<String, String>, Map<String, String>> engine(String table) {
        var xml = DEFINITIONS.formatted("<decision id=\"t\" name=\"T\">" + table + "</decision>");
        return PraeceptaEngine.<Map<String, String>, Map<String, String>>builder()
                .table(DmnReader.read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))))
                .inputs(PraeceptaInput::new).output(PraeceptaOutput::values).logValidationReport(false).build();
    }

    @Test
    void a_simple_cell_compares_to_the_nanosecond() {
        var engine = engine("""
                <decisionTable hitPolicy="FIRST">
                  <input><inputExpression typeRef="time"><text>at</text></inputExpression></input>
                  <output name="hit" typeRef="string"/>
                  <rule><inputEntry><text>time("10:30:00.0001")</text></inputEntry><outputEntry><text>"yes"</text></outputEntry></rule>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"no"</text></outputEntry></rule>
                </decisionTable>""");

        assertThat(engine.evaluate(Map.of("at", "10:30:00.0001"))).containsExactly(Map.of("hit", "yes"));
        assertThat(engine.evaluate(Map.of("at", "10:30:00.0002"))).as("equal to the millisecond").containsExactly(Map.of("hit", "no"));
    }

    @Test
    void a_cell_that_compares_with_another_input_compares_to_the_nanosecond() {
        var engine = engine("""
                <decisionTable hitPolicy="FIRST">
                  <input><inputExpression typeRef="time"><text>a</text></inputExpression></input>
                  <input><inputExpression typeRef="time"><text>b</text></inputExpression></input>
                  <output name="hit" typeRef="string"/>
                  <rule><inputEntry><text>= b</text></inputEntry><inputEntry><text>-</text></inputEntry>
                    <outputEntry><text>"equal"</text></outputEntry></rule>
                  <rule><inputEntry><text>-</text></inputEntry><inputEntry><text>-</text></inputEntry>
                    <outputEntry><text>"differ"</text></outputEntry></rule>
                </decisionTable>""");

        assertThat(engine.evaluate(Map.of("a", "10:30:00.0001", "b", "10:30:00.0001"))).containsExactly(Map.of("hit", "equal"));
        assertThat(engine.evaluate(Map.of("a", "10:30:00.0002", "b", "10:30:00.0001"))).containsExactly(Map.of("hit", "differ"));
    }

    /** The two outputs are equal to the millisecond: MIN and MAX tell them apart, whichever rule comes first. */
    @ParameterizedTest
    @CsvSource({"MIN, 10:30:00.0001", "MAX, 10:30:00.0002"})
    void collect_min_and_max_compare_to_the_nanosecond(String aggregation, LocalTime expected) {
        var xml = DEFINITIONS.formatted("""
                <inputData id="k" name="k"><variable name="k" typeRef="string"/></inputData>
                <decision id="t" name="T"><variable name="T" typeRef="time"/>
                  <informationRequirement><requiredInput href="#k"/></informationRequirement>
                  <decisionTable hitPolicy="COLLECT" aggregation="%s">
                    <input><inputExpression typeRef="string"><text>k</text></inputExpression></input>
                    <output typeRef="time"/>
                    <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>time("10:30:00.0002")</text></outputEntry></rule>
                    <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>time("10:30:00.0001")</text></outputEntry></rule>
                    <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>time("10:30:00.00015")</text></outputEntry></rule>
                  </decisionTable>
                </decision>""".formatted(aggregation));
        var graph = DecisionGraph.builder().model(DmnReader.readModel(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))))
                .logValidationReport(false).build();

        assertThat(graph.evaluate("T", Map.of("k", "x"))).isEqualTo(expected);
    }
}
