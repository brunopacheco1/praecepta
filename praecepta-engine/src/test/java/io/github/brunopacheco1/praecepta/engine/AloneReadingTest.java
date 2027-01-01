/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnWriter;

/**
 * Which decision tables need their model ({@link DecisionModel.Decision#needsModel()}), because they would take inputs of
 * other names or types if they were read alone, and what the report of a table read alone says of FEEL that no input of it
 * can satisfy (docs/DMN-CONFORMANCE.md, case 25).
 */
class AloneReadingTest {

    private static final String DATA = """
            <itemDefinition name="tCustomer">
              <itemComponent name="age"><typeRef>number</typeRef></itemComponent>
              <itemComponent name="vip"><typeRef>boolean</typeRef></itemComponent>
            </itemDefinition>
            <itemDefinition name="tStrings" isCollection="true"><typeRef>string</typeRef></itemDefinition>
            """ + Stream.of("customer:tCustomer", "loose:", "any:Any", "open:context", "age:number", "limit:number", "label:string",
                    "flag:boolean", "born:date", "items:tStrings", "terms and conditions:boolean", "days in weekend:number", "Net (EUR):number",
                    "Pre-tax:number")
            .map(AloneReadingTest::inputData).collect(Collectors.joining());

    private static String inputData(String nameAndType) {
        int colon = nameAndType.indexOf(':');
        var type = nameAndType.substring(colon + 1);
        return "<inputData id=\"i%s\" name=\"%s\"><variable name=\"%2$s\"%s/></inputData>".formatted(id(nameAndType.substring(0, colon)),
                nameAndType.substring(0, colon), typeRef(type));
    }

    private static String id(String name) {
        return name.replaceAll("\\W", "_");
    }

    private static String typeRef(String type) {
        return type.isEmpty() ? "" : " typeRef=\"" + type + "\"";
    }

    private static String text(String feel) {
        return "<text>" + feel.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + "</text>";
    }

    /** A decision {@code D} that requires the input data named, separated by {@code ;}, whose first rule has the cell and the output. */
    private static String decision(String required, String column, String type, String cell, String outputType, String output) {
        return """
                <decision id="d" name="D">%s<decisionTable hitPolicy="FIRST">
                  <input><inputExpression%s>%s</inputExpression></input><output name="o"%s/>
                  <rule><inputEntry>%s</inputEntry><outputEntry>%s</outputEntry></rule>
                </decisionTable></decision>""".formatted(
                Stream.of(required.split(";")).filter(name -> !name.isEmpty())
                        .map(name -> "<informationRequirement><requiredInput href=\"#i" + id(name) + "\"/></informationRequirement>")
                        .collect(Collectors.joining()),
                typeRef(type), text(column), typeRef(outputType), text(cell), text(output));
    }

    private static ByteArrayInputStream dmn(String elements) {
        return new ByteArrayInputStream(("<definitions xmlns=\"https://www.omg.org/spec/DMN/20230324/MODEL/\" id=\"m\" name=\"M\" namespace=\"urn:m\">"
                + elements + "</definitions>").getBytes(StandardCharsets.UTF_8));
    }

    private static DecisionModel.Decision read(String elements) {
        return DmnReader.readModel(dmn(elements)).decisions().getFirst();
    }

