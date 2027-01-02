/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.InstanceOfAssertFactories.MAP;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.exceptions.UnsupportedFeatureException;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/** Decision graphs of models that define functions in Java: which are called, and what those not on the list block. */
class JavaFunctionsGraphTest {

    private static final ExternalFunctions EMPTY = ExternalFunctions.builder().build();
    private static final String NOT_LISTED = ", which the application has not listed";
    private static final String UNLISTED = "a.B.nope(int) with 1 parameter(s)" + NOT_LISTED;

    private final AtomicInteger calls = new AtomicInteger();
    /** One function, which adds 1 and counts its calls. */
    private final ExternalFunctions functions = ExternalFunctions.builder().add("a.B.next(int)", a -> {
        calls.incrementAndGet();
        return (int) a[0] + 1;
    }).build();

    // ---- models -----------------------------------------------------------------------------------------

    private static InputStream dmn(String elements) {
        return dmn("https://example.com/m", elements);
    }

    private static InputStream dmn(String namespace, String elements) {
        return new ByteArrayInputStream("""
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="%s">
                %s
                </definitions>""".formatted(namespace, elements).getBytes(StandardCharsets.UTF_8));
    }

    private static DecisionGraph graph(String elements, ExternalFunctions functions) {
        return DecisionGraph.builder().externalFunctions(functions).model(DmnReader.readModel(dmn(elements), null, functions))
                .logValidationReport(false).build();
    }

    private static String literal(String text) {
        return "<literalExpression><text>" + text.replace("<", "&lt;").replace(">", "&gt;") + "</text></literalExpression>";
    }

    /** The mapping of {@code a.B.<method>(int)}, as a boxed function has it. */
    private static String boxed(String method) {
        return "<formalParameter name=\"n\"/><context><contextEntry><variable name=\"class\"/>" + literal("\"a.B\"")
                + "</contextEntry><contextEntry><variable name=\"method signature\"/>" + literal("\"" + method + "(int)\"")
                + "</contextEntry></context>";
    }

    private static String feel(String method) {
        return "function(n) external {java: {class: \"a.B\", method signature: \"" + method + "(int)\"}}";
    }

    private static String requires(String... knowledge) {
        var requirements = new StringBuilder();
        for (var name : knowledge) {
            requirements.append("<knowledgeRequirement><requiredKnowledge href=\"#").append(name).append("\"/></knowledgeRequirement>");
        }
        return requirements.toString();
    }

    private static String decision(String name, String logic, String... knowledge) {
        return "<decision id=\"%s\" name=\"%s\"><variable name=\"%s\"/>%s%s</decision>".formatted(name, name, name, requires(knowledge), logic);
    }

    /** A business knowledge model in Java. */
    private static String knowledge(String name, String method) {
        return "<businessKnowledgeModel id=\"%s\" name=\"%s\"><variable name=\"%s\"/><encapsulatedLogic kind=\"Java\">%s</encapsulatedLogic>"
                .formatted(name, name, name, boxed(method)) + "</businessKnowledgeModel>";
    }

    /** A business knowledge model in FEEL, of one parameter {@code n}, that requires others. */
    private static String knowledgeInFeel(String name, String body, String... knowledge) {
        return ("<businessKnowledgeModel id=\"%s\" name=\"%s\"><variable name=\"%s\"/><encapsulatedLogic><formalParameter name=\"n\"/>%s"
                + "</encapsulatedLogic>%s</businessKnowledgeModel>").formatted(name, name, name, literal(body), requires(knowledge));
    }

    private static String table(String input, String cell, String output) {
        return """
                <decisionTable hitPolicy="FIRST"><input><inputExpression typeRef="number"><text>%s</text></inputExpression></input>
                <output typeRef="number"/><rule><inputEntry><text>%s</text></inputEntry><outputEntry><text>%s</text></outputEntry></rule>
                </decisionTable>""".formatted(input, cell.replace(">", "&gt;"), output);
    }

    private static String context(String name, String logic, String result) {
        return "<context><contextEntry><variable name=\"" + name + "\"/>" + logic + "</contextEntry><contextEntry>" + literal(result)
                + "</contextEntry></context>";
    }

    private static List<String> lines(DecisionGraph graph) {
        return graph.validationReport().issues().stream().map(Issue::toString).toList();
    }

    // ---- calling the functions on the list ----------------------------------------------------------------

    private static final String KNOWLEDGE = knowledge("next", "next");

