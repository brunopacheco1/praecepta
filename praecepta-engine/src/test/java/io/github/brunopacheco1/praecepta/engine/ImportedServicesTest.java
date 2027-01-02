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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/**
 * Decision services of imported models (DMN 1.5, 6.3.3 and 6.3.9): their parameters and outputs have the names the
 * service's own model gives them, whatever the import is named and however the model is reached.
 */
class ImportedServicesTest {

    private static final String MODEL = "https://www.omg.org/spec/DMN/20230324/MODEL/";
    private static final String NAMESPACE = "https://example.com/";

    /** A library: services of one output and of two, one with a dot in its name, one of an input decision, and a function. */
    private static final String LIB = model("lib", """
            <inputData id="x" name="x"><variable name="x" typeRef="number"/></inputData>
            <inputData id="y" name="y"><variable name="y" typeRef="number"/></inputData>
            <decision id="twice" name="twice"><variable name="twice" typeRef="number"/>
              <informationRequirement><requiredInput href="#x"/></informationRequirement>
              <literalExpression><text>x * 2</text></literalExpression></decision>
            <decision id="less" name="less"><variable name="less" typeRef="number"/>
              <informationRequirement><requiredInput href="#x"/></informationRequirement>
              <informationRequirement><requiredInput href="#y"/></informationRequirement>
              <literalExpression><text>x - y</text></literalExpression></decision>
            <decision id="next" name="next"><variable name="next" typeRef="number"/>
              <informationRequirement><requiredDecision href="#twice"/></informationRequirement>
              <literalExpression><text>twice + 1</text></literalExpression></decision>
            <decisionService id="Twice" name="Twice"><variable name="Twice"/>
              <outputDecision href="#twice"/><inputData href="#x"/></decisionService>
            <decisionService id="Less" name="Less.v1"><variable name="Less.v1"/>
              <outputDecision href="#less"/><inputData href="#x"/><inputData href="#y"/></decisionService>
            <decisionService id="Multi" name="Multi"><variable name="Multi"/>
              <outputDecision href="#twice"/><outputDecision href="#less"/><inputData href="#x"/><inputData href="#y"/></decisionService>
            <decisionService id="Next" name="Next"><variable name="Next"/>
              <outputDecision href="#next"/><inputDecision href="#twice"/></decisionService>
            <businessKnowledgeModel id="viaTwice" name="Via Twice"><variable name="Via Twice"/>
              <encapsulatedLogic><formalParameter name="p" typeRef="number"/>
                <literalExpression><text>Twice(x: p) + 1</text></literalExpression></encapsulatedLogic>
              <knowledgeRequirement><requiredKnowledge href="#Twice"/></knowledgeRequirement></businessKnowledgeModel>
            """);

    private static String model(String name, String elements) {
        return "<definitions xmlns=\"%s\" id=\"%s\" name=\"%s\" namespace=\"%s%s\">%n%s</definitions>".formatted(MODEL, name, name,
                NAMESPACE, name, elements);
    }

    private static String imported(String importName, String model) {
        return "<import name=\"%s\" namespace=\"%s%s\" importType=\"%s\"/>%n".formatted(importName, NAMESPACE, model, MODEL);
    }

    private static String knowledge(String model, String id) {
        return "<knowledgeRequirement><requiredKnowledge href=\"%s%s#%s\"/></knowledgeRequirement>".formatted(NAMESPACE, model, id);
    }

    /** A decision that requires the knowledge given, and the input data {@code n}. */
    private static String decision(String name, String requirements, String logic) {
        return """
                <decision id="%s" name="%s"><variable name="%s"/>
                  <informationRequirement><requiredInput href="#n"/></informationRequirement>%s%s</decision>
                """.formatted(name, name, name, requirements, logic);
    }

    private static String literal(String text) {
        return "<literalExpression><text>" + text + "</text></literalExpression>";
    }

    /** A boxed invocation of a function, its arguments each a parameter's name and an expression. */
    private static String boxed(String function, String... arguments) {
        var bindings = new StringBuilder();
        for (int i = 0; i + 1 < arguments.length; i += 2) {
            bindings.append("<binding><parameter name=\"%s\"/>%s</binding>".formatted(arguments[i], literal(arguments[i + 1])));
        }
        return "<invocation>" + literal(function) + bindings + "</invocation>";
    }

    private static final String N = "<inputData id=\"n\" name=\"n\"><variable name=\"n\" typeRef=\"number\"/></inputData>";

    /** The graph of a model, read with the models given by name. */
    private static DecisionGraph graph(String main, Map<String, String> others) {
        var byNamespace = new HashMap<String, String>();
        others.forEach((name, text) -> byNamespace.put(NAMESPACE + name, text));
        var model = DmnReader.readModel(stream(main), (namespace, location) -> stream(byNamespace.get(namespace)));
        return DecisionGraph.builder().model(model).logValidationReport(false).build();
    }

