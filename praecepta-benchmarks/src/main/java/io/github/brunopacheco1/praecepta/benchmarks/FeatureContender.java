/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.benchmarks;

import java.util.Map;

import org.camunda.dmn.DmnEngine;
import org.camunda.dmn.parser.ParsedDmn;
import org.kie.dmn.api.core.DMNModel;
import org.kie.dmn.api.core.DMNRuntime;

import io.github.brunopacheco1.praecepta.engine.DecisionGraph;

/**
 * A decision engine that evaluates the decision of a {@link FeatureModel}. Every engine reads the same DMN document and
 * gets the same input data.
 */
public sealed interface FeatureContender permits FeatureContender.Praecepta, FeatureContender.Camunda, FeatureContender.Drools {

    /** The value of the model's decision, as the engine returns it. */
    Object evaluate(Map<String, Object> inputData);

    static FeatureContender create(String engine, FeatureModel model) {
        var dmn = DmnEngines.resource(model.resource());
        return switch (engine) {
            case "praecepta" -> new Praecepta(dmn, model.decision());
            case "camunda" -> new Camunda(dmn, model.decision());
            case "drools" -> new Drools(dmn, model.id() + ".dmn", model.decision());
            default -> throw new IllegalArgumentException("Unknown engine: " + engine);
        };
    }

    /** Praecepta through its public API. */
    final class Praecepta implements FeatureContender {
        private final DecisionGraph graph;
        private final String decision;

        Praecepta(String dmn, String decision) {
            graph = DmnEngines.praecepta(dmn);
            this.decision = decision;
        }

        @Override
        public Object evaluate(Map<String, Object> inputData) {
            return graph.evaluate(decision, inputData);
        }
    }

    /** Camunda 8's DMN engine (dmn-scala with feel-scala). */
    final class Camunda implements FeatureContender {
        private final DmnEngine engine;
        private final ParsedDmn dmn;
        private final String decision;

        Camunda(String document, String decision) {
            engine = new DmnEngine.Builder().build();
            dmn = DmnEngines.camunda(engine, document);
            this.decision = decision;
        }

        @Override
        public Object evaluate(Map<String, Object> inputData) {
            var result = engine.evalByName(dmn, decision, inputData);
            if (result.isLeft()) {
                throw new IllegalStateException("Camunda failed to evaluate " + inputData + ": " + result.swap().toOption().get());
            }
            return result.toOption().get().value();
        }
    }

    /** Drools (Apache KIE) DMN, with defaults. */
    final class Drools implements FeatureContender {
        private final DMNRuntime runtime;
        private final DMNModel model;
        private final String decision;

        Drools(String dmn, String sourcePath, String decision) {
            var drools = DmnEngines.Drools.read(dmn, sourcePath);
            runtime = drools.runtime();
            model = drools.model();
            this.decision = decision;
        }

        @Override
        public Object evaluate(Map<String, Object> inputData) {
            var context = runtime.newContext();
            inputData.forEach(context::set);
            return runtime.evaluateByName(model, context, decision).getDecisionResultByName(decision).getResult();
        }
    }
}