    /** Every place a model may call a function from: each decision {@code D} gives 3. */
    private static List<String> shapes() {
        var one = "<inputData id=\"x\" name=\"x\"><variable name=\"x\" typeRef=\"number\"/></inputData>"
                + "<decision id=\"One\" name=\"One\"><variable name=\"One\" typeRef=\"number\"/>" + literal("1") + "</decision>";
        var readsOne = "<informationRequirement><requiredDecision href=\"#One\"/></informationRequirement>";
        return List.of(
                decision("D", literal("(" + feel("next") + ")(2)")),
                decision("D", literal("{f: " + feel("next") + ", r: f(n: 2)}.r")),
                decision("D", context("f", "<functionDefinition kind=\"Java\">" + boxed("next") + "</functionDefinition>", "f(2)")),
                decision("D", context("f", "<list><functionDefinition kind=\"Java\">" + boxed("next") + "</functionDefinition></list>", "f[1](2)")),
                decision("D", "<invocation><literalExpression><text>next</text></literalExpression><binding><parameter name=\"n\"/>"
                        + literal("2") + "</binding></invocation>", "next") + KNOWLEDGE,
                decision("D", literal("next(2)"), "next") + KNOWLEDGE,
                decision("D", literal("next(n: 2)"), "next") + KNOWLEDGE,
                decision("D", literal("sum(for n in [0, 1] return next(n))"), "next") + KNOWLEDGE,
                decision("D", literal("(function(f) f(2))(next)"), "next") + KNOWLEDGE,
                decision("D", literal("sort([1, 3, 2], function(a, b) next(a) > next(b))[1]"), "next") + KNOWLEDGE,
                decision("D", literal("list replace([9], function(item, n) next(item) = 10, 3)[1]"), "next") + KNOWLEDGE,
                decision("D", literal("if next(0) = 1 then 3 else 4"), "next") + KNOWLEDGE,
                decision("D", literal("twice(1)"), "twice") + knowledgeInFeel("twice", "next(next(n))", "next") + KNOWLEDGE,
                one + decision("D", readsOne + table("One", "> next(-1)", "3"), "next") + KNOWLEDGE,
                one + decision("D", readsOne + table("next(One)", "2", "3"), "next") + KNOWLEDGE,
                one + decision("D", readsOne + table("One", "-", "next(next(One))"), "next") + KNOWLEDGE,
                one + decision("D", readsOne + context("t", table("One", "> next(-1)", "next(2)"), "t"), "next") + KNOWLEDGE,
                decision("D", literal("S()"), "S") + "<decisionService id=\"S\" name=\"S\"><outputDecision href=\"#Out\"/></decisionService>"
                        + decision("Out", literal("next(2)"), "next") + KNOWLEDGE,
                decision("D", "<conditional><if>" + literal("next(0) = 1") + "</if><then>" + literal("next(2)") + "</then><else>" + literal("0")
                        + "</else></conditional>", "next") + KNOWLEDGE,
                decision("D", "<filter><in>" + literal("[3, 4]") + "</in><match>" + literal("next(item) = 4") + "</match></filter>", "next")
                        + KNOWLEDGE);
    }

    @Test
    void a_listed_function_runs_wherever_a_model_calls_it_and_only_when_it_is_evaluated() {
        for (var shape : shapes()) {
            calls.set(0);
            var graph = graph(shape, functions);
            assertThat(calls).as("reading and building: %s", shape).hasValue(0);
            assertThat(graph.validationReport().issues()).as(shape).isEmpty();
            assertThat(graph.canEvaluate("D")).isTrue();
            graph.requiredInputData("D");
            graph.type("D");
            assertThat(calls).as("asking about it: %s", shape).hasValue(0);

            var outcome = graph.evaluateWithErrors("D", Map.of());
            assertThat(outcome.errors()).as(shape).isEmpty();
            var value = outcome.value() instanceof List<?> list && list.size() == 1 ? list.getFirst() : outcome.value();
            assertThat((BigDecimal) value).as(shape).isEqualByComparingTo("3");
            assertThat(calls.get()).as(shape).isPositive();
        }
    }

    @Test
    void with_an_empty_list_each_of_those_decisions_is_blocked_and_no_other_way_to_it_is_left() {
        for (var shape : shapes()) {
            var graph = graph(shape, EMPTY);
            assertThat(graph.canEvaluate("D")).as(shape).isFalse();
            assertThat(graph.validationReport().issues()).as(shape).isNotEmpty().allSatisfy(
                    issue -> assertThat(issue.kind()).isEqualTo(Kind.EXTERNAL_FUNCTION));
            assertThatExceptionOfType(InvalidDecisionTableException.class).as(shape).isThrownBy(() -> graph.evaluate("D", Map.of()))
                    .withMessageStartingWith("Decision 'D' cannot be evaluated: ");
        }
    }

