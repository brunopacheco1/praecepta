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
 * Names are the Java ones, with a trailing underscore for Kotlin's hard keywords too ({@link KotlinNames#member}).
 */
final class KotlinGenerator implements Generator {

    static final KotlinGenerator INSTANCE = new KotlinGenerator();

    /** Kotlin's bottom type, which no generated class may shadow ({@link #checkClassName}). */
    private static final String NOTHING = "Nothing";

    private KotlinGenerator() {
    }

    @Override
    public Language language() {
        return Language.KOTLIN;
    }

    @Override
    public String member(String text) {
        return KotlinNames.member(text);
    }

    @Override
    public Set<String> reservedTypeNames() {
        return Set.of("Companion");
    }

    @Override
    public Map<String, String> table(TableModel table, CompilerOptions options) {
        checkClassName(table.className(), "Table '" + table.table().name() + "'");
        return new KotlinSourceGenerator(options, table).generate();
    }

    @Override
    public Map<String, String> graph(GraphModel graph, CompilerOptions options) {
        graph.decisions().forEach(decision -> checkClassName(decision.className(),
                "Decision model '%s': decision '%s'".formatted(graph.modelName(), decision.name())));
        return new KotlinGraphSourceGenerator(options, graph).generate();
    }

    /**
     * Fails for a class named {@code Nothing}, which would shadow Kotlin's {@code kotlin.Nothing} in all the code of its
     * package, where fully qualifying the generated code's own types cannot help: a function the project declares to return
     * {@code Nothing} would still compile, but its callers would no longer know that it never returns. Every other type
     * the generated code names is fully qualified, so another class of the same name ({@code String}, {@code Any}) only
     * shadows it for the project's own code, which the compiler then reports.
     *
     * @param owner the table or decision that names the class, as messages give it
     */
    private static void checkClassName(String className, String owner) {
        if (className.equals(NOTHING)) {
            throw new IllegalArgumentException(("%s generates the Kotlin class %s, which would shadow kotlin.Nothing, the type of an "
                    + "expression that never completes, in all the code of its package; rename it").formatted(owner, className));
        }
    }
}
