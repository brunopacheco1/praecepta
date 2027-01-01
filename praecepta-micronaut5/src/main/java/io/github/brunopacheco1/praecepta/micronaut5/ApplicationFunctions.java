/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.micronaut5;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.StreamSupport;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.integration.DecisionsException;
import io.github.brunopacheco1.praecepta.integration.DecisionsLoader;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.BeanContext;
import io.micronaut.context.env.Environment;
import io.micronaut.context.env.PropertySource;
import io.micronaut.context.env.PropertySourceLoader;
import io.micronaut.context.exceptions.NonUniqueBeanException;

/**
 * The Java functions that models may call: {@code praecepta.external-functions} is the list, and the application's bean of
 * type {@link ExternalFunctions} has the calls. {@link DecisionsLoader} compares them; this class finds the bean, and the
 * places that set the setting.
 */
final class ApplicationFunctions {

    /** The setting, as messages name it. */
    private static final String SETTING = PraeceptaConfiguration.PREFIX + ".external-functions";

    /** The letters of the setting: its name in any of the ways to write it, in a file, in code or as an environment variable. */
    private static final String LETTERS = letters(SETTING);

    private ApplicationFunctions() {
    }

    /** Gives the loader the setting, where it comes from, and the bean, which is asked for only if the setting has entries. */
    static DecisionsLoader configure(DecisionsLoader loader, List<String> setting, BeanContext context) {
        var environment = context instanceof ApplicationContext application ? application.getEnvironment() : null;
        if (environment == null) {
            return loader.externalFunctions(setting, () -> find(context));
        }
        // Micronaut gives nothing for a key of a YAML file whose entries were all removed, which is an empty list
        var emptied = setting == null && environment.getPropertySources().stream().anyMatch(ApplicationFunctions::sets);
        loader.externalFunctions(emptied ? List.of() : setting, () -> find(context));
        if (emptied || setting != null) {
            var files = new LinkedHashSet<String>();
            var elsewhere = new LinkedHashSet<String>();
            places(environment, files, elsewhere);
            loader.externalFunctionsSetIn(files, elsewhere);
        }
        return loader;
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
     * The places that set the setting. Micronaut reads a file of each format, and one for each active environment, from
     * whatever jar has it, and a list may have entries of several. It keeps one source for the files of one name, so each
     * format is read again here.
     */
    private static void places(Environment environment, LinkedHashSet<String> files, LinkedHashSet<String> elsewhere) {
        var names = new LinkedHashSet<String>();
        environment.getPropertySources().forEach(source -> names.add(source.getName()));
        for (var name : names) {
            var found = environment.getPropertySourceLoaders().stream()
                    .map(loader -> file(name, loader, environment)).flatMap(Optional::stream).toList();
            files.addAll(found);
            if (found.isEmpty() && environment.getPropertySources().stream().anyMatch(source -> source.getName().equals(name) && sets(source))) {
                elsewhere.add(name);
            }
        }
    }

    /** The URL of the class path's file that a loader reads for a name, if that file sets the setting. */
    private static Optional<String> file(String name, PropertySourceLoader loader, Environment environment) {
        return loader.load(name, environment).filter(ApplicationFunctions::sets)
                .flatMap(source -> loader.getExtensions().stream().map(extension -> environment.getResource(name + "." + extension))
                        .flatMap(Optional::stream).findFirst())
                .map(Object::toString);
    }

    private static boolean sets(PropertySource source) {
        return StreamSupport.stream(source.spliterator(), false).anyMatch(key -> letters(key).equals(LETTERS));
    }

    /** A key without what separates its words, its case and the index of an entry. */
    private static String letters(String key) {
        return key.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
    }
}