    /** What the table alone would read by another name, or as another type, than the model declares. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "none", textBlock = """
            customer                  | customer.age > 17               | boolean | true             | number | 1
            customer                  | customer.vip and customer.vip   | boolean | true             | number | 1
            loose                     | loose.age > 17                  | boolean | true             | number | 1
            loose                     | loose.vip or loose.staff        | boolean | true             | number | 1
            any                       | any.age * 2                     | number  | 1                | number | 1
            open                      | open.age > 17                   | boolean | true             | number | 1
            age                       | age > 17                        | boolean | true             | number | 1
            age                       | age between 18 and 65           | boolean | true             | number | 1
            born                      | born < date("2020-01-01")       | boolean | true             | number | 1
            born                      | born.year                       | number  | 2000             | number | 1
            items                     | count(items) > 1                | boolean | true             | number | 1
            terms and conditions;flag | terms and conditions or flag    | boolean | true             | number | 1
            Net (EUR)                 | Net (EUR) * 2                   | number  | 1                | number | 1
            Pre-tax                   | Pre-tax                         | number  | 1                | number | 1
            flag;age                  | flag                            | boolean | age > 5          | number | 1
            label;age                 | label                           | string  | ? = "a" and age > 5 | number | 1
            label;customer            | label                           | string  | "a"              | number | customer.age
            label;age                 | label                           | string  | "a"              | none   | age * 2
            age                       | age > 17                        | boolean | -                | number | age * 2
            age                       | age                             | none    | ? > 5            | number | 1
            age;limit                 | age                             | none    | > limit          | number | 1
            """)
    void a_table_that_reads_its_inputs_otherwise_alone_needs_its_model(String required, String column, String type, String cell,
            String outputType, String output) {
        var decision = read(DATA + decision(required, column, type == null ? "" : type, cell, outputType == null ? "" : outputType, output));

        assertThat(decision.needsModel()).isTrue();
        assertThat(decision.needsGraph()).isTrue();
    }

    /** What reads the same alone: the same names, each of the type the model declares, or one the model does not declare. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "none", textBlock = """
            age             | age                      | number  | > 17          | number | 1
            age;limit       | age                      | number  | > limit       | number | limit * 2
            age             | age * 12                 | number  | > 200         | number | age
            label           | upper case(label)        | string  | "A"           | string | "Hi " + label
            label           | label                    | none    | "a"           | none   | 1
            age             | age                      | none    | -             | number | 1
            customer        | customer.age             | number  | > 17          | number | 1
            loose           | loose.age                | number  | > 17          | number | 1
            loose           | loose                    | number  | > 17          | number | 1
            loose           | loose * 2                | number  | > 17          | number | 1
            loose           | loose != null            | boolean | true          | number | 1
            days in weekend | days in weekend          | number  | 2             | number | 1
            label;items     | label                    | string  | items         | number | 1
            """)
    void a_table_that_reads_its_inputs_alike_alone_does_not_need_its_model(String required, String column, String type, String cell,
            String outputType, String output) {
        var decision = read(DATA + decision(required, column, type == null ? "" : type, cell, outputType == null ? "" : outputType, output));

        assertThat(decision.needsModel()).isFalse();
        assertThat(decision.needsGraph()).isFalse();
    }

    /**
     * Where the model has no answer, the table is still read alone: its decision does not require what it reads, or a column
     * declares another type than its input data.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            ''        | customer.age > 17   | boolean | true
            flag      | customer.age > 17   | boolean | true
            flag      | age > 17            | boolean | true
            age;label | age                 | string  | ? = "a" and limit > 5
            age;flag  | age                 | string  | ? = "a" and flag
            age;label | label               | string  | > age
            customer  | customer.vip or gold | boolean | true
            age;flag  | age in debt         | boolean | true
            age;flag  | flag                | string  | flag or gold
            label     | label.length        | number  | 3
            """)
    void a_table_its_model_does_not_evaluate_does_not_need_it(String required, String column, String type, String cell) {
        assertThat(read(DATA + decision(required, column, type, cell, "number", "1")).needsModel()).isFalse();
    }

    /** A table read alone does not know the names of an imported model, which an import without a name gives as they are. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            vip or staff | true
            vip and flag | true
            flag or vip  | true
            flag         | vip or staff
            """)
    void a_table_that_reads_imported_names_with_a_keyword_needs_its_model(String column, String cell) {
        var library = "<definitions xmlns=\"https://www.omg.org/spec/DMN/20230324/MODEL/\" id=\"l\" name=\"L\" namespace=\"urn:l\">"
                + inputData("vip:boolean") + inputData("staff:boolean") + "</definitions>";
        var decision = decision("flag;vip;staff", column, "boolean", cell, "number", "1").replaceAll("#i(vip|staff)", "urn:l#i$1");
        var model = DmnReader.readModel(dmn("<import name=\"\" namespace=\"urn:l\" importType=\"https://www.omg.org/spec/DMN/20230324/MODEL/\"/>"
                + inputData("flag:boolean") + decision), (namespace, location) -> new ByteArrayInputStream(library.getBytes(StandardCharsets.UTF_8)));

        assertThat(model.needsGraph()).isTrue();
    }

    @Test
    void a_table_that_cannot_be_read_alone_is_not_compared() {
        var decision = read(DATA + decision("age", "age", "", "> 17", "number", "1"));

        assertThat(decision.needsModel()).isFalse();
    }

    /** A model written and read back is the same model, though its columns then declare the types they had from it. */
    @Test
    void a_decision_is_the_same_whether_or_not_it_needs_its_model() {
        var model = DmnReader.readModel(dmn(DATA + decision("age", "age", "", "? > 5", "number", "1")));
        var written = DmnReader.readModel(new ByteArrayInputStream(DmnWriter.write(model).getBytes(StandardCharsets.UTF_8)));

        assertThat(model.needsGraph()).isTrue();
        assertThat(written.needsGraph()).isFalse();
        assertThat(written).isEqualTo(model).hasSameHashCodeAs(model);
        assertThat(model.decisions().getFirst()).isNotEqualTo(read(DATA + decision("limit", "limit", "", "? > 5", "number", "1")));
    }

