/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.micronaut5;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Primary;
import io.micronaut.context.annotation.Replaces;
import io.micronaut.context.annotation.Requires;
import jakarta.inject.Singleton;

/**
 * Beans of type {@link ExternalFunctions}, as an application declares one or a library brings one, compiled by Micronaut's
 * processor and found in any jar. {@code test.functions} says which are there.
 */
@Factory
class FunctionsFactory {

    static ExternalFunctions adding(int amount) {
        return ExternalFunctions.builder()
                .add(PraeceptaFunctions.MAX, arguments -> amount + Math.max((double) arguments[0], (double) arguments[1])).build();
    }

    @Singleton
    @Requires(property = "test.functions", pattern = "one|two|primary|replaced")
    ExternalFunctions externalFunctions() {
        return PraeceptaFunctions.functions();
    }

    @Singleton
    @Requires(property = "test.functions", value = "never")
    ExternalFunctions neverAsked() {
        throw new IllegalStateException("the bean is not asked for");
    }

    @Singleton
    @Requires(property = "test.functions", value = "two")
    ExternalFunctions another() {
        return adding(1);
    }

    @Singleton
    @Primary
    @Requires(property = "test.functions", value = "primary")
    ExternalFunctions primary() {
        return adding(1000);
    }

    /** What a test does to replace the functions. */
    @Factory
    static class Replacing {

        @Singleton
        @Replaces(bean = ExternalFunctions.class, factory = FunctionsFactory.class)
        @Requires(property = "test.functions", value = "replaced")
        ExternalFunctions replaced() {
            return adding(2000);
        }
    }
}
