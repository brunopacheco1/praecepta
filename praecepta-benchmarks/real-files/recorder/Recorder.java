/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.recorder;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.temporal.Temporal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

import org.camunda.bpm.dmn.engine.DmnDecision;
import org.camunda.bpm.dmn.engine.DmnDecisionTableResult;
import org.camunda.bpm.dmn.engine.DmnEngine;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Evaluates a decision table on Camunda for HMCTS's tests, which {@code record-hmcts.sh} makes call it, and writes the
 * input and the result, one evaluation per line of JSON, for {@code CourtRecordings} to give Praecepta the same input.
 */
public final class Recorder {

    /** The entry that names a value's class, where JSON has no such value. */
    private static final String CLASS = "$class";

    private static final ObjectMapper JSON = new ObjectMapper();
    private static Writer out;

    private Recorder() {
    }

    public static DmnDecisionTableResult evaluate(DmnEngine engine, DmnDecision decision, Map<String, Object> variables) {
        var line = new LinkedHashMap<String, Object>();
        line.put("decision", decision.getKey());
        // before the evaluation: a test may change its map afterwards
        line.put("input", json(new LinkedHashMap<>(variables)));
        try {
            var result = engine.evaluateDecisionTable(decision, variables);
            line.put("result", json(result.getResultList()));
            return result;
        } catch (RuntimeException e) {
            line.put("error", String.valueOf(e.getMessage()));
            throw e;
        } finally {
            write(line);
        }
    }

    private static Object json(Object value) {
        return switch (value) {
            case null -> null;
            case String text -> text;
            case Boolean bool -> bool;
            case Map<?, ?> map -> {
                var entries = new LinkedHashMap<String, Object>();
                map.forEach((name, entry) -> entries.put(String.valueOf(name), json(entry)));
                yield entries;
            }
            case Collection<?> collection -> {
                var elements = new ArrayList<Object>();
                collection.forEach(element -> elements.add(json(element)));
                yield elements;
            }
            case Number number -> typed("number", number);
            case Temporal temporal -> typed(temporal.getClass().getSimpleName(), temporal);
            default -> typed(value.getClass().getName(), value);
        };
    }

    private static Map<String, Object> typed(String type, Object value) {
        var typed = new LinkedHashMap<String, Object>();
        typed.put(CLASS, type);
        typed.put("text", value.toString());
        return typed;
    }

    private static synchronized void write(Map<String, Object> line) {
        try {
            if (out == null) {
                out = Files.newBufferedWriter(Path.of(System.getProperty("recording")), StandardCharsets.UTF_8);
            }
            out.write(JSON.writeValueAsString(line));
            out.write('\n');
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
