/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;

/** The package name of the options, which names a directory that the compiler writes to. */
class CompilerOptionsTest {

    private static final String DMN = """
            <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="M" namespace="https://example.com/m">
            <decision id="d" name="Shipping"><variable name="Shipping" typeRef="number"/><decisionTable hitPolicy="FIRST">
            <input><inputExpression typeRef="number"><text>Weight</text></inputExpression></input><output typeRef="number"/>
            <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>1</text></outputEntry></rule></decisionTable></decision>
            </definitions>""";

    @TempDir
    private Path directory;

    @ParameterizedTest
    @ValueSource(strings = {"../../evil", "..", ".", "/evil", "com/acme", "com\\acme", "com.acme.", ".acme", "com..acme", "com. acme", " com.acme",
            "com.1acme", "com.acme-rules", "com.acme; import java.io.File", "com.acme\n", "com.acme\u0000", "C:evil", "com.acme.*"})
    void a_name_that_is_not_a_package_is_rejected_before_anything_is_written(String name) {
        assertThatIllegalArgumentException().isThrownBy(() -> CompilerOptions.of(name, "test"))
                .withMessageStartingWith("'packageName' is not a package name, such as com.acme.pricing: '")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("\n", "\u0000"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new CompilerOptions(name, Severity.ERROR, null, "test", CompilerOptions.XML_ELEMENTS))
                .withMessageStartingWith("<packageName> is not a package name");
    }

    @ParameterizedTest
    // the last two are packages of Kotlin alone, which writes the words in backticks
    @ValueSource(strings = {"", "acme", "com.acme.pricing", "com.acme._2.$x", "com.Größe.日本", "com.\uD835\uDC9C", "com.acme.class", "com.acme.this"})
    void the_name_of_a_package_is_taken_as_it_is(String name) {
        assertThat(CompilerOptions.of(name, "test").packageName()).isEqualTo(name);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "acme", "com.acme._2.$x"})
    void everything_written_is_in_the_directory_of_the_package(String name) throws IOException {
        var options = CompilerOptions.of(name, "test").withExternalFunctions(ExternalFunctionList.of(List.of()));

        var source = directory.resolve("shipping.dmn");
        Files.writeString(source, DMN);
        var sources = directory.resolve("sources");
        var resources = directory.resolve("resources");
        var written = TableCompiler.compile(TableDefinition.dmn(source), options).write(sources, resources);

        var expected = name.replace('.', '/');
        assertThat(written).extracting(Path::getParent).contains(sources.resolve(expected), resources.resolve(expected))
                .allMatch(parent -> parent.equals(sources.resolve(expected)) || parent.equals(resources.resolve(expected)));
        assertThat(ExternalFunctionSources.write(sources, options).getParent()).isEqualTo(sources.resolve(expected));
    }

    @Test
    void the_message_names_the_setting_as_the_tool_does() {
        assertThatIllegalArgumentException().isThrownBy(() -> CompilerOptions.of("../../evil", "test"))
                .withMessage("'packageName' is not a package name, such as com.acme.pricing: '../../evil'");
    }
}
