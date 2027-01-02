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

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Issue;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Kind;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaInput;
import io.github.brunopacheco1.praecepta.engine.beans.PraeceptaOutput;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnWriter;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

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
              <itemComponent name="since"><typeRef>date</typeRef></itemComponent>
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
            born                      | born.year > 2000                | boolean | true             | number | 1
            items                     | count(items) > 1                | boolean | true             | number | 1
            terms and conditions;flag | terms and conditions or flag    | boolean | true             | number | 1
            flag;customer             | flag or customer.vip            | boolean | true             | number | 1
            customer                  | customer.vip or gold            | boolean | true             | number | 1
            flag;terms and conditions | flag                            | boolean | flag or terms and conditions | number | 1
            label                     | label.length in 3               | boolean | true             | number | 1
            loose                     | loose > 17                      | boolean | true             | number | 1
            loose;label               | label                           | string  | ? = "a" and loose > 5 | number | 1
            loose;label               | label                           | string  | ? = "a" and loose between 1 and 5 | number | 1
            loose;label               | label                           | string  | ? = "a" and loose in [1..5] | number | 1
            loose;label               | label                           | string  | "a"              | string | loose.name
            Net (EUR)                 | Net (EUR) * 2                   | number  | 1                | number | 1
            Pre-tax                   | Pre-tax                         | number  | 1                | number | 1
            flag;age                  | flag                            | boolean | age > 5          | number | 1
            label;age                 | label                           | string  | ? = "a" and age > 5 | number | 1
            label;customer            | label                           | string  | "a"              | number | customer.age
            label;age                 | label                           | string  | "a"              | none   | age * 2
            age                       | age > 17                        | boolean | -                | number | age * 2
            age                       | age                             | none    | ? > 5            | number | 1
            age                       | age                             | none    | ? = null or ? > 5 | number | 1
            age                       | age                             | none    | > 5              | number | 1
            age;limit                 | age                             | none    | > limit          | number | 1
            label;customer            | label                           | string  | "a"              | string | customer.age
            label;customer            | label                           | string  | "a"              | none   | customer
            label;customer            | label                           | string  | "a"              | string | string(customer.since)
            label;born                | label                           | string  | "a"              | string | string(born.year)
            label;items               | label                           | string  | "a"              | string | items[1]
            label;age                 | label                           | string  | "a"              | string | if age > 5 then "x" else "y"
            label;age                 | label                           | string  | "a"              | string | if age = 5 then "x" else string(age)
            label;age                 | label                           | string  | "a"              | none   | [age]
            label;born                | label                           | string  | "a"              | number | string length(string(born))
            age                       | string(age) = "5"               | boolean | true             | number | 1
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
            age             | age                      | none    | not(null)     | number | 1
            age             | age                      | none    | ? = null      | number | 1
            age             | age                      | none    | not(? = null) | number | 1
            items           | items                    | none    | ? != null     | number | 1
            label;age       | age                      | none    | ? != null and label = "a" | number | 1
            born            | born.year                | number  | 2000          | number | 1
            customer        | customer.since.year      | number  | 2000          | number | 1
            label           | label.length             | number  | 3             | number | 1
            customer        | customer.age             | number  | > 17          | number | 1
            loose           | loose.age                | number  | > 17          | number | 1
            loose           | loose                    | number  | > 17          | number | 1
            loose           | loose * 2                | number  | > 17          | number | 1
            loose           | loose != null            | boolean | true          | number | 1
            days in weekend | days in weekend          | number  | 2             | number | 1
            label;items     | label                    | string  | items         | number | 1
            label;age       | label                    | string  | "a"           | none   | age
            label;age       | label                    | string  | "a"           | string | age
            label;age;limit | label                    | string  | "a"           | none   | if label = "b" then age else limit
            label;flag      | label                    | string  | "a"           | none   | flag
            label;born      | label                    | string  | "a"           | none   | born
            label;items     | label                    | string  | "a"           | none   | items
            label;items     | label                    | string  | "a"           | string | "of " + string(items)
            label;age       | label                    | string  | "a"           | string | if age = null then "none" else "Fee " + string(age)
            label;age       | label                    | string  | ? = string(age) | number | 1
            age             | string(age)              | string  | "5"           | number | 1
            age             | age                      | none    | -             | none   | if age != null then age else 0
            """)
    void a_table_that_reads_its_inputs_alike_alone_does_not_need_its_model(String required, String column, String type, String cell,
            String outputType, String output) {
        var decision = read(DATA + decision(required, column, type == null ? "" : type, cell, outputType == null ? "" : outputType, output));

        assertThat(decision.needsModel()).isFalse();
        assertThat(decision.needsGraph()).isFalse();
    }

    /** An aggregation takes the numbers that an output without a type gives in the model, but the texts of a string output. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            ''     | MAX   | age | true
            ''     | SUM   | age | true
            ''     | SUM   | 5   | true
            ''     | COUNT | age | false
            string | MAX   | age | false
            number | SUM   | age | false
            """)
    void an_output_that_an_aggregation_combines_needs_the_model_for_its_numbers(String type, String aggregation, String output, boolean needed) {
        var decision = decision("label;age", "label", "string", "-", type, output)
                .replace("hitPolicy=\"FIRST\"", "hitPolicy=\"COLLECT\" aggregation=\"" + aggregation + "\"");

        assertThat(read(DATA + decision).needsModel()).isEqualTo(needed);
    }

    /** What a decision does not require, or a column of another type than its input data, reads the same alone. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            ''        | customer.age > 17   | boolean | true
            flag      | customer.age > 17   | boolean | true
            flag      | age > 17            | boolean | true
            age;label | age                 | string  | ? = "a" and limit > 5
            age;label | label               | string  | > age
            """)
    void a_table_that_reads_alike_what_its_model_refuses_does_not_need_it(String required, String column, String type, String cell) {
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

    /** A table whose types only the imported model declares cannot be read alone. */
    @Test
    void a_table_of_an_imported_type_needs_its_model() {
        var library = "<definitions xmlns=\"https://www.omg.org/spec/DMN/20230324/MODEL/\" id=\"l\" name=\"L\" namespace=\"urn:l\">"
                + "<itemDefinition name=\"tAge\"><typeRef>number</typeRef></itemDefinition></definitions>";
        var model = DmnReader.readModel(dmn("<import name=\"L\" namespace=\"urn:l\" "
                + "importType=\"https://www.omg.org/spec/DMN/20230324/MODEL/\"/>" + inputData("age:L.tAge") + decision("age", "age * 2", "", "> 17", "number", "1")),
                (namespace, location) -> new ByteArrayInputStream(library.getBytes(StandardCharsets.UTF_8)));

        assertThat(model.decisions().getFirst().needsModel()).isTrue();
    }

    /**
     * The type of the input data {@code loose}, as which text given for it is read: the one it has in the table alone, where
     * its FEEL works with that, else a string, where it works with one; else any type.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            loose * 2                | number  | 12                          | 1                                     | number
            loose                    | string  | -                           | loose * 2                             | Any
            loose * 2                | number  | ? > 5 and loose > 5         | if loose > 5 then 1 else 2            | number
            loose.age > 17           | boolean | true                        | 1                                     | Any
            age * 2                  | number  | loose > 5                   | 1                                     | number
            label                    | string  | ? = "a" and loose > 5       | 1                                     | Any
            label                    | string  | ? = "a" and loose = "b"     | 1                                     | string
            label                    | string  | ? = "a" and customer.age > 5 and loose = "b" | 1                    | string
            loose in ("a", "b")      | boolean | true                        | 1                                     | string
            true                     | boolean | loose = "a"                 | if loose = "b" then 1 else 2          | string
            loose = "a"              | boolean | true                        | loose * 2                             | Any
            loose.kind = "a"         | boolean | true                        | 1                                     | Any
            age * 2                  | number  | -                           | string length(loose)                  | number
            age * 2                  | string  | -                           | if loose then 1 else 2                | number
            age * 2                  | number  | -                           | if contains(loose, "-") then 0 else loose | number
            """)
    void an_input_data_without_a_type_has_the_type_its_feel_works_with(String column, String type, String cell, String output,
            String loose) {
        var decision = read(DATA + decision("loose;label;age;customer", column, type, cell, "number", output));

        assertThat(decision.untypedInputs()).containsKey("loose").extractingByKey("loose").extracting(FeelType::feelName).isEqualTo(loose);
    }

    /** What is passed on as text, or only tested as a column, asks for no type. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            label      | string | string | loose.name
            loose.age  | number | number | 1
            loose      | number | string | label
            """)
    void an_input_data_without_a_type_that_is_passed_on_needs_none(String column, String type, String outputType, String output) {
        var decision = read(DATA + decision("loose;label", column, type, "-", outputType, output));

        assertThat(decision.untypedInputs()).isEmpty();
    }

    @Test
    void the_model_of_one_decision_holds_what_evaluates_it() {
        var model = DmnReader.readModel(dmn(DATA + decision("loose;age", "loose * 2", "number", "> 10", "number", "age")
                + decision("age", "label", "string", "-", "number", "1").replace("\"D\"", "\"Other\"").replace("id=\"d\"", "id=\"o\"")));

        var own = model.forDecision("D");

        assertThat(own.decisions()).containsExactly(model.decision("D").orElseThrow());
        assertThat(own.inputData()).containsExactlyInAnyOrder(new DecisionModel.InputData("loose", FeelType.of(ColumnType.NUMBER)),
                new DecisionModel.InputData("age", FeelType.of(ColumnType.NUMBER)));
        assertThat(DecisionGraph.builder().model(own).build().validationReport().issues()).isEmpty();
    }

    /**
     * It has the input data and the types of the models the model imports, and none of their functions: a graph of each table would
     * report each one in Java that the application does not list.
     */
    @Test
    void the_model_of_one_decision_holds_no_function_of_a_library() {
        var library = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="l" name="l" namespace="urn:l">
                  <itemDefinition name="tP"><itemComponent name="age"><typeRef>number</typeRef></itemComponent></itemDefinition>
                  <inputData id="p" name="person"><variable name="person" typeRef="tP"/></inputData>
                  <businessKnowledgeModel id="f" name="f"><encapsulatedLogic kind="Java"><context>
                    <contextEntry><variable name="class"/><literalExpression><text>"a.B"</text></literalExpression></contextEntry>
                    <contextEntry><variable name="method signature"/><literalExpression><text>"f()"</text></literalExpression></contextEntry>
                  </context></encapsulatedLogic></businessKnowledgeModel></definitions>""";
        var none = ExternalFunctions.builder().build();
        var model = DmnReader.readModel(dmn("<import name=\"L\" namespace=\"urn:l\" importType=\"https://www.omg.org/spec/DMN/20230324/MODEL/\"/>"
                + "<decision id=\"d\" name=\"D\"><informationRequirement><requiredInput href=\"urn:l#p\"/></informationRequirement>"
                + "<decisionTable><input><inputExpression typeRef=\"boolean\"><text>L.person.age &gt; 17</text></inputExpression></input>"
                + "<output typeRef=\"string\"/><rule><inputEntry><text>true</text></inputEntry><outputEntry><text>\"adult\"</text></outputEntry>"
                + "</rule></decisionTable></decision>"),
                (namespace, location) -> new ByteArrayInputStream(library.getBytes(StandardCharsets.UTF_8)), none);
        assertThat(DecisionGraph.builder().externalFunctions(none).model(model).logValidationReport(false).build().validationReport().issues())
                .extracting(ValidationReport.Issue::kind).containsExactly(Kind.UNUSED_EXTERNAL_FUNCTION);

        var graph = DecisionGraph.builder().externalFunctions(none).model(model.forDecision("D")).build();
        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.evaluate("D", Map.of("L.person", Map.of("age", 20)))).isEqualTo("adult");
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
                assertThat(issue.detail()).startsWith(where).contains(" is null in part whatever its inputs: " + why,
                        "Each input of a table evaluated alone"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"age > 17", "age != null and age * 2 > 17", "if age = null then null else age > 17"})
    void feel_that_some_input_satisfies_is_not_reported(String column) {
        var engine = alone(decision("", column, "boolean", "true", "number", "1"), Map.of("age", ColumnType.NUMBER));

        assertThat(engine.validationReport().issues(Kind.ALWAYS_NULL)).isEmpty();
        assertThat(engine.evaluate(Map.of("age", "18"))).isEqualTo(List.of(Map.of("o", "1")));
    }

    /** Comparisons and conditions that no value of their types satisfies, and arguments that no function takes. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            age > 5 | string | 1 | input expression 'age > 5' | it compares a string with a number
            label | string | if amount = "5" then 1 else 2 | rule 1, output 'o': | it compares a number with a string
            label | string | if amount then 1 else 2 | rule 1, output 'o': | a condition takes a boolean, not a number
            label | string | string length(amount) | rule 1, output 'o': | string length takes a string, not a number
            flag < other | boolean | 1 | input expression 'flag < o | it compares values by an order that a boolean has not
            """)
    void feel_that_never_works_on_its_types_is_reported(String column, String type, String output, String where, String why) {
        var report = alone(decision("", column, type, "-", "number", output), Map.of()).validationReport();

        assertThat(report.issues(Kind.NEVER_WORKS)).singleElement().satisfies(issue ->
                assertThat(issue.detail()).startsWith(where).contains(" never works in part, whatever its inputs: " + why,
                        "Each input of a table evaluated alone"));
    }

    /** A cell may test a value of any of several types, one test for each. */
    @Test
    void a_cell_of_which_one_test_never_holds_is_not_reported() {
        var report = alone(decision("", "label", "string", "? = 5 or ? = \"5\"", "number", "1"), Map.of()).validationReport();

        assertThat(report.issues()).isEmpty();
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

    /** A graph's own tables are given values of the types its model declares, which the graph checks. */
    @Test
    void a_table_of_a_graph_has_no_issue_of_a_table_alone() {
        var graph = DecisionGraph.read(dmn(DATA + decision("label", "label * 2", "number", "-", "number", "1")));

        assertThat(graph.validationReport("D").issues(Kind.ALWAYS_NULL)).isEmpty();
    }

    /** What never works on the types the model declares is in the report of the graph. */
    @Test
    void feel_of_a_graph_that_never_works_on_its_types_is_reported() {
        var graph = DecisionGraph.read(dmn(DATA + decision("label", "label", "string", "-", "string", "if label = 5 then 1 else 2")));
        var literal = DecisionGraph.builder().inputData("label", ColumnType.STRING).literalDecision("D", "if label > 5 then 1 else 2").build();

        assertThat(graph.validationReport().issues(Kind.NEVER_WORKS)).extracting(Issue::detail).containsExactly(
                "decision 'D': 'if label = 5 then 1 else 2' never works in part, whatever its inputs: it compares a string with a number");
        assertThat(literal.validationReport().issues(Kind.NEVER_WORKS)).extracting(Issue::detail).containsExactly("decision 'D': literal "
                + "expression 'if label > 5 then 1 else 2' never works in part, whatever its inputs: it compares a string with a number");
    }

    /** In the tests of {@code in}, {@code ?} is the value they test, not the cell's. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            2 in (? * 2 > 3)               |
            ? in (? * 2 > 3)               | * combines a string and a number
            """)
    void a_test_within_a_cell_reads_the_value_it_tests(String cell, String why) {
        var report = alone(decision("", "label", "string", cell, "number", "1"), Map.of()).validationReport();

        assertThat(report.issues(Kind.ALWAYS_NULL)).extracting(Issue::detail).hasSize(why == null ? 0 : 1)
                .allSatisfy(detail -> assertThat(detail).contains("is null in part whatever its inputs: " + why));
    }

    /** An output that is null as a whole is one issue, as it was. */
    @Test
    void an_output_that_is_always_null_is_reported_once() {
        var report = alone(decision("", "label", "string", "-", "number", "customer.age"), Map.of()).validationReport();

        assertThat(report.issues(Kind.ALWAYS_NULL)).singleElement()
                .satisfies(issue -> assertThat(issue.detail()).contains("is null whatever its inputs"));
    }
}
