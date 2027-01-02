/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.xml.datatype.DatatypeFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.HitPolicyViolationException;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidInputException;
import io.github.brunopacheco1.praecepta.engine.feel.ExpressionSyntaxException;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/**
 * Pins Praecepta's choice in each case of docs/DMN-CONFORMANCE.md that DMN 1.5 and the TCK leave open (#214),
 * on the expressions and models compared with Camunda and Drools there. Each test is named after its case.
 */
class ConformanceCasesTest {

    private static final String DEFINITIONS = """
            <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="https://example.com/m">
            %s
            </definitions>""";

    static DecisionGraph graph(String elements) {
        var xml = DEFINITIONS.formatted(elements);
        return DecisionGraph.builder().model(DmnReader.readModel(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))))
                .logValidationReport(false).build();
    }

    /** A literal expression evaluated as a decision of no requirements: its value, and FEEL's errors. */
    static DecisionGraph.Outcome evaluate(String text) {
        var escaped = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return graph("<decision id=\"d\" name=\"d\"><literalExpression><text>" + escaped + "</text></literalExpression></decision>")
                .evaluateWithErrors("d", Map.of());
    }

    static Object value(String text) {
        var outcome = evaluate(text);
        assertThat(outcome.errors()).as(text).isEmpty();
        return outcome.value();
    }

    static void nullWithError(String text) {
        var outcome = evaluate(text);
        assertThat(outcome.value()).as(text).isNull();
        assertThat(outcome.errors()).as(text).isNotEmpty();
    }

    static String input(String name, String type) {
        return "<inputData id=\"%s\" name=\"%s\"><variable name=\"%s\"%s/></inputData>".formatted(name, name, name,
                type == null ? "" : " typeRef=\"" + type + "\"");
    }

    /** A decision {@code t} whose decision table requires the input data named, of these inputs, output and rules. */
    static String table(String hitPolicy, String inputs, String output, String rules, String... requires) {
        var requirements = new StringBuilder();
        for (var name : requires) {
            requirements.append("<informationRequirement><requiredInput href=\"#").append(name).append("\"/></informationRequirement>");
        }
        return "<decision id=\"t\" name=\"t\"><variable name=\"t\"/>%s<decisionTable hitPolicy=\"%s\">%s%s%s</decisionTable></decision>"
                .formatted(requirements, hitPolicy, inputs, output, rules);
    }

    static String column(String text, String type, String values) {
        return "<input><inputExpression typeRef=\"%s\"><text>%s</text></inputExpression>%s</input>".formatted(type, text,
                values == null ? "" : "<inputValues><text>" + values + "</text></inputValues>");
    }

    /** A rule: its input entries, then its output entry. */
    static String rule(String... entries) {
        var rule = new StringBuilder("<rule>");
        for (int i = 0; i < entries.length - 1; i++) {
            rule.append("<inputEntry><text>").append(entries[i]).append("</text></inputEntry>");
        }
        return rule.append("<outputEntry><text>").append(entries[entries.length - 1]).append("</text></outputEntry></rule>").toString();
    }

    static Map<String, Object> inputs(Object... pairs) {
        if (pairs.length % 2 != 0) {
            throw new IllegalArgumentException("inputs(...) takes names and values in pairs");
        }
        var map = new HashMap<String, Object>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return map;
    }

    // ---- times and zones ------------------------------------------------------------------------

    /** Case 4: a time or date and time without a zone takes the other's offset, for {@code =} as for {@code <}. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "time(\"10:00:00\") = time(\"10:00:00+01:00\")",
            "time(\"09:00:00\") < time(\"10:00:00+01:00\")",
            "date and time(\"2025-01-01T10:00:00\") = date and time(\"2025-01-01T10:00:00+01:00\")",
            "date and time(\"2025-07-01T10:00:00\") = date and time(\"2025-07-01T10:00:00@Europe/Paris\")",
    })
    void case_04_a_value_without_a_zone_takes_the_others_offset(String text) {
        assertThat(value(text)).isEqualTo(true);
    }

    /** Case 5: times at offsets compare by instant, as XML Schema compares them. */
    @Test
    void case_05_times_at_different_offsets_compare_by_instant() {
        assertThat(value("time(\"09:00:00+01:00\") = time(\"08:00:00Z\")")).isEqualTo(true);
        assertThat(value("time(\"10:30:00+02:00\") = time(\"10:30:00+01:00\")")).isEqualTo(false);
        assertThat(value("time(\"10:30:00+02:00\") < time(\"10:00:00+01:00\")")).isEqualTo(true);
    }

    /**
     * Case 9: a time in a zone whose offset changes compares only with a time in the same zone; with any other it is
     * null, with an error. A zone with one fixed offset is that offset.
     */
    @Test
    void case_09_a_time_in_a_zone_compares_only_within_it() {
        nullWithError("time(\"10:00:00@Europe/Paris\") = time(\"09:00:00Z\")");
        nullWithError("time(\"10:00:00@Europe/Paris\") = time(\"10:00:00\")");
        nullWithError("time(\"10:00:00@Europe/Paris\") = time(\"09:00:00@Europe/Lisbon\")");
        assertThat(value("time(\"10:00:00@Europe/Paris\") < time(\"11:00:00@Europe/Paris\")")).isEqualTo(true);
        assertThat(value("time(\"00:01:00@Etc/UTC\") = time(\"00:01:00Z\")")).isEqualTo(true);
    }

    /** Case 10: times subtract as they compare: by instant at offsets, by local time with one without a zone. */
    @Test
    void case_10_times_subtract_as_they_compare() {
        assertThat(value("time(\"10:00:00+02:00\") - time(\"09:00:00+01:00\")")).isEqualTo(Duration.ZERO);
        assertThat(value("time(\"10:00:00\") - time(\"09:00:00+01:00\")")).isEqualTo(Duration.ofHours(1));
        nullWithError("time(\"10:00:00@Europe/Paris\") - time(\"09:00:00Z\")");
        assertThat(value("time(\"00:00:00+14:00\") - time(\"23:59:59-12:00\")")).isEqualTo(Duration.parse("-PT49H59M59S"));
        assertThat(value("time(\"10:10:10+11:00\") - time(\"11:10:10+11:00\")")).isEqualTo(Duration.ofHours(-1));
    }

    /** Case 11: moved by months onto a local time its zone skips, a date and time moves forward by the gap. */
    @Test
    void case_11_a_skipped_local_time_moves_forward_by_the_gap() {
        assertThat(value("date and time(\"2025-01-30T02:30:00@Europe/Paris\") + duration(\"P2M\")"))
                .isEqualTo(ZonedDateTime.of(2025, 3, 30, 3, 30, 0, 0, ZoneId.of("Europe/Paris")));
    }

    /** Case 32: {@code now()} is in the JVM's default zone, with its zone id, to the millisecond; {@code today()} the date there. */
    @Test
    void case_32_now_and_today_are_in_the_default_zone() {
        var before = LocalDate.now();
        var now = (ZonedDateTime) value("now()");
        var today = value("today()");
        var after = LocalDate.now();

        assertThat(now.getZone()).isEqualTo(ZoneId.systemDefault());
        assertThat(now).isEqualTo(now.truncatedTo(ChronoUnit.MILLIS));
        assertThat(today).isIn(before, after);
    }

    // ---- missing values and blanks --------------------------------------------------------------

    /** Case 1: {@code -} matches a missing input, with or without input values. */
    @ParameterizedTest
    @CsvSource(nullValues = "none", value = {"none", "'1,2'"})
    void case_01_a_dash_matches_a_missing_input(String values) {
        var graph = graph(input("x", "number") + table("FIRST", column("x", "number", values), "<output/>", rule("-", "\"any\""), "x"));

        assertThat(graph.evaluate("t", inputs("x", null))).isEqualTo("any");
    }

    /** Case 3: an interval with a missing end holds neither it nor its {@code not(...)}; ends out of order make it false. */
    @Test
    void case_03_an_interval_with_a_missing_end_is_unknown() {
        var graph = graph(input("x", "number") + input("low", "number") + input("high", "number") + table("COLLECT",
                column("x", "number", null), "<output/>", rule("[low..high]", "\"in\"") + rule("not([low..high])", "\"not in\""),
                "x", "low", "high"));

        assertThat(graph.evaluate("t", inputs("x", BigDecimal.valueOf(20), "low", null, "high", BigDecimal.TEN))).isNull(); // no rule: null
        assertThat(graph.evaluate("t", inputs("x", BigDecimal.valueOf(5), "low", BigDecimal.TEN, "high", BigDecimal.ONE)))
                .isEqualTo(List.of("not in"));
    }

    /** Case 8: a table whose rules cover every number, but not a missing one, gives its default for a missing input. */
    @Test
    void case_08_a_missing_input_reaches_the_default_of_a_table_complete_without_it() {
        var graph = graph(input("x", "number") + table("UNIQUE", column("x", "number", null),
                "<output><defaultOutputEntry><text>\"default\"</text></defaultOutputEntry></output>",
                rule("&lt; 5", "\"low\"") + rule("&gt;= 5", "\"high\""), "x"));

        assertThat(graph.validationReport("t").issues()).isEmpty();
        assertThat(graph.evaluate("t", inputs("x", null))).isEqualTo("default");
        assertThat(graph.evaluate("t", inputs("x", BigDecimal.valueOf(3)))).isEqualTo("low");
    }

    /**
     * Case 12: blank text is missing; the empty string matches a cell that names it, as the cell's value, and is missing
     * to every other cell.
     */
    @Test
    void case_12_blank_text_is_missing_but_where_a_cell_names_the_empty_string() {
        var named = graph(input("s", "string") + table("COLLECT", column("s", "string", null), "<output/>",
                rule("null", "\"null\"") + rule("\"\"", "\"empty\"") + rule("-", "\"dash\""), "s"));
        var unnamed = graph(input("s", "string") + table("COLLECT", column("s", "string", null), "<output/>",
                rule("null", "\"null\"") + rule("-", "\"dash\""), "s"));

        assertThat(named.evaluate("t", inputs("s", ""))).isEqualTo(List.of("empty", "dash"));
        assertThat(named.evaluate("t", inputs("s", "  "))).isEqualTo(List.of("null", "dash"));
        assertThat(unnamed.evaluate("t", inputs("s", ""))).isEqualTo(List.of("null", "dash"));
    }

    /**
     * Case 16: input data outside its item definition's allowed values is taken as it is; a value not of its type throws,
     * and blank text is missing.
     */
    @Test
    void case_16_input_data_of_another_type_throws_and_allowed_values_are_not_checked() {
        var graph = graph("""
                <itemDefinition name="tAge"><typeRef>number</typeRef><allowedValues><text>[0..120]</text></allowedValues></itemDefinition>"""
                + input("age", "tAge") + input("n", "number") + """
                <decision id="d" name="d"><informationRequirement><requiredInput href="#age"/></informationRequirement>
                  <literalExpression><text>age</text></literalExpression></decision>
                <decision id="e" name="e"><informationRequirement><requiredInput href="#n"/></informationRequirement>
                  <literalExpression><text>n + 1</text></literalExpression></decision>""");

        assertThat(graph.evaluate("d", inputs("age", BigDecimal.valueOf(200)))).isEqualTo(BigDecimal.valueOf(200));
        var text = inputs("n", "abc");
        assertThatThrownBy(() -> graph.evaluate("e", text)).isInstanceOf(InvalidInputException.class);
        var blank = graph.evaluateWithErrors("e", inputs("n", ""));
        assertThat(blank.value()).isNull();
        assertThat(blank.errors()).isNotEmpty();
    }

    /** Case 17: an input data without a type that a number column reads is read as a number, from text too. */
    @Test
    void case_17_an_untyped_input_data_takes_the_type_of_the_column_that_reads_it() {
        var graph = graph(input("x", null) + table("FIRST", column("x", "number", null), "<output/>",
                rule("&gt; 5", "\"big\"") + rule("-", "\"other\""), "x"));

        assertThat(graph.evaluate("t", inputs("x", BigDecimal.TEN))).isEqualTo("big");
        assertThat(graph.evaluate("t", inputs("x", "10"))).isEqualTo("big");
        var ten = inputs("x", "ten");
        assertThatThrownBy(() -> graph.evaluate("t", ten)).isInstanceOf(InvalidInputException.class);
    }

    /** Case 17: given as text, such an input data is a string to FEEL, which the report says where FEEL does not read one. */
    @Test
    void case_17_an_untyped_input_data_given_as_text_is_reported_where_feel_misreads_it() {
        var model = DecisionGraph.builder().inputData("x", FeelType.ANY).inputData("y", FeelType.ANY).literalDecision("d", "x > y")
                .logValidationReport(false);
        var values = model.build();
        var graph = model.inputDataFromText(true).build();

        assertThat(graph.evaluate("d", inputs("x", "40", "y", "5"))).isEqualTo(false);
        assertThat(graph.validationReport().issues(ValidationReport.Kind.NEEDS_MODEL)).extracting(ValidationReport.Issue::detail)
                .singleElement().asString().startsWith("decision 'd' reads input data 'x', 'y', which declare no type")
                .contains("compares two values as text, where \"40\" is before \"5\"");
        assertThat(values.evaluate("d", inputs("x", 40, "y", 5))).isEqualTo(true);
        assertThat(values.validationReport().issues()).isEmpty();
    }

    // ---- names and scopes -----------------------------------------------------------------------

    /** Case 15: a name is the requirement of that whole name if there is one, else a path into the longest before a dot. */
    @Test
    void case_15_the_whole_name_wins_over_a_path() {
        var both = graph("""
                <inputData id="p" name="Pricing"><variable name="Pricing"/></inputData>
                <inputData id="pd" name="Pricing.discount"><variable name="Pricing.discount" typeRef="number"/></inputData>
                <decision id="d" name="d">
                  <informationRequirement><requiredInput href="#p"/></informationRequirement>
                  <informationRequirement><requiredInput href="#pd"/></informationRequirement>
                  <literalExpression><text>Pricing.discount</text></literalExpression></decision>""");
        var pathOnly = graph("""
                <inputData id="p" name="Pricing"><variable name="Pricing"/></inputData>
                <decision id="d" name="d"><informationRequirement><requiredInput href="#p"/></informationRequirement>
                  <literalExpression><text>Pricing.discount</text></literalExpression></decision>""");
        var pricing = Map.of("discount", new BigDecimal("0.1"));

        assertThat(both.evaluate("d", inputs("Pricing", pricing, "Pricing.discount", new BigDecimal("0.5")))).isEqualTo(new BigDecimal("0.5"));
        assertThat(pathOnly.evaluate("d", inputs("Pricing", pricing))).isEqualTo(new BigDecimal("0.1"));
    }

    /**
     * Case 22: a name in no scope is one the decision reads, which no requirement provides; in a filter, an entry of the
     * element tested, null where it has none; a built-in function's name there is the function only where invoked.
     */
    @Test
    void case_22_a_name_in_no_scope() {
        var graph = graph("<decision id=\"d\" name=\"d\"><literalExpression><text>Unknown Name + 1</text></literalExpression></decision>");

        assertThat(graph.canEvaluate("d")).isFalse();
        assertThat(graph.validationReport().issues(ValidationReport.Kind.MISSING_REQUIREMENT)).singleElement().asString()
                .contains("reads 'Unknown Name'");
        assertThat(value("[{a: 1}, {a: 2}][a > 1]")).isEqualTo(List.of(Map.of("a", BigDecimal.valueOf(2))));
        assertThat(evaluate("[{a: 1}, {b: 2}][a > 0]").value()).isEqualTo(List.of(Map.of("a", BigDecimal.ONE)));
        assertThat(value("[{count: 1}][count > 0]")).isEqualTo(List.of(Map.of("count", BigDecimal.ONE)));
        assertThat(value("[1, 2][count(item) = 0]")).isEqualTo(List.of());
    }

    /**
     * Case 24: after {@code in}, a {@code ?} in the endpoint of a comparison or an interval is the value the cell tests,
     * and one in a boolean expression is the value before {@code in}.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "100 in (&gt; ?)   | 5   | hit",
            "100 in (&gt; ?)   | 200 |",
            "5 in [?..10]      | 5   | hit",
            "5 in [?..10]      | 200 |",
            "100 in (? &gt; 5) | 5   | hit",
            "100 in (? &gt; 5) | 200 | hit",
    })
    void case_24_a_question_mark_in_a_range_after_in_is_the_value_the_cell_tests(String cell, int x, String expected) {
        var graph = graph(input("x", "number") + table("UNIQUE", column("x", "number", null), "<output/>", rule(cell, "\"hit\""), "x"));

        assertThat(graph.evaluate("t", inputs("x", x))).isEqualTo(expected);
    }

    /** Case 24: where no cell tests a value, the {@code ?} of a comparison after {@code in} is a name in no scope (case 22). */
    @Test
    void case_24_a_question_mark_in_a_range_that_no_cell_tests_is_a_missing_requirement() {
        var graph = graph("<decision id=\"d\" name=\"d\"><literalExpression><text>100 in (&gt; ?)</text></literalExpression></decision>");

        assertThat(graph.validationReport().issues(ValidationReport.Kind.MISSING_REQUIREMENT)).singleElement()
                .satisfies(issue -> assertThat(issue.detail()).contains("'?'"));
    }

    /**
     * Case 25: a decision table read alone reads a name that is not one of its columns as an input of the engine, of the
     * type of the column whose cell names it.
     */
    @Test
    void case_25_a_table_read_alone_reads_a_name_it_does_not_have_as_an_input() {
        var dmn = DEFINITIONS.formatted(table("FIRST", column("x", "number", null), "<output/>",
                rule("&gt; limit", "\"over\"") + rule("-", "\"under\"")));
        var table = DmnReader.read(new ByteArrayInputStream(dmn.getBytes(StandardCharsets.UTF_8)));
        var engine = PraeceptaEngine.<Map<String, String>, Map<String, String>>builder().table(table)
                .inputs(PraeceptaInput::new)
                .output(PraeceptaOutput::values).logValidationReport(false).build();

        assertThat(table.namedInputs()).containsEntry("limit", ColumnType.NUMBER);
        assertThat(engine.evaluate(Map.of("x", "10", "limit", "5"))).containsExactly(Map.of("t", "over"));
    }

    /** Case 35: a business knowledge model may invoke itself, with or without requiring itself; an endless one is null. */
    @Test
    void case_35_a_business_knowledge_model_may_invoke_itself() {
        var model = """
                <businessKnowledgeModel id="f" name="fact">%s
                  <encapsulatedLogic><formalParameter name="n" typeRef="number"/>
                    <literalExpression><text>%s</text></literalExpression></encapsulatedLogic>
                </businessKnowledgeModel>
                <decision id="d" name="d"><knowledgeRequirement><requiredKnowledge href="#f"/></knowledgeRequirement>
                  <literalExpression><text>fact(5)</text></literalExpression></decision>""";
        var factorial = "if n &lt;= 1 then 1 else n * fact(n - 1)";
        var self = "<knowledgeRequirement><requiredKnowledge href=\"#f\"/></knowledgeRequirement>";

        assertThat(graph(model.formatted("", factorial)).evaluate("d", Map.of())).isEqualTo(BigDecimal.valueOf(120));
        assertThat(graph(model.formatted(self, factorial)).evaluate("d", Map.of())).isEqualTo(BigDecimal.valueOf(120));
        var endless = graph(model.formatted("", "fact(n + 1)")).evaluateWithErrors("d", Map.of());
        assertThat(endless.value()).isNull();
        assertThat(endless.errors().get("d")).anyMatch(error -> error.contains("more deeply than Praecepta evaluates"));
    }

    // ---- tables ---------------------------------------------------------------------------------

    /** Case 2: a value outside a column's input values throws; a missing one is allowed. A cell that only such a value satisfies is reported. */
    @Test
    void case_02_a_value_outside_the_input_values_throws() {
        var graph = graph(input("s", "string") + table("FIRST", column("s", "string", "\"a\",\"b\""), "<output/>",
                rule("\"c\"", "\"lost\"") + rule("-", "\"any\""), "s"));

        var outside = inputs("s", "c");
        assertThatThrownBy(() -> graph.evaluate("t", outside)).isInstanceOf(InvalidInputException.class);
        assertThat(graph.evaluate("t", inputs("s", null))).isEqualTo("any");
        assertThat(graph.validationReport("t").issues()).singleElement().satisfies(issue -> {
            assertThat(issue.kind()).isEqualTo(ValidationReport.Kind.UNMATCHABLE_CELL);
            assertThat(issue.ruleIds()).containsExactly(1);
        });
    }

    /**
     * Case 24: a boolean condition that does not name {@code ?} is a value the input is compared with. In a column of
     * another type it matches no value, which the table's report says; a missing input may match it, where it is null. In a
     * boolean column whose input expression is the condition, the rule holds as meant.
     */
    @Test
    void case_24_a_condition_that_does_not_name_the_input_is_compared_with_it() {
        var elements = input("s", "string") + input("kind", "string") + input("n", "number");
        var rules = rule("kind = \"A\"", "\"kind\"") + rule("n &gt; 5", "\"n\"") + rule("? = \"x\" and n &gt; 5", "\"both\"");
        var graph = graph(elements + table("COLLECT", column("s", "string", null), "<output/>", rules, "s", "kind", "n"));

        assertThat(graph.evaluate("t", inputs("s", "x", "kind", "A", "n", BigDecimal.TEN))).isEqualTo(List.of("both"));
        assertThat(graph.evaluate("t", inputs("s", null, "kind", "A", "n", null))).isEqualTo(List.of("n"));
        assertThat(graph.validationReport("t").issues()).extracting(ValidationReport.Issue::kind, ValidationReport.Issue::ruleIds).containsExactly(
                tuple(ValidationReport.Kind.UNMATCHABLE_CELL, List.of(1)), tuple(ValidationReport.Kind.UNMATCHABLE_CELL, List.of(2)));

        var remedy = graph(elements + table("COLLECT", column("kind = \"A\"", "boolean", null) + column("n &gt; 5", "boolean", null),
                "<output/>", rule("true", "-", "\"kind\"") + rule("-", "true", "\"n\""), "kind", "n"));
        assertThat(remedy.evaluate("t", inputs("kind", "A", "n", BigDecimal.TEN))).isEqualTo(List.of("kind", "n"));
        assertThat(remedy.evaluate("t", inputs("kind", "B", "n", BigDecimal.TEN))).isEqualTo(List.of("n"));
        assertThat(remedy.validationReport("t").issues(ValidationReport.Kind.UNMATCHABLE_CELL)).isEmpty();
    }

    /** Case 7: a {@code null} default beside output values is a default; any other default outside them is rejected. */
    @Test
    void case_07_a_null_default_beside_output_values_is_accepted() {
        var output = "<output><outputValues><text>\"Approved\",\"Declined\"</text></outputValues>"
                + "<defaultOutputEntry><text>%s</text></defaultOutputEntry></output>";
        var graph = graph(input("x", "number") + table("FIRST", column("x", "number", null), output.formatted("null"),
                rule("&gt; 5", "\"Approved\""), "x"));

        assertThat(graph.evaluate("t", inputs("x", BigDecimal.ONE))).isNull();
        var other = input("x", "number") + table("FIRST", column("x", "number", null), output.formatted("\"Maybe\""),
                rule("&gt; 5", "\"Approved\""), "x");
        assertThatThrownBy(() -> graph(other)).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("is not in its output values");
    }

    /** Case 13: a value of another type than the table input it feeds is a type mismatch: the decision is not evaluated. */
    @Test
    void case_13_a_value_of_another_type_than_a_column_is_a_type_mismatch() {
        var graph = graph(input("x", "string") + table("FIRST", column("x", "number", null), "<output/>",
                rule("&gt; 5", "\"big\"") + rule("-", "\"other\""), "x"));

        assertThat(graph.canEvaluate("t")).isFalse();
        assertThat(graph.validationReport().issues(ValidationReport.Kind.TYPE_MISMATCH)).singleElement().asString()
                .contains("reads 'x', a string, into its input 'x', a number");
    }

    /** Case 27: a default output that reads an input is rejected; one that reads none is a value. */
    @Test
    void case_27_a_default_output_that_reads_an_input_is_rejected() {
        var output = "<output><defaultOutputEntry><text>%s</text></defaultOutputEntry></output>";
        var reads = input("x", "number") + table("FIRST", column("x", "number", null), output.formatted("x * 2"), rule("&gt; 5", "0"), "x");

        assertThatThrownBy(() -> graph(reads)).isInstanceOf(InvalidDecisionTableException.class).hasMessageContaining("reads 'x'");
        var constant = graph(input("x", "number") + table("FIRST", column("x", "number", null), output.formatted("2 * 2"),
                rule("&gt; 5", "0"), "x"));
        assertThat(constant.evaluate("t", inputs("x", BigDecimal.ONE))).isEqualTo(BigDecimal.valueOf(4));
    }

    // ---- the rest -------------------------------------------------------------------------------

    /** Case 21: the condition's value for the first element decides whether a filter is an index or a test. */
    @Test
    void case_21_the_first_element_decides_index_or_test() {
        assertThat(value("[1, 2, 3][if item = 1 then 1 else item > 1]")).isEqualTo(BigDecimal.ONE);
        assertThat(value("[1, 2, 3][if item = 1 then true else 1]")).isEqualTo(List.of(BigDecimal.ONE));
        assertThat(value("[][1]")).isNull();
        assertThat(value("[][item > 1]")).isEqualTo(List.of());
        assertThat(value("3[item > 2]")).isEqualTo(List.of(BigDecimal.valueOf(3)));
    }

    /** Case 21: a position whose type is not known may choose an element, so what takes the filter's value may take one. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            xs[i] + 1                 | 3
            -xs[i]                    | -2
            {a: xs[i]}.a * 10         | 20
            if xs[i] = 2 then 1 else 0 | 1
            """)
    void case_21_an_element_at_a_position_of_no_known_type_is_an_operand(String expression, BigDecimal value) {
        var graph = DecisionGraph.builder().inputData("xs", FeelType.listOf(ColumnType.NUMBER)).inputData("i", FeelType.ANY)
                .literalDecision("d", expression).logValidationReport(false).build();

        assertThat(graph.evaluate("d", Map.of("xs", List.of(1, 2, 3), "i", 2))).isEqualTo(value);
        assertThat(graph.validationReport().issues()).isEmpty();
    }

    /** Case 23: beyond a million steps, or 800 levels of invocation, an evaluation is null, with an error. */
    @Test
    void case_23_an_evaluation_beyond_its_limits_is_null() {
        var steps = evaluate("count(for i in 1..2000000 return i)");
        assertThat(steps.value()).isNull();
        assertThat(steps.errors().get("d")).anyMatch(error -> error.contains("more than 1000000 elements"));
        var depth = evaluate("{f: function(n) if n = 0 then 0 else 1 + f(n - 1), r: f(5000)}.r");
        assertThat(depth.value()).isNull();
        assertThat(depth.errors().get("d")).anyMatch(error -> error.contains("more deeply than Praecepta evaluates (800 levels)"));
        assertThat(value("string length(string join(for i in 1..200000 return \"abcdefghij\"))")).isEqualTo(BigDecimal.valueOf(2_000_000));
    }

    /** Case 31: {@code string()} of a list, a context, a range and a function. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '\'', value = {
            "string([1, \"a\", null])    | [1, \"a\", null]",
            "string({a: 1, b: \"x\"})    | {a: 1, b: \"x\"}",
            "string([1..10))             | [1..10)",
            "string(abs)                 | abs",
            "string(function(x) x + 1)   | function(x)",
    })
    void case_31_string_of_a_list_a_context_a_range_and_a_function(String text, String expected) {
        assertThat(value(text)).isEqualTo(expected);
    }

    /** Case 33: real numbers have FEEL's 34 digits. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "exp(4)                                                   | 54.59815003314423907811026120286088",
            "stddev([2, 4, 7, 5])                                     | 2.081665999466132735282297706979931",
            "5 ** 2.55                                                | 60.58617166606633673745724928244262",
            "(30000 * 0.0475 / 12) / (1 - (1 + 0.0475 / 12) ** -60)    | 562.7073593732659271562143285576524",
    })
    void case_33_real_numbers_have_34_digits(String text, String expected) {
        assertThat(value(text)).isEqualTo(new BigDecimal(expected));
    }

    /**
     * Case 37: a decision service of an imported model takes its parameters, and gives its outputs, by the names its own
     * model has for them, from a decision and from outside the model.
     */
    @Test
    void case_37_an_imported_service_keeps_its_own_models_names() {
        var x = new DecisionModel.InputData("x", FeelType.of(ColumnType.NUMBER));
        var twice = new DecisionModel.Decision("twice", List.of(), List.of("x"), new DecisionLogic.LiteralExpression("x * 2"));
        var half = new DecisionModel.Decision("half", List.of(), List.of("x"), new DecisionLogic.LiteralExpression("x / 2"));
        var both = new DecisionModel.DecisionService("Both", List.of("twice", "half"), List.of(), List.of(), List.of("x"), FeelType.ANY);
        var lib = new DecisionModel("Lib", List.of(x), List.of(twice, half), List.of(), List.of(both), Map.of(), "https://example.com/lib",
                List.of());
        var named = new DecisionModel.Decision("Named", List.of(), List.of(), List.of("Lib.Both"),
                new DecisionLogic.LiteralExpression("Lib.Both(x: 3).twice"));
        var graph = DecisionGraph.builder().model(new DecisionModel("M", List.of(), List.of(named), List.of(), List.of(), Map.of(),
                "https://example.com/m", List.of(new DecisionModel.Import("Lib", lib)))).logValidationReport(false).build();

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.evaluate("Named", Map.of())).isEqualTo(BigDecimal.valueOf(6));
        assertThat(graph.evaluateService("Lib.Both", Map.of("x", 3)).value())
                .isEqualTo(Map.of("twice", BigDecimal.valueOf(6), "half", new BigDecimal("1.5")));
    }

    /**
     * Case 41: a name in scope that starts with a keyword is the name, and a keyword alone the keyword; a built-in
     * function's name longer than the name in scope at the same place is the function, one as long is the name.
     */
    @Test
    void case_41_a_name_that_starts_with_a_keyword_or_a_built_in_function() {
        var one = Map.<String, Object>of("for x", BigDecimal.ONE, "true", BigDecimal.ONE, "date", BigDecimal.ONE,
                "date and time", BigDecimal.ONE);
        assertThat(FeelExpression.parse("for x + 1", List.of("for x")).evaluate(one::get)).isEqualTo(BigDecimal.valueOf(2));
        var forX = List.of("for x");
        assertThatThrownBy(() -> FeelExpression.parse("for x in [1] return x", forX)).isInstanceOf(ExpressionSyntaxException.class);
        assertThat(FeelExpression.parse("true", List.of("true")).evaluate(one::get)).isEqualTo(true);
        assertThat(FeelExpression.parse("date and time(\"2020-01-01T10:00:00\")", List.of("date")).evaluate(one::get))
                .isEqualTo(LocalDateTime.of(2020, 1, 1, 10, 0));
        assertThat(FeelExpression.parse("date and time(\"2020-01-01T10:00:00\")", List.of("date and time")).evaluate(one::get))
                .isNull();
    }

    /**
     * Case 42: a string as a context type's key is read as the key; a function definition with a parameter of a type
     * neither FEEL nor the model defines is null, with an error, wherever the parameter is.
     */
    @Test
    void case_42_a_context_type_s_string_key_and_a_parameter_of_no_known_type() {
        assertThat(value("{\"a b\": 1} instance of context<\"a b\": number>")).isEqualTo(true);
        nullWithError("(function(a: tUnknown, b: number) a)(1, 2)");
        nullWithError("(function(a: number, b: tUnknown) a)(1, 2)");
    }

    /** A decision D of a list of numbers, whose UNIQUE table gives these entries for x = 1 and 2, and a default. */
    private static String lists(String first, String second) {
        return """
                <itemDefinition name="tNumbers" isCollection="true"><typeRef>number</typeRef></itemDefinition>
                <inputData id="x" name="x"><variable name="x" typeRef="number"/></inputData>
                <decision id="d" name="D"><variable name="D" typeRef="tNumbers"/>
                  <informationRequirement><requiredInput href="#x"/></informationRequirement><decisionTable>
                  <input><inputExpression typeRef="number"><text>x</text></inputExpression></input>
                  <output name="o"><defaultOutputEntry><text>9</text></defaultOutputEntry></output>
                  <rule><inputEntry><text>1</text></inputEntry><outputEntry><text>%s</text></outputEntry></rule>
                  <rule><inputEntry><text>2</text></inputEntry><outputEntry><text>%s</text></outputEntry></rule>
                </decisionTable></decision>""".formatted(first, second);
    }

    @Test
    void case_26_a_literal_of_another_type_than_its_output_or_column_is_rejected() {
        var table = """
                <decision id="d" name="D"><decisionTable><input><inputExpression typeRef="number"><text>x</text></inputExpression></input>
                  <output name="o" typeRef="number"/>
                  <rule><inputEntry><text>%s</text></inputEntry><outputEntry><text>%s</text></outputEntry></rule></decisionTable></decision>""";
        for (var elements : List.of(table.formatted("-", "\"one\""), table.formatted("\"10\"", "1"), lists("[1]", "\"one\""))) {
            assertThatThrownBy(() -> graph(elements)).isInstanceOf(InvalidDecisionTableException.class).hasMessageContaining("Decision 'D', rule ");
        }
    }

    @Test
    void case_43_an_empty_input_expression_reads_camundas_input_variable() {
        var table = """
                <decision id="d" name="D"><decisionTable xmlns:camunda="http://camunda.org/schema/1.0/dmn">
                  <input label="Case Label"%s><inputExpression typeRef="string"><text/></inputExpression></input>
                  <output name="o" typeRef="string"/>
                  <rule><inputEntry><text>"x"</text></inputEntry><outputEntry><text>"hit"</text></outputEntry></rule>
                </decisionTable></decision>""";
        var variable = DmnReader.read(new ByteArrayInputStream(
                DEFINITIONS.formatted(table.formatted(" camunda:inputVariable=\"state\"")).getBytes(StandardCharsets.UTF_8)));
        var label = DmnReader.read(new ByteArrayInputStream(DEFINITIONS.formatted(table.formatted("")).getBytes(StandardCharsets.UTF_8)));

        assertThat(variable.inputs()).extracting(DecisionTable.InputColumn::name).containsExactly("state");
        assertThat(label.inputs()).extracting(DecisionTable.InputColumn::name).containsExactly("Case Label");
        var noName = new ByteArrayInputStream(DEFINITIONS.formatted(table.formatted(" camunda:inputVariable=\"my-state\""))
                .getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> DmnReader.read(noName)).isInstanceOf(InvalidDecisionTableException.class).hasMessageContaining("'my-state'");
    }

    /** Case 46: each column tests the value it reads, whatever the others read. */
    @Test
    void case_46_two_columns_of_one_input_each_test_it() {
        var graph = graph(input("x", "number") + table("UNIQUE", column("x", "number", null) + column("x", "number", null), "<output/>",
                "<rule><inputEntry><text>&gt; 5</text></inputEntry><inputEntry><text>&lt; 10</text></inputEntry>"
                        + "<outputEntry><text>\"in\"</text></outputEntry></rule>", "x"));

        assertThat(graph.evaluate("t", inputs("x", BigDecimal.valueOf(7)))).isEqualTo("in");
        assertThat(graph.evaluate("t", inputs("x", BigDecimal.valueOf(3)))).isNull();
        assertThat(graph.evaluate("t", inputs("x", BigDecimal.valueOf(12)))).isNull();
    }

    /** Case 47: ANY compares values as FEEL does. */
    @Test
    void case_47_any_compares_values_as_feel_does() {
        var rules = rule("-", "%s") + rule("-", "%s");
        var any = input("x", "number") + table("ANY", column("x", "number", null), "<output typeRef=\"Any\"/>", rules, "x");

        assertThat(graph(any.formatted("{a: 1.0, b: 2}", "{b: 2, a: 1}")).evaluate("t", inputs("x", BigDecimal.ONE)))
                .isEqualTo(Map.of("a", new BigDecimal("1.0"), "b", BigDecimal.valueOf(2)));
        var different = graph(any.formatted("\"10\"", "10"));
        var one = inputs("x", BigDecimal.ONE);
        assertThatThrownBy(() -> different.evaluate("t", one)).isInstanceOf(HitPolicyViolationException.class);
    }

    /** Case 48: null takes the place of an argument that does not convert, but for a primitive type, which has no null. */
    @Test
    void case_48_null_takes_the_place_of_an_argument_that_does_not_convert() {
        var calls = new ArrayList<List<Object>>();
        var functions = ExternalFunctions.builder().add("a.B.isBlocked(java.lang.String,int)", a -> {
            calls.add(Arrays.asList(a));
            return a[0] != null;
        }).add("a.B.count(java.util.List)", a -> a[0] == null ? "none" : ((List<?>) a[0]).size()).build();
        var model = DEFINITIONS.formatted("""
                <decision id="D" name="D"><knowledgeRequirement><requiredKnowledge href="#is"/></knowledgeRequirement>
                  <literalExpression><text>is(%s)</text></literalExpression></decision>
                <businessKnowledgeModel id="is" name="is"><variable name="is"/><encapsulatedLogic><formalParameter name="a"/>
                  <formalParameter name="b"/><literalExpression><text>(function(s, n) external {java: {class: "a.B",
                    method signature: "isBlocked(java.lang.String, int)"}})(a, b)</text></literalExpression></encapsulatedLogic>
                </businessKnowledgeModel>""");

        // as 10.3.2.13.3 has it: the function is called with null, and the error says so
        var outcome = DecisionGraph.read(dmn(model.formatted("1, 1")), functions).evaluateWithErrors("D", Map.of());
        assertThat(outcome.value()).isEqualTo(false);
        assertThat(outcome.errorsOf("D")).containsExactly(
                "parameter 1 of the Java function a.B.isBlocked(java.lang.String,int) does not take 1: null is passed");
        assertThat(calls).containsExactly(Arrays.asList(null, 1));
        calls.clear();

        // an int has no null, so that there is no call to make
        for (var arguments : List.of("\"x\", 1.5", "\"x\", 3000000000", "\"x\", \"1\"", "\"x\", null")) {
            outcome = DecisionGraph.read(dmn(model.formatted(arguments)), functions).evaluateWithErrors("D", Map.of());
            assertThat(outcome.value()).as(arguments).isNull();
            assertThat(outcome.errorsOf("D")).as(arguments).singleElement().asString()
                    .startsWith("parameter 2 of the Java function a.B.isBlocked(java.lang.String,int) does not take ").endsWith(": not called");
        }
        assertThat(calls).as("never called").isEmpty();
        assertThat(DecisionGraph.read(dmn(model.formatted("null, 1")), functions).evaluateWithErrors("D", Map.of()).value())
                .as("null is passed as null").isEqualTo(false);

        // the argument is null, and not the element of it that does not convert
        var count = "(function(list) external {java: {class: \"a.B\", method signature: \"count(java.util.List)\"}})(%s)";
        var scope = FeelExpression.scope(List.of(), Map.of()).externalFunctions(functions);
        assertThat(FeelExpression.parse(count.formatted("[1, 2]"), scope).evaluate(name -> null)).isEqualTo(BigDecimal.TWO);
        assertThat(FeelExpression.parse(count.formatted("[1, [1..2]]"), scope).evaluate(name -> null)).isEqualTo("none");
    }

    private static ByteArrayInputStream dmn(String xml) {
        return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
    }

    /** Case 49: dates, times and durations convert as Table 47 has it where both sides have the value, and are never cut. */
    @Test
    void case_49_a_date_time_or_duration_converts_exactly_or_not_at_all() {
        var xml = DatatypeFactory.newDefaultInstance();
        var functions = ExternalFunctions.builder().add("a.B.text(java.lang.Object)", a -> a[0] == null ? "none" : a[0].toString())
                .add("a.B.date(java.lang.String)", a -> xml.newXMLGregorianCalendar((String) a[0]))
                .add("a.B.duration(java.lang.String)", a -> xml.newDuration((String) a[0])).build();
        var entry = "%s: function(x) external {java: {class: \"a.B\", method signature: \"%s\"}}, ";
        var context = "{" + entry.formatted("text", "text(java.lang.Object)") + entry.formatted("date", "date(java.lang.String)")
                + entry.formatted("span", "duration(java.lang.String)");
        var scope = FeelExpression.scope(List.of(), Map.of()).externalFunctions(functions);

        var converted = FeelExpression.parse(context + """
                r: [text(@"2027-01-31"), text(@"10:30:00"), text(@"2027-07-31T10:30:00@Europe/Paris"), text(@"PT36H"), text(@"P14M"),
                    date("2027-01-31"), date("2027-01-31T10:30:00Z"), date("2027-12-31T24:00:00"), span("PT36H"), span("P14M")]}.r""", scope);
        var errors = new ArrayList<String>();
        assertThat(converted.evaluate(name -> null, errors::add)).isEqualTo(FeelExpression.parse("""
                ["2027-01-31", "10:30:00", "2027-07-31T10:30:00+02:00", "P1DT12H0M0S", "P1Y2M",
                 @"2027-01-31", @"2027-01-31T10:30:00Z", @"2028-01-01T00:00:00", @"P1DT12H", @"P1Y2M"]""").evaluate(name -> null));
        assertThat(errors).isEmpty();

        for (var call : List.of("text(@\"10:30:00@Europe/Paris\")", "text(@\"1800-01-01T00:00:00@Europe/Paris\")", "text(@\"0000-01-01\")",
                "date(\"2027\")", "date(\"2027-01-31Z\")", "date(\"10:30:00.0000000001\")", "date(\"1000000000-01-01\")",
                "span(\"P1M1D\")", "span(\"P0Y0M0DT1H0M0S\")")) {
            errors.clear();
            FeelExpression.parse(context + "r: " + call + "}.r", scope).evaluate(name -> null, errors::add);
            assertThat(errors).as(call).singleElement().asString()
                    .contains(call.startsWith("text") ? "does not take" : "gave a value FEEL has no type for");
        }
    }

    /** Case 50: words with a keyword among them are an expression where the model declares the first name, else a name. */
    @Test
    void case_50_an_input_expression_that_holds_a_keyword() {
        var expression = table("UNIQUE", column("a or b", "boolean", null), "<output/>", rule("true", "\"hit\""), "a", "b");
        var component = table("UNIQUE", column("a.b or c", "boolean", null), "<output/>", rule("true", "\"hit\""), "a");
        var type = """
                <itemDefinition name="tA"><itemComponent name="b"><typeRef>boolean</typeRef></itemComponent>
                  <itemComponent name="b or c"><typeRef>boolean</typeRef></itemComponent></itemDefinition>""";

        assertThat(graph(input("a", "boolean") + input("b", "boolean") + expression).evaluate("t", inputs("a", false, "b", true)))
                .isEqualTo("hit");
        assertThat(graph(type + input("a", "tA") + component).evaluate("t", inputs("a", Map.of("b", false, "b or c", true)))).isEqualTo("hit");
        var alone = DmnReader.read(new ByteArrayInputStream(DEFINITIONS.formatted(expression).getBytes(StandardCharsets.UTF_8)));
        assertThat(alone.inputs()).extracting(DecisionTable.InputColumn::name).containsExactly("a or b");
    }

    @Test
    void case_44_a_context_of_no_declared_entries_is_checked_to_be_one() {
        var graph = graph("""
                <inputData id="x" name="x"><variable name="x" typeRef="context"/></inputData>
                <decision id="c" name="C"><variable name="C" typeRef="feel:context"/>
                  <literalExpression><text>{a: 1}</text></literalExpression></decision>
                <decision id="n" name="N"><variable name="N" typeRef="context"/><literalExpression><text>5</text></literalExpression></decision>
                <decision id="i" name="I"><informationRequirement><requiredInput href="#x"/></informationRequirement>
                  <literalExpression><text>x</text></literalExpression></decision>""");

        assertThat(graph.evaluate("C", Map.of())).isEqualTo(Map.of("a", BigDecimal.ONE));
        assertThat(graph.evaluate("N", Map.of())).isNull();
        assertThat(graph.validationReport().issues()).extracting(ValidationReport.Issue::kind).containsExactly(ValidationReport.Kind.ALWAYS_NULL);
        assertThat(graph.evaluate("I", Map.of("x", Map.of("a", 1, "b", "c")))).isEqualTo(Map.of("a", BigDecimal.ONE, "b", "c"));
        var wrong = Map.<String, Object>of("x", 5);
        assertThatThrownBy(() -> graph.evaluate("I", wrong)).isInstanceOf(InvalidInputException.class);
        nullWithError("{} instance of context");
    }

    @Test
    void case_45_an_output_entry_that_is_a_list_is_that_list() {
        var graph = graph(lists("[1, 2]", "3"));

        assertThat(graph.evaluate("D", Map.of("x", 1))).isEqualTo(List.of(BigDecimal.ONE, BigDecimal.valueOf(2)));
        assertThat(graph.evaluate("D", Map.of("x", 2))).as("a list of one").isEqualTo(List.of(BigDecimal.valueOf(3)));
        assertThat(graph.evaluate("D", Map.of("x", 3))).as("the default").isEqualTo(List.of(BigDecimal.valueOf(9)));
    }

    /** Case 45: MIN and MAX are FEEL's functions, which give null, with an error, for values that it does not order. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            false                                   | [{a: 1}]                                | not false
            1                                       | "a"                                     | not 1 and "a"
            x                                       | "a"                                     | not 1 and "a"
            [1]                                     | [2]                                     | not [1]
            {a: 1}                                  | 1                                       | not a context
            time("10:00:00@Europe/Paris")           | time("10:00:00@Europe/Lisbon")          | not 10:00:00@Europe/Paris and
            """)
    void case_45_min_and_max_of_values_that_feel_does_not_order_are_null(String one, String other, String why) {
        for (var function : List.of("min", "max")) {
            var graph = graph(input("x", "number") + table("COLLECT\" aggregation=\"" + function.toUpperCase(Locale.ROOT),
                    column("x", "number", null), "<output/>", rule("-", one) + rule("&gt; 1", "null") + rule("-", other), "x"));

            var table = graph.evaluateWithErrors("t", Map.of("x", 1));
            var feel = evaluate(function + "([" + one.replace("x", "1") + ", " + other + "])");

            assertThat(table.value()).isNull();
            assertThat(table.errors().get("t")).singleElement().asString().startsWith(function + "(...) takes values that compare").contains(why);
            assertThat(table.errors()).containsEntry("t", feel.errors().get("d"));
        }
    }

    /** Case 45: times with and without a zone, and dates and times, are ordered, though they are values of two kinds of Java. */
    @Test
    void case_45_max_of_a_time_with_a_zone_and_one_without() {
        var graph = graph(input("x", "number") + table("COLLECT\" aggregation=\"MAX", column("x", "number", null), "<output/>",
                rule("-", "time(\"10:00:00Z\")") + rule("-", "time(\"11:00:00\")"), "x"));

        assertThat(graph.evaluate("t", Map.of("x", 1))).isEqualTo(value("time(\"11:00:00\")"));
    }
}
