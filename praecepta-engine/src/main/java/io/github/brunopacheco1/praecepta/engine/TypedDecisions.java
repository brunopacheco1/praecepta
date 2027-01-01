/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import java.util.List;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;

import org.jspecify.annotations.Nullable;

/**
 * The typed decisions of one file a build plugin compiled, found with {@link ServiceLoader}: the plugins generate an
 * implementation for each table or decision model ({@code DiscountDecisions}) and list them in
 * {@code META-INF/services/io.github.brunopacheco1.praecepta.engine.TypedDecisions}, so that the framework integrations
 * find every compiled decision without scanning the class path, on the JVM and in a native image.
 */
public interface TypedDecisions {

    /** The file's compiled decisions. */
    List<TypedDecision<?, ?>> decisions();

    /**
     * Every typed decision the class loader's providers list, in the order they are found.
     *
     * @param classLoader the class loader to look in; null for the system class loader, as {@link ServiceLoader#load}
     *                    takes it
     * @throws IllegalStateException if two have the same name, or a provider cannot be loaded (a class the services
     *                               file names is gone: rebuild the project from clean)
     */
    static List<TypedDecision<?, ?>> load(@Nullable ClassLoader classLoader) {
        try {
            return Collected.of(ServiceLoader.load(TypedDecisions.class, classLoader));
        } catch (ServiceConfigurationError e) {
            throw new IllegalStateException("Cannot load the typed decisions the build plugins generated: " + e.getMessage()
                    + "; rebuild the project from clean", e);
        }
    }
}
