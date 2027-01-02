/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnWriter;
import io.github.brunopacheco1.praecepta.engine.exceptions.HitPolicyViolationException;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/**
 * Decision tables of a model whose outputs are lists, contexts or of any type (docs/DMN-CONFORMANCE.md, cases 13 and 45):
 * each entry, and the default, gives a value of its own, bound to the type the output has, never its text.
 */
class ListOutputsTest {

    private static final String TYPES = """
            <itemDefinition name="tStrings" isCollection="true"><typeRef>string</typeRef></itemDefinition>
            <itemDefinition name="tNumbers" isCollection="true"><typeRef>number</typeRef></itemDefinition>
            <itemDefinition name="tDateTimes" isCollection="true"><typeRef>dateTime</typeRef></itemDefinition>
            <itemDefinition name="tPerson"><itemComponent name="name"><typeRef>string</typeRef></itemComponent></itemDefinition>
            <itemDefinition name="tPeople" isCollection="true"><typeRef>tPerson</typeRef></itemDefinition>
            <itemDefinition name="tTable" isCollection="true"><typeRef>tNumbers</typeRef></itemDefinition>
            <itemDefinition name="tOut"><itemComponent name="a"><typeRef>tNumbers</typeRef></itemComponent>
              <itemComponent name="b"><typeRef>string</typeRef></itemComponent></itemDefinition>
            <inputData id="x" name="x"><variable name="x" typeRef="number"/></inputData>
            <inputData id="any" name="any"><variable name="any"/></inputData>
            <inputData id="list" name="list"><variable name="list" typeRef="tStrings"/></inputData>""";

    /** A decision D of a type (none if empty), whose UNIQUE table reads x and gives, for x = 1, 2..., each entry. */
    private static String decision(String type, String outputs, String... entries) {
        return table("UNIQUE", type, outputs, entries);
    }

    private static String table(String hitPolicy, String type, String outputs, String... entries) {
        var rules = new StringBuilder();
        for (int r = 0; r < entries.length; r++) {
            rules.append("<rule><inputEntry><text>").append(r + 1).append("</text></inputEntry>");
            for (var entry : entries[r].split(" ;; ")) {
                rules.append("<outputEntry><text>").append(entry).append("</text></outputEntry>");
            }
            rules.append("</rule>\n");
        }
        return """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="https://example.com/m">
                %s
                <decision id="d" name="D"><variable name="D"%s/>
                  <informationRequirement><requiredInput href="#x"/></informationRequirement>
                  <informationRequirement><requiredInput href="#any"/></informationRequirement>
                  <informationRequirement><requiredInput href="#list"/></informationRequirement>
                  <decisionTable hitPolicy="%s"><input><inputExpression typeRef="number"><text>x</text></inputExpression></input>
                  %s
                  %s</decisionTable></decision>
                </definitions>""".formatted(TYPES, type.isEmpty() ? "" : " typeRef=\"" + type + "\"", hitPolicy, outputs, rules);
    }

    private static String output(String type, String values, String defaultValue) {
        return output("o", type, values, defaultValue);
    }

    /** An output clause; each part is left out where it is empty. */
    private static String output(String name, String type, String values, String defaultValue) {
        return "<output name=\"" + name + "\"" + (type.isEmpty() ? "" : " typeRef=\"" + type + "\"") + ">"
                + (values.isEmpty() ? "" : "<outputValues><text>" + values + "</text></outputValues>")
                + (defaultValue.isEmpty() ? "" : "<defaultOutputEntry><text>" + defaultValue + "</text></defaultOutputEntry>") + "</output>";
    }

