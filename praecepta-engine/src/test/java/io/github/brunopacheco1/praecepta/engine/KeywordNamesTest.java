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
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;

/**
 * A name of a decision model that starts with a FEEL keyword is reported, an ERROR (DMN 1.5, 10.3.1.4: "A name start
 * (grammar rule 26) SHALL NOT be a literal terminal symbol"), as the other "SHALL"s of a model are: of input data,
 * decisions, business knowledge models, item definition components and context entries. A later word may be a keyword.
 */
class KeywordNamesTest {

    private static final String MODEL = """
            <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="https://example.com/m">
              <itemDefinition name="tStock">
                <itemComponent name="some items"><typeRef>number</typeRef></itemComponent>
                <itemComponent name="date of arrival"><typeRef>date</typeRef></itemComponent>
              </itemDefinition>
              <inputData id="x" name="for x"><variable name="for x" typeRef="number"/></inputData>
              <inputData id="stock" name="stock"><variable name="stock" typeRef="tStock"/></inputData>
              <businessKnowledgeModel id="twice" name="return twice">
                <encapsulatedLogic><formalParameter name="n" typeRef="number"/>
                  <literalExpression><text>n * 2</text></literalExpression></encapsulatedLogic>
              </businessKnowledgeModel>
              <decision id="d" name="in stock">
                <informationRequirement><requiredInput href="#x"/></informationRequirement>
                <knowledgeRequirement><requiredKnowledge href="#twice"/></knowledgeRequirement>
                <context>
                  <contextEntry><variable name="if any"/><literalExpression><text>return twice(for x)</text></literalExpression></contextEntry>
                  <contextEntry><variable name="not counted"/><literalExpression><text>1</text></literalExpression></contextEntry>
                  <contextEntry><literalExpression><text>if any + not counted</text></literalExpression></contextEntry>
                </context>
              </decision>
            </definitions>""";

    @Test
    void names_that_start_with_a_keyword_are_reported_and_the_model_is_still_evaluated() {
        var model = DmnReader.readModel(new ByteArrayInputStream(MODEL.getBytes(StandardCharsets.UTF_8)));
        var graph = DecisionGraph.builder().model(model).logValidationReport(false).build();

        var issues = graph.validationReport().issues(Kind.INVALID_NAME);
        assertThat(issues).extracting(Issue::detail).containsExactly(
                detail("input data 'for x'", "for"),
                detail("decision 'in stock'", "in"),
                detail("context entry 'if any' of decision 'in stock'", "if"),
                detail("business knowledge model 'return twice'", "return"),
                detail("item definition component 'some items'", "some"));
        assertThat(issues).allMatch(issue -> issue.severity() == Severity.ERROR);
        assertThat(issues.getFirst()).hasToString("ERROR " + detail("input data 'for x'", "for"));
        // an expression reads such a name where it is in scope
        assertThat(graph.evaluate("in stock", Map.of("for x", BigDecimal.TEN)))
                .isEqualTo(new BigDecimal(21));
    }

    /** At {@code failOn = ERROR}, such a model is not built. */
    @Test
    void a_keyword_name_fails_a_graph_built_to_fail_on_errors() {
        var model = DmnReader.readModel(new ByteArrayInputStream(MODEL.getBytes(StandardCharsets.UTF_8)));
        var builder = DecisionGraph.builder().model(model).failOn(Severity.ERROR).logValidationReport(false);
        assertThatThrownBy(builder::build).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("input data 'for x' starts with the FEEL keyword 'for'");
    }

    /**
     * The name start is the characters up to the first that no name part has: {@code for-x} starts with {@code for},
     * {@code forecast} and {@code for_x} do not. {@code not}, {@code date}, {@code time} and {@code duration} name built-in
     * functions, and {@code list}, {@code context} and {@code range} are no literal terminal symbols (10.3.1.4).
     */
    @Test
    void the_name_start_is_the_first_token() {
        assertThat(FeelExpression.keywordStart("for-x")).isEqualTo("for");
        assertThat(FeelExpression.keywordStart(" of age")).isEqualTo("of");
        assertThat(FeelExpression.keywordStart("external")).isEqualTo("external");
        assertThat(FeelExpression.keywordStart("instance id")).isEqualTo("instance");
        assertThat(FeelExpression.keywordStart("true value")).isEqualTo("true");
        for (var name : new String[] {"forecast", "for_x", "For x", "date of birth", "not applicable", "date", "time zone",
            "duration", "list price", "context id", "range", "x in y", "?"}) {
            assertThat(FeelExpression.keywordStart(name)).as(name).isNull();
        }
    }

    @Test
    void a_name_may_hold_of_and_external_after_its_start() {
        // 10.3.1.4 forbids a keyword at a name's start only: Date of Birth is a name, as an input, a context key and a path
        Map<String, Object> applicant = Map.of("Date of Birth", new BigDecimal("1990"), "has external rating", new BigDecimal("3"));
        Map<String, Object> scope = Map.of("Date of Birth", BigDecimal.ONE, "Applicant", applicant);
        assertThat(FeelExpression.parse("Date of Birth + 1").evaluate(scope::get)).isEqualTo(new BigDecimal("2"));
        assertThat(FeelExpression.parse("Applicant.Date of Birth").evaluate(scope::get)).isEqualTo(new BigDecimal("1990"));
        assertThat(FeelExpression.parse("Applicant.has external rating").evaluate(scope::get)).isEqualTo(new BigDecimal("3"));
        assertThat(FeelExpression.parse("{date of birth: 1}.date of birth").evaluate(scope::get)).isEqualTo(BigDecimal.ONE);
        assertThat(FeelExpression.keywordStart("Date of Birth")).isNull();
        assertThat(FeelExpression.keywordStart("of Birth")).isEqualTo("of");
        assertThat(FeelExpression.keywordStart("external rating")).isEqualTo("external");
    }

    private static String detail(String element, String keyword) {
        return element + " starts with the FEEL keyword '" + keyword + "'; a name SHALL NOT start with one (DMN 1.5, 10.3.1.4: "
                + "\"A name start (grammar rule 26) SHALL NOT be a literal terminal symbol.\")";
    }
}
