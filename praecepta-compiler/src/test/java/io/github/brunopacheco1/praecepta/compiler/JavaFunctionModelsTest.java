/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.brunopacheco1.praecepta.engine.exceptions.UnsupportedFeatureException;

/** Models that define functions in Java, compiled without a list of the functions models may call, and with one. */
class JavaFunctionModelsTest {

    private static final String PACKAGE = "com.acme.functions";

    private static final String JAVA = "{java: {class: \"java.lang.Math\", method signature: \"abs(double)\"}}";

    /** A decision that calls a function in Java, for the slot of {@link #model}. */
    private static final String RATE = """
              <decision id="rate" name="Rate"><variable name="Rate" typeRef="number"/>
                <informationRequirement><requiredInput href="#age"/></informationRequirement>
                <literalExpression><text>{abs: function(x) external %s, result: abs(Age)}.result</text></literalExpression>
              </decision>
            """.formatted(JAVA);

    /** A business knowledge model that is a function in Java, for the slot of {@link #model}. */
    private static final String ABS = """
              <businessKnowledgeModel id="abs" name="Abs"><encapsulatedLogic kind="Java">
                <formalParameter name="x" typeRef="number"/>
                <context>
                  <contextEntry><variable name="class"/><literalExpression><text>"java.lang.Math"</text></literalExpression></contextEntry>
                  <contextEntry><variable name="method signature"/><literalExpression><text>"abs(double)"</text></literalExpression></contextEntry>
                </context>
              </encapsulatedLogic></businessKnowledgeModel>
            """;

    private static final String TIER = """
              <decision id="tier" name="Tier"><variable name="Tier" typeRef="string"/>
                <informationRequirement><requiredInput href="#age"/></informationRequirement>
                <decisionTable hitPolicy="FIRST">
                  <input><inputExpression typeRef="number"><text>Age</text></inputExpression></input>
                  <output name="tier" typeRef="string"/>
                  <rule><inputEntry><text>&gt;= 65</text></inputEntry><outputEntry><text>"senior"</text></outputEntry></rule>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"any"</text></outputEntry></rule>
                </decisionTable>
              </decision>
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

    @TempDir
    private Path directory;

    private final List<String> lines = new ArrayList<>();

    /** A model of an input data {@code Age} and these elements. */
    private Path model(String file, String... elements) throws IOException {
        return Files.writeString(directory.resolve(file), """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="d" name="Rated" namespace="n">
                  <inputData id="age" name="Age"><variable name="Age" typeRef="number"/></inputData>
                %s</definitions>
                """.formatted(String.join("", elements)));
    }

    private CompilerOptions options() {
        return CompilerOptions.of(PACKAGE, "praecepta-maven-plugin").withSettingNames(CompilerOptions.XML_ELEMENTS).withLog(lines::add);
    }

    // ---- without a list ---------------------------------------------------------------------------

    @Test
    void without_a_list_a_file_s_table_is_compiled_alone_and_the_line_logged_is_as_before() throws IOException {
        var file = model("rated.dmn", RATE, TIER);
        var compiled = TableCompiler.compile(TableDefinition.dmn(file), options());
        assertThat(compiled.classNames()).containsExactly("Tier", "TierInput", "TierOutput", "TierDecisions");
        assertThat(lines).containsExactly(file + ": its decision table is compiled alone, without its decision requirements graph, which uses "
                + "what Praecepta does not evaluate: " + IN_FEEL);

        lines.clear();
        file = model("unused.dmn", ABS, TIER);
        compiled = TableCompiler.compile(TableDefinition.dmn(file), options());
        assertThat(compiled.className()).isEqualTo("Tier");
        assertThat(compiled.report().issues()).isEmpty();
        assertThat(lines).containsExactly(file + ": its decision table is compiled alone, without its decision requirements graph, which uses "
                + "what Praecepta does not evaluate: " + BOXED);
    }

    @Test
    void without_a_list_a_file_without_a_table_is_rejected_as_before() throws IOException {
        var rate = TableDefinition.dmn(model("rate.dmn", RATE));
        assertThatIllegalArgumentException().isThrownBy(() -> TableCompiler.compile(rate, options()))
                .withMessage(IN_FEEL).withCauseInstanceOf(UnsupportedFeatureException.class);
        var abs = TableDefinition.dmn(model("abs.dmn", ABS, RATE));
        assertThatIllegalArgumentException().isThrownBy(() -> TableCompiler.compile(abs, options()))
                .withMessage(BOXED).withCauseInstanceOf(UnsupportedFeatureException.class);
        assertThat(lines).isEmpty();
    }

    @Test
    void without_a_list_a_graph_with_an_issue_fails_as_before() throws IOException {
        var wrong = TableDefinition.dmn(model("wrong.dmn", TIER, WRONG));
        assertThatIllegalArgumentException().isThrownBy(() -> TableCompiler.compile(wrong, options()))
                .withMessage("Decision model 'Rated' has 1 validation issue(s) at ERROR or above:%n%s".formatted(WRONG_ISSUE));
        assertThat(lines).isEmpty();
    }
}
