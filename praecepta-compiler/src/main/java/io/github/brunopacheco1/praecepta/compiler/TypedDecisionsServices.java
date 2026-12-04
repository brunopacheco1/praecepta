/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashSet;

/**
 * The services file that lists the providers of the typed decisions a build compiled
 * ({@code META-INF/services/io.github.brunopacheco1.praecepta.engine.TypedDecisions}), where the framework integrations
 * find them with {@link java.util.ServiceLoader} (#191).
 */
public final class TypedDecisionsServices {

    /** The services file, relative to a resource root. */
    public static final String PATH = "META-INF/services/" + TypedSources.TYPED_DECISIONS;

    private TypedDecisionsServices() {
    }

    /**
     * Writes the services file under {@code resourceRoot}: the providers of {@code compiled}, after those it listed
     * already whose generated source is still under {@code sourceRoot}, as another execution of the plugin into the same
     * directories wrote them. A provider whose source is gone is left out, so the file never names a missing class.
     *
     * @return the file written
     */
    public static Path write(Path resourceRoot, Path sourceRoot, Collection<CompiledTable> compiled) throws IOException {
        var file = resourceRoot.resolve(PATH);
        var providers = new LinkedHashSet<String>();
        if (Files.isRegularFile(file)) {
            for (var line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                var provider = line.strip();
                if (!provider.isEmpty() && !provider.startsWith("#") && hasSource(sourceRoot, provider)) {
                    providers.add(provider);
                }
            }
        }
        compiled.forEach(table -> providers.add(table.providerClass()));
        Files.createDirectories(file.getParent());
        Files.writeString(file, String.join("\n", providers) + "\n", StandardCharsets.UTF_8);
        return file;
    }

    /** Whether the generated source of a provider, in any {@link Language}, is under {@code sourceRoot}. */
    private static boolean hasSource(Path sourceRoot, String provider) {
        var path = provider.replace('.', '/') + ".";
        for (var language : Language.values()) {
            if (Files.isRegularFile(sourceRoot.resolve(path + language.extension()))) {
                return true;
            }
        }
        return false;
    }
}
