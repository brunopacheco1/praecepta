/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctionName;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;

/** The list of Java functions as Quarkus' configuration gives it, and the places that may set it (#250). */
class ExternalFunctionsSettingTest {

    private static final String NAME = "quarkus.praecepta.external-functions";
    private static final String MAX = "java.lang.Math.max(double,double)";
    private static final String MIN = "java.lang.Math.min(double,double)";

    private static final OwnConfiguration OWN = new OwnConfiguration(List.of(), List.of());

    /** A source of the application's own, and one of a library that comes before or after it. */
    private static SmallRyeConfig config(Map<String, String> application, Map<String, String> library, int ordinal) {
        return new SmallRyeConfigBuilder().addDefaultInterceptors().withProfile("prod")
                .withSources(new PropertiesConfigSource(application, "Build system", 250),
                        new PropertiesConfigSource(library, "library.jar", ordinal))
                .build();
    }

    private static ExternalFunctionsSetting read(Map<String, String> application) {
        return ExternalFunctionsSetting.read(config(application, Map.of(), 100), OWN).orElseThrow();
    }

    private static List<String> names(Map<String, String> application) {
        var setting = read(application);
        Assertions.assertThat(setting.problems()).isEmpty();
        Assertions.assertThat(setting.source()).isEqualTo("the build tool's properties");
        return setting.wellFormed().stream().map(ExternalFunctionName::toString).toList();
    }

    @Test
    void there_is_no_list_where_it_is_not_set() {
        var elsewhere = Map.of("quarkus.praecepta.fail-on", "NONE", "%dev." + NAME, MAX);
        Assertions.assertThat(ExternalFunctionsSetting.read(config(elsewhere, Map.of(), 100), OWN)).isEmpty();
    }

    /** Quarkus takes an empty text for no value, and then a library that sets the list would be the one to decide. */
    @Test
    void an_empty_text_is_a_list_that_allows_none() {
        for (var empty : List.of("", " ", ",")) {
            Assertions.assertThat(names(Map.of(NAME, empty))).isEmpty();
        }
        Assertions.assertThat(names(Map.of(NAME + "[0]", ""))).isEmpty();
    }

    @Test
    void the_entries_are_whole_though_quarkus_splits_them_at_every_comma() {
        Assertions.assertThat(read(Map.of(NAME, MAX)).entries()).containsExactly("java.lang.Math.max(double", "double)");
        Assertions.assertThat(names(Map.of(NAME, MAX + ", " + MIN))).containsExactly(MAX, MIN);
        Assertions.assertThat(names(Map.of(NAME + "[0]", MAX, NAME + "[1]", MIN))).containsExactly(MAX, MIN);
        Assertions.assertThat(names(Map.of("%prod." + NAME, MIN, NAME, MAX))).containsExactly(MIN);
        Assertions.assertThat(names(Map.of(NAME, "com.acme.Fraud$Rules.score(java.lang.Object[])")))
                .containsExactly("com.acme.Fraud$Rules.score(java.lang.Object[])");
    }

    /** Quarkus puts the entries by index together from every place, and prefers them to a text: here the whole list is the profile's. */
    @Test
    void a_profile_s_list_takes_the_place_of_the_whole_list() {
        // a YAML file's list is there by index, and in Quarkus 3 as a text too
        var properties = Map.of(NAME + "[0]", MAX, NAME + "[1]", MIN);
        var yaml = new HashMap<>(properties);
        yaml.put(NAME, "java.lang.Math.max(double\\,double),java.lang.Math.min(double\\,double)");
        for (var file : List.of(Map.of(NAME, MAX + "," + MIN), properties, yaml)) {
            Assertions.assertThat(names(file)).containsExactly(MAX, MIN);
            Assertions.assertThat(names(with(file, "%prod." + NAME, ""))).isEmpty();
            Assertions.assertThat(names(with(file, "%prod." + NAME + "[0]", ""))).isEmpty();
            Assertions.assertThat(names(with(file, "%prod." + NAME, MIN))).containsExactly(MIN);
            Assertions.assertThat(names(with(file, "%prod." + NAME + "[0]", MIN))).containsExactly(MIN);
            Assertions.assertThat(names(with(file, "%prod." + NAME + "[1]", MAX))).containsExactly(MAX);
            Assertions.assertThat(names(with(file, "%staging." + NAME, ""))).containsExactly(MAX, MIN);
        }
    }

    private static Map<String, String> with(Map<String, String> file, String key, String value) {
        var all = new HashMap<>(file);
        all.put(key, value);
        return all;
    }

    /** The profile that Quarkus is given last counts first. */
    @Test
    void with_more_than_one_profile_the_list_is_that_of_the_first_to_count() {
        var file = Map.of(NAME, MAX + "," + MIN, "%prod." + NAME + "[0]", MAX, "%prod." + NAME + "[1]", MIN, "%eu." + NAME, "");
        for (var emptied : List.of(true, false)) {
            var config = new SmallRyeConfigBuilder().addDefaultInterceptors().withProfile(emptied ? "prod,eu" : "eu,prod")
                    .withSources(new PropertiesConfigSource(file, "Build system", 250)).build();
            Assertions.assertThat(ExternalFunctionsSetting.read(config, OWN).orElseThrow().wellFormed()).hasSize(emptied ? 0 : 2);
        }
    }

