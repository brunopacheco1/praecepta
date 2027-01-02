/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static io.github.brunopacheco1.praecepta.engine.ConformanceCasesTest.column;
import static io.github.brunopacheco1.praecepta.engine.ConformanceCasesTest.graph;
import static io.github.brunopacheco1.praecepta.engine.ConformanceCasesTest.input;
import static io.github.brunopacheco1.praecepta.engine.ConformanceCasesTest.table;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
import io.github.brunopacheco1.praecepta.engine.beans.Praeceptum;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;

/** The cells that match no value of their column ({@link Kind#UNMATCHABLE_CELL}), and those that are not reported. */
class UnmatchableCellsTest {

    private static final String TRACKS = "\"FAST\",\"SMALL\"";

    // ---- cells outside the declared input values, and cells no value satisfies ------------------

    /** Whatever the hit policy: under COLLECT or RULE ORDER, nothing else shows that the rule is lost. */
    @ParameterizedTest
    @EnumSource(value = HitPolicy.class, names = {"UNIQUE", "ANY", "FIRST", "COLLECT", "RULE_ORDER"})
    void a_cell_outside_the_input_values_is_reported_under_every_hit_policy(HitPolicy policy) {
        var report = report(builder(policy, rule(1, "\"FAST\""), rule(2, "\"SMALL\""), rule(3, "\"MULTI\"")).allowedValues("x", TRACKS));
        assertThat(report).hasToString("WARNING rule 3, column 'x': '\"MULTI\"' holds for none of the column's input values (\"FAST\",\"SMALL\"), "
                + "and any other value is rejected, so the rule never matches; correct the cell or the input values");
        assertThat(report.issues()).singleElement().satisfies(issue -> {
            assertThat(issue.kind()).isEqualTo(Kind.UNMATCHABLE_CELL);
            assertThat(issue.severity()).isEqualTo(Severity.WARNING);
            assertThat(issue.ruleIds()).containsExactly(3);
            assertThat(issue.example()).isEmpty();
        });
    }

    /** One cause, one warning: such a rule is not reported as unreachable too, which means covered by other rules. */
    @Test
    void a_rule_no_valid_input_matches_is_not_reported_as_unreachable_too() {
        var report = report(builder(HitPolicy.FIRST, rule(1, "\"FAST\""), rule(2, "\"MULTI\""), rule(3, "\"FAST\""), rule(4, "-"))
                .allowedValues("x", TRACKS));
        assertThat(report.issues(Kind.UNMATCHABLE_CELL)).extracting(Issue::ruleIds).containsExactly(List.of(2));
        assertThat(report.issues(Kind.UNREACHABLE_RULE)).extracting(Issue::ruleIds).containsExactly(List.of(3));
    }

    @Test
    void each_cell_of_a_rule_is_reported_in_rule_order() {
        var report = report(builder(HitPolicy.COLLECT, rule(7, "\"OTHER\"", "n", "> 200"), rule(5, "\"FAST\"", "n", "-"),
                rule(3, "-", "n", "< 0")).columnType("n", ColumnType.NUMBER).allowedValues("x", TRACKS).allowedValues("n", "[0..100]"));
        assertThat(report.issues(Kind.UNMATCHABLE_CELL)).extracting(Issue::ruleIds).containsExactly(List.of(7), List.of(7), List.of(3));
        assertThat(report.issues(Kind.UNMATCHABLE_CELL)).extracting(Issue::detail)
                .anyMatch(detail -> detail.startsWith("rule 7, column 'x': '\"OTHER\"'"))
                .anyMatch(detail -> detail.startsWith("rule 7, column 'n': '> 200'"))
                .anyMatch(detail -> detail.startsWith("rule 3, column 'n': '< 0'"));
    }

    /** A cell that some input value satisfies, or that a missing value does, which is always allowed, is not reported. */
    @ParameterizedTest
    @ValueSource(strings = {"-", "\"FAST\"", "\"FAST\",\"MULTI\"", "not(\"MULTI\")", "not(\"FAST\",\"SMALL\")", "null", "\"MULTI\",null",
            "!= \"FAST\"", "not(\"FAST\")"})
    void a_cell_some_valid_input_satisfies_is_not_reported(String cell) {
        assertThat(report(builder(HitPolicy.COLLECT, rule(1, cell)).allowedValues("x", TRACKS)).issues(Kind.UNMATCHABLE_CELL)).isEmpty();
    }

