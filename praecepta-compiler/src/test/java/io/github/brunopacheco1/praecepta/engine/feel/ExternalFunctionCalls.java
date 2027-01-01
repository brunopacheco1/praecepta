/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.util.Objects;

/** Calls a function on a list as the engine does, by what a model writes: the lookup is the engine's alone, hence this package. */
public final class ExternalFunctionCalls {

    private ExternalFunctionCalls() {
    }

    public static Object call(ExternalFunctions functions, String className, String methodSignature, Object... arguments) throws Exception {
        return Objects.requireNonNull(functions.find(className, methodSignature), "the function is not on the list").call().invoke(arguments);
    }
}
