/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/**
 * The types a decision requirement graph gives its decisions where they are not worked out from what each reads in
 * order: in a cycle, behind a blocked or always-null expression, and through the business knowledge models and decision
 * services they invoke (#150, survivors of GraphTypes).
 */
class GraphTypesTest {

    private static final FeelType NUMBER = FeelType.of(ColumnType.NUMBER);
    private static final FeelType STRING = FeelType.of(ColumnType.STRING);

    private static DecisionGraph graph(String elements) {
        var xml = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="https://example.com/m">
                %s
                </definitions>""".formatted(elements);
        return DecisionGraph.builder().model(DmnReader.readModel(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))))
                .logValidationReport(false).build();
    }

    /** A decision in a cycle is never evaluated, but has a type: the one it declares, or its table's. */
    @Test
    void a_decision_in_a_cycle_has_the_type_it_declares_or_its_tables() {
        var graph = graph("""
                <decision id="a" name="A"><variable name="A" typeRef="number"/>
                  <informationRequirement><requiredDecision href="#b"/></informationRequirement>
                  <literalExpression><text>B + 1</text></literalExpression>
                </decision>
                <decision id="b" name="B">
                  <informationRequirement><requiredDecision href="#a"/></informationRequirement>
                  <decisionTable>
                    <input><inputExpression typeRef="number"><text>A</text></inputExpression></input><output typeRef="string"/>
                    <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"x"</text></outputEntry></rule>
                  </decisionTable>
                </decision>""");

        assertThat(graph.type("A")).isEqualTo(NUMBER);
        assertThat(graph.type("B")).isEqualTo(STRING);
    }

    /**
     * A decision whose expression cannot be evaluated, or is always null, or gives a type its decision does not declare
     * has the type it declares, which what reads it is typed with.
     */
    @Test
    void a_decision_that_gives_no_value_of_its_type_has_the_type_it_declares() {
        var graph = graph("""
                <decision id="d" name="D"><variable name="D" typeRef="string"/>
                  <literalExpression><text>Nowhere + 1</text></literalExpression></decision>
                <decision id="e" name="E"><variable name="E" typeRef="number"/><literalExpression><text>"a" + 1</text></literalExpression></decision>
                <decision id="f" name="F"><variable name="F" typeRef="number"/><literalExpression><text>"text"</text></literalExpression></decision>
                <decision id="g" name="G">
                  <informationRequirement><requiredDecision href="#e"/></informationRequirement>
                  <informationRequirement><requiredDecision href="#f"/></informationRequirement>
                  <literalExpression><text>E + F</text></literalExpression>
                </decision>""");

        assertThat(graph.type("D")).isEqualTo(STRING);
        assertThat(graph.type("E")).isEqualTo(NUMBER);
        assertThat(graph.type("F")).isEqualTo(NUMBER);
        // read as numbers: a sum of numbers, not a type mismatch
        assertThat(graph.type("G")).isEqualTo(NUMBER);
        assertThat(graph.validationReport().issues(Kind.ALWAYS_NULL)).extracting(ValidationReport.Issue::detail)
                .noneMatch(detail -> detail.startsWith("decision 'G'"));
    }

    /** A business knowledge model that invokes one the model lists after it is typed after that one. */
    @Test
    void a_business_knowledge_model_is_typed_after_those_it_invokes() {
        var graph = graph("""
                <businessKnowledgeModel id="k1" name="K1">
                  <knowledgeRequirement><requiredKnowledge href="#k2"/></knowledgeRequirement>
                  <encapsulatedLogic><formalParameter name="x"/>
                    <literalExpression><text>K2(x) * 2</text></literalExpression></encapsulatedLogic>
                </businessKnowledgeModel>
                <businessKnowledgeModel id="k2" name="K2">
                  <encapsulatedLogic><formalParameter name="x" typeRef="number"/>
                    <literalExpression><text>x + 1</text></literalExpression></encapsulatedLogic>
                </businessKnowledgeModel>
                <decision id="d" name="D">
                  <knowledgeRequirement><requiredKnowledge href="#k1"/></knowledgeRequirement>
                  <literalExpression><text>K1(3)</text></literalExpression>
                </decision>""");

        assertThat(graph.type("D")).isEqualTo(NUMBER);
        assertThat(graph.evaluate("D", Map.of())).isEqualTo(new BigDecimal(8));
    }

    /** A decision that invokes a decision service is typed with the service's type: its one output decision's. */
    @Test
    void a_decision_that_invokes_a_decision_service_has_its_outputs_type() {
        var graph = graph("""
                <decision id="x" name="X"><literalExpression><text>40 + 2</text></literalExpression></decision>
                <decisionService id="s" name="S"><outputDecision href="#x"/></decisionService>
                <decision id="y" name="Y">
                  <knowledgeRequirement><requiredKnowledge href="#s"/></knowledgeRequirement>
                  <literalExpression><text>S()</text></literalExpression>
                </decision>""");

        assertThat(graph.type("Y")).isEqualTo(NUMBER);
        assertThat(graph.evaluate("Y", Map.of())).isEqualTo(new BigDecimal(42));
    }

    /** An expression whose value is null whatever its inputs, with no reason FEEL gives, is reported as null. */
    @Test
    void an_expression_that_is_null_is_reported_as_null() {
        var graph = graph("""
                <decision id="n" name="N"><literalExpression><text>null</text></literalExpression></decision>""");

        assertThat(graph.validationReport().issues(Kind.ALWAYS_NULL)).extracting(ValidationReport.Issue::detail)
                .containsExactly("decision 'N': in literal expression 'null', it is null; its value is null (DMN 1.5, 10.3.2.15)");
    }

    /** A decision that declares a type over a value only the inputs tell the type of keeps its declared type, checked when evaluated. */
    @Test
    void a_decision_over_a_value_of_any_type_has_the_type_it_declares() {
        var graph = graph("""
                <inputData id="x" name="X"/>
                <decision id="d" name="D"><variable name="D" typeRef="number"/>
                  <informationRequirement><requiredInput href="#x"/></informationRequirement>
                  <literalExpression><text>X</text></literalExpression>
                </decision>""");

        assertThat(graph.type("D")).isEqualTo(NUMBER);
        assertThat(graph.evaluate("D", Map.of("X", 7))).isEqualTo(new BigDecimal(7));
    }

    /** A decision two others require is typed once, so what its typing reports is reported once. */
    @Test
    void a_decision_several_others_require_is_typed_once() {
        var graph = graph("""
                <decision id="a" name="A"><literalExpression><text>"a" + 1</text></literalExpression></decision>
                <decision id="b" name="B"><informationRequirement><requiredDecision href="#a"/></informationRequirement>
                  <literalExpression><text>A</text></literalExpression></decision>
                <decision id="c" name="C"><informationRequirement><requiredDecision href="#a"/></informationRequirement>
                  <literalExpression><text>A</text></literalExpression></decision>
                <decision id="d" name="D">
                  <informationRequirement><requiredDecision href="#b"/></informationRequirement>
                  <informationRequirement><requiredDecision href="#c"/></informationRequirement>
                  <literalExpression><text>[B, C]</text></literalExpression>
                </decision>""");

        assertThat(graph.validationReport().issues(Kind.ALWAYS_NULL)).extracting(ValidationReport.Issue::detail)
                .filteredOn(detail -> detail.startsWith("decision 'A'")).hasSize(1);
    }

    /** A business knowledge model that invokes itself reads itself as any function, so what it gives is evaluated, not null. */
    @Test
    void a_recursive_business_knowledge_model_is_evaluated() {
        var graph = graph("""
                <businessKnowledgeModel id="f" name="Fact">
                  <knowledgeRequirement><requiredKnowledge href="#f"/></knowledgeRequirement>
                  <encapsulatedLogic><formalParameter name="n" typeRef="number"/>
                    <literalExpression><text>if n &lt;= 1 then 1 else n * Fact(n - 1)</text></literalExpression></encapsulatedLogic>
                </businessKnowledgeModel>
                <decision id="d" name="D">
                  <knowledgeRequirement><requiredKnowledge href="#f"/></knowledgeRequirement>
                  <literalExpression><text>Fact(5)</text></literalExpression>
                </decision>""");

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.evaluate("D", Map.of())).isEqualTo(new BigDecimal(120));
    }

    /** A business knowledge model that invokes a decision service, typed after the decisions, reads it as any function. */
    @Test
    void a_business_knowledge_model_that_invokes_a_decision_service_is_evaluated() {
        var graph = graph("""
                <decision id="x" name="X"><literalExpression><text>40 + 2</text></literalExpression></decision>
                <decisionService id="s" name="S"><outputDecision href="#x"/></decisionService>
                <businessKnowledgeModel id="k" name="K">
                  <knowledgeRequirement><requiredKnowledge href="#s"/></knowledgeRequirement>
                  <encapsulatedLogic><literalExpression><text>S() + 1</text></literalExpression></encapsulatedLogic>
                </businessKnowledgeModel>
                <decision id="d" name="D">
                  <knowledgeRequirement><requiredKnowledge href="#k"/></knowledgeRequirement>
                  <literalExpression><text>K()</text></literalExpression>
                </decision>""");

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.evaluate("D", Map.of())).isEqualTo(new BigDecimal(43));
    }

    /** FEEL names an item definition by its whole name, of more than four words too. */
    @Test
    void an_item_definition_of_five_words_is_a_type_feel_names() {
        var graph = graph("""
                <itemDefinition id="a" name="the age of a person"><typeRef>number</typeRef></itemDefinition>
                <decision id="d" name="D">
                  <literalExpression><text>[5, "a"][item instance of the age of a person]</text></literalExpression>
                </decision>""");

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.evaluate("D", Map.of())).isEqualTo(List.of(new BigDecimal(5)));
    }

    /** A hyphen in an item definition's name is no minus. */
    @Test
    void an_item_definition_with_a_hyphen_in_its_name_is_a_type_feel_names() {
        var graph = graph("""
                <itemDefinition id="a" name="t-Age"><typeRef>number</typeRef></itemDefinition>
                <decision id="d" name="D">
                  <literalExpression><text>[5, "a"][item instance of t-Age]</text></literalExpression>
                </decision>""");

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.evaluate("D", Map.of())).isEqualTo(List.of(new BigDecimal(5)));
    }
}
