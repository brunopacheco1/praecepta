/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4;

import java.util.List;
import java.util.Map;

import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.integration.Decisions;
import io.quarkus.arc.SyntheticCreationalContext;

/**
 * Builds the application's decisions where {@code quarkus.praecepta.external-functions} lists the Java functions that models may
 * call, even none. Called only by the beans that the extension generates, whose bytecode calls the functions listed, and
 * not by applications: it is public because those beans are the application's classes.
 *
 * <p>As with {@link PraeceptaDecisions}, the tables are those the build step validated and wrote into the application. They
 * are read when the application starts, in a native executable too.
 */
public final class DecisionsWithFunctions {

    private DecisionsWithFunctions() {
    }

    /**
     * Reads the validated tables and builds their engines.
     *
     * @param locations where each table came from, for reports ({@code Decision.location()})
     * @param resources the class path resource holding each table's DMN, in the same order
     * @param functions the functions listed: only these can run
     * @return the application's decisions
     * @throws io.github.brunopacheco1.praecepta.integration.DecisionsException if a table cannot be read back, which the
     *                                                                          build step rules out
     */
    public static Decisions load(List<String> locations, List<String> resources, ExternalFunctions functions) {
        return PraeceptaDecisions.load(locations, resources, functions);
    }

    /**
     * The engine of one decision, for its bean.
     *
     * @param context the bean's, which has the application's {@link Decisions}
     * @param name    the decision's name
     */
    public static PraeceptaEngine<Map<String, String>, Map<String, String>> engine(SyntheticCreationalContext<?> context, String name) {
        return context.getInjectedReference(Decisions.class).engine(name);
    }
}
