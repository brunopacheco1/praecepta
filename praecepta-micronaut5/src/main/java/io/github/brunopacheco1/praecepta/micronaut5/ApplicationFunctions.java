/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.micronaut5;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.integration.DecisionsException;
import io.github.brunopacheco1.praecepta.integration.DecisionsLoader;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.BeanContext;
import io.micronaut.context.env.Environment;
import io.micronaut.context.exceptions.NonUniqueBeanException;
import io.micronaut.core.naming.conventions.StringConvention;

/**
 * The Java functions that models may call: {@code praecepta.external-functions} is the list, as Micronaut gives it, and the
 * application's bean of type {@link ExternalFunctions} has the calls. {@link DecisionsLoader} compares them.
 *
 * <p>Micronaut takes a list written whole from the one place that it gives precedence, but puts entries written by index
 * together from all places, so none could make the list shorter. So entries by index stop the startup.
 */
final class ApplicationFunctions {

    /** The setting, as messages name it. */
    private static final String SETTING = PraeceptaConfiguration.PREFIX + ".external-functions";

    /** The letters of the setting: its name in any of the ways to write it, in a file, in code or as an environment variable. */
    private static final String LETTERS = letters(SETTING);

    private ApplicationFunctions() {
    }

    /** Gives the loader the setting and the bean, which is asked for only if the setting has entries. */
    static DecisionsLoader configure(DecisionsLoader loader, List<String> setting, BeanContext context) {
        if (!(context instanceof ApplicationContext application)) {
            return loader.externalFunctions(setting, () -> find(context));
        }
        var environment = application.getEnvironment();
        // nothing for a key without a value, as a YAML file has one whose entries were all removed: that is an empty list
        var list = setting == null && environment.containsProperty(SETTING) ? List.<String>of() : setting;
        var keys = keys(environment, list != null);
        var byIndex = keys.stream().filter(key -> !Character.isLetter(key.charAt(key.length() - 1))).map(ApplicationFunctions::asWritten).toList();
        if (!byIndex.isEmpty()) {
            return loader.declared(List.of(), List.of(("%s is set by index, in %s. Micronaut puts such entries together from all places, so no "
                    + "place could shorten the list. Write it whole: as one text, %s=java.lang.Math.max(double,double),"
                    + "java.lang.Math.min(double,double), as a list in YAML, or as one text in the environment variable "
                    + "PRAECEPTA_EXTERNAL_FUNCTIONS").formatted(SETTING, String.join(", ", byIndex), SETTING)));
        }
        keys.stream().filter(key -> key.contains("externalfunctions") || key.contains("EXTERNALFUNCTIONS")).forEach(key ->
                PraeceptaFactory.LOG.warn("Micronaut does not read {} as {}. Write {}, or PRAECEPTA_EXTERNAL_FUNCTIONS for an environment variable",
                        key, SETTING, SETTING));
        return loader.externalFunctions(list, () -> find(context));
    }

    /** The application's bean, or null if it has none. */
    private static ExternalFunctions find(BeanContext context) {
        try {
            return context.findBean(ExternalFunctions.class).orElse(null);
        } catch (NonUniqueBeanException e) {
            throw new DecisionsException(List.of(("%s needs one bean of type ExternalFunctions, and there are more: %s. Declare one that adds "
                    + "the others' functions with ExternalFunctions.builder().addAll, or make one @Primary").formatted(SETTING, e.getMessage())));
        }
    }

    /**
     * The keys that are the setting's in some spelling, an entry's index included. Micronaut does not show every source, such
     * as one of two files of one name, but gives the keys of all of them as they are written, except for environment variables,
     * whose source it shows. It resolves the values with them, so they are asked for only where there is a list.
     */
    private static Set<String> keys(Environment environment, boolean isSet) {
        var keys = new TreeSet<String>();
        environment.getPropertySources().forEach(source -> source.forEach(keys::add));
        if (isSet) {
            environment.getProperties(PraeceptaConfiguration.PREFIX, StringConvention.RAW).keySet()
                    .forEach(key -> keys.add(PraeceptaConfiguration.PREFIX + "." + key));
        }
        keys.removeIf(key -> !letters(key).equals(LETTERS));
        return keys;
    }

    /** A key without what separates its words, its case and the index of an entry. */
    private static String letters(String key) {
        return key.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
    }

    /** An environment variable as it is set: Micronaut may write the {@code _0} at its end as {@code [0]}. */
    private static String asWritten(String key) {
        return key.contains(".") ? key : key.replaceAll("\\[(\\d+)]", "_$1");
    }
}
