/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * Praecepta: DMN decision tables with strict hit policies, bitset matching and build-time
 * validation, and the decision requirement graphs around them. Needs nothing beyond the JDK at runtime; {@code java.xml}
 * reads DMN files. The API is annotated with JSpecify's nullness annotations: a type is non-null unless
 * marked {@code @Nullable}.
 */
@SuppressWarnings("module") // the trailing digit comes from the groupId, io.github.brunopacheco1
module io.github.brunopacheco1.praecepta.engine {
    requires java.xml;
    // JSpecify's nullness annotations (#104), read from the class files by Kotlin and nullness checkers: needed to
    // compile the engine, not to run it; transitive, so a module reading the engine reads them when they are present
    requires static transitive org.jspecify;

    exports io.github.brunopacheco1.praecepta.engine;
    exports io.github.brunopacheco1.praecepta.engine.beans;
    exports io.github.brunopacheco1.praecepta.engine.dmn;
    exports io.github.brunopacheco1.praecepta.engine.exceptions;
    exports io.github.brunopacheco1.praecepta.engine.feel;

    // the typed decisions the build plugins generate, which the framework integrations find (#191)
    uses io.github.brunopacheco1.praecepta.engine.TypedDecisions;
}
