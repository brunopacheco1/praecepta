/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.tck;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.brunopacheco1.praecepta.camunda7.Camunda7Converter;
import io.github.brunopacheco1.praecepta.tck.TckRunner.Status;

/**
 * The kit's models put through the converter of Camunda 7's files, although none of them is one: valid DMN keeps its
 * results, but where Camunda 7 would give others, which is what the converter is for.
 */
class Camunda7ConverterTckTest {

    /** The result nodes whose models mean something else to Camunda 7, out of 3,518. */
    private static final List<String> CHANGED_ON_PURPOSE = List.of(
            // its date has a time, and it takes no date for one
            "compliance-level-3/0017-tableTests/0017-tableTests-test-01.xml #003 dateCompare1",
            "compliance-level-3/0017-tableTests/0017-tableTests-test-01.xml #004 dateCompare2",
            // it ignores the default outputs these decisions read
            "compliance-level-3/0020-vacation-days/0020-vacation-days-test-01.xml #001 Total Vacation Days",
            "compliance-level-3/0020-vacation-days/0020-vacation-days-test-01.xml #002 Total Vacation Days",
            "compliance-level-3/0020-vacation-days/0020-vacation-days-test-01.xml #003 Total Vacation Days",
            "compliance-level-3/0020-vacation-days/0020-vacation-days-test-01.xml #004 Total Vacation Days",
            "compliance-level-3/0020-vacation-days/0020-vacation-days-test-01.xml #005 Total Vacation Days",
            // it gives a list or a number as text where the type is string, which DMN converts to a list's one element, or to null,
            // and any value as it is where the type is not one it converts to, which DMN converts to a list or to null
            "compliance-level-3/0021-singleton-list/0021-singleton-list-test-01.xml #001 decision2",
            "compliance-level-3/0021-singleton-list/0021-singleton-list-test-01.xml #001 decision4",
            // it takes an entry that is the name of a boolean for a condition, which holds when that is true; and dates again
            "compliance-level-3/0036-dt-variable-input/0036-dt-variable-input-test-01.xml #_20445ee0-744d-4488-a90e-136701510871 Compare Boolean",
            "compliance-level-3/0036-dt-variable-input/0036-dt-variable-input-test-01.xml #_20445ee0-744d-4488-a90e-136701510871 Compare Date",
            "compliance-level-3/0036-dt-variable-input/0036-dt-variable-input-test-01.xml #_58109f16-2e9b-496e-bfff-5f0adbfa0279 Compare Boolean",
            "compliance-level-3/0036-dt-variable-input/0036-dt-variable-input-test-01.xml #_58109f16-2e9b-496e-bfff-5f0adbfa0279 Compare Date",
            "compliance-level-3/0036-dt-variable-input/0036-dt-variable-input-test-01.xml #_9d09e1a1-d573-42f0-a026-da811bb73eeb Compare Date",
            // types again
            "compliance-level-3/0082-feel-coercion/0082-feel-coercion-test-01.xml #decision_001 decision_001",
            "compliance-level-3/0082-feel-coercion/0082-feel-coercion-test-01.xml #decision_003 decision_003",
            "compliance-level-3/0082-feel-coercion/0082-feel-coercion-test-01.xml #decision_005 decision_005",
            "compliance-level-3/0082-feel-coercion/0082-feel-coercion-test-01.xml #decision_006_a decision_006_a",
            "compliance-level-3/0082-feel-coercion/0082-feel-coercion-test-01.xml #decision_007 decision_007",
            "compliance-level-3/0082-feel-coercion/0082-feel-coercion-test-01.xml #decision_007_a decision_007_a",
            "compliance-level-3/0082-feel-coercion/0082-feel-coercion-test-01.xml #decision_context_03 decision_context_03",
            "compliance-level-3/1157-implicit-conversions/1157-implicit-conversions-test-01.xml #002 From Singleton List",
            "compliance-level-3/1157-implicit-conversions/1157-implicit-conversions-test-01.xml #002_a From Singleton List Error");

    @Test
    void converted_models_keep_the_kits_results(@TempDir Path directory) throws IOException {
        var kit = VendoredKit.root();
        try (var files = Files.walk(kit)) {
            for (var file : files.filter(Files::isRegularFile).toList()) {
                var copy = directory.resolve(kit.relativize(file).toString());
                Files.createDirectories(copy.getParent());
                if (file.toString().endsWith(".dmn")) {
                    try (var dmn = Files.newInputStream(file)) {
                        Files.writeString(copy, Camunda7Converter.convert(dmn).dmn());
                    }
                } else {
                    Files.copy(file, copy);
                }
            }
        }
        var baseline = Baseline.read(Baseline.FILE, false);
        var runner = new TckRunner();
        var lost = new TreeSet<String>();
        TckSuite.load(directory).values().stream().flatMap(List::stream)
                .filter(check -> baseline.contains(check.key()) && runner.run(check).status() != Status.PASSED)
                .forEach(check -> lost.add(check.key()));
        assertThat(lost).containsExactlyElementsOf(CHANGED_ON_PURPOSE);
    }
}
