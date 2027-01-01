/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.util.Collection;
import java.util.List;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctionName;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;

/**
 * The Java functions that models may call (DMN 1.5, 10.3.2.13.3), as a build's configuration lists them in its
 * {@code externalFunctions} setting.
 *
 * <p><b>Only the functions on the list can run.</b> An empty list allows none. There is no wildcard: each entry names
 * one static method with its parameter types, as in {@code java.lang.Math.max(double,double)}. Without the setting
 * there is no list at all, and a model with a Java function is rejected.
 *
 * <p>Reading a list loads no class and checks no method: {@link ExternalFunctionSources} writes the calls in Java, so that
 * the compiler does, and {@link ExternalFunctionCheck} checks that they call the methods listed.
 *
 * @param functions the entries, in their order; one that is there twice counts once
 */
public record ExternalFunctionList(List<ExternalFunctionName> functions) {

    public ExternalFunctionList {
        functions = functions.stream().distinct().toList();
    }

    /**
     * Reads the entries of the setting, as {@link ExternalFunctionName#parseAll} does.
     *
     * @throws IllegalArgumentException if some do not follow the grammar of {@link ExternalFunctionName}, with a line for
     *                                  each of them
     */
    public static ExternalFunctionList of(Collection<String> entries) {
        return new ExternalFunctionList(ExternalFunctionName.parseAll(entries));
    }

    /**
     * The same functions for a build, which checks models against the list but must not run a function: every call
     * throws an {@link IllegalStateException}.
     */
    public ExternalFunctions uncalled() {
        var uncalled = ExternalFunctions.builder();
        for (var function : functions) {
            uncalled.add(function.toString(), arguments -> {
                throw new IllegalStateException("The Java function %s is not called in a build".formatted(function));
            });
        }
        return uncalled.build();
    }
}
