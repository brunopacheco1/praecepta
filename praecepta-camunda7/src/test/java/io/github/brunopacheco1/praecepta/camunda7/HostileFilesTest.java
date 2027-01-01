/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import static io.github.brunopacheco1.praecepta.camunda7.Files7.convert;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.input;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.literal;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.model;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.output;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.requiring;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.rule;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.table;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.camunda7.Camunda7Converter.Conversion;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;

/** Files made to do harm: to read other files, to exhaust memory or the stack, or to write what they like in a log. */
class HostileFilesTest {

    /** What a conversion of a file of a few megabytes takes at most, several times what it takes on a slow machine. */
    private static final Duration TIME = Duration.ofSeconds(30);

    private static String rejection(String dmn) {
        return catchThrowableOfType(InvalidDecisionTableException.class, () -> convert(dmn)).getMessage();
    }

    /** What the engine's reader rejects as XML, for what the two parsers must have alike. */
    private static String engineRejection(String dmn) {
        return catchThrowableOfType(InvalidDecisionTableException.class,
                () -> DmnReader.readModel(new ByteArrayInputStream(dmn.getBytes(StandardCharsets.UTF_8)))).getMessage();
    }

    @Test
    void a_DTD_is_rejected_and_nothing_it_names_is_read(@TempDir Path directory) throws IOException {
        var secret = Files.writeString(directory.resolve("secret.txt"), "secret");
        var dmn = model(literal("A", "a", "", "\"&x;\"")).replace("&amp;", "&")
                .replace("?>", "?><!DOCTYPE definitions [<!ENTITY x SYSTEM \"" + secret.toUri() + "\">]>");
        assertThat(rejection(dmn)).contains("DOCTYPE is disallowed").doesNotContain("secret").isEqualTo(engineRejection(dmn));
    }

