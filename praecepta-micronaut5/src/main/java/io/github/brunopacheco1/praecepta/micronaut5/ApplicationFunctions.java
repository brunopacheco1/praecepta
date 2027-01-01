/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.micronaut5;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctionName;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.integration.DecisionsException;
import io.github.brunopacheco1.praecepta.integration.DecisionsLoader;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.BeanContext;
import io.micronaut.context.env.Environment;
import io.micronaut.context.env.MapPropertySource;
import io.micronaut.context.env.PropertySource;
import io.micronaut.context.env.PropertySourcePropertyResolver;
import io.micronaut.context.exceptions.NonUniqueBeanException;
import io.micronaut.core.io.ResourceLoader;
import io.micronaut.core.io.file.DefaultFileSystemResourceLoader;
import io.micronaut.core.order.OrderUtil;
import io.micronaut.core.type.Argument;

/**
 * The Java functions that models may call: {@code praecepta.external-functions} is the list, and the application's bean of
 * type {@link ExternalFunctions} has the calls. {@link DecisionsLoader} compares them; this class finds the bean, and the
 * places that set the setting.
 *
 * <p>Micronaut puts a list together from the entries of every source that sets one by its index, so a source cannot make the
 * list shorter, and a library's file could add to it. So of Micronaut's list only the functions count that the nearest place
 * has too: the source of highest precedence that sets the list.
 */
final class ApplicationFunctions {

    /** The setting, as messages name it. */
    private static final String SETTING = PraeceptaConfiguration.PREFIX + ".external-functions";

    /** The letters of the setting: its name in any of the ways to write it, in a file, in code or as an environment variable. */
    private static final String LETTERS = letters(SETTING);

    /** A source that sets the setting, and how the log names it: a file by its URL. */
    private record Place(String name, PropertySource source) {
    }

    private ApplicationFunctions() {
    }

    /** Gives the loader the setting, where it comes from, and the bean, which is asked for only if the setting has entries. */
    static DecisionsLoader configure(DecisionsLoader loader, List<String> setting, BeanContext context) {
        var list = context instanceof ApplicationContext application ? list(loader, setting, application.getEnvironment()) : setting;
        return loader.externalFunctions(list, () -> find(context));
    }

    /** The list, which is null where the setting is not set. Tells the loader where it is set. */
    private static List<String> list(DecisionsLoader loader, List<String> setting, Environment environment) {
        var sources = new ArrayList<>(environment.getPropertySources());
        OrderUtil.sort(sources);
        sources.forEach(ApplicationFunctions::warnOfOtherKeys);
        if (!environment.containsProperty(SETTING)) {
            return setting;
        }
        var merged = Objects.requireNonNullElse(setting, List.<String>of()); // null for a key without a value, as in a YAML file
        var classPathFiles = new ArrayList<String>();
        var places = places(sources, environment, classPathFiles);
        if (places.isEmpty()) {
            return merged;
        }
        var nearest = places.getLast();
        loader.externalFunctionsTakenFrom(nearest.name(), () -> null).externalFunctionsSetIn(classPathFiles,
                places.stream().map(Place::name).filter(name -> !classPathFiles.contains(name)).toList());
        var placeholders = environment.getPlaceholderResolver();
        return common(merged, read(nearest.source(), value -> value instanceof String text
                ? placeholders.resolveRequiredPlaceholdersObject(text) : value).orElseThrow(), nearest.name());
    }

    /** The functions of Micronaut's list that the nearest place has too. */
    private static List<String> common(List<String> merged, List<String> nearest, String place) {
        var checked = nearest;
        try {
            var own = ExternalFunctionName.parseAll(nearest);
            checked = merged;
            var all = ExternalFunctionName.parseAll(merged);
            var leftOut = Stream.concat(all.stream(), own.stream()).distinct().filter(name -> !all.contains(name) || !own.contains(name))
                    .map(ExternalFunctionName::toString).collect(Collectors.joining(", "));
            if (!leftOut.isEmpty()) {
                PraeceptaFactory.LOG.info("Models may not call {}: a function must be in the list that Micronaut puts together from all places that "
                        + "set {}, and in that of {}, the nearest of them", leftOut, SETTING, place);
            }
            return all.stream().filter(own::contains).map(ExternalFunctionName::toString).toList();
        } catch (IllegalArgumentException e) {
            return checked; // the loader says what is wrong with it
        }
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
     * The places that set the setting, the nearest last, adding the files of the class path that set it to {@code classPathFiles}.
     * Micronaut shows one source for the files of one name, the last it read. If that one does not set the list, another may,
     * and may have shortened it by index, which Micronaut's own list does not tell. So those files are read again.
     */
    private static List<Place> places(List<PropertySource> sources, Environment environment, List<String> classPathFiles) {
        var names = Stream.concat(Stream.of(Environment.DEFAULT_NAME),
                environment.getActiveNames().stream().map(name -> Environment.DEFAULT_NAME + "-" + name)).toList();
        var places = new ArrayList<Place>();
        for (var source : sources) {
            var ofName = new ArrayList<Place>();
            if (names.contains(source.getName())) {
                ofName.addAll(files(source.getName(), new DefaultFileSystemResourceLoader("config"), environment));
                var files = files(source.getName(), environment, environment);
                files.forEach(file -> classPathFiles.add(file.name()));
                ofName.addAll(files);
            }
            if (sets(source)) {
                ofName.removeIf(file -> !keys(file.source()).equals(keys(source)));
                ofName.addFirst(new Place(source.getName(), source));
            }
            if (!ofName.isEmpty()) {
                places.add(ofName.getLast());
            }
        }
        return places;
    }

    /** The files of a name that set the setting, in the order in which Micronaut reads them, but for those that cannot be read. */
    private static List<Place> files(String name, ResourceLoader resources, Environment environment) {
        var files = new ArrayList<Place>();
        for (var loader : environment.getPropertySourceLoaders()) {
            try {
                loader.load(name, resources).filter(ApplicationFunctions::sets).ifPresent(file -> loader.getExtensions().stream()
                        .map(extension -> resources.getResource(name + "." + extension)).flatMap(Optional::stream).findFirst().map(Object::toString)
                        .ifPresent(url -> files.add(new Place(url, file))));
            } catch (RuntimeException e) {
                PraeceptaFactory.LOG.debug("Cannot read {}", name, e); // nor does Micronaut, or it would not have started
            }
        }
        return files;
    }

    private static void warnOfOtherKeys(PropertySource source) {
        var keys = keys(source).keySet();
        if (!keys.isEmpty() && !sets(source)) {
            PraeceptaFactory.LOG.warn("Micronaut does not read {} (set in {}) as {}. Write {}, or PRAECEPTA_EXTERNAL_FUNCTIONS for an "
                    + "environment variable", String.join(", ", keys), source.getName(), SETTING, SETTING);
        }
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
