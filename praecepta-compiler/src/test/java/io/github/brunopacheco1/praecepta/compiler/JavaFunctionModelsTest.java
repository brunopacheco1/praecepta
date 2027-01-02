/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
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
        return definitions(file, "Rated", "n", "", String.join("", elements));
    }

    private Path definitions(String file, String name, String namespace, String imports, String elements) throws IOException {
        return Files.writeString(directory.resolve(file), """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="d" name="%s" namespace="%s">
                %s  <inputData id="age" name="Age"><variable name="Age" typeRef="number"/></inputData>
                %s</definitions>
                """.formatted(name, namespace, imports, elements));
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

    // ---- with a list --------------------------------------------------------------------------------

    private static final String LISTED = "java.lang.Math.abs(double)";

    private static final String UNLISTED_RATE = "ERROR decision 'Rate' defines the Java function java.lang.Math.abs(double) with 1 parameter(s), "
            + "which the application has not listed";
    private static final String UNUSED_ABS = "WARNING business knowledge model 'Abs' defines the Java function java.lang.Math.abs(double) with "
            + "1 parameter(s), which the application has not listed; no decision needs it";

    private CompilerOptions listing(String... functions) {
        return options().withExternalFunctions(ExternalFunctionList.of(List.of(functions)));
    }

    /** What a failure says of the list: how to allow a function, and why the file is checked as a graph. */
    private static String add() {
        return "%nTo let models call a Java function, add it to <externalFunctions>.".formatted();
    }

    private static String asGraph(Path file) {
        return "%n%s is checked as a decision requirements graph, and not only as its decision table, because <externalFunctions> is set"
                .formatted(file);
    }

    @ParameterizedTest
    @EnumSource(Language.class)
    void a_listed_function_makes_the_file_a_graph_whose_classes_call_it(Language language) throws IOException {
        var file = model("rated.dmn", RATE, TIER);
        var compiled = TableCompiler.compile(TableDefinition.dmn(file), listing(LISTED).withLanguage(language));
        assertThat(compiled.className()).isEqualTo("RatedModel");
        assertThat(compiled.sources()).containsOnlyKeys("RatedModel", "RateInput", "Rate", "TierInput", "Tier", "RatedModelDecisions");
        assertThat(compiled.report().issues()).isEmpty();
        assertThat(compiled.dmn()).contains("external {java: {class: \"java.lang.Math\", method signature: \"abs(double)\"}}");
        assertThat(lines).isEmpty();
    }

    /** Only how the model class builds its graph differs, for a model without functions too: the list may change, and not the model. */
    @ParameterizedTest
    @CsvSource({"credit, JAVA", "imports, JAVA", "kotlin-credit, KOTLIN", "kotlin-imports, KOTLIN", "fees, JAVA", "kotlin-fees, KOTLIN"})
    void a_list_changes_only_how_a_model_class_builds_its_graph(String golden, Language language) {
        var table = GeneratedSourcesGoldenTest.tables().stream().filter(arguments -> arguments.get()[0].equals(golden))
                .findFirst().orElseThrow().get();
        var without = TableCompiler.compile((TableDefinition) table[1], options().withLanguage(language));
        var with = TableCompiler.compile((TableDefinition) table[1], options().withLanguage(language)
                .withExternalFunctions(ExternalFunctionList.of(List.of())));
        var changed = new HashMap<>(without.sources());
        changed.computeIfPresent(without.className(), (name, source) -> source
                .replace("DecisionGraph.read(dmn)", "DecisionGraph.read(dmn, PraeceptaFunctions.functions())")
                .replace("DecisionGraph.read(it)", "DecisionGraph.read(it, PraeceptaFunctions.functions())")
                .replace("open(imports.get(namespace)) : null)", "open(imports.get(namespace)) : null, PraeceptaFunctions.functions())")
                .replace("readModel(dmn) { namespace, _ ->", "readModel(dmn, { namespace, _ ->")
                .replace("?.let { open(it) }\n                }", "?.let { open(it) }\n                }, PraeceptaFunctions.functions())")
                .replace("DecisionGraph.builder().model(", "DecisionGraph.builder().externalFunctions(PraeceptaFunctions.functions()).model("));
        assertThat(with.sources()).isEqualTo(changed);
        assertThat(with.sources().equals(without.sources())).as("a table is the same").isEqualTo(golden.endsWith("fees"));
        assertThat(with.dmn()).isEqualTo(without.dmn());
        assertThat(with.imports()).isEqualTo(without.imports());
    }

    /** The application's function, which counts its calls: none is made while a model is compiled, or its graph is built. */
    private static final String COUNTED = """
            package app;

            public final class Counted {
                public static int calls;

                public static double twice(double value) {
                    calls++;
                    return 2 * value;
                }
            }
            """;

    @ParameterizedTest
    @CsvSource({"JAVA, false", "JAVA, true", "KOTLIN, false"})
    void the_compiled_classes_call_the_listed_function_when_a_decision_is_evaluated(Language language, boolean nullMarked) throws Exception {
        var library = "https://example.com/library";
        definitions("library.dmn", "Library", library, "", ABS.replace("java.lang.Math", "app.Counted").replace("abs(double)", "twice(double)"));
        var importing = definitions("main.dmn", "Main", "https://example.com/main", """
                  <import name="lib" namespace="%s" importType="https://www.omg.org/spec/DMN/20230324/MODEL/"/>
                """.formatted(library), """
                  <decision id="imported" name="Imported"><variable name="Imported" typeRef="number"/>
                    <informationRequirement><requiredInput href="#age"/></informationRequirement>
                    <knowledgeRequirement><requiredKnowledge href="%s#abs"/></knowledgeRequirement>
                    <literalExpression><text>lib.Abs(Age)</text></literalExpression>
                  </decision>
                """.formatted(library));
        var rated = model("rated.dmn", RATE.replace("java.lang.Math", "app.Counted").replace("abs(double)", "twice(double)"), TIER);

        var options = listing("app.Counted.twice(double)").withLanguage(language);
        if (language == Language.JAVA) {
            options = options.withJava(new JavaOptions(nullMarked));
        }
        var classes = Files.createDirectories(directory.resolve("classes"));
        var classPath = List.of(NullMarkedClasses.engine(), NullMarkedClasses.jspecify(), classes);
        NullMarkedClasses.javac(classPath, classes, List.of(Files.writeString(directory.resolve("Counted.java"), COUNTED).toString()));
        NullMarkedClasses.javac(classPath, classes, List.of(ExternalFunctionSources.write(directory.resolve("generated"), options).toString()));
        var sources = new ArrayList<String>();
        for (var compiled : List.of(TableCompiler.compile(TableDefinition.dmn(rated), options),
                TableCompiler.compile(TableDefinition.dmn(importing), options))) {
            compiled.write(directory.resolve("generated"), classes).stream().map(Path::toString).filter(name -> !name.endsWith(".dmn"))
                    .forEach(sources::add);
        }
        if (language == Language.JAVA) {
            NullMarkedClasses.javac(classPath, classes, sources);
        } else {
            KotlinGeneratedSourcesTest.kotlinc(classPath, classes, sources);
        }

        try (var loader = new URLClassLoader(new URL[] {classes.toUri().toURL()}, JavaFunctionModelsTest.class.getClassLoader())) {
            var calls = loader.loadClass("app.Counted").getField("calls");
            for (var model : List.of("RatedModel", "MainModel")) {
                Class.forName(PACKAGE + "." + model, true, loader);
            }
            assertThat(calls.getInt(null)).as("calls while the graphs are built").isZero();
            var rate = TypedCheck.provided(loader, PACKAGE + ".RatedModelDecisions").getFirst();
            assertThat(rate.evaluate(loader, PACKAGE + ".RateInput", BigDecimal.TEN)).isEqualTo(new BigDecimal(20));
            var imported = TypedCheck.provided(loader, PACKAGE + ".MainModelDecisions").getFirst();
            assertThat(imported.evaluate(loader, PACKAGE + ".ImportedInput", BigDecimal.ONE)).isEqualTo(new BigDecimal(2));
            assertThat(calls.getInt(null)).isEqualTo(2);
        }
    }

    @Test
    void an_unlisted_function_that_a_decision_needs_fails_the_build_and_the_message_says_what_the_list_changed() throws IOException {
        var file = model("rated.dmn", RATE, TIER);
        var definition = TableDefinition.dmn(file);
        for (var options : List.of(listing(), listing("java.lang.Math.abs(int)"))) {
            assertThatIllegalArgumentException().isThrownBy(() -> TableCompiler.compile(definition, options))
                    .withMessage("Decision model 'Rated' has 1 validation issue(s) at ERROR or above:%n".formatted() + UNLISTED_RATE + add()
                            + asGraph(file) + "; with <failOn> NONE, what can be evaluated is compiled.")
                    .withCauseInstanceOf(InvalidDecisionTableException.class);
        }
        // the decisions that do not need it
        var compiled = TableCompiler.compile(definition, listing().withFailOn(null));
        assertThat(compiled.sources()).containsOnlyKeys("RatedModel", "TierInput", "Tier", "RatedModelDecisions");
        assertThat(compiled.report()).hasToString(UNLISTED_RATE);
        assertThat(lines).isEmpty();
    }

    /** A file without a table was rejected without a list too, so the list explains nothing but how to allow the function. */
    @Test
    void a_failure_says_only_what_the_list_has_to_do_with_it() throws IOException {
        var rate = TableDefinition.dmn(model("rate.dmn", RATE));
        assertThatIllegalArgumentException().isThrownBy(() -> TableCompiler.compile(rate, listing().withFailOn(null)))
                .withMessage("Decision model 'Rated': none of its decisions can be evaluated:%n".formatted() + UNLISTED_RATE + add());

        // an error the file had no graph to have without the list
        var file = model("wrong.dmn", RATE, TIER, WRONG);
        assertThatIllegalArgumentException().isThrownBy(() -> TableCompiler.compile(TableDefinition.dmn(file), listing(LISTED)))
                .withMessage("Decision model 'Rated' has 1 validation issue(s) at ERROR or above:%n".formatted() + WRONG_ISSUE + asGraph(file)
                        + "; with <failOn> NONE, what can be evaluated is compiled.");

        // one it has in any case
        var wrong = TableDefinition.dmn(model("wrong.dmn", TIER, WRONG));
        assertThatIllegalArgumentException().isThrownBy(() -> TableCompiler.compile(wrong, listing(LISTED)))
                .withMessage("Decision model 'Rated' has 1 validation issue(s) at ERROR or above:%n".formatted() + WRONG_ISSUE);
    }

    @Test
    void an_unused_function_of_a_file_that_needs_no_graph_is_a_warning() throws IOException {
        var file = model("unused.dmn", ABS, TIER);
        var definition = TableDefinition.dmn(file);
        var compiled = TableCompiler.compile(definition, listing());
        assertThat(compiled.classNames()).containsExactly("Tier", "TierInput", "TierOutput", "TierDecisions");
        assertThat(compiled.report()).hasToString(UNUSED_ABS);
        assertThat(compiled.reports()).isEqualTo(Map.of("Tier", compiled.report()));
        assertThat(compiled.sources()).isEqualTo(TableCompiler.compile(definition, options()).sources());
        assertThat(compiled.dmn()).doesNotContain("java");

        lines.clear();
        assertThat(TableCompiler.compile(definition, listing(LISTED)).report().issues()).isEmpty();
        assertThatIllegalArgumentException().isThrownBy(() -> TableCompiler.compile(definition, listing().withFailOn(Severity.WARNING)))
                .withMessage("Decision model 'Rated' has 1 validation issue(s) at WARNING or above:%n".formatted() + UNUSED_ABS + add()
                        + asGraph(file) + "; with <failOn> NONE, what can be evaluated is compiled.");
        assertThat(TableCompiler.compile(definition, listing().withFailOn(null)).report()).hasToString(UNUSED_ABS);
        assertThat(lines).isEmpty();
    }

    /** The table's own warnings come with the function's, the errors first. */
    @Test
    void a_named_table_is_compiled_alone_and_reports_the_functions_of_its_file() throws IOException {
        var lost = TIER.replace("&gt;= 65", "-");
        var file = model("rated.dmn", RATE, lost);
        var definition = new TableDefinition(file, null, "Tier", null, null, List.of(), List.of());
        assertThatIllegalArgumentException().isThrownBy(() -> TableCompiler.compile(definition, listing()))
                .withMessage("Decision model 'Rated' has 1 validation issue(s) at ERROR or above:%n".formatted() + UNLISTED_RATE + add()
                        + asGraph(file) + "; with <failOn> NONE, what can be evaluated is compiled.");
        var compiled = TableCompiler.compile(definition, listing().withFailOn(null));
        assertThat(compiled.table()).isNotNull();
        assertThat(compiled.report()).hasToString(UNLISTED_RATE + "\nWARNING rule 2 can never be selected");
        assertThat(TableCompiler.compile(definition, listing(LISTED)).report()).hasToString("WARNING rule 2 can never be selected");
    }

    // ---- with a table that needs its model -----------------------------------------------------------

    /** A table whose FEEL reads {@code Age} as the number it is, in a boolean column, which it does not know alone. */
    private static final String ADULT = """
              <decision id="adult" name="Adult"><variable name="Adult" typeRef="string"/>
                <informationRequirement><requiredInput href="#age"/></informationRequirement>
                <decisionTable hitPolicy="FIRST">
                  <input><inputExpression typeRef="boolean"><text>Age between 18 and 65</text></inputExpression></input>
                  <output name="adult" typeRef="string"/>
                  <rule><inputEntry><text>true</text></inputEntry><outputEntry><text>"yes"</text></outputEntry></rule>
                  <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"no"</text></outputEntry></rule>
                </decisionTable>
              </decision>
            """;

    private static TableDefinition named(Path file, String decision) {
        return new TableDefinition(file, null, decision, null, null, List.of(), List.of());
    }

    /** The graph of the one table has no function: its report has those of the file, as that of the table beside it does. */
    @Test
    void the_graph_of_one_table_reports_the_functions_of_its_file() throws IOException {
        var file = model("unused.dmn", ABS, ADULT, TIER);
        var adult = TableCompiler.compile(named(file, "Adult"), listing());
        assertThat(adult.classNames()).containsExactly("AdultModel", "AdultInput", "Adult", "AdultModelDecisions");
        assertThat(adult.report()).hasToString(UNUSED_ABS);
        assertThat(adult.reports()).containsEntry("AdultModel", adult.report());
        assertThat(adult.reports().get("Adult").issues()).isEmpty();
        assertThat(adult.sources().get("AdultModel")).contains("PraeceptaFunctions.functions()");
        assertThat(adult.dmn()).contains("\"Adult\"").doesNotContain("java", "Abs", "Tier");
        var tier = TableCompiler.compile(named(file, "Tier"), listing());
        assertThat(tier.table()).isNotNull();
        assertThat(tier.report()).hasToString(UNUSED_ABS);

        for (var decision : List.of("Adult", "Tier")) {
            var definition = named(file, decision);
            assertThat(TableCompiler.compile(definition, listing(LISTED).withFailOn(Severity.WARNING)).report().issues()).isEmpty();
            assertThatIllegalArgumentException().isThrownBy(() -> TableCompiler.compile(definition, listing().withFailOn(Severity.WARNING)))
                    .withMessage("Decision model 'Rated' has 1 validation issue(s) at WARNING or above:%n".formatted() + UNUSED_ABS + add()
                            + asGraph(file) + "; with <failOn> NONE, what can be evaluated is compiled.");
        }
        assertThat(lines).isEmpty();
    }

    /** Without a list the file is no model that Praecepta evaluates, and the table is compiled alone, as before. */
    @Test
    void without_a_list_a_table_that_needs_its_model_is_compiled_alone_beside_a_function() throws IOException {
        var file = model("unused.dmn", ABS, ADULT);
        assertThat(TableCompiler.compile(TableDefinition.dmn(file), options()).classNames()).contains("AdultOutput");
        assertThat(lines).singleElement().asString().contains("its decision table is compiled alone", BOXED);
    }

    /** The library is shipped beside the table's model with what the table reads of it, and its function is reported once. */
    @Test
    void the_graph_of_one_table_reads_the_input_data_of_a_library_and_none_of_its_functions() throws Exception {
        var library = "https://example.com/library";
        definitions("library.dmn", "Library", library, "", ABS);
        var file = definitions("main.dmn", "Main", "https://example.com/main", """
                  <import name="lib" namespace="%s" importType="https://www.omg.org/spec/DMN/20230324/MODEL/"/>
                """.formatted(library), ADULT.replace("href=\"#age\"", "href=\"" + library + "#age\"").replace("<text>Age", "<text>lib.Age"));
        var compiled = TableCompiler.compile(TableDefinition.dmn(file), listing());
        assertThat(compiled.report()).hasToString(UNUSED_ABS.replace("'Abs'", "'lib.Abs'"));
        assertThat(compiled.imports()).containsOnlyKeys("AdultModel-0.dmn").allSatisfy((name, dmn) -> assertThat(dmn)
                .contains("name=\"Age\"").doesNotContain("Abs"));

        // without functions, as their class is not written here
        definitions("library.dmn", "Library", library, "", "");
        try (var loader = GeneratedClasses.compileAndLoad(TableCompiler.compile(TableDefinition.dmn(file), options()), directory)) {
            var adult = TypedCheck.provided(loader, PACKAGE + ".AdultModelDecisions").getFirst();
            assertThat(adult.evaluate(loader, PACKAGE + ".AdultInput", BigDecimal.valueOf(20))).isEqualTo("yes");
        }
    }

    /** What the graph of the table itself reports comes first, and is not said to be a matter of the list's functions. */
    @Test
    void a_failure_of_the_graph_of_one_table_does_not_name_the_list_s_functions() throws IOException {
        var file = model("lost.dmn", ABS, ADULT.replace("<text>true</text>", "<text>-</text>"));
        assertThatIllegalArgumentException().isThrownBy(() -> TableCompiler.compile(TableDefinition.dmn(file),
                listing().withFailOn(Severity.WARNING))).withMessageContaining("rule 2 can never be selected").withMessageEndingWith(asGraph(file)
                        + "; with <failOn> NONE, what can be evaluated is compiled.").withMessageNotContaining("add it to");
    }

    @Test
    void a_table_that_needs_its_model_is_compiled_beside_a_decision_that_calls_a_function() throws Exception {
        var file = model("rated.dmn", RATE, ADULT, TIER);
        var whole = TableCompiler.compile(TableDefinition.dmn(file), listing(LISTED));
        assertThat(whole.sources()).containsOnlyKeys("RatedModel", "RateInput", "Rate", "AdultInput", "Adult", "TierInput", "Tier",
                "RatedModelDecisions");
        assertThat(TableCompiler.compile(TableDefinition.dmn(file), listing().withFailOn(null)).sources()).containsKeys("Adult", "Tier")
                .doesNotContainKey("Rate");

        // named, it is a graph of its own, whose report has what the file's other decision needs
        var definition = named(file, "Adult");
        assertThat(TableCompiler.compile(definition, listing(LISTED)).report().issues()).isEmpty();
        assertThat(TableCompiler.compile(definition, listing().withFailOn(null)).report()).hasToString(UNLISTED_RATE);
        assertThatIllegalArgumentException().isThrownBy(() -> TableCompiler.compile(definition, listing())).withMessageContaining(UNLISTED_RATE
                + add() + asGraph(file));
    }

    @ParameterizedTest
    @EnumSource(Language.class)
    void the_classes_of_a_table_that_needs_its_model_give_what_it_gives(Language language) throws Exception {
        var options = listing("app.Counted.twice(double)").withLanguage(language);
        var classes = Files.createDirectories(directory.resolve("classes"));
        var classPath = List.of(NullMarkedClasses.engine(), NullMarkedClasses.jspecify(), classes);
        NullMarkedClasses.javac(classPath, classes, List.of(Files.writeString(directory.resolve("Counted.java"), COUNTED).toString(),
                ExternalFunctionSources.write(directory.resolve("generated"), options).toString()));
        var compiled = TableCompiler.compile(TableDefinition.dmn(model("adult.dmn", ABS, ADULT)), options);
        var sources = compiled.write(directory.resolve("generated"), classes).stream().map(Path::toString).filter(name -> !name.endsWith(".dmn"))
                .toList();
        if (language == Language.JAVA) {
            NullMarkedClasses.javac(classPath, classes, sources);
        } else {
            KotlinGeneratedSourcesTest.kotlinc(classPath, classes, sources);
        }

        try (var loader = new URLClassLoader(new URL[] {classes.toUri().toURL()}, JavaFunctionModelsTest.class.getClassLoader())) {
            var adult = TypedCheck.provided(loader, PACKAGE + ".AdultModelDecisions").getFirst();
            assertThat(adult.evaluate(loader, PACKAGE + ".AdultInput", BigDecimal.valueOf(20))).isEqualTo("yes");
            assertThat(adult.evaluate(loader, PACKAGE + ".AdultInput", BigDecimal.TEN)).isEqualTo("no");
        }
    }

    @Test
    void what_stays_rejected_has_its_table_compiled_alone_with_a_list_too() throws IOException {
        var pmml = model("pmml.dmn", RATE.replace(JAVA, "{pmml: {document: \"a\", model: \"b\"}}"), TIER);
        assertThat(TableCompiler.compile(TableDefinition.dmn(pmml), listing(LISTED)).className()).isEqualTo("Tier");
        assertThat(lines).containsExactly(pmml + ": its decision table is compiled alone, without its decision requirements graph, which uses "
                + "what Praecepta does not evaluate: " + IN_FEEL + "; a function in Java gives its 'class' and its 'method signature', each as a "
                + "string literal, and nothing else");

        // a function in the table's own text
        var cell = TableDefinition.dmn(model("cell.dmn", TIER.replace("&gt;= 65", "&gt; (function(x) external " + JAVA + ")(65)")));
        assertThatIllegalArgumentException().isThrownBy(() -> TableCompiler.compile(cell, listing(LISTED)))
                .withMessageContaining("an external function (Java or PMML), which Praecepta does not evaluate, by design")
                .withCauseInstanceOf(UnsupportedFeatureException.class);
    }

    /** A table compiled alone never needed the other tables of its file, so one that is not valid must not fail it now. */
    @Test
    void a_file_whose_graph_cannot_be_built_is_logged() throws IOException {
        var broken = TIER.replace("\"tier\"", "\"broken\"").replace("\"Tier\"", "\"Broken\"").replace("FIRST", "PRIORITY");
        var file = model("broken.dmn", TIER, broken);
        var definition = new TableDefinition(file, null, "Tier", null, null, List.of(), List.of());
        assertThat(TableCompiler.compile(definition, listing(LISTED)).className()).isEqualTo("Tier");
        assertThat(lines).singleElement().asString().startsWith(file + ": whether it defines Java functions that <externalFunctions> does not "
                + "list is not checked, because its decision requirements graph cannot be built: ");
        lines.clear();
        assertThat(TableCompiler.compile(definition, options()).className()).isEqualTo("Tier");
        assertThat(lines).isEmpty();
    }

    @Test
    void no_other_class_takes_the_name_of_the_class_that_calls_the_functions() throws IOException {
        var table = new TableDefinition(model("tier.dmn", TIER), "Praecepta Functions", null, null, null, List.of(), List.of());
        assertThat(TableCompiler.compile(table, options()).className()).isEqualTo("PraeceptaFunctions");
        assertThatIllegalArgumentException().isThrownBy(() -> TableCompiler.compile(table, listing(LISTED)))
                .withMessage("Table 'PraeceptaFunctions' generates the class PraeceptaFunctions, which calls the Java functions of "
                        + "<externalFunctions>; rename it");
        var decision = TableDefinition.dmn(model("rate.dmn", RATE.replace("\"Rate\"", "\"Praecepta Functions\"")));
        assertThatIllegalArgumentException().isThrownBy(() -> TableCompiler.compile(decision, listing(LISTED)))
                .withMessage("Decision model 'RatedModel' generates the class PraeceptaFunctions, which calls the Java functions of "
                        + "<externalFunctions>; rename it");

        // a class nested in the model class would hide it there
        var nested = TableDefinition.dmn(model("nested.dmn", """
                  <itemDefinition name="tLoan"><itemComponent name="years"><typeRef>number</typeRef></itemComponent></itemDefinition>
                  <inputData id="loan" name="Praecepta Functions"><variable name="Praecepta Functions" typeRef="tLoan"/></inputData>
                  <decision id="years" name="Years">
                    <informationRequirement><requiredInput href="#loan"/></informationRequirement>
                    <literalExpression><text>Praecepta Functions.years</text></literalExpression>
                  </decision>
                """));
        assertThat(TableCompiler.compile(nested, options()).sources().get("RatedModel")).contains("public record PraeceptaFunctions(");
        assertThat(TableCompiler.compile(nested, listing(LISTED)).sources().get("RatedModel")).contains("public record PraeceptaFunctionsValue(");
    }
}