    /** Without input values, every string is one; a comparison no value of the type satisfies still matches none. */
    @Test
    void without_input_values_only_a_cell_no_value_of_the_type_satisfies_is_reported() {
        assertThat(report(builder(HitPolicy.COLLECT, rule(1, "\"ANYTHING\""), rule(2, "> \"M\""))).issues(Kind.UNMATCHABLE_CELL)).isEmpty();
        var times = report(builder(HitPolicy.COLLECT, rule(1, "< time(\"00:00:00\")"), rule(2, ">= time(\"00:00:00\")"))
                .columnType("x", ColumnType.TIME));
        assertThat(times.issues(Kind.UNMATCHABLE_CELL)).singleElement().asString().isEqualTo(
                "WARNING rule 1, column 'x': '< time(\"00:00:00\")' holds for no time the column takes, so the rule never matches");
    }

    /** A getter of times without a zone gives no time a literal in a zone compares with; map-based inputs may. */
    @Test
    void a_cell_the_columns_getter_gives_no_value_for_is_reported() {
        var rules = List.of(rule(1, "time(\"10:30:00@Europe/Paris\")"));
        var bound = PraeceptaEngine.<LocalTime, String>builder().hitPolicy(HitPolicy.COLLECT).timeInput("x", time -> time)
                .output(output -> output.values().get("out")).rules(rules).logValidationReport(false).build();
        assertThat(bound.validationReport().issues(Kind.UNMATCHABLE_CELL)).hasSize(1);
        assertThat(bound.evaluate(LocalTime.of(10, 30))).isEmpty();
        var fromText = report(builder(HitPolicy.COLLECT, rules.getFirst()).columnType("x", ColumnType.TIME));
        assertThat(fromText.issues(Kind.UNMATCHABLE_CELL)).isEmpty();
    }

    /** The input values of a list column are its elements': a cell that no element satisfies matches no list. */
    @Test
    void a_list_columns_cell_is_reported_when_no_element_it_may_hold_satisfies_it() {
        var report = report(builder(HitPolicy.COLLECT, rule(1, "\"FAST\""), rule(2, "\"MULTI\""), rule(3, "not(\"MULTI\")"), rule(4, "null"),
                rule(5, "-"), rule(6, "not(\"FAST\",\"SMALL\")")).listColumnType("x", ColumnType.STRING).allowedValues("x", TRACKS));
        assertThat(report.issues(Kind.UNMATCHABLE_CELL)).extracting(Issue::ruleIds).containsExactly(List.of(2));
    }

    private enum Track { FAST, SMALL }

    /** An enum is its column's input values. */
    @Test
    void a_cell_that_names_no_constant_of_the_columns_enum_is_reported() {
        var engine = PraeceptaEngine.<Track, String>builder().hitPolicy(HitPolicy.COLLECT).enumInput("x", Track.class, track -> track)
                .output(output -> output.values().get("out")).rules(List.of(rule(1, "FAST"), rule(2, "MULTI")))
                .logValidationReport(false).build();
        assertThat(engine.validationReport().issues(Kind.UNMATCHABLE_CELL)).singleElement().asString()
                .startsWith("WARNING rule 2, column 'x': 'MULTI' holds for none of the column's input values (\"FAST\", \"SMALL\")");
    }

    /** The report of a decision graph's table, and of a table a boxed expression or a knowledge model holds. */
    @Test
    void the_tables_of_a_graph_report_their_cells() {
        var rows = ConformanceCasesTest.rule("\"MULTI\"", "1") + ConformanceCasesTest.rule("\"FAST\"", "2");
        var inGraph = graph(input("x", "string") + table("COLLECT", column("x", "string", TRACKS), "<output/>", rows, "x"));
        assertThat(inGraph.validationReport("t").issues(Kind.UNMATCHABLE_CELL)).singleElement().asString()
                .startsWith("WARNING rule 1, column 'x': '\"MULTI\"' holds for none of the column's input values");
        assertThat(inGraph.canEvaluate("t")).isTrue();
        var boxed = graph(input("x", "string") + """
                <decision id="c" name="c"><informationRequirement><requiredInput href="#x"/></informationRequirement>
                  <context><contextEntry><variable name="found"/>
                    <decisionTable hitPolicy="COLLECT">%s<output/>%s</decisionTable></contextEntry></context>
                </decision>""".formatted(column("x", "string", TRACKS), rows));
        assertThat(boxed.validationReport("c").issues(Kind.UNMATCHABLE_CELL)).hasSize(1);
    }

