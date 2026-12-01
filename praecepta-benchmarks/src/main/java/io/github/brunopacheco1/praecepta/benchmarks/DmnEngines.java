/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.benchmarks;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.camunda.dmn.DmnEngine;
import org.camunda.dmn.parser.ParsedDmn;
import org.kie.dmn.api.core.DMNModel;
import org.kie.dmn.api.core.DMNRuntime;
import org.kie.dmn.core.internal.utils.DMNRuntimeBuilder;
import org.kie.internal.io.ResourceFactory;

import io.github.brunopacheco1.praecepta.engine.DecisionGraph;

/** Reads one DMN document into each engine, the way {@link GraphContender} and {@link FeatureContender} use them. */
final class DmnEngines {

    private DmnEngines() {
    }

    /** A DMN document on the class path. */
    static String resource(String path) {
        try (var stream = DmnEngines.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("No " + path + " on the class path");
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Praecepta through its public API. */
    static DecisionGraph praecepta(String document) {
        return DecisionGraph.read(new ByteArrayInputStream(document.getBytes(StandardCharsets.UTF_8)));
    }

    /** The document parsed by Camunda 8's DMN engine (dmn-scala with feel-scala). */
    static ParsedDmn camunda(DmnEngine engine, String document) {
        var parsed = engine.parse(new ByteArrayInputStream(document.getBytes(StandardCharsets.UTF_8)));
        if (parsed.isLeft()) {
            throw new IllegalStateException("Camunda could not parse the DMN model: " + parsed.swap().toOption().get());
        }
        return parsed.toOption().get();
    }

    /** Drools (Apache KIE) DMN, with defaults, and the model it compiled. */
    record Drools(DMNRuntime runtime, DMNModel model) {

        static Drools read(String document, String sourcePath) {
            var resource = ResourceFactory.newReaderResource(new StringReader(document), "UTF-8");
            resource.setSourcePath(sourcePath);
            var runtime = DMNRuntimeBuilder.fromDefaults()
                    .buildConfiguration()
                    .fromResources(List.of(resource))
                    .getOrElseThrow(cause -> new IllegalStateException("Drools could not compile the DMN model", cause));
            var model = runtime.getModels().getFirst();
            if (model.hasErrors()) {
                throw new IllegalStateException("Drools DMN model has errors: " + model.getMessages());
            }
            return new Drools(runtime, model);
        }
    }

    /** A number as any of the engines returns it. */
    static BigDecimal number(Object value) {
        return switch (value) {
            case null -> null;
            case BigDecimal decimal -> decimal;
            default -> new BigDecimal(value.toString());
        };
    }
}
