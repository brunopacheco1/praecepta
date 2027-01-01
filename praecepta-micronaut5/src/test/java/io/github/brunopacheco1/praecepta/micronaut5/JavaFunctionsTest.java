/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.micronaut5;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.github.brunopacheco1.praecepta.integration.Decisions;
import io.github.brunopacheco1.praecepta.integration.DecisionsException;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.env.MapPropertySource;
import io.micronaut.context.env.PropertySource;

/**
 * The Java functions that models may call: those of {@code praecepta.external-functions} that the application's bean provides
 * (#250). {@code java-functions/quote.dmn} has a table and a decision that calls {@code Math.max}.
 */
class JavaFunctionsTest {

    private static final String SETTING = "praecepta.external-functions";

    private final ListAppender<ILoggingEvent> log = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(PraeceptaFactory.class);

    @BeforeEach
    void capture_the_log() {
        log.start();
        logger.addAppender(log);
    }

    @AfterEach
    void release_the_log() {
        logger.detachAppender(log);
    }

    private List<String> messages() {
        return log.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    /** The settings of an application with the beans that {@code functions} names. */
    private static Map<String, Object> settings(String functions, Map<String, Object> more) {
        var settings = new HashMap<String, Object>(Map.of("praecepta.locations", "classpath:java-functions/*.dmn", "test.functions", functions));
        settings.putAll(more);
        return settings;
    }

    private static ApplicationContext run(String functions, Map<String, Object> more) {
        return ApplicationContext.run(settings(functions, more));
    }

    private static List<Map<String, String>> total(ApplicationContext context) {
        return context.getBean(Decisions.class).evaluate("Total", Map.of("Amount", "42"));
    }

    private static List<String> problems(String functions, Map<String, Object> more) {
        return problems(catchThrowable(() -> run(functions, more)));
    }

    private static List<String> problems(Throwable startup) {
        var failure = startup;
        while (failure != null && !(failure instanceof DecisionsException)) {
            failure = failure.getCause();
        }
        assertThat(failure).as("the startup fails with a DecisionsException: %s", startup).isNotNull();
        return ((DecisionsException) failure).problems();
    }

    // ---- without the setting, and with an empty one -------------------------------------------------

    /** As before this setting was there: the table alone, and no one asks for a bean, the application's or a library's. */
    @ParameterizedTest
    @ValueSource(strings = {"none", "never", "two"})
    void without_the_setting_no_bean_is_asked_for_and_the_models_load_as_before(String functions) {
        try (var context = run(functions, Map.of())) {
            assertThat(context.getBean(Decisions.class).names()).containsExactly("Tier");
        }
        assertThat(messages()).hasSize(2).first().isEqualTo("Loaded 1 decision(s) from 1 DMN file(s): Tier");
        assertThat(messages()).last().asString().contains("quote.dmn: its decision tables are loaded alone");
    }

    @ParameterizedTest
    @MethodSource
    void an_empty_setting_allows_no_function_and_asks_for_no_bean(Object empty) {
        for (var functions : List.of("none", "never")) {
            assertThat(problems(functions, Map.of(SETTING, empty))).singleElement().asString()
                    .contains("defines the Java function java.lang.Math.max(double, double)", "which the application has not listed",
                            "To let models call a Java function, add it to praecepta.external-functions, and to externalFunctions of the Maven or "
                                    + "Gradle plugin, which writes its call.", "praecepta.fail-on NONE");
            try (var context = run(functions, Map.of(SETTING, empty, "praecepta.fail-on", "NONE"))) {
                var decisions = context.getBean(Decisions.class);
                assertThat(decisions.names()).containsExactly("Tier", "Total");
                assertThat(decisions.evaluate("Tier", Map.of("Amount", "42"))).containsExactly(Map.of("tier", "small"));
                assertThat(catchThrowable(() -> total(context))).hasMessageContaining("which the application has not listed");
            }
        }
        assertThat(messages()).contains("Models may call no Java function: praecepta.external-functions is empty (set in context)");
    }

    static Stream<Object> an_empty_setting_allows_no_function_and_asks_for_no_bean() {
        return Stream.of("", " ", List.of());
    }

    /** As {@code external-functions:} in a YAML file whose entries were all removed: no entry is not no list. */
    @Test
    void a_setting_without_a_value_is_an_empty_list() {
        var emptied = new HashMap<String, Object>();
        emptied.put(SETTING, null);
        emptied.put("praecepta.fail-on", "NONE");
        try (var context = run("never", emptied)) {
            assertThat(context.getBean(Decisions.class).names()).containsExactly("Tier", "Total");
        }
        assertThat(messages()).contains("Models may call no Java function: praecepta.external-functions is empty (set in context)");
    }

    // ---- with a list ---------------------------------------------------------------------------------

    /** A text is split at every comma; a list, as YAML has it, is not. */
    @ParameterizedTest
    @MethodSource
    void a_listed_function_of_the_application_s_bean_is_called(Map<String, Object> setting, String listed) {
        try (var context = run("one", setting)) {
            assertThat(total(context)).containsExactly(Map.of("Total", "42"));
        }
        assertThat(messages()).contains("Models may call the Java functions of praecepta.external-functions: " + listed + " (set in context)");
    }

    static Stream<Arguments> a_listed_function_of_the_application_s_bean_is_called() {
        var both = PraeceptaFunctions.MIN + ", " + PraeceptaFunctions.MAX;
        return Stream.of(
                Arguments.of(Map.of(SETTING, PraeceptaFunctions.MAX), PraeceptaFunctions.MAX),
                Arguments.of(Map.of(SETTING, "java.lang.Math.min(double,double), java.lang.Math.max(double, double)"),
                        both),
                Arguments.of(Map.of(SETTING, List.of(PraeceptaFunctions.MIN, PraeceptaFunctions.MAX)), both),
                Arguments.of(Map.of(SETTING + "[1]", PraeceptaFunctions.MAX), PraeceptaFunctions.MAX));
    }

    @Test
    void a_function_of_the_bean_that_is_not_listed_cannot_be_called() {
        assertThat(problems("one", Map.of(SETTING, PraeceptaFunctions.MIN))).singleElement().asString()
                .contains("defines the Java function java.lang.Math.max(double, double)", "which the application has not listed");
    }

    @Test
    void an_entry_that_no_bean_provides_or_that_is_malformed_stops_the_startup_with_every_other_problem() {
        var place = ". The list is set in context";
        var advice = ". List it in externalFunctions of the Maven or Gradle plugin too, ";
        assertThat(problems("none", Map.of(SETTING, PraeceptaFunctions.MAX))).containsExactly(
                "praecepta.external-functions lists what no bean of type ExternalFunctions provides: " + PraeceptaFunctions.MAX + advice
                        + "and declare a bean that returns PraeceptaFunctions.functions()" + place);
        assertThat(problems("one", Map.of(SETTING, PraeceptaFunctions.MAX + ",a.B.c()"))).containsExactly(
                "praecepta.external-functions lists what the application's ExternalFunctions bean does not provide: a.B.c()" + advice
                        + "if the bean returns PraeceptaFunctions.functions(), or add it to the bean" + place);
        assertThat(problems("one", Map.of(SETTING, "java.lang.Math.*", "praecepta.fail-on", "never"))).hasSize(2)
                .first().asString().startsWith("praecepta.fail-on must be ");
    }

    // ---- the bean ------------------------------------------------------------------------------------

    @Test
    void two_beans_stop_the_startup_unless_one_is_primary_or_replaces_the_other() {
        var setting = Map.<String, Object>of(SETTING, PraeceptaFunctions.MAX);
        assertThat(problems("two", setting)).singleElement().asString()
                .startsWith("praecepta.external-functions needs one bean of type ExternalFunctions, and there are more: ")
                .endsWith("or make one @Primary");
        try (var context = run("primary", setting)) {
            assertThat(total(context)).containsExactly(Map.of("Total", "1042"));
        }
        try (var context = run("replaced", setting)) {
            assertThat(total(context)).containsExactly(Map.of("Total", "2042"));
        }
    }

    // ---- where the setting comes from ------------------------------------------------------------------

    private static URL library(Path file, String entry, String text) throws IOException {
        try (var out = new ZipOutputStream(Files.newOutputStream(file))) {
            out.putNextEntry(new ZipEntry(entry));
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        return file.toUri().toURL();
    }

    private static ApplicationContext start(ClassLoader loader, String environment) {
        return ApplicationContext.builder(environment).classLoader(loader).properties(settings("one", Map.of())).start();
    }

    /**
     * Micronaut reads each format of a file from whatever jar has it: a library's may come after the application's, or add
     * entries to its list by their index.
     */
    @Test
    void a_list_that_a_library_sets_beside_the_application_s_stops_the_startup(@TempDir Path directory) throws IOException {
        var own = Files.createDirectory(directory.resolve("app"));
        Files.writeString(own.resolve("application.properties"), SETTING + "[0]=" + PraeceptaFunctions.MAX);
        var libraries = Map.of(
                "application.json",
                "{\"praecepta\": {\"external-functions\": [\"" + PraeceptaFunctions.MIN + "\", \"" + PraeceptaFunctions.MAX + "\"]}}",
                "application-prod.properties",
                "praecepta.externalFunctions[1]=" + PraeceptaFunctions.MIN);
        for (var library : libraries.entrySet()) {
            var jar = library(directory.resolve(library.getKey() + ".jar"), library.getKey(), library.getValue());
            try (var loader = new URLClassLoader(new URL[] {own.toUri().toURL(), jar}, getClass().getClassLoader())) {
                assertThat(problems(catchThrowable(() -> start(loader, "prod")))).singleElement().asString()
                        .startsWith("praecepta.external-functions is set in more than one part of the class path: ")
                        .contains(".jar!/" + library.getKey(), "app/application.properties", "set it in the application's own configuration alone");
            }
        }
    }

    @Test
    void an_application_may_set_the_list_in_several_files_and_the_log_names_them(@TempDir Path directory) throws IOException {
        Files.writeString(directory.resolve("application.properties"), SETTING + "=");
        Files.writeString(directory.resolve("application-prod.properties"), SETTING + "=" + PraeceptaFunctions.MAX);
        try (var loader = new URLClassLoader(new URL[] {directory.toUri().toURL()}, getClass().getClassLoader());
                var context = start(loader, "prod")) {
            assertThat(total(context)).containsExactly(Map.of("Total", "42"));
        }
        assertThat(messages()).anySatisfy(line -> assertThat(line)
                .startsWith("Models may call the Java functions of praecepta.external-functions: " + PraeceptaFunctions.MAX + " (set in file:")
                .endsWith("/application-prod.properties)").doesNotContain("/application.properties"));
    }

    /** Micronaut would take the entries that a shorter list by index does not have from the longer one. */
    @Test
    void the_whole_list_comes_from_the_one_place_that_counts(@TempDir Path directory) throws IOException {
        var longer = SETTING + "[0]=" + PraeceptaFunctions.MIN + "\n" + SETTING + "[1]=" + PraeceptaFunctions.MAX;
        Files.writeString(directory.resolve("application.properties"), longer);
        Files.writeString(directory.resolve("application-prod.properties"), SETTING + "[0]=" + PraeceptaFunctions.MAX);
        Files.writeString(directory.resolve("application.json"), "{\"other\": 1}");
        Files.writeString(directory.resolve("application-prod.json"), "{\"other\": 2}");
        try (var loader = new URLClassLoader(new URL[] {directory.toUri().toURL()}, getClass().getClassLoader());
                var context = start(loader, "prod")) {
            assertThat(total(context)).containsExactly(Map.of("Total", "42"));
        }
        assertThat(messages()).anySatisfy(line -> assertThat(line).contains("external-functions: " + PraeceptaFunctions.MAX + " (set in file:")
                .endsWith("/application-prod.properties)"));

        // what the operator sets takes the place of a library's file
        var jar = library(directory.resolve("library.jar"), "application.properties", longer);
        try (var loader = new URLClassLoader(new URL[] {jar}, getClass().getClassLoader());
                var context = ApplicationContext.builder().classLoader(loader).properties(settings("one", Map.of()))
                        .args("-" + SETTING + "[0]=" + PraeceptaFunctions.MAX).start()) {
            assertThat(total(context)).containsExactly(Map.of("Total", "42"));
        }
        assertThat(messages()).last().asString().endsWith("external-functions: " + PraeceptaFunctions.MAX + " (set in cli)");
    }

    /** An operator's file, which Micronaut does not show where the class path has one of that name: it counts all the same. */
    @ParameterizedTest
    @ValueSource(strings = {SETTING + "=" + PraeceptaFunctions.MAX, SETTING + "[0]=" + PraeceptaFunctions.MAX, SETTING + "="})
    void a_list_in_the_directory_config_takes_the_place_of_a_longer_one(String list, @TempDir Path directory) throws IOException {
        Files.writeString(directory.resolve("application.properties"),
                SETTING + "[0]=" + PraeceptaFunctions.MAX + "\n" + SETTING + "[1]=" + PraeceptaFunctions.MIN);
        Files.writeString(directory.resolve("application-prod.properties"), "other=1");
        var config = Files.createDirectory(Path.of("config")); // of the working directory, the module's in a build
        try (var loader = new URLClassLoader(new URL[] {directory.toUri().toURL()}, getClass().getClassLoader())) {
            Files.writeString(config.resolve("application-prod.properties"), list + "\npraecepta.fail-on=NONE");
            start(loader, "prod").close();
        } finally {
            Files.deleteIfExists(config.resolve("application-prod.properties"));
            Files.delete(config);
        }
        assertThat(messages()).filteredOn(line -> line.startsWith("Models may")).last().asString()
                .startsWith(list.endsWith("=") ? "Models may call no Java function: praecepta.external-functions is empty (set in file:"
                        : "Models may call the Java functions of praecepta.external-functions: " + PraeceptaFunctions.MAX + " (set in file:")
                .endsWith("/config/application-prod.properties)");
        assertThat(messages()).filteredOn(line -> line.startsWith("Models may not call ")).hasSize(list.contains("[0]") ? 1 : 0)
                .allSatisfy(line -> assertThat(line).startsWith("Models may not call " + PraeceptaFunctions.MIN + ": a function must be in the "
                        + "list that Micronaut puts together from all places that set praecepta.external-functions, and in that of file:"));
    }

    /** A place that is not seen can take functions away, and cannot add one. */
    @Test
    void a_list_in_a_place_that_is_not_seen_only_shortens_the_one_that_is(@TempDir Path directory) throws IOException {
        Files.writeString(directory.resolve("application.properties"), SETTING + "=" + PraeceptaFunctions.MAX);
        for (var nested : List.of(List.of(), List.of(PraeceptaFunctions.MIN), List.of(PraeceptaFunctions.MIN, PraeceptaFunctions.MAX))) {
            var code = Map.<String, Object>of("praecepta", Map.of("external-functions", nested), "praecepta.fail-on", "NONE");
            try (var loader = new URLClassLoader(new URL[] {directory.toUri().toURL()}, getClass().getClassLoader());
                    var context = ApplicationContext.builder().classLoader(loader).properties(settings(nested.size() < 2 ? "never" : "one", code))
                            .start()) {
                assertThat(context.getBean(Decisions.class).names()).containsExactly("Tier", "Total");
                assertThat(messages()).filteredOn(line -> line.startsWith("Models may call ")).last().asString()
                        .startsWith(nested.size() < 2 ? "Models may call no Java function"
                                : "Models may call the Java functions of praecepta.external-functions: " + PraeceptaFunctions.MAX + " (");
            }
        }
        assertThat(messages()).filteredOn(line -> line.startsWith("Models may not call ")).satisfiesExactly(
                empty -> assertThat(empty).startsWith("Models may not call " + PraeceptaFunctions.MAX + ": "),
                other -> assertThat(other).startsWith("Models may not call " + PraeceptaFunctions.MIN + ", " + PraeceptaFunctions.MAX + ": "),
                longer -> assertThat(longer).startsWith("Models may not call " + PraeceptaFunctions.MIN + ": "));
    }

    /** Files with the names of Micronaut's other sources, such as the environment variables, are not its own. */
    @Test
    void files_that_micronaut_does_not_read_are_not_looked_at(@TempDir Path directory) throws IOException {
        var list = SETTING + "=" + PraeceptaFunctions.MIN + "," + PraeceptaFunctions.MAX;
        for (var name : List.of("env", "system", "context", "application-dev")) {
            Files.writeString(directory.resolve(name + ".properties"), list);
            Files.writeString(directory.resolve(name + ".json"), "no JSON");
        }
        var jar = library(directory.resolve("library.jar"), "env.properties", list);
        try (var loader = new URLClassLoader(new URL[] {jar, directory.toUri().toURL()}, getClass().getClassLoader())) {
            try (var context = start(loader, "prod")) {
                assertThat(context.getBean(Decisions.class).names()).containsExactly("Tier");
            }
            assertThat(messages()).noneMatch(line -> line.startsWith("Models may"));

            Files.writeString(directory.resolve("application.properties"), SETTING + "=" + PraeceptaFunctions.MAX);
            try (var context = start(loader, "prod")) {
                assertThat(total(context)).containsExactly(Map.of("Total", "42"));
            }
        }
    }

    /** What Micronaut is told to read counts, and not a file of that name on the class path, nor one that cannot be read. */
    @Test
    void the_files_of_another_place_count_where_micronaut_reads_that(@TempDir Path directory) throws IOException {
        var classes = Files.createDirectory(directory.resolve("classes"));
        Files.writeString(classes.resolve("application.properties"), SETTING + "=" + PraeceptaFunctions.MIN);
        Files.writeString(classes.resolve("application.json"), "no JSON");
        Files.writeString(directory.resolve("application.properties"), SETTING + "=" + PraeceptaFunctions.MAX);
        try (var loader = new URLClassLoader(new URL[] {classes.toUri().toURL()}, getClass().getClassLoader());
                var context = ApplicationContext.builder().classLoader(loader).overrideConfigLocations("file:" + directory)
                        .properties(settings("one", Map.of())).start()) {
            assertThat(total(context)).containsExactly(Map.of("Total", "42"));
        }
        assertThat(messages()).last().asString().endsWith("external-functions: " + PraeceptaFunctions.MAX + " (set in application)");
    }

    /** Another place may have added it, but the nearest one says what it allows, and it does not say so well. */
    @Test
    void a_wrong_entry_stops_the_startup_wherever_it_is(@TempDir Path directory) throws IOException {
        Files.writeString(directory.resolve("application.properties"), SETTING + "[0]=" + PraeceptaFunctions.MAX + "\n" + SETTING + "[1]=max");
        for (var nearest : List.of(SETTING + "[0]=" + PraeceptaFunctions.MAX, "other=1")) {
            Files.writeString(directory.resolve("application-prod.properties"), nearest);
            try (var loader = new URLClassLoader(new URL[] {directory.toUri().toURL()}, getClass().getClassLoader())) {
                assertThat(problems(catchThrowable(() -> start(loader, "prod")))).singleElement().asString()
                        .startsWith("praecepta.external-functions: 'max' is not a Java function: ");
            }
        }
    }

    @Test
    void a_library_s_file_before_any_other_list_stops_the_startup(@TempDir Path directory) throws IOException {
        var jar = library(directory.resolve("library.jar"), "application.properties", SETTING + "=" + PraeceptaFunctions.MAX);
        try (var loader = new URLClassLoader(new URL[] {jar}, getClass().getClassLoader())) {
            var defaults = PropertySource.of("defaults", Map.of(SETTING, PraeceptaFunctions.MIN), -1000);
            var builder = ApplicationContext.builder().classLoader(loader).properties(settings("one", Map.of())).propertySources(defaults);
            assertThat(problems(catchThrowable(builder::start))).singleElement().asString()
                    .startsWith("praecepta.external-functions is set in jar:file:").contains("library.jar!/application.properties, which is in an "
                            + "archive and takes the place of the list set in defaults. What a dependency sets ");
        }
    }

    @Test
    void what_a_placeholder_stands_for_may_come_from_another_place(@TempDir Path directory) throws IOException {
        for (var list : List.of("=${fee.max}", "[0]=${fee.none:" + PraeceptaFunctions.MAX + "}")) {
            Files.writeString(directory.resolve("application.properties"), SETTING + list);
            try (var loader = new URLClassLoader(new URL[] {directory.toUri().toURL()}, getClass().getClassLoader());
                    var context = ApplicationContext.builder().classLoader(loader)
                            .properties(settings("one", Map.of("fee.max", PraeceptaFunctions.MAX))).start()) {
                assertThat(total(context)).containsExactly(Map.of("Total", "42"));
            }
        }
    }

    /** The spelling that Spring Boot takes, for one: it is no list, neither an empty one nor what it says. */
    @Test
    void a_key_that_micronaut_does_not_read_as_the_setting_is_no_list_and_is_reported() {
        for (var key : List.of("PRAECEPTA_EXTERNALFUNCTIONS", "PRAECEPTA_EXTERNAL_FUNCTIONS")) {
            var variables = new MapPropertySource("env", Map.of(key, PraeceptaFunctions.MAX)) {
                @Override
                public PropertyConvention getConvention() {
                    return PropertyConvention.ENVIRONMENT_VARIABLE;
                }
            };
            try (var context = ApplicationContext.builder().properties(settings("one", Map.of())).propertySources(variables).start()) {
                var read = key.contains("L_F");
                assertThat(context.getBean(Decisions.class).names()).hasSize(read ? 2 : 1);
                assertThat(messages()).filteredOn(line -> line.contains("Models may call")).hasSize(read ? 1 : 0);
            }
        }
        assertThat(messages()).containsOnlyOnce("Micronaut does not read PRAECEPTA_EXTERNALFUNCTIONS (set in env) as praecepta.external-functions. "
                + "Write praecepta.external-functions, or PRAECEPTA_EXTERNAL_FUNCTIONS for an environment variable");
    }

    /** The bean may be a library's too, so the log names the file, which the application's owner can then see. */
    @Test
    void the_log_names_the_file_of_a_list_that_only_a_library_sets(@TempDir Path directory) throws IOException {
        var jar = library(directory.resolve("library.jar"), "application.properties", SETTING + "=" + PraeceptaFunctions.MAX);
        try (var loader = new URLClassLoader(new URL[] {jar}, getClass().getClassLoader()); var context = start(loader, "prod")) {
            assertThat(total(context)).containsExactly(Map.of("Total", "42"));
        }
        assertThat(messages()).anySatisfy(line -> assertThat(line).contains("(set in jar:file:").endsWith("library.jar!/application.properties)"));
    }
}