    private static ByteArrayInputStream stream(String xml) {
        return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
    }

    private static BigDecimal number(long value) {
        return BigDecimal.valueOf(value);
    }

    @ParameterizedTest(name = "import named ''{0}''")
    @ValueSource(strings = {"Lib", "", "my.lib", "Lib two"})
    void an_imported_service_is_invoked_by_its_own_parameter_names_however_the_import_is_named(String importName) {
        var prefix = importName.isEmpty() ? "" : importName + ".";
        var calls = new StringBuilder(imported(importName, "lib")).append(N);
        calls.append(decision("Positional", knowledge("lib", "Twice"), literal(prefix + "Twice(n)")));
        calls.append(decision("Named", knowledge("lib", "Twice"), literal(prefix + "Twice(x: n)")));
        calls.append(decision("Boxed", knowledge("lib", "Twice"), boxed(prefix + "Twice", "x", "n")));
        calls.append(decision("Dotted", knowledge("lib", "Less"), literal(prefix + "Less.v1(y: 1, x: n)")));
        calls.append(decision("Dotted boxed", knowledge("lib", "Less"), boxed(prefix + "Less.v1", "y", "1", "x", "n")));
        calls.append(decision("Input decision", knowledge("lib", "Next"), literal(prefix + "Next(twice: n)")));
        calls.append(decision("Path", knowledge("lib", "Multi"), literal(prefix + "Multi(n, 1).twice")));
        calls.append(decision("Several", knowledge("lib", "Multi"), literal(prefix + "Multi(y: 1, x: n)")));
        calls.append(decision("Via knowledge", knowledge("lib", "viaTwice"), literal(prefix + "Via Twice(p: n)")));
        var graph = graph(model("main", calls.toString()), Map.of("lib", LIB));
        var inputs = Map.of("n", 3);

        assertThat(graph.validationReport().issues()).as("no value is always null").isEmpty();
        assertThat(graph.evaluate("Positional", inputs)).isEqualTo(number(6));
        assertThat(graph.evaluate("Named", inputs)).isEqualTo(number(6));
        assertThat(graph.evaluate("Boxed", inputs)).isEqualTo(number(6));
        assertThat(graph.evaluate("Dotted", inputs)).isEqualTo(number(2));
        assertThat(graph.evaluate("Dotted boxed", inputs)).isEqualTo(number(2));
        assertThat(graph.evaluate("Input decision", inputs)).isEqualTo(number(4));
        assertThat(graph.evaluate("Path", inputs)).isEqualTo(number(6));
        assertThat(graph.evaluate("Several", inputs)).isEqualTo(Map.of("twice", number(6), "less", number(2)));
        assertThat(graph.evaluate("Via knowledge", inputs)).as("the library's own call, by name, of its own service").isEqualTo(number(7));
        assertThat(graph.type("Several")).as("the components have the service's names too")
                .isEqualTo(new FeelType.Context(Map.of("twice", FeelType.of(ColumnType.NUMBER), "less", FeelType.of(ColumnType.NUMBER))));
    }

    @ParameterizedTest(name = "import named ''{0}''")
    @CsvSource(value = {"Lib,Lib.", "'',''", "my.lib,my.lib."})
    void an_imported_service_invoked_from_outside_takes_and_gives_its_own_names(String importName, String prefix) {
        var graph = graph(model("main", imported(importName, "lib") + N), Map.of("lib", LIB));

        assertThat(graph.decisionServices()).contains(prefix + "Twice", prefix + "Less.v1", prefix + "Multi", prefix + "Next");
        assertThat(graph.evaluateService(prefix + "Twice", Map.of("x", 3)).value()).isEqualTo(Map.of("twice", number(6)));
        assertThat(graph.evaluateService(prefix + "Less.v1", Map.of("x", 3, "y", 1)).value()).isEqualTo(Map.of("less", number(2)));
        assertThat(graph.evaluateService(prefix + "Multi", Map.of("x", 3, "y", 1)).value())
                .isEqualTo(Map.of("twice", number(6), "less", number(2)));
        assertThat(graph.evaluateService(prefix + "Next", Map.of("twice", 3)).value()).isEqualTo(Map.of("next", number(4)));
        assertThat(graph.invokeKnowledgeModel(prefix + "Via Twice", Map.of("p", 3)).value()).isEqualTo(number(7));
    }