    /** The entries of a boxed context: one in Java, one in FEEL that invokes itself and it, and a table that reads what they give. */
    @Test
    void the_entries_of_a_boxed_context_define_functions_of_either_kind() {
        var entry = "<contextEntry><variable name=\"%s\"/>%s</contextEntry>";
        var java = entry.formatted("next", "<functionDefinition kind=\"Java\">" + boxed("next") + "</functionDefinition>");
        var count = entry.formatted("count", "<functionDefinition><formalParameter name=\"n\"/>"
                + literal("if n <= 0 then 0 else 2 + count(next(n - 2))") + "</functionDefinition>");
        var big = entry.formatted("big", "<decisionTable><input><inputExpression typeRef=\"boolean\"><text>total between 5 and 7</text>"
                + "</inputExpression></input><output/><rule><inputEntry><text>true</text></inputEntry><outputEntry><text>\"yes\"</text>"
                + "</outputEntry></rule></decisionTable>");
        var context = "<context>" + java + count + entry.formatted("total", literal("count(3)")) + big + "</context>";

        assertThat(graph(decision("D", context), functions).evaluate("D", Map.of())).asInstanceOf(MAP)
                .containsEntry("total", new BigDecimal(6)).containsEntry("big", "yes");
        assertThat(calls).hasValue(3);
        assertThat(graph(decision("D", context), EMPTY).validationReport().issues()).extracting(Issue::kind).containsExactly(Kind.EXTERNAL_FUNCTION);
    }

    @Test
    void without_a_list_each_of_those_models_is_rejected_when_read() {
        for (var shape : shapes()) {
            var dmn = dmn(shape);
            assertThatExceptionOfType(UnsupportedFeatureException.class).as(shape).isThrownBy(() -> DecisionGraph.read(dmn));
            assertThatExceptionOfType(UnsupportedFeatureException.class).as(shape).isThrownBy(() -> graph(shape, null));
        }
    }

    @Test
    void a_model_is_read_and_its_graph_built_with_one_list_in_one_call() {
        var graph = DecisionGraph.read(dmn(decision("D", literal("next(41)"), "next") + KNOWLEDGE), functions);

        assertThat(graph.evaluate("D", Map.of())).isEqualTo(BigDecimal.valueOf(42));
        assertThat(graph.invokeKnowledgeModel("next", Map.of("n", 1)).value()).isEqualTo(BigDecimal.TWO);
    }

    @Test
    void a_function_of_an_imported_model_is_called_or_reported_under_its_name_in_the_graph() {
        var main = """
                <import name="lib" namespace="https://example.com/lib" importType="https://www.omg.org/spec/DMN/20230324/MODEL/"/>
                <decision id="D" name="D"><knowledgeRequirement><requiredKnowledge href="https://example.com/lib#next"/></knowledgeRequirement>
                  %s</decision>""".formatted(literal("lib.next(2)"));
        DmnReader.ImportResolver library = (namespace, uri) -> dmn("https://example.com/lib", KNOWLEDGE + knowledge("other", "nope"));
        var graph = DecisionGraph.builder().externalFunctions(functions).model(DmnReader.readModel(dmn(main), library, functions))
                .logValidationReport(false).build();

        assertThat(graph.evaluate("D", Map.of())).isEqualTo(BigDecimal.valueOf(3));
        assertThat(lines(graph)).containsExactly("WARNING business knowledge model 'lib.other' defines the Java function " + UNLISTED
                + "; no decision needs it");
        var none = DecisionGraph.builder().externalFunctions(EMPTY).model(DmnReader.readModel(dmn(main), library, EMPTY))
                .logValidationReport(false).build();
        assertThat(lines(none)).hasSize(2).first().asString().startsWith("ERROR business knowledge model 'lib.next' defines the Java function");
        assertThat(none.canEvaluate("D")).isFalse();
    }

    @Test
    void an_argument_that_does_not_convert_to_a_primitive_type_gives_null_with_an_error_and_the_function_is_not_called() {
        var graph = graph(decision("D", literal("next(1.5)"), "next") + KNOWLEDGE, functions);

        var outcome = graph.evaluateWithErrors("D", Map.of());
        assertThat(outcome.value()).isNull();
        assertThat(outcome.errorsOf("D")).containsExactly("parameter 1 of the Java function a.B.next(int) does not take 1.5: not called");
        assertThat(calls).hasValue(0);
    }

