/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;

/**
 * A decision whose logic declares a {@code typeRef} of another type than the decision's variable is reported (#213): DMN
 * 1.5, 7.3.1, "If an instance of Expression that defines the output of a Decision element includes a typeRef, the
 * referenced type SHALL be the same as the type of the containing Decision element".
 */
class TypeRefConflictsTest {

    private static final String MODEL = """
            <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="https://example.com/m">
              <itemDefinition name="tNumber"><typeRef>number</typeRef></itemDefinition>
              <itemDefinition name="tPositive"><typeRef>number</typeRef><allowedValues><text>&gt; 0</text></allowedValues></itemDefinition>
              <itemDefinition name="tName"><typeRef>string</typeRef></itemDefinition>
              %s
            </definitions>""";

    private static DecisionModel model(String elements) {
        return DmnReader.readModel(stream(MODEL.formatted(elements)));
    }

    private static InputStream stream(String xml) {
        return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
    }

    private static DecisionGraph graph(String elements) {
        return DecisionGraph.builder().model(model(elements)).logValidationReport(false).build();
    }

    /** The conflicts the graph reports: its own, then those of its decisions' tables, which a table's report has. */
    private static List<String> conflicts(DecisionGraph graph) {
        var reports = Stream.concat(Stream.of(graph.validationReport()), graph.decisions().stream().map(graph::validationReport));
        return reports.flatMap(report -> report.issues(Kind.CONFLICTING_TYPE_REF).stream()).map(Issue::detail).toList();
    }

    /** A literal expression of type number under a variable of type string: reported, an ERROR, and evaluated as a string. */
    @Test
    void a_literal_expression_of_another_type_than_its_decisions_is_reported() {
        var graph = graph("""
                <decision id="d" name="Greeting"><variable name="Greeting" typeRef="string"/>
                  <literalExpression typeRef="number"><text>"hello"</text></literalExpression></decision>""");

        assertThat(conflicts(graph)).containsExactly("decision 'Greeting' declares the type 'string', but its literal expression "
                + "declares 'number'; the type of the expression that defines a decision's output SHALL be the same as the "
                + "decision's (DMN 1.5, 7.3.1), so its value is bound to 'string' (10.3.2.9.4)");
        var issue = graph.validationReport().issues(Kind.CONFLICTING_TYPE_REF).getFirst();
        assertThat(issue.severity()).isEqualTo(Severity.ERROR);
        assertThat(issue).hasToString("ERROR " + issue.detail());
        // the model is not valid, but the decision is evaluated, of its variable's type
        assertThat(graph.canEvaluate("Greeting")).isTrue();
        assertThat(graph.evaluate("Greeting", Map.of())).isEqualTo("hello");
        assertThat(graph.model().decision("Greeting").orElseThrow().typeRefConflict())
                .isEqualTo(new DecisionModel.TypeRefConflict("literalExpression", "string", "number"));
    }

    /** At {@code failOn = ERROR}, such a model is not built. */
    @Test
    void a_conflicting_type_ref_fails_a_graph_built_to_fail_on_errors() {
        var model = model("""
                <decision id="d" name="D"><variable name="D" typeRef="string"/>
                  <literalExpression typeRef="number"><text>"x"</text></literalExpression></decision>""");
        var builder = DecisionGraph.builder().model(model).failOn(Severity.ERROR).logValidationReport(false);

        assertThatThrownBy(builder::build).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("decision 'D' declares the type 'string', but its literal expression declares 'number'");
    }

