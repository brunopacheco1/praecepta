/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.util.Map;
import java.util.Set;

/** Java sources: records, enums and final classes of static methods ({@link SourceGenerator}, {@link GraphSourceGenerator}). */
final class JavaGenerator implements Generator {

    static final JavaGenerator INSTANCE = new JavaGenerator();

    private JavaGenerator() {
    }

    @Override
    public Language language() {
        return Language.JAVA;
    }

    @Override
    public String member(String text) {
        return JavaNames.member(text);
    }

    @Override
    public Set<String> reservedTypeNames() {
        return Set.of();
    }

    @Override
    public Map<String, String> table(TableModel table, CompilerOptions options) {
        return new SourceGenerator(options, table).generate();
    }

    @Override
    public Map<String, String> graph(GraphModel graph, CompilerOptions options) {
        return new GraphSourceGenerator(options, graph).generate();
    }
}
