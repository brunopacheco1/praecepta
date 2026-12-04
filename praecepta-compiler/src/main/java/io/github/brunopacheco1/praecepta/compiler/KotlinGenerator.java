/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.util.Map;
import java.util.Set;

/**
 * Kotlin sources: data classes, enum classes and objects ({@link KotlinSourceGenerator}, {@link KotlinGraphSourceGenerator}).
 * Names are the Java ones, with a trailing underscore for Kotlin's hard keywords too ({@link JavaNames#kotlinMember}).
 */
final class KotlinGenerator implements Generator {

    static final KotlinGenerator INSTANCE = new KotlinGenerator();

    private KotlinGenerator() {
    }

    @Override
    public String member(String text) {
        return JavaNames.kotlinMember(text);
    }

    @Override
    public Set<String> reservedTypeNames() {
        return Set.of("Companion");
    }

    @Override
    public Map<String, String> table(TableModel table, CompilerOptions options) {
        return new KotlinSourceGenerator(options, table).generate();
    }

    @Override
    public Map<String, String> graph(GraphModel graph, CompilerOptions options) {
        return new KotlinGraphSourceGenerator(options, graph).generate();
    }
}