    /** A WARNING: a table that has one is rejected only where the caller asks for no warning either. */
    @Test
    void it_rejects_a_table_at_fail_on_warning_only() {
        var builder = builder(HitPolicy.COLLECT, rule(1, "\"MULTI\"")).allowedValues("x", TRACKS);
        assertThat(builder.failOn(Severity.ERROR).build().evaluate(Map.of("x", "FAST"))).isEmpty();
        builder.failOn(Severity.WARNING);
        assertThatThrownBy(builder::build).isInstanceOf(InvalidDecisionTableException.class).hasMessageContaining("holds for none");
    }

    /** Column names and cells of real files are long expressions: each is cut, on one line. */
    @Test
    void long_texts_are_shortened() {
        var values = new ArrayList<String>();
        for (int i = 0; i < 200; i++) {
            values.add("\"V" + i + "\"");
        }
        var report = report(builder(HitPolicy.COLLECT, rule(1, "\"" + "long ".repeat(100) + "\"")).allowedValues("x", String.join(",\n ", values)));
        var text = report.issues(Kind.UNMATCHABLE_CELL).getFirst().detail();
        assertThat(text).doesNotContain("\n").hasSizeLessThan(700).contains("...' holds for none").contains("\"V0\", \"V1\"");
    }

    /** A few mask operations a class and column: nothing beside what building the index takes. */
    @Test
    @Timeout(30)
    void a_large_table_is_searched_quickly() {
        var rules = new ArrayList<Praeceptum>();
        for (int i = 0; i < 2_000; i++) {
            rules.add(rule(i + 1, "\"V" + i + "\"", "n", String.valueOf(i % 1000)));
        }
        var report = report(builder(HitPolicy.COLLECT, rules.toArray(Praeceptum[]::new)).columnType("n", ColumnType.NUMBER)
                .allowedValues("n", "[0..998]"));
        assertThat(report.issues(Kind.UNMATCHABLE_CELL)).hasSize(2);
    }

    // ---- cells in the full FEEL language whose types match no value of their column --------------

    private static final String KIND = input("kind", "string") + input("n", "number") + input("x", "string");

    /** The warnings of a COLLECT table of one column over input data {@code x}, with a rule per cell, whose output is its number. */
    private static List<String> byType(String type, String... cells) {
        var report = oneColumn(type, cells).validationReport("t");
        assertThat(report.hasIssuesAtLeast(Severity.ERROR)).isFalse();
        return report.issues(Kind.UNMATCHABLE_CELL).stream().map(Issue::toString).toList();
    }

    private static DecisionGraph oneColumn(String type, String... cells) {
        var rules = new StringBuilder();
        for (int i = 0; i < cells.length; i++) {
            rules.append(ConformanceCasesTest.rule(cells[i].replace("<", "&lt;").replace(">", "&gt;"), String.valueOf(i + 1)));
        }
        return graph(input("kind", "string") + input("n", "number") + input("x", type)
                + table("COLLECT", column("x", type, null), "<output/>", rules.toString(), "x", "kind", "n"));
    }

    /** Camunda 7 takes such a cell as a condition on its own; DMN 1.5 compares its boolean with the input (case 24). */
    @Test
    void a_condition_on_other_inputs_in_a_column_that_is_not_boolean_is_reported_with_the_remedy() {
        assertThat(byType("string", "\"A\"", "kind = \"FL401\"", "-")).containsExactly("WARNING rule 2, column 'x': 'kind = \"FL401\"' "
                + "matches no value of the column: it does not name '?', so it gives a boolean the input is compared with, and FEEL compares a "
                + "boolean with no string (DMN 1.5, 7.3.2); for a condition on other inputs, use a boolean column whose input expression is "
                + "the condition, with true here");
        assertThat(byType("boolean", "kind = \"FL401\"", "n > 5", "not(n > 5)")).isEmpty();
    }

