/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.ref.WeakReference;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.HitPolicyViolationException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;
import io.github.brunopacheco1.praecepta.engine.feel.FeelFunction;

/**
 * The scratch space a platform thread reuses from one evaluation to the next (#208): a decision table's matching rules,
 * a graph's slots and the root of a FEEL evaluation. An evaluation that fails halfway leaves nothing behind, one that
 * starts another on the same thread shares nothing with it, and a function value keeps the values it was given.
 */
class ScratchReuseTest {

    record Order(String country, String segment) {
    }

    // country  segment → grade
    // PT       -         A      (rule 10)
    // PT,ES    SMB       B      (rule 20)
    private static final List<Praeceptum> RULES = List.of(rule(10, "PT", null, "A"), rule(20, "PT,ES", "SMB", "B"));

    // ---- decision tables -----------------------------------------------------------------------

    @Test
    void an_engine_evaluates_alike_after_an_evaluation_that_failed() {
        var engine = engine(HitPolicy.UNIQUE, Order::country).build();

        var violating = new Order("PT", "SMB");
        assertThatThrownBy(() -> engine.evaluateOne(violating)).isInstanceOf(HitPolicyViolationException.class);
        assertThat(engine.evaluateOne(new Order("ES", "SMB"))).isEqualTo("B");
        assertThat(engine.evaluateOne(new Order("FR", "SMB"))).isNull();
        assertThat(engine.evaluate(new Order("PT", "CORP"))).containsExactly("A");
    }

    @Test
    void an_engine_evaluates_alike_after_reading_an_input_failed() {
        var engine = engine(HitPolicy.FIRST, order -> {
            if ("FAIL".equals(order.country())) {
                throw new IllegalStateException("the getter fails");
            }
            return order.country();
        }).build();

        var failing = new Order("FAIL", "SMB");
        assertThatThrownBy(() -> engine.evaluateOne(failing)).isInstanceOf(IllegalStateException.class);
        assertThat(engine.evaluateOne(new Order("ES", "SMB"))).isEqualTo("B");
        assertThat(engine.evaluateOne(new Order("FR", "SMB"))).isNull();
    }

    @Test
    void an_evaluation_that_an_engine_starts_while_it_matches_shares_no_scratch_with_it() {
        // reading the country of NESTED evaluates the same engine for FR, which matches nothing: had the two shared their
        // matching rules, the outer evaluation would find none either
        var self = new AtomicReference<PraeceptaEngine<Order, String>>();
        var inner = new ArrayList<String>();
        var engine = engine(HitPolicy.COLLECT, order -> {
            if ("NESTED".equals(order.segment())) {
                inner.addAll(self.get().evaluate(new Order("FR", "CORP")));
                inner.addAll(self.get().evaluate(new Order("ES", "SMB")));
            }
            return order.country();
        }).build();
        self.set(engine);

        assertThat(engine.evaluate(new Order("PT", "NESTED"))).containsExactly("A");
        assertThat(inner).containsExactly("B");
        assertThat(engine.evaluate(new Order("PT", "SMB"))).containsExactly("A", "B");
    }

    // ---- decision graphs -----------------------------------------------------------------------

    @Test
    void a_graph_evaluates_alike_after_an_evaluation_that_failed() {
        // Band is UNIQUE and its rules overlap above 100
        var graph = DecisionGraph.builder()
                .logValidationReport(false)
                .inputData("Age", ColumnType.NUMBER)
                .decision(Tables.table("Band", "UNIQUE", List.of("Age:number"), List.of("Band:string"),
                        List.of(List.of("[0..200]", "\"young\""), List.of("> 100", "\"old\""))))
                .literalDecision("Label", "\"band \" + Band")
                .literalDecision("Echo", "Age")
                .build();

        var tooOld = Map.<String, Object>of("Age", 150);
        assertThatThrownBy(() -> graph.evaluate("Label", tooOld)).isInstanceOf(HitPolicyViolationException.class);
        assertThat(graph.evaluate("Echo", Map.of())).isNull();
        assertThat(graph.evaluate("Label", Map.of("Age", 5))).isEqualTo("band young");
        assertThatThrownBy(() -> graph.evaluateWithErrors("Label", tooOld)).isInstanceOf(HitPolicyViolationException.class);
        assertThat(graph.evaluateWithErrors("Label", Map.of("Age", 7)).value()).isEqualTo("band young");
        assertThat(graph.evaluate(List.of("Echo", "Label"), Map.of("Age", 9))).containsExactly(Map.entry("Echo", new BigDecimal("9")),
                Map.entry("Label", "band young"));
    }