    // ---- functions that are not on the list ---------------------------------------------------------------

    @Test
    void an_unlisted_function_that_no_decision_needs_is_a_warning_and_every_decision_is_evaluated() {
        var graph = graph(decision("D", literal("next(1)"), "next") + KNOWLEDGE + knowledge("unused", "nope")
                + knowledgeInFeel("alsoUnused", "unused(n)", "unused"), functions);

        assertThat(graph.validationReport().issues()).extracting(Issue::kind, Issue::severity)
                .containsExactly(tuple(Kind.UNUSED_EXTERNAL_FUNCTION, Severity.WARNING));
        assertThat(lines(graph)).containsExactly("WARNING business knowledge model 'unused' defines the Java function " + UNLISTED
                + "; no decision needs it");
        assertThat(graph.evaluate("D", Map.of())).isEqualTo(BigDecimal.TWO);
        var one = Map.<String, Object>of("n", 1);
        assertThatExceptionOfType(InvalidDecisionTableException.class).isThrownBy(() -> graph.invokeKnowledgeModel("unused", one))
                .withMessage("Business knowledge model 'unused' cannot be evaluated: business knowledge model 'unused' defines the Java function "
                        + UNLISTED);
        assertThatExceptionOfType(InvalidDecisionTableException.class).isThrownBy(() -> graph.invokeKnowledgeModel("alsoUnused", one))
                .withMessageContaining("requires business knowledge model 'unused', which cannot be evaluated");
    }

    @Test
    void an_unlisted_function_blocks_the_decisions_that_need_it_and_no_other() {
        var graph = graph("""
                <decision id="After" name="After"><informationRequirement><requiredDecision href="#Chain"/></informationRequirement>%s</decision>"""
                .formatted(literal("Chain"))
                + decision("Fine", literal("next(1)"), "next")
                + decision("Own", literal("{f: " + feel("nope") + "}.f"))
                + decision("Direct", literal("bad(1)"), "bad")
                + decision("Chain", literal("middle(1)"), "middle")
                + decision("ViaService", literal("S()"), "S")
                + "<decisionService id=\"S\" name=\"S\"><outputDecision href=\"#Direct\"/></decisionService>"
                + KNOWLEDGE + knowledge("bad", "nope") + knowledgeInFeel("middle", "bad(n)", "bad"), functions);

        assertThat(lines(graph)).containsExactly(
                "ERROR business knowledge model 'bad' defines the Java function " + UNLISTED,
                "ERROR decision 'Own' defines the Java function " + UNLISTED);
        assertThat(graph.decisions()).filteredOn(graph::canEvaluate).containsExactly("Fine");
        assertThat(graph.evaluate("Fine", Map.of())).isEqualTo(BigDecimal.TWO);
        for (var decision : List.of("After", "Own", "Direct", "Chain", "ViaService")) {
            assertThatExceptionOfType(InvalidDecisionTableException.class).as(decision).isThrownBy(() -> graph.evaluate(decision, Map.of()));
        }
        assertThatExceptionOfType(InvalidDecisionTableException.class).isThrownBy(() -> graph.evaluate("Direct", Map.of()))
                .withMessageContaining("the Java function " + UNLISTED);
        assertThatExceptionOfType(InvalidDecisionTableException.class).isThrownBy(() -> graph.evaluateService("S", Map.of()))
                .withMessageContaining("it evaluates decision 'Direct', which cannot be evaluated");
    }

    @Test
    void an_unlisted_function_blocks_its_decision_whatever_the_types_of_its_parameters() {
        var logic = literal("{f: " + feel("nope").replace("(n)", "(n: tNope)") + ", r: f(1)}.r");
        var graph = graph(decision("D", logic) + decision("After", literal("k(1)"), "k") + knowledgeInFeel("k", "(" + feel("nope")
                .replace("(n)", "(n: tNope)") + ")(n)"), EMPTY);

        assertThat(graph.validationReport().issues()).filteredOn(issue -> issue.kind() == Kind.EXTERNAL_FUNCTION).extracting(Issue::toString)
                .containsExactly("ERROR business knowledge model 'k' defines the Java function " + UNLISTED,
                        "ERROR decision 'D' defines the Java function " + UNLISTED);
        assertThat(graph.canEvaluate("D")).isFalse();
        assertThat(graph.canEvaluate("After")).isFalse();
    }

