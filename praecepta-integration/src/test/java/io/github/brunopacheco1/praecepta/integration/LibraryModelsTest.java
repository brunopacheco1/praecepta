/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.integration;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;

/**
 * Models without decisions, loaded with the models that import them (DMN 1.5, 6.3.3): a library of business knowledge
 * models, decision services or types gives no decision of its own, and is no problem where a model with decisions uses it.
 */
class LibraryModelsTest {

    private static final String MODEL = "https://www.omg.org/spec/DMN/20230324/MODEL/";

    /** A source of a model of that name, whose namespace is {@code https://example.com/<name>}. */
    private static TableSource source(String name, String elements) {
        return TableSource.of(name + ".dmn", "<definitions xmlns=\"%s\" id=\"%s\" name=\"%s\" namespace=\"https://example.com/%s\">%s</definitions>"
                .formatted(MODEL, name, name, name, elements).getBytes(StandardCharsets.UTF_8));
    }

    private static String importing(String model) {
        return "<import name=\"%s\" namespace=\"https://example.com/%s\" importType=\"%s\"/>".formatted(model, model, MODEL);
    }

    private static final String N = "<inputData id=\"n\" name=\"n\"><variable name=\"n\" typeRef=\"number\"/></inputData>";

    /** A library of one function, {@code twice(x)}. */
    private static final TableSource LIB = source("lib", """
            <businessKnowledgeModel id="twice" name="twice"><variable name="twice"/><encapsulatedLogic>
              <formalParameter name="x" typeRef="number"/><literalExpression><text>x * 2</text></literalExpression>
            </encapsulatedLogic></businessKnowledgeModel>""");

    /** A decision that invokes a function of a model it imports. */
    private static String calling(String model, String function) {
        return importing(model) + N + """
                <decision id="d" name="Answer"><variable name="Answer" typeRef="number"/>
                  <informationRequirement><requiredInput href="#n"/></informationRequirement>
                  <knowledgeRequirement><requiredKnowledge href="https://example.com/%s#%s"/></knowledgeRequirement>
                  <literalExpression><text>%s.%s(x: n)</text></literalExpression></decision>
                """.formatted(model, function, model, function);
    }

    private static final TableSource MAIN = source("main", calling("lib", "twice"));

    private static List<String> problems(TableSource... sources) {
        var problems = new ArrayList<String>();
        var all = List.of(sources);
        Assertions.assertThatThrownBy(() -> Decisions.load(all, Severity.ERROR))
                .isInstanceOfSatisfying(DecisionsException.class, e -> problems.addAll(e.problems()));
        return problems;
    }

    private static final String UNUSED = ".dmn: no decision table, and no model with decisions that is loaded with it imports it";

    @Test
    void a_library_loads_with_the_model_that_imports_it_in_either_order() {
        for (var sources : List.of(List.of(MAIN, LIB), List.of(LIB, MAIN))) {
            var decisions = Decisions.load(sources, Severity.ERROR);

            Assertions.assertThat(decisions.names()).containsExactly("Answer");
            Assertions.assertThat(decisions.evaluate("Answer", Map.of("n", "4"))).containsExactly(Map.of("Answer", "8"));
            Assertions.assertThat(decisions.models()).extracting(GraphModel::name).as("the library has no decision to show").containsExactly("main");
        }
    }

    @Test
    void a_library_that_no_model_with_decisions_imports_is_a_problem() {
        Assertions.assertThat(problems(LIB)).containsExactly("lib" + UNUSED);
        var other = source("other", "<decision id=\"o\" name=\"One\"><literalExpression><text>1</text></literalExpression></decision>");
        Assertions.assertThat(problems(other, LIB)).containsExactly("lib" + UNUSED);

        var one = source("one", importing("two") + N);
        var two = source("two", importing("one") + N);
        Assertions.assertThat(problems(one, two, other)).as("two that import each other only").containsExactly("one" + UNUSED, "two" + UNUSED);
    }

    /** The decision invokes a service of a model that holds nothing else, which evaluates a decision of one it imports in turn. */
    @Test
    void a_model_of_services_and_one_of_types_load_with_the_model_that_reaches_them() {
        var types = source("types", "<itemDefinition name=\"tAmount\"><typeRef>number</typeRef></itemDefinition>");
        var base = source("base", importing("types") + """
                <inputData id="x" name="x"><variable name="x" typeRef="types.tAmount"/></inputData>
                <decision id="thrice" name="thrice"><variable name="thrice" typeRef="types.tAmount"/>
                  <informationRequirement><requiredInput href="#x"/></informationRequirement>
                  <literalExpression><text>x * 3</text></literalExpression></decision>""");
        var services = source("services", importing("base") + """
                <decisionService id="triple" name="triple"><variable name="triple"/><outputDecision href="https://example.com/base#thrice"/>
                  <inputData href="https://example.com/base#x"/></decisionService>""");
        var main = source("main", calling("services", "triple").replace("(x: n)", "(n)"));

        var decisions = Decisions.load(List.of(types, services, base, main), Severity.ERROR);

        Assertions.assertThat(decisions.names()).containsExactly("Answer", "thrice");
        Assertions.assertThat(decisions.evaluate("Answer", Map.of("n", "4"))).containsExactly(Map.of("Answer", "12"));
    }

