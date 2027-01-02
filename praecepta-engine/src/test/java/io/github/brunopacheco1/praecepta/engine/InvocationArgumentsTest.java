/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidInputException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;
import io.github.brunopacheco1.praecepta.engine.feel.YearsAndMonths;

/**
 * The Java values the three ways into a graph take: a decision's input data, a decision service's arguments and a
 * business knowledge model's. All three take the same forms of a value; an invocation also converts as FEEL binds its
 * arguments (DMN 1.5, 10.3.2.9.4), and gives null with an error for a value that does not conform.
 */
class InvocationArgumentsTest {

    private static final FeelType NUMBER = FeelType.of(ColumnType.NUMBER);
    private static final FeelType STRING = FeelType.of(ColumnType.STRING);
    private static final FeelType DATE = FeelType.of(ColumnType.DATE);
    private static final FeelType DATE_TIME = FeelType.of(ColumnType.DATE_TIME);
    private static final FeelType PERSON = context("age", NUMBER, "name", STRING, "born", DATE);
    private static final FeelType FAMILY = context("head", PERSON, "ages", FeelType.listOf(ColumnType.NUMBER));
    private static final LocalDate DAY = LocalDate.of(2026, 1, 31);

    private static FeelType context(Object... components) {
        var types = new LinkedHashMap<String, FeelType>();
        for (int i = 0; i + 1 < components.length; i += 2) {
            types.put((String) components[i], (FeelType) components[i + 1]);
        }
        return new FeelType.Context(types);
    }

    private static Map<String, Object> map(Object... entries) {
        var map = new HashMap<String, Object>();
        for (int i = 0; i + 1 < entries.length; i += 2) {
            map.put((String) entries[i], entries[i + 1]);
        }
        return map;
    }

    private static BigDecimal number(String text) {
        return new BigDecimal(text);
    }

    /** A graph whose decision, decision service and business knowledge model each give back the value of {@code p}, of a type. */
    private static DecisionGraph graph(FeelType type) {
        var decision = new DecisionModel.Decision("d", List.of(), List.of("p"), new DecisionLogic.LiteralExpression("p"));
        var service = new DecisionModel.DecisionService("s", List.of("d"), List.of(), List.of(), List.of("p"), FeelType.ANY);
        var knowledge = new DecisionModel.BusinessKnowledgeModel("k", List.of(), new DecisionLogic.FunctionDefinition(
                List.of(new DecisionLogic.Parameter("p", type)), new DecisionLogic.LiteralExpression("p"), FeelType.ANY));
        return DecisionGraph.builder().logValidationReport(false).model(new DecisionModel("M", List.of(new DecisionModel.InputData("p", type)),
                List.of(decision), List.of(knowledge), List.of(service), Map.of())).build();
    }

