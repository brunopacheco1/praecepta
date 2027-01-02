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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnWriter;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidInputException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/**
 * FEEL's type names without their parameters, as a {@code typeRef} writes them: {@code context}, {@code list} and
 * {@code function} (docs/DMN-CONFORMANCE.md, case 44). They check that a value is one, and keep all of it.
 */
class OpenTypesTest {

    private static final BigDecimal ONE = BigDecimal.ONE;

    private static DecisionModel model(String elements) {
        return DmnReader.readModel(new ByteArrayInputStream("""
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="https://example.com/m">
                %s
                </definitions>""".formatted(elements).getBytes(StandardCharsets.UTF_8)));
    }

    private static DecisionGraph graph(String elements) {
        return DecisionGraph.builder().model(model(elements)).logValidationReport(false).build();
    }

    private static String input(String name, String type) {
        return "<inputData id=\"%1$s\" name=\"%1$s\"><variable name=\"%1$s\"%2$s/></inputData>".formatted(name,
                type.isEmpty() ? "" : " typeRef=\"" + type + "\"");
    }

    /** A literal decision of a type, which requires these input data and decisions. */
    private static String decision(String name, String type, String text, String... inputs) {
        var requirements = new StringBuilder();
        for (var input : inputs) {
            requirements.append("<informationRequirement><required").append(input.equals("D") ? "Decision" : "Input").append(" href=\"#")
                    .append(input).append("\"/></informationRequirement>");
        }
        return """
                <decision id="%1$s" name="%1$s"><variable name="%1$s"%2$s/>%3$s
                  <literalExpression><text>%4$s</text></literalExpression></decision>"""
                .formatted(name, type.isEmpty() ? "" : " typeRef=\"" + type + "\"", requirements, text);
    }

