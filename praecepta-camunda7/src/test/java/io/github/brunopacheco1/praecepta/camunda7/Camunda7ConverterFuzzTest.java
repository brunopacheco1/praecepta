/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;

import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;

/** Any file converts or is rejected as the reader rejects it, and the result converts again: a line tells whatever that changes. */
class Camunda7ConverterFuzzTest {

    @FuzzTest(maxDuration = "5m")
    void files_convert_once_or_are_rejected(FuzzedDataProvider data) {
        Camunda7Converter.Conversion conversion;
        try {
            conversion = Camunda7Converter.convert(new ByteArrayInputStream(data.consumeRemainingAsBytes()));
        } catch (InvalidDecisionTableException rejected) {
            return;
        }
        var again = Camunda7Converter.convert(new ByteArrayInputStream(conversion.dmn().getBytes(StandardCharsets.UTF_8)));
        boolean says = again.changes().stream().anyMatch(line -> !line.startsWith("NOT CONVERTED: "));
        if (says == again.dmn().equals(conversion.dmn())) {
            throw new IllegalStateException("converting again says " + again.changes() + " of:\n" + conversion.dmn() + "\nwhich is now:\n"
                    + again.dmn());
        }
    }
}