    @Test
    void decision_services_and_knowledge_models_that_evaluate_the_graph_again_share_no_scratch_with_it() throws Exception {
        // a decision invokes decision services, which evaluate decisions of the same graph; a business knowledge model
        // invokes itself, and one's decision table is evaluated from within the FEEL that invokes it
        var cases = List.of(
                new Case("services.dmn", "Quote", Map.of()),
                new Case("knowledge.dmn", "Months Factorial", Map.of("Months", 6)),
                new Case("knowledge.dmn", "Rounded Payment", Map.of("Principal", 24000, "Rate", new BigDecimal("0.06"), "Months", 24)),
                new Case("nested-tables.dmn", "Greeting", Map.of("Person", Map.of("Name", "Eve", "Gender", "Female"))),
                new Case("nested-tables.dmn", "Person's description", Map.of("Person", Map.of("Name", "Bob", "Gender", "Male"))));
        var expected = new HashMap<Case, Object>();
        for (var c : cases) {
            expected.put(c, onVirtualThread(() -> c.graph().evaluate(c.decision(), c.inputData()))); // no scratch there
        }
        for (int round = 0; round < 3; round++) {
            for (var c : cases) {
                assertThat(c.graph().evaluate(c.decision(), c.inputData())).as("%s, round %d", c, round).isEqualTo(expected.get(c));
            }
        }
    }

    @Test
    void a_decision_service_invoked_from_outside_evaluates_alike_again_and_again() {
        var graph = graph("services.dmn");
        var arguments = Map.<String, Object>of("Price", 4, "Quantity", 5, "Discount", new BigDecimal("0.25"));
        var first = graph.evaluateService("Pricing", arguments);

        for (int i = 0; i < 3; i++) {
            assertThat(graph.evaluateService("Pricing", arguments)).isEqualTo(first);
            assertThat(graph.evaluate("Net", Map.of("Price", 4, "Quantity", 5))).isEqualTo(new BigDecimal("20"));
        }
    }

    @Test
    void a_function_a_decision_gives_keeps_the_values_of_its_own_evaluation() {
        var graph = DecisionGraph.builder()
                .logValidationReport(false)
                .inputData("Step", ColumnType.NUMBER)
                .literalDecision("Adder", "function(x) x + Step")
                .build();

        var addOne = (FeelFunction) graph.evaluate("Adder", Map.of("Step", 1));
        var addHundred = (FeelFunction) graph.evaluate("Adder", Map.of("Step", 100));
        graph.evaluate("Adder", Map.of());

        assertThat(addOne.invoke(List.of(1), null)).isEqualTo(new BigDecimal("2"));
        assertThat(addHundred.invoke(List.of(1), null)).isEqualTo(new BigDecimal("101"));
    }

    @Test
    void graphs_evaluate_alike_on_many_platform_and_virtual_threads_at_once() throws Exception {
        var graph = graph("knowledge.dmn");
        var tasks = new ArrayList<Callable<Object>>();
        for (int months = 1; months <= 40; months++) {
            var inputData = Map.<String, Object>of("Months", months % 10 + 1);
            tasks.add(() -> graph.evaluate("Months Factorial", inputData));
        }
        var expected = new ArrayList<>();
        for (var task : tasks) {
            expected.add(task.call());
        }
        try (var platform = Executors.newFixedThreadPool(4); var virtual = Executors.newVirtualThreadPerTaskExecutor()) {
            var onPlatform = platform.invokeAll(tasks);
            var onVirtual = virtual.invokeAll(tasks);
            for (int i = 0; i < tasks.size(); i++) {
                assertThat(onPlatform.get(i).get()).isEqualTo(expected.get(i));
                assertThat(onVirtual.get(i).get()).isEqualTo(expected.get(i));
            }
        }
    }

    /**
     * A COLLECT table whose output entries invoke a business knowledge model that is a decision table of as many words of
     * matching rules: the outer table, collecting its matches, does not read the inner table's, which match in an array
     * of their own while the outer one holds its own.
     */
    @Test
    void a_table_whose_outputs_invoke_a_table_of_as_many_words_keeps_its_own_matches() {
        var graph = graph("nested-collect.dmn");
        for (int round = 0; round < 3; round++) {
            assertThat(graph.evaluate("All", Map.of("X", 5))).as("round %d", round).isEqualTo(List.of("a low", "c high", "d"));
            assertThat(graph.evaluate("All", Map.of("X", -1))).as("round %d", round).isEqualTo(List.of("b"));
        }
    }

