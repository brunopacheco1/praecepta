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

import io.github.brunopacheco1.praecepta.engine.ValidationReport;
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
        assertThat(load(conversion).evaluate(decision, given(values))).containsExactly(Map.of("r", expected));
    }

    /** The converter adds the input data these files read, without a type, as it knows none: loading warns where text needs one. */
    @ParameterizedTest
    @CsvSource(textBlock = """
            amount,            integer, > 5,        amount=7,             ,         yes
            amount * 2,        integer, > 5,        amount=7,             ,         yes
            customer.age,      integer, > 17,       customer.age=20,      ,         yes
            vip or employee,   boolean, true,       vip=true,             ,         yes
            kind,              '',      '"x","y"',  kind=x,               ,         yes
            kind,              '',      '"x","y"',  kind=z,               ,         no
            customer.age > 17, boolean, true,       customer.age=20,      customer, no
            kind,              string,  amount > 5, kind=x amount=7,      amount,   no
            """)
    void input_data_that_the_converter_adds_is_warned_of_where_it_needs_a_type(String read, String typeRef, String entry, String values,
            @Nullable String warned, String expected) {
        var conversion = convert(model(table("A", input(read, typeRef), output("r", "string"),
                rule(List.of(entry), "\"yes\""), rule(List.of("-"), "\"no\"")).replace("COLLECT", "FIRST")));
        var decisions = load(conversion);

        assertThat(decisions.evaluate("A", given(values))).containsExactly(Map.of("r", expected));
        assertThat(decisions.models().stream().flatMap(model -> model.report().issues().stream())
                .filter(issue -> issue.kind() == ValidationReport.Kind.NEEDS_MODEL).map(ValidationReport.Issue::detail))
                .hasSize(warned == null ? 0 : 1)
                .allMatch(detail -> detail.startsWith("decision 'A' reads input data '" + warned + "', which declares no type"));
    }

    private static Decisions load(Camunda7Converter.Conversion conversion) {
        return Decisions.load(List.of(TableSource.of("a.dmn", conversion.dmn().getBytes(StandardCharsets.UTF_8))), Severity.ERROR, false);
    }

    private static Map<String, String> given(String values) {
        return Arrays.stream(values.split(" ")).map(value -> value.split("=")).collect(Collectors.toMap(value -> value[0], value -> value[1]));
    }
}