    static Stream<Arguments> values_every_way_in_takes() {
        var adaGiven = map("age", 36, "name", "Ada", "born", DAY);
        var ada = map("age", number("36"), "name", "Ada", "born", DAY);
        return Stream.of(
                arguments("an Integer", NUMBER, 5, number("5")),
                arguments("a Long", NUMBER, 5L, number("5")),
                arguments("a Double", NUMBER, 0.5, number("0.5")),
                arguments("a number as text", NUMBER, "5", number("5")),
                arguments("blank text, which is missing", NUMBER, "  ", null),
                arguments("null", NUMBER, null, null),
                arguments("blank text of a string, which is text", STRING, "", ""),
                arguments("a date as text", DATE, "2026-01-31", DAY),
                arguments("a time as text", FeelType.of(ColumnType.TIME), "10:30:00", LocalTime.of(10, 30)),
                arguments("a Period", FeelType.of(ColumnType.YEAR_MONTH_DURATION), Period.ofMonths(14), YearsAndMonths.of(Period.ofMonths(14))),
                arguments("a Duration", FeelType.of(ColumnType.DAY_TIME_DURATION), Duration.ofDays(2), Duration.ofDays(2)),
                arguments("an OffsetDateTime", DATE_TIME, OffsetDateTime.of(DAY, LocalTime.NOON, ZoneOffset.UTC),
                        OffsetDateTime.of(DAY, LocalTime.NOON, ZoneOffset.UTC).toZonedDateTime()),
                arguments("an Integer within a context", PERSON, adaGiven, ada),
                arguments("a context without a declared entry", PERSON, map("age", 36), map("age", number("36"), "name", null, "born", null)),
                arguments("an empty context", PERSON, Map.of(), map("age", null, "name", null, "born", null)),
                arguments("text within a context", PERSON, map("age", "36", "name", "Ada", "born", "2026-01-31"), ada),
                arguments("blank text within a context", PERSON, map("age", "", "name", "Ada", "born", DAY),
                        map("age", null, "name", "Ada", "born", DAY)),
                arguments("an entry the type does not declare, left out", PERSON, map("age", 36, "name", "Ada", "born", DAY, "shoe", 38), ada),
                arguments("a context within a context", FAMILY, map("head", map("age", 36), "ages", List.of(1, 2L)),
                        map("head", map("age", number("36"), "name", null, "born", null), "ages", List.of(number("1"), number("2")))),
                arguments("a list of Integers", FeelType.listOf(ColumnType.NUMBER), List.of(1, 2), List.of(number("1"), number("2"))),
                arguments("a list of text and a null", FeelType.listOf(ColumnType.NUMBER), Arrays.asList("1", null),
                        Arrays.asList(number("1"), null)),
                arguments("a list of one", FeelType.listOf(ColumnType.NUMBER), List.of(1), List.of(number("1"))),
                arguments("an empty list", FeelType.listOf(ColumnType.NUMBER), List.of(), List.of()),
                arguments("a set", FeelType.listOf(ColumnType.NUMBER), Set.of(1), List.of(number("1"))),
                arguments("a list of contexts", new FeelType.ListOf(PERSON), List.of(adaGiven, map("age", 1)),
                        List.of(ada, map("age", number("1"), "name", null, "born", null))),
                arguments("a list of one list", new FeelType.ListOf(FeelType.listOf(ColumnType.NUMBER)), List.of(List.of(1, 2)),
                        List.of(List.of(number("1"), number("2")))),
                arguments("Integers within a value of any type", FeelType.ANY, map("a", 1, "b", List.of(2, map("c", 3L))),
                        map("a", number("1"), "b", List.of(number("2"), map("c", number("3"))))),
                arguments("text of any type, which stays text", FeelType.ANY, "5", "5"),
                arguments("a list of one of any type, which stays a list", FeelType.ANY, List.of(1), List.of(number("1"))),
                arguments("64 levels of lists", FeelType.ANY, nested(64), nested(64)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource
    void values_every_way_in_takes(String name, FeelType type, Object given, Object expected) {
        var graph = graph(type);
        var arguments = Collections.singletonMap("p", given);

        assertThat(graph.evaluate("d", arguments)).as("evaluate").isEqualTo(expected);
        var service = graph.evaluateService("s", arguments);
        assertThat(service.value()).as("evaluateService").isEqualTo(Collections.singletonMap("d", expected));
        assertThat(service.errors()).isEmpty();
        var knowledge = graph.invokeKnowledgeModel("k", arguments);
        assertThat(knowledge.value()).as("invokeKnowledgeModel").isEqualTo(expected);
        assertThat(knowledge.errors()).isEmpty();
    }

    /** FEEL binds a number of any Java type as the number it prints as, also within a list or a context: 0.1f is 0.1. */
    @Test
    void an_argument_of_an_unusual_number_type_keeps_its_digits() {
        var given = List.of(0.1f, new AtomicLong(9007199254740993L), new AtomicInteger(4));
        var expected = List.of(number("0.1"), number("9007199254740993"), number("4"));
        for (var type : List.of(FeelType.listOf(ColumnType.NUMBER), FeelType.ANY)) {
            var graph = graph(type);
            assertThat(graph.evaluateService("s", Map.of("p", given)).value()).isEqualTo(Map.of("d", expected));
            assertThat(graph.invokeKnowledgeModel("k", Map.of("p", given)).value()).isEqualTo(expected);
        }
        assertThat(graph(NUMBER).evaluateService("s", Map.of("p", 0.1f)).value()).isEqualTo(Map.of("d", number("0.1")));
        assertThat(graph(PERSON).invokeKnowledgeModel("k", Map.of("p", Map.of("age", 0.7f))).value())
                .isEqualTo(map("age", number("0.7"), "name", null, "born", null));
    }

    /** Lists within one another, that many around the innermost, which is empty. */
    private static List<Object> nested(int levels) {
        List<Object> list = new ArrayList<>();
        for (int i = 0; i < levels; i++) {
            list = new ArrayList<>(Collections.singletonList(list));
        }
        return list;
    }

    static Stream<Arguments> values_no_way_in_takes() {
        var notFinite = "is not a finite number";
        var tooDeep = "nests more than 64 lists and contexts";
        return Stream.of(
                arguments("NaN", NUMBER, Double.NaN, notFinite),
                arguments("an infinity", NUMBER, Float.NEGATIVE_INFINITY, notFinite),
                arguments("NaN within a context", PERSON, map("age", Double.NaN), notFinite),
                arguments("NaN within a list", FeelType.listOf(ColumnType.NUMBER), List.of(1, Double.NaN), notFinite),
                arguments("NaN of any type", FeelType.ANY, Double.NaN, notFinite),
                arguments("NaN within any type", FeelType.ANY, List.of(Map.of("a", Double.NaN)), notFinite),
                arguments("65 levels of lists", FeelType.ANY, nested(65), tooDeep),
                arguments("100,000 levels of lists", FeelType.ANY, nested(100_000), tooDeep));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource
    void values_no_way_in_takes(String name, FeelType type, Object given, String problem) {
        var graph = graph(type);
        var arguments = Map.of("p", given);

        assertThatThrownBy(() -> graph.evaluate("d", arguments)).isInstanceOf(InvalidInputException.class).hasMessageContaining(problem);
        assertThatThrownBy(() -> graph.evaluateService("s", arguments)).isInstanceOf(InvalidInputException.class)
                .hasMessageStartingWith("Input p").hasMessageContaining(problem);
        assertThatThrownBy(() -> graph.invokeKnowledgeModel("k", arguments)).isInstanceOf(InvalidInputException.class)
                .hasMessageStartingWith("Input p").hasMessageContaining(problem);
    }

    /** A value nested beyond what any type holds is rejected whatever the type, and its message does not write it out. */
    @Test
    void lists_nested_beyond_any_type_are_rejected_where_a_number_or_a_context_is_declared() {
        for (var type : List.of(NUMBER, PERSON, FeelType.listOf(ColumnType.NUMBER))) {
            var graph = graph(type);
            var endless = new ArrayList<>();
            endless.add(endless);
            endless.add(1);
            for (var value : List.of(nested(100_000), endless)) {
                var arguments = Map.of("p", value);
                assertThatThrownBy(() -> graph.evaluate("d", arguments)).isInstanceOf(InvalidInputException.class);
                assertThatThrownBy(() -> graph.evaluateService("s", arguments)).isInstanceOf(InvalidInputException.class)
                        .hasMessageContaining("nests more than 64 lists and contexts");
                assertThatThrownBy(() -> graph.invokeKnowledgeModel("k", arguments)).isInstanceOf(InvalidInputException.class)
                        .hasMessageContaining("nests more than 64 lists and contexts");
            }
        }
    }

    static Stream<Arguments> values_an_invocation_converts_as_feel_binds_its_arguments() {
        var ada = map("age", number("36"), "name", null, "born", null);
        return Stream.of(
                arguments("a number for a list", FeelType.listOf(ColumnType.NUMBER), 4, List.of(number("4"))),
                arguments("text for a list of numbers", FeelType.listOf(ColumnType.NUMBER), "4", List.of(number("4"))),
                arguments("a context for a list", new FeelType.ListOf(PERSON), map("age", 36), List.of(ada)),
                arguments("numbers for a list of lists", new FeelType.ListOf(FeelType.listOf(ColumnType.NUMBER)), List.of(1, 2),
                        List.of(List.of(number("1"), number("2")))),
                arguments("a list of one for a number", NUMBER, List.of(4), number("4")),
                arguments("a list of one text for a number", NUMBER, List.of("4"), number("4")),
                arguments("a list of one for a context", PERSON, List.of(map("age", 36)), ada),
                arguments("a date for a date and time", DATE_TIME, DAY, DAY.atStartOfDay(ZoneOffset.UTC)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource
    void values_an_invocation_converts_as_feel_binds_its_arguments(String name, FeelType type, Object given, Object expected) {
        var graph = graph(type);
        var arguments = Map.of("p", given);

        assertThatThrownBy(() -> graph.evaluate("d", arguments)).as("input data are of their type").isInstanceOf(InvalidInputException.class);
        var service = graph.evaluateService("s", arguments);
        assertThat(service.value()).isEqualTo(Map.of("d", expected));
        assertThat(service.errors()).isEmpty();
        var knowledge = graph.invokeKnowledgeModel("k", arguments);
        assertThat(knowledge.value()).isEqualTo(expected);
        assertThat(knowledge.errors()).isEmpty();
    }

    static Stream<Arguments> values_that_do_not_conform_make_an_invocation_null_with_an_error() {
        return Stream.of(
                arguments("text that is no number", NUMBER, "four"),
                arguments("a boolean for a number", NUMBER, true),
                arguments("a number for a string", STRING, 4),
                arguments("two values for a number", NUMBER, List.of(4, 5)),
                arguments("no value for a number", NUMBER, List.of()),
                arguments("a list of null for a number", NUMBER, Collections.singletonList(null)),
                arguments("text that is no date", DATE, "31/01/2026"),
                arguments("a context with an entry of another type", PERSON, map("age", "old", "name", "Ada", "born", DAY)),
                arguments("a number for a context", PERSON, 4),
                arguments("a list with an element of another type", FeelType.listOf(ColumnType.NUMBER), List.of(1, "two")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource
    void values_that_do_not_conform_make_an_invocation_null_with_an_error(String name, FeelType type, Object given) {
        var graph = graph(type);
        var arguments = Map.of("p", given);

        assertThatThrownBy(() -> graph.evaluate("d", arguments)).isInstanceOf(InvalidInputException.class);
        var service = graph.evaluateService("s", arguments);
        assertThat(service.value()).isEqualTo(Collections.singletonMap("d", null));
        assertThat(service.errors().get("s")).singleElement().asString().startsWith("argument ").contains(" is not a ");
        var knowledge = graph.invokeKnowledgeModel("k", arguments);
        assertThat(knowledge.value()).isNull();
        assertThat(knowledge.errors().get("k")).singleElement().asString().startsWith("argument ").contains(" is not a ");
    }

    /** The caller's lists and maps are copied, so a value the graph gives back does not change with them. */
    @Test
    void a_value_given_back_is_not_the_callers_own_collection() {
        var given = new ArrayList<Object>(List.of(number("1"), number("2")));

        var value = graph(FeelType.ANY).invokeKnowledgeModel("k", Map.of("p", given)).value();
        given.clear();

        assertThat(value).isEqualTo(List.of(number("1"), number("2")));
    }

    @Test
    void a_business_knowledge_model_that_invokes_itself_takes_its_arguments_in_the_same_forms() {
        var factorial = new DecisionModel.BusinessKnowledgeModel("fact", List.of(), new DecisionLogic.FunctionDefinition(
                List.of(new DecisionLogic.Parameter("n", NUMBER)), new DecisionLogic.LiteralExpression("if n <= 1 then 1 else n * fact(n - 1)"),
                FeelType.ANY));
        var graph = DecisionGraph.builder().knowledgeModel(factorial).logValidationReport(false).build();

        for (var five : List.of(5, 5L, "5", List.of(5))) {
            assertThat(graph.invokeKnowledgeModel("fact", Map.of("n", five)).value()).isEqualTo(number("120"));
        }
    }

    /** Within a model an invocation binds its arguments as DMN does (10.3.2.9.2): a context without a declared entry does not conform. */
    @Test
    void an_invocation_within_the_model_still_needs_every_declared_entry_and_no_text_for_a_number() {
        var age = new DecisionModel.Decision("Age", List.of(), List.of("p"), new DecisionLogic.LiteralExpression("p.age"));
        var ageOf = new DecisionModel.DecisionService("Age Of", List.of("Age"), List.of(), List.of(), List.of("p"), FeelType.ANY);
        var calls = List.of("Age Of({age: 36})", "Age Of({age: \"36\", name: null, born: null})", "Age Of({age: 36, name: null, born: null})");
        var decisions = new ArrayList<DecisionModel.Decision>();
        decisions.add(age);
        for (int i = 0; i < calls.size(); i++) {
            decisions.add(new DecisionModel.Decision("call" + i, List.of(), List.of(), List.of("Age Of"),
                    new DecisionLogic.LiteralExpression(calls.get(i))));
        }
        var graph = DecisionGraph.builder().logValidationReport(false).model(new DecisionModel("M",
                List.of(new DecisionModel.InputData("p", PERSON)), decisions, List.of(), List.of(ageOf), Map.of())).build();

        for (var call : List.of("call0", "call1")) {
            var outcome = graph.evaluateWithErrors(call, Map.of());
            assertThat(outcome.value()).as(call).isNull();
            assertThat(outcome.errors()).as(call).containsKey(call);
        }
        assertThat(graph.evaluate("call2", Map.of())).isEqualTo(number("36"));
    }
}
