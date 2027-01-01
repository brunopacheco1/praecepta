/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.dmn;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable.InputColumn;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/** Decision models read from DMN by {@link DmnReader#readModel} and written back by {@link DmnWriter#write(DecisionModel)}. */
class DecisionModelDmnTest {

    private static InputStream file(String name) {
        return DecisionModelDmnTest.class.getResourceAsStream("/dmn/graph/" + name);
    }

    private static DecisionModel model(String name) {
        try (var dmn = file(name)) {
            return DmnReader.readModel(dmn);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static DecisionModel read(String xml) {
        return DmnReader.readModel(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    /** A DMN model of the given elements, in the DMN 1.5 namespace. */
    private static String dmn(String elements) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="https://example.com/m">
                %s
                </definitions>
                """.formatted(elements);
    }

    // ---- reading -----------------------------------------------------------------------------------

    @Test
    void a_model_is_read_with_its_input_data_decisions_requirements_and_logic() {
        var model = model("chain.dmn");

        assertThat(model.name()).isEqualTo("Credit");
        assertThat(model.inputData()).containsExactly(new DecisionModel.InputData("Applicant Age", FeelType.of(ColumnType.NUMBER)),
                new DecisionModel.InputData("Income", FeelType.of(ColumnType.NUMBER)));
        var limit = model.decision("Credit Limit").orElseThrow();
        assertThat(limit.requiredDecisions()).containsExactly("Risk Category");
        assertThat(limit.requiredInputs()).containsExactly("Income");
        assertThat(limit.logic()).isInstanceOf(DecisionLogic.Table.class);
        assertThat(model.decision("Monthly Limit").orElseThrow().logic())
                .isEqualTo(new DecisionLogic.LiteralExpression("Credit Limit / 12", FeelType.of(ColumnType.NUMBER)));
    }

    @Test
    void reading_one_table_of_a_model_with_several_decisions_works_as_before() {
        try (var dmn = file("chain.dmn")) {
            var table = DmnReader.read(dmn, "Credit Limit");
            assertThat(table.inputs()).extracting(InputColumn::name).containsExactly("Risk Category", "Income");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        try (var dmn = file("chain.dmn")) {
            assertThat(DmnReader.readAll(dmn)).extracting(DecisionTable::name).containsExactly("Risk Category", "Credit Limit");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void input_data_types_may_be_lists_and_contexts_of_any_depth_up_to_the_limit() {
        var model = read(dmn("""
                <itemDefinition name="tApplicant">
                  <itemComponent name="name"><typeRef>string</typeRef></itemComponent>
                  <itemComponent name="scores" isCollection="true"><typeRef>number</typeRef></itemComponent>
                  <itemComponent name="address">
                    <itemComponent name="city"><typeRef>string</typeRef></itemComponent>
                  </itemComponent>
                  <itemComponent name="extra"><typeRef>Any</typeRef></itemComponent>
                </itemDefinition>
                <itemDefinition name="tApplicants" isCollection="true"><typeRef>tApplicant</typeRef></itemDefinition>
                <inputData id="a" name="Applicants"><variable name="Applicants" typeRef="tApplicants"/></inputData>
                <inputData id="b" name="Anything"><variable name="Anything"/></inputData>
                """));

        var applicant = new FeelType.Context(Map.of("name", FeelType.of(ColumnType.STRING), "scores", FeelType.listOf(ColumnType.NUMBER),
                "address", new FeelType.Context(Map.of("city", FeelType.of(ColumnType.STRING))), "extra", FeelType.ANY));
        assertThat(model.inputData("Applicants").orElseThrow().type()).isEqualTo(new FeelType.ListOf(applicant));
        assertThat(model.inputData("Applicants").orElseThrow().type().feelName())
                .isEqualTo("list<context<name: string, scores: list<number>, address: context<city: string>, extra: Any>>");
        assertThat(model.inputData("Anything").orElseThrow().type()).isEqualTo(FeelType.ANY);
    }

    @Test
    void a_type_nested_beyond_the_limit_or_defined_in_terms_of_itself_is_rejected() {
        var deep = new StringBuilder("<itemDefinition name=\"t0\"><typeRef>string</typeRef></itemDefinition>\n");
        for (int i = 1; i <= DmnReader.MAX_TYPE_DEPTH + 1; i++) {
            deep.append("<itemDefinition name=\"t%d\"><itemComponent name=\"c\"><typeRef>t%d</typeRef></itemComponent></itemDefinition>"
                    .formatted(i, i - 1)).append('\n');
        }
        deep.append("<inputData id=\"x\" name=\"X\"><variable name=\"X\" typeRef=\"t%d\"/></inputData>".formatted(DmnReader.MAX_TYPE_DEPTH + 1));

        var tooDeep = dmn(deep.toString());
        assertThatThrownBy(() -> read(tooDeep)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("nests more than 32 levels");
        var recursive = dmn("""
                <itemDefinition name="tNode"><itemComponent name="next"><typeRef>tNode</typeRef></itemComponent></itemDefinition>
                <inputData id="x" name="X"><variable name="X" typeRef="tNode"/></inputData>
                """);
        assertThatThrownBy(() -> read(recursive)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("'tNode' is defined in terms of itself");
    }

    @Test
    void a_requirement_that_refers_to_no_element_is_kept_as_the_id_it_refers_to() {
        var model = model("missing.dmn");

        assertThat(model.decision("A").orElseThrow().requiredDecisions()).containsExactly("nowhere");
        assertThat(model.decision("C").orElseThrow().requiredInputs()).containsExactly("D");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<import namespace=\"https://example.com/other\" name=\"other\" importType=\"https://www.omg.org/spec/DMN/20230324/MODEL/\"/>"
                + "|imports 'other'|reads only with the models it imports",
        "<decision id=\"d\" name=\"D\"><functionDefinition kind=\"Java\"><literalExpression><text>1</text></literalExpression>"
                + "</functionDefinition></decision>|defines a function in Java|by design",
        "<decision id=\"d\" name=\"D\"><informationRequirement><requiredDecision href=\"other.dmn#x\"/></informationRequirement>"
                + "<literalExpression><text>1</text></literalExpression></decision>|an element of a model it does not import|Decision 'D'",
    })
    void what_praecepta_does_not_evaluate_or_read_is_rejected_naming_it(String row) {
        var parts = row.split("\\|");
        var xml = dmn(parts[0]);

        assertThatThrownBy(() -> read(xml)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining(parts[1]).hasMessageContaining(parts[2]);
    }

    @Test
    void a_decision_requiring_one_without_logic_is_not_evaluated_and_an_empty_literal_and_another_language_are_rejected() {
        var noLogic = read(dmn("<decision id=\"d\" name=\"D\"><variable name=\"D\" typeRef=\"string\"/></decision>"
                + "<decision id=\"e\" name=\"E\"><informationRequirement><requiredDecision href=\"#d\"/></informationRequirement>"
                + "<literalExpression><text>D</text></literalExpression></decision>"));
        assertThat(noLogic.decision("D").orElseThrow().logic()).isEqualTo(new DecisionLogic.NoLogic(FeelType.of(ColumnType.STRING)));
        var graph = DecisionGraph.builder().model(noLogic).logValidationReport(false).build();
        assertThat(graph.validationReport().issues()).as("a decision a person makes is no issue").isEmpty();
        assertThat(List.of("D", "E")).map(graph::canEvaluate).containsExactly(false, false);
        assertThatThrownBy(() -> graph.evaluate("E", Map.of())).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("it requires decision 'D', which cannot be evaluated: it has no decision logic");
        var empty = dmn("<decision id=\"d\" name=\"D\"><literalExpression><text> </text></literalExpression></decision>");
        assertThatThrownBy(() -> read(empty))
                .isInstanceOf(InvalidDecisionTableException.class).hasMessage("Decision 'D': its literal expression is empty");
        var xpath = dmn("<decision id=\"d\" name=\"D\"><literalExpression expressionLanguage=\"https://www.w3.org/TR/xpath\">"
                + "<text>1</text></literalExpression></decision>");
        assertThatThrownBy(() -> read(xpath))
                .isInstanceOf(InvalidDecisionTableException.class).hasMessageContaining("Praecepta reads FEEL");
    }

    /** A literal expression is in the language it declares, else in the model's ({@code definitions}), which must be FEEL. */
    @Test
    void a_literal_expression_of_a_model_in_another_language_is_rejected_unless_it_declares_feel() {
        var xml = dmn("<decision id=\"d\" name=\"D\"><literalExpression%s><text>\"x\" + 1</text></literalExpression></decision>")
                .replace(" id=\"m\"", " expressionLanguage=\"https://www.omg.org/spec/DMN/20240513/B-FEEL/\" id=\"m\"");
        var inherited = xml.formatted("");
        var own = xml.replace("https://www.omg.org/spec/DMN/20240513/B-FEEL/", "https://www.omg.org/spec/DMN/20240513/FEEL/")
                .formatted(" expressionLanguage=\"https://www.omg.org/spec/DMN/20240513/B-FEEL/\"");

        for (var rejected : List.of(inherited, own)) {
            assertThatThrownBy(() -> read(rejected)).isInstanceOf(InvalidDecisionTableException.class).hasMessage("Decision 'D': its literal "
                    + "expression is in 'https://www.omg.org/spec/DMN/20240513/B-FEEL/'; Praecepta reads FEEL");
        }
        var overridden = read(xml.formatted(" expressionLanguage=\"https://www.omg.org/spec/DMN/20240513/FEEL/\""));
        assertThat(overridden.decisions().getFirst().logic()).isEqualTo(new DecisionLogic.LiteralExpression("\"x\" + 1", FeelType.ANY));
    }

    @Test
    void boxed_expressions_are_read_with_their_parts_and_the_types_their_model_declares() {
        var model = model("boxed.dmn");
        var number = FeelType.of(ColumnType.NUMBER);
        var numbers = new FeelType.ListOf(number);

        var payments = (DecisionLogic.Context) model.decision("Payments").orElseThrow().logic();
        assertThat(payments.type()).isEqualTo(numbers);
        assertThat(payments.entries()).extracting(DecisionLogic.ContextEntry::name).containsExactly("payment", "all");
        var payment = (DecisionLogic.FunctionDefinition) payments.entries().getFirst().value();
        assertThat(payment.parameters()).singleElement().satisfies(parameter -> {
            assertThat(parameter.name()).isEqualTo("loan");
            assertThat(parameter.type().component("rate")).isEqualTo(number);
        });
        assertThat(payment.body().type()).isEqualTo(number);
        var all = (DecisionLogic.Iteration) payments.entries().get(1).value();
        assertThat(all.kind()).isEqualTo(DecisionLogic.Iteration.Kind.FOR);
        assertThat(all.type()).as("an entry's type is its variable's").isEqualTo(numbers);
        assertThat(all.body()).isEqualTo(new DecisionLogic.Invocation("payment",
                List.of(new DecisionLogic.Binding("loan", new DecisionLogic.LiteralExpression("loan"))), FeelType.ANY));
        assertThat(payments.result()).isEqualTo(new DecisionLogic.LiteralExpression("for p in all return decimal(p, 2)"));

        assertThat(model.decision("Affordable").orElseThrow().logic()).isEqualTo(new DecisionLogic.Filter(
                new DecisionLogic.LiteralExpression("Payments"), new DecisionLogic.LiteralExpression("item <= Limit"), FeelType.ANY));
        var verdict = (DecisionLogic.Conditional) model.decision("Verdict").orElseThrow().logic();
        assertThat(verdict.type()).isEqualTo(FeelType.of(ColumnType.STRING));
        assertThat(((DecisionLogic.Iteration) verdict.condition()).kind()).isEqualTo(DecisionLogic.Iteration.Kind.EVERY);
        assertThat(model.decision("Bounds").orElseThrow().logic()).isEqualTo(new DecisionLogic.BoxedList(List.of(
                new DecisionLogic.LiteralExpression("Limit / 2"), new DecisionLogic.LiteralExpression("Limit"),
                new DecisionLogic.LiteralExpression("Limit * 2", number)), numbers));
        var rates = (DecisionLogic.Relation) model.decision("Rates").orElseThrow().logic();
        assertThat(rates.columns()).containsExactly(new DecisionLogic.Parameter("term", number), new DecisionLogic.Parameter("rate", number));
        assertThat(rates.rows()).hasSize(2);
    }

    @Test
    void business_knowledge_models_are_read_with_their_knowledge_requirements_and_logic() {
        var model = model("knowledge.dmn");
        var number = FeelType.of(ColumnType.NUMBER);

        assertThat(model.knowledgeModels()).extracting(DecisionModel.BusinessKnowledgeModel::name).containsExactly("PMT", "Rounded PMT",
                "factorial");
        var pmt = model.knowledgeModel("PMT").orElseThrow();
        assertThat(pmt.requiredKnowledge()).isEmpty();
        assertThat(pmt.logic().type()).as("its variable's function type").isEqualTo(new FeelType.FunctionOf(List.of(number, number, number),
                number));
        assertThat(pmt.logic().parameters()).extracting(DecisionLogic.Parameter::name).containsExactly("principal", "rate", "months");
        assertThat(model.knowledgeModel("Rounded PMT").orElseThrow().requiredKnowledge()).containsExactly("PMT");
        var payment = model.decision("Monthly Payment").orElseThrow();
        assertThat(payment.requiredKnowledge()).containsExactly("PMT");
        assertThat(payment.requirements()).containsExactly("Principal", "Rate", "Months", "PMT");
        assertThat(payment.logic()).isInstanceOf(DecisionLogic.Invocation.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<businessKnowledgeModel id=\"k\" name=\"K\"/>|Business knowledge model 'K' has no encapsulated logic",
        "<businessKnowledgeModel id=\"k\" name=\"K\"><informationRequirement><requiredInput href=\"#x\"/></informationRequirement>"
                + "<encapsulatedLogic><literalExpression><text>1</text></literalExpression></encapsulatedLogic></businessKnowledgeModel>"
                + "|a business knowledge model has no information requirements",
        "<decision id=\"d\" name=\"D\"><knowledgeRequirement/><literalExpression><text>1</text></literalExpression></decision>"
                + "|a knowledge requirement must name the required knowledge",
        "<businessKnowledgeModel id=\"k\" name=\"K\"><encapsulatedLogic><literalExpression><text>1 +</text></literalExpression>"
                + "</encapsulatedLogic></businessKnowledgeModel>|Business knowledge model 'K': in the function's body",
    })
    void a_business_knowledge_model_that_is_not_well_formed_is_rejected(String row) {
        var parts = row.split("\\|");

        var xml = dmn(parts[0]);
        assertThatThrownBy(() -> read(xml)).isInstanceOf(InvalidDecisionTableException.class).hasMessageContaining(parts[1]);
    }

    @Test
    void a_decision_without_logic_and_a_decision_service_are_read() {
        // the DMN TCK's 0087-chapter-11-example: a human decision, and services that group decisions
        var model = read(dmn("""
                <decision id="human" name="Adjudication"><variable name="Adjudication"/></decision>
                <decisionService id="s" name="Service"><outputDecision href="#d"/></decisionService>
                <decision id="d" name="D"><literalExpression><text>1</text></literalExpression></decision>"""));

        assertThat(model.decisions()).extracting(DecisionModel.Decision::name).containsExactly("Adjudication", "D");
        assertThat(model.decision("Adjudication").orElseThrow().logic()).isEqualTo(new DecisionLogic.NoLogic(FeelType.ANY));
        assertThat(model.decisionServices()).containsExactly(new DecisionModel.DecisionService("Service", List.of("D"), List.of(), List.of(),
                List.of(), FeelType.ANY));
    }

    @Test
    void a_decision_table_within_a_boxed_expression_is_named_after_what_holds_it_and_reads_its_names() {
        var model = model("nested-tables.dmn");

        var description = model.knowledgeModel("Description").orElseThrow().logic().body();
        assertThat(description).isInstanceOfSatisfying(DecisionLogic.Table.class, table -> {
            assertThat(table.table().name()).isEqualTo("Description");
            assertThat(table.table().inputs()).extracting(InputColumn::name).containsExactly("Person.Gender", "Person.Name");
        });
        var context = (DecisionLogic.Context) model.decision("Greeting").orElseThrow().logic();
        assertThat(context.entries().get(1).value()).isInstanceOfSatisfying(DecisionLogic.Table.class,
                table -> assertThat(table.table().name()).isEqualTo("salutation"));
    }

    @Test
    void a_name_that_holds_a_number_is_read_as_the_requirement_it_names() {
        // the DMN TCK's 0034-drg-scopes: the text is not FEEL but with its requirement's name in scope
        var model = read(dmn("""
                <inputData id="a" name="decision A 2.1"/>
                <decision id="d" name="D">
                  <informationRequirement><requiredInput href="#a"/></informationRequirement>
                  <literalExpression><text>decision A 2.1</text></literalExpression>
                </decision>"""));

        assertThat(model.decision("D").orElseThrow().logic()).isEqualTo(new DecisionLogic.LiteralExpression("decision A 2.1"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<conditional><if><literalExpression><text>true</text></literalExpression></if></conditional>|its <then> holds no expression",
        "<context><contextEntry><literalExpression><text>1</text></literalExpression></contextEntry><contextEntry><variable name=\"a\"/>"
                + "<literalExpression><text>1</text></literalExpression></contextEntry></context>|only a context's last entry may have no variable",
        "<context><contextEntry><variable name=\"a\"/><literalExpression><text>1</text></literalExpression></contextEntry>"
                + "<contextEntry><variable name=\"a\"/><literalExpression><text>2</text></literalExpression></contextEntry></context>"
                + "|two entries named 'a'",
        "<for><in><literalExpression><text>[1]</text></literalExpression></in></for>|the iterator has no iteratorVariable",
        "<invocation><binding><parameter name=\"x\"/></binding></invocation>|names the function it invokes with a literal expression",
        "<list><literalExpression><text>1 +</text></literalExpression></list>|in element 1 of the list",
        "<relation><column name=\"a\"/><row/></relation>|a row of the relation has 0 cells for 1 columns",
        "<context><contextEntry/></context>"
                + "|the context's result holds no expression",
        "<context><contextEntry><variable name=\" \"/><literalExpression><text>1</text></literalExpression></contextEntry></context>"
                + "|a context entry's variable has no name",
        "<invocation><literalExpression expressionLanguage=\"js\"><text>f</text></literalExpression></invocation>"
                + "|its literal expression is in 'js'; Praecepta reads FEEL",
        "<invocation><literalExpression><text> </text></literalExpression></invocation>"
                + "|the invocation names no function",
        "<invocation><literalExpression><text>f</text></literalExpression><binding><literalExpression><text>1</text></literalExpression></binding></invocation>"
                + "|a binding of the invocation names no parameter",
        "<invocation><literalExpression><text>f</text></literalExpression><binding><parameter name=\" \"/><literalExpression><text>1</text></literalExpression></binding></invocation>"
                + "|a binding of the invocation names no parameter",
        "<functionDefinition><formalParameter name=\" \"/><literalExpression><text>1</text></literalExpression></functionDefinition>"
                + "|a parameter of the function has no name",
        "<functionDefinition><formalParameter name=\"x\"/></functionDefinition>"
                + "|the function definition has no body",
        "<relation><column name=\" \"/></relation>"
                + "|a column of the relation has no name",
        "<relation><column name=\"a\"/><column name=\"b\"/><row><literalExpression><text>1</text></literalExpression><literalExpression typeRef=\"tNone\"><text>1</text></literalExpression></row></relation>"
                + "|row 1, column 2",
        "<list><literalExpression><text>1</text></literalExpression><literalExpression typeRef=\"tNone\"><text>1</text></literalExpression></list>"
                + "|element 2 of its list",
        "<list><literalExpression expressionLanguage=\"js\"><text>1</text></literalExpression></list>"
                + "|Praecepta reads FEEL",
        "<list><literalExpression><importedValues importedElement=\"x\"/></literalExpression></list>"
                + "|imports values (importedValues)",
    })
    void a_boxed_expression_that_is_not_well_formed_is_rejected_saying_where(String row) {
        var parts = row.split("\\|");
        var xml = dmn("<decision id=\"d\" name=\"D\">" + parts[0] + "</decision>");

        assertThatThrownBy(() -> read(xml)).isInstanceOf(InvalidDecisionTableException.class).hasMessageContaining("Decision 'D'")
                .hasMessageContaining(parts[1]);
    }

    @Test
    void an_empty_boxed_literal_or_entry_is_null_and_a_literal_expression_declares_a_type_its_decision_does_not() {
        var model = read(dmn("""
                <decision id="d" name="D"><list><literalExpression/><literalExpression><text> </text></literalExpression></list></decision>
                <decision id="e" name="E"><context><contextEntry><variable name="a" typeRef="number"/></contextEntry></context></decision>
                <decision id="f" name="F"><variable name="F"/><literalExpression typeRef="number"><text>1</text></literalExpression></decision>"""));

        assertThat(model.decision("D").orElseThrow().logic()).isEqualTo(new DecisionLogic.BoxedList(List.of(
                new DecisionLogic.LiteralExpression("null"), new DecisionLogic.LiteralExpression("null")), FeelType.ANY));
        assertThat(((DecisionLogic.Context) model.decision("E").orElseThrow().logic()).entries().getFirst().value())
                .isEqualTo(new DecisionLogic.LiteralExpression("null", FeelType.of(ColumnType.NUMBER)));
        assertThat(model.decision("F").orElseThrow().logic()).isEqualTo(new DecisionLogic.LiteralExpression("1", FeelType.of(ColumnType.NUMBER)));
    }

    @Test
    void a_boxed_for_reads_its_partial_results() {
        var model = read(dmn("""
                <decision id="d" name="D"><for iteratorVariable="x">
                  <in><literalExpression><text>[1, 2, 3]</text></literalExpression></in>
                  <return><literalExpression><text>count(partial)</text></literalExpression></return>
                </for></decision>"""));

        var graph = DecisionGraph.builder().model(model).logValidationReport(false).build();

        assertThat(graph.evaluate("D", Map.of())).isEqualTo(List.of(BigDecimal.ZERO, BigDecimal.ONE, BigDecimal.valueOf(2)));
    }

    @Test
    void a_requirement_without_a_hash_an_element_without_a_name_and_invalid_feel_are_rejected_saying_what() {
        var noHash = dmn("""
                <decision id="d" name="D"><informationRequirement><requiredDecision href="other"/></informationRequirement>
                  <literalExpression><text>1</text></literalExpression></decision>""");
        assertThatThrownBy(() -> read(noHash)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Decision 'D' requires 'other', an element of a model it does not import (DMN 1.5, 6.3.3)");
        var nameless = dmn("<decision><literalExpression><text>1</text></literalExpression></decision>");
        assertThatThrownBy(() -> read(nameless)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("DMN model has a decision with neither a name nor an id");
        var literal = dmn("<decision id=\"d\" name=\"D\"><literalExpression><text>1 +</text></literalExpression></decision>");
        assertThatThrownBy(() -> read(literal)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageStartingWith("Decision 'D': literal expression '1 +' is not a valid FEEL expression");
        var external = "function(x) external {java: {class: \"java.lang.Math\", method signature: \"abs(double)\"}}";
        var literalExternal = dmn("<decision id=\"d\" name=\"D\"><literalExpression><text>" + external.replace("\"", "&quot;")
                + "</text></literalExpression></decision>");
        assertThatThrownBy(() -> read(literalExternal)).hasMessageStartingWith("Decision 'D': its literal expression uses an external function");
        var boxedExternal = dmn("<decision id=\"d\" name=\"D\"><list><literalExpression><text>" + external.replace("\"", "&quot;")
                + "</text></literalExpression></list></decision>");
        assertThatThrownBy(() -> read(boxedExternal)).hasMessageStartingWith("Decision 'D': its logic uses an external function");
    }

    /** The FEEL of a context entry, or of an invocation's binding, may name the model's item definitions, as a literal expression's may. */
    @Test
    void the_feel_of_a_context_entry_or_a_binding_names_the_models_types() {
        var model = read(dmn("""
                <itemDefinition name="tFlags" isCollection="true"><typeRef>boolean</typeRef></itemDefinition>
                <businessKnowledgeModel id="k" name="Identity"><encapsulatedLogic><formalParameter name="v"/>
                  <literalExpression><text>v</text></literalExpression></encapsulatedLogic></businessKnowledgeModel>
                <decision id="c" name="C"><context><contextEntry><variable name="a"/>
                  <literalExpression><text>[true] instance of tFlags</text></literalExpression></contextEntry></context></decision>
                <decision id="i" name="I"><knowledgeRequirement><requiredKnowledge href="#k"/></knowledgeRequirement>
                  <invocation><literalExpression><text>Identity</text></literalExpression>
                    <binding><parameter name="v"/><literalExpression><text>[true] instance of tFlags</text></literalExpression></binding>
                  </invocation></decision>"""));
        var graph = DecisionGraph.builder().model(model).logValidationReport(false).build();

        assertThat(graph.evaluate("C", Map.of())).isEqualTo(Map.of("a", true));
        assertThat(graph.evaluate("I", Map.of())).isEqualTo(true);
    }

    private static final FeelType STRINGS = new FeelType.ListOf(FeelType.of(ColumnType.STRING));

    /** A literal expression of a list of strings, a type the writer declares by an item definition. */
    private static DecisionLogic strings(String text) {
        return new DecisionLogic.LiteralExpression(text, STRINGS);
    }

    /** Boxed expressions, each with one part of a list type, which nothing else in its model declares. */
    static Stream<DecisionLogic> boxedPartsOfAListType() {
        var any = FeelType.ANY;
        return Stream.of(
                new DecisionLogic.Context(List.of(new DecisionLogic.ContextEntry("a", new DecisionLogic.LiteralExpression("1"))),
                        strings("[\"r\"]"), any),
                new DecisionLogic.Invocation("f", List.of(new DecisionLogic.Binding("x", strings("[\"a\"]"))), any),
                new DecisionLogic.Relation(List.of(new DecisionLogic.Parameter("c", STRINGS)),
                        List.of(List.of(new DecisionLogic.LiteralExpression("null"))), any),
                new DecisionLogic.Relation(List.of(new DecisionLogic.Parameter("c", any)), List.of(List.of(strings("[\"a\"]"))), any),
                new DecisionLogic.Conditional(strings("[\"a\"]"), new DecisionLogic.LiteralExpression("1"),
                        new DecisionLogic.LiteralExpression("2"), any),
                new DecisionLogic.Iteration(DecisionLogic.Iteration.Kind.FOR, "i", strings("[\"a\"]"),
                        new DecisionLogic.LiteralExpression("i"), any),
                new DecisionLogic.Filter(strings("[\"a\"]"), new DecisionLogic.LiteralExpression("true"), any));
    }

    /**
     * Every part of a boxed expression built in code may be of a type that is not simple: the writer declares it by an
     * item definition before the decision that uses it (#203).
     */
    @ParameterizedTest
    @MethodSource("boxedPartsOfAListType")
    void every_part_of_a_boxed_expression_written_declares_its_type(DecisionLogic logic) {
        var model = new DecisionModel("M", List.of(), List.of(new DecisionModel.Decision("D", List.of(), List.of(), List.of(), logic)));

        var xml = DmnWriter.write(model);

        assertThat(xml).contains("<itemDefinition name=\"boxed_type_0\"").contains("typeRef=\"boxed_type_0\"");
        assertThat(read(xml).decision("D")).isPresent();
    }

    /** A type the model names is written by that name; one it does not, once, whatever the parts of that type. */
    @Test
    void a_boxed_type_is_named_by_the_models_item_definition_or_written_once() {
        var numbers = new FeelType.ListOf(FeelType.of(ColumnType.NUMBER));
        var logic = new DecisionLogic.BoxedList(List.of(strings("[\"a\"]"), strings("[\"b\"]"),
                new DecisionLogic.LiteralExpression("[1]", numbers)), FeelType.ANY);
        var model = new DecisionModel("M", List.of(), List.of(new DecisionModel.Decision("D", List.of(), List.of(), List.of(), logic)),
                Map.of("tNumbers", numbers));

        var xml = DmnWriter.write(model);

        assertThat(Pattern.compile("<itemDefinition name=\"boxed_type_").matcher(xml).results().count()).isEqualTo(1);
        assertThat(Pattern.compile("typeRef=\"boxed_type_0\"").matcher(xml).results().count()).isEqualTo(2);
        assertThat(xml).contains("typeRef=\"tNumbers\"");
    }

    @Test
    void two_elements_of_the_same_name_are_rejected() {
        var xml = dmn("""
                <inputData id="a" name="X"/>
                <decision id="b" name="X"><literalExpression><text>1</text></literalExpression></decision>
                """);
        assertThatThrownBy(() -> read(xml)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("'X' names two elements of the decision model");
    }

    @Test
    void an_information_requirement_must_name_one_required_element() {
        var xml = dmn("""
                <decision id="b" name="B"><informationRequirement/><literalExpression><text>1</text></literalExpression></decision>
                """);
        assertThatThrownBy(() -> read(xml)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("either a required decision or a required input");
    }

    // ---- writing -----------------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"chain.dmn", "diamond.dmn", "multi-output.dmn", "multiple-results.dmn", "literals.dmn", "cycle.dmn",
        "missing-free.dmn", "type-mismatch.dmn", "untyped.dmn", "chain-reversed.dmn", "boxed.dmn", "knowledge.dmn", "nested-tables.dmn", "services.dmn"})
    void a_model_written_as_dmn_reads_back_as_the_same_model_and_writes_the_same(String name) {
        var model = name.equals("missing-free.dmn") ? withoutMissing(model("missing.dmn")) : model(name);

        var xml = DmnWriter.write(model);
        var read = read(xml);

        assertThat(read).isEqualTo(model);
        assertThat(DmnWriter.write(read)).isEqualTo(xml);
        var ids = new HashSet<String>();
        Pattern.compile(" id=\"([^\"]*)\"").matcher(xml).results().forEach(id -> assertThat(ids.add(id.group(1))).as("unique id %s", id.group(1))
                .isTrue());
    }

    /**
     * A type of the model under the name the writer gives an element's item definition is written once, and the element's
     * type is that one; a type of the model of that name that is another type leaves the element the next free name.
     */
    @ParameterizedTest
    @ValueSource(strings = {"number", "string"})
    void a_type_of_the_model_named_as_an_element_type_is_written_once(String principal) {
        var xml = dmn("""
                <itemDefinition name="input_data_0_type">
                  <itemComponent name="principal"><typeRef>%s</typeRef></itemComponent>
                </itemDefinition>
                <itemDefinition name="tLoan"><itemComponent name="principal"><typeRef>number</typeRef></itemComponent></itemDefinition>
                <inputData id="l" name="Loan"><variable name="Loan" typeRef="tLoan"/></inputData>
                <decision id="d" name="Typed">
                  <informationRequirement><requiredInput href="#l"/></informationRequirement>
                  <literalExpression><text>Loan instance of input_data_0_type</text></literalExpression>
                </decision>""".formatted(principal));
        var model = read(xml);

        var written = DmnWriter.write(model);
        var read = read(written);

        assertThat(read).isEqualTo(model);
        assertThat(DmnWriter.write(read)).isEqualTo(written);
        assertThat(Pattern.compile("<itemDefinition name=\"input_data_0_type\"").matcher(written).results().count()).isOne();
        assertThat(written).contains(principal.equals("number") ? "typeRef=\"input_data_0_type\"" : "typeRef=\"input_data_0_type_1\"");
    }

    /**
     * A name the writer would give an item definition of its own, which a text of the model holds, is not given: read back,
     * that item definition would be a type of the model, which a text names, and the model would write otherwise.
     */
    @Test
    void a_name_a_text_holds_is_not_given_to_an_item_definition() {
        var xml = dmn("""
                <itemDefinition name="tCodes" isCollection="true"><typeRef>string</typeRef></itemDefinition>
                <inputData id="c" name="Codes"><variable name="Codes" typeRef="tCodes"/></inputData>
                <decision id="a" name="Check">
                  <informationRequirement><requiredInput href="#c"/></informationRequirement>
                  <decisionTable hitPolicy="FIRST">
                    <input><inputExpression typeRef="tCodes"><text>Codes</text></inputExpression></input>
                    <output name="Check" typeRef="string"/>
                    <rule><inputEntry><text>list contains(?, "AML")</text></inputEntry><outputEntry><text>"Enhanced"</text></outputEntry></rule>
                  </decisionTable>
                </decision>
                <decision id="b" name="Note">
                  <literalExpression><text>"see decision_0_input_0_list"</text></literalExpression>
                </decision>""");
        var model = read(xml);

        var written = DmnWriter.write(model);
        var read = read(written);

        assertThat(written).contains("<itemDefinition name=\"decision_0_1_input_0_list\"").doesNotContain("\"decision_0_input_0_list\"");
        assertThat(read.types()).isEmpty();
        assertThat(read).isEqualTo(model);
        assertThat(DmnWriter.write(read)).isEqualTo(written);
    }

    /** The model, without the decision whose requirement refers to no element, which DMN cannot write. */
    private static DecisionModel withoutMissing(DecisionModel model) {
        return new DecisionModel(model.name(), model.inputData(),
                model.decisions().stream().filter(decision -> !decision.name().equals("A")).toList(), List.of(), List.of(), Map.of(),
                model.namespace(), List.of());
    }

    @Test
    void a_model_written_and_read_back_evaluates_as_the_original() {
        var original = model("multiple-results.dmn");
        var copy = read(DmnWriter.write(original));
        var graph = DecisionGraph.builder().model(original).logValidationReport(false).build();
        var copied = DecisionGraph.builder().model(copy).logValidationReport(false).build();

        for (var amount : List.of(-5, 20, 20000)) {
            for (var country : List.of("PT", "XX")) {
                var inputs = Map.<String, Object>of("Amount", amount, "Country", country);
                assertThat(copied.evaluate(copied.decisions(), inputs)).isEqualTo(graph.evaluate(graph.decisions(), inputs));
            }
        }
        var literals = DecisionGraph.builder().model(model("literals.dmn")).logValidationReport(false).build();
        var literalsCopy = DecisionGraph.builder().model(read(DmnWriter.write(model("literals.dmn")))).logValidationReport(false).build();
        var inputs = Map.<String, Object>of("Start", LocalDate.of(2025, 1, 1), "Full Name", "Ada", "Hours", 2,
                "Loan", Map.of("principal", 1200, "rate", new BigDecimal("0.12"), "months", 6));
        assertThat(literalsCopy.evaluate(literalsCopy.decisions(), inputs)).isEqualTo(literals.evaluate(literals.decisions(), inputs));
        assertThat(literalsCopy.evaluate("Due", inputs)).isEqualTo(LocalDate.of(2025, 1, 15));
        assertThat(literalsCopy.evaluate("Payment", Map.of("Loan", Map.of("principal", 1200, "rate", 0, "months", 12))))
                .as("a division by zero is null").isNull();
        assertThat((BigDecimal) literalsCopy.evaluate("Payment", inputs)).isPositive();
    }

    @Test
    void a_requirement_the_model_does_not_have_cannot_be_written() {
        var model = model("missing.dmn");

        assertThatThrownBy(() -> DmnWriter.write(model)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Decision 'A' requires 'nowhere', which is not in the model, so DMN cannot refer to it");
    }

    @Test
    void a_list_of_lists_cannot_be_written() {
        var model = new DecisionModel("M", List.of(new DecisionModel.InputData("X", new FeelType.ListOf(FeelType.listOf(ColumnType.NUMBER)))),
                List.of());

        assertThatThrownBy(() -> DmnWriter.write(model)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("input data 'X' is a list of lists");
    }

    @Test
    void an_item_definition_without_a_name_does_not_stop_the_reader() {
        var xml = dmn("""
                <itemDefinition><typeRef>string</typeRef></itemDefinition>
                <decision id="d" name="D"><literalExpression><text>1 + 1</text></literalExpression></decision>
                """);

        var model = org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), () -> read(xml));

        assertThat(model.decisions()).extracting(DecisionModel.Decision::name).containsExactly("D");
    }

    @Test
    void each_decision_table_of_a_boxed_list_is_read_as_itself() {
        var table = """
                <decisionTable hitPolicy="FIRST">
                  <input><inputExpression typeRef="number"><text>A</text></inputExpression></input>
                  <output typeRef="string"/>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"%s"</text></outputEntry></rule>
                </decisionTable>
                """;
        var model = read(dmn("""
                <inputData id="a" name="A"><variable name="A" typeRef="number"/></inputData>
                <decision id="d" name="D">
                  <informationRequirement><requiredInput href="#a"/></informationRequirement>
                  <list>%s%s</list>
                </decision>
                """.formatted(table.formatted("first"), table.formatted("second"))));

        var list = (DecisionLogic.BoxedList) model.decisions().getFirst().logic();
        assertThat(list.elements()).extracting(element -> ((DecisionLogic.Table) element).table().rules().getFirst().output().values())
                .containsExactly(Map.of("D", "first"), Map.of("D", "second"));
        var graph = DecisionGraph.builder().model(model).logValidationReport(false).build();
        assertThat(graph.evaluate("D", Map.of("A", 1))).isEqualTo(List.of("first", "second"));
    }

    /** A model of an input data A and decisions of the given names, each a boxed list of one decision table. */
    private static DecisionModel decisionsOfOneTable(String... names) {
        var decisions = new StringBuilder();
        for (var name : names) {
            decisions.append("""
                    <decision id="%1$s" name="%1$s">
                      <informationRequirement><requiredInput href="#a"/></informationRequirement>
                      <list><decisionTable hitPolicy="FIRST">
                        <input><inputExpression typeRef="number"><text>A</text></inputExpression></input>
                        <output typeRef="string"/>
                        <rule><inputEntry><text>&gt; 0</text></inputEntry><outputEntry><text>"positive"</text></outputEntry></rule>
                      </decisionTable></list>
                    </decision>
                    """.formatted(name));
        }
        return read(dmn("<inputData id=\"a\" name=\"A\"><variable name=\"A\" typeRef=\"number\"/></inputData>\n" + decisions));
    }

    /** The decision's logic, a boxed list of the given elements. */
    private static DecisionModel.Decision withList(DecisionModel.Decision decision, List<DecisionLogic> elements) {
        var list = (DecisionLogic.BoxedList) decision.logic();
        return new DecisionModel.Decision(decision.name(), decision.requiredDecisions(), decision.requiredInputs(),
                decision.requiredKnowledge(), new DecisionLogic.BoxedList(elements, list.type()));
    }

    /** All the ids of a written model, which must be unique. */
    private static void assertUniqueIds(String xml) {
        var ids = new HashSet<String>();
        Pattern.compile(" id=\"([^\"]*)\"").matcher(xml).results()
                .forEach(id -> assertThat(ids.add(id.group(1))).as("unique id %s in%n%s", id.group(1), xml).isTrue());
    }

    /**
     * A model built in code may use one {@code DecisionTable} instance in several places; each occurrence is written with
     * ids of its own (#155: they had the same ones), and the model reads back as itself.
     */
    @Test
    void a_decision_table_used_twice_in_a_model_is_written_with_ids_of_its_own_each_time() {
        var read = decisionsOfOneTable("D");
        var decision = read.decisions().getFirst();
        var table = ((DecisionLogic.BoxedList) decision.logic()).elements().getFirst();
        var model = new DecisionModel(read.name(), read.inputData(), List.of(withList(decision, List.of(table, table))), List.of(),
                List.of(), Map.of(), read.namespace(), List.of());

        var xml = DmnWriter.write(model);

        assertUniqueIds(xml);
        assertThat(read(xml)).isEqualTo(model);
        assertThat(read(xml).decision("D")).isPresent();
        var graph = DecisionGraph.builder().model(read(xml)).logValidationReport(false).build();
        assertThat(graph.evaluate("D", Map.of("A", 1))).isEqualTo(List.of("positive", "positive"));
    }

    /** The same, for one instance in two decisions' boxed expressions: the ids of each decision's table are its own. */
    @Test
    void a_decision_table_shared_by_two_decisions_is_written_with_ids_of_its_own_in_each() {
        var read = decisionsOfOneTable("D", "E");
        var table = ((DecisionLogic.BoxedList) read.decisions().getFirst().logic()).elements().getFirst();
        var decisions = read.decisions().stream().map(decision -> withList(decision, List.of(table))).toList();
        var model = new DecisionModel(read.name(), read.inputData(), decisions, List.of(), List.of(), Map.of(), read.namespace(),
                List.of());

        var xml = DmnWriter.write(model);

        assertUniqueIds(xml);
        var graph = DecisionGraph.builder().model(read(xml)).logValidationReport(false).build();
        assertThat(graph.evaluate(graph.decisions(), Map.of("A", 1))).isEqualTo(Map.of("D", List.of("positive"), "E", List.of("positive")));
    }

    /** The writer asks for the prefixes of tables in the order they were declared; another table there is a bug, said at once. */
    @Test
    void a_table_asked_for_out_of_the_order_declared_has_no_prefix() {
        var model = decisionsOfOneTable("D", "E");
        var d = model.decisions().get(0).logic();
        var e = ((DecisionLogic.Table) ((DecisionLogic.BoxedList) model.decisions().get(1).logic()).elements().getFirst()).table();
        var dTable = ((DecisionLogic.Table) ((DecisionLogic.BoxedList) d).elements().getFirst()).table();
        var types = new BoxedTypes(new StringBuilder(), Map.of());
        types.declare("decision_0_", d, true, "decision 'D'");

        assertThatThrownBy(() -> types.prefix(e)).isInstanceOf(IllegalStateException.class);
        assertThat(types.prefix(dTable)).isEqualTo("decision_0_table_0_");
        assertThatThrownBy(() -> types.prefix(dTable)).as("each occurrence is written once").isInstanceOf(IllegalStateException.class);
    }

    /** A thread stack of 448 KiB, as {@code FeelExpressionStackTest} takes: 512 KiB, half the default on Linux, less an eighth. */
    private static final int STACK = 448 * 1024;

    /** What a task gives on a thread of a small stack, its exception's message, or {@code stack overflow}. */
    private static String onSmallStack(Callable<String> task) throws InterruptedException {
        var result = new AtomicReference<String>();
        var thread = new Thread(null, () -> {
            try {
                result.set(task.call());
            } catch (StackOverflowError e) {
                result.set("stack overflow");
            } catch (Exception e) {
                result.set(e.getMessage());
            }
        }, "small stack", STACK);
        thread.start();
        thread.join();
        return result.get();
    }

    /** A decision's boxed expression of n contexts, each in an entry {@code a} of the one before, the innermost {@code a: 1}. */
    private static String nestedContexts(int n) {
        return dmn("<decision id=\"d\" name=\"D\">" + "<context><contextEntry><variable name=\"a\"/>".repeat(n)
                + "<literalExpression><text>1</text></literalExpression>" + "</contextEntry></context>".repeat(n) + "</decision>");
    }

    /** The same, built in code. */
    private static DecisionModel nestedContextsModel(int n) {
        DecisionLogic logic = new DecisionLogic.LiteralExpression("1");
        for (int i = 0; i < n; i++) {
            logic = new DecisionLogic.Context(List.of(new DecisionLogic.ContextEntry("a", logic)), null, FeelType.ANY);
        }
        return new DecisionModel("M", List.of(), List.of(new DecisionModel.Decision("D", List.of(), List.of(), logic)));
    }

    /**
     * A DMN file's elements nest at most 100 levels, on every JDK, as Java 24 and later parse it: a boxed expression
     * nested more deeply in a file is refused by the parser, before anything reads into it, and the writer refuses such
     * a model, which no reader reads back. Java 21 read one by recursion until the stack overflowed, and the writer
     * overflowed on one built in code (#178). Contexts nest two elements a level, below the definitions and the decision,
     * so a file holds 48 of them.
     */
    @Test
    void a_boxed_expression_nested_beyond_100_levels_is_neither_read_nor_written() throws Exception {
        assertThat(onSmallStack(() -> read(nestedContexts(48)).decisions().getFirst().name())).isEqualTo("D");
        for (int deep : List.of(49, 50_000)) {
            assertThat(onSmallStack(() -> read(nestedContexts(deep)).name())).as("%d levels", deep).startsWith("Cannot read DMN model: ")
                    .contains("JAXP00010006").contains("\"100\"");
        }

        assertThat(onSmallStack(() -> read(DmnWriter.write(nestedContextsModel(48))).name())).isEqualTo("M");
        assertThat(onSmallStack(() -> DmnWriter.write(nestedContextsModel(100)))).contains("<context>");
        for (int deep : List.of(101, 50_000)) {
            assertThat(onSmallStack(() -> DmnWriter.write(nestedContextsModel(deep)))).as("%d levels", deep)
                    .isEqualTo("decision 'D': the boxed expression nests more than 100 levels, more than a DMN file is read with");
        }
    }
}