    private static DecisionModel model(String xml) {
        return DmnReader.readModel(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    private static DecisionGraph graph(String xml) {
        var model = model(xml);
        var written = DmnWriter.write(model);
        assertThat(model(written)).as("read back from\n%s", written).isEqualTo(model);
        return DecisionGraph.builder().model(model).logValidationReport(false).build();
    }

    private static DecisionTable.OutputColumn column(DecisionGraph graph) {
        return ((DecisionLogic.Table) graph.model().decisions().getFirst().logic()).table().outputs().getFirst();
    }

    private static Object value(DecisionGraph graph, int x) {
        var outcome = graph.evaluateWithErrors("D", Map.of("x", x));
        assertThat(outcome.errors()).as("x = %d", x).isEmpty();
        return outcome.value();
    }

    /** What the table's report says is null whatever its inputs. */
    private static List<String> alwaysNull(DecisionGraph graph) {
        return graph.validationReport("D").issues().stream().filter(issue -> issue.kind() == Kind.ALWAYS_NULL).map(Issue::detail).toList();
    }

    private static List<BigDecimal> numbers(int... values) {
        return Arrays.stream(values).mapToObj(BigDecimal::valueOf).toList();
    }

    // ---- a decision of a list type -----------------------------------------------------------------

    /** The entries' own lists, with every form of default and of output values; what Drools gives. */
    @ParameterizedTest(name = "values {0}, default {1}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {"|", "| `\"z\"`", "| `[\"z\"]`",
        "`\"a\",\"b\",\"z\"` |", "`\"a\",\"b\",\"z\"` | `\"z\"`",
        "`\"a\",\"b\",\"z\"` | `[\"z\"]`"})
    void a_list_of_strings_is_each_entrys_list(String values, String defaultValue) {
        var graph = graph(decision("tStrings", output("", values == null ? "" : values, defaultValue == null ? "" : defaultValue),
                "[\"a\"]", "[\"a\",\"b\"]", "\"a\"", "null"));

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(value(graph, 1)).isEqualTo(List.of("a"));
        assertThat(value(graph, 2)).isEqualTo(List.of("a", "b"));
        assertThat(value(graph, 3)).as("a single value, as a list of one (10.3.2.9.4)").isEqualTo(List.of("a"));
        assertThat(value(graph, 4)).isNull();
        assertThat(value(graph, 5)).isEqualTo(defaultValue == null ? null : List.of("z"));
    }

    @ParameterizedTest(name = "values {0}, default {1}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {"|", "| 9", "| `[9]`", "| `4 + 5`", "`1,2,9` | 9", "`1,2,9` | `[9]`"})
    void a_list_of_numbers_is_each_entrys_list(String values, String defaultValue) {
        var graph = graph(decision("tNumbers", output("", values == null ? "" : values, defaultValue == null ? "" : defaultValue),
                "[1]", "[1,2]", "2", "x * 2"));

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(value(graph, 1)).isEqualTo(numbers(1));
        assertThat(value(graph, 2)).isEqualTo(numbers(1, 2));
        assertThat(value(graph, 3)).isEqualTo(numbers(2));
        assertThat(value(graph, 4)).isEqualTo(numbers(8));
        assertThat(value(graph, 5)).isEqualTo(defaultValue == null ? null : numbers(9));
    }

    /** A table whose entries are all single values keeps its output typed by the list's elements, as before. */
    @Test
    void a_list_whose_entries_are_all_single_values_keeps_a_typed_output() {
        var numbers = graph(decision("tNumbers", output("", "", "9"), "1", "x * 2"));
        var strings = graph(decision("tStrings", output("", "", "\"z\""), "\"a\"", "10"));

        assertThat(column(numbers).typed()).isTrue();
        assertThat(value(numbers, 1)).isEqualTo(numbers(1));
        assertThat(value(numbers, 3)).isEqualTo(numbers(9));
        assertThat(column(strings).typed()).isTrue();
        assertThat(value(strings, 2)).isEqualTo(List.of("10"));
    }

    /** A string output takes any single value as its text, a list of strings' elements too, whatever the other entries are. */
    @Test
    void a_single_value_of_a_list_of_strings_is_its_text_beside_lists_too() {
        var graph = graph(decision("tStrings", output("", "", ""), "[\"a\"]", "10", "x + 1", "date(\"2025-01-31\")", "[10]", "{a: 1}"));

        assertThat(value(graph, 2)).isEqualTo(List.of("10"));
        assertThat(value(graph, 3)).isEqualTo(List.of("4"));
        assertThat(value(graph, 4)).isEqualTo(List.of("2025-01-31"));
        assertThat(alwaysNull(graph)).as("a list is no text, nor is a context").containsExactly(
                "rule 5, output 'o': '[10]' gives a list<number>, but the output is a list<string>, so its value is null (DMN 1.5, 10.3.2.9.4)",
                "rule 6, output 'o': '{a: 1}' gives a context<a: number>, but the output is a list<string>, so its value is null "
                        + "(DMN 1.5, 10.3.2.9.4)");
        for (int x : List.of(5, 6)) {
            var outcome = graph.evaluateWithErrors("D", Map.of("x", x));
            assertThat(outcome.value()).isNull();
            assertThat(outcome.errors().get("D").getFirst()).endsWith("is not a list<string>, the output's type (DMN 1.5, 10.3.2.9.4)");
        }
    }

    /** A literal number keeps its scale, as in a string output: a list in another rule does not change it. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"\"a\" | ''", "[\"a\"] | ''", "[\"a\"] | tStrings"})
    void a_literal_of_a_list_of_strings_is_its_text_as_it_is_written(String other, String clause) {
        var graph = graph(decision("tStrings", output(clause, "", "7.00"), other, "10.50", "-0.10", "true", "@\"2025-01-31\"", "x * 1.50"));

        assertThat(value(graph, 2)).isEqualTo(List.of("10.50"));
        assertThat(value(graph, 3)).isEqualTo(List.of("-0.10"));
        assertThat(value(graph, 4)).isEqualTo(List.of("true"));
        assertThat(value(graph, 5)).isEqualTo(List.of("2025-01-31"));
        assertThat(value(graph, 6)).as("a computed number has no trailing zeros").isEqualTo(List.of("9"));
        assertThat(value(graph, 7)).as("the default").isEqualTo(List.of("7.00"));
    }

    /** So is a default among output values, which are texts. */
    @Test
    void a_default_of_a_list_of_strings_is_found_by_its_text() {
        var graph = graph(decision("tStrings", output("", "\"7.00\",\"a\"", "7.00"), "[\"a\"]"));

        assertThat(value(graph, 2)).isEqualTo(List.of("7.00"));
    }

    @Test
    void a_date_of_a_list_of_dates_and_times_is_one_at_utc_midnight() {
        var graph = graph(decision("tDateTimes", output("", "", ""), "date(2024 + 1, 1, 31)", "[date and time(\"2025-01-31T08:00:00\")]"));

        assertThat(value(graph, 1)).hasToString("[2025-01-31T00:00Z]");
        assertThat(value(graph, 2)).hasToString("[2025-01-31T08:00]");
    }

    /** DMN 1.5, 8.3.3 (case 26): an entry that is a literal of another type than the list's elements is rejected when read. */
    @ParameterizedTest
    @ValueSource(strings = {"", "tNumbers", "feel:list"})
    void a_literal_that_is_no_element_of_the_list_is_rejected_when_read(String clause) {
        var xml = decision("tNumbers", output(clause.equals("feel:list") ? "" : clause, "", ""), "[1]", "\"one\"");
        assertThatThrownBy(() -> model(xml)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Decision 'D', rule 2, output 'o': '\"one\"' is not a literal number");
        var withDefault = decision("tNumbers", output(clause.equals("feel:list") ? "" : clause, "", "\"one\""), "[1]");
        assertThatThrownBy(() -> model(withDefault)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Decision 'D', output 'o': default output '\"one\"' is not supported; a default output must be a literal number");
    }

    /** What only evaluation tells is checked there, with an error; a list of values of another type is a list all the same. */
    @Test
    void a_value_known_when_evaluated_is_bound_to_the_list() {
        var graph = graph(decision("tNumbers", output("", "", ""), "any", "[any]"));

        assertThat(graph.validationReport("D").issues()).extracting(Issue::kind).containsOnly(Kind.GAP);
        assertThat(graph.evaluate("D", Map.of("x", 1, "any", 5))).isEqualTo(numbers(5));
        assertThat(graph.evaluate("D", Map.of("x", 1, "any", List.of(5, 6)))).isEqualTo(numbers(5, 6));
        assertThat(graph.evaluate("D", Map.of("x", 2, "any", 5))).isEqualTo(numbers(5));
        for (int x : List.of(1, 2)) {
            var outcome = graph.evaluateWithErrors("D", Map.of("x", x, "any", "five"));
            assertThat(outcome.value()).isNull();
            assertThat(outcome.errors()).containsOnlyKeys("D");
        }
    }

    @Test
    void a_default_outside_the_output_values_is_rejected_element_by_element() {
        var xml = decision("tStrings", output("", "\"a\",\"b\"", "[\"a\",\"c\"]"), "[\"a\"]");
        assertThatThrownBy(() -> model(xml)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Decision 'D', output 'o': default output '[\"a\",\"c\"]' is not in its output values [a, b]");
    }

    /** A default of another type than numeric output values is none of them, whatever the output is typed by. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"tNumbers | '' | [\"a\"]", "'' | Any | \"a\"", "'' | Any | {k: 1}", "'' | Any | [[1]]"})
    void a_default_of_another_type_than_the_output_values_is_rejected(String type, String clause, String defaultValue) {
        var xml = decision(type, output(clause, "1,2", defaultValue), "[1]", "[2]");
        assertThatThrownBy(() -> model(xml)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Decision 'D', output 'o': default output '" + defaultValue + "' is not in its output values [1, 2]");
    }

    /** A default that is no value of the output is null, and reported, as an entry is. */
    @Test
    void a_default_of_another_type_is_null_and_reported() {
        var graph = graph(decision("tNumbers", output("", "", "[\"a\"]"), "[1]"));

        for (int x : List.of(2, 3)) {
            var outcome = graph.evaluateWithErrors("D", Map.of("x", x));
            assertThat(outcome.value()).isNull();
            assertThat(outcome.errors()).as("each time the default is given").isEqualTo(Map.of("D", List.of(
                    "output 'o': [\"a\"] is not a list<number>, the output's type (DMN 1.5, 10.3.2.9.4)")));
        }
        assertThat(graph.evaluateWithErrors("D", Map.of("x", 1)).errors()).as("not where a rule matches").isEmpty();
        assertThat(graph.validationReport("D").issues()).extracting(Issue::detail).contains("the default output of 'o': '[\"a\"]' gives a "
                + "list<string>, but the output is a list<number>, so its value is null (DMN 1.5, 10.3.2.9.4)");
    }

    @Test
    void an_entry_may_name_an_input_that_holds_a_list() {
        var xml = decision("tStrings", output("", "", ""), "list", "[\"a\"]")
                .replace("</input>", "</input><input><inputExpression typeRef=\"tStrings\"><text>list</text></inputExpression></input>")
                .replace("</inputEntry>", "</inputEntry><inputEntry><text>-</text></inputEntry>");
        var graph = graph(xml);

        assertThat(graph.evaluate("D", Map.of("x", 1, "list", List.of("p", "q")))).isEqualTo(List.of("p", "q"));
        assertThat(graph.evaluate("D", Map.of("x", 2))).isEqualTo(List.of("a"));
        // an output of no declared type gives the list as it is; one of a string still holds one value
        assertThat(graph(xml.replace("name=\"D\" typeRef=\"tStrings\"", "name=\"D\"")).evaluate("D", Map.of("x", 1, "list", List.of("p"))))
                .isEqualTo(List.of("p"));
        var string = xml.replace("name=\"D\" typeRef=\"tStrings\"", "name=\"D\" typeRef=\"string\"");
        assertThatThrownBy(() -> model(string)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Decision 'D', rule 1, output 'o': names input 'list', a list, which outputs cannot hold");
        var numbers = xml.replace("name=\"D\" typeRef=\"tStrings\"", "name=\"D\" typeRef=\"tNumbers\"");
        assertThatThrownBy(() -> model(numbers)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("Decision 'D', rule 1, output 'o': names input 'list', a list<string>, but the output is a list<number>");
    }

    /** A list of lists, which DmnWriter cannot write; a list is checked element by element, not made a list of itself. */
    @Test
    void a_list_of_lists_takes_lists_of_lists_only() {
        var graph = DecisionGraph.builder().model(model(decision("tTable", output("", "", ""), "[[1],[2,3]]", "[1,2]")))
                .logValidationReport(false).build();

        assertThat(value(graph, 1)).isEqualTo(List.of(numbers(1), numbers(2, 3)));
        assertThat(graph.evaluate("D", Map.of("x", 2))).isNull();
        assertThat(alwaysNull(graph)).hasSize(1).first().asString().startsWith("rule 2, output 'o': '[1,2]' gives a list<number>");
    }

    /** A table within a boxed expression binds its value as a decision's table does, here to a context entry's type. */
    @Test
    void a_table_of_a_list_within_a_context_gives_its_lists() {
        var xml = decision("tStrings", output("", "", "[\"z\"]"), "[\"a\",\"b\"]")
                .replace("<decisionTable", "<context><contextEntry><variable name=\"e\" typeRef=\"tStrings\"/><decisionTable")
                .replace("</decisionTable>", "</decisionTable></contextEntry></context>").replace("name=\"D\" typeRef=\"tStrings\"", "name=\"D\"");

        assertThat(graph(xml).evaluate("D", Map.of("x", 1))).isEqualTo(Map.of("e", List.of("a", "b")));
        assertThat(graph(xml).evaluate("D", Map.of("x", 2))).isEqualTo(Map.of("e", List.of("z")));
    }

    /** The engine of a table of a model on its own writes such values as text, as it does all others. */
    @Test
    void the_engine_of_a_table_gives_lists_as_text() {
        var table = ((DecisionLogic.Table) model(decision("tNumbers", output("", "1,2,9", "[9]"), "[1,2]")).decisions().getFirst().logic()).table();
        var engine = PraeceptaEngine.<Map<String, String>, Map<String, String>>builder().table(table).inputs(PraeceptaInput::new)
                .output(PraeceptaOutput::values).logValidationReport(false).build();

        assertThat(table.defaultOutput()).contains(new PraeceptaOutput(Map.of(), Map.of(), Map.of("o", "[9]")));
        assertThat(engine.evaluate(Map.of("x", "1"))).containsExactly(Map.of("o", "[1, 2]"));
        assertThat(engine.evaluate(Map.of("x", "2"))).containsExactly(Map.of("o", "[9]"));
        assertThat(DmnWriter.write(table)).contains("name=\"o\" typeRef=\"output_0_type\"", "<itemDefinition name=\"output_0_type\"");
    }

    @Test
    void a_typed_column_has_no_other_type() {
        var string = FeelType.listOf(ColumnType.STRING);
        assertThatThrownBy(() -> new DecisionTable.OutputColumn("o", ColumnType.STRING, List.of(), null, false, true, string))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Output 'o' is typed as a string, but its values are of type list<string>");
    }

    /** An input the cells compare with, and no column, alike. */
    @Test
    void an_entry_may_name_a_list_the_cells_compare_with() {
        var xml = decision("tStrings", output("", "", "[\"none\"]"), "list")
                .replace("typeRef=\"number\"><text>x<", "typeRef=\"string\"><text>any<").replace("<inputEntry><text>1<", "<inputEntry><text>list<");

        assertThat(graph(xml).evaluate("D", Map.of("any", "p", "list", List.of("p", "q")))).isEqualTo(List.of("p", "q"));
        assertThat(graph(xml).evaluate("D", Map.of("any", "r", "list", List.of("p", "q")))).isEqualTo(List.of("none"));
    }

    // ---- an output clause of a list or a context -----------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"", "tStrings"})
    void an_output_clause_of_a_list_gives_lists(String decisionType) {
        var graph = graph(decision(decisionType, output("tStrings", "", "\"z\""), "[\"a\",\"b\"]", "\"a\""));

        assertThat(graph.type("D").feelName()).isEqualTo("list<string>");
        assertThat(value(graph, 1)).isEqualTo(List.of("a", "b"));
        assertThat(value(graph, 2)).isEqualTo(List.of("a"));
        assertThat(value(graph, 3)).isEqualTo(List.of("z"));
    }

    @ParameterizedTest
    @CsvSource({"tPerson, ''", "tPerson, tPerson", "'', tPerson", "context, ''", "'', context"})
    void an_output_of_a_context_gives_contexts(String clause, String decisionType) {
        var graph = graph(decision(decisionType, output(clause, "", "{name: \"Z\"}"), "{name: \"Ada\", age: 36}", "[{name: \"Bob\"}]", "any",
                "\"none\""));

        assertThat(value(graph, 1)).isEqualTo(Map.of("name", "Ada", "age", new BigDecimal(36)));
        assertThat(value(graph, 2)).as("a list of one").isEqualTo(Map.of("name", "Bob"));
        assertThat(value(graph, 5)).isEqualTo(Map.of("name", "Z"));
        assertThat(graph.evaluate("D", Map.of("x", 3, "any", Map.of("name", "Eve")))).isEqualTo(Map.of("name", "Eve"));
        assertThat(graph.evaluateWithErrors("D", Map.of("x", 3, "any", 5)).errors()).containsOnlyKeys("D");
        assertThat(graph.evaluateWithErrors("D", Map.of("x", 4)).errors()).containsOnlyKeys("D");
        assertThat(graph.validationReport("D").issues()).extracting(Issue::kind, Issue::ruleIds).contains(
                org.assertj.core.groups.Tuple.tuple(Kind.ALWAYS_NULL, List.of(4)));
    }

    /** The output clause's type says what each matching rule gives, under a policy with several results too. */
    @Test
    void an_output_clause_of_a_list_under_collect_gives_a_list_of_lists() {
        var graph = graph(table("COLLECT", "", output("tNumbers", "", "9"), "[1,2]", "3"));

        assertThat(value(graph, 1)).isEqualTo(List.of(numbers(1, 2)));
        assertThat(value(graph, 2)).isEqualTo(List.of(numbers(3)));
        assertThat(value(graph, 3)).as("the default, a single value (case 14)").isEqualTo(numbers(9));
    }

    @Test
    void a_collect_of_contexts_keeps_its_default_a_context() {
        var graph = graph(table("COLLECT", "tPeople", output("", "", "{name: \"Z\"}"), "{name: \"Ada\"}"));

        assertThat(value(graph, 1)).isEqualTo(List.of(Map.of("name", "Ada")));
        assertThat(value(graph, 2)).isEqualTo(List.of(Map.of("name", "Z")));
    }

    @Test
    void a_list_among_several_outputs_keeps_its_lists() {
        for (var type : List.of("tOut", "")) {
            for (var clause : type.isEmpty() ? List.of("tNumbers") : List.of("", "tNumbers", "Any")) {
                var graph = graph(decision(type, output("a", clause, "", "9") + output("b", "string", "", "\"z\""), "[1,2] ;; \"p\"", "3 ;; \"q\""));

                assertThat(graph.validationReport().issues()).isEmpty();
                assertThat(value(graph, 1)).isEqualTo(Map.of("a", numbers(1, 2), "b", "p"));
                assertThat(value(graph, 2)).isEqualTo(Map.of("a", numbers(3), "b", "q"));
                assertThat(value(graph, 3)).isEqualTo(Map.of("a", numbers(9), "b", "z"));
            }
        }
    }

    /** What ranks or combines single values says so of an output of lists. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "PRIORITY | \"a\",\"b\" | PRIORITY ranks single values by its output values, but its type is a list<string>",
        "OUTPUT ORDER | \"a\",\"b\" | OUTPUT ORDER ranks single values by its output values, but its type is a list<string>",
        "COLLECT\" aggregation=\"MIN | '' | MIN combines single values, but its type is a list<string>",
    })
    void a_list_cannot_be_ranked_or_aggregated(String hitPolicy, String values, String message) {
        var xml = table(hitPolicy, "", output("tStrings", values, ""), "[\"a\"]", "\"b\"");
        assertThatThrownBy(() -> model(xml)).isInstanceOf(InvalidDecisionTableException.class).hasMessage("Decision 'D', output 'o': " + message);
    }

    @Test
    void a_count_of_lists_counts_them() {
        var count = graph(table("COLLECT\" aggregation=\"COUNT", "", output("tStrings", "", ""), "[\"a\",\"b\"]"));
        assertThat(value(count, 1)).isEqualTo(BigDecimal.ONE);
    }

    // ---- ANY, which asks the matching rules for equal outputs (DMN 1.5, 8.2.10) ------------------------

    /** Values are compared as FEEL's {@code =} compares them, not by their text. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "tNumbers | '' | [1.0] | [1]",
        "'' | tNumbers | [x] | [x * 1.0]",
        "'' | tNumbers | [1] | 1.0",
        "'' | context | {a: 1, b: 2} | {b: 2, a: 1.0}",
        "'' | '' | {a: 1, b: 2} | {b: 2, a: 1}",
        "'' | Any | 1.0 | 1",
        "'' | Any | {a: [x]} | {a: [1.00]}",
        "'' | Any | time(\"00:01:00Z\") | time(\"00:01:00@Etc/UTC\")",
        "'' | Any | [time(\"00:01:00Z\")] | [time(\"00:01:00@Etc/UTC\")]",
        "'' | Any | any | list",
        "'' | Any | null | any",
        "'' | '' | function(a) a | function(a) a",
        "'' | tStrings | [\"10\"] | 10",
    })
    void any_takes_equal_values_for_one_output(String type, String clause, String first, String second) {
        var graph = graph(any(type, output(clause, "", ""), first, second));

        assertThat(String.valueOf(graph.evaluate("D", Map.of("x", 1)))).isEqualTo(
                String.valueOf(graph(table("FIRST", type, output(clause, "", ""), first).replace("<text>1</text>", "<text>-</text>"))
                        .evaluate("D", Map.of("x", 1))));
    }

    /** Values of other types are not equal, whatever their text. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "'' | Any | \"10\" | 10",
        "'' | '' | \"10\" | 10",
        "'' | '' | \"[1]\" | [1]",
        "'' | Any | \"2025-01-31\" | date(\"2025-01-31\")",
        "'' | Any | [1] | [1, 2]",
        "'' | Any | [1] | [\"1\"]",
        "'' | Any | [1] | null",
        "tNumbers | '' | [1] | [2]",
        "'' | context | {a: 1} | {a: 1, b: null}",
    })
    void any_takes_values_that_are_not_equal_for_a_violation(String type, String clause, String first, String second) {
        var graph = graph(any(type, output(clause, "", ""), first, second));

        assertThat(graph.validationReport("D").issues()).extracting(Issue::kind).contains(Kind.CONFLICTING_OUTPUTS);
        var input = Map.<String, Object>of("x", 1);
        assertThatThrownBy(() -> graph.evaluate("D", input)).isInstanceOf(HitPolicyViolationException.class)
                .hasMessage("ANY hit policy violated: matching rules [1, 2] have different outputs");
    }

    /** The analysis compares the values it can know as evaluation does, and the others as they are written. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"[1.0] | [1] | false", "{a: 1, b: 2} | {b: 2, a: 1} | false", "[1] | [2] | true", "[x] | [x] | false",
        "[x] | [1] | true", "\"10\" | 10 | true", "null | [1] | true", "null | null // none | false",
        "function(a) a | function(a) a | false", "function(a) a | function(a) a + 1 | true"})
    void the_analysis_of_any_compares_values_as_evaluation_does(String first, String second, boolean conflict) {
        var report = graph(any("", output("Any", "", ""), first, second)).validationReport("D");

        assertThat(report.issues().stream().anyMatch(issue -> issue.kind() == Kind.CONFLICTING_OUTPUTS)).isEqualTo(conflict);
    }

    /** Beside an output a column type holds, which is compared as before. */
    @Test
    void any_compares_each_of_several_outputs_by_its_type() {
        var outputs = output("a", "tNumbers", "", "") + output("b", "number", "", "") + output("c", "string", "", "");

        assertThat(graph(any("", outputs, "[1.0] ;; 2.0 ;; \"s\"", "[x] ;; x + 1 ;; \"s\"")).evaluate("D", Map.of("x", 1)))
                .isEqualTo(Map.of("a", List.of(new BigDecimal("1.0")), "b", new BigDecimal("2.0"), "c", "s"));
        var texts = graph(any("", outputs, "[1.0] ;; 2 ;; \"1.0\"", "[1] ;; 2 ;; \"1\""));
        var input = Map.<String, Object>of("x", 1);
        assertThatThrownBy(() -> texts.evaluate("D", input)).as("strings").isInstanceOf(HitPolicyViolationException.class);
    }

    /** The engine of the table alone, whose outputs are texts, selects as the graph does. */
    @Test
    void the_engine_of_an_any_table_compares_values_too() {
        for (var entry : Map.of("[1]", true, "[2]", false).entrySet()) {
            var table = ((DecisionLogic.Table) model(any("tNumbers", output("", "", ""), "[1.0]", entry.getKey())).decisions().getFirst().logic())
                    .table();
            var engine = PraeceptaEngine.<Map<String, String>, Map<String, String>>builder().table(table).inputs(PraeceptaInput::new)
                    .output(PraeceptaOutput::values).logValidationReport(false).build();
            var input = Map.of("x", "1");
            if (entry.getValue()) {
                assertThat(engine.evaluate(input)).containsExactly(Map.of("o", "[1.0]"));
            } else {
                assertThatThrownBy(() -> engine.evaluate(input)).isInstanceOf(HitPolicyViolationException.class);
            }
        }
    }

    /** An ANY table whose rules all match. */
    private static String any(String type, String outputs, String... entries) {
        return table("ANY", type, outputs, entries).replaceAll("<inputEntry><text>\\d+</text>", "<inputEntry><text>-</text>");
    }

    // ---- an output clause of any type --------------------------------------------------------------

    @Test
    void an_output_of_any_type_gives_each_entry_its_own_value() {
        var graph = graph(decision("", output("Any", "", ""), "10", "\"big\"", "date(\"2025-01-31\")", "[1]"));

        assertThat(value(graph, 1)).isEqualTo(BigDecimal.TEN);
        assertThat(value(graph, 2)).isEqualTo("big");
        assertThat(value(graph, 3)).isEqualTo(LocalDate.of(2025, 1, 31));
        assertThat(value(graph, 4)).isEqualTo(numbers(1));
    }

    /** The reviewed example: a default or a value list does not make text of them (case 13). */
    @Test
    void outputs_of_any_type_keep_their_values_beside_a_default_and_output_values() {
        var graph = graph(decision("", output("a", "Any", "", "10") + output("b", "feel:Any", "\"p\",\"q\"", "[\"p\"]"),
                "1 ;; false", "\"q\" ;; 2"));

        assertThat(graph.type("D").feelName()).isEqualTo("context<a: Any, b: Any>");
        assertThat(value(graph, 1)).isEqualTo(Map.of("a", BigDecimal.ONE, "b", false));
        assertThat(value(graph, 2)).isEqualTo(Map.of("a", "q", "b", new BigDecimal(2)));
        assertThat(value(graph, 3)).isEqualTo(Map.of("a", BigDecimal.TEN, "b", List.of("p")));
    }

    /** Any says nothing of the values, so the decision's type, or the type its entries share, types the output. */
    @Test
    void an_output_of_any_type_is_typed_as_one_that_declares_none() {
        assertThat(column(graph(decision("number", output("Any", "", ""), "1", "any")))).isEqualTo(
                column(graph(decision("number", output("", "", ""), "1", "any"))));
        assertThat(graph(decision("", output("Any", "1,2", "2"), "1", "2")).type("D").feelName()).isEqualTo("number");
        assertThat(value(graph(table("PRIORITY", "", output("Any", "2,1", ""), "1", "2")), 1)).isEqualTo(BigDecimal.ONE);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "UNIQUE | 1,\"a\" | the output value list must be a list of values of one type",
        "PRIORITY | \"a\",\"b\" | PRIORITY ranks single values by its output values, but its entries are of several types",
        "COLLECT\" aggregation=\"MAX | 1,2 | MAX combines single values, but its entries are of several types",
    })
    void an_output_of_any_type_that_one_type_must_hold_is_rejected(String hitPolicy, String values, String message) {
        var xml = table(hitPolicy, "", output("Any", values, ""), "\"a\"", "1");
        assertThatThrownBy(() -> model(xml)).isInstanceOf(InvalidDecisionTableException.class).hasMessage("Decision 'D', output 'o': " + message);
    }

    // ---- an output that declares nothing ------------------------------------------------------------

    /** Lists and contexts are kept beside a default and output values, which made text of them. */
    @Test
    void an_output_of_no_type_keeps_its_lists_beside_a_default_and_output_values() {
        var graph = graph(decision("", output("", "", "[9]"), "[1]", "{a: 1}"));
        var values = graph(decision("", output("", "\"p\",\"q\"", "\"q\""), "[\"p\"]", "\"p\""));

        assertThat(value(graph, 1)).isEqualTo(numbers(1));
        assertThat(value(graph, 2)).isEqualTo(Map.of("a", BigDecimal.ONE));
        assertThat(value(graph, 3)).isEqualTo(numbers(9));
        assertThat(value(values, 1)).isEqualTo(List.of("p"));
        assertThat(value(values, 2)).isEqualTo("p");
        assertThat(value(values, 3)).isEqualTo("q");
    }

    /** Single values of several types beside a default stay text, as before (case 13). */
    @Test
    void an_output_of_no_type_with_single_values_of_several_types_and_a_default_stays_a_string() {
        var graph = graph(decision("", output("", "", "10"), "1", "\"q\""));

        assertThat(column(graph).typed()).isTrue();
        assertThat(value(graph, 1)).isEqualTo("1");
        assertThat(value(graph, 3)).isEqualTo("10");
    }

    // ---- a table read alone --------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"tStrings | type 'tStrings' is a collection, which is not supported for outputs",
        "tPerson | type 'tPerson' is a structured item definition (with components), which is not supported",
        "Any | type 'Any' is not supported (string", "context | type 'context' is not supported (string"})
    void a_table_read_alone_still_holds_simple_values_only(String type, String message) {
        var dmn = new ByteArrayInputStream(decision("", output(type, "", ""), "\"a\"").getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> DmnReader.read(dmn)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageStartingWith("Decision 'D', output 'o': " + message);
    }
}
