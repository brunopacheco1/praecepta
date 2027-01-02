/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

import io.github.brunopacheco1.praecepta.engine.ValidationReport;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;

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
    void without_a_list_files_load_as_before_and_the_log_says_where_to_list_their_functions() {
        var toAllow = ". To let models call a Java function, add it to praecepta.external-functions";
        var decisions = load(loader("WARNING", file("good", table("Good")), file("rated", RATE, table("Tier")), file("unused", ABS, table("Other"))));
        assertThat(decisions.names()).containsExactly("Good", "Other", "Tier");
        assertThat(decisions.models()).isEmpty();
        assertThat(decisions.evaluate("Tier", Map.of("Age", "3"))).containsExactly(Map.of("out", "any"));
        assertThat(infos).containsExactly("Loaded 3 decision(s) from 3 DMN file(s): Good, Other, Tier",
                "rated.dmn: its decision tables are loaded alone, without its decision requirements graph, which uses what Praecepta does "
                        + "not evaluate: " + IN_FEEL + toAllow,
                "unused.dmn: its decision tables are loaded alone, without its decision requirements graph, which uses what Praecepta does "
                        + "not evaluate: " + BOXED + toAllow);
        assertThat(warnings).isEmpty();

        // an integration whose application has a bean names both places, and what a list does not change is not told to be listed
        var pmml = file("pmml", RATE.replaceAll("\\{java: \\{[^}]*}}", "{pmml: {document: \"a\", model: \"b\"}}"), table("Tier"));
        load(loader("WARNING", file("rated", RATE, table("Good")), pmml).externalFunctions(null, NOT_ASKED));
        assertThat(infos).hasSize(3).anySatisfy(line -> assertThat(line).startsWith("rated.dmn: ").endsWith(toAllow + ", and to externalFunctions of "
                + "the Maven or Gradle plugin, which writes its call")).anySatisfy(line -> assertThat(line).startsWith("pmml.dmn: ").endsWith(IN_FEEL));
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

    // ---- with a list --------------------------------------------------------------------------------

    private static final String ABS_ENTRY = "java.lang.Math.abs(double)";

    private static final String UNLISTED_RATE = "ERROR decision 'Rate' defines the Java function java.lang.Math.abs(double) with 1 parameter(s), "
            + "which the application has not listed";
    private static final String UNUSED_ABS = "WARNING business knowledge model 'Abs' defines the Java function java.lang.Math.abs(double) with "
            + "1 parameter(s), which the application has not listed; no decision needs it";

    private static final ExternalFunctions NONE = ExternalFunctions.builder().build();

    /** How often the listed function was called. */
    private int calls;

    private ExternalFunctions abs() {
        return ExternalFunctions.builder().add(ABS_ENTRY, arguments -> {
            calls++;
            return Math.abs((double) arguments[0]);
        }).build();
    }

    private static String failing(String file, String model, String severity, String issues) {
        return "%s.dmn: decision model '%s' has validation issues at %s or above:%n  %s".formatted(file, model, severity, issues);
    }

    /** What a problem says of the list: how to allow a function, and why the file's tables do not load alone. */
    private static String add(String setting) {
        return "%n  To let models call a Java function, add it to %s.".formatted(setting);
    }

    private static String asGraph(String setting, String noFailure) {
        return ("%n  The file is checked as a decision requirements graph, and not only as its decision tables, because of %s; with %s, what "
                + "can be evaluated is loaded.").formatted(setting, noFailure);
    }

    private static List<String> problems(ThrowingCallable load) {
        return catchThrowableOfType(DecisionsException.class, load).problems();
    }

    @Test
    void a_listed_function_is_called_when_a_decision_is_evaluated_and_not_before() {
        var decisions = load(loader("WARNING", file("good", table("Good")), file("rated", RATE, table("Tier"))).externalFunctions(abs()));
        assertThat(decisions.names()).containsExactly("Good", "Rate", "Tier");
        assertThat(decisions.models()).extracting(GraphModel::name).containsExactly("rated");
        assertThat(infos).containsExactly("Loaded 3 decision(s) from 2 DMN file(s): Good, Rate, Tier",
                "Models may call the Java functions of praecepta.external-functions: java.lang.Math.abs(double)");
        assertThat(warnings).isEmpty();
        assertThat(calls).isZero();
        assertThat(decisions.evaluate("Rate", Map.of("Age", "-3"))).containsExactly(Map.of("Rate", "3"));
        assertThat(calls).isOne();
        assertThat(decisions.evaluate("Tier", Map.of("Age", "3"))).containsExactly(Map.of("out", "any"));
    }

    /** One file that loads in any case, and one that loads without a list, as its table alone. */
    @Test
    void an_unlisted_function_that_a_decision_needs_stops_an_application_that_sets_a_list() {
        var files = new TableSource[] {file("good", table("Good")), file("rated", RATE, table("Tier"))};
        assertThat(load(loader("ERROR", files)).names()).containsExactly("Good", "Tier");

        var setting = "praecepta.external-functions";
        assertThat(problems(() -> load(loader("ERROR", files).externalFunctions(NONE)))).containsExactly(
                failing("rated", "rated", "ERROR", UNLISTED_RATE) + add(setting) + asGraph(setting, "praecepta.fail-on NONE"));

        var decisions = load(loader("NONE", files).externalFunctions(NONE));
        assertThat(decisions.names()).containsExactly("Good", "Rate", "Tier");
        assertThat(infos).containsExactly("Loaded 3 decision(s) from 2 DMN file(s): Good, Rate, Tier",
                "Models may call no Java function: praecepta.external-functions is empty");
        assertThat(warnings).containsExactly("Decision model rated: " + UNLISTED_RATE);
        assertThat(decisions.evaluate("Good", Map.of("Age", "3"))).containsExactly(Map.of("out", "any"));
        assertThat(decisions.evaluate("Tier", Map.of("Age", "3"))).containsExactly(Map.of("out", "any"));
        var input = Map.of("Age", "3");
        assertThatExceptionOfType(InvalidDecisionTableException.class).isThrownBy(() -> decisions.evaluate("Rate", input))
                .withMessageContaining("the Java function java.lang.Math.abs(double) with 1 parameter(s), which the application has not listed");
    }

    @Test
    void a_problem_says_only_what_the_list_has_to_do_with_it() {
        var setting = "praecepta.external-functions";
        assertThat(problems(() -> load(loader("ERROR", file("rate", RATE), file("wrong", WRONG, table("Tier")), file("both", RATE, WRONG,
                table("Other"))).externalFunctions(abs())))).contains(
                        failing("wrong", "wrong", "ERROR", WRONG_ISSUE),
                        failing("both", "both", "ERROR", WRONG_ISSUE) + asGraph(setting, "praecepta.fail-on NONE"));
        // without a table, the file was rejected without a list too
        assertThat(problems(() -> load(loader("ERROR", file("rate", RATE)).externalFunctions(NONE)))).containsExactly(
                failing("rate", "rate", "ERROR", UNLISTED_RATE) + add(setting));
    }

    @Test
    void an_unused_function_of_a_file_whose_tables_are_evaluated_alone_is_a_warning() {
        var unused = file("unused", ABS, table("Tier"));
        var decisions = load(loader("ERROR", unused).externalFunctions(NONE));
        assertThat(decisions.models()).isEmpty();
        assertThat(decisions.engine("Tier")).isNotNull();
        assertThat(decisions.get("Tier").report().issues()).isEmpty();
        assertThat(infos).hasSize(2);
        assertThat(warnings).containsExactly("Decision model unused: " + UNUSED_ABS);

        load(loader("WARNING", unused).externalFunctions(abs()));
        assertThat(warnings).isEmpty();

        var setting = "praecepta.external-functions";
        assertThat(problems(() -> load(loader("WARNING", unused).externalFunctions(NONE)))).containsExactly(
                failing("unused", "unused", "WARNING", UNUSED_ABS) + add(setting) + asGraph(setting, "praecepta.fail-on NONE"));
    }

    /** What the graph of such a file reports besides, as that a decision reads what it does not require, is no issue of its tables. */
    @Test
    void the_graph_of_a_file_whose_tables_are_evaluated_alone_adds_no_other_issue_and_need_not_be_valid() {
        var undeclared = table("Tier").replace("<informationRequirement><requiredInput href=\"#age\"/></informationRequirement>", "");
        load(loader("WARNING", file("undeclared", undeclared)).externalFunctions(NONE));
        assertThat(warnings).isEmpty();

        // a business knowledge model whose table is not valid: nothing of the file's tables
        var invalid = """
                  <businessKnowledgeModel id="bad" name="Bad"><encapsulatedLogic><formalParameter name="x" typeRef="number"/>
                    <decisionTable hitPolicy="PRIORITY">
                      <input><inputExpression typeRef="number"><text>x</text></inputExpression></input>
                      <output name="out" typeRef="string"/>
                      <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"any"</text></outputEntry></rule>
                    </decisionTable>
                  </encapsulatedLogic></businessKnowledgeModel>
                """;
        var file = file("invalid", invalid, table("Tier"));
        assertThat(load(loader("WARNING", file)).names()).containsExactly("Tier");
        assertThat(load(loader("WARNING", file).externalFunctions(NONE)).names()).containsExactly("Tier");
        assertThat(infos).hasSize(3).last().asString().startsWith("invalid.dmn: whether it defines Java functions that are not in "
                + "praecepta.external-functions is not checked, because its decision requirements graph cannot be built: ");
        assertThat(warnings).isEmpty();
    }

    /** A library of functions in Java: an importing file calls it, or needs none of it. */
    @Test
    void an_imported_library_s_functions_are_those_of_the_files_that_import_it() {
        var library = file("library", ABS);
        var imports = "<import name=\"lib\" namespace=\"https://example.com/library\" importType=\"https://www.omg.org/spec/DMN/20230324/MODEL/\"/>";
        var calling = file("calling", imports, """
                  <decision id="imported" name="Imported">
                    <informationRequirement><requiredInput href="#age"/></informationRequirement>
                    <knowledgeRequirement><requiredKnowledge href="https://example.com/library#abs"/></knowledgeRequirement>
                    <literalExpression><text>lib.Abs(Age)</text></literalExpression>
                  </decision>
                """);
        var tables = file("tables", imports, table("Tier"));

        var decisions = load(loader("WARNING", library, calling, tables).externalFunctions(abs()));
        assertThat(decisions.evaluate("Imported", Map.of("Age", "-3"))).containsExactly(Map.of("Imported", "3"));
        assertThat(warnings).isEmpty();

        load(loader("NONE", library, calling, tables).externalFunctions(NONE));
        assertThat(warnings).hasSize(2)
                .anySatisfy(line -> assertThat(line).startsWith("Decision model calling: ERROR business knowledge model 'lib.Abs' defines"))
                .anySatisfy(line -> assertThat(line).startsWith("Decision model tables: WARNING business knowledge model 'lib.Abs' defines"));
    }

    @Test
    void what_stays_rejected_has_its_tables_loaded_alone_with_a_list_too() {
        var pmml = file("pmml", RATE.replaceAll("\\{java: \\{[^}]*}}", "{pmml: {document: \"a\", model: \"b\"}}"), table("Tier"));
        assertThat(load(loader("ERROR", pmml).externalFunctions(abs())).names()).containsExactly("Tier");
        assertThat(infos).last().asString().startsWith("pmml.dmn: its decision tables are loaded alone, without its decision requirements graph, "
                + "which uses what Praecepta does not evaluate: " + IN_FEEL);

        var cell = file("cell", table("Tier").replace("<text>-</text>",
                "<text>(function(x) external {java: {class: \"java.lang.Math\", method signature: \"abs(double)\"}})(1)</text>"));
        assertThat(problems(() -> load(loader("NONE", cell).externalFunctions(abs())))).singleElement().asString()
                .startsWith("cell.dmn: ").contains("an external function (Java or PMML), which Praecepta does not evaluate, by design");
    }

    // ---- without a loader ---------------------------------------------------------------------------

    @Test
    void decisions_load_takes_the_list_and_names_it_in_its_problems() {
        var files = List.of(file("rated", RATE, table("Tier")), file("unused", ABS, table("Other")));
        var decisions = Decisions.load(files, Severity.WARNING, false, abs());
        assertThat(decisions.evaluate("Rate", Map.of("Age", "-3"))).containsExactly(Map.of("Rate", "3"));
        assertThat(problems(() -> Decisions.load(files, Severity.ERROR, false, NONE))).containsExactly(
                failing("rated", "rated", "ERROR", UNLISTED_RATE) + add("the list of Java functions")
                        + asGraph("the list of Java functions", "a null failOn"));
        assertThat(Decisions.load(files, Severity.WARNING, false, null).names()).containsExactly("Other", "Tier");
    }

    @Test
    void decisions_load_logs_an_unused_function_if_it_logs() {
        var files = List.of(file("unused", ABS, table("Other")));
        var logger = Logger.getLogger(Decisions.class.getName());
        var records = new ArrayList<LogRecord>();
        var handler = new Handler() {
            @Override
            public void publish(LogRecord logRecord) {
                records.add(logRecord);
            }

            @Override
            public void flush() {
                // nothing buffered
            }

            @Override
            public void close() {
                // nothing to release
            }
        };
        var level = logger.getLevel();
        logger.setLevel(Level.ALL);
        logger.addHandler(handler);
        try {
            Decisions.load(files, Severity.ERROR, false, NONE);
            assertThat(records).isEmpty();
            Decisions.load(files, Severity.ERROR, true, NONE);
            assertThat(records).singleElement().satisfies(logged -> {
                assertThat(logged.getLevel()).isEqualTo(Level.WARNING);
                assertThat(logged.getMessage()).isEqualTo("Decision model unused: " + UNUSED_ABS);
            });
        } finally {
            logger.removeHandler(handler);
            logger.setLevel(level);
        }
    }

    // ---- a setting, and what the application provides ------------------------------------------------

    private static final Supplier<ExternalFunctions> NOT_ASKED = () -> {
        throw new AssertionError("the application's functions are not asked for");
    };

    @Test
    void without_the_setting_the_application_s_functions_are_not_asked_for() {
        var loader = loader("ERROR", file("rated", RATE, table("Tier")));
        assertThat(load(loader.externalFunctions(null, NOT_ASKED)).names()).containsExactly("Tier");
        assertThat(infos).hasSize(2).last().asString().endsWith(IN_FEEL + ". To let models call a Java function, add it to "
                + "praecepta.external-functions, and to externalFunctions of the Maven or Gradle plugin, which writes its call");
    }

    @Test
    void an_empty_setting_allows_no_function_and_asks_for_none() {
        for (var empty : List.of(List.<String>of(), List.of(""), List.of(" ", ","))) {
            load(loader("NONE", file("rated", RATE, table("Tier"))).externalFunctions(empty, NOT_ASKED));
            assertThat(infos).last().isEqualTo("Models may call no Java function: praecepta.external-functions is empty");
            assertThat(warnings).containsExactly("Decision model rated: " + UNLISTED_RATE);
        }
    }

    @Test
    void only_a_function_that_the_setting_lists_and_the_application_provides_can_be_called() {
        var provided = ExternalFunctions.builder().addAll(abs()).add("java.lang.Math.max(double,double)", arguments -> 0).build();
        var rated = file("rated", RATE, table("Tier"));
        // a framework splits the setting's text at every comma
        var decisions = load(loader("ERROR", rated).externalFunctions(List.of("java.lang.Math.max(double", " double)", ABS_ENTRY), () -> provided));
        assertThat(decisions.evaluate("Rate", Map.of("Age", "-3"))).containsExactly(Map.of("Rate", "3"));
        assertThat(infos).last().isEqualTo("Models may call the Java functions of praecepta.external-functions: "
                + "java.lang.Math.max(double,double), java.lang.Math.abs(double)");

        load(loader("NONE", rated).externalFunctions(List.of("java.lang.Math.max(double,double)"), () -> provided));
        assertThat(warnings).as("provided and not listed").containsExactly("Decision model rated: " + UNLISTED_RATE);
    }

    @Test
    void an_entry_that_the_application_does_not_provide_is_a_problem_beside_the_others() {
        var files = new TableSource[] {file("rated", RATE, table("Tier")), file("wrong", WRONG)};
        var setting = List.of(ABS_ENTRY, "java.lang.Math.max(double,double)", "java.lang.Math.sqrt(double)");
        assertThat(problems(() -> load(loader("ERROR", files).externalFunctions(setting, () -> null)))).containsExactly(
                "praecepta.external-functions lists what no bean of type ExternalFunctions provides: java.lang.Math.abs(double), "
                        + "java.lang.Math.max(double,double), java.lang.Math.sqrt(double). List it in externalFunctions of the Maven or Gradle "
                        + "plugin too, and declare a bean that returns PraeceptaFunctions.functions()",
                failing("wrong", "wrong", "ERROR", WRONG_ISSUE));
        assertThat(problems(() -> load(loader("NONE", files).externalFunctions(setting, this::abs)))).containsExactly(
                "praecepta.external-functions lists what the application's ExternalFunctions bean does not provide: "
                        + "java.lang.Math.max(double,double), java.lang.Math.sqrt(double). List it in externalFunctions of the Maven or Gradle "
                        + "plugin too, if the bean returns PraeceptaFunctions.functions(), or add it to the bean");
    }

    /** Where a bean has the calls, a function is added in two places: the message names both. */
    @Test
    void an_unlisted_function_fails_with_both_places_to_add_it_to() {
        var loader = loader("ERROR", file("rated", RATE, table("Tier"))).externalFunctions(List.of(), NOT_ASKED);
        var both = "praecepta.external-functions, and to externalFunctions of the Maven or Gradle plugin, which writes its call";
        assertThat(problems(() -> load(loader))).containsExactly(failing("rated", "rated", "ERROR", UNLISTED_RATE) + add(both)
                + asGraph("praecepta.external-functions", "praecepta.fail-on NONE"));
        // a list that is ready names one place
        assertThat(problems(() -> load(loader.externalFunctions(NONE)))).containsExactly(failing("rated", "rated", "ERROR", UNLISTED_RATE)
                + add("praecepta.external-functions") + asGraph("praecepta.external-functions", "praecepta.fail-on NONE"));
    }

    @Test
    void a_malformed_entry_is_a_problem_beside_the_others() {
        var loader = new DecisionsLoader("quarkus.praecepta", null, "never").declared(List.of(file("rated", RATE, table("Tier"))), List.of())
                .externalFunctions(List.of("java.lang.Math.*", ABS_ENTRY, "max(int)"), this::abs);
        assertThat(problems(() -> load(loader))).hasSize(3).satisfiesExactly(
                first -> assertThat(first).startsWith("quarkus.praecepta.fail-on must be"),
                second -> assertThat(second).startsWith("quarkus.praecepta.external-functions: 'java.lang.Math.*' is not a Java function: "),
                third -> assertThat(third).startsWith("quarkus.praecepta.external-functions: 'max(int)' is not a Java function: "));
        // what was set last counts
        assertThat(load(loader("ERROR", file("good", table("Good"))).externalFunctions(List.of("max"), () -> null).externalFunctions(null)).names())
                .containsExactly("Good");
    }

    /** What is wrong with the application's bean itself, as that there are two, is listed like any other problem. */
    @Test
    void a_problem_with_the_application_s_functions_is_listed_beside_the_others() {
        Supplier<ExternalFunctions> two = () -> {
            throw new DecisionsException(List.of("two beans"));
        };
        var files = new TableSource[] {file("rated", RATE, table("Tier")), file("wrong", WRONG)};
        assertThat(problems(() -> load(loader("ERROR", files).externalFunctions(List.of(ABS_ENTRY), two)))).containsExactly("two beans",
                failing("wrong", "wrong", "ERROR", WRONG_ISSUE));
        assertThat(problems(() -> load(loader("NONE", files).externalFunctions(List.of("max"), two)))).hasSize(2)
                .first().asString().startsWith("praecepta.external-functions: 'max' is not a Java function: ");
    }

    // ---- where the setting comes from ----------------------------------------------------------------

    private static final String DIRECTORY = "file:/work/app/classes/";
    private static final String NESTED = "jar:nested:/work/app.jar/!BOOT-INF/classes/!/";
    private static final String LIBRARY = "jar:file:/work/lib/library.jar!/";

    @Test
    void the_log_says_where_the_setting_comes_from() {
        var allows = "Models may call the Java functions of praecepta.external-functions: java.lang.Math.abs(double)";
        load(loader("ERROR", file("good", table("Good"))).externalFunctions(List.of(ABS_ENTRY), this::abs)
                .externalFunctionsSetIn(List.of(LIBRARY + "application.properties"), List.of("an environment variable")));
        assertThat(infos).last().isEqualTo(allows + " (set in an environment variable, " + LIBRARY + "application.properties)");

        load(loader("ERROR", file("good", table("Good"))).externalFunctions(List.of(ABS_ENTRY), this::abs)
                .externalFunctionsSetIn(List.of(), List.of()));
        assertThat(infos).last().isEqualTo(allows);

        load(loader("ERROR", file("good", table("Good"))).externalFunctions(List.of(), NOT_ASKED)
                .externalFunctionsSetIn(List.of(DIRECTORY + "application.yml"), List.of()));
        assertThat(infos).last().isEqualTo("Models may call no Java function: praecepta.external-functions is empty (set in " + DIRECTORY
                + "application.yml)");
    }

    /** The application's files are in directories, as in a test, or in one archive. */
    @Test
    void an_application_may_set_the_list_in_several_files_of_its_own() {
        for (var files : List.of(List.of(DIRECTORY + "application.yml", "file:/work/app/test-classes/application-test.yml"),
                List.of(NESTED + "application.yml", NESTED + "config/application-prod.yml"))) {
            var loader = loader("ERROR", file("good", table("Good"))).externalFunctions(List.of(ABS_ENTRY), this::abs)
                    .externalFunctionsSetIn(files, List.of());
            assertThat(load(loader).names()).containsExactly("Good");
        }
    }

    @Test
    void a_list_that_a_dependency_sets_beside_the_application_s_is_a_problem() {
        for (var own : List.of(DIRECTORY, NESTED, "jar:file:/work/app.jar!/")) {
            var loader = loader("NONE", file("good", table("Good"))).externalFunctions(List.of(ABS_ENTRY), this::abs)
                    .externalFunctionsSetIn(List.of(LIBRARY + "config/application.properties", own + "application.yml"), List.of());
            assertThat(problems(() -> load(loader))).containsExactly("praecepta.external-functions is set in more than one part of the class path: "
                    + LIBRARY + "config/application.properties, " + own + "application.yml. What a dependency sets must not change which Java "
                    + "functions models may call: set it in the application's own configuration alone");
        }
        // it is the one problem, whatever the models would need of the list that counts
        var narrower = loader("ERROR", file("rate", RATE)).externalFunctions(List.of("java.lang.Math.sqrt(double)"),
                () -> ExternalFunctions.builder().addAll(abs()).add("java.lang.Math.sqrt(double)", arguments -> 0.0).build())
                .externalFunctionsSetIn(List.of(LIBRARY + "a.yml", DIRECTORY + "a.yml"), List.of());
        assertThat(problems(() -> load(narrower))).singleElement().asString().contains("is set in more than one part");
        // without the setting there is no list to change
        var unset = loader("ERROR", file("good", table("Good"))).externalFunctions(null, NOT_ASKED)
                .externalFunctionsSetIn(List.of(LIBRARY + "a.yml", DIRECTORY + "a.yml"), List.of());
        assertThat(load(unset).names()).containsExactly("Good");
    }

    /** A dependency's file may take the place of the application's: then nobody should provide what it lists without seeing so. */
    @Test
    void an_entry_that_the_application_does_not_provide_is_a_problem_that_says_where_the_list_is_set() {
        var property = List.of("java.lang.System.getProperty(java.lang.String)");
        var library = LIBRARY + "application.properties";
        var one = loader("ERROR", file("good", table("Good"))).externalFunctions(property, this::abs)
                .externalFunctionsSetIn(List.of(library), List.of());
        assertThat(problems(() -> load(one))).singleElement().asString()
                .startsWith("praecepta.external-functions lists what the application's ExternalFunctions bean does not provide: "
                        + property.getFirst())
                .endsWith(", or add it to the bean. The list is set in " + library);

        // where the application sets it too, that is what is wrong
        var two = one.externalFunctionsSetIn(List.of(library, DIRECTORY + "application.yml"), List.of());
        assertThat(problems(() -> load(two))).singleElement().asString()
                .startsWith("praecepta.external-functions is set in more than one part of the class path: " + library);
    }

    private DecisionsLoader listing(List<String> setting, List<String> files, List<String> elsewhere, String from, String application) {
        return loader("ERROR", file("good", table("Good"))).externalFunctions(setting, this::abs).externalFunctionsSetIn(files, elsewhere)
                .externalFunctionsTakenFrom(from, () -> application);
    }

    @Test
    void the_place_that_counts_is_the_one_that_is_named() {
        var library = LIBRARY + "application.properties";
        load(listing(List.of(ABS_ENTRY), List.of(library), List.of("an environment variable"), "an environment variable", null));
        assertThat(infos).last().asString().endsWith("java.lang.Math.abs(double) (set in an environment variable)");

        var other = listing(List.of("a.B.c()"), List.of(library), List.of("an environment variable"), "an environment variable", null);
        assertThat(problems(() -> load(other))).singleElement().asString().endsWith(". The list is set in an environment variable");

        var files = List.of(DIRECTORY + "application-prod.yml", DIRECTORY + "application.yml");
        load(listing(List.of(ABS_ENTRY), files, List.of("the defaults"), files.getFirst(), null));
        assertThat(infos).last().asString().endsWith(" (set in " + files.getFirst() + ")");
    }

    /** A library's file may hide a list that is in no file, or in one that the framework does not say the place of. */
    @Test
    void a_file_in_an_archive_that_takes_the_place_of_another_list_is_a_problem_unless_it_is_the_application_s() {
        var library = LIBRARY + "application.yml";
        for (var application : Arrays.asList(null, NESTED + "app/Main.class", DIRECTORY + "app/Main.class")) {
            var loader = listing(List.of(ABS_ENTRY), List.of(library), List.of("the defaults", "a file"), library, application);
            assertThat(problems(() -> load(loader))).containsExactly("praecepta.external-functions is set in " + library + ", which is in an archive "
                    + "and takes the place of the list set in the defaults, a file. What a dependency sets must not change which Java functions "
                    + "models may call: set it in the application's own configuration alone");
        }
        load(listing(List.of(ABS_ENTRY), List.of(NESTED + "a.yml"), List.of("the defaults"), NESTED + "a.yml", NESTED + "app/Main.class"));
        // beside it the file of a module that tests it, which is in a directory
        load(listing(List.of(ABS_ENTRY), List.of(DIRECTORY + "b.yml", NESTED + "a.yml"), List.of(), DIRECTORY + "b.yml", NESTED + "app/Main.class"));
        load(listing(List.of(ABS_ENTRY), List.of(library), List.of(), library, null));
        assertThat(infos).last().asString().endsWith(" (set in " + library + ")");
    }

    @Test
    void a_model_read_with_functions_is_built_with_them() throws IOException {
        DecisionModel model;
        try (var dmn = file("rated", RATE).opener().open()) {
            model = DmnReader.readModel(dmn, null, NONE);
        }
        var graph = GraphModel.of("rated.dmn", model, false, abs());
        assertThat(graph.report().issues()).isEmpty();
        assertThat(graph.evaluate("Rate", Map.of("Age", "-3"))).containsExactly(Map.of("Rate", "3"));
        assertThat(GraphModel.of("rated.dmn", model, false, NONE).report()).hasToString(UNLISTED_RATE);
        assertThat(GraphModel.of("rated.dmn", model, false).report().issues()).extracting(ValidationReport.Issue::kind)
                .containsExactly(ValidationReport.Kind.UNSUPPORTED_FEATURE);
    }
}
