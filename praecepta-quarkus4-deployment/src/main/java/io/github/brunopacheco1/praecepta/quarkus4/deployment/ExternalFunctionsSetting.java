/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.github.brunopacheco1.praecepta.compiler.ExternalFunctionList;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctionName;
import io.github.brunopacheco1.praecepta.engine.feel.FeelStrings;
import io.smallrye.config.ConfigValue;
import io.smallrye.config.SmallRyeConfig;

/**
 * The setting {@code quarkus.praecepta.external-functions}, which lists the Java functions that models may call, and where it
 * is set. Quarkus merges the configuration files of every jar into what it builds the application with, so each place that
 * sets the list is checked to be the application's own ({@link OwnConfiguration}): no dependency can allow a function.
 *
 * <p>Quarkus also puts the entries by index together from every place that sets one, and prefers them to an empty text. Here the
 * whole list comes from the one place that counts most: a source, and in it the active profile's properties or the others.
 *
 * @param entries  the list, as Quarkus splits it: at every comma, those between an entry's parameters too; empty for a list
 *                 that allows no function
 * @param source   the place that the list comes from
 * @param problems why the build must not take the list, and what is wrong with its entries
 */
record ExternalFunctionsSetting(List<String> entries, String source, List<String> problems) {

    static final String NAME = PraeceptaProcessor.PREFIX + ".external-functions";

    /** What separates two entries: a comma that is not between the parameters of one. */
    private static final String BETWEEN_ENTRIES = ",(?![^(]*\\))";

    /**
     * Reads the setting.
     *
     * @param config the configuration that Quarkus builds the application with, the one read and the one checked
     * @param own    what counts as the application's own configuration
     * @return the setting; empty where it is not set, and then there is no list
     */
    static Optional<ExternalFunctionsSetting> read(SmallRyeConfig config, OwnConfiguration own) {
        // the text, and the entries of the form by index: each has the place that sets it and counts most
        var values = Stream.concat(Stream.of(NAME), config.getIndexedProperties(NAME).stream()).map(config::getConfigValue)
                .filter(value -> value.getRawValue() != null).toList();
        if (values.isEmpty()) {
            return Optional.empty();
        }
        // in one source what is set for an active profile counts more; Quarkus gives the profile that counts most first
        var profiles = config.getProfiles().reversed();
        var byPlace = ConfigValue.CONFIG_SOURCE_COMPARATOR.thenComparing(value -> profiles.indexOf(value.getProfile()));
        var first = Collections.max(values, byPlace);
        var list = oneForm(values.stream().filter(value -> byPlace.compare(value, first) == 0));
        var problems = new ArrayList<String>();
        values.stream().filter(value -> !own.has(source(value)))
                .collect(Collectors.groupingBy(ExternalFunctionsSetting::source, LinkedHashMap::new, Collectors.toList()))
                .forEach((source, set) -> problems.add(("%s is set in %s, which is not the application's own configuration: '%s'. What a dependency "
                        + "sets must not change which Java functions models may call: set the list in the application's application.properties")
                        .formatted(NAME, OwnConfiguration.describe(source), text(oneForm(set.stream())))));
        if (problems.isEmpty() && text(list).contains("${")) {
            problems.add("%s must name the functions itself, not through the expression in '%s', which a dependency's configuration could set"
                    .formatted(NAME, text(list)));
        }
        var entries = problems.isEmpty() ? list.stream().flatMap(value -> entries(value, config)).toList() : List.<String>of();
        problems.addAll(malformed(entries));
        return Optional.of(new ExternalFunctionsSetting(entries, OwnConfiguration.describe(source(first)), problems));
    }

    /**
     * The values of one place in one form, the text first: the entries by index where there are both, as in a YAML file's list,
     * but an empty text if the place sets one.
     */
    private static List<ConfigValue> oneForm(Stream<ConfigValue> ofPlace) {
        var values = ofPlace.toList();
        var text = values.getFirst();
        if (values.size() == 1 || !text.getName().equals(NAME)) {
            return values;
        }
        return text.getRawValue().isBlank() ? List.of(text) : values.subList(1, values.size());
    }

    /** The entries of a value: a text is split as Quarkus does, which reads {@code \,} as a comma. */
    private static Stream<String> entries(ConfigValue value, SmallRyeConfig config) {
        return value.getName().equals(NAME)
                ? config.getConverter(String[].class).map(converter -> converter.convert(value.getValue())).stream().flatMap(Stream::of)
                : Stream.of(value.getValue());
    }

    /** The name of the source that sets a value. */
    private static String source(ConfigValue value) {
        return String.valueOf(value.getSourceName());
    }

    /** What the values say, for a message. */
    private static String text(List<ConfigValue> values) {
        return FeelStrings.visible(values.stream().map(ConfigValue::getRawValue).collect(Collectors.joining(",")));
    }

    /** What is wrong with the entries that do not follow the grammar, each with the setting's name. */
    private static List<String> malformed(List<String> entries) {
        try {
            ExternalFunctionName.parseAll(entries);
            return List.of();
        } catch (IllegalArgumentException e) {
            return String.valueOf(e.getMessage()).lines().map(problem -> NAME + ": " + problem).toList();
        }
    }

    /**
     * The entries that follow the grammar. The others are among the {@link #problems()}, which fail the build: then the models
     * are checked with the rest of the list, so that what is wrong with them is listed too.
     */
    List<ExternalFunctionName> wellFormed() {
        var names = new ArrayList<ExternalFunctionName>();
        for (var entry : String.join(",", entries).split(BETWEEN_ENTRIES)) {
            try {
                names.addAll(ExternalFunctionName.parseAll(List.of(entry)));
            } catch (IllegalArgumentException e) {
                // malformed() lists it
            }
        }
        return names;
    }

    /** The list for the compiler, which compiles the files under {@code quarkus.praecepta.tables} with it. */
    ExternalFunctionList list() {
        return new ExternalFunctionList(wellFormed());
    }
}
