/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** Files that define functions in Java, loaded without a list of the functions models may call, and with one. */
class JavaFunctionsTest {

    /** A decision that calls a function in Java. */
    private static final String RATE = """
              <decision id="rate" name="Rate"><variable name="Rate" typeRef="number"/>
                <informationRequirement><requiredInput href="#age"/></informationRequirement>
                <literalExpression><text>{abs: function(x) external {java: {class: "java.lang.Math", method signature: "abs(double)"}},
                  result: abs(Age)}.result</text></literalExpression>
              </decision>
            """;

    /** A business knowledge model that is a function in Java. */
    private static final String ABS = """
              <businessKnowledgeModel id="abs" name="Abs"><encapsulatedLogic kind="Java">
                <formalParameter name="x" typeRef="number"/>
                <context>
                  <contextEntry><variable name="class"/><literalExpression><text>"java.lang.Math"</text></literalExpression></contextEntry>
                  <contextEntry><variable name="method signature"/><literalExpression><text>"abs(double)"</text></literalExpression></contextEntry>
                </context>
              </encapsulatedLogic></businessKnowledgeModel>
            """;

    /** Why a model that defines a function in Java, in FEEL or as a business knowledge model, is rejected without a list. */
    private static final String IN_FEEL = "Decision 'Rate': its literal expression uses an external function (Java or PMML), which Praecepta "
            + "does not evaluate, by design";
    private static final String BOXED = "Business knowledge model 'Abs' defines a function in Java, an external function, which Praecepta "
            + "does not evaluate, by design, unless the application lists it: the application has listed no Java functions";

    /** A decision that is wrong in another way: what it reads is not one of its requirements. */
    private static final String WRONG = """
              <decision id="wrong" name="Wrong"><literalExpression><text>Nope + 1</text></literalExpression></decision>
            """;

    private static final String WRONG_ISSUE = "ERROR decision 'Wrong' reads 'Nope', which none of its information requirements provides "
            + "(DMN 1.5, 7.3.4)";

    private final List<String> infos = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();

    private final DecisionsLoader.Log log = new DecisionsLoader.Log() {
        @Override
        public void info(String message) {
            infos.add(message);
        }

        @Override
        public void warn(String message) {
            warnings.add(message);
        }
    };

    /** A decision table, whose one rule takes any {@code Age}. */
    private static String table(String name) {
        return """
                  <decision id="table" name="%s"><variable name="%1$s" typeRef="string"/>
                    <informationRequirement><requiredInput href="#age"/></informationRequirement>
                    <decisionTable hitPolicy="FIRST">
                      <input><inputExpression typeRef="number"><text>Age</text></inputExpression></input>
                      <output name="out" typeRef="string"/>
                      <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"any"</text></outputEntry></rule>
                    </decisionTable>
                  </decision>
                """.formatted(name);
    }

    /** A file of a model with an input data {@code Age} and these elements. */
    private static TableSource file(String name, String... elements) {
        return TableSource.of(name + ".dmn", """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="d" name="%s" namespace="https://example.com/%1$s">
                  <inputData id="age" name="Age"><variable name="Age" typeRef="number"/></inputData>
                %s</definitions>
                """.formatted(name, String.join("", elements)).getBytes(StandardCharsets.UTF_8));
    }

    private static DecisionsLoader loader(String failOn, TableSource... files) {
        return new DecisionsLoader("praecepta", null, failOn).declared(List.of(files), List.of());
    }

    private Decisions load(DecisionsLoader loader) {
        infos.clear();
        warnings.clear();
        return loader.load(location -> List.of(), log);
    }

    // ---- without a list ---------------------------------------------------------------------------

    @Test
    void without_a_list_files_load_and_are_logged_as_before() {
        var decisions = load(loader("WARNING", file("good", table("Good")), file("rated", RATE, table("Tier")), file("unused", ABS, table("Other"))));
        assertThat(decisions.names()).containsExactly("Good", "Other", "Tier");
        assertThat(decisions.models()).isEmpty();
        assertThat(decisions.evaluate("Tier", Map.of("Age", "3"))).containsExactly(Map.of("out", "any"));
        assertThat(infos).containsExactly("Loaded 3 decision(s) from 3 DMN file(s): Good, Other, Tier",
                "rated.dmn: its decision tables are loaded alone, without its decision requirements graph, which uses what Praecepta does "
                        + "not evaluate: " + IN_FEEL,
                "unused.dmn: its decision tables are loaded alone, without its decision requirements graph, which uses what Praecepta does "
                        + "not evaluate: " + BOXED);
        assertThat(warnings).isEmpty();
    }

    @Test
    void without_a_list_a_file_without_a_table_is_rejected_as_before() {
        var loader = loader("NONE", file("rate", RATE), file("abs", ABS, RATE));
        assertThatExceptionOfType(DecisionsException.class).isThrownBy(() -> load(loader))
                .satisfies(e -> assertThat(e.problems()).containsExactly("abs.dmn: " + BOXED, "rate.dmn: " + IN_FEEL));
    }

    @Test
    void without_a_list_a_graph_with_an_issue_fails_as_before() {
        var loader = loader("ERROR", file("wrong", WRONG, table("Tier")));
        assertThatExceptionOfType(DecisionsException.class).isThrownBy(() -> load(loader))
                .satisfies(e -> assertThat(e.problems()).containsExactly(
                        "wrong.dmn: decision model 'wrong' has validation issues at ERROR or above:%n  %s".formatted(WRONG_ISSUE)));
    }
}