    @Test
    void a_value_a_list_a_range_or_a_test_of_another_type_is_reported() {
        assertThat(byType("number", "upper case(kind)", "[kind, \"B\"]", "? = kind", "n + 1", "? = n", "[n, 2]", "? > n and ? < 10", "? = null"))
                .satisfiesExactly(
                        value -> assertThat(value).startsWith("WARNING rule 1, column 'x': 'upper case(kind)' matches no value of the column: ")
                                .contains("it gives a string"),
                        list -> assertThat(list).startsWith("WARNING rule 2, ").contains("it gives a list<string>"),
                        test -> assertThat(test).startsWith("WARNING rule 3, ").contains("it compares values of types FEEL does not compare"));
    }

    /** The report does not say that the rule never matches: a missing value may match, and the rule then does. */
    @Test
    void a_missing_value_may_match_a_cell_that_is_reported() {
        var graph = oneColumn("string", "kind < 5", "not(kind = \"FL401\")");
        assertThat(graph.validationReport("t").issues(Kind.UNMATCHABLE_CELL)).hasSize(2)
                .allSatisfy(issue -> assertThat(issue.detail()).doesNotContain("never matches"));
        assertThat(graph.evaluate("t", ConformanceCasesTest.inputs("x", "A", "kind", "B", "n", 1))).isNull();
        assertThat(graph.evaluate("t", ConformanceCasesTest.inputs("x", null, "kind", "B", "n", 1)))
                .isEqualTo(List.of(BigDecimal.ONE, BigDecimal.TWO));
    }

    /** What an input without a type, or a name the model gives no type, holds is not known, so nothing is claimed of it. */
    @Test
    void a_name_of_unknown_type_is_not_claimed() {
        var graph = graph(input("x", "string") + input("u", null) + table("COLLECT", column("x", "string", null), "<output/>",
                ConformanceCasesTest.rule("u.code", "1") + ConformanceCasesTest.rule("[u, 1]", "2"), "x", "u"));
        assertThat(graph.validationReport("t").issues(Kind.UNMATCHABLE_CELL)).isEmpty();
        assertThat(graph.evaluate("t", Map.of("x", "A", "u", Map.of("code", "A")))).isEqualTo(List.of(BigDecimal.ONE));
    }

    /** A cell that gives a function tests the input with it (7.3.2(c)); what one of no declared parameters gives is not known. */
    @Test
    void a_cell_that_names_a_value_typed_function_is_not_reported() {
        var graph = graph(input("x", "number") + input("f", "function") + table("COLLECT", column("x", "number", null), "<output/>",
                ConformanceCasesTest.rule("f", "1"), "x", "f"));
        assertThat(graph.validationReport("t").issues(Kind.UNMATCHABLE_CELL)).isEmpty();
    }

    private static final String DECLARE_X = "; a column without a typeRef, over a value of unknown type, is read as strings: "
            + "declare the typeRef of 'x' if its values are not strings";