    private static final String TABLE = """
            <decision id="t" name="Tier"><informationRequirement><requiredInput href="#n"/></informationRequirement><decisionTable>
              <input><inputExpression typeRef="number"><text>n</text></inputExpression></input><output name="tier" typeRef="string"/>
              <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"gold"</text></outputEntry></rule>
            </decisionTable></decision>""";

    @Test
    void a_library_loads_with_a_file_of_tables_read_alone_that_imports_it() {
        var tables = source("tables", importing("lib") + N + TABLE);

        var decisions = Decisions.load(List.of(tables, LIB), Severity.ERROR);

        Assertions.assertThat(decisions.names()).containsExactly("Tier");
        Assertions.assertThat(decisions.models()).as("a table alone needs no graph").isEmpty();
    }

    /** What is wrong with the model that imports it is the problem, not the library too. */
    @Test
    void a_library_is_no_problem_of_its_own_where_the_model_that_imports_it_cannot_be_loaded() {
        var importsMore = source("main", importing("lib") + importing("gone") + N);

        Assertions.assertThat(problems(importsMore, LIB)).singleElement().asString()
                .isEqualTo("main.dmn: DMN model imports the model 'https://example.com/gone', which cannot be found");
    }

    /** A model with what Praecepta does not evaluate, and a table, which is read alone. */
    private static final TableSource EXTERNAL = source("ext", N + TABLE + """
            <businessKnowledgeModel id="java" name="java"><variable name="java"/><encapsulatedLogic kind="Java">
              <context><contextEntry><variable name="class"/><literalExpression><text>"java.lang.Math"</text></literalExpression></contextEntry>
                <contextEntry><variable name="method signature"/><literalExpression><text>"abs(int)"</text></literalExpression></contextEntry>
              </context></encapsulatedLogic></businessKnowledgeModel>""");

    /**
     * Reading a model stops at the first import that is rejected; its tables are read alone then, and the library it
     * imports after that one is used all the same.
     */
    @Test
    void a_library_loads_whatever_is_wrong_with_the_models_imported_before_it() {
        var second = TABLE.replace("id=\"t\" name=\"Tier\"", "id=\"t2\" name=\"Second\"");
        for (var imports : List.of(importing("ext") + importing("lib"), importing("lib") + importing("ext"))) {
            var decisions = Decisions.load(List.of(source("tables", imports + N + second), EXTERNAL, LIB), Severity.ERROR);

            Assertions.assertThat(decisions.names()).as(imports).containsExactly("Second", "Tier");
        }
        for (var imports : List.of(importing("gone") + importing("lib"), importing("lib") + importing("gone"))) {
            var decisions = Decisions.load(List.of(LIB, source("tables", imports + N + TABLE)), Severity.ERROR);

            Assertions.assertThat(decisions.names()).as(imports).containsExactly("Tier");
        }
        var schema = "<import name=\"s\" namespace=\"urn:s\" importType=\"http://www.w3.org/2001/XMLSchema\"/>";
        Assertions.assertThat(Decisions.load(List.of(source("tables", schema + importing("lib") + N + TABLE), LIB), Severity.ERROR).names())
                .containsExactly("Tier");
    }

    /** The library is reached through a model whose own first import is not found, and which is itself imported after one. */
    @Test
    void a_library_loads_with_a_library_that_imports_it_after_a_model_that_is_rejected() {
        var tables = source("tables", importing("gone") + importing("between") + N + TABLE);
        var between = source("between", importing("between") + importing("lib") + N);

        Assertions.assertThat(Decisions.load(List.of(LIB, between, tables), Severity.ERROR).names()).containsExactly("Tier");
    }

    @Test
    void a_library_after_a_rejected_import_is_no_problem_where_the_model_that_imports_it_cannot_be_loaded() {
        var main = source("main", importing("gone") + importing("lib") + N);

        Assertions.assertThat(problems(main, LIB))
                .containsExactly("main.dmn: DMN model imports the model 'https://example.com/gone', which cannot be found");
    }

    /** Only the first file of a namespace is the model another imports; and one that is not DMN gives its own problem alone. */
    @Test
    void a_library_nothing_imports_is_still_a_problem_beside_files_that_import_others() {
        var function = """
                <businessKnowledgeModel id="f" name="f"><variable name="f"/><encapsulatedLogic>
                  <literalExpression><text>1</text></literalExpression></encapsulatedLogic></businessKnowledgeModel>""";
        var twin = TableSource.of("twin.dmn", ("<definitions xmlns=\"%s\" id=\"t\" name=\"twin\" namespace=\"https://example.com/lib\">%s</definitions>")
                .formatted(MODEL, function).getBytes(StandardCharsets.UTF_8));
        var other = source("other", function);
        var text = TableSource.of("text.dmn", "no model".getBytes(StandardCharsets.UTF_8));

        Assertions.assertThat(problems(source("tables", importing("gone") + importing("lib") + N + TABLE), LIB, twin, other, text))
                .hasSize(3).contains("twin" + UNUSED, "other" + UNUSED).filteredOn(problem -> problem.startsWith("text.dmn: ")).hasSize(1);
    }
}
