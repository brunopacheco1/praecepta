/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;

/**
 * What public DMN files write and other engines read (docs/DMN-CONFORMANCE.md, cases 43 to 45), compiled as the build
 * plugins compile it: the generated classes give what the file's {@code DecisionGraph} gives.
 */
class RealFileFormsTest {

    private static final String PACKAGE = "com.acme.forms";

    @TempDir
    Path out;

    private Path file(String name, String elements) throws IOException {
        return Files.writeString(out.resolve(name + ".dmn"), """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="%1$s" name="%1$s" namespace="https://example.com/%1$s">
                %2$s
                </definitions>""".formatted(name, elements), StandardCharsets.UTF_8);
    }

    private static CompiledTable compile(Path file) {
        return TableCompilerTest.compile(TableDefinition.dmn(file), PACKAGE, Severity.ERROR);
    }

    /** An import typed as older versions of DMN name a model, found beside the file. */
    @ParameterizedTest
    @ValueSource(strings = {"http://www.omg.org/spec/DMN1-2Alpha/20160929/MODEL", "http://www.omg.org/spec/DMN/20151101/dmn.xsd"})
    void a_model_imported_by_an_old_import_type_is_read(String importType) throws Exception {
        file("lib", """
                <decision id="base" name="Base"><variable name="Base" typeRef="number"/>
                  <literalExpression><text>20</text></literalExpression></decision>""");
        var main = file("main", """
                <import name="lib" namespace="https://example.com/lib" importType="%s"/>
                <decision id="total" name="Total"><variable name="Total" typeRef="number"/>
                  <informationRequirement><requiredDecision href="https://example.com/lib#base"/></informationRequirement>
                  <literalExpression><text>lib.Base + 1</text></literalExpression></decision>""".formatted(importType));

        try (var loader = GeneratedClasses.compileAndLoad(compile(main), out)) {
            Assertions.assertThat(GeneratedClasses.decision(loader, PACKAGE, "Total").evaluate()).isEqualTo(new BigDecimal(21));
        }
    }

    /** Without the model it imports, such a file's table is compiled alone, as it was. */
    @Test
    void a_file_whose_old_import_is_not_found_has_its_table_compiled_alone() throws Exception {
        var compiled = compile(file("alone", """
                <import name="lib" namespace="https://example.com/lib" importType="http://www.omg.org/spec/DMN/20151101/dmn.xsd"/>
                <decision id="d" name="D"><decisionTable>
                  <input><inputExpression typeRef="number"><text>x</text></inputExpression></input><output name="o" typeRef="string"/>
                  <rule><inputEntry><text>1</text></inputEntry><outputEntry><text>"one"</text></outputEntry></rule>
                </decisionTable></decision>"""));

        Assertions.assertThat(compiled.sources()).containsKeys("DInput", "DOutput");
    }

    private static final String CUSTOMER = """
            <itemDefinition name="tCustomer"><itemComponent name="age"><typeRef>number</typeRef></itemComponent></itemDefinition>
            <inputData id="c" name="customer"><variable name="customer" typeRef="tCustomer"/></inputData>
            <decision id="d" name="D"><informationRequirement><requiredInput href="#c"/></informationRequirement><decisionTable>
              <input><inputExpression typeRef="%s"><text>%s</text></inputExpression></input><output name="o" typeRef="string"/>
              <rule><inputEntry><text>%s</text></inputEntry><outputEntry><text>"adult"</text></outputEntry></rule>
            </decisionTable></decision>""";