    /**
     * A column that declares no typeRef, over a value of unknown type, is read as strings, so its cells are judged so: the
     * message names the remedy, as the modeller wrote no "string".
     */
    @Test
    void a_column_read_as_strings_for_want_of_a_type_is_told_to_declare_it() {
        var rows = ConformanceCasesTest.rule("? &gt; 5", "1") + ConformanceCasesTest.rule("[1,2]", "2")
                + ConformanceCasesTest.rule("count(?)", "3");
        var table = table("COLLECT", column("x", "", null), "<output/>", rows, "x");
        var graph = graph(input("x", null) + table);
        var details = graph.validationReport("t").issues(Kind.UNMATCHABLE_CELL).stream().map(Issue::detail).toList();
        assertThat(details).hasSize(3).satisfiesExactly(
                comparison -> assertThat(comparison).isEqualTo("rule 1, column 'x': '? > 5' matches no value of the column: it compares values of "
                        + "types FEEL does not compare, so it is never true (DMN 1.5, Tables 53 and 54)" + DECLARE_X),
                list -> assertThat(list).isEqualTo("rule 2, column 'x': '[1,2]' matches no value of the column: it gives a list<number>, which "
                        + "FEEL compares with no string (DMN 1.5, 7.3.2)" + DECLARE_X),
                // a number whatever '?' is: no typeRef helps
                number -> assertThat(number).contains("gives a number").doesNotContain("typeRef"));
        assertThatThrownBy(() -> graph.evaluate("t", Map.of("x", 10))).hasMessageContaining("is not a string");
        // the remedy works
        var declared = graph(input("x", null) + table("COLLECT", column("x", "number", null), "<output/>", rows, "x"));
        assertThat(declared.evaluate("t", Map.of("x", 10))).isEqualTo(List.of(BigDecimal.ONE));
        // the input data's type, number, types the column; a string one shows that the values are strings
        assertThat(graph(input("x", "number") + table).validationReport("t").issues(Kind.UNMATCHABLE_CELL)).extracting(Issue::ruleIds)
                .containsExactly(List.of(3));
        assertThat(graph(input("x", "string") + table).validationReport("t").issues(Kind.UNMATCHABLE_CELL)).hasSize(3)
                .allSatisfy(issue -> assertThat(issue.detail()).doesNotContain("typeRef"));
    }

    /** A condition on other inputs needs a boolean column, whatever type its own column declares: one remedy, not two. */
    @Test
    void a_condition_on_other_inputs_is_not_told_to_declare_a_type() {
        var graph = graph(input("x", null) + input("kind", "string") + table("COLLECT", column("x", "string", null), "<output/>",
                ConformanceCasesTest.rule("kind = \"A\"", "1"), "x", "kind"));
        assertThat(graph.validationReport("t").issues(Kind.UNMATCHABLE_CELL)).singleElement().extracting(Issue::detail).asString()
                .contains("use a boolean column").doesNotContain("typeRef");
    }

    /** As in a graph: a table a knowledge model holds, one read alone, and a column computed from what has no type. */
    @Test
    void the_remedy_for_a_column_without_a_type_is_named_wherever_its_table_is() {
        var rows = ConformanceCasesTest.rule("? &gt; 5", "1");
        var knowledge = graph("""
                <businessKnowledgeModel id="f" name="f"><encapsulatedLogic><formalParameter name="x"/>
                  <decisionTable hitPolicy="COLLECT">%s<output/>%s</decisionTable></encapsulatedLogic></businessKnowledgeModel>"""
                .formatted(column("x", "", null), rows));
        assertThat(knowledge.validationReport("f").issues(Kind.UNMATCHABLE_CELL)).singleElement().asString().endsWith(DECLARE_X);

        var alone = "<definitions xmlns=\"https://www.omg.org/spec/DMN/20230324/MODEL/\" id=\"m\" name=\"M\" namespace=\"n\">"
                + table("COLLECT", column("x", "", null), "<output/>", rows) + "</definitions>";
        var read = DmnReader.read(new ByteArrayInputStream(alone.getBytes(StandardCharsets.UTF_8)));
        var builder = PraeceptaEngine.<Map<String, String>, Map<String, String>>builder().table(read)
                .inputs(PraeceptaInput::new).output(PraeceptaOutput::values).logValidationReport(false);
        assertThat(builder.build().validationReport().issues(Kind.UNMATCHABLE_CELL)).singleElement().asString().endsWith(DECLARE_X);
        // a type given in code is declared
        var typed = builder.columnType("x", ColumnType.STRING).build();
        assertThat(typed.validationReport().issues(Kind.UNMATCHABLE_CELL)).singleElement().asString().doesNotContain("typeRef");

        var computed = graph(input("x", null) + input("s", "string") + table("COLLECT", column("x.code", "", null) + column("[x][1]", "", null)
                + column("upper case(s)", "", null), "<output/>", ConformanceCasesTest.rule("? &gt; 5", "? &gt; 5", "? &gt; 5", "1"), "x", "s"));
        assertThat(computed.validationReport("t").issues(Kind.UNMATCHABLE_CELL)).extracting(Issue::detail).satisfiesExactlyInAnyOrder(
                path -> assertThat(path).startsWith("rule 1, column 'x.code'").contains("declare the typeRef of 'x.code'"),
                expression -> assertThat(expression).startsWith("rule 1, column '[x][1]'").contains("declare the typeRef of '[x][1]'"),
                string -> assertThat(string).startsWith("rule 1, column 'upper case(s)'").doesNotContain("typeRef"));
    }

