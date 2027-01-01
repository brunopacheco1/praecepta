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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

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
import io.micronaut.context.ApplicationContextBuilder;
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
        assertThat(messages()).contains("Models may call no Java function: praecepta.external-functions is empty");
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
        assertThat(messages()).contains("Models may call no Java function: praecepta.external-functions is empty");
    }

    // ---- with a list ---------------------------------------------------------------------------------

    /** A text is split at every comma; a list, as YAML has it, is not. */
    @ParameterizedTest
    @MethodSource
    void a_listed_function_of_the_application_s_bean_is_called(Map<String, Object> setting, String listed) {
        try (var context = run("one", setting)) {
            assertThat(total(context)).containsExactly(Map.of("Total", "42"));
        }
        assertThat(messages()).contains("Models may call the Java functions of praecepta.external-functions: " + listed);
    }

    static Stream<Arguments> a_listed_function_of_the_application_s_bean_is_called() {
        var both = PraeceptaFunctions.MIN + ", " + PraeceptaFunctions.MAX;
        return Stream.of(
                Arguments.of(Map.of(SETTING, PraeceptaFunctions.MAX), PraeceptaFunctions.MAX),
                Arguments.of(Map.of(SETTING, "java.lang.Math.min(double,double), java.lang.Math.max(double, double)"),
                        both),
                Arguments.of(Map.of(SETTING, List.of(PraeceptaFunctions.MIN, PraeceptaFunctions.MAX)), both));
    }

    @Test
    void a_function_of_the_bean_that_is_not_listed_cannot_be_called() {
        assertThat(problems("one", Map.of(SETTING, PraeceptaFunctions.MIN))).singleElement().asString()
                .contains("defines the Java function java.lang.Math.max(double, double)", "which the application has not listed");
    }

    @Test
    void an_entry_that_no_bean_provides_or_that_is_malformed_stops_the_startup_with_every_other_problem() {
        var advice = ". List it in externalFunctions of the Maven or Gradle plugin too, ";
        assertThat(problems("none", Map.of(SETTING, PraeceptaFunctions.MAX))).containsExactly(
                "praecepta.external-functions lists what no bean of type ExternalFunctions provides: " + PraeceptaFunctions.MAX + advice
                        + "and declare a bean that returns PraeceptaFunctions.functions()");
        assertThat(problems("one", Map.of(SETTING, PraeceptaFunctions.MAX + ",a.B.c()"))).containsExactly(
                "praecepta.external-functions lists what the application's ExternalFunctions bean does not provide: a.B.c()" + advice
                        + "if the bean returns PraeceptaFunctions.functions(), or add it to the bean");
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

    private ApplicationContext start(ApplicationContextBuilder builder, Path... classPath) throws IOException {
        var urls = new ArrayList<URL>();
        for (var part : classPath) {
            urls.add(part.toUri().toURL());
        }
        try (var loader = new URLClassLoader(urls.toArray(URL[]::new), getClass().getClassLoader())) {
            return builder.classLoader(loader).properties(settings("one", Map.of())).start();
        }
    }

    private static String text(String... functions) {
        return SETTING + "=" + String.join(",", functions);
    }

    private static String allows(String functions) {
        return "Models may call the Java functions of praecepta.external-functions: " + functions;
    }

    /** What Micronaut gives for the setting: a list written whole replaces one of less precedence, whichever file it is in. */
    @Test
    void the_list_is_the_one_that_micronaut_gives(@TempDir Path directory) throws IOException {
        Files.writeString(directory.resolve("application.properties"), text(PraeceptaFunctions.MIN, PraeceptaFunctions.MAX));
        Files.writeString(directory.resolve("application-prod.properties"), text(PraeceptaFunctions.MAX));
        // Micronaut does not show the files above beside these
        Files.writeString(directory.resolve("application.json"), "{\"other\": 1}");
        Files.writeString(directory.resolve("application-prod.json"), "{\"other\": 2}");
        // and one in code has the name "application", and more precedence than the files
        var code = PropertySource.of(Map.of("other", "3"));
        try (var context = start(ApplicationContext.builder("prod").propertySources(code), directory)) {
            assertThat(total(context)).containsExactly(Map.of("Total", "42"));
        }
        assertThat(messages()).last().isEqualTo(allows(PraeceptaFunctions.MAX));

        try (var context = start(ApplicationContext.builder("prod").propertySources(code).args("-" + SETTING + "=" + PraeceptaFunctions.MAX + ", "
                + PraeceptaFunctions.MIN), directory)) {
            assertThat(total(context)).containsExactly(Map.of("Total", "42"));
        }
        assertThat(messages()).last().isEqualTo(allows(PraeceptaFunctions.MAX + ", " + PraeceptaFunctions.MIN));

        try (var context = start(ApplicationContext.builder("prod").args("-" + SETTING + "=", "-praecepta.fail-on=NONE"), directory)) {
            assertThat(context.getBean(Decisions.class).names()).containsExactly("Tier", "Total");
        }
        assertThat(messages()).contains("Models may call no Java function: praecepta.external-functions is empty");
    }

    /** Micronaut reads each format of a file from whatever jar has it, and its order decides: the log shows the result. */
    @Test
    void a_library_s_list_counts_where_micronaut_gives_it_precedence(@TempDir Path directory) throws IOException {
        var own = Files.createDirectory(directory.resolve("app"));
        Files.writeString(own.resolve("application.properties"), text(PraeceptaFunctions.MIN));
        var library = Files.createDirectory(directory.resolve("library"));
        Files.writeString(library.resolve("application-prod.properties"), text(PraeceptaFunctions.MAX));
        try (var context = start(ApplicationContext.builder("prod"), own, library)) {
            assertThat(total(context)).containsExactly(Map.of("Total", "42"));
        }
        assertThat(messages()).last().isEqualTo(allows(PraeceptaFunctions.MAX));
    }

    @Test
    void what_a_placeholder_stands_for_may_come_from_another_place(@TempDir Path directory) throws IOException {
        Files.writeString(directory.resolve("application.properties"), SETTING + "=${fee.max}");
        try (var context = start(ApplicationContext.builder().args("-fee.max=" + PraeceptaFunctions.MAX), directory)) {
            assertThat(total(context)).containsExactly(Map.of("Total", "42"));
        }
    }

    // ---- entries by index, which Micronaut puts together from all places ---------------------------------

    private static final String BY_INDEX = ". Micronaut puts such entries together from all places, so no place could shorten the list. Write it "
            + "whole: as one text, praecepta.external-functions=java.lang.Math.max(double,double),java.lang.Math.min(double,double), as a list in YAML, "
            + "or as one text in the environment variable PRAECEPTA_EXTERNAL_FUNCTIONS";

    /** Also beside a whole list, in any spelling, and for an entry that is blank. */
    @ParameterizedTest
    @ValueSource(strings = {SETTING + "[0]", SETTING + "[1]", "praecepta.externalFunctions[0]", "praecepta.external.functions[0]",
        "praecepta.external_functions[0]", "Praecepta.external-functions[0]", SETTING + ".0"})
    void an_entry_by_index_stops_the_startup(String key) {
        for (var more : List.of(Map.<String, Object>of(key, PraeceptaFunctions.MAX), Map.<String, Object>of(key, ""),
                Map.<String, Object>of(key, PraeceptaFunctions.MIN, SETTING, PraeceptaFunctions.MAX))) {
            assertThat(problems("never", more)).containsExactly("praecepta.external-functions is set by index, in " + key + BY_INDEX);
        }
    }

    /** Micronaut gives such a variable the name that ends in {@code [0]}, but before 4.10 it does not read it at all. */
    @ParameterizedTest
    @ValueSource(strings = {"PRAECEPTA_EXTERNAL_FUNCTIONS_0", "PRAECEPTA_EXTERNAL_FUNCTIONS[0]"})
    void an_environment_variable_with_an_index_stops_the_startup(String key) {
        for (var more : List.of(Map.<String, Object>of(), Map.<String, Object>of(SETTING + "[1]", "", SETTING, PraeceptaFunctions.MAX))) {
            var builder = ApplicationContext.builder().properties(settings("one", more)).propertySources(variable(key));
            assertThat(problems(catchThrowable(builder::start))).containsExactly("praecepta.external-functions is set by index, in "
                    + "PRAECEPTA_EXTERNAL_FUNCTIONS_0" + (more.isEmpty() ? "" : ", praecepta.external-functions[1]") + BY_INDEX);
        }
    }

    private static PropertySource variable(String key) {
        return new MapPropertySource("env", Map.of(key, PraeceptaFunctions.MAX)) {
            @Override
            public PropertyConvention getConvention() {
                return PropertyConvention.ENVIRONMENT_VARIABLE;
            }
        };
    }

    /** Micronaut shows one source for the files of one name, and here not the one with the entry. */
    @Test
    void an_entry_by_index_stops_the_startup_also_in_a_file_that_micronaut_does_not_show(@TempDir Path directory) throws IOException {
        Files.writeString(directory.resolve("application.properties"), SETTING + "[0]=" + PraeceptaFunctions.MIN);
        for (var shown : List.of("{\"other\": 1}", "{\"praecepta\": {\"external-functions\": [\"" + PraeceptaFunctions.MAX + "\"]}}")) {
            Files.writeString(directory.resolve("application.json"), shown);
            assertThat(problems(catchThrowable(() -> start(ApplicationContext.builder(), directory))))
                    .containsExactly("praecepta.external-functions is set by index, in praecepta.external-functions[0]" + BY_INDEX);
        }
    }

    /** The spelling that Spring Boot takes, for one: it is no list, neither an empty one nor what it says. */
    @Test
    void a_key_that_micronaut_does_not_read_as_the_setting_is_no_list_and_is_reported() {
        for (var key : List.of("PRAECEPTA_EXTERNALFUNCTIONS", "PRAECEPTA_EXTERNAL_FUNCTIONS")) {
            try (var context = ApplicationContext.builder().properties(settings("one", Map.of())).propertySources(variable(key)).start()) {
                var read = key.contains("L_F");
                assertThat(context.getBean(Decisions.class).names()).hasSize(read ? 2 : 1);
                assertThat(messages()).filteredOn(line -> line.contains("Models may call")).hasSize(read ? 1 : 0);
            }
        }
        assertThat(messages()).filteredOn(line -> line.startsWith("Micronaut does not read"))
                .containsExactly("Micronaut does not read PRAECEPTA_EXTERNALFUNCTIONS as praecepta.external-functions. Write "
                        + "praecepta.external-functions, or PRAECEPTA_EXTERNAL_FUNCTIONS for an environment variable");
    }
}
