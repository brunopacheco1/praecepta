/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * Converts a DMN file written for Camunda 7 into DMN that Praecepta reads and that gives Camunda 7's results, and lists
 * what it changed. A tool for moving files, not needed at runtime. The API is annotated with JSpecify's nullness
 * annotations: a type is non-null unless marked {@code @Nullable}.
 */
@SuppressWarnings("module") // the trailing digits come from the groupId, io.github.brunopacheco1, and from Camunda 7
module io.github.brunopacheco1.praecepta.camunda7 {
    requires java.xml;
    requires io.github.brunopacheco1.praecepta.engine;
    // JSpecify's nullness annotations (#104), as in the engine: needed to compile, not to run
    requires static transitive org.jspecify;

    exports io.github.brunopacheco1.praecepta.camunda7;
}
