/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidInputException;

/**
 * How a decision table of a graph takes the value of an input data the model declares no type for: made a value of its
 * column's type, element by element for a column of lists, or rejected (#150, survivors of GraphNodes.TableNode).
 */
class GraphNodesTest {

    private static DecisionGraph graph(String elements) {
        var xml = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="https://example.com/m">
                %s
                </definitions>""".formatted(elements);
        return DecisionGraph.builder().model(DmnReader.readModel(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))))
                .logValidationReport(false).build();
    }

    @Test
    void a_value_of_an_untyped_input_data_is_made_a_value_of_its_columns_type_or_rejected() {
        var graph = graph("""
                <inputData id="s" name="Since"/>
                <decision id="d" name="D"><informationRequirement><requiredInput href="#s"/></informationRequirement>
                  <decisionTable hitPolicy="FIRST">
                    <input><inputExpression typeRef="date"><text>Since</text></inputExpression></input><output typeRef="string"/>
                    <rule><inputEntry><text>&gt;= date("2020-01-01")</text></inputEntry><outputEntry><text>"recent"</text></outputEntry></rule>
                    <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"old"</text></outputEntry></rule>
                  </decisionTable>
                </decision>""");

        assertThat(graph.evaluate("D", Map.of("Since", LocalDate.of(2021, 5, 1)))).isEqualTo("recent");
        assertThat(graph.evaluate("D", Map.of("Since", "2021-05-01"))).as("text, as a date").isEqualTo("recent");
        assertThat(graph.evaluate("D", Map.of("Since", "2019-05-01"))).isEqualTo("old");
        var sinceANumber = Map.<String, Object>of("Since", 42);
        assertThatThrownBy(() -> graph.evaluate("D", sinceANumber)).isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("Input Since=42 is not a date");
    }

    @Test
    void the_elements_of_a_list_an_untyped_input_data_gives_are_each_made_values_of_the_columns_type() {
        var graph = graph("""
                <itemDefinition name="tScores" isCollection="true"><typeRef>number</typeRef></itemDefinition>
                <inputData id="s" name="Scores"/>
                <decision id="d" name="D"><informationRequirement><requiredInput href="#s"/></informationRequirement>
                  <decisionTable hitPolicy="FIRST">
                    <input><inputExpression typeRef="tScores"><text>Scores</text></inputExpression></input><output typeRef="string"/>
                    <rule><inputEntry><text>list contains(?, 2)</text></inputEntry><outputEntry><text>"has two"</text></outputEntry></rule>
                    <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"no"</text></outputEntry></rule>
                  </decisionTable>
                </decision>""");

        assertThat(graph.evaluate("D", Map.of("Scores", List.of(1, 2)))).as("integers, as numbers").isEqualTo("has two");
        assertThat(graph.evaluate("D", Map.of("Scores", List.of(new BigDecimal(3))))).isEqualTo("no");
        var scoresOfText = Map.<String, Object>of("Scores", List.of("x"));
        assertThatThrownBy(() -> graph.evaluate("D", scoresOfText)).isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("Input Scores=x is not a valid number");
    }
}
