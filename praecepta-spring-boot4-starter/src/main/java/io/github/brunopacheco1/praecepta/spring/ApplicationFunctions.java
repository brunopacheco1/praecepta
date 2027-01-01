/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.spring;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.boot.context.properties.source.ConfigurationProperty;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySource;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.context.properties.source.IterableConfigurationPropertySource;
import org.springframework.boot.origin.OriginProvider;
import org.springframework.boot.origin.OriginTrackedResource;
import org.springframework.boot.origin.TextResourceOrigin;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.integration.DecisionsException;
import io.github.brunopacheco1.praecepta.integration.DecisionsLoader;

/**
 * The Java functions that models may call: {@code praecepta.external-functions} is the list, and the application's bean of
 * type {@link ExternalFunctions} has the calls. {@link DecisionsLoader} compares them; this class finds the bean, and the
 * places that set the setting.
 *
 * <p>The decision tables are read while the beans are being registered, before any bean exists, so the bean's {@code @Bean}
 * method must work without one: it is static and takes no parameters.
 */
final class ApplicationFunctions {

    /** The setting, as messages name it. */
    static final String SETTING = PraeceptaProperties.PREFIX + ".external-functions";

    private static final ConfigurationPropertyName NAME = ConfigurationPropertyName.of(SETTING);

    private final ConfigurableListableBeanFactory factory;
    private ExternalFunctions found;

    ApplicationFunctions(ConfigurableListableBeanFactory factory) {
        this.factory = factory;
    }

    /** Gives the loader the setting, where it comes from, and the bean, which is asked for only if the setting has entries. */
    DecisionsLoader configure(DecisionsLoader loader, List<String> setting, Environment environment) {
        loader.externalFunctions(setting, this::find);
        if (setting != null) {
            var files = new LinkedHashSet<String>();
            var elsewhere = new LinkedHashSet<String>();
            for (var source : ConfigurationPropertySources.get(environment)) {
                property(source).ifPresent(property -> classPathFile(property).ifPresentOrElse(files::add,
                        () -> elsewhere.add(String.valueOf(property.getOrigin()))));
            }
            loader.externalFunctionsSetIn(files, elsewhere);
        }
        return loader;
    }

    /**
     * The application's bean, or null if it has none. No other bean is created to find it.
     *
     * @throws DecisionsException if there is more than one, or if its {@code @Bean} method needs other beans
     */
    private ExternalFunctions find() {
        // definitions alone: neither a bean of a scope nor what a factory bean creates is looked into
        var names = Stream.of(factory.getBeanNamesForType(ExternalFunctions.class, true, false)).filter(factory::containsBeanDefinition).toList();
        var primary = names.stream().filter(name -> factory.getMergedBeanDefinition(name).isPrimary()).toList();
        var problems = (primary.isEmpty() ? names : primary).stream().map(name -> problem(name, factory.getMergedBeanDefinition(name)))
                .flatMap(Optional::stream).toList();
        if (!problems.isEmpty()) {
            throw new DecisionsException(problems);
        }
        found = unique();
        return found;
    }

    private ExternalFunctions unique() {
        try {
            return factory.getBeanProvider(ExternalFunctions.class).getIfAvailable();
        } catch (NoUniqueBeanDefinitionException e) {
            throw new DecisionsException(List.of(("%s needs one bean of type ExternalFunctions, and there are %d: %s. Declare one that adds the "
                    + "others' functions with ExternalFunctions.builder().addAll, or make one @Primary")
                    .formatted(SETTING, e.getNumberOfBeansFound(), String.join(", ", e.getBeanNamesFound()))));
        }
    }

    /** Why a bean cannot be created before the others, if it is the bean of a {@code @Bean} method. */
    private static Optional<String> problem(String name, BeanDefinition definition) {
        if (definition.getFactoryMethodName() == null) {
            return Optional.empty(); // an object, or created by a supplier, as in Kotlin's bean DSL
        }
        var method = definition instanceof RootBeanDefinition root ? root.getResolvedFactoryMethod() : null;
        // Spring gives a parameter of a method called this early its raw text, as ${...}; it resolves no overloaded method
        if (definition.getFactoryBeanName() == null && method != null && method.getParameterCount() == 0) {
            return Optional.empty();
        }
        return Optional.of(("%s: the @Bean method of '%s' must be static, take no parameters and have no overload, because the decision tables "
                + "are read before any other bean exists").formatted(SETTING, name));
    }

    /**
     * Checks that the bean the application has now is the one the decisions were loaded with.
     *
     * @throws DecisionsException if it is not
     */
    void checkUnchanged() {
        if (found != null && unique() != found) {
            throw new DecisionsException(List.of(("%s: the bean of type ExternalFunctions was replaced after the decision tables were read, by a "
                    + "test that overrides it or by an auto-configuration. Declare the one to use as a static @Primary @Bean").formatted(SETTING)));
        }
    }

    /** The setting, or an entry of it, in a source of settings. */
    private static Optional<ConfigurationProperty> property(ConfigurationPropertySource source) {
        var names = source instanceof IterableConfigurationPropertySource iterable ? iterable.stream() : Stream.of(NAME);
        return names.filter(name -> NAME.equals(name) || NAME.isAncestorOf(name)).findFirst().map(source::getConfigurationProperty);
    }

    /** The URL of the class path's file that sets a property, if it is set in one. Spring Boot wraps both the origin and its resource. */
    private static Optional<String> classPathFile(ConfigurationProperty property) {
        var origin = property.getOrigin();
        while (origin instanceof OriginProvider provider) {
            origin = provider.getOrigin();
        }
        var resource = origin instanceof TextResourceOrigin text ? text.getResource() : null;
        while (resource instanceof OriginTrackedResource tracked) {
            resource = tracked.getResource();
        }
        if (!(resource instanceof ClassPathResource)) {
            return Optional.empty();
        }
        try {
            return Optional.of(resource.getURL().toString());
        } catch (IOException e) {
            return Optional.empty(); // named as the other places are
        }
    }
}
