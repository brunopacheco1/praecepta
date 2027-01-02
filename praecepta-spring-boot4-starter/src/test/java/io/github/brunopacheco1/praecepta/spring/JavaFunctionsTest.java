/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.spring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.test.context.TestContextManager;
import org.springframework.test.context.bean.override.convention.TestBean;

import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.integration.Decisions;
import io.github.brunopacheco1.praecepta.integration.DecisionsException;
import io.github.brunopacheco1.praecepta.spring.scanned.ScannedFunctions;

/**
 * The Java functions that models may call: those of {@code praecepta.external-functions} that the application's bean provides
 * (#250). {@code java-functions/quote.dmn} has a table and a decision that calls {@code Math.max}.
 */
@ExtendWith(OutputCaptureExtension.class)
class JavaFunctionsTest {

    private static final String SETTING = "praecepta.external-functions";
    private static final String LIST = SETTING + "=" + PraeceptaFunctions.MAX;

    /** As a bean that has its own way to count tells whether the functions called are its own. */
    static ExternalFunctions adding(int amount) {
        return ExternalFunctions.builder()
                .add(PraeceptaFunctions.MAX, arguments -> amount + Math.max((double) arguments[0], (double) arguments[1])).build();
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(PraeceptaAutoConfiguration.class)
    static class NoBean {
    }

    @Configuration
    @ImportAutoConfiguration(PraeceptaAutoConfiguration.class)
    static class Application {

        static int created;
        static int createdWhenAsked = -1;

        Application() {
            created++;
        }

        @Bean
        static ExternalFunctions externalFunctions() {
            createdWhenAsked = created;
            return PraeceptaFunctions.functions();
        }

        @Bean
        String other() {
            return "other";
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(PraeceptaAutoConfiguration.class)
    static class NeverAsked {

        @Bean
        @Lazy
        static ExternalFunctions externalFunctions() {
            throw new IllegalStateException("the bean is not asked for");
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(PraeceptaAutoConfiguration.class)
    static class NotStatic {

        @Bean
        ExternalFunctions ofAnObject() {
            return PraeceptaFunctions.functions();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(PraeceptaAutoConfiguration.class)
    static class WithParameter {

        @Bean
        static ExternalFunctions configured(@Value("${factor:3}") String factor) {
            return PraeceptaFunctions.functions();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ComponentScan(basePackageClasses = ScannedFunctions.class)
    @ImportAutoConfiguration(PraeceptaAutoConfiguration.class)
    static class Scanning {
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(PraeceptaAutoConfiguration.class)
    static class Two {

        @Bean
        static ExternalFunctions pricing() {
            return PraeceptaFunctions.functions();
        }

        @Bean
        static ExternalFunctions fraud() {
            return PraeceptaFunctions.functions();
        }
    }

    /** What a test's own configuration does to replace the functions. */
    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(PraeceptaAutoConfiguration.class)
    static class Replaced {

        /** Not the one used, so it is not checked either. */
        @Bean
        ExternalFunctions pricing() {
            return PraeceptaFunctions.functions();
        }

        @Bean
        @Primary
        static ExternalFunctions fake() {
            return adding(1000);
        }
    }

    /** A library that brings functions, as the auto-configuration of any jar can. */
    @AutoConfiguration(before = PraeceptaAutoConfiguration.class)
    static class LibraryAutoConfiguration {

        @Bean
        static ExternalFunctions library() {
            return adding(1);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration({LibraryAutoConfiguration.class, PraeceptaAutoConfiguration.class})
    static class WithLibrary {
    }

    /** As the one above, but read after the decisions. */
    @AutoConfiguration(after = PraeceptaAutoConfiguration.class)
    static class LateAutoConfiguration {

        @Bean
        static ExternalFunctions late() {
            return adding(1);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration({PraeceptaAutoConfiguration.class, LateAutoConfiguration.class})
    static class WithLateLibrary {

        @Bean
        static ExternalFunctions own() {
            return PraeceptaFunctions.functions();
        }
    }

    private static SpringApplicationBuilder application(Class<?> configuration, String... settings) {
        return new SpringApplicationBuilder(configuration).web(WebApplicationType.NONE)
                .properties("praecepta.locations=classpath:java-functions/*.dmn").properties(settings);
    }

    private static List<Map<String, String>> total(ConfigurableApplicationContext context) {
        return context.getBean(Decisions.class).evaluate("Total", Map.of("Amount", "42"));
    }

    private static List<String> problems(SpringApplicationBuilder application) {
        var failure = catchThrowable(application::run);
        while (failure != null && !(failure instanceof DecisionsException)) {
            failure = failure.getCause();
        }
        assertThat(failure).as("the startup fails with a DecisionsException").isNotNull();
        return ((DecisionsException) failure).problems();
    }

    // ---- without the setting, and with an empty one -------------------------------------------------

    /** As before this setting was there: the table alone, and no one asks for a bean, the application's or a library's. */
    @Test
    void without_the_setting_no_bean_is_asked_for_and_the_models_load_as_before(CapturedOutput output) {
        for (var configuration : List.of(NoBean.class, NeverAsked.class, WithLibrary.class, NotStatic.class, Two.class)) {
            try (var context = application(configuration).run()) {
                assertThat(context.getBean(Decisions.class).names()).as(configuration.getSimpleName()).containsExactly("Tier");
            }
        }
        assertThat(output).contains("quote.dmn: its decision tables are loaded alone").doesNotContain("Models may call");
    }

    @Test
    void an_empty_setting_allows_no_function_and_asks_for_no_bean(CapturedOutput output) {
        for (var configuration : List.of(NoBean.class, NeverAsked.class)) {
            assertThat(problems(application(configuration, SETTING + "="))).singleElement().asString()
                    .contains("defines the Java function java.lang.Math.max(double, double)", "which the application has not listed",
                            "To let models call a Java function, add it to praecepta.external-functions, and to externalFunctions of the Maven or "
                                    + "Gradle plugin, which writes its call.", "praecepta.fail-on NONE");
            try (var context = application(configuration, SETTING + "=", "praecepta.fail-on=NONE").run()) {
                var decisions = context.getBean(Decisions.class);
                assertThat(decisions.names()).containsExactly("Tier", "Total");
                assertThat(decisions.evaluate("Tier", Map.of("Amount", "42"))).containsExactly(Map.of("tier", "small"));
                assertThat(catchThrowable(() -> total(context))).hasMessageContaining("which the application has not listed");
            }
        }
        assertThat(output).contains("Models may call no Java function: praecepta.external-functions is empty");
    }

    // ---- with a list ---------------------------------------------------------------------------------

    @Test
    void a_listed_function_of_the_application_s_bean_is_called_and_no_other_bean_is_created_to_find_it(CapturedOutput output) {
        Application.created = 0;
        try (var context = application(Application.class, LIST).run()) {
            assertThat(total(context)).containsExactly(Map.of("Total", "42"));
            assertThat(context.getBean("other")).isEqualTo("other");
            assertThat(Application.createdWhenAsked).isZero();
        }
        assertThat(output).contains("INFO  PraeceptaAutoConfiguration - Models may call the Java functions of praecepta.external-functions: "
                + PraeceptaFunctions.MAX + " (set in ");
    }

    /** A list is split at every comma, as Spring Boot binds one; an entry by index is not. */
    @ParameterizedTest
    @MethodSource
    void the_setting_is_a_text_or_a_list(List<String> settings) {
        try (var context = application(Application.class, settings.toArray(String[]::new)).run()) {
            assertThat(total(context)).containsExactly(Map.of("Total", "42"));
        }
    }

    static Stream<List<String>> the_setting_is_a_text_or_a_list() {
        return Stream.of(List.of(SETTING + "=java.lang.Math.min(double,double), java.lang.Math.max(double, double)"),
                List.of(SETTING + "[0]=" + PraeceptaFunctions.MAX),
                List.of(SETTING + "[0]=" + PraeceptaFunctions.MIN, SETTING + "[1]=java.lang.Math.max(double, double)"),
                List.of("praecepta.externalFunctions=" + PraeceptaFunctions.MAX));
    }

    /**
     * {@code java-functions-of-tables/visit.dmn} has a function that none of its tables calls, and a table that needs its model:
     * each table is evaluated on its own, and the function is logged once, if it is not listed.
     */
    @Test
    void a_table_that_needs_its_model_is_evaluated_beside_a_function(CapturedOutput output) {
        var message = "Decision model Visit: WARNING business knowledge model 'larger' defines the Java function java.lang.Math.max(double,double)";
        for (var setting : List.of(LIST, SETTING + "=")) {
            try (var context = application(Application.class, setting, "praecepta.locations=classpath:java-functions-of-tables/*.dmn").run()) {
                var decisions = context.getBean(Decisions.class);
                assertThat(decisions.evaluate("Admission", Map.of("guest.age", "20"))).containsExactly(Map.of("admission", "alone"));
                assertThat(decisions.evaluate("Admission", Map.of("guest.age", "7"))).containsExactly(Map.of("admission", "accompanied"));
                assertThat(decisions.evaluate("Room", Map.of("seats", "30"))).containsExactly(Map.of("room", "hall"));
                assertThat(decisions.models()).singleElement().satisfies(model -> assertThat(model.graph().decisions()).containsExactly("Admission"));
                assertThat(context.getBeanNamesForType(PraeceptaEngine.class)).as("the engine of the table evaluated alone, and of it only")
                        .contains("praecepta.Room").doesNotContain("praecepta.Admission");
            }
            assertThat(output.toString().split(Pattern.quote(message), -1)).hasSize(setting.equals(LIST) ? 1 : 2);
        }
        assertThat(problems(application(Application.class, SETTING + "=", "praecepta.locations=classpath:java-functions-of-tables/*.dmn",
                "praecepta.fail-on=WARNING"))).singleElement().asString().contains("defines the Java function", "To let models call a Java function, add "
                        + "it to praecepta.external-functions, and to externalFunctions of the Maven or Gradle plugin, which writes its call.");
    }

    @Test
    void a_function_of_the_bean_that_is_not_listed_cannot_be_called() {
        assertThat(problems(application(Application.class, SETTING + "=" + PraeceptaFunctions.MIN))).singleElement().asString()
                .contains("defines the Java function java.lang.Math.max(double, double)", "which the application has not listed");
    }

    @Test
    void an_entry_that_no_bean_provides_or_that_is_malformed_stops_the_startup_with_every_other_problem(CapturedOutput output) {
        var place = ". The list is set in \"praecepta.external-functions\" from property source \"defaultProperties\"";
        var advice = ". List it in externalFunctions of the Maven or Gradle plugin too, ";
        assertThat(problems(application(NoBean.class, LIST))).containsExactly(
                "praecepta.external-functions lists what no bean of type ExternalFunctions provides: " + PraeceptaFunctions.MAX + advice
                        + "and declare a bean that returns PraeceptaFunctions.functions()" + place);
        assertThat(output).contains("APPLICATION FAILED TO START", "- praecepta.external-functions lists what no bean");
        assertThat(problems(application(Application.class, LIST + ",a.B.c()"))).containsExactly(
                "praecepta.external-functions lists what the application's ExternalFunctions bean does not provide: a.B.c()" + advice
                        + "if the bean returns PraeceptaFunctions.functions(), or add it to the bean" + place);
        assertThat(problems(application(Application.class, LIST + ",java.lang.Math.*", "praecepta.fail-on=never"))).hasSize(2)
                .first().asString().startsWith("praecepta.fail-on must be ");
    }

    // ---- the bean ------------------------------------------------------------------------------------

    @ParameterizedTest
    @MethodSource
    void a_bean_method_that_needs_another_bean_stops_the_startup(Class<?> configuration, String bean) {
        assertThat(problems(application(configuration, LIST))).containsExactly("praecepta.external-functions: the @Bean method of '" + bean
                + "' must be static, take no parameters and have no overload, because the decision tables are read before any other bean exists");
    }

    static Stream<Arguments> a_bean_method_that_needs_another_bean_stops_the_startup() {
        return Stream.of(Arguments.of(NotStatic.class, "ofAnObject"), Arguments.of(WithParameter.class, "configured"),
                Arguments.of(Scanning.class, "scanned"));
    }

    @Test
    void two_beans_stop_the_startup_unless_one_is_primary() {
        assertThat(problems(application(Two.class, LIST))).containsExactly("praecepta.external-functions needs one bean of type ExternalFunctions, "
                + "and there are 2: pricing, fraud. Declare one that adds the others' functions with ExternalFunctions.builder().addAll, or make "
                + "one @Primary");
        try (var context = application(Replaced.class, LIST).run()) {
            assertThat(total(context)).containsExactly(Map.of("Total", "1042"));
        }
    }

    @Test
    void a_bean_registered_as_an_object_or_by_a_supplier_is_used() {
        ApplicationContextInitializer<GenericApplicationContext> object = context ->
                context.getBeanFactory().registerSingleton("functions", PraeceptaFunctions.functions());
        ApplicationContextInitializer<GenericApplicationContext> supplier = context ->
                context.registerBean("functions", ExternalFunctions.class, PraeceptaFunctions::functions);
        for (var initializer : List.of(object, supplier)) {
            try (var context = application(NoBean.class, LIST).initializers(initializer).run()) {
                assertThat(total(context)).containsExactly(Map.of("Total", "42"));
            }
        }
    }

    @Test
    void a_bean_that_an_auto_configuration_adds_after_the_decisions_were_read_stops_the_startup() {
        assertThat(problems(application(WithLateLibrary.class, LIST))).singleElement().asString()
                .startsWith("praecepta.external-functions needs one bean of type ExternalFunctions, and there are 2: ");
    }

    /** What {@code @TestBean} and {@code @MockitoBean} do: Spring replaces the bean after the decision tables were read. */
    @SpringBootTest(classes = Application.class, webEnvironment = WebEnvironment.NONE,
            properties = {"praecepta.locations=classpath:java-functions/*.dmn", LIST})
    static class Overriding {

        @TestBean
        ExternalFunctions externalFunctions;

        static ExternalFunctions externalFunctions() {
            return adding(1000);
        }
    }

    @Test
    void a_test_that_overrides_the_bean_is_told_how_to_replace_it() {
        var tests = new TestContextManager(Overriding.class);
        assertThat(catchThrowable(() -> tests.prepareTestInstance(new Overriding()))).rootCause().isInstanceOf(DecisionsException.class)
                .hasMessageContaining("praecepta.external-functions: the bean of type ExternalFunctions was replaced after the decision tables "
                        + "were read, by a test that overrides it or by an auto-configuration. Declare the one to use as a static @Primary @Bean");
    }

    // ---- where the setting comes from ------------------------------------------------------------------

    private static URL jar(Path file, Map<String, String> entries) throws IOException {
        try (var out = new ZipOutputStream(Files.newOutputStream(file))) {
            for (var entry : entries.entrySet()) {
                out.putNextEntry(new ZipEntry(entry.getKey()));
                out.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return file.toUri().toURL();
    }

    private static URL directory(Path directory, String file, String text) throws IOException {
        Files.createDirectories(directory);
        Files.writeString(directory.resolve(file), text);
        return directory.toUri().toURL();
    }

    private static SpringApplicationBuilder on(ClassLoader loader, Class<?> configuration) {
        return application(configuration).resourceLoader(new DefaultResourceLoader(loader));
    }

    /** Spring Boot reads config/application.properties of any jar before the application's own application.properties. */
    @Test
    void a_list_that_a_library_sets_beside_the_application_s_stops_the_startup(@TempDir Path directory) throws IOException {
        var both = SETTING + "=" + PraeceptaFunctions.MAX + "," + PraeceptaFunctions.MIN;
        var application = directory(directory.resolve("app"), "application.properties", LIST);
        for (var file : List.of("config/application.properties", "application.yml")) {
            var text = file.endsWith("yml") ? SETTING + ": \"" + PraeceptaFunctions.MIN + "\"" : both;
            var library = jar(directory.resolve("library.jar"), Map.of(file, text));
            try (var loader = new URLClassLoader(new URL[] {application, library}, getClass().getClassLoader())) {
                assertThat(problems(on(loader, Application.class))).singleElement().asString()
                        .startsWith("praecepta.external-functions is set in more than one part of the class path: ")
                        .contains("library.jar!/" + file, "app/application.properties", "set it in the application's own configuration alone");
            }
            Files.delete(directory.resolve("library.jar"));
        }
    }

    /** As an application of the class that main runs, whose archive is the application's. */
    @EnableAutoConfiguration
    @Import(Application.class)
    static class Enabled {
    }

    private static ApplicationContextInitializer<ConfigurableApplicationContext> source(MapPropertySource source) {
        return context -> context.getEnvironment().getPropertySources().addLast(source);
    }

    /** A source that is not in a file, or whose file Spring does not name, may come after a library's. */
    @Test
    void a_library_s_file_before_any_other_list_stops_the_startup(@TempDir Path directory) throws IOException {
        var both = SETTING + "=" + PraeceptaFunctions.MAX + "," + PraeceptaFunctions.MIN;
        var library = jar(directory.resolve("library.jar"), Map.of("application.properties", both));
        directory(directory.resolve("lists"), "functions.properties", LIST);
        try (var loader = new URLClassLoader(new URL[] {library, directory.resolve("lists").toUri().toURL()}, getClass().getClassLoader())) {
            var annotated = new ResourcePropertySource("classpath:functions.properties", loader);
            for (var source : List.of(annotated, new MapPropertySource("later", Map.of(SETTING + "[0]", PraeceptaFunctions.MAX)))) {
                for (var configuration : List.of(Application.class, Enabled.class)) {
                    assertThat(problems(on(loader, configuration).initializers(source(source)))).singleElement().asString()
                            .startsWith("praecepta.external-functions is set in jar:file:")
                            .contains("library.jar!/application.properties, which is in "
                                    + "an archive and takes the place of the list set in ", source.getName(), "a dependency");
                }
            }
            assertThat(problems(on(loader, Application.class).properties(LIST))).singleElement().asString().contains("defaultProperties");
        }
    }

    /** A class loader with the jar of the class with {@code @SpringBootApplication}, which sets the list, after other parts of the class path. */
    private static URLClassLoader packaged(Path directory, URL... others) throws IOException {
        var file = Enabled.class.getName().replace('.', '/') + ".class";
        var archive = directory.resolve("application.jar");
        try (var out = new ZipOutputStream(Files.newOutputStream(archive));
                var in = JavaFunctionsTest.class.getClassLoader().getResourceAsStream(file)) {
            out.putNextEntry(new ZipEntry(file));
            in.transferTo(out);
            out.putNextEntry(new ZipEntry("application.properties"));
            out.write(LIST.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        var urls = Stream.concat(Stream.of(others), Stream.of(archive.toUri().toURL())).toArray(URL[]::new);
        return new URLClassLoader(urls, JavaFunctionsTest.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                return name.equals(Enabled.class.getName()) && findLoadedClass(name) == null ? findClass(name) : super.loadClass(name, resolve);
            }

            @Override
            public URL getResource(String name) {
                return name.equals(file) ? findResource(name) : super.getResource(name);
            }
        };
    }

    /** As {@code java -cp application.jar:library.jar}: the file is in the archive of the class with {@code @SpringBootApplication}. */
    @Test
    void a_file_in_the_application_s_own_archive_may_come_before_another_list(@TempDir Path directory, CapturedOutput output) throws Exception {
        try (var loader = packaged(directory); var context = on(loader, loader.loadClass(Enabled.class.getName())).properties(SETTING + "=").run()) {
            assertThat(total(context)).containsExactly(Map.of("Total", "42"));
        }
        assertThat(output).contains(PraeceptaFunctions.MAX + " (set in jar:file:").contains("application.jar!/application.properties)");
    }

    /** A module of tests alone has the application's jar on its class path where Maven has packaged it. */
    @Test
    void the_file_of_a_test_module_may_come_before_the_application_s_archive(@TempDir Path directory, CapturedOutput output) throws Exception {
        var test = directory(directory.resolve("test-classes"), "application-short.properties", SETTING + "=");
        try (var loader = packaged(directory, test);
                var context = on(loader, loader.loadClass(Enabled.class.getName())).profiles("short").properties("praecepta.fail-on=NONE").run()) {
            assertThat(catchThrowable(() -> total(context))).hasMessageContaining("which the application has not listed");
        }
        assertThat(output).contains("external-functions is empty (set in file:").contains("test-classes/application-short.properties)");

        var library = jar(directory.resolve("library.jar"), Map.of("application.yml", SETTING + ": \"\""));
        try (var loader = packaged(directory, test, library)) {
            assertThat(problems(on(loader, loader.loadClass(Enabled.class.getName())).profiles("short"))).first().asString()
                    .startsWith("praecepta.external-functions is set in more than one part of the class path: ").contains("library.jar!/");
        }
    }

    /** What is set outside the class path is the operator's choice. Spring looks up the first spelling, but lists it under another name. */
    @ParameterizedTest
    @ValueSource(strings = {"PRAECEPTA_EXTERNAL_FUNCTIONS", "PRAECEPTA_EXTERNALFUNCTIONS", "PRAECEPTA_EXTERNAL_FUNCTIONS_0"})
    void an_environment_variable_takes_the_place_of_a_file_and_is_named(String variable, @TempDir Path directory, CapturedOutput output)
            throws IOException {
        var library = jar(directory.resolve("library.jar"), Map.of("application.properties", SETTING + "=" + PraeceptaFunctions.MIN));
        for (var urls : List.of(new URL[0], new URL[] {library})) {
            try (var loader = new URLClassLoader(urls, getClass().getClassLoader());
                    var context = on(loader, Application.class).initializers(variable(variable, PraeceptaFunctions.MAX)).run()) {
                assertThat(total(context)).containsExactly(Map.of("Total", "42"));
            }
            assertThat(output.getAll().lines().filter(line -> line.contains("Models may call"))).last().asString()
                    .endsWith(PraeceptaFunctions.MAX + " (set in \"" + variable + "\" from property source \"systemEnvironment\")");
        }
        try (var loader = new URLClassLoader(new URL[] {library}, getClass().getClassLoader())) {
            var unknown = on(loader, Application.class).initializers(variable(variable, PraeceptaFunctions.MAX + ",a.B.c()"));
            assertThat(problems(unknown)).singleElement().asString()
                    .endsWith("The list is set in \"" + variable + "\" from property source \"systemEnvironment\"");
        }
    }

    private static ApplicationContextInitializer<ConfigurableApplicationContext> variable(String name, String value) {
        return context -> context.getEnvironment().getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, Map.of(name, value)));
    }

    /** A profile's file replaces the whole list, and it alone is named. */
    @Test
    void the_list_of_a_profile_replaces_a_longer_one(@TempDir Path directory, CapturedOutput output) throws IOException {
        directory(directory, "application.properties", SETTING + "[0]=" + PraeceptaFunctions.MIN + "\n" + SETTING + "[1]=" + PraeceptaFunctions.MAX);
        var own = directory(directory, "application-prod.properties", "fee.max=" + PraeceptaFunctions.MAX + "\n" + SETTING + "[0]=${fee.max}");
        try (var loader = new URLClassLoader(new URL[] {own}, getClass().getClassLoader());
                var context = on(loader, Application.class).profiles("prod").run()) {
            assertThat(total(context)).containsExactly(Map.of("Total", "42"));
        }
        assertThat(output.getAll().lines().filter(line -> line.contains("Models may call"))).singleElement().asString()
                .contains("external-functions: " + PraeceptaFunctions.MAX + " (set in file:").endsWith("/application-prod.properties)")
                .doesNotContain("/application.properties");
    }

    /** The bean may be a library's too, so the log names the file, which the application's owner can then see. */
    @Test
    void the_log_names_the_file_of_a_list_that_only_a_library_sets(@TempDir Path directory, CapturedOutput output) throws IOException {
        var library = jar(directory.resolve("library.jar"), Map.of("application.properties", LIST));
        try (var loader = new URLClassLoader(new URL[] {library}, getClass().getClassLoader());
                var context = on(loader, WithLibrary.class).run()) {
            assertThat(total(context)).containsExactly(Map.of("Total", "43"));
        }
        assertThat(output).contains(PraeceptaFunctions.MAX + " (set in jar:file:").contains("library.jar!/application.properties)");
    }
}
