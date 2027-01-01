/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Which sources of settings are the application's own, by the names that Quarkus gives them. */
class OwnConfigurationTest {

    @TempDir
    Path directory;

    private Path classes;
    private Path jar;
    private OwnConfiguration own;

    @BeforeEach
    void an_application() throws IOException {
        classes = Files.createDirectories(directory.resolve("my app/target/classes"));
        jar = Files.createFile(directory.resolve("my app/target/app.jar"));
        own = new OwnConfiguration(List.of(classes, jar), List.of(directory.resolve("my app")));
    }

    private boolean has(String file) {
        return own.has("PropertiesConfigSource[source=" + directory.toUri() + file + "]");
    }

    private boolean hasInJar(String file) {
        return own.has("YamlConfigSource[source=jar:" + directory.toUri() + file + "]");
    }

    @ParameterizedTest
    @ValueSource(strings = {"SysPropConfigSource", "EnvConfigSource", "PropertiesConfigSource[source=Build system]",
        "PropertiesConfigSource[source=Runtime Properties]"})
    void what_is_set_for_the_build_is_the_application_s(String source) {
        Assertions.assertThat(own.has(source)).isTrue();
        Assertions.assertThat(OwnConfiguration.describe(source)).startsWith("the ");
    }

    @Test
    void its_files_are_the_application_s() {
        Assertions.assertThat(has("my%20app/target/classes/application.properties")).isTrue();
        Assertions.assertThat(has("my%20app/target/classes/META-INF/microprofile-config.properties")).isTrue();
        Assertions.assertThat(has("my%20app/config/application-prod.yaml")).isTrue();
        Assertions.assertThat(own.has("EnvConfigSource[source=" + directory.toUri() + "my%20app/.env]")).isTrue();
        Assertions.assertThat(own.has("EnvConfigSource[source=" + directory.toUri() + "my%20app/.env-prod]")).isTrue();
        Assertions.assertThat(hasInJar("my%20app/target/app.jar!/application.yaml")).isTrue();
    }

    @Test
    void a_file_of_a_dependency_or_from_elsewhere_is_not() throws IOException {
        Files.createFile(classes.resolve("library.jar"));
        Assertions.assertThat(hasInJar("my%20app/target/classes/library.jar!/application.properties")).isFalse();
        Assertions.assertThat(hasInJar("repository/library.jar!/META-INF/microprofile-config.properties")).isFalse();
        // another module of the project, and names that only begin as the application's do
        Assertions.assertThat(has("my%20app/target/classes/../../../library/target/classes/application.properties")).isFalse();
        Assertions.assertThat(has("my%20app/target/classes-of-a-library/application.properties")).isFalse();
        Assertions.assertThat(has("my%20app/application.properties")).isFalse();
        Assertions.assertThat(has("my%20app/.environment")).isFalse();
        Assertions.assertThat(has("my%20app/library/config/application.properties")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Quarkus platform", "DefaultValuesConfigSource", "A library's", "PropertiesConfigSource[source=anything]", "null",
        "PropertiesConfigSource[source=https://example.com/application.properties]", "PropertiesConfigSource[source=jar:file:/app.jar]",
        "PropertiesConfigSource[source=file:no path]", "PropertiesConfigSource[source=file:relative]"})
    void a_source_that_is_not_known_is_not(String source) {
        Assertions.assertThat(own.has(source)).isFalse();
    }

    @Test
    void a_file_reached_by_a_link_is_the_application_s() throws IOException {
        var link = Files.createSymbolicLink(directory.resolve("link"), classes);
        Files.createFile(classes.resolve("application.properties"));
        Assertions.assertThat(has("link/application.properties")).isTrue();
        Assertions.assertThat(new OwnConfiguration(List.of(link), List.of())
                .has("PropertiesConfigSource[source=" + classes.resolve("application.properties").toUri() + "]")).isTrue();
    }

    @Test
    void messages_name_a_file_by_its_url() {
        Assertions.assertThat(OwnConfiguration.describe("PropertiesConfigSource[source=file:/app/application.properties]"))
                .isEqualTo("file:/app/application.properties");
        Assertions.assertThat(OwnConfiguration.describe("Quarkus platform")).isEqualTo("Quarkus platform");
    }
}