    /** A literal expression that declares its decision's type, or none, or a decision that declares none: not reported. */
    @Test
    void a_literal_expression_of_its_decisions_type_is_not_reported() {
        var graph = graph("""
                <decision id="a" name="A"><variable name="A" typeRef="number"/>
                  <literalExpression typeRef="number"><text>1</text></literalExpression></decision>
                <decision id="b" name="B"><variable name="B" typeRef="number"/>
                  <literalExpression><text>2</text></literalExpression></decision>
                <decision id="c" name="C"><variable name="C"/>
                  <literalExpression typeRef="number"><text>3</text></literalExpression></decision>""");

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.model().decisions()).allMatch(decision -> decision.typeRefConflict() == null);
        assertThat(graph.evaluate("C", Map.of())).isEqualTo(new BigDecimal(3));
    }

    /**
     * Types are compared as the reader resolves them, through the item definitions: an item definition of base type number
     * is a number, its allowed values aside; one of base type string is not.
     */
    @Test
    void types_are_compared_through_the_item_definitions() {
        var graph = graph("""
                <decision id="a" name="A"><variable name="A" typeRef="tNumber"/>
                  <literalExpression typeRef="number"><text>1</text></literalExpression></decision>
                <decision id="b" name="B"><variable name="B" typeRef="number"/>
                  <literalExpression typeRef="tPositive"><text>2</text></literalExpression></decision>
                <decision id="c" name="C"><variable name="C" typeRef="tName"/>
                  <literalExpression typeRef="tNumber"><text>"x"</text></literalExpression></decision>""");

        assertThat(conflicts(graph)).singleElement().asString()
                .startsWith("decision 'C' declares the type 'tName', but its literal expression declares 'tNumber';");
    }

    /**
     * One type spelt with and without a namespace prefix ({@code tFn}, {@code dmn:tFn}) is one type, even one Praecepta
     * cannot read, as a function item that takes a function of its own type: the local names are compared before the types
     * are resolved.
     */
    @Test
    void one_type_with_and_without_a_namespace_prefix_is_not_reported() {
        var dmn = MODEL.formatted("""
                <itemDefinition name="tFn"><functionItem outputTypeRef="number"><parameters name="f" typeRef="tFn"/></functionItem>
                </itemDefinition>
                <decision id="d" name="D" xmlns:dmn="https://example.com/m"><variable name="D" typeRef="tFn"/>%s</decision>"""
                .formatted(TABLE.formatted("dmn:tFn")));

        assertThat(DmnReader.read(stream(dmn), "D").typeRefConflict()).isNull();
    }

    /** A {@code typeRef} that names no type of the model is not the type of the decision: reported, not rejected. */
    @Test
    void a_type_ref_the_model_does_not_define_is_reported() {
        var graph = graph("""
                <decision id="d" name="D"><variable name="D" typeRef="number"/>
                  <literalExpression typeRef="tUnknown"><text>1</text></literalExpression></decision>""");

        assertThat(conflicts(graph)).singleElement().asString()
                .startsWith("decision 'D' declares the type 'number', but its literal expression declares 'tUnknown';");
        assertThat(graph.evaluate("D", Map.of())).isEqualTo(BigDecimal.ONE);
    }

    private static final String TABLE = "<decisionTable typeRef=\"%s\"><input><inputExpression typeRef=\"number\"><text>1</text>"
            + "</inputExpression></input><output/><rule><inputEntry><text>-</text></inputEntry><outputEntry><text>1</text>"
            + "</outputEntry></rule></decisionTable>";

    /** Each kind of expression that may be a decision's logic beside a literal expression, its typeRef left as {@code %s}. */
    static Stream<Arguments> boxedExpressions() {
        return Stream.of(
                Arguments.of("decision table", TABLE),
                Arguments.of("context", "<context typeRef=\"%s\"><contextEntry>" + literal("1") + "</contextEntry></context>"),
                Arguments.of("invocation", "<invocation typeRef=\"%s\">" + literal("abs") + "<binding><parameter name=\"n\"/>"
                        + literal("-1") + "</binding></invocation>"),
                Arguments.of("function definition", "<functionDefinition typeRef=\"%s\">" + literal("1") + "</functionDefinition>"),
                Arguments.of("relation", "<relation typeRef=\"%s\"><column name=\"a\"/><row>" + literal("1") + "</row></relation>"),
                Arguments.of("list", "<list typeRef=\"%s\">" + literal("1") + "</list>"),
                Arguments.of("conditional", "<conditional typeRef=\"%s\"><if>" + literal("true") + "</if><then>" + literal("1")
                        + "</then><else>" + literal("2") + "</else></conditional>"),
                Arguments.of("for", "<for typeRef=\"%s\" iteratorVariable=\"x\"><in>" + literal("[1]") + "</in><return>" + literal("x")
                        + "</return></for>"),
                Arguments.of("some", "<some typeRef=\"%s\" iteratorVariable=\"x\"><in>" + literal("[1]") + "</in><satisfies>"
                        + literal("x = 1") + "</satisfies></some>"),
                Arguments.of("every", "<every typeRef=\"%s\" iteratorVariable=\"x\"><in>" + literal("[1]") + "</in><satisfies>"
                        + literal("x = 1") + "</satisfies></every>"),
                Arguments.of("filter", "<filter typeRef=\"%s\"><in>" + literal("[1, 2]") + "</in><match>" + literal("item &gt; 1")
                        + "</match></filter>"));
    }

    private static String literal(String text) {
        return "<literalExpression><text>" + text + "</text></literalExpression>";
    }

    /**
     * 7.3.1 holds for any expression that defines a decision's output: a decision table and an invocation are concrete
     * kinds of Expression (7.3), and the other boxed expressions each "inherits all the attributes and model associations
     * from Expression" (10.5). Each is reported where its typeRef is not the decision's type, and not where it is.
     */
    @ParameterizedTest
    @MethodSource("boxedExpressions")
    void a_boxed_expression_of_another_type_than_its_decisions_is_reported(String expression, String logic) {
        var conflicting = graph("""
                <decision id="d" name="D"><variable name="D" typeRef="tName"/>%s</decision>""".formatted(logic.formatted("number")));
        var agreeing = graph("""
                <decision id="d" name="D"><variable name="D" typeRef="tName"/>%s</decision>""".formatted(logic.formatted("string")));

        assertThat(conflicts(conflicting)).containsExactly(("decision 'D' declares the type 'tName', but its %s declares 'number'; "
                + "the type of the expression that defines a decision's output SHALL be the same as the decision's (DMN 1.5, "
                + "7.3.1), so its value is bound to 'tName' (10.3.2.9.4)").formatted(expression));
        assertThat(conflicts(agreeing)).isEmpty();
    }

    /**
     * A decision table's conflict is in the table's own report, the graph's {@code validationReport(decision)}, as a
     * table read alone has it in its engine's: once, not in the graph's report too.
     */
    @Test
    void a_decision_tables_conflict_is_in_the_tables_report() {
        var graph = graph("""
                <decision id="d" name="D"><variable name="D" typeRef="string"/>%s</decision>""".formatted(TABLE.formatted("number")));

        assertThat(graph.validationReport().issues(Kind.CONFLICTING_TYPE_REF)).isEmpty();
        assertThat(graph.validationReport("D").issues(Kind.CONFLICTING_TYPE_REF)).singleElement()
                .hasToString("ERROR decision 'D' declares the type 'string', but its decision table declares 'number'; the type of the "
                        + "expression that defines a decision's output SHALL be the same as the decision's (DMN 1.5, 7.3.1), so its "
                        + "value is bound to 'string' (10.3.2.9.4)");
        var builder = DecisionGraph.builder().model(graph.model()).failOn(Severity.ERROR).logValidationReport(false);
        assertThatThrownBy(builder::build).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("its decision table declares 'number'");
    }

    /** A table read alone, as {@code DmnReader.read} and {@code readAll} read it, carries the conflict to its engine's report. */
    @Test
    void a_table_read_alone_reports_its_conflict_in_its_engines_report() {
        var dmn = MODEL.formatted("""
                <decision id="d" name="D"><variable name="D" typeRef="string"/>%s</decision>
                <decision id="e" name="E"><variable name="E" typeRef="tNumber"/>%s</decision>""".formatted(TABLE.formatted("number"),
                TABLE.formatted("number")));
        var table = DmnReader.read(stream(dmn), "D");

        assertThat(table.typeRefConflict()).isEqualTo(new DecisionModel.TypeRefConflict("decisionTable", "string", "number"));
        assertThat(DmnReader.readAll(stream(dmn))).extracting(DecisionTable::typeRefConflict)
                .containsExactly(table.typeRefConflict(), null);
        var engine = PraeceptaEngine.<Map<String, String>, Map<String, String>>builder().table(table)
                .inputs(PraeceptaInput::new).output(PraeceptaOutput::values).logValidationReport(false).build();
        assertThat(engine.validationReport().issues(Kind.CONFLICTING_TYPE_REF)).singleElement().asString()
                .startsWith("ERROR decision 'D' declares the type 'string', but its decision table declares 'number';");
        var failing = PraeceptaEngine.<Map<String, String>, Map<String, String>>builder().table(table)
                .inputs(PraeceptaInput::new).output(PraeceptaOutput::values).failOn(Severity.ERROR).logValidationReport(false);
        assertThatThrownBy(failing::build).isInstanceOf(InvalidDecisionTableException.class);
    }

    /**
     * The value of a decision table is bound to its decision's type (10.3.2.9.4), as a literal expression's is: where the
     * table declares another, its single output is typed by the decision's variable, not by the table's typeRef.
     */
    @Test
    void a_decision_tables_value_is_of_its_decisions_type_not_of_the_tables_type_ref() {
        var graph = graph("""
                <decision id="d" name="D"><variable name="D" typeRef="string"/>
                  <decisionTable typeRef="number"><input><inputExpression typeRef="number"><text>1</text></inputExpression></input>
                    <output/><rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"ten"</text></outputEntry></rule>
                  </decisionTable></decision>""");

        assertThat(graph.evaluate("D", Map.of())).isEqualTo("ten");
        var table = ((DecisionLogic.Table) graph.model().decision("D").orElseThrow().logic()).table();
        assertThat(table.outputs().getFirst().type()).isEqualTo(ColumnType.STRING);
    }

    /** Only a decision's logic: the parts of a boxed expression and a business knowledge model's logic are not compared. */
    @Test
    void the_parts_of_a_boxed_expression_and_a_business_knowledge_models_logic_are_not_compared() {
        var graph = graph("""
                <businessKnowledgeModel id="k" name="K"><variable name="K"/>
                  <encapsulatedLogic typeRef="number"><literalExpression typeRef="string"><text>"x"</text></literalExpression>
                  </encapsulatedLogic></businessKnowledgeModel>
                <decision id="d" name="D"><variable name="D" typeRef="number"/>
                  <context typeRef="number">
                    <contextEntry><variable name="a" typeRef="number"/>
                      <literalExpression typeRef="string"><text>1</text></literalExpression></contextEntry>
                    <contextEntry><literalExpression typeRef="string"><text>a</text></literalExpression></contextEntry>
                  </context></decision>""");

        assertThat(conflicts(graph)).isEmpty();
    }

    /** A decision of an imported model is reported under the name the graph gives it. */
    @Test
    void a_decision_of_an_imported_model_is_reported_by_its_name_in_the_graph() {
        var imported = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="i" name="I" namespace="https://example.com/i">
                  <decision id="x" name="X"><variable name="X" typeRef="string"/>
                    <literalExpression typeRef="boolean"><text>"x"</text></literalExpression></decision>
                </definitions>""";
        var importing = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="https://example.com/m">
                  <import name="lib" namespace="https://example.com/i" importType="https://www.omg.org/spec/DMN/20230324/MODEL/"/>
                  <decision id="y" name="Y"><variable name="Y" typeRef="string"/>
                    <informationRequirement><requiredDecision href="https://example.com/i#x"/></informationRequirement>
                    <literalExpression><text>lib.X</text></literalExpression></decision>
                </definitions>""";
        var model = DmnReader.readModel(stream(importing), (namespace, location) -> stream(imported));
        var graph = DecisionGraph.builder().model(model).logValidationReport(false).build();

        assertThat(conflicts(graph)).singleElement().asString()
                .startsWith("decision 'lib.X' declares the type 'string', but its literal expression declares 'boolean';");
    }
}