    /** A table of more than {@link Scratch#MAX_WORDS} words of rules matches in an array allocated for each evaluation. */
    @Test
    void a_table_of_more_rules_than_the_scratch_keeps_evaluates_alike_again_and_again() {
        int rules = Scratch.MAX_WORDS * 64 + 10;
        var rows = new ArrayList<List<String>>();
        for (int rule = 0; rule < rules; rule++) {
            rows.add(List.of(String.valueOf(rule), "\"r" + rule + "\""));
        }
        var graph = DecisionGraph.builder()
                .logValidationReport(false)
                .inputData("X", ColumnType.NUMBER)
                .decision(Tables.table("Big", "FIRST", List.of("X:number"), List.of("Big:string"), rows))
                .literalDecision("Label", "\"rule \" + Big")
                .build();
        for (int round = 0; round < 3; round++) {
            assertThat(graph.evaluate("Label", Map.of("X", rules - 1))).isEqualTo("rule r" + (rules - 1));
            assertThat(graph.evaluate("Label", Map.of("X", 0))).isEqualTo("rule r0");
            assertThat(graph.evaluate("Big", Map.of("X", rules))).isNull();
        }
    }

    /**
     * A business knowledge model that invokes itself evaluates as deep as the nesting allows, {@code factorial(113)}, and
     * no deeper: {@code factorial(114)} is null, with an error. Evaluation after evaluation, as each gives its nesting
     * back.
     */
    @Test
    void a_recursive_knowledge_model_evaluates_up_to_the_nesting_limit_and_no_deeper() {
        var graph = graph("knowledge.dmn");
        for (int round = 0; round < 3; round++) {
            var deepest = graph.evaluateWithErrors("Months Factorial", Map.of("Months", 113));
            assertThat(deepest.value()).as("round %d", round).isNotNull();
            assertThat(deepest.errors()).isEmpty();
            var deeper = graph.evaluateWithErrors("Months Factorial", Map.of("Months", 114));
            assertThat(deeper.value()).isNull();
            assertThat(deeper.errors().get("Months Factorial")).first().asString()
                    .isEqualTo("functions invoke one another more deeply than Praecepta evaluates (800 levels)");
        }
    }

    /**
     * The thread keeps no value of an evaluation once it is done: an input a graph or an expression was given can be
     * collected (best effort: the garbage collector is asked a bounded number of times).
     */
    @Test
    void the_thread_keeps_no_value_of_an_evaluation() throws InterruptedException {
        var graph = DecisionGraph.builder()
                .logValidationReport(false)
                .inputData("Text", ColumnType.STRING)
                .literalDecision("Length", "string length(Text)")
                .build();
        assertThat(collected(evaluatedByGraph(graph))).as("an input of a graph's evaluation").isTrue();
        assertThat(collected(evaluatedByExpression())).as("a value given to an expression").isTrue();
    }

    /** Evaluates a graph on a new string, and gives a weak reference to it alone. */
    private static WeakReference<String> evaluatedByGraph(DecisionGraph graph) {
        var text = new String(new char[] {'a', 'b', 'c'});
        assertThat(graph.evaluate("Length", Map.of("Text", text))).isEqualTo(new BigDecimal(3));
        return new WeakReference<>(text);
    }

    /** Evaluates an expression on a new string, and gives a weak reference to it alone. */
    private static WeakReference<String> evaluatedByExpression() {
        var text = new String(new char[] {'a', 'b'});
        assertThat(FeelExpression.parse("string length(s)", List.of("s")).evaluate(name -> text)).isEqualTo(new BigDecimal(2));
        return new WeakReference<>(text);
    }

    /** Whether the referent is collected, asking the garbage collector up to 50 times. */
    private static boolean collected(WeakReference<?> reference) {
        for (int attempt = 0; attempt < 50 && reference.get() != null; attempt++) {
            System.gc();
            LockSupport.parkNanos(20_000_000L); // time for the collector to clear the reference
        }
        return reference.get() == null;
    }

    // ---- FEEL ------------------------------------------------------------------------------