    /** The column without a type may be one the cell reads, not its own. */
    @Test
    void the_remedy_names_the_column_without_a_type_that_a_cell_reads() {
        var graph = graph(input("n", "number") + input("u", null) + table("COLLECT", column("n", "number", null) + column("u", "", null),
                "<output/>", ConformanceCasesTest.rule("? &gt; u", "-", "1"), "n", "u"));
        assertThat(graph.validationReport("t").issues(Kind.UNMATCHABLE_CELL)).singleElement().asString()
                .startsWith("WARNING rule 1, column 'n': '? > u' ").contains("declare the typeRef of 'u' if its values are not strings");

        // u has no type of its own: another decision's column reads it as strings, for this table too
        var elsewhere = graph(input("n", "number") + input("u", null) + table("COLLECT", column("n", "number", null), "<output/>",
                ConformanceCasesTest.rule("? &gt; u", "1"), "n", "u")
                + table("COLLECT", column("u", "", null), "<output/>", ConformanceCasesTest.rule("-", "1"), "u")
                        .replace("id=\"t\" name=\"t\"><variable name=\"t\"", "id=\"s\" name=\"s\"><variable name=\"s\""));
        assertThat(elsewhere.validationReport("t").issues(Kind.UNMATCHABLE_CELL)).singleElement().asString()
                .contains("declare the typeRef of 'u' if its values are not strings");
    }

    /**
     * The type a graph works out for a decision is not sure: {@code xs[i]} is typed as a list where {@code i} has no type, and
     * as an element where it is a number, but is the other for a number, and for a missing {@code i}. So a cell that reads a
     * decision is reported only for what it gives whatever the decision's value, such as a boolean.
     */
    @Test
    void the_type_of_a_decision_a_cell_reads_is_not_relied_on() {
        var model = """
                <itemDefinition name="tNs" isCollection="true"><typeRef>number</typeRef></itemDefinition>"""
                + input("xs", "tNs") + input("i", null) + input("j", "number") + input("n", "number") + """
                <decision id="p" name="p"><variable name="p"/><informationRequirement><requiredInput href="#xs"/></informationRequirement>
                  <informationRequirement><requiredInput href="#i"/></informationRequirement>
                  <literalExpression><text>xs[i]</text></literalExpression></decision>
                <decision id="q" name="q"><variable name="q"/><informationRequirement><requiredInput href="#xs"/></informationRequirement>
                  <informationRequirement><requiredInput href="#j"/></informationRequirement>
                  <literalExpression><text>xs[j]</text></literalExpression></decision>
                <decision id="t" name="t"><variable name="t"/><informationRequirement><requiredInput href="#n"/></informationRequirement>
                  <informationRequirement><requiredDecision href="#p"/></informationRequirement>
                  <informationRequirement><requiredDecision href="#q"/></informationRequirement>
                  <decisionTable hitPolicy="COLLECT"><input><inputExpression typeRef="number"><text>n</text></inputExpression></input><output/>
                    <rule><inputEntry><text>? = p</text></inputEntry><outputEntry><text>"equals p"</text></outputEntry></rule>
                    <rule><inputEntry><text>not(q = 1)</text></inputEntry><outputEntry><text>"not(null)"</text></outputEntry></rule>
                    <rule><inputEntry><text>p = 6</text></inputEntry><outputEntry><text>"lost"</text></outputEntry></rule>
                  </decisionTable></decision>""";
        var graph = graph(model);
        assertThat(graph.validationReport("t").issues(Kind.UNMATCHABLE_CELL)).extracting(Issue::ruleIds).containsExactly(List.of(3));
        var inputs = ConformanceCasesTest.inputs("xs", List.of(5, 6), "i", 2, "j", null, "n", 6);
        assertThat((List<?>) graph.evaluate("t", inputs)).asString().contains("equals p", "not(null)").doesNotContain("lost");
    }

