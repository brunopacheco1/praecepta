/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.util.List;

import io.github.brunopacheco1.praecepta.quarkus4.deployment.ExternalFunctionMethods.Found;
import io.quarkus.builder.item.SimpleBuildItem;

/** The Java functions that models may call, with their methods; there is none without a list, and one without functions for an empty list. */
final class ExternalFunctionsBuildItem extends SimpleBuildItem {

    private final List<Found> functions;

    ExternalFunctionsBuildItem(List<Found> functions) {
        this.functions = List.copyOf(functions);
    }

    List<Found> functions() {
        return functions;
    }
}
