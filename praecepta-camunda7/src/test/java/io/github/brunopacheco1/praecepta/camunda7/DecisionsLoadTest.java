/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import static io.github.brunopacheco1.praecepta.camunda7.Files7.convert;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.input;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.model;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.output;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.rule;
import static io.github.brunopacheco1.praecepta.camunda7.Files7.table;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.integration.Decisions;
import io.github.brunopacheco1.praecepta.integration.TableSource;

/** Converted files as the framework integrations load them, with the values given as text. */
class DecisionsLoadTest {

    private static final String DATA = """
            <itemDefinition name="Customer">
              <itemComponent name="age"><typeRef>number</typeRef></itemComponent>
              <itemComponent name="vip"><typeRef>boolean</typeRef></itemComponent>
              <itemComponent name="employee"><typeRef>boolean</typeRef></itemComponent>
            </itemDefinition>
            <inputData id="i1" name="customer"><variable name="customer" typeRef="Customer" /></inputData>
            <inputData id="i2" name="kind"><variable name="kind" typeRef="string" /></inputData>
            <inputData id="i3" name="amount"><variable name="amount" typeRef="integer" /></inputData>
            """;

    /**
     * Files of one table, which alone would take {@code customer} and {@code amount} for a value of another type. The results are
     * those of Camunda 7.24, which has the decision read the data without requiring it, and have the name of what it reads.
     */
    @ParameterizedTest
    @CsvSource(textBlock = """
            Adult,                             customer.age > 17, boolean, true,       customer.age=20,             yes
            Adult,                             customer.age > 17, boolean, true,       customer.age=17,             no
            Adult,                             customer.age > 17, boolean, true,       customer.vip=true,           no
            customer.vip or customer.employee, ,                  boolean, true,       customer.vip=true customer.employee=false,  yes
            customer.vip or customer.employee, ,                  boolean, true,       customer.vip=false customer.employee=false, no
            customer.vip or customer.employee, ,                  boolean, true,       customer.employee=true,      yes
            customer.vip or customer.employee, ,                  boolean, true,       customer.vip=false,          no
            Large,                             kind,              string,  amount > 5, kind=x amount=7,             yes
            Large,                             kind,              string,  amount > 5, kind=x amount=5,             no
            Large,                             kind,              string,  amount > 5, kind=x,                      no
            """)
    void a_converted_file_of_one_table_is_loaded_with_its_model(String decision, @Nullable String read, String typeRef, String entry,
            String values, String expected) {
        var conversion = convert(model(DATA, table(decision, input(read == null ? decision : read, typeRef), output("r", "string"),
                rule(List.of(entry), "\"yes\""), rule(List.of("-"), "\"no\"")).replace("COLLECT", "FIRST")));
        assertThat(conversion.isComplete()).isTrue();
        var source = TableSource.of("a.dmn", conversion.dmn().getBytes(StandardCharsets.UTF_8));
        var decisions = Decisions.load(List.of(source), Severity.ERROR, false);

        var given = Arrays.stream(values.split(" ")).map(value -> value.split("=")).collect(Collectors.toMap(value -> value[0], value -> value[1]));
        assertThat(decisions.evaluate(decision, given)).containsExactly(Map.of("r", expected));
    }
}