    /**
     * One table whose FEEL reads a component of its input data is compiled through its model (docs/DMN-CONFORMANCE.md, case
     * 25), named or not, and keeps its class names: its input is the model's, where it was one {@code Boolean customer}.
     */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "D")
    void a_table_that_needs_its_model_is_compiled_with_it(String decision) throws Exception {
        var compiled = TableCompilerTest.compile(
                new TableDefinition(file("loan", CUSTOMER.formatted("boolean", "customer.age &gt; 17", "true")), "Loan", decision, null, null,
                        List.of(), List.of()), PACKAGE, Severity.ERROR);

        Assertions.assertThat(compiled.sources()).containsKeys("LoanModel", "Loan", "LoanInput");
        try (var loader = GeneratedClasses.compileAndLoad(compiled, out)) {
            var customer = loader.loadClass(PACKAGE + ".LoanModel$Customer").getConstructor(BigDecimal.class).newInstance(new BigDecimal(20));
            Assertions.assertThat(GeneratedClasses.decision(loader, PACKAGE, "Loan").evaluate(customer)).isEqualTo("adult");
        }
    }

    /** An input data without a type has in the class the type of the output that reads it, whatever a function of it takes. */
    @Test
    void an_input_data_without_a_type_keeps_its_type_in_the_class() throws Exception {
        var compiled = compile(file("fee", """
                <inputData id="a" name="age"><variable name="age" typeRef="number"/></inputData>
                <inputData id="m" name="amount"><variable name="amount"/></inputData>
                <decision id="d" name="Fee"><informationRequirement><requiredInput href="#a"/></informationRequirement>
                  <informationRequirement><requiredInput href="#m"/></informationRequirement><decisionTable>
                    <input><inputExpression typeRef="boolean"><text>age between 18 and 65</text></inputExpression></input>
                    <output name="o" typeRef="number"/>
                    <rule><inputEntry><text>true</text></inputEntry>
                      <outputEntry><text>if contains(amount, "-") then 0 else amount</text></outputEntry></rule>
                </decisionTable></decision>"""), "Fee");

        Assertions.assertThat(compiled.sources().get("FeeInput")).contains("BigDecimal amount");
        try (var loader = GeneratedClasses.compileAndLoad(compiled, out)) {
            Assertions.assertThat(GeneratedClasses.decision(loader, PACKAGE, "Fee").evaluate(new BigDecimal(20), new BigDecimal(7)))
                    .isEqualTo(new BigDecimal(7));
        }
    }

    private static String named(String name, String column, String type, String cell) {
        var decision = CUSTOMER.substring(CUSTOMER.indexOf("<decision id"));
        return decision.formatted(type, column, cell).replace("id=\"d\" name=\"D\"", "id=\"%s\" name=\"%1$s\"".formatted(name));
    }

    private static final String DATA = CUSTOMER.substring(0, CUSTOMER.indexOf("<decision id"));

    /** Each table of a file of several is compiled as if it were alone in the file, and the definition still names it. */
    @Test
    void a_table_beside_one_that_needs_its_model_is_compiled_alone() throws Exception {
        var plain = named("Plain", "customer.age", "number", "&gt; 17");
        var wrong = named("Wrong", "gold", "boolean", "true"); // what it reads is not declared, which its model refuses
        var file = file("loan", DATA + named("Adult", "customer.age &gt; 17", "boolean", "true") + plain + wrong);

        var adult = compile(file, "Adult");
        Assertions.assertThat(adult.sources()).containsKeys("Adult", "AdultInput", "AdultModel");
        Assertions.assertThat(adult.dmn()).contains("Adult").doesNotContain("Plain", "Wrong");
        Assertions.assertThat(compile(file, "Wrong").sources()).containsKey("WrongOutput");
        Assertions.assertThatThrownBy(() -> compile(file)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("name the one to read");
        var beside = compile(file, "Plain");
        var apart = compile(file("loan", DATA + plain), "Plain");
        Assertions.assertThat(beside.sources()).isEqualTo(apart.sources()).containsKey("PlainOutput");
    }

    private static CompiledTable compile(Path file, String decision) {
        return TableCompilerTest.compile(new TableDefinition(file, null, decision, null, null, List.of(), List.of()), PACKAGE, Severity.ERROR);
    }

    /** Two files of the name that Camunda Modeler gives every model, {@code DRD}, generate no two classes of one name. */
    @Test
    void the_classes_of_a_table_that_needs_its_model_are_named_after_it() throws Exception {
        var adult = compile(file("DRD", DATA + named("Adult", "customer.age &gt; 17", "boolean", "true")));
        var minor = compile(file("DRD", DATA + named("Minor", "customer.age &lt; 18", "boolean", "true")));

        Assertions.assertThat(adult.sources().keySet()).contains("AdultModel").doesNotContainAnyElementsOf(minor.sources().keySet());
    }

    /** What compiled before still does: a table whose model refuses it is compiled alone, and the line logged says why. */
    @Test
    void a_table_that_its_model_refuses_is_compiled_alone() throws Exception {
        var log = new ArrayList<String>();
        var file = file("loan", DATA + named("D", "customer.vip &gt; gold", "boolean", "true"));

        var compiled = TableCompiler.compile(TableDefinition.dmn(file), CompilerOptions.of(PACKAGE, "test").withLog(log::add));

        Assertions.assertThat(compiled.sources()).containsKeys("D", "DInput", "DOutput");
        Assertions.assertThat(log).singleElement().asString().startsWith(file + ": its decision table is compiled alone")
                .contains("because the model does not evaluate it: ", "ERROR decision 'D' reads 'gold'");
    }

    /** So is one whose model cannot be written as DMN, as the type of an input data it requires is a list of lists. */
    @Test
    void a_table_whose_model_cannot_be_written_is_compiled_alone() throws Exception {
        var lists = """
                <itemDefinition name="tList" isCollection="true"><typeRef>number</typeRef></itemDefinition>
                <itemDefinition name="tLists" isCollection="true"><typeRef>tList</typeRef></itemDefinition>
                <inputData id="l" name="lists"><variable name="lists" typeRef="tLists"/></inputData>""";
        var table = named("D", "customer.age &gt; 17", "boolean", "true").replace("<decisionTable>",
                "<informationRequirement><requiredInput href=\"#l\"/></informationRequirement><decisionTable>");

        Assertions.assertThat(compile(file("loan", lists + DATA + table)).sources()).containsKeys("D", "DInput", "DOutput");
    }

    /** One that reads the component by its path alone is compiled as it was: the component is its input in both readings. */
    @Test
    void a_table_that_reads_alike_alone_is_compiled_alone() throws Exception {
        var compiled = compile(file("loan", CUSTOMER.formatted("number", "customer.age", "&gt; 17")));

        Assertions.assertThat(compiled.sources().keySet()).contains("DInput", "DOutput").noneMatch(name -> name.endsWith("Model"));
        Assertions.assertThat(compiled.sources().get("DInput")).contains("java.math.BigDecimal customerAge");
    }

    private static final String OPEN_TYPES = """
            <inputData id="x" name="x"><variable name="x" typeRef="context"/></inputData>
            <inputData id="all" name="all"><variable name="all" typeRef="list"/></inputData>
            <decision id="d" name="Whole"><variable name="Whole" typeRef="context"/>
              <informationRequirement><requiredInput href="#x"/></informationRequirement>
              <informationRequirement><requiredInput href="#all"/></informationRequirement>
              <literalExpression><text>context put(x, "first", all[1])</text></literalExpression></decision>
            <decision id="n" name="Nothing"><variable name="Nothing" typeRef="context"/>
              <literalExpression><text>null</text></literalExpression></decision>
            <decision id="s" name="Several"><variable name="Several"/>
              <context><contextEntry><variable name="held" typeRef="context"/><literalExpression><text>{a: 1}</text></literalExpression>
                </contextEntry>
                <contextEntry><variable name="add" typeRef="function"/><functionDefinition><formalParameter name="p"/>
                  <literalExpression><text>p + 1</text></literalExpression></functionDefinition></contextEntry></context></decision>""";

    /** A context of no declared entries (docs/DMN-CONFORMANCE.md, case 44) is a map of them, a list a list of objects. */
    @Test
    void a_context_of_no_declared_entries_is_a_map_of_them() throws Exception {
        var compiled = TableCompilerTest.compile(TableDefinition.dmn(file("open", OPEN_TYPES)), PACKAGE, null);

        Assertions.assertThat(compiled.sources().get("WholeInput")).contains("public record WholeInput("
                + "java.util.Map<java.lang.String, java.lang.Object> x, java.util.List<java.lang.Object> all)");
        try (var loader = GeneratedClasses.compileAndLoad(compiled, out)) {
            var whole = GeneratedClasses.decision(loader, PACKAGE, "Whole");
            Assertions.assertThat(whole.evaluate(Map.of("a", 1, "b", "y"), List.of("z", 2)))
                    .isEqualTo(Map.of("a", BigDecimal.ONE, "b", "y", "first", "z"));
            Assertions.assertThat(whole.evaluate(Map.of(), null)).as("an entry may be null").hasToString("{first=null}");
            Assertions.assertThat(whole.evaluate(null, null)).isNull();
            Assertions.assertThat(GeneratedClasses.decision(loader, PACKAGE, "Nothing").evaluate()).isNull();
            for (var typed : TypedCheck.provided(loader, compiled.providerClass())) {
                typed.typesMatchEvaluate();
            }
        }
        var options = CompilerOptions.of(PACKAGE, "praecepta-maven-plugin").withFailOn(null);
        var nullMarked = TableCompiler.compile(TableDefinition.dmn(file("open", OPEN_TYPES)), options.withJava(new JavaOptions(true)));
        Assertions.assertThat(nullMarked.sources().get("Whole")).contains("java.util.@org.jspecify.annotations.Nullable "
                + "Map<java.lang.String, java.lang.@org.jspecify.annotations.Nullable Object> evaluate(");
    }

    private static final String OTHER = "<decision id=\"other\" name=\"Other\"><literalExpression><text>1</text></literalExpression></decision>";
    private static final String TYPES = """
            <itemDefinition name="tNumbers" isCollection="true"><typeRef>number</typeRef></itemDefinition>
            <itemDefinition name="tPerson"><itemComponent name="name"><typeRef>string</typeRef></itemComponent></itemDefinition>
            <inputData id="x" name="x"><variable name="x" typeRef="number"/></inputData>
            <inputData id="l" name="l"><variable name="l" typeRef="tNumbers"/></inputData>""";

    /** A UNIQUE table of x whose decision and output clause have these types, and which gives these entries for 1 and 2. */
    private static String table(String type, String clause, String defaultValue, String first, String second) {
        return TYPES + """
                <decision id="d" name="D"><variable name="D"%s/><informationRequirement><requiredInput href="#x"/></informationRequirement>
                  <informationRequirement><requiredInput href="#l"/></informationRequirement>
                  <decisionTable><input><inputExpression typeRef="number"><text>x</text></inputExpression></input>
                  <input><inputExpression typeRef="tNumbers"><text>l</text></inputExpression></input><output name="o"%s>%s</output>
                  <rule><inputEntry><text>1</text></inputEntry><inputEntry><text>-</text></inputEntry>
                    <outputEntry><text>%s</text></outputEntry></rule>
                  <rule><inputEntry><text>2</text></inputEntry><inputEntry><text>-</text></inputEntry>
                    <outputEntry><text>%s</text></outputEntry></rule>
                  </decisionTable></decision>""".formatted(typeRef(type), typeRef(clause), defaultValue.isEmpty() ? ""
                        : "<defaultOutputEntry><text>" + defaultValue + "</text></defaultOutputEntry>", first, second);
    }

    private static String typeRef(String type) {
        return type.isEmpty() ? "" : " typeRef=\"" + type + "\"";
    }

    /**
     * Cases 13 and 45: a table whose output no table read alone holds (a list, a context, any type, an entry that names a
     * list) compiles through its graph, in a file of that one table too, and gives the graph's values.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
        "tNumbers | tNumbers | 9 | [1,2] | 3 | java.util.List<java.math.BigDecimal> | [1, 2] | [3] | [9]",
        "`` | tNumbers | [9] | [1,2] | x * 2 | java.util.List<java.math.BigDecimal> | [1, 2] | [4] | [9]",
        "`` | tPerson | `{name: \"Z\"}` | `{name: \"Ada\"}` | null | DOutput | DOutput[name=Ada] | null | DOutput[name=Z]",
        "`` | context | `` | `{a: 1}` | null | `java.util.Map<java.lang.String, java.lang.Object>` | {a=1} | null | null",
        "`` | Any | 10 | \"big\" | [1] | java.lang.Object | big | [1] | 10",
        "tNumbers | `` | 9 | l | 3 | java.util.List<java.math.BigDecimal> | [7, 8] | [3] | [9]",
    })
    void an_output_no_column_type_holds_gives_the_graphs_values(String type, String clause, String defaultValue, String first, String second,
            String javaType, String one, String two, String none) throws Exception {
        var elements = table(type, clause, defaultValue, first, second);
        for (var name : List.of("single", "beside")) {
            var compiled = compile(file(name, name.equals("single") ? elements : elements + OTHER));
            Assertions.assertThat(compiled.sources().get("D")).contains("public static " + javaType + " evaluate(DInput input)");
            var list = List.of(new BigDecimal(7), new BigDecimal(8));
            try (var loader = GeneratedClasses.compileAndLoad(compiled, out)) {
                var decision = GeneratedClasses.decision(loader, PACKAGE, "D");
                Assertions.assertThat(String.valueOf(decision.evaluate(BigDecimal.ONE, list))).isEqualTo(one);
                Assertions.assertThat(String.valueOf(decision.evaluate(new BigDecimal(2), list))).isEqualTo(two);
                Assertions.assertThat(String.valueOf(decision.evaluate(new BigDecimal(3), list))).isEqualTo(none);
            }
        }
    }

    /** A file of one table that reads alone compiles as a table, as before, its list an output's text. */
    @Test
    void a_table_of_a_decision_of_a_list_that_reads_alone_compiles_as_a_table() throws Exception {
        var compiled = compile(file("alone", table("tNumbers", "", "", "[1,2]", "3")));

        Assertions.assertThat(compiled.table()).isNotNull();
        Assertions.assertThat(compiled.sources().get("DOutput")).contains("record DOutput(java.lang.String o)");
    }

    /** One of several tables must still be named, whether or not it reads alone. */
    @Test
    void a_file_of_several_tables_is_compiled_by_the_decision_named() throws Exception {
        var any = table("", "Any", "", "1", "\"a\"");
        var file = file("two", any + any.substring(any.indexOf("<decision")).replace("\"d\"", "\"e\"").replace("\"D\"", "\"E\""));

        Assertions.assertThatThrownBy(() -> compile(file)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("DMN model has 2 decision tables [D, E]; name the one to read");
        var named = new TableDefinition(file, null, "E", null, null, List.of(), List.of());
        Assertions.assertThat(TableCompilerTest.compile(named, PACKAGE, Severity.ERROR).sources()).containsKeys("E", "EModel");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", OTHER})
    void an_empty_input_expression_is_the_variable_camunda_names(String other) throws Exception {
        var compiled = compile(file("camunda", """
                <inputData id="i" name="state"><variable name="state" typeRef="string"/></inputData>
                <decision id="d" name="D"><informationRequirement><requiredInput href="#i"/></informationRequirement>
                  <decisionTable xmlns:c="http://camunda.org/schema/1.0/dmn">
                  <input label="Case Label" c:inputVariable="state"><inputExpression typeRef="string"><text/></inputExpression></input>
                  <output name="o" typeRef="string"/>
                  <rule><inputEntry><text>"x"</text></inputEntry><outputEntry><text>"hit"</text></outputEntry></rule>
                </decisionTable></decision>""" + other));

        Assertions.assertThat(compiled.sources().get("DInput")).contains("public record DInput(java.lang.String state)");
    }

    /** Case 50: words with a keyword among them are an expression where the file declares the first name. */
    @ParameterizedTest
    @ValueSource(strings = {"", OTHER})
    void an_input_expression_that_holds_a_keyword_has_a_component_for_each_input_it_reads(String other) throws Exception {
        var compiled = compile(file("keywords", """
                <inputData id="v" name="vip"><variable name="vip" typeRef="boolean"/></inputData>
                <inputData id="e" name="employee"><variable name="employee" typeRef="boolean"/></inputData>
                <decision id="d" name="D"><informationRequirement><requiredInput href="#v"/></informationRequirement>
                  <informationRequirement><requiredInput href="#e"/></informationRequirement><decisionTable>
                  <input><inputExpression typeRef="boolean"><text>vip or employee</text></inputExpression></input><output name="o" typeRef="string"/>
                  <rule><inputEntry><text>true</text></inputEntry><outputEntry><text>"less"</text></outputEntry></rule>
                </decisionTable></decision>""" + other));

        Assertions.assertThat(compiled.sources().get("DInput")).contains("public record DInput(java.lang.Boolean vip, java.lang.Boolean employee)");
        try (var loader = GeneratedClasses.compileAndLoad(compiled, out)) {
            var decision = GeneratedClasses.decision(loader, PACKAGE, "D");
            Assertions.assertThat(String.valueOf(decision.evaluate(false, true))).contains("less");
            Assertions.assertThat(String.valueOf(decision.evaluate(false, false))).isIn("Optional.empty", "null");
        }
    }

    /** Two inputs of one variable are one component of the generated input, which both test. */
    @ParameterizedTest
    @ValueSource(strings = {"", OTHER})
    void two_inputs_of_one_camunda_variable_are_one_component(String other) throws Exception {
        var input = "<input label=\"%s\" c:inputVariable=\"x\"><inputExpression typeRef=\"number\"><text/></inputExpression></input>";
        var compiled = compile(file("camunda", """
                <inputData id="i" name="x"><variable name="x" typeRef="number"/></inputData>
                <decision id="d" name="D"><informationRequirement><requiredInput href="#i"/></informationRequirement>
                  <decisionTable xmlns:c="http://camunda.org/schema/1.0/dmn">%s%s
                  <output name="o" typeRef="string"/>
                  <rule><inputEntry><text>&gt; 5</text></inputEntry><inputEntry><text>&lt; 10</text></inputEntry>
                    <outputEntry><text>"in"</text></outputEntry></rule>
                </decisionTable></decision>""".formatted(input.formatted("From"), input.formatted("To")) + other));

        Assertions.assertThat(compiled.sources().get("DInput")).contains("public record DInput(java.math.BigDecimal x)");
        try (var loader = GeneratedClasses.compileAndLoad(compiled, out)) {
            var decision = GeneratedClasses.decision(loader, PACKAGE, "D");
            Assertions.assertThat(String.valueOf(decision.evaluate(new BigDecimal(7)))).contains("in");
            for (int x : List.of(3, 12)) {
                Assertions.assertThat(String.valueOf(decision.evaluate(new BigDecimal(x)))).isIn("Optional.empty", "null");
            }
            for (var typed : TypedCheck.provided(loader, compiled.providerClass())) {
                typed.typesMatchEvaluate();
            }
        }
    }
}
