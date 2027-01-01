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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;

/** Files made to do harm: to read other files, to exhaust memory or the stack, or to write what they like in a log. */
class HostileFilesTest {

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

    @Test
    void a_long_chain_of_decisions_needs_no_stack() {
        var decisions = new ArrayList<String>();
        for (int i = 0; i < 3_000; i++) {
            var decision = literal("d" + i, "v" + i, "", i + 1 < 3_000 ? "d" + (i + 1) : "1");
            decisions.add(i + 1 < 3_000 ? requiring(decision, "d" + (i + 1)) : decision);
        }
        decisions.add(requiring(literal("main", "main", "", "v2999"), "d0"));
        var conversion = assertTimeoutPreemptively(Duration.ofSeconds(60), () -> convert(model(decisions.toArray(String[]::new))));
        assertThat(conversion.changes()).first().asString().startsWith("decision 'main': reads 'v2999', an output of decision 'd2999'");
    }
}
