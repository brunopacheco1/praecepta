/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.dmn;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic.FunctionDefinition;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.exceptions.UnsupportedFeatureException;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/** Models that define functions in Java, read with the application's list of them and without one, and written back. */
class JavaFunctionsDmnTest {

    private static final ExternalFunctions EMPTY = ExternalFunctions.builder().build();
    private static final ExternalFunctions MAX = ExternalFunctions.builder().add("java.lang.Math.max(double,double)", a -> {
        throw new IllegalStateException("no function is called while a model is read");
    }).build();

    private static final String FEEL_MAX = "function(a, b) external {java: {class: \"java.lang.Math\", method signature: \"max(double,double)\"}}";
    private static final String CLASS = entry("class", "\"java.lang.Math\"");
    private static final String SIGNATURE = entry("method signature", "\"max(double,double)\"");
    private static final String FORMAL = "<formalParameter name=\"a\" typeRef=\"number\"/><formalParameter name=\"b\" typeRef=\"number\"/>";

    private static InputStream stream(String xml) {
        return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
    }

    private static DecisionModel read(String xml, @Nullable ExternalFunctions functions) {
        return DmnReader.readModel(stream(xml), null, functions);
    }

    private static String dmn(String elements) {
        return dmn("https://example.com/m", elements);
    }

