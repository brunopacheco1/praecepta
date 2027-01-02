/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;

/**
 * Files with tables that need their model, tables that do not, and functions in Java: which decision goes through which graph
 * (docs/INTEGRATIONS.md, "Alone, or through a graph"), and where a function that is not on the list is reported, once.
 */
class JavaFunctionsOfTablesTest {

    private static final String INPUTS = """
            <itemDefinition name="tCustomer"><itemComponent name="age"><typeRef>number</typeRef></itemComponent></itemDefinition>
            <inputData id="c" name="customer"><variable name="customer" typeRef="tCustomer"/></inputData>
            <inputData id="a" name="amount"><variable name="amount" typeRef="number"/></inputData>
            """;

    /** Two tables that need their model, as their FEEL reads a component, and one that does not. */
    private static final String ADULT = table("Adult", "c", "boolean", "customer.age &gt; 17", "true");
    private static final String SENIOR = table("Senior", "c", "boolean", "customer.age &gt; 64", "true");
    private static final String LARGE = table("Large", "a", "number", "amount", "&gt; 100");

    private static final String FUNCTION = "java.lang.Math.abs(double)";

    private static final String ABS = """
            <businessKnowledgeModel id="abs" name="Abs"><encapsulatedLogic kind="Java"><formalParameter name="x" typeRef="number"/><context>
              <contextEntry><variable name="class"/><literalExpression><text>"java.lang.Math"</text></literalExpression></contextEntry>
              <contextEntry><variable name="method signature"/><literalExpression><text>"abs(double)"</text></literalExpression></contextEntry>
            </context></encapsulatedLogic></businessKnowledgeModel>
            """;

    private static final String SIZE = """
            <decision id="size" name="Size"><variable name="Size" typeRef="number"/>
              <informationRequirement><requiredInput href="#a"/></informationRequirement>
              <knowledgeRequirement><requiredKnowledge href="#abs"/></knowledgeRequirement>
              <literalExpression><text>Abs(amount)</text></literalExpression></decision>
            """;

    private static final String UNLISTED = "business knowledge model 'Abs' defines the Java function " + FUNCTION + " with 1 parameter(s), which "
            + "the application has not listed";
    private static final String UNUSED = "WARNING " + UNLISTED + "; no decision needs it";

    private static final ExternalFunctions NONE = ExternalFunctions.builder().build();
    private static final ExternalFunctions LISTED = ExternalFunctions.builder().add(FUNCTION, arguments -> Math.abs((double) arguments[0])).build();

    private static final Map<String, String> YES = Map.of("o", "yes");
    private static final Map<String, String> NO = Map.of("o", "no");

    private final List<String> infos = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();

    private static String table(String name, String required, String type, String column, String cell) {
        return """
                <decision id="d%s" name="%1$s"><informationRequirement><requiredInput href="#%s"/></informationRequirement>
                  <decisionTable hitPolicy="FIRST">
                    <input><inputExpression typeRef="%s"><text>%s</text></inputExpression></input><output name="o" typeRef="string"/>
                    <rule><inputEntry><text>%s</text></inputEntry><outputEntry><text>"yes"</text></outputEntry></rule>
                    <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"no"</text></outputEntry></rule>
                  </decisionTable></decision>
                """.formatted(name, required, type, column, cell);
    }

    private static TableSource file(String name, String... elements) {
        return TableSource.of(name + ".dmn", """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="d" name="%s" namespace="urn:%1$s">%s</definitions>"""
                .formatted(name, String.join("", elements)).getBytes(StandardCharsets.UTF_8));
    }

    private Decisions load(String failOn, ExternalFunctions functions, TableSource... files) {
        infos.clear();
        warnings.clear();
        return new DecisionsLoader("praecepta", null, failOn).declared(List.of(files), List.of()).externalFunctions(functions)
                .load(location -> List.of(), new DecisionsLoader.Log() {
                    @Override
                    public void info(String message) {
                        infos.add(message);
                    }

                    @Override
                    public void warn(String message) {
                        warnings.add(message);
                    }
                });
    }