    /**
     * A service of a model between the two: it takes the library's input data and decision, and gives a decision of the
     * library and one of its own, each by the name its own model reads them by, though the root reaches the library first
     * under another name.
     */
    private static final String MIDDLE = model("middle", imported("inner", "lib") + """
            <decision id="both" name="both">
              <informationRequirement><requiredInput href="https://example.com/lib#x"/></informationRequirement>
              <informationRequirement><requiredDecision href="https://example.com/lib#less"/></informationRequirement>
              <literalExpression><text>inner.x + inner.less</text></literalExpression></decision>
            <decisionService id="Both" name="Both"><variable name="Both"/><outputDecision href="#both"/>
              <inputDecision href="https://example.com/lib#less"/><inputData href="https://example.com/lib#x"/></decisionService>
            <decisionService id="Mixed" name="Mixed"><variable name="Mixed"/><outputDecision href="https://example.com/lib#twice"/>
              <outputDecision href="#both"/><inputDecision href="https://example.com/lib#less"/>
              <inputData href="https://example.com/lib#x"/></decisionService>
            """);

    @ParameterizedTest(name = "the library first as ''{0}''")
    @ValueSource(strings = {"aa", "", "a.b"})
    void a_service_that_takes_and_gives_elements_of_a_further_import_names_them_as_its_own_model_does(String first) {
        var main = model("main", imported(first, "lib") + imported("mid", "middle") + N
                + decision("Positional", knowledge("middle", "Both"), literal("mid.Both(n, 1)"))
                + decision("Boxed", knowledge("middle", "Both"), boxed("mid.Both", "inner.x", "n", "inner.less", "1"))
                + decision("Mixed", knowledge("middle", "Mixed"), boxed("mid.Mixed", "inner.x", "n", "inner.less", "1")));
        var graph = graph(main, Map.of("lib", LIB, "middle", MIDDLE));
        var inputs = Map.of("n", 3);

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.evaluate("Positional", inputs)).isEqualTo(number(4));
        assertThat(graph.evaluate("Boxed", inputs)).isEqualTo(number(4));
        var mixed = Map.of("inner.twice", number(6), "both", number(4));
        assertThat(graph.evaluate("Mixed", inputs)).isEqualTo(mixed);
        assertThat(graph.evaluateService("mid.Mixed", Map.of("inner.x", 3, "inner.less", 1)).value()).isEqualTo(mixed);
        assertThat(graph.nameOf(NAMESPACE + "lib", "x")).as("the graph's own name is another").isEqualTo(first.isEmpty() ? "x" : first + ".x");
    }

    @Test
    void a_library_imported_under_two_names_has_one_service_which_either_name_invokes_by_the_same_parameters() {
        var main = model("main", imported("one", "lib") + imported("two", "lib") + N
                + decision("Sum", knowledge("lib", "Twice"), literal("one.Twice(x: n) + two.Twice(x: 1)")));
        var graph = graph(main, Map.of("lib", LIB));

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.evaluate("Sum", Map.of("n", 3))).isEqualTo(number(8));
    }

    /** A service that lists a decision its model does not have is reported, and the names of its other outputs stay theirs. */
    @Test
    void a_service_with_an_output_its_model_does_not_have_is_reported() {
        var multi = "<variable name=\"Multi\"/>";
        var lib = LIB.replace(multi, multi + "<outputDecision href=\"#gone\"/>");
        var main = model("main", imported("Lib", "lib") + N + decision("Path", knowledge("lib", "Multi"), literal("Lib.Multi(n, 1).less"))
                + decision("Named", knowledge("lib", "Twice"), literal("Lib.Twice(x: n)")));
        var graph = graph(main, Map.of("lib", lib));

        assertThat(graph.validationReport().issues()).extracting(ValidationReport.Issue::kind)
                .isEqualTo(List.of(ValidationReport.Kind.MISSING_REQUIREMENT));
        assertThat(graph.canEvaluate("Path")).isFalse();
        assertThat(graph.evaluate("Named", Map.of("n", 3))).isEqualTo(number(6));
    }

    /** What the upgrade note of 0.18.0 says of a positional call of several outputs: its value has the service's own names. */
    @Test
    void the_value_of_a_positional_call_of_several_outputs_has_the_services_own_names() {
        var main = model("main", imported("Lib", "lib") + N
                + decision("All", knowledge("lib", "Multi"), literal("Lib.Multi(n, 1)"))
                + decision("Old entry", knowledge("lib", "Multi"), literal("get value(Lib.Multi(n, 1), \"Lib.twice\")")));
        var graph = graph(main, Map.of("lib", LIB));

        assertThat(graph.validationReport().issues()).as("the type of get value is known from its value only").isEmpty();
        assertThat(graph.evaluate("All", Map.of("n", 3))).isEqualTo(Map.of("twice", number(6), "less", number(2)));
        assertThat(graph.evaluate("Old entry", Map.of("n", 3))).isNull();
    }
}
