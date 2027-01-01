/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.micronaut5;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.integration.DecisionsException;
import io.github.brunopacheco1.praecepta.integration.DecisionsLoader;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.BeanContext;
import io.micronaut.context.env.Environment;
import io.micronaut.context.env.MapPropertySource;
import io.micronaut.context.env.PropertySource;
import io.micronaut.context.env.PropertySourceLoader;
import io.micronaut.context.env.PropertySourcePropertyResolver;
import io.micronaut.context.exceptions.NonUniqueBeanException;
import io.micronaut.core.order.OrderUtil;
import io.micronaut.core.type.Argument;

/**
 * The Java functions that models may call: {@code praecepta.external-functions} is the list, and the application's bean of
 * type {@link ExternalFunctions} has the calls. {@link DecisionsLoader} compares them; this class finds the bean, and the
 * places that set the setting.
 *
 * <p>Micronaut puts a list together from the entries of every source that sets one by its index, so a source cannot make the
 * list shorter, and a library's file could add to it. Here the whole list comes from the one source that counts most.
 */
final class ApplicationFunctions {

    /** The setting, as messages name it. */
    private static final String SETTING = PraeceptaConfiguration.PREFIX + ".external-functions";

    /** The letters of the setting: its name in any of the ways to write it, in a file, in code or as an environment variable. */
    private static final String LETTERS = letters(SETTING);

    /** A source that sets the setting, and how the log names it: a file of the class path by its URL. */
    private record Place(PropertySource source, int order, String name, boolean file) {
    }

    private ApplicationFunctions() {
    }

    /** Gives the loader the setting, where it comes from, and the bean, which is asked for only if the setting has entries. */
    static DecisionsLoader configure(DecisionsLoader loader, List<String> setting, BeanContext context) {
        if (!(context instanceof ApplicationContext application)) {
            return loader.externalFunctions(setting, () -> find(context));
        }
        var environment = application.getEnvironment();
        var places = places(environment);
        if (places.isEmpty()) {
            return loader.externalFunctions(setting, () -> find(context));
        }
        var last = places.getLast();
        var placeholders = environment.getPlaceholderResolver();
        var list = read(last.source(), text -> text instanceof String value ? placeholders.resolveRequiredPlaceholdersObject(value) : text);
        return loader.externalFunctions(list.orElseThrow(), () -> find(context))
                .externalFunctionsSetIn(names(places, true), names(places, false)).externalFunctionsTakenFrom(last.name(), () -> null);
    }

    private static List<String> names(List<Place> places, boolean files) {
        return places.stream().filter(place -> place.file() == files).map(Place::name).distinct().toList();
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
     * The places that set the setting, the one that counts last. Micronaut reads a file of each format, and one for each active
     * environment, from whatever jar has it. It keeps one source for the files of one name, so each format is read again here.
     */
    private static List<Place> places(Environment environment) {
        var places = new ArrayList<Place>();
        var sources = new ArrayList<>(environment.getPropertySources());
        OrderUtil.sort(sources);
        for (var source : sources) {
            var own = keys(source);
            boolean isFile = false;
            for (var loader : environment.getPropertySourceLoaders()) {
                var file = loader.load(source.getName(), environment).filter(ApplicationFunctions::sets).orElse(null);
                var url = file == null ? Optional.<String>empty() : url(source.getName(), loader, environment);
                if (url.isPresent()) {
                    boolean same = keys(file).equals(own);
                    isFile |= same;
                    places.add(new Place(file, same ? source.getOrder() : file.getOrder(), url.get(), true));
                }
            }
            if (!isFile && sets(source)) {
                places.add(new Place(source, source.getOrder(), source.getName(), false));
            } else if (!isFile && !own.isEmpty()) {
                PraeceptaFactory.LOG.warn("Micronaut does not read {} (set in {}) as {}. Write {}, or PRAECEPTA_EXTERNAL_FUNCTIONS for an "
                        + "environment variable", String.join(", ", own.keySet()), source.getName(), SETTING, SETTING);
            }
        }
        places.sort(Comparator.comparingInt(Place::order));
        return places;
    }

    /** The URL of the class path's file that a loader reads for a name. */
    private static Optional<String> url(String name, PropertySourceLoader loader, Environment environment) {
        return loader.getExtensions().stream().map(extension -> environment.getResource(name + "." + extension)).flatMap(Optional::stream)
                .findFirst().map(Object::toString);
    }

    private static boolean sets(PropertySource source) {
        return read(source, value -> value == null ? null : "").isPresent();
    }

    /**
     * The list that one source sets, as Micronaut reads it from that source alone, empty for a key without a value, as a YAML
     * file has one whose entries were all removed; nothing if the source does not set it.
     */
    private static Optional<List<String>> read(PropertySource source, UnaryOperator<Object> value) {
        var keys = keys(source);
        if (keys.isEmpty()) {
            return Optional.empty();
        }
        keys.replaceAll((key, given) -> given instanceof List<?> list ? list.stream().map(value::apply).toList() : value.apply(given));
        var alone = new PropertySourcePropertyResolver(new MapPropertySource(source.getName(), keys) {
            @Override
            public PropertyConvention getConvention() {
                return source.getConvention();
            }
        });
        var list = alone.getProperty(SETTING, Argument.listOf(String.class));
        return list.isEmpty() && alone.containsProperty(SETTING) ? Optional.of(List.of()) : list;
    }

    /** What a source has under keys with the letters of the setting. */
    private static Map<String, Object> keys(PropertySource source) {
        var keys = new HashMap<String, Object>();
        for (var key : source) {
            if (letters(key).equals(LETTERS)) {
                keys.put(key, source.get(key));
            }
        }
        return keys;
    }

    /** A key without what separates its words, its case and the index of an entry. */
    private static String letters(String key) {
        return key.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
    }
}
