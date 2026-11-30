/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/** The analysis of a decision graph where a model is not what it should be: what it notes, and what it never does (#154). */
class GraphAnalysisTest {

    private static final FeelType NUMBER = FeelType.of(ColumnType.NUMBER);

    private static DecisionModel read(String elements) {
        var xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="https://example.com/m">
                %s
                </definitions>
                """.formatted(elements);
        return DmnReader.readModel(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    private static DecisionGraph graph(DecisionModel model) {
        return DecisionGraph.builder().model(model).logValidationReport(false).build();
    }

    /**
     * A decision service parameter that names an element of the other kind is reported, and has no slot: nothing reads
     * its type from that element.
     */
    @Test
    void a_service_parameter_of_the_wrong_kind_has_no_slot() {
        var model = new DecisionModel("M", List.of(new DecisionModel.InputData("Amount", NUMBER)),
                List.of(new DecisionModel.Decision("Label", List.of(), List.of(), new DecisionLogic.LiteralExpression("\"x\"")),
                        new DecisionModel.Decision("Out", List.of(), List.of(), new DecisionLogic.LiteralExpression("1"))),
                List.of(), List.of(new DecisionModel.DecisionService("S", List.of("Out"), List.of(), List.of("Amount"), List.of("Label"),
                        FeelType.ANY)), Map.of());

        var analysis = new GraphAnalysis(model, false, Map.of());

        assertThat(analysis.serviceParameters[0]).as("input data 'Label', then input decision 'Amount'").containsExactly(-1, -1);
        assertThat(analysis.issues()).extracting(ValidationReport.Issue::detail).containsExactly(
                "decision service 'S' takes input data 'Label', which is a decision, not input data",
                "decision service 'S' takes decision 'Amount', which is input data, not a decision");
        // the types of the elements they name, a string and a number, are not the parameters'
        assertThat(analysis.types[analysis.slots.ofService(0)]).isInstanceOfSatisfying(FeelType.FunctionOf.class,
                function -> assertThat(function.parameters()).containsExactly(FeelType.ANY, FeelType.ANY));
    }

    /** A decision without logic that requires what the model does not have cannot be evaluated for that first reason. */
    @Test
    void a_decision_without_logic_keeps_the_first_reason_it_cannot_be_evaluated() {
        var model = new DecisionModel("M", List.of(),
                List.of(new DecisionModel.Decision("Judge", List.of("nowhere"), List.of(), new DecisionLogic.NoLogic(FeelType.ANY))));

        var graph = graph(model);

        assertThatThrownBy(() -> graph.evaluate("Judge", Map.of())).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Decision 'Judge' cannot be evaluated: decision 'Judge' requires decision 'nowhere', which is not in the model");
    }

    /** A decision without an expression to evaluate has a node that refuses to be evaluated, saying why, rather than one of null. */
    @Test
    void a_decision_without_an_expression_is_never_evaluated() {
        var graph = graph(new DecisionModel("M", List.of(), List.of(
                new DecisionModel.Decision("None", List.of(), List.of(), new DecisionLogic.NoLogic(FeelType.ANY)),
                new DecisionModel.Decision("Bad", List.of(), List.of(), new DecisionLogic.LiteralExpression("1 +")))));

        assertThat(List.of("None", "Bad")).map(graph::canEvaluate).containsOnly(false);
        assertThatThrownBy(() -> graph.evaluate("Bad", Map.of())).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageStartingWith("Decision 'Bad' cannot be evaluated: decision 'Bad': ");
        var node = new GraphNodes.Unevaluable("None", "it has no decision logic");
        assertThatThrownBy(() -> node.evaluate(new Object[0], null)).isInstanceOf(IllegalStateException.class)
                .hasMessage("decision 'None' cannot be evaluated: it has no decision logic");
        assertThat(node.report().issues()).isEmpty();
    }

    /** Decisions that cannot be ordered rank after those that can, each with a rank of its own. */
    @Test
    void no_two_decisions_share_a_rank() {
        var rank = DecisionGraph.rank(new int[] {2, 0}, 4);

        assertThat(rank).containsExactly(1, 3, 0, 5);
        assertThat(Arrays.stream(rank).distinct().count()).isEqualTo(4);
    }

    /** Both passes that block what requires an invocable that cannot be evaluated say so in the same words. */
    @Test
    void what_requires_a_business_knowledge_model_that_cannot_be_evaluated_says_so_in_one_way() {
        var graph = graph(read("""
                <businessKnowledgeModel id="k" name="K">
                  <knowledgeRequirement><requiredKnowledge href="#nowhere"/></knowledgeRequirement>
                  <encapsulatedLogic><literalExpression><text>1</text></literalExpression></encapsulatedLogic>
                </businessKnowledgeModel>
                <businessKnowledgeModel id="l" name="L">
                  <knowledgeRequirement><requiredKnowledge href="#k"/></knowledgeRequirement>
                  <encapsulatedLogic><literalExpression><text>K()</text></literalExpression></encapsulatedLogic>
                </businessKnowledgeModel>
                <decision id="d" name="D">
                  <knowledgeRequirement><requiredKnowledge href="#k"/></knowledgeRequirement>
                  <literalExpression><text>K()</text></literalExpression>
                </decision>"""));

        assertThatThrownBy(() -> graph.evaluate("D", Map.of())).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Decision 'D' cannot be evaluated: decision 'D' requires business knowledge model 'K', which cannot be evaluated: "
                        + "business knowledge model 'K' requires business knowledge model 'nowhere', which is not in the model");
        assertThatThrownBy(() -> graph.invokeKnowledgeModel("L", Map.of())).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Business knowledge model 'L' cannot be evaluated: it requires business knowledge model 'K', which cannot be evaluated");
    }

    /**
     * A decision table within a boxed expression that reads a component its requirement's type does not have makes its
     * decision a type mismatch, which the decision's own paths report ({@code GraphTypes.checkPaths}): FEEL resolves a
     * path in a literal expression itself, but a table's column is a name and a path.
     */
    @Test
    void a_table_within_a_boxed_expression_that_reads_a_missing_component_is_a_type_mismatch() {
        var graph = graph(read("""
                <inputData id="n" name="Name"><variable name="Name" typeRef="string"/></inputData>
                <decision id="d" name="D">
                  <informationRequirement><requiredInput href="#n"/></informationRequirement>
                  <context>
                    <contextEntry><variable name="t"/>
                      <decisionTable hitPolicy="FIRST">
                        <input><inputExpression><text>Name.first</text></inputExpression></input>
                        <output typeRef="string"/>
                        <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"yes"</text></outputEntry></rule>
                      </decisionTable>
                    </contextEntry>
                    <contextEntry><literalExpression><text>t</text></literalExpression></contextEntry>
                  </context>
                </decision>"""));

        assertThat(graph.validationReport().issues(Kind.TYPE_MISMATCH)).extracting(ValidationReport.Issue::detail)
                .containsExactly("decision 'D' reads 'Name.first', but 'Name' is a string, which has no component 'first'");
        assertThat(graph.canEvaluate("D")).isFalse();
    }

    /** A decision whose context holds a decision table, over {@code Birth} (a date), whose one column reads {@code %s}. */
    private static final String EMBEDDED_DATE_TABLE = """
            <inputData id="b" name="Birth"><variable name="Birth" typeRef="date"/></inputData>
            <decision id="d" name="D"><variable name="D" typeRef="string"/>
              <informationRequirement><requiredInput href="#b"/></informationRequirement>
              <context>
                <contextEntry><variable name="t"/>
                  <decisionTable hitPolicy="FIRST">
                    <input><inputExpression typeRef="number"><text>%s</text></inputExpression></input>
                    <output typeRef="string"/>
                    <rule><inputEntry><text>&gt;= 2000</text></inputEntry><outputEntry><text>"21st"</text></outputEntry></rule>
                    <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"20th"</text></outputEntry></rule>
                  </decisionTable>
                </contextEntry>
                <contextEntry><literalExpression><text>t</text></literalExpression></contextEntry>
              </context>
            </decision>""";

    /**
     * A decision table within a boxed expression reads a property of a date ({@code Birth.year}, DMN 1.5, Table 65) as
     * FEEL does, as a decision's own table does (#179).
     */
    @Test
    void a_table_within_a_boxed_expression_may_read_a_property_of_a_date() {
        var graph = graph(read(EMBEDDED_DATE_TABLE.formatted("Birth.year", "Birth.year")));

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.evaluate("D", Map.of("Birth", LocalDate.of(2001, 5, 1)))).isEqualTo("21st");
        assertThat(graph.evaluate("D", Map.of("Birth", LocalDate.of(1999, 5, 1)))).isEqualTo("20th");
    }

    /**
     * A path to a property FEEL does not give a date ({@code hour}) is a type mismatch, whose message says so, within a
     * boxed expression as in a decision's own table (#179).
     */
    @Test
    void a_property_a_date_does_not_have_is_a_type_mismatch_wherever_a_table_reads_it() {
        var embedded = graph(read(EMBEDDED_DATE_TABLE.formatted("Birth.hour", "Birth.hour")));
        var topLevel = graph(read("""
                <inputData id="b" name="Birth"><variable name="Birth" typeRef="date"/></inputData>
                <decision id="d" name="D"><variable name="D" typeRef="string"/>
                  <informationRequirement><requiredInput href="#b"/></informationRequirement>
                  <decisionTable hitPolicy="FIRST">
                    <input><inputExpression typeRef="number"><text>Birth.hour</text></inputExpression></input>
                    <output/>
                    <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"any"</text></outputEntry></rule>
                  </decisionTable>
                </decision>"""));

        for (var graph : List.of(embedded, topLevel)) {
            assertThat(graph.validationReport().issues()).extracting(ValidationReport.Issue::kind, ValidationReport.Issue::detail)
                    .containsExactly(tuple(Kind.TYPE_MISMATCH,
                            "decision 'D' reads 'Birth.hour', but 'Birth' is a date, which has no property 'hour' (DMN 1.5, Table 65)"));
            assertThat(graph.canEvaluate("D")).isFalse();
        }
    }

    /** A resolution is a value: equal to another with the same slot, path, type, error and kind, though its path is an array. */
    @Test
    void a_resolution_is_equal_to_another_of_the_same_parts() {
        var resolution = new GraphAnalysis.Resolution(1, new String[] {"year"}, NUMBER, "no", true);
        var same = new GraphAnalysis.Resolution(1, new String[] {"year"}, NUMBER, "no", true);

        assertThat(resolution).isEqualTo(same).hasSameHashCodeAs(same).isNotEqualTo("year")
                .isNotEqualTo(new GraphAnalysis.Resolution(2, new String[] {"year"}, NUMBER, "no", true))
                .isNotEqualTo(new GraphAnalysis.Resolution(1, new String[] {"month"}, NUMBER, "no", true))
                .isNotEqualTo(new GraphAnalysis.Resolution(1, new String[] {"year"}, FeelType.ANY, "no", true))
                .isNotEqualTo(new GraphAnalysis.Resolution(1, new String[] {"year"}, NUMBER, "other", true))
                .isNotEqualTo(new GraphAnalysis.Resolution(1, new String[] {"year"}, NUMBER, "no", false));
        assertThat(resolution.toString()).startsWith("Resolution[1, [year], ").endsWith(", no, true]");
    }

    /** A decision whose table computes a column from Age, into a column of this type, with this input expression. */
    private static final String COMPUTED = """
            <inputData id="age" name="Age"><variable name="Age" typeRef="number"/></inputData>
            <decision id="d" name="D"><variable name="D" typeRef="string"/>
              <informationRequirement><requiredInput href="#age"/></informationRequirement>
              <decisionTable hitPolicy="FIRST">
                <input><inputExpression typeRef="%s"><text>%s</text></inputExpression></input>
                <output typeRef="string"/>
                <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"any"</text></outputEntry></rule>
              </decisionTable>
            </decision>""";

    /**
     * A column whose input expression computes a value of another type than the column's is a type mismatch; one of the
     * column's type fits, and so does an expression whose value is always null, as FEEL gives null there (#150).
     */
    @Test
    void a_computed_column_must_compute_a_value_of_its_type() {
        var mismatch = graph(read(COMPUTED.formatted("string", "Age * 12")));
        assertThat(mismatch.validationReport().issues(Kind.TYPE_MISMATCH)).extracting(ValidationReport.Issue::detail)
                .containsExactly("decision 'D' reads 'Age * 12', a number, into its input 'Age * 12', a string");

        assertThat(graph(read(COMPUTED.formatted("number", "Age * 12"))).validationReport().issues(Kind.TYPE_MISMATCH)).isEmpty();
        assertThat(graph(read(COMPUTED.formatted("string", "Age + \"x\""))).validationReport().issues(Kind.TYPE_MISMATCH)).isEmpty();
    }

    /** A business knowledge model built in code whose FEEL is not valid is reported, and cannot be invoked (#150). */
    @Test
    void a_business_knowledge_model_whose_feel_is_not_valid_is_reported() {
        var broken = new DecisionModel.BusinessKnowledgeModel("broken", List.of(), new DecisionLogic.FunctionDefinition(
                List.of(), new DecisionLogic.LiteralExpression("1 +"), new FeelType.FunctionOf(List.of(), NUMBER)));
        var graph = graph(new DecisionModel("M", List.of(), List.of(), List.of(broken), Map.of()));

        assertThat(graph.validationReport().issues(Kind.INVALID_EXPRESSION)).extracting(ValidationReport.Issue::detail).containsExactly(
                "business knowledge model 'broken': in the function's body: '1 +' is not a valid FEEL expression: a value is missing at the end");
        assertThatThrownBy(() -> graph.invokeKnowledgeModel("broken", Map.of())).isInstanceOf(InvalidDecisionTableException.class);
    }

    /** A business knowledge model that invokes another it does not require is reported (DMN 1.5, 6.3.10) (#150). */
    @Test
    void a_business_knowledge_model_that_invokes_one_it_does_not_require_is_reported() {
        var graph = graph(read("""
                <businessKnowledgeModel id="l" name="L"><encapsulatedLogic><literalExpression><text>2</text></literalExpression></encapsulatedLogic>
                </businessKnowledgeModel>
                <businessKnowledgeModel id="j" name="J"><encapsulatedLogic><literalExpression><text>L()</text></literalExpression></encapsulatedLogic>
                </businessKnowledgeModel>"""));

        assertThat(graph.validationReport().issues(Kind.MISSING_REQUIREMENT)).extracting(ValidationReport.Issue::detail)
                .containsExactly("business knowledge model 'J' invokes 'L', which is a business knowledge model it does not require "
                        + "(DMN 1.5, 6.3.10)");
    }

    /**
     * A decision service that evaluates what is not a decision is reported, against that service alone: the business
     * knowledge model and the other service of the model can still be invoked (#150).
     */
    @Test
    void a_decision_service_that_evaluates_what_is_not_a_decision_is_reported_against_it() {
        var graph = graph(read("""
                <businessKnowledgeModel id="k" name="K"><encapsulatedLogic><literalExpression><text>2</text></literalExpression></encapsulatedLogic>
                </businessKnowledgeModel>
                <inputData id="x" name="X"/>
                <decision id="y" name="Y"><literalExpression><text>3</text></literalExpression></decision>
                <decisionService id="good" name="Good"><outputDecision href="#y"/></decisionService>
                <decisionService id="bad" name="Bad"><outputDecision href="#x"/></decisionService>"""));

        assertThat(graph.validationReport().issues(Kind.MISSING_REQUIREMENT)).extracting(ValidationReport.Issue::detail)
                .containsExactly("decision service 'Bad' evaluates decision 'X', which is input data, not a decision");
        assertThat(graph.invokeKnowledgeModel("K", Map.of()).value()).isEqualTo(new java.math.BigDecimal(2));
    }

    /** A decision service's input decisions take its arguments: they are not evaluated within it (DMN 1.5, 6.3.9) (#150). */
    @Test
    void a_decision_services_input_decision_takes_its_argument() {
        var graph = graph(read("""
                <decision id="b" name="B"><literalExpression><text>1</text></literalExpression></decision>
                <decision id="a" name="A"><informationRequirement><requiredDecision href="#b"/></informationRequirement>
                  <literalExpression><text>B * 10</text></literalExpression></decision>
                <decisionService id="s" name="S"><outputDecision href="#a"/><inputDecision href="#b"/></decisionService>
                <decision id="d" name="D"><knowledgeRequirement><requiredKnowledge href="#s"/></knowledgeRequirement>
                  <literalExpression><text>S(5)</text></literalExpression></decision>"""));

        assertThat(graph.evaluate("D", Map.of())).isEqualTo(new java.math.BigDecimal(50));
    }
}