    // ---- functions that evaluate rules --------------------------------------------------------------------

    @Test
    void a_model_cannot_change_what_a_functions_own_rules_answer_by_calling_it_near_the_limit_of_nesting() {
        // the application's own model, with a table and without: whatever is asked is blocked
        var recursion = knowledgeInFeel("b", "if n = 0 then 1 else b(n - 1)", "b");
        var own = graph(decision("Blocked", literal("b(20)"), "b") + decision("Table", table("b(20)", "1", "1"), "b") + recursion, null);
        var swallowed = new AtomicInteger();
        var asking = ExternalFunctions.builder().add("a.B.next(int)", a -> {
            var decision = (int) a[0] == 0 ? "Blocked" : "Table";
            var blocked = own.evaluate(decision, Map.of());
            swallowed.addAndGet(blocked == null ? 1 : 0);
            return blocked == null;
        }).build();

        for (int which = 0; which < 2; which++) {
            swallowed.set(0);
            for (int depth = 0; depth < 150; depth += 2) {
                var graph = graph(decision("D", literal("g(" + depth + ")"), "g")
                        + knowledgeInFeel("g", "if n = 0 then next(%d) else g(n - 1)".formatted(which), "g", "next") + KNOWLEDGE, asking);
                int before = swallowed.get();
                var evaluation = graph.evaluateWithErrors("D", Map.of());
                assertThat(evaluation.value()).as("decision %d at depth %d", which, depth).isIn(false, null);
                if (swallowed.get() > before) {
                    assertThat(evaluation.errors()).extractingByKey("D").asString()
                            .contains("the Java function a.B.next(int) evaluated rules beyond");
                }
            }
            assertThat(swallowed.get()).as("the rules that reached the limit").isPositive();
        }
    }

    @ParameterizedTest
    @CsvSource({"next(int), 2", "next(int), 0", "next( int), 1", "Next(int), 1", "next(long), 1"})
    void another_spelling_or_number_of_parameters_is_reported_and_blocks_in_the_same_words(String signature, int parameters) {
        var formal = new StringBuilder();
        for (int i = 0; i < parameters; i++) {
            formal.append("<formalParameter name=\"p").append(i).append("\"/>");
        }
        var logic = boxed("next").replace("<formalParameter name=\"n\"/>", formal).replace("next(int)", signature);
        var graph = graph(decision("D", literal("f(1)"), "f") + decision("Fine", literal("1"))
                + "<businessKnowledgeModel id=\"f\" name=\"f\"><variable name=\"f\"/><encapsulatedLogic kind=\"Java\">" + logic
                + "</encapsulatedLogic></businessKnowledgeModel>", functions);

        assertThat(lines(graph)).containsExactly("ERROR business knowledge model 'f' defines the Java function a.B.%s with %d parameter(s)%s"
                .formatted(signature, parameters, NOT_LISTED));
        assertThat(graph.canEvaluate("D")).isFalse();
        assertThat(graph.canEvaluate("Fine")).isTrue();
    }

    @Test
    void fail_on_counts_a_needed_function_as_an_error_and_an_unused_one_as_a_warning() {
        var needed = DmnReader.readModel(dmn(decision("D", literal("f(1)"), "f") + knowledge("f", "nope")), null, EMPTY);
        var unused = DmnReader.readModel(dmn(decision("D", literal("1")) + knowledge("f", "nope")), null, EMPTY);

        assertThatExceptionOfType(InvalidDecisionTableException.class).isThrownBy(() -> failOn(needed, Severity.ERROR))
                .withMessageContaining("ERROR business knowledge model 'f' defines the Java function");
        assertThat(failOn(unused, Severity.ERROR).evaluate("D", Map.of())).isEqualTo(BigDecimal.ONE);
        assertThatExceptionOfType(InvalidDecisionTableException.class).isThrownBy(() -> failOn(unused, Severity.WARNING))
                .withMessageContaining("no decision needs it");
    }

    private static DecisionGraph failOn(DecisionModel model, Severity severity) {
        return DecisionGraph.builder().externalFunctions(EMPTY).model(model).failOn(severity).logValidationReport(false).build();
    }