    private static String dmn(String namespace, String elements) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="%s">
                %s
                </definitions>
                """.formatted(namespace, elements);
    }

    private static String literal(String text) {
        return "<literalExpression><text>" + XmlText.escapeText(text) + "</text></literalExpression>";
    }

    private static String entry(String name, String text) {
        return "<contextEntry><variable name=\"" + name + "\"/>" + literal(text) + "</contextEntry>";
    }

    private static String java(String tag, String mapping) {
        return "<" + tag + " kind=\"Java\">" + FORMAL + mapping + "</" + tag + ">";
    }

    private static String decision(String logic) {
        return dmn("<decision id=\"d\" name=\"D\"><variable name=\"D\"/>" + logic + "</decision>");
    }

    private static String knowledge(String logic) {
        return dmn("<businessKnowledgeModel id=\"k\" name=\"K\"><variable name=\"K\"/>" + logic + "</businessKnowledgeModel>");
    }

    private static DecisionLogic logic(DecisionModel model) {
        return model.decisions().isEmpty() ? model.knowledgeModels().getFirst().logic() : model.decisions().getFirst().logic();
    }

    /** Models that define a function in Java where a model may: in FEEL and boxed, in a decision and in a business knowledge model. */
    static Stream<String> withAJavaFunction() {
        var boxed = java("functionDefinition", "<context>" + CLASS + SIGNATURE + "</context>");
        return Stream.of(decision(literal(FEEL_MAX)), decision(literal("{max: " + FEEL_MAX + "}")),
                decision("<list>" + literal(FEEL_MAX) + "</list>"), decision(boxed), decision("<list>" + boxed + "</list>"),
                decision("<context><contextEntry><variable name=\"max\"/>" + boxed + "</contextEntry><contextEntry>" + literal("max(1, 2)")
                        + "</contextEntry></context>"),
                knowledge(java("encapsulatedLogic", "<context>" + SIGNATURE + CLASS + "</context>")),
                knowledge("<encapsulatedLogic>" + FORMAL + literal("(" + FEEL_MAX + ")(a, b)") + "</encapsulatedLogic>"));
    }

    // ---- reading ----------------------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"Java", "FEEL", ""})
    void a_function_with_two_parameters_of_one_name_is_rejected_with_an_error_that_names_its_place(String kind) {
        var function = "<%1$s kind=\"" + kind + "\">" + FORMAL + FORMAL + "<context>" + CLASS + SIGNATURE + "</context></%1$s>";
        var knowledge = knowledge(function.formatted("encapsulatedLogic"));
        var decision = decision(function.formatted("functionDefinition"));

        assertThatExceptionOfType(InvalidDecisionTableException.class).isThrownBy(() -> read(knowledge, EMPTY))
                .withMessage("Business knowledge model 'K': the function has two parameters named 'a'");
        assertThatExceptionOfType(InvalidDecisionTableException.class).isThrownBy(() -> read(decision, EMPTY))
                .withMessage("Decision 'D': the function has two parameters named 'a'");
    }

    @Test
    void the_name_of_a_parameter_does_not_break_a_line_of_a_message_of_the_reader() {
        var forged = "a&#10;ERROR&#x2028;forged";
        var function = "<functionDefinition>%s" + literal("1") + "</functionDefinition>";
        var twice = decision(function.formatted("<formalParameter name=\"%1$s\"/><formalParameter name=\"%1$s\"/>".formatted(forged)));
        var untyped = decision(function.formatted("<formalParameter name=\"%s\" typeRef=\"tNone\"/>".formatted(forged)));
        var invocation = decision("<invocation>" + literal("f") + "<binding><parameter name=\"" + forged + "\" typeRef=\"tNone\"/>" + literal("1")
                + "</binding></invocation>");

        assertThatExceptionOfType(InvalidDecisionTableException.class).isThrownBy(() -> read(twice, EMPTY))
                .withMessage("Decision 'D': the function has two parameters named 'a\uFFFDERROR\uFFFDforged'");
        for (var xml : List.of(untyped, invocation)) {
            assertThatExceptionOfType(RuntimeException.class).isThrownBy(() -> read(xml, EMPTY))
                    .withMessageContaining("'a\uFFFDERROR\uFFFDforged'").withMessageContaining("tNone");
        }
    }

    @ParameterizedTest
    @MethodSource("withAJavaFunction")
    void a_model_that_defines_a_java_function_is_read_with_a_list_whatever_is_on_it_and_rejected_without_one(String xml) {
        assertThat(read(xml, EMPTY)).isEqualTo(read(xml, MAX));

        assertThatExceptionOfType(UnsupportedFeatureException.class).isThrownBy(() -> read(xml, null)).withMessageContaining("external function");
        var alone = stream(xml);
        assertThatExceptionOfType(UnsupportedFeatureException.class).isThrownBy(() -> DmnReader.readModel(alone));
        var withImports = stream(xml);
        assertThatExceptionOfType(UnsupportedFeatureException.class).isThrownBy(() -> DmnReader.readModel(withImports, (namespace, uri) -> null));
    }

    @Test
    void a_rejection_without_a_list_says_what_is_missing() {
        var boxed = decision(java("functionDefinition", "<context>" + CLASS + SIGNATURE + "</context>"));
        assertThatExceptionOfType(UnsupportedFeatureException.class).isThrownBy(() -> read(boxed, null))
                .withMessage("Decision 'D' defines a function in Java, an external function, which Praecepta does not evaluate, by design, unless "
                        + "the application lists it: the application has listed no Java functions");
        var inFeel = decision(literal(FEEL_MAX));
        assertThatExceptionOfType(UnsupportedFeatureException.class).isThrownBy(() -> read(inFeel, null))
                .withMessage("Decision 'D': its literal expression uses an external function (Java or PMML), which Praecepta does not evaluate, "
                        + "by design");
    }

    @Test
    void a_boxed_function_in_java_is_kept_as_one() {
        var number = FeelType.of(ColumnType.NUMBER);
        var parameters = List.of(new DecisionLogic.Parameter("a", number), new DecisionLogic.Parameter("b", number));
        var body = new DecisionLogic.Context(List.of(
                new DecisionLogic.ContextEntry("class", new DecisionLogic.LiteralExpression("\"java.lang.Math\"", FeelType.ANY)),
                new DecisionLogic.ContextEntry("method signature", new DecisionLogic.LiteralExpression("\"max(double,double)\"", FeelType.ANY))),
                null, FeelType.ANY);
        var mapping = "<context>" + CLASS + SIGNATURE + "</context>";

        assertThat(logic(read(knowledge(java("encapsulatedLogic", mapping)), EMPTY)))
                .isEqualTo(new FunctionDefinition(parameters, body, FeelType.ANY, FunctionDefinition.Kind.JAVA));
        assertThat(logic(read(knowledge("<encapsulatedLogic kind=\"FEEL\">" + FORMAL + mapping + "</encapsulatedLogic>"), EMPTY)))
                .as("a function that returns that context").isEqualTo(new FunctionDefinition(parameters, body, FeelType.ANY));
        assertThat(new FunctionDefinition(parameters, body, FeelType.ANY).kind()).isEqualTo(FunctionDefinition.Kind.FEEL);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<context typeRef=\"tMapping\">CLASS SIGNATURE</context>",
        "<context><contextEntry><variable name=\"class\" typeRef=\"string\"/><literalExpression><text>\"a.B\"</text></literalExpression>"
                + "</contextEntry><contextEntry><variable name=\"method signature\"/><literalExpression typeRef=\"string\"><text>\"f()\"</text>"
                + "</literalExpression></contextEntry></context>",
        "<literalExpression><text>{class: \"a.B\", method signature: \"f()\"}</text></literalExpression>"})
    void the_names_may_declare_a_type_or_be_a_context_in_feel(String mapping) {
        var xml = dmn("<itemDefinition name=\"tMapping\"><itemComponent name=\"class\"><typeRef>string</typeRef></itemComponent></itemDefinition>"
                + "<decision id=\"d\" name=\"D\"><list>" + java("functionDefinition", mapping.replace("CLASS", CLASS).replace("SIGNATURE", SIGNATURE))
                + "</list></decision>");

        assertThat(read(xml, EMPTY).decisions()).hasSize(1);
    }

    @Test
    void the_models_a_model_imports_are_read_with_the_same_list() {
        var library = dmn("https://example.com/lib", "<businessKnowledgeModel id=\"max\" name=\"max\"><variable name=\"max\"/>"
                + java("encapsulatedLogic", "<context>" + CLASS + SIGNATURE + "</context>") + "</businessKnowledgeModel>");
        var xml = dmn("<import name=\"lib\" namespace=\"https://example.com/lib\" importType=\"https://www.omg.org/spec/DMN/20230324/MODEL/\"/>"
                + "<decision id=\"d\" name=\"D\"><knowledgeRequirement><requiredKnowledge href=\"https://example.com/lib#max\"/>"
                + "</knowledgeRequirement>" + literal("lib.max(1, 2)") + "</decision>");
        DmnReader.ImportResolver imports = (namespace, uri) -> stream(library);

        var imported = DmnReader.readModel(stream(xml), imports, EMPTY).imports().getFirst().model();
        assertThat(imported.knowledgeModels().getFirst().logic().kind()).isEqualTo(FunctionDefinition.Kind.JAVA);
        var withoutList = stream(xml);
        assertThatExceptionOfType(UnsupportedFeatureException.class).isThrownBy(() -> DmnReader.readModel(withoutList, imports))
                .withMessageContaining("Business knowledge model 'max' defines a function in Java");
    }

    // ---- what stays rejected with a list ----------------------------------------------------------------

    private static final String GIVES_TWO_NAMES = "; a function in Java gives its 'class' and its 'method signature', each as a string literal, "
            + "and nothing else";

    @ParameterizedTest
    @ValueSource(strings = {
        "<context>CLASS</context>",
        "<context>SIGNATURE</context>",
        "<context>CLASS SIGNATURE <contextEntry><variable name=\"more\"/><literalExpression><text>1</text></literalExpression></contextEntry>"
                + "</context>",
        "<context>CLASS SIGNATURE <contextEntry><literalExpression><text>1</text></literalExpression></contextEntry></context>",
        "<context>CLASS <contextEntry><variable name=\"method signature\"/><literalExpression><text>\"max(\" + \"double,double)\"</text>"
                + "</literalExpression></contextEntry></context>",
        "<context>CLASS <contextEntry><variable name=\"method signature\"/><literalExpression><text>a</text></literalExpression></contextEntry>"
                + "</context>",
        "<context>CLASS <contextEntry><variable name=\"method signature\"/></contextEntry></context>",
        "<list><literalExpression><text>\"java.lang.Math\"</text></literalExpression></list>",
        "<literalExpression><text>\"java.lang.Math.max(double,double)\"</text></literalExpression>",
        "<literalExpression><text>1</text></literalExpression>"})
    void names_that_are_not_two_string_literals_are_rejected_with_a_list_too(String mapping) {
        var boxed = decision(java("functionDefinition", mapping.replace("CLASS", CLASS).replace("SIGNATURE", SIGNATURE)));

        assertThatExceptionOfType(UnsupportedFeatureException.class).isThrownBy(() -> read(boxed, MAX))
                .withMessage("Decision 'D': its logic uses an external function (Java or PMML), which Praecepta does not evaluate, by design"
                        + GIVES_TWO_NAMES);
        var inFeel = decision(
                literal("function(a, b) external {java: {class: \"java.lang.\" + \"Math\", method signature: \"max(double,double)\"}}"));
        assertThatExceptionOfType(UnsupportedFeatureException.class).isThrownBy(() -> read(inFeel, MAX))
                .withMessageEndingWith("by design" + GIVES_TWO_NAMES);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PMML", "java", "JAVA", "Groovy"})
    void a_function_of_any_kind_but_feel_and_java_is_rejected_with_a_list_too(String kind) {
        var xml = decision("<functionDefinition kind=\"" + kind + "\"><context>" + CLASS + SIGNATURE + "</context></functionDefinition>");

        for (var functions : new ExternalFunctions[] {null, EMPTY, MAX}) {
            assertThatExceptionOfType(UnsupportedFeatureException.class).isThrownBy(() -> read(xml, functions))
                    .withMessage("Decision 'D' defines a function in %s, an external function, which Praecepta does not evaluate, by design%s", kind,
                            functions == null ? ": it runs no code from outside the model" : "");
        }
        var inFeel = decision(literal("function(x) external {pmml: {document: \"d\", model: \"m\"}}"));
        assertThatExceptionOfType(UnsupportedFeatureException.class).isThrownBy(() -> read(inFeel, MAX));
    }

    @Test
    void the_kind_of_a_rejected_function_does_not_break_a_line_of_the_message() {
        var xml = decision("<functionDefinition kind=\"PMML&#10;ERROR&#x2028;forged\"/>");

        assertThatExceptionOfType(UnsupportedFeatureException.class).isThrownBy(() -> read(xml, null))
                .withMessageStartingWith("Decision 'D' defines a function in PMML\uFFFDERROR\uFFFDforged, an external function, ");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "cell             | > INVOKED | x       | 1       | 0",
            "input expression | -         | INVOKED | 1       | 0",
            "output entry     | -         | x       | INVOKED | 0",
            "default output   | > 1       | x       | 1       | INVOKED"})
    void a_java_function_in_a_decision_tables_own_text_is_rejected_with_a_list_too(String part, String cell, String input, String output,
            String otherwise) {
        var table = """
                <decisionTable hitPolicy="FIRST"><input><inputExpression typeRef="number"><text>%s</text></inputExpression></input>
                <output name="o" typeRef="number"><defaultOutputEntry><text>%s</text></defaultOutputEntry></output>
                <rule><inputEntry><text>%s</text></inputEntry><outputEntry><text>%s</text></outputEntry></rule></decisionTable>"""
                .formatted(input, otherwise, XmlText.escapeText(cell), output);
        var invoked = "(" + FEEL_MAX + ")(1, 2)";
        var input1 = "<inputData id=\"x\" name=\"x\"><variable name=\"x\" typeRef=\"number\"/></inputData>";
        var requirement = "<informationRequirement><requiredInput href=\"#x\"/></informationRequirement>";
        for (var logic : List.of(table, "<context><contextEntry><variable name=\"t\"/>" + table + "</contextEntry></context>")) {
            var plain = dmn(input1 + "<decision id=\"d\" name=\"D\">" + requirement + logic.replace("INVOKED", "2") + "</decision>");
            assertThat(read(plain, MAX).decisions()).as("a table without it").hasSize(1);
            var xml = dmn(input1 + "<decision id=\"d\" name=\"D\">" + requirement + logic.replace("INVOKED", invoked) + "</decision>");
            assertThatExceptionOfType(UnsupportedFeatureException.class).as(part).isThrownBy(() -> read(xml, MAX))
                    .withMessageContaining("an external function (Java or PMML), which Praecepta does not evaluate, by design");
        }
    }

    // ---- writing ----------------------------------------------------------------------------------------

    @ParameterizedTest
    @MethodSource("withAJavaFunction")
    void a_model_that_defines_a_java_function_is_written_and_read_as_it_was(String xml) {
        var model = read(xml, EMPTY);
        var written = DmnWriter.write(model);

        assertThat(read(written, EMPTY)).isEqualTo(model);
        assertThat(read(written, MAX)).isEqualTo(model);
        assertThatExceptionOfType(UnsupportedFeatureException.class).as("it never comes back as a function in FEEL")
                .isThrownBy(() -> read(written, null));
    }

    @Test
    void the_types_of_a_java_function_are_written_with_its_kind() {
        var xml = dmn("""
                <itemDefinition name="tMax"><functionItem outputTypeRef="number"><parameters name="a" typeRef="number"/>
                  <parameters name="b" typeRef="number"/></functionItem></itemDefinition>
                <businessKnowledgeModel id="k" name="K"><variable name="K" typeRef="tMax"/>%s</businessKnowledgeModel>"""
                .formatted(java("encapsulatedLogic", "<context>" + CLASS + SIGNATURE + "</context>")));
        var model = read(xml, EMPTY);
        var written = DmnWriter.write(model);

        assertThat(logic(model).type()).isInstanceOf(FeelType.FunctionOf.class);
        assertThat(written).containsPattern("<encapsulatedLogic[^>]* kind=\"Java\">").contains("<formalParameter name=\"a\" typeRef=\"number\"/>");
        assertThat(read(written, EMPTY).knowledgeModels()).isEqualTo(model.knowledgeModels());
        assertThat(DmnWriter.write(read(knowledge("<encapsulatedLogic>" + FORMAL + literal("a + b") + "</encapsulatedLogic>"), EMPTY)))
                .doesNotContain("kind=");
    }
}