    private static PraeceptaEngine<Map<String, String>, Map<String, String>> alone(String elements, Map<String, ColumnType> types) {
        var builder = PraeceptaEngine.<Map<String, String>, Map<String, String>>builder().table(DmnReader.read(dmn(elements)))
                .inputs(PraeceptaInput::new).output(PraeceptaOutput::values).logValidationReport(false);
        types.forEach(builder::columnType);
        return builder.build();
    }

    /** Without input data, no model says what a table's FEEL reads: what none of the table's inputs can have is reported. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            customer.age > 17 | boolean | true                     | 1 | input expression 'customer.age > 17' | a boolean has no property 'age'
            age * 2           | string  | -                        | 1 | input expression 'age * 2'           | * combines a string and a number
            label             | string  | ? = "a" and customer.vip | 1 | rule 1, column 'label':              | a string has no property 'vip'
            label             | string  | - | if customer.vip then 1 else 2 | rule 1, output 'o':          | a number has no property 'vip'
            """)
    void feel_that_no_input_of_a_table_read_alone_satisfies_is_reported(String column, String type, String cell, String output, String where,
            String why) {
        var report = alone(decision("", column, type, cell, "number", output), Map.of()).validationReport();

        assertThat(report.issues(Kind.ALWAYS_NULL)).singleElement().satisfies(issue ->
                assertThat(issue.detail()).startsWith(where).contains(" is null in part whatever its inputs: " + why, "declare the input data"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"age > 17", "age != null and age * 2 > 17", "if age = null then null else age > 17"})
    void feel_that_some_input_satisfies_is_not_reported(String column) {
        var engine = alone(decision("", column, "boolean", "true", "number", "1"), Map.of("age", ColumnType.NUMBER));

        assertThat(engine.validationReport().issues(Kind.ALWAYS_NULL)).isEmpty();
        assertThat(engine.evaluate(Map.of("age", "18"))).isEqualTo(List.of(Map.of("o", "1")));
    }

    /** An input that several outputs of a rule read has the type of the first of them, the same in every run of Java. */
    @Test
    void an_input_that_two_outputs_read_has_the_type_of_the_first() {
        var outputs = Stream.of("number:age", "string:string(age)", "string:string(age)", "string:string(age)", "string:string(age)")
                .map(output -> output.split(":")).toList();
        var clauses = new StringBuilder();
        var entries = new StringBuilder();
        for (int i = 0; i < outputs.size(); i++) {
            clauses.append("<output name=\"o").append(i).append("\" typeRef=\"").append(outputs.get(i)[0]).append("\"/>");
            entries.append("<outputEntry>").append(text(outputs.get(i)[1])).append("</outputEntry>");
        }
        var table = decision("", "label", "string", "-", "number", "1").replace("<output name=\"o\" typeRef=\"number\"/>", clauses)
                .replaceFirst("<outputEntry>.*</outputEntry>", entries.toString());

        assertThat(DmnReader.read(dmn(table)).namedInputs()).containsExactly(Map.entry("age", ColumnType.NUMBER));
        assertThat(alone(table, Map.of()).evaluate(Map.of("age", "20"))).singleElement().satisfies(output ->
                assertThat(output).containsEntry("o0", "20").containsEntry("o4", "20"));
    }

    /** An output that is null as a whole is one issue, as it was. */
    @Test
    void an_output_that_is_always_null_is_reported_once() {
        var report = alone(decision("", "label", "string", "-", "number", "customer.age"), Map.of()).validationReport();

        assertThat(report.issues(Kind.ALWAYS_NULL)).singleElement()
                .satisfies(issue -> assertThat(issue.detail()).contains("is null whatever its inputs"));
    }
}