    /** A table read alone, one inside a boxed expression, and one a business knowledge model holds. */
    @Test
    void every_table_reports_the_cells_its_types_show() {
        var rows = ConformanceCasesTest.rule("kind = \"FL401\"", "1") + ConformanceCasesTest.rule("-", "2");
        var inner = "<decisionTable hitPolicy=\"COLLECT\">%s<output/>%s</decisionTable>".formatted(column("x", "string", null), rows);
        var boxed = graph(KIND + """
                <decision id="c" name="c"><informationRequirement><requiredInput href="#x"/></informationRequirement>
                  <informationRequirement><requiredInput href="#kind"/></informationRequirement>
                  <context><contextEntry><variable name="found"/>%s</contextEntry></context></decision>""".formatted(inner));
        assertThat(boxed.validationReport("c").issues(Kind.UNMATCHABLE_CELL)).extracting(Issue::ruleIds).containsExactly(List.of(1));
        var knowledge = graph("""
                <businessKnowledgeModel id="f" name="f"><encapsulatedLogic><formalParameter name="x" typeRef="string"/>
                  <formalParameter name="kind" typeRef="string"/>%s</encapsulatedLogic></businessKnowledgeModel>""".formatted(inner));
        assertThat(knowledge.validationReport("f").issues(Kind.UNMATCHABLE_CELL)).extracting(Issue::ruleIds).containsExactly(List.of(1));

        var alone = "<definitions xmlns=\"https://www.omg.org/spec/DMN/20230324/MODEL/\" id=\"m\" name=\"M\" namespace=\"n\">"
                + table("COLLECT", column("x", "string", null), "<output/>", rows) + "</definitions>";
        var engine = PraeceptaEngine.<Map<String, String>, Map<String, String>>builder()
                .table(DmnReader.read(new ByteArrayInputStream(alone.getBytes(StandardCharsets.UTF_8))))
                .inputs(PraeceptaInput::new).output(PraeceptaOutput::values).logValidationReport(false).build();
        assertThat(engine.validationReport().issues(Kind.UNMATCHABLE_CELL)).extracting(Issue::ruleIds).containsExactly(List.of(1));
    }

    /** A column of lists: no list equals a boolean; its own conditions on the elements are not reported. */
    @Test
    void a_condition_in_a_list_column_is_reported() {
        var graph = graph("""
                <itemDefinition name="tSs" isCollection="true"><typeRef>string</typeRef></itemDefinition>""" + input("kind", "string")
                + input("x", "tSs") + table("COLLECT", column("x", "tSs", null), "<output/>", ConformanceCasesTest.rule("kind = \"A\"", "1")
                + ConformanceCasesTest.rule("list contains(?, kind)", "2") + ConformanceCasesTest.rule("count(?) = 2", "3"), "x", "kind"));
        assertThat(graph.validationReport("t").issues(Kind.UNMATCHABLE_CELL)).extracting(Issue::ruleIds).containsExactly(List.of(1));
    }

    // ---- helpers --------------------------------------------------------------------------------

    private static ValidationReport report(PraeceptaEngine.Builder<Map<String, String>, String> builder) {
        var issues = builder.build().validationReport().issues().stream().filter(issue -> issue.kind() != Kind.GAP).toList();
        return new ValidationReport(issues);
    }

    private static PraeceptaEngine.Builder<Map<String, String>, String> builder(HitPolicy policy, Praeceptum... rules) {
        return PraeceptaEngine.<Map<String, String>, String>builder().hitPolicy(policy).inputs(PraeceptaInput::new)
                .output(output -> output.values().get("out")).rules(List.of(rules)).logValidationReport(false);
    }

    /** A rule whose cell of column {@code x}, and of the other columns given, are as written. */
    private static Praeceptum rule(int id, String x, String... others) {
        var cells = new java.util.HashMap<String, String>();
        cells.put("x", x);
        for (int i = 0; i + 1 < others.length; i += 2) {
            cells.put(others[i], others[i + 1]);
        }
        return new Praeceptum(id, new PraeceptaInput(cells), new PraeceptaOutput(Map.of("out", "r" + id)));
    }
}