    @Test
    void elements_nested_too_deeply_are_rejected() {
        var dmn = model("<extensionElements>" + "<a>".repeat(100_000) + "</a>".repeat(100_000) + "</extensionElements>");
        assertThat(rejection(dmn)).isEqualTo(engineRejection(dmn));
        var deepest = model("<extensionElements>" + "<a>".repeat(97) + "b" + "</a>".repeat(97) + "</extensionElements>");
        assertThat(convert(deepest).dmn()).isEqualTo(deepest);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "x", "<definitions", "<a/>"})
    void what_is_no_DMN_is_rejected(String dmn) {
        assertThatThrownBy(() -> convert(dmn)).isInstanceOf(InvalidDecisionTableException.class).hasMessage(engineRejection(dmn));
    }

    @ParameterizedTest
    @ValueSource(strings = {"(", "[", "{a: ", "not(", "if "})
    void expressions_nested_too_deeply_are_reported(String open) {
        var conversion = convert(model(table("A", input("v", "string"), output("r", ""), rule(List.of(open.repeat(50_000)), "1"))));
        assertThat(conversion.changes()).anyMatch(line -> line.startsWith("NOT CONVERTED: decision 'A', rule 1, input 1 'v': "));
        assertThat(conversion.changes()).allSatisfy(line -> assertThat(line).hasSizeLessThan(2_100));
    }

    /** XML 1.1 lets a name hold an escape character, which starts a terminal's commands, and 1.0 a line break and a direction mark. */
    @Test
    void a_name_writes_nothing_but_its_own_line_of_printable_text() {
        var name = "A&#10;NOT CONVERTED: fake&#13;&#9;\u202Egnp.exe&#27;[2J&#x85;\uE000";
        var dmn = model(literal("x", "a", "", "n")).replace("name=\"x\"", "name=\"" + name + "\"").replace("version=\"1.0\"", "version=\"1.1\"");
        var conversion = convert(dmn);
        assertThat(conversion.changes()).containsExactly("decision 'A NOT CONVERTED: fake\\u{D} \\u{202E}gnp.exe\\u{1B}[2J\\u{85}\\u{E000}': reads "
                + "'n', which the file does not declare: it is now input data, which it requires");
        assertThat(conversion.isComplete()).isTrue();
        assertThat(conversion.dmn()).startsWith("<?xml version=\"1.1\" ").contains("A&#10;NOT CONVERTED: fake&#13;&#9;\u202Egnp.exe&#27;[2J&#133;");
        assertThat(convert(conversion.dmn()).dmn()).isEqualTo(conversion.dmn());
    }

    @Test
    void a_long_name_or_expression_is_cut() {
        var conversion = convert(model(literal("\uD83D\uDE00".repeat(10_000), "a", "", "x".repeat(10_000))));
        assertThat(conversion.changes()).singleElement().asString().hasSizeLessThan(600).startsWith("decision '\uD83D\uDE00").contains("...'");
    }

    /** A comment's end within a name that becomes a comment, and a name that is the key the converter binds the value to. */
    @Test
    void a_name_cannot_end_the_text_it_is_written_in() {
        var conversion = convert(model(table("A", input("a */ + 1 /*", "", ""), output("r", ""), rule(List.of("-"), "1")),
                table("B", input("test", "v", "string"), output("r", ""), rule(List.of("test = \"x\""), "1"))));
        assertThat(conversion.dmn()).contains("null /* a * / + 1 /* */", "{test: ?, holds: ");
        assertThat(conversion.isComplete()).isTrue();
    }

    // ---- cost -----------------------------------------------------------------------------------------

    /** Files of up to a few megabytes that ask for as much work, or as long a result, as they can, each within the time. */
    private static Conversion convertInTime(String dmn) {
        return assertTimeoutPreemptively(TIME, () -> convert(dmn));
    }

    private static void isRejectedInTime(String dmn) {
        assertTimeoutPreemptively(TIME, () -> assertThat(rejection(dmn)).startsWith("Converting the model takes more than "
                + "50,000,000 steps"));
    }

    /** Decisions that each require the next and read what {@code read} gives for their number. */
    private static List<String> chain(int decisions, IntFunction<String> read) {
        var chain = new ArrayList<String>();
        for (int i = 0; i < decisions; i++) {
            var decision = literal("d" + i, "v" + i, "", read.apply(i));
            chain.add(i + 1 < decisions ? requiring(decision, "d" + (i + 1)) : decision);
        }
        return chain;
    }

    @Test
    void a_long_chain_of_decisions_needs_no_stack() {
        var decisions = chain(3_000, i -> i + 1 < 3_000 ? "v" + (i + 1) : "1");
        decisions.add(requiring(literal("main", "main", "", "v2999"), "d0"));
        var conversion = convertInTime(model(decisions.toArray(String[]::new)));
        assertThat(conversion.changes()).contains("decision 'main': reads 'v2999', an output of decision 'd2999': it now requires a decision of that "
                + "name, added to the file, which gives it");
    }

    @Test
    void decisions_that_all_read_a_name_a_last_one_gives_take_bounded_time() {
        var decisions = chain(2_000, i -> "z");
        decisions.add(literal("g", "z", "", "1"));
        assertThat(convertInTime(model(decisions.toArray(String[]::new))).changes()).hasSize(2_000);
        var more = chain(20_000, i -> "z");
        more.add(literal("g", "z", "", "1"));
        isRejectedInTime(model(more.toArray(String[]::new)));
    }

    /** An expression of a structure, which each of a table's entries reads itself. */
    private static String source(int length) {
        return "{a: \"" + "x".repeat(length) + "\"}";
    }

    @Test
    void an_expression_that_every_rule_would_repeat_does_not_make_a_file_of_any_length() {
        var rule = rule(List.of("1"), "1");
        assertThat(convertInTime(model(table("A", input(source(1_000), ""), output("r", ""), rule.repeat(100)))).isComplete()).isTrue();
        isRejectedInTime(model(table("A", input(source(200_000), ""), output("r", ""), rule.repeat(5_000))));
        isRejectedInTime(model(table("A", input("a".repeat(50_000), "", ""), output("r", ""), rule(List.of("? > 1"), "1").repeat(2_000))));
    }

    /** A character that the file has as a reference counts as the whole of it, as it is in the file. */
    @Test
    void characters_written_as_references_count_as_those() {
        var text = "x".repeat(20_000);
        var table = model(table("A", input(source(text.length()), ""), output("r", ""), rule(List.of("1"), "1").repeat(1_000)));
        assertThat(convertInTime(table).dmn()).hasSizeBetween(20_000_000, 30_000_000);
        isRejectedInTime(table.replace(text, "&amp;".repeat(text.length())));
        isRejectedInTime(table.replace(text, "\u2028".repeat(text.length())));
    }

    /** A name or a path is not repeated by every test, nor by every one of an entry's. */
    @Test
    void a_long_name_that_every_test_would_repeat_does_not_either() {
        var name = "a".repeat(100_000);
        isRejectedInTime(model(table("A", input(name, ""), output("r", ""), rule(List.of("1, \"b\""), "1").repeat(2_000))));
        var tests = "\"b\"" + ", 1".repeat(50_000);
        assertThat(convertInTime(model(table("A", input(name, ""), output("r", ""), rule(List.of(tests), "1")))).dmn()).hasSizeLessThan(2_000_000);
        var alias = rule(List.of("v = \"x\"" + ", v".repeat(20_000)), "1");
        assertThat(convertInTime(model(table("A", input("v", name, "string"), output("r", ""), alias))).dmn()).hasSizeLessThan(3_000_000);
    }

    @Test
    void the_white_space_before_an_element_is_not_repeated_by_those_added() {
        var names = IntStream.range(0, 1_000).mapToObj(i -> "n" + i).collect(Collectors.joining(", ", "[", "]"));
        var note = "<textAnnotation id=\"q\"><text>a</text></textAnnotation>";
        for (var space : List.of("\n".repeat(50_000), " ".repeat(50_000), "\n" + " ".repeat(50_000))) {
            assertThat(convertInTime(model(literal("A", "a", "", names) + space + note)).dmn()).hasSizeLessThan(1_000_000);
        }
    }

    /** Each element costs memory, however short the name that asks for it. */
    @Test
    void a_file_that_asks_for_too_many_elements_is_rejected() {
        var names = IntStream.range(0, 100_000).mapToObj(i -> "n" + i).collect(Collectors.joining(", ", "[", "]"));
        isRejectedInTime(model(literal("A", "a", "", names)));
    }

    @Test
    void a_long_name_or_id_that_every_decision_would_repeat_does_not_either() {
        var decisions = new ArrayList<>(List.of("<inputData id=\"" + "i".repeat(200_000) + "\" name=\"n\" />"));
        for (int i = 0; i < 1_000; i++) {
            decisions.add(literal("d" + i, "v" + i, "", "n"));
        }
        isRejectedInTime(model(decisions.toArray(String[]::new)));
    }

    @Test
    void many_columns_names_and_ids_take_time_in_proportion() {
        var table = new StringBuilder();
        var entries = new ArrayList<String>();
        for (int i = 0; i < 200; i++) {
            table.append(input("c" + i, "string"));
            entries.add("w" + i + " > 1");
        }
        assertThat(convertInTime(model(table("A", table.toString(), output("r", ""), rule(entries, "1").repeat(100)))).changes()).hasSize(20_400);
        // ids that are the same but for a number
        var data = IntStream.range(0, 20_000).mapToObj(i -> "<inputData name=\"" + Character.toString(0x4E00 + i) + "\" />").toList();
        var names = IntStream.range(0, 20_000).mapToObj(i -> Character.toString(0x4E00 + i)).collect(Collectors.joining(", ", "[", "]"));
        assertThat(convertInTime(model(String.join("", data), literal("A", "a", "", names))).changes()).hasSize(40_000);
    }

    @Test
    void columns_rules_and_names_that_are_many_together_are_bounded() {
        var unknown = "<inputData><variable typeRef=\"q\" /></inputData>";
        assertThat(convertInTime(model(unknown.repeat(50_000))).changes()).hasSizeGreaterThanOrEqualTo(50_000);
        isRejectedInTime(model(table("A", "<input />".repeat(50_000), "<output />", "<rule />".repeat(50_000))));
        var data = new StringBuilder();
        var requirements = new StringBuilder();
        var inputs = new StringBuilder();
        var entries = new ArrayList<String>();
        for (int i = 0; i < 10_000; i++) {
            data.append("<inputData id=\"i%d\" name=\"i%d\" />".formatted(i, i));
            requirements.append("<informationRequirement><requiredInput href=\"#i%d\" /></informationRequirement>".formatted(i));
            if (i < 200) {
                inputs.append(input("w" + i, "x" + i, "string"));
                entries.add("w" + i + " = \"a\"");
            }
        }
        var filters = table("A", input("x", "number"), output("r", ""), rule(List.of("? = l[y]"), "1").repeat(10_000));
        isRejectedInTime(model(data.toString(), filters.replaceFirst(">", ">" + requirements)));
        // each input's own name is read with those of all that is required
        var named = table("A", inputs.toString(), output("r", ""), rule(entries, "1"));
        assertThat(convertInTime(model(data.toString(), named.replaceFirst(">", ">" + requirements))).isComplete()).isTrue();
    }
}