    @Test
    void a_feel_evaluation_starts_afresh_after_one_that_went_beyond_its_limits() {
        var endless = FeelExpression.parse("for i in 1..1000, j in 1..1001 return i");
        var errors = new ArrayList<String>();
        assertThat(endless.evaluate(name -> null, errors::add)).isNull();
        assertThat(errors).anyMatch(error -> error.contains("steps"));
        int reported = errors.size();

        var sum = FeelExpression.parse("sum(for i in 1..1000 return i)");
        var none = new ArrayList<String>();
        assertThat(sum.evaluate(name -> null, none::add)).isEqualTo(new BigDecimal("500500"));
        assertThat(none).isEmpty();
        assertThat(errors).as("an evaluation reports to its own listener only").hasSize(reported);
    }

    @Test
    void a_feel_evaluation_starts_afresh_after_one_whose_values_failed() {
        var expression = FeelExpression.parse("a + 1");
        assertThatThrownBy(() -> expression.evaluate(name -> {
            throw new IllegalStateException("no " + name);
        })).isInstanceOf(IllegalStateException.class);

        var errors = new ArrayList<String>();
        assertThat(expression.evaluate(name -> BigDecimal.ONE, errors::add)).isEqualTo(new BigDecimal("2"));
        assertThat(FeelExpression.parse("\"a\" + 1").evaluate(name -> null, null)).isNull();
        assertThat(errors).as("a later evaluation reports nothing here").isEmpty();
    }

    @Test
    void a_feel_evaluation_that_its_values_start_shares_nothing_with_it() {
        // reading a evaluates two expressions on the same thread; the outer one then reads b, and reports an error
        var inner = FeelExpression.parse("b * 2 + \"x\"");
        var innerErrors = new ArrayList<String>();
        var outer = FeelExpression.parse("{sum: a + b, odd: \"x\" + 1}.sum", List.of("a", "b"));
        var outerErrors = new ArrayList<String>();

        var value = outer.evaluate(name -> {
            if (name.equals("b")) {
                return new BigDecimal("1");
            }
            inner.evaluate(other -> BigDecimal.TEN, innerErrors::add); // an error, reported to the inner listener
            return FeelExpression.parse("b * 2", List.of("b")).evaluate(other -> new BigDecimal("5"));
        }, outerErrors::add);

        assertThat(value).isEqualTo(new BigDecimal("11"));
        assertThat(innerErrors).hasSize(1);
        assertThat(outerErrors).hasSize(1);
    }

    @Test
    void a_function_value_keeps_the_values_of_the_evaluation_that_made_it() {
        var expression = FeelExpression.parse("function(x) x + a", List.of("a"));
        var addOne = (FeelFunction) expression.evaluate(name -> BigDecimal.ONE);
        var addTen = (FeelFunction) expression.evaluate(name -> BigDecimal.TEN);
        FeelExpression.parse("a * 3", List.of("a")).evaluate(name -> new BigDecimal("1000"));

        assertThat(addOne.invoke(List.of(1), null)).isEqualTo(new BigDecimal("2"));
        assertThat(addTen.invoke(List.of(1), null)).isEqualTo(new BigDecimal("11"));
    }

    // ---- fixtures ------------------------------------------------------------------------------

    private record Case(String file, String decision, Map<String, Object> inputData) {
        DecisionGraph graph() {
            return GRAPHS.computeIfAbsent(file, ScratchReuseTest::graph);
        }
    }

    private static final Map<String, DecisionGraph> GRAPHS = new ConcurrentHashMap<>();

    private static DecisionGraph graph(String file) {
        try (var dmn = ScratchReuseTest.class.getResourceAsStream("/dmn/graph/" + file)) {
            return DecisionGraph.builder().model(DmnReader.readModel(dmn)).logValidationReport(false).build();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Object onVirtualThread(Callable<Object> task) throws InterruptedException, ExecutionException {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            return executor.submit(task).get();
        }
    }

    private static PraeceptaEngine.Builder<Order, String> engine(HitPolicy policy, Function<Order, String> country) {
        return PraeceptaEngine.<Order, String>builder()
                .hitPolicy(policy)
                .input("country", country)
                .input("segment", Order::segment)
                .logValidationReport(false)
                .output(output -> output.values().get("grade"))
                .rules(RULES);
    }

    private static Praeceptum rule(int id, String country, String segment, String grade) {
        var cells = new HashMap<String, String>();
        cells.put("country", country);
        cells.put("segment", segment);
        return new Praeceptum(id, new PraeceptaInput(cells), new PraeceptaOutput(Map.of("grade", grade)));
    }
}