    private static void evaluatesEveryTable(Decisions decisions) {
        assertThat(decisions.evaluate("Adult", Map.of("customer.age", "20"))).containsExactly(YES);
        assertThat(decisions.evaluate("Adult", Map.of("customer.age", "7"))).containsExactly(NO);
        assertThat(decisions.evaluate("Large", Map.of("amount", "200"))).containsExactly(YES);
    }

    /** No table needs the function, so the file is no graph as a whole: each table is evaluated as it would be without it. */
    @Test
    void a_listed_function_that_no_table_needs_leaves_each_table_to_itself() {
        var decisions = load("WARNING", LISTED, file("m", INPUTS, ABS, ADULT, SENIOR, LARGE));

        evaluatesEveryTable(decisions);
        assertThat(decisions.models()).extracting(model -> model.graph().decisions()).containsExactly(List.of("Adult"), List.of("Senior"));
        assertThat(decisions.get("Large").model()).isNull();
        assertThat(decisions.engine("Large").evaluate(Map.of("amount", "200"))).containsExactly(YES);
        assertThat(warnings).isEmpty();
    }

    /** The function is one of the file, and not of a table: it is logged once, in the report of one graph, and fails once. */
    @Test
    void an_unlisted_function_that_no_table_needs_is_reported_once_for_the_file() {
        var file = file("m", INPUTS, ABS, ADULT, SENIOR, LARGE);
        var decisions = load("ERROR", NONE, file);

        evaluatesEveryTable(decisions);
        assertThat(warnings).containsExactly("Decision model m: " + UNUSED);
        assertThat(decisions.models()).extracting(model -> model.report().toString()).containsExactly(UNUSED, "no issues");
        assertThat(decisions.all()).allSatisfy(decision -> assertThat(decision.report().issues()).isEmpty());

        assertThat(problems("WARNING", file)).singleElement().asString()
                .isEqualTo(("m.dmn: decision model 'm' has validation issues at WARNING or above:%n  " + UNUSED
                        + "%n  To let models call a Java function, add it to praecepta.external-functions."
                        + "%n  The file is checked as a decision requirements graph, and not only as its decision tables, because of "
                        + "praecepta.external-functions; with praecepta.fail-on NONE, what can be evaluated is loaded.").formatted());
    }

    private List<String> problems(String failOn, TableSource... files) {
        return catchThrowableOfType(DecisionsException.class, () -> load(failOn, NONE, files)).problems();
    }

    /** What a graph of one table reports itself, and the function, are one problem: both are of the file's model. */
    @Test
    void an_unlisted_function_comes_with_what_the_graph_of_a_table_reports() {
        var untyped = INPUTS.replace(" typeRef=\"tCustomer\"", "");
        load("ERROR", NONE, file("m", untyped, ABS, ADULT));
        assertThat(warnings).hasSize(2).anySatisfy(line -> assertThat(line).contains("declares no type"))
                .last().isEqualTo("Decision model m: " + UNUSED);
        assertThat(problems("WARNING", file("m", untyped, ABS, ADULT))).singleElement().asString().contains("declares no type", UNUSED);
    }

    /** Nor is it reported for each table where it is of a library, which the graph of each table would import. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void an_unlisted_function_of_an_imported_library_is_reported_once_for_the_file(boolean logs) {
        var imports = "<import name=\"lib\" namespace=\"urn:lib\" importType=\"https://www.omg.org/spec/DMN/20230324/MODEL/\"/>";
        var files = new TableSource[] {file("lib", ABS), file("m", imports, INPUTS, ADULT, SENIOR, LARGE)};
        var unused = "Decision model m: " + UNUSED.replace("'Abs'", "'lib.Abs'");

        evaluatesEveryTable(load("ERROR", NONE, files));
        assertThat(warnings).containsExactly(unused);

        warnings.clear();
        var decisions = Decisions.load(Arrays.asList(files), Severity.ERROR, NONE,
                new Decisions.Reporting(logs, infos::add, warnings::add, "the list", "the list", "none"));
        assertThat(warnings).as("without a loader, which logs the reports of the graphs").isEqualTo(logs ? List.of(unused) : List.of());
        assertThat(decisions.models().stream().flatMap(model -> model.report().issues().stream()).map(Issue::kind))
                .containsExactly(Kind.UNUSED_EXTERNAL_FUNCTION);
    }

    /** Where every table is evaluated alone, no graph has a report to name the function in. */
    @Test
    void an_unlisted_function_of_tables_evaluated_alone_is_logged() {
        var decisions = load("ERROR", NONE, file("m", INPUTS, ABS, LARGE));
        assertThat(decisions.models()).isEmpty();
        assertThat(warnings).containsExactly("Decision model m: " + UNUSED);
    }