    /** An empty text says none, so it is never outdone by entries beside it, in a file that says both. */
    @Test
    void an_empty_text_counts_before_entries_of_the_same_place() {
        Assertions.assertThat(names(Map.of(NAME, "", NAME + "[0]", MAX))).isEmpty();
        Assertions.assertThat(names(Map.of(NAME, MAX, NAME + "[0]", MIN))).containsExactly(MIN);
    }

    /** As a system property or a file of the active profile has it, over the application's file. */
    @Test
    void the_whole_list_comes_from_the_place_that_counts() {
        var byIndex = Map.of(NAME + "[0]", MAX, NAME + "[1]", MIN);
        var text = Map.of(NAME, MAX + "," + MIN);
        for (var below : List.of(byIndex, text, Map.of("%prod." + NAME, MAX), Map.of(NAME + "[1]", "${functions}"))) {
            for (var above : List.of(Map.of(NAME, ""), Map.of(NAME + "[0]", ""), Map.of("%prod." + NAME, " "))) {
                Assertions.assertThat(namesOfTheFirst(above, below)).isEmpty();
            }
            for (var above : List.of(Map.of(NAME, MIN), Map.of(NAME + "[0]", MIN), Map.of(NAME + "[1]", MIN), Map.of("%prod." + NAME + "[3]", MIN))) {
                Assertions.assertThat(namesOfTheFirst(above, below)).containsExactly(MIN);
            }
        }
    }

    private static List<String> namesOfTheFirst(Map<String, String> first, Map<String, String> second) {
        var config = new SmallRyeConfigBuilder().addDefaultInterceptors().withProfile("prod")
                .withSources(new PropertiesConfigSource(first, "Runtime Properties", 250), new PropertiesConfigSource(second, "Build system", 250))
                .build();
        var setting = ExternalFunctionsSetting.read(config, OWN).orElseThrow();
        Assertions.assertThat(setting.problems()).isEmpty();
        Assertions.assertThat(setting.source()).isEqualTo("the build tool's runtime properties");
        return setting.wellFormed().stream().map(ExternalFunctionName::toString).toList();
    }

    @Test
    void an_entry_that_is_malformed_leaves_the_others() {
        var setting = read(Map.of(NAME, "java.lang.Math.*," + MAX + ",a.B.c(int,dubble)," + MIN));
        Assertions.assertThat(setting.list().functions()).hasToString("[" + MAX + ", " + MIN + "]");
        Assertions.assertThat(setting.problems()).hasSize(2).satisfiesExactly(
                first -> Assertions.assertThat(first).startsWith(NAME + ": 'java.lang.Math.*' is not a Java function: "),
                second -> Assertions.assertThat(second).startsWith(NAME + ": 'a.B.c(int,dubble)' is not a Java function: "));
    }

    /** By the text, by an entry of its own beside the application's, in a profile, before or after the application: whatever counts is refused. */
    @Test
    void a_list_that_a_dependency_sets_is_a_problem() {
        refused(config(Map.of(), Map.of(NAME, MAX), 100), MAX);
        refused(config(Map.of(), Map.of(NAME, ""), 100), "");
        refused(config(Map.of(NAME, MIN), Map.of(NAME, MAX), 900), MAX);
        refused(config(Map.of(NAME, MIN), Map.of(NAME + "[0]", MAX), 250), MAX);
        refused(config(Map.of(NAME + "[0]", MIN), Map.of(NAME + "[1]", MAX), 100), MAX);
        refused(config(Map.of(NAME + "[0]", MIN), Map.of(NAME, MAX), 900), MAX);
        refused(config(Map.of(), Map.of("%prod." + NAME, MAX), 100), MAX);
        refused(config(Map.of(NAME, MAX), Map.of(NAME + "[0]", MAX, NAME + "[1]", MIN), 250), MAX + "," + MIN);
        // as a YAML file's list, which is there in both forms
        refused(config(Map.of(), Map.of(NAME, "java.lang.Math.max(double\\,double)", NAME + "[0]", MAX), 100), MAX);
        refused(config(Map.of(), Map.of(NAME, "a\nb"), 100), "a\uFFFDb");
    }

    private static void refused(SmallRyeConfig config, String functions) {
        var setting = ExternalFunctionsSetting.read(config, OWN).orElseThrow();
        Assertions.assertThat(setting.entries()).isEmpty();
        Assertions.assertThat(setting.problems()).singleElement().asString()
                .startsWith(NAME + " is set in PropertiesConfigSource[source=library.jar], which is not the application's own configuration: '"
                        + functions + "'.")
                .endsWith("set the list in the application's application.properties");
    }

    /** The application's own list counts where both set the same property, as Quarkus has it. */
    @Test
    void what_a_dependency_sets_in_vain_is_no_problem() {
        var setting = ExternalFunctionsSetting.read(config(Map.of(NAME, MIN), Map.of(NAME, MAX), 100), OWN).orElseThrow();
        Assertions.assertThat(setting.problems()).isEmpty();
        Assertions.assertThat(setting.list().functions()).hasToString("[" + MIN + "]");
    }

    @Test
    void an_expression_whose_value_a_dependency_could_set_is_a_problem() {
        var setting = ExternalFunctionsSetting.read(config(Map.of(NAME, MIN + ",${functions:}"), Map.of("functions", MAX), 100), OWN).orElseThrow();
        Assertions.assertThat(setting.entries()).isEmpty();
        Assertions.assertThat(setting.problems()).containsExactly(NAME + " must name the functions itself, not through the expression in '" + MIN
                + ",${functions:}', which a dependency's configuration could set");
    }
}
