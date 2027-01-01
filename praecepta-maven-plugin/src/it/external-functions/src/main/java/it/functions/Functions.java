/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package it.functions;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;

import it.rules.PraeceptaFunctions;

/** What an application gives to the models it loads when it runs, as a bean does in a framework. */
public final class Functions {

    private Functions() {
    }

    public static ExternalFunctions functions() {
        return PraeceptaFunctions.functions();
    }
}