    @Test
    void a_graph_given_no_list_reports_what_its_model_was_read_with_as_not_evaluated() {
        var xml = decision("D", literal("next(1)"), "next") + KNOWLEDGE + decision("Own", literal(feel("next")));
        var model = DmnReader.readModel(dmn(xml), null, functions);

        for (var builder : List.of(DecisionGraph.builder(), DecisionGraph.builder().externalFunctions(functions).externalFunctions(null))) {
            var graph = builder.model(model).logValidationReport(false).build();
            assertThat(graph.validationReport().issues()).extracting(Issue::kind).containsExactly(Kind.UNSUPPORTED_FEATURE, Kind.UNSUPPORTED_FEATURE);
            assertThat(graph.decisions()).noneMatch(graph::canEvaluate);
        }
        assertThat(calls).hasValue(0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"cell", "input", "output"})
    void a_table_built_in_code_has_no_list_for_its_own_text(String part) {
        var invoked = "(" + feel("next") + ")(1)";
        var column = part.equals("input") ? invoked : "x";
        var output = new PraeceptaOutput(Map.of(), Map.of(), Map.of("o", part.equals("output") ? invoked : "x + 1"));
        var rule = new Praeceptum(1, new PraeceptaInput(Map.of(column, part.equals("cell") ? "> " + invoked : "-")), output);
        var with = new DecisionTable("D", HitPolicy.FIRST, null, List.of(new DecisionTable.InputColumn(column, ColumnType.NUMBER)),
                List.of(new DecisionTable.OutputColumn("o", ColumnType.NUMBER)), List.of(rule), true);

        for (var logic : List.<DecisionLogic>of(new DecisionLogic.Table(with),
                new DecisionLogic.Context(List.of(new DecisionLogic.ContextEntry("t", new DecisionLogic.Table(with))), null, FeelType.ANY))) {
            var builder = DecisionGraph.builder().externalFunctions(functions).inputData("x", FeelType.ANY).logValidationReport(false)
                    .decision(new DecisionModel.Decision("D", List.of(), List.of("x"), logic));
            assertThatExceptionOfType(InvalidDecisionTableException.class).isThrownBy(builder::build)
                    .withMessageContaining("an external function (Java or PMML), which Praecepta does not evaluate, by design");
        }
        assertThat(calls).hasValue(0);
    }

    /** Never on a list, and named by the model below: nothing loads it, which would run its static initializer. */
    private static final class Trap {
        static {
            LOADED.set(true);
        }

        public static boolean run() {
            return true;
        }
    }

    private static final AtomicBoolean LOADED = new AtomicBoolean();

    @Test
    void a_class_that_a_model_names_is_never_loaded_and_a_model_cannot_tell_whether_it_exists() {
        var exists = JavaFunctionsGraphTest.class.getName() + "$Trap";
        var model = "<decision id=\"D\" name=\"D\"><context><contextEntry><variable name=\"f\"/><functionDefinition kind=\"Java\"><context>"
                + "<contextEntry><variable name=\"class\"/>%s</contextEntry><contextEntry><variable name=\"method signature\"/>" + literal("\"run()\"")
                + "</contextEntry></context></functionDefinition></contextEntry><contextEntry>" + literal("f()")
                + "</contextEntry></context></decision>";

        var dmn = dmn(model.formatted(literal("\"" + exists + "\"")));
        assertThatExceptionOfType(UnsupportedFeatureException.class).isThrownBy(() -> DecisionGraph.read(dmn));
        for (var list : List.of(EMPTY, functions)) {
            var there = graph(model.formatted(literal("\"" + exists + "\"")), list);
            var missing = graph(model.formatted(literal("\"" + exists.replace("Trap", "None") + "\"")), list);
            assertThatExceptionOfType(InvalidDecisionTableException.class).isThrownBy(() -> there.evaluate("D", Map.of()));
            assertThat(lines(there)).singleElement().isEqualTo(lines(missing).getFirst().replace("$None", "$Trap"));
        }
        assertThat(LOADED).isFalse();
        assertThat(Trap.run()).isTrue();
        assertThat(LOADED).as("the class leaves its trace when something does load it").isTrue();
    }

    @Test
    void what_a_model_writes_does_not_break_a_line_of_the_report() {
        var hidden = "function(n) external {java: {class: \"a\\nERROR b\\u2028\", method signature: \"f()\"}}";
        var graph = graph(decision("D", literal(hidden)), EMPTY);

        assertThat(lines(graph)).containsExactly("ERROR decision 'D' defines the Java function a\uFFFDERROR b\uFFFD.f() with 1 parameter(s)"
                + NOT_LISTED);
    }
}
