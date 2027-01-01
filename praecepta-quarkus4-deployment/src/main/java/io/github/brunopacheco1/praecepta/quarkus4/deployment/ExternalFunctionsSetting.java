/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import io.github.brunopacheco1.praecepta.compiler.ExternalFunctionList;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctionName;
import io.smallrye.config.SmallRyeConfig;

/**
 * The setting {@code quarkus.praecepta.external-functions}, which lists the Java functions that models may call, and where it
 * is set. Quarkus merges the configuration files of every jar into what it builds the application with, so each place that
 * sets the list is checked to be the application's own ({@link OwnConfiguration}): no dependency can allow a function.
 *
 * @param entries  the list, as Quarkus splits it: at every comma, those between an entry's parameters too; empty for a list
 *                 that allows no function
 * @param sources  the places that set it
 * @param problems why the build must not take the list, and what is wrong with its entries
 */
record ExternalFunctionsSetting(List<String> entries, List<String> sources, List<String> problems) {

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
        // the entries of the indexed form, and the text: Quarkus takes one or the other by their places, so each is checked
        var texts = new LinkedHashMap<String, List<String>>();
        for (var key : Stream.concat(config.getIndexedProperties(NAME).stream(), Stream.of(NAME)).toList()) {
            var value = config.getConfigValue(key);
            var source = String.valueOf(value.getSourceName());
            // a YAML file's list is there in both forms
            if (value.getRawValue() != null && !(key.equals(NAME) && texts.containsKey(source))) {
                texts.computeIfAbsent(source, name -> new ArrayList<>()).add(value.getRawValue().replaceAll("\\p{Cntrl}", "\uFFFD"));
            }
        }
        if (texts.isEmpty()) {
            return Optional.empty();
        }
        var problems = new ArrayList<String>();
        texts.forEach((source, functions) -> problem(source, String.join(",", functions), own).ifPresent(problems::add));
        // Quarkus takes an empty text for no value: here it is the list that allows none
        var entries = problems.isEmpty() ? config.getOptionalValues(NAME, String.class).orElse(List.of()) : List.<String>of();
        problems.addAll(malformed(entries));
        return Optional.of(new ExternalFunctionsSetting(entries, texts.keySet().stream().map(OwnConfiguration::describe).toList(), problems));
    }

    /** Why the build must not take what a source sets, if it must not. */
    private static Optional<String> problem(String source, String functions, OwnConfiguration own) {
        if (!own.has(source)) {
            return Optional.of(("%s is set in %s, which is not the application's own configuration: '%s'. What a dependency sets must not change "
                    + "which Java functions models may call: set the list in the application's application.properties")
                    .formatted(NAME, OwnConfiguration.describe(source), functions));
        }
        return !functions.contains("${") ? Optional.empty()
                : Optional.of("%s must name the functions itself, not through the expression in '%s', which a dependency's configuration could set"
                        .formatted(NAME, functions));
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