    // ---- the names ---------------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({"context, context", "feel:context, context", "list, list<Any>", "feel:list, list<Any>", "function, function",
        "feel:function, function", "Any, Any", "feel:Any, Any"})
    void each_name_types_a_variable_a_parameter_a_component_and_a_context_entry(String name, String type) {
        var model = model("""
                <itemDefinition name="tHolder"><itemComponent name="held"><typeRef>%1$s</typeRef></itemComponent></itemDefinition>
                <itemDefinition name="tAlias"><typeRef>%1$s</typeRef></itemDefinition>
                <itemDefinition name="tAll" isCollection="true"><typeRef>%1$s</typeRef></itemDefinition>
                %2$s %3$s %4$s %5$s
                <decision id="d" name="D"><context><contextEntry><variable name="entry" typeRef="%1$s"/>
                  <functionDefinition><formalParameter name="p" typeRef="%1$s"/><literalExpression><text>p</text></literalExpression>
                  </functionDefinition></contextEntry></context></decision>""".formatted(name, input("whole", name), input("component", "tHolder"),
                input("alias", "tAlias"), input("all", "tAll")));

        assertThat(model.inputData()).extracting(input -> input.type().feelName())
                .containsExactly(type, "context<held: " + type + ">", type, "list<" + type + ">");
        var entry = ((DecisionLogic.Context) model.decisions().getFirst().logic()).entries().getFirst().value();
        assertThat(entry.type().feelName()).isEqualTo(type);
        assertThat(((DecisionLogic.FunctionDefinition) entry).parameters().getFirst().type().feelName()).isEqualTo(type);
    }

    /** FEEL writes them in lower case, and {@code Any} with a capital: another spelling names no type, as a slip may. */
    @ParameterizedTest
    @ValueSource(strings = {"CONTEXT", "Context", "List", "Function", "any", "tns:tContext", "range"})
    void another_spelling_is_no_type(String name) {
        var elements = input("x", name);
        assertThatThrownBy(() -> model(elements)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Input data 'x': type '%s' is not a built-in type or an item definition of the model", name);
    }

    @Test
    void an_item_definition_of_the_same_name_wins() {
        var model = model("""
                <itemDefinition name="context"><typeRef>number</typeRef></itemDefinition>
                <itemDefinition name="list" isCollection="true"><typeRef>string</typeRef></itemDefinition>""" + input("x", "context")
                + input("y", "list"));

        assertThat(model.inputData()).extracting(DecisionModel.InputData::type)
                .containsExactly(FeelType.of(ColumnType.NUMBER), FeelType.listOf(ColumnType.STRING));
    }

    // ---- context -----------------------------------------------------------------------------------

    @Test
    void a_decision_of_a_context_keeps_every_entry() {
        var graph = graph(decision("D", "context", "{a: 1, b: {c: \"x\"}}") + decision("E", "", "D.b.c", "D"));

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.evaluate("D", Map.of())).isEqualTo(Map.of("a", ONE, "b", Map.of("c", "x")));
        assertThat(graph.evaluate("E", Map.of())).isEqualTo("x");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"context | 5 | number", "context | [5] | list<number>", "function | {a: 1} | context<a: number>"})
    void a_decision_whose_value_is_not_of_its_type_is_null_and_reported(String type, String text, String given) {
        var graph = graph(decision("D", type, text));

        assertThat(graph.validationReport().issues()).extracting(Issue::kind).containsExactly(Kind.ALWAYS_NULL);
        assertThat(graph.validationReport().issues().getFirst().detail()).contains("declares a " + type + ", but its").contains("gives a " + given);
        var outcome = graph.evaluateWithErrors("D", Map.of());
        assertThat(outcome.value()).isNull();
        assertThat(outcome.errors()).containsEntry("D", List.of("its value is not a %s, the type its decision declares (DMN 1.5, 10.3.2.9.4)"
                .formatted(type)));
    }

    /** A value whose type only the evaluation tells is checked there. */
    @Test
    void a_decision_of_a_context_given_what_only_its_value_tells_is_checked_when_evaluated() {
        var graph = graph(input("x", "") + decision("D", "context", "x", "x"));

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.evaluate("D", Map.of("x", Map.of("a", 1)))).isEqualTo(Map.of("a", ONE));
        assertThat(graph.evaluate("D", Map.of("x", List.of(Map.of("a", 1))))).as("a list of one context (10.3.2.9.4)").isEqualTo(Map.of("a", ONE));
        var outcome = graph.evaluateWithErrors("D", Map.of("x", 5));
        assertThat(outcome.value()).isNull();
        assertThat(outcome.errors()).containsOnlyKeys("D");
    }

    @Test
    void an_input_of_a_context_keeps_every_entry_and_rejects_what_is_none() {
        var graph = graph(input("x", "context") + decision("D", "", "x", "x") + decision("E", "number", "x.a + 1", "x"));

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.evaluate("D", Map.of("x", Map.of("a", 1, "b", List.of(2L))))).isEqualTo(Map.of("a", ONE, "b", List.of(new BigDecimal(2))));
        assertThat(graph.evaluate("E", Map.of("x", Map.of("a", 1)))).isEqualTo(new BigDecimal(2));
        for (var wrong : List.<Object>of(5, "text", List.of(Map.of("a", 1)))) {
            var values = Map.of("x", wrong);
            assertThatThrownBy(() -> graph.evaluate("D", values)).isInstanceOf(InvalidInputException.class)
                    .hasMessageContaining("is not a context (a map of its entries)");
        }
    }

    /** A table reads the entries of a context by their paths, each checked against its column. */
    @Test
    void a_table_reads_an_entry_of_a_context() {
        var graph = graph(input("x", "context") + """
                <decision id="d" name="D"><informationRequirement><requiredInput href="#x"/></informationRequirement><decisionTable>
                  <input><inputExpression typeRef="number"><text>x.age</text></inputExpression></input><output name="o" typeRef="string"/>
                  <rule><inputEntry><text>&gt;= 18</text></inputEntry><outputEntry><text>"adult"</text></outputEntry></rule>
                </decisionTable></decision>""");

        assertThat(graph.evaluate("D", Map.of("x", Map.of("age", 20, "name", "Ada")))).isEqualTo("adult");
        assertThat(graph.evaluate("D", Map.of("x", Map.of("age", 10)))).isNull();
    }

    /** A table's own value is bound to its decision's type too; before, a table's decision dropped the type it did not know. */
    @Test
    void a_table_of_a_decision_of_a_context_gives_a_context_or_null() {
        var table = input("x", "number") + """
                <decision id="d" name="D"><variable name="D" typeRef="context"/>
                  <informationRequirement><requiredInput href="#x"/></informationRequirement><decisionTable>
                  <input><inputExpression typeRef="number"><text>x</text></inputExpression></input>%s
                  <rule><inputEntry><text>-</text></inputEntry>%s</rule>
                </decisionTable></decision>""";
        var several = graph(table.formatted("<output name=\"a\"/><output name=\"b\"/>",
                "<outputEntry><text>1</text></outputEntry><outputEntry><text>\"y\"</text></outputEntry>"));
        var single = graph(table.formatted("<output name=\"a\"/>", "<outputEntry><text>1</text></outputEntry>"));

        assertThat(several.validationReport().issues()).isEmpty();
        assertThat(several.evaluate("D", Map.of("x", 1))).isEqualTo(Map.of("a", ONE, "b", "y"));
        assertThat(single.validationReport().issues()).extracting(Issue::kind).containsExactly(Kind.ALWAYS_NULL);
        assertThat(single.evaluate("D", Map.of("x", 1))).isNull();
    }

    // ---- list and function -------------------------------------------------------------------------

    @Test
    void a_decision_of_a_list_keeps_its_elements_and_takes_a_single_value_as_a_list_of_one() {
        var graph = graph(input("x", "list") + decision("D", "list", "[1, \"a\", {b: 1}]") + decision("E", "list", "1")
                + decision("F", "", "x[2]", "x"));

        assertThat(graph.evaluate("D", Map.of())).isEqualTo(List.of(ONE, "a", Map.of("b", ONE)));
        assertThat(graph.evaluate("E", Map.of())).isEqualTo(List.of(ONE));
        assertThat(graph.evaluate("F", Map.of("x", List.of("a", "b")))).isEqualTo("b");
        var number = Map.<String, Object>of("x", 5);
        assertThatThrownBy(() -> graph.evaluate("F", number)).isInstanceOf(InvalidInputException.class);
    }

    @Test
    void a_decision_and_a_knowledge_model_of_a_function_are_invoked_and_keep_the_type_of_what_they_give() {
        var graph = graph("""
                <businessKnowledgeModel id="k" name="K"><variable name="K" typeRef="function"/>
                  <encapsulatedLogic><formalParameter name="p" typeRef="context"/><literalExpression><text>p.a</text></literalExpression>
                  </encapsulatedLogic></businessKnowledgeModel>
                <decision id="C" name="C"><knowledgeRequirement><requiredKnowledge href="#k"/></knowledgeRequirement>
                  <literalExpression><text>[K({a: 1}), K(5)]</text></literalExpression></decision>"""
                + decision("D", "function", "function(a) a + 1") + decision("E", "number", "D(1)", "D"));

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.evaluate("E", Map.of())).isEqualTo(new BigDecimal(2));
        var outcome = graph.evaluateWithErrors("C", Map.of());
        assertThat(outcome.value()).as("a parameter of a context takes no number").isEqualTo(Arrays.asList(ONE, null));
        assertThat(outcome.errors().get("C")).contains("argument 5 is not a context");
    }

    /** A part of a boxed expression is bound to its type as a decision is, a function's too. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"function | 5", "function | \"q\"", "function | {a: 1}", "function | [function(a) a, 1]", "context | 5"})
    void a_context_entry_whose_value_is_not_of_its_type_is_null_with_an_error(String type, String text) {
        var graph = graph(decision("D", "", text).replace("<literalExpression>", "<context><contextEntry><variable name=\"e\" typeRef=\"" + type
                + "\"/><literalExpression>").replace("</literalExpression>", "</literalExpression></contextEntry><contextEntry>"
                + "<literalExpression><text>{held: e}</text></literalExpression></contextEntry></context>"));

        var outcome = graph.evaluateWithErrors("D", Map.of());

        assertThat(outcome.value()).isEqualTo(Collections.singletonMap("held", null));
        assertThat(outcome.errors().get("D")).singleElement().asString()
                .endsWith("is not a " + type + ", the type the model declares for it (DMN 1.5, 10.3.2.9.4)");
    }

    /** Binding a function says nothing less of it: what it gives keeps its type, and one that invokes itself still does. */
    @Test
    void a_context_entry_of_a_function_is_invoked_and_keeps_the_type_of_what_it_gives() {
        var entry = "<contextEntry><variable name=\"%s\" typeRef=\"function\"/><literalExpression><text>%s</text></literalExpression></contextEntry>";
        var context = "<context>%s%s%s<contextEntry><literalExpression><text>%s</text></literalExpression></contextEntry></context>"
                .formatted(entry.formatted("f", "function(n: number) if n = 0 then 0 else n + f(n - 1)"), entry.formatted("g", "[function(a) a]"),
                        entry.formatted("h", "sum"), "%s");
        var decision = decision("D", "", "").replace("<literalExpression><text></text></literalExpression>", context);

        assertThat(graph(decision.formatted("[f(3), g(1), h(1, 2)]")).evaluate("D", Map.of())).isEqualTo(
                List.of(new BigDecimal(6), ONE, new BigDecimal(3)));
        var text = decision("D", "", "").replace("<literalExpression><text></text></literalExpression>",
                "<context>" + entry.formatted("f", "function() \"a\"") + "<contextEntry><literalExpression><text>f() + 1</text></literalExpression>"
                        + "</contextEntry></context>");
        assertThat(graph(text).validationReport().issues()).extracting(Issue::kind).containsExactly(Kind.ALWAYS_NULL);
    }

    // ---- FeelType ----------------------------------------------------------------------------------

    @Test
    void every_context_is_a_context_and_every_function_a_function() {
        var person = new FeelType.Context(Map.of("name", FeelType.of(ColumnType.STRING)));
        var function = new FeelType.FunctionOf(List.of(FeelType.ANY), FeelType.ANY);

        assertThat(person.conformsTo(FeelType.ANY_CONTEXT)).isTrue();
        assertThat(FeelType.ANY_CONTEXT.conformsTo(FeelType.ANY_CONTEXT)).isTrue();
        assertThat(FeelType.ANY_CONTEXT.conformsTo(FeelType.ANY)).isTrue();
        assertThat(FeelType.ANY_CONTEXT.conformsTo(person)).as("only the value tells").isFalse();
        assertThat(FeelType.ANY_CONTEXT.conformsTo(new FeelType.Context(Map.of()))).as("context<>, which asks no entry").isTrue();
        assertThat(FeelType.of(ColumnType.STRING).conformsTo(FeelType.ANY_CONTEXT)).isFalse();
        assertThat(function.conformsTo(FeelType.ANY_FUNCTION)).isTrue();
        assertThat(FeelType.ANY_FUNCTION.conformsTo(function)).isFalse();
        assertThat(person.conformsTo(FeelType.ANY_FUNCTION)).isFalse();
        assertThat(FeelType.ANY_CONTEXT.component("name")).isEqualTo(FeelType.ANY);
        assertThat(new FeelType.ListOf(FeelType.ANY_CONTEXT).component("name")).isEqualTo(new FeelType.ListOf(FeelType.ANY));
        assertThat(FeelType.ANY_FUNCTION.component("name")).isNull();
    }

    // ---- writing -----------------------------------------------------------------------------------

    @Test
    void a_model_of_these_types_is_written_and_reads_back_alike() {
        var model = model("""
                <itemDefinition name="tHolder"><itemComponent name="a"><typeRef>context</typeRef></itemComponent>
                  <itemComponent name="b" isCollection="true"><typeRef>context</typeRef></itemComponent>
                  <itemComponent name="c"><typeRef>function</typeRef></itemComponent><itemComponent name="d"><typeRef>list</typeRef></itemComponent>
                  <itemComponent name="e" isCollection="true"><typeRef>list</typeRef></itemComponent></itemDefinition>
                <itemDefinition name="tFn"><functionItem outputTypeRef="context"><parameters name="p" typeRef="list"/></functionItem></itemDefinition>
                <itemDefinition name="tCtx"><typeRef>context</typeRef></itemDefinition>
                """ + input("x", "context") + input("y", "list") + input("z", "tHolder") + decision("D", "function", "function(a: tFn, b: tCtx) 1")
                + """
                <decision id="e" name="E"><variable name="E" typeRef="context"/><context><contextEntry><variable name="f" typeRef="function"/>
                  <functionDefinition><formalParameter name="p" typeRef="context"/><literalExpression><text>p</text></literalExpression>
                  </functionDefinition></contextEntry></context></decision>""");

        var written = DmnWriter.write(model);

        assertThat(DmnReader.readModel(new ByteArrayInputStream(written.getBytes(StandardCharsets.UTF_8)))).as(written).isEqualTo(model);
    }
}
