/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.micronaut5;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;

/** As the Maven and Gradle plugins write it, from a list of two functions. */
public final class PraeceptaFunctions {

    static final String MAX = "java.lang.Math.max(double,double)";
    static final String MIN = "java.lang.Math.min(double,double)";

    private static final ExternalFunctions FUNCTIONS = ExternalFunctions.builder()
            .add(MAX, arguments -> Math.max((double) arguments[0], (double) arguments[1]))
            .add(MIN, arguments -> Math.min((double) arguments[0], (double) arguments[1]))
            .build();

    private PraeceptaFunctions() {
    }

    public static ExternalFunctions functions() {
        return FUNCTIONS;
    }
}
