/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnWriter;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/** Decision services (DMN 1.5, 6.3.9), invoked by the decisions that require them and from outside the model. */
class DecisionServicesTest {

    private static final FeelType NUMBER = FeelType.of(ColumnType.NUMBER);

    private static DecisionModel model(String name) {
        try (var dmn = DecisionServicesTest.class.getResourceAsStream("/dmn/graph/" + name)) {
            return DmnReader.readModel(dmn);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static DecisionGraph graph(DecisionModel model) {
        return DecisionGraph.builder().model(model).logValidationReport(false).build();
    }

    @Test
    void a_decision_invokes_a_service_with_its_input_data_then_its_input_decisions_positionally_or_by_name() {
        var graph = graph(model("services.dmn"));

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.decisionServices()).containsExactly("Pricing", "Net and Label");
        @SuppressWarnings("unchecked")
        var quote = (Map<String, Object>) graph.evaluate("Quote", Map.of());
        assertThat((BigDecimal) quote.get("positional")).as("Price 10, Quantity 3, Discount 0.5").isEqualByComparingTo("15");
        assertThat((BigDecimal) quote.get("named")).isEqualByComparingTo("9");
        var both = new LinkedHashMap<String, Object>();
        both.put("Net", new BigDecimal("4"));
        both.put("Label", "net 4");
        assertThat(quote).as("a context of its output decisions").containsEntry("both", both);
        assertThat(graph.requiredInputData("Quote")).as("a service's input data are its arguments").isEmpty();
    }

    @Test
    void a_service_invoked_from_outside_takes_its_input_decisions_values_and_leaves_the_models_alone() {
        var graph = graph(model("services.dmn"));

        var outcome = graph.evaluateService("Pricing", Map.of("Price", 4, "Quantity", 5, "Discount", new BigDecimal("0.25")));

        assertThat((BigDecimal) ((Map<?, ?>) outcome.value()).get("Net")).isEqualByComparingTo("15");
        assertThat(outcome.errors()).isEmpty();
        assertThat(graph.evaluate("Net", Map.of("Price", 4, "Quantity", 5))).as("the model's Discount is still 0").isEqualTo(new BigDecimal("20"));
    }

    @Test
    void an_argument_that_does_not_conform_makes_the_service_null_with_an_error_and_a_list_of_one_is_its_element() {
        var graph = graph(model("services.dmn"));

        var wrong = graph.evaluateService("Pricing", Map.of("Price", "four", "Quantity", 5, "Discount", 0));
        assertThat(((Map<?, ?>) wrong.value()).get("Net")).isNull();
        assertThat(wrong.errors().get("Pricing")).anyMatch(error -> error.contains("is not a number"));

        var listOfOne = graph.evaluateService("Pricing", Map.of("Price", List.of(4), "Quantity", 5, "Discount", 0));
        assertThat((BigDecimal) ((Map<?, ?>) listOfOne.value()).get("Net")).isEqualByComparingTo("20");
    }

    @Test
    void a_model_with_decision_services_written_as_dmn_reads_back_and_evaluates_as_the_original() {
        var original = model("services.dmn");
        var written = DmnWriter.write(original);
        var copy = DmnReader.readModel(new ByteArrayInputStream(written.getBytes(StandardCharsets.UTF_8)));

        assertThat(copy.decisionServices()).isEqualTo(original.decisionServices());
        assertThat(graph(copy).evaluate("Quote", Map.of())).isEqualTo(graph(original).evaluate("Quote", Map.of()));
    }

    @Test
    void a_service_types_as_a_function_of_its_parameters_giving_its_output() {
        var graph = graph(model("services.dmn"));

        assertThat(graph.model().decisionService("Pricing").orElseThrow().parameters()).containsExactly("Price", "Quantity", "Discount");
        assertThat(graph.type("Quote").component("positional")).isEqualTo(NUMBER);
    }

    @Test
    void a_service_that_evaluates_a_decision_reading_input_data_it_does_not_take_is_reported_with_what_invokes_it() {
        var service = new DecisionModel.DecisionService("Partial", List.of("Gross"), List.of(), List.of(), List.of("Price"), FeelType.ANY);
        var inputs = List.of(new DecisionModel.InputData("Price", NUMBER), new DecisionModel.InputData("Quantity", NUMBER));
        var gross = new DecisionModel.Decision("Gross", List.of(), List.of("Price", "Quantity"),
                new DecisionLogic.LiteralExpression("Price * Quantity"));
        var uses = new DecisionModel.Decision("Uses", List.of(), List.of(), List.of("Partial"), new DecisionLogic.LiteralExpression("Partial(2)"));
        var model = new DecisionModel("M", inputs, List.of(gross, uses), List.of(), List.of(service), Map.of());

        var graph = graph(model);

        assertThat(graph.validationReport().issues()).singleElement().satisfies(issue -> {
            assertThat(issue.kind()).isEqualTo(Kind.MISSING_REQUIREMENT);
            assertThat(issue.detail()).contains("decision service 'Partial' evaluates decision 'Gross', which requires input data 'Quantity'");
        });
        assertThat(graph.canEvaluate("Uses")).isFalse();
        assertThat(graph.canEvaluate("Gross")).isTrue();
        assertThatThrownBy(() -> graph.evaluateService("Partial", Map.of())).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("Decision service 'Partial' cannot be evaluated");
    }

    @Test
    void a_service_of_one_output_invoked_from_outside_gives_it_by_name_and_a_parameter_not_given_is_null() {
        var price = new DecisionModel.InputData("Price", NUMBER);
        var twice = new DecisionModel.Decision("Twice", List.of(), List.of("Price"), new DecisionLogic.LiteralExpression("Price * 2"));
        var given = new DecisionModel.Decision("Given", List.of(), List.of("Price"), new DecisionLogic.LiteralExpression("Price != null"));
        var doubling = new DecisionModel.DecisionService("Doubling", List.of("Twice"), List.of(), List.of(), List.of("Price"), FeelType.ANY);
        var whether = new DecisionModel.DecisionService("Whether", List.of("Given"), List.of(), List.of(), List.of("Price"), FeelType.ANY);
        var graph = graph(new DecisionModel("M", List.of(price), List.of(twice, given), List.of(), List.of(doubling, whether), Map.of()));

        var outcome = graph.evaluateService("Doubling", Map.of("Price", 4, "Quantity", 5));

        assertThat(outcome.value()).as("the one output, by its name; an argument that is no parameter is ignored")
                .isEqualTo(Map.of("Twice", new BigDecimal("8")));
        assertThat(outcome.errors()).isEmpty();
        assertThat(graph.evaluateService("Whether", Map.of("Price", 4)).value()).isEqualTo(Map.of("Given", true));
        assertThat(graph.evaluateService("Whether", Map.of()).value()).isEqualTo(Map.of("Given", false));
        assertThatThrownBy(() -> graph.evaluateService("Halving", Map.of())).isInstanceOf(java.util.NoSuchElementException.class)
                .hasMessage("Decision model 'M' has no decision service named 'Halving'; it has [Doubling, Whether]");
        assertThatThrownBy(() -> graph.evaluateService(null, Map.of())).isInstanceOf(NullPointerException.class).hasMessage("service");
    }

    @Test
    void a_service_that_evaluates_a_decision_that_cannot_be_evaluated_cannot_be_either_nor_can_what_requires_it() {
        // Evaluation has no logic, and is no input decision of the service, which so evaluates it
        var evaluation = new DecisionModel.Decision("Evaluation", List.of(), List.of(), new DecisionLogic.NoLogic(FeelType.of(ColumnType.STRING)));
        var result = new DecisionModel.Decision("Result", List.of("Evaluation"), List.of(),
                new DecisionLogic.LiteralExpression("\"evaluated: \" + Evaluation"));
        var grade = new DecisionModel.DecisionService("Grade", List.of("Result"), List.of(), List.of(), List.of(), FeelType.ANY);
        var constant = new DecisionModel.Decision("Constant", List.of(), List.of(), new DecisionLogic.LiteralExpression("1"));
        var sound = new DecisionModel.DecisionService("Sound", List.of("Constant"), List.of(), List.of(), List.of(), FeelType.ANY);
        var uses = new DecisionModel.Decision("Uses", List.of(), List.of(), List.of("Grade"), new DecisionLogic.LiteralExpression("Grade()"));
        var after = new DecisionModel.Decision("After", List.of("Uses"), List.of(), new DecisionLogic.LiteralExpression("Uses"));
        var usesSound = new DecisionModel.Decision("Uses Sound", List.of(), List.of(), List.of("Sound"),
                new DecisionLogic.LiteralExpression("Sound()"));
        var viaService = new DecisionModel.BusinessKnowledgeModel("viaService", List.of("Grade"), new DecisionLogic.FunctionDefinition(
                List.of(), new DecisionLogic.LiteralExpression("Grade()"), FeelType.ANY));
        var graph = graph(new DecisionModel("M", List.of(), List.of(evaluation, result, constant, uses, after, usesSound), List.of(viaService),
                List.of(grade, sound), Map.of()));

        assertThatThrownBy(() -> graph.evaluateService("Grade", Map.of())).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Decision service 'Grade' cannot be evaluated: it evaluates decision 'Evaluation', which cannot be evaluated: "
                        + "it has no decision logic; its value is given only to a decision service that takes it as an input decision");
        assertThatThrownBy(() -> graph.evaluate("Uses", Map.of())).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Decision 'Uses' cannot be evaluated: it requires decision service 'Grade', which cannot be evaluated");
        assertThatThrownBy(() -> graph.evaluate("After", Map.of())).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Decision 'After' cannot be evaluated: it requires decision 'Uses', which cannot be evaluated: "
                        + "it requires decision service 'Grade', which cannot be evaluated");
        assertThatThrownBy(() -> graph.invokeKnowledgeModel("viaService", Map.of())).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Business knowledge model 'viaService' cannot be evaluated: it requires decision service 'Grade', "
                        + "which cannot be evaluated");
        assertThat(graph.evaluate("Uses Sound", Map.of())).as("a service that can be evaluated, and what requires it").isEqualTo(new BigDecimal("1"));
        assertThat(graph.evaluateService("Sound", Map.of()).value()).isEqualTo(Map.of("Constant", new BigDecimal("1")));
    }

    @Test
    void a_service_takes_the_value_of_an_input_decision_without_logic_which_the_graph_cannot_evaluate() {
        // the DMN TCK's 0088-no-decision-logic: a person's evaluation, given to the service
        var evaluation = new DecisionModel.Decision("Evaluation", List.of(), List.of(), new DecisionLogic.NoLogic(FeelType.of(ColumnType.STRING)));
        var result = new DecisionModel.Decision("Result", List.of("Evaluation"), List.of(),
                new DecisionLogic.LiteralExpression("\"evaluated: \" + Evaluation"));
        var service = new DecisionModel.DecisionService("Grade", List.of("Result"), List.of(), List.of("Evaluation"), List.of(), FeelType.ANY);
        var graph = graph(new DecisionModel("M", List.of(), List.of(evaluation, result), List.of(), List.of(service), Map.of()));

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.canEvaluate("Result")).isFalse();
        assertThat(graph.evaluateService("Grade", Map.of("Evaluation", "good")).value()).isEqualTo(Map.of("Result", "evaluated: good"));
    }

    @Test
    void a_service_of_several_outputs_invoked_from_outside_gives_each_by_name() {
        var price = new DecisionModel.InputData("Price", NUMBER);
        var twice = new DecisionModel.Decision("Twice", List.of(), List.of("Price"), new DecisionLogic.LiteralExpression("Price * 2"));
        var given = new DecisionModel.Decision("Given", List.of(), List.of("Price"), new DecisionLogic.LiteralExpression("Price != null"));
        var both = new DecisionModel.DecisionService("Both", List.of("Twice", "Given"), List.of(), List.of(), List.of("Price"), FeelType.ANY);
        var graph = graph(new DecisionModel("M", List.of(price), List.of(twice, given), List.of(), List.of(both), Map.of()));

        var outcome = graph.evaluateService("Both", Map.of("Price", 4));

        assertThat(outcome.value()).isEqualTo(Map.of("Twice", new BigDecimal("8"), "Given", true));
        assertThat(outcome.errors()).isEmpty();
    }
}
