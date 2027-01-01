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