    /** What is logged of a table of a whole graph that reads {@code customer.age}, whose engine evaluates it alone. */
    private static String engineOf(String decision) {
        return decision + ": WARNING decision '" + decision + "': its engine evaluates the table alone and takes 'customer' as a boolean, which "
                + "the model does not declare so; evaluate the decision by its name, with Decisions.evaluate, from the model's input data";
    }

    /** A decision that needs the function makes the file one graph, of all its tables. */
    @Test
    void a_decision_that_calls_a_listed_function_makes_the_file_one_graph() {
        var decisions = load("ERROR", LISTED, file("m", INPUTS, ABS, SIZE, ADULT, SENIOR, LARGE));

        evaluatesEveryTable(decisions);
        assertThat(decisions.evaluate("Size", Map.of("amount", "-3"))).containsExactly(Map.of("Size", "3"));
        assertThat(decisions.models()).singleElement().satisfies(model -> assertThat(model.graph().decisions()).hasSize(4));
        assertThat(warnings).containsExactly(engineOf("Adult"), engineOf("Senior"));
    }

    @Test
    void a_decision_that_calls_an_unlisted_function_fails_and_leaves_the_tables_to_be_evaluated() {
        var file = file("m", INPUTS, ABS, SIZE, ADULT, SENIOR, LARGE);
        assertThat(problems("ERROR", file)).singleElement().asString().contains("ERROR " + UNLISTED, "add it to praecepta.external-functions.",
                "with praecepta.fail-on NONE, what can be evaluated is loaded");

        var decisions = load("NONE", NONE, file);
        evaluatesEveryTable(decisions);
        assertThat(warnings).containsExactly("Decision model m: ERROR " + UNLISTED, engineOf("Adult"), engineOf("Senior"));
        var input = Map.of("amount", "-3");
        assertThatExceptionOfType(InvalidDecisionTableException.class).isThrownBy(() -> decisions.evaluate("Size", input))
                .withMessageContaining("which the application has not listed");
    }

    /** Without a list, the file is no model that Praecepta evaluates, and every table is read alone, as before. */
    @Test
    void without_a_list_every_table_of_the_file_is_read_alone() {
        for (var elements : List.of(new String[] {INPUTS, ABS, ADULT, LARGE}, new String[] {INPUTS, ABS, SIZE, ADULT, LARGE})) {
            var decisions = load("ERROR", null, file("m", elements));
            assertThat(decisions.models()).isEmpty();
            assertThat(decisions.names()).containsExactly("Adult", "Large");
            assertThat(infos).last().asString().contains("its decision tables are loaded alone")
                    .endsWith("To let models call a Java function, add it to praecepta.external-functions");
            assertThat(warnings).singleElement().asString().startsWith("Adult: WARNING input expression 'customer.age > 17' is null in part");
        }
    }

    /** A table that its model refuses is evaluated alone with a list too, and the function of its file is still reported. */
    @Test
    void a_table_that_its_model_refuses_is_evaluated_alone_beside_the_function() {
        var refused = ADULT.replace("&gt; 17", "&gt; limit");
        var decisions = load("ERROR", NONE, file("m", INPUTS, ABS, refused, SENIOR));
        assertThat(decisions.get("Adult").report().issues()).extracting(Issue::kind).contains(Kind.NEEDS_MODEL);
        assertThat(decisions.models()).singleElement().satisfies(model -> assertThat(model.report()).hasToString(UNUSED));
        assertThat(Stream.of(warnings).flatMap(List::stream).filter(line -> line.contains("the Java function"))).hasSize(1);
    }
}
