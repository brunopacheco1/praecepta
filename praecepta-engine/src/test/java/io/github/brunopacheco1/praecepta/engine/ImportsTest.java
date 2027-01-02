/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnWriter;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.exceptions.UnsupportedFeatureException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/** Models that import others (DMN 1.5, 6.3.3), read with the models they import and evaluated as one graph. */
class ImportsTest {

    private static InputStream resource(String name) {
        return ImportsTest.class.getResourceAsStream("/dmn/graph/imports/" + name);
    }

    /** Finds an imported model by its location, beside the importing one. */
    private static final DmnReader.ImportResolver BESIDE = (namespace, location) -> resource(location);

    private static DecisionModel main() {
        return DmnReader.readModel(resource("main.dmn"), BESIDE);
    }

    private static final Map<String, Object> GUEST = Map.of("Guest", Map.of("name", "Ada", "age", 36));

    @Test
    void a_model_is_read_with_the_models_it_imports_each_once() {
        var model = main();

        assertThat(model.namespace()).isEqualTo("https://example.com/main");
        assertThat(model.imports()).extracting(DecisionModel.Import::name).containsExactly("people", "labels");
        var people = model.imports().getFirst().model();
        var labels = model.imports().get(1).model();
        assertThat(labels.imports().getFirst().model()).as("People, imported twice, is read once").isSameAs(people);
        assertThat(model.inputData().getFirst().type().component("age")).as("an imported type").isEqualTo(FeelType.of(ColumnType.NUMBER));
        var welcome = model.decision("Welcome").orElseThrow();
        assertThat(welcome.requiredDecisions()).as("an href into an imported model, by the name its import gives it")
                .containsExactly("labels.Label");
        assertThat(welcome.requiredKnowledge()).containsExactly("people.Greet");
        assertThat(labels.decision("Label").orElseThrow().requiredDecisions()).as("an import without a name").containsExactly("Adult");
    }

    @Test
    void the_decisions_of_a_model_and_of_those_it_imports_are_evaluated_as_one_graph() {
        var graph = DecisionGraph.builder().model(main()).logValidationReport(false).build();
        var person = graph.nameOf("https://example.com/people", "Person");
        var inputs = Map.of("Guest", GUEST.get("Guest"), person, Map.of("name", "Bob", "age", 15));

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(person).as("the name the first path of imports gives it").isEqualTo("people.Person");
        assertThat(graph.evaluate("Welcome", inputs)).isEqualTo("Hello Ada; host: Bob (minor)");
        assertThat(graph.requiredInputData("Welcome")).containsExactlyInAnyOrder("Guest", "people.Person");
        assertThat(graph.evaluate("people.Adult", inputs)).isEqualTo(false);
        assertThat(graph.model().imports()).as("the model, as it was read").hasSize(2);
    }

    @Test
    void a_model_whose_imports_are_not_given_or_found_is_rejected() {
        var main = resource("main.dmn");
        assertThatThrownBy(() -> DmnReader.readModel(main)).isInstanceOf(UnsupportedFeatureException.class)
                .hasMessageContaining("imports 'people'");
        var mainAgain = resource("main.dmn");
        assertThatThrownBy(() -> DmnReader.readModel(mainAgain, (namespace, location) -> null))
                .isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("imports the model 'https://example.com/people' at 'people.dmn', which cannot be found");
        var importingMain = resource("main.dmn");
        assertThatThrownBy(() -> DmnReader.readModel(importingMain, (namespace, location) -> resource("main.dmn")))
                .as("a model found for an import that is another one").isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("but what was found for it is the model 'https://example.com/main'");
        var schema = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="x" name="X" namespace="https://example.com/x">
                  <import name="types" namespace="https://example.com/types" importType="http://www.w3.org/2001/XMLSchema"/>
                </definitions>""";
        var schemaImporting = stream(schema);
        assertThatThrownBy(() -> DmnReader.readModel(schemaImporting, (namespace, location) -> null))
                .isInstanceOf(UnsupportedFeatureException.class).hasMessageContaining("which Praecepta does not read: it imports DMN models");
        var notModel = stream(schema.replace("http://www.w3.org/2001/XMLSchema", "https://www.omg.org/spec/DMN/20230324/FEEL/"));
        assertThatThrownBy(() -> DmnReader.readModel(notModel, (namespace, location) -> null))
                .as("a DMN import of another kind than a model").isInstanceOf(UnsupportedFeatureException.class)
                .hasMessageContaining("which Praecepta does not read: it imports DMN models");
        var nowhere = stream(schema.replace("http://www.w3.org/2001/XMLSchema", "https://www.omg.org/spec/DMN/20230324/MODEL/"));
        assertThatThrownBy(() -> DmnReader.readModel(nowhere, (namespace, location) -> null))
                .as("an import without a location").isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("imports the model 'https://example.com/types', which cannot be found");
    }

    @Test
    void a_model_and_those_it_imports_written_as_dmn_read_back_as_the_same_models() {
        var model = main();
        var written = new HashMap<String, String>();
        written.put(model.namespace(), DmnWriter.write(model));
        for (var imported : model.imports()) {
            written.put(imported.model().namespace(), DmnWriter.write(imported.model()));
        }

        var read = DmnReader.readModel(stream(written.get(model.namespace())), (namespace, location) -> stream(written.get(namespace)));

        assertThat(written.get(model.namespace())).contains("<import name=\"people\" namespace=\"https://example.com/people\"")
                .contains("href=\"https://example.com/labels#decision_0\"");
        assertThat(read).isEqualTo(model);
        var graph = DecisionGraph.builder().model(read).logValidationReport(false).build();
        var inputs = Map.of("Guest", GUEST.get("Guest"), "people.Person", Map.of("name", "Bob", "age", 15));
        assertThat(graph.evaluate("Welcome", inputs)).isEqualTo("Hello Ada; host: Bob (minor)");
    }

    @Test
    void an_href_may_name_the_models_own_namespace() {
        // the DMN TCK's 0091-local-hrefs
        var model = DmnReader.readModel(stream("""
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="l" name="L" namespace="https://example.com/l">
                  <inputData id="x" name="X"><variable name="X" typeRef="number"/></inputData>
                  <decision id="d" name="D">
                    <informationRequirement><requiredInput href="https://example.com/l#x"/></informationRequirement>
                    <literalExpression><text>X * 2</text></literalExpression>
                  </decision>
                </definitions>"""));

        assertThat(model.decision("D").orElseThrow().requiredInputs()).containsExactly("X");
    }

    private static final String IMPORTING = """
            <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="x" name="X" namespace="https://example.com/x">
              <import name="p" namespace="https://example.com/p" importType="%s"/>
              <decision id="d" name="D"><informationRequirement><requiredDecision href="https://example.com/p#a"/></informationRequirement>
                <literalExpression><text>p.A + 1</text></literalExpression></decision>
            </definitions>""";

    /** The names older versions of DMN, and files that drop a slash, give the type of an import of a model. */
    @ParameterizedTest
    @ValueSource(strings = {"http://www.omg.org/spec/DMN1-2Alpha/20160929/MODEL", "http://www.omg.org/spec/DMN1-2Alpha/20160929/MODEL/",
        "http://www.omg.org/spec/DMN/20151101/dmn.xsd", "http://www.omg.org/spec/DMN/20180521/MODEL",
        "https://www.omg.org/spec/DMN/20191111/MODEL", "https://www.omg.org/spec/DMN/20240513/MODEL/", "urn:x/DMN/1/MODEL/"})
    void an_import_of_a_model_is_known_by_each_of_its_types(String importType) {
        var imported = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="p" name="P" namespace="https://example.com/p">
                  <decision id="a" name="A"><literalExpression><text>1</text></literalExpression></decision>
                </definitions>""";

        var model = DmnReader.readModel(stream(IMPORTING.formatted(importType)), (namespace, location) -> stream(imported));

        assertThat(DecisionGraph.builder().model(model).build().evaluate("D", Map.of())).isEqualTo(new BigDecimal(2));
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://www.dmg.org/PMML-4_2", "http://www.w3.org/2001/XMLSchema", "https://www.omg.org/spec/DMN/20230324/FEEL",
        "https://www.omg.org/spec/DMN/20230324/DMNDI/", "http://www.omg.org/spec/DMN/20151101/other.xsd", "https://example.com/MODEL", ""})
    void an_import_of_anything_else_is_rejected(String importType) {
        var dmn = stream(IMPORTING.formatted(importType));
        assertThatThrownBy(() -> DmnReader.readModel(dmn, (namespace, location) -> null)).isInstanceOf(UnsupportedFeatureException.class)
                .hasMessage("DMN model imports 'p' of type '%s', which Praecepta does not read: it imports DMN models".formatted(importType));
    }

    @Test
    void a_model_imported_twice_under_two_names_is_one_model_whose_elements_either_name_reads() {
        // an href names the namespace, not the import: the requirement is under the first import's name, and FEEL reads both
        var twice = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="t" name="Twice" namespace="https://example.com/twice">
                  <import name="first" namespace="https://example.com/people" importType="https://www.omg.org/spec/DMN/20230324/MODEL/" locationURI="people.dmn"/>
                  <import name="second" namespace="https://example.com/people" importType="https://www.omg.org/spec/DMN/20230324/MODEL/" locationURI="people.dmn"/>
                  <inputData id="guest" name="Guest"><variable name="Guest" typeRef="second.tPerson"/></inputData>
                  <decision id="both" name="Both">
                    <variable name="Both" typeRef="string"/>
                    <informationRequirement><requiredInput href="#guest"/></informationRequirement>
                    <informationRequirement><requiredDecision href="https://example.com/people#adult"/></informationRequirement>
                    <knowledgeRequirement><requiredKnowledge href="https://example.com/people#greet"/></knowledgeRequirement>
                    <literalExpression><text>second.Greet(Guest) + "; " + first.Greet(Guest) + "; " + string(second.Adult)</text></literalExpression>
                  </decision>
                </definitions>""";
        var model = DmnReader.readModel(stream(twice), BESIDE);

        assertThat(model.imports()).extracting(DecisionModel.Import::name).containsExactly("first", "second");
        assertThat(model.imports().get(1).model()).as("read once").isSameAs(model.imports().getFirst().model());
        assertThat(model.inputData().getFirst().type().component("age")).as("a type by the second name").isEqualTo(FeelType.of(ColumnType.NUMBER));
        assertThat(model.decision("Both").orElseThrow().requiredKnowledge()).containsExactly("first.Greet");
        var graph = DecisionGraph.builder().model(model).logValidationReport(false).build();
        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.decisions()).as("the imported model's elements, once").containsExactly("Both", "first.Adult");
        var inputs = Map.of("Guest", GUEST.get("Guest"), "first.Person", Map.of("name", "Bob", "age", 15));
        assertThat(graph.evaluate("Both", inputs)).isEqualTo("Hello Ada; Hello Ada; false");
    }

    private static InputStream stream(String xml) {
        return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
    }

    /** A requirement of an element the imported model does not have keeps the id it refers to, which nothing names. */
    @Test
    void a_requirement_of_an_element_an_imported_model_does_not_have_keeps_its_id() {
        var people = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="p" name="People" namespace="https://example.com/p">
                  <decision id="adult" name="Adult"><literalExpression><text>true</text></literalExpression></decision>
                </definitions>""";
        var main = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="m" name="Main" namespace="https://example.com/m">
                  <import name="people" namespace="https://example.com/p" locationURI="people.dmn"
                          importType="https://www.omg.org/spec/DMN/20230324/MODEL/"/>
                  <decision id="d" name="D">
                    <informationRequirement><requiredDecision href="https://example.com/p#nowhere"/></informationRequirement>
                    <literalExpression><text>1</text></literalExpression>
                  </decision>
                </definitions>""";
        DmnReader.ImportResolver resolver = (namespace, location) -> new ByteArrayInputStream(
                people.getBytes(StandardCharsets.UTF_8));

        var model = DmnReader.readModel(new ByteArrayInputStream(main.getBytes(StandardCharsets.UTF_8)), resolver);

        assertThat(model.decision("D").orElseThrow().requiredDecisions()).containsExactly("nowhere");
    }

    private static final String IMPORT = "importType=\"https://www.omg.org/spec/DMN/20230324/MODEL/\"";

    /** Two models that import each other (#211), each reading the other's elements and types; their decisions form no cycle. */
    private static final String MODEL_A = """
            <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="a" name="A" namespace="https://example.com/a">
              <import name="b" namespace="https://example.com/b" %s/>
              <itemDefinition name="tAmount"><typeRef>number</typeRef></itemDefinition>
              <decision id="base" name="Base"><variable name="Base" typeRef="tAmount"/>
                <literalExpression><text>10</text></literalExpression></decision>
              <decision id="total" name="Total">
                <informationRequirement><requiredDecision href="https://example.com/b#%s"/></informationRequirement>
                <literalExpression><text>b.Double + 1</text></literalExpression></decision>
            </definitions>""";
    private static final String MODEL_B = """
            <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="b" name="B" namespace="https://example.com/b">
              <import name="a" namespace="https://example.com/a" %s/>
              <decision id="double" name="Double"><variable name="Double" typeRef="a.tAmount"/>
                <informationRequirement><requiredDecision href="https://example.com/a#%s"/></informationRequirement>
                <literalExpression><text>%s</text></literalExpression></decision>
            </definitions>""";

    private static DecisionGraph mutual(String doubleRequires, String doubleText) {
        var a = MODEL_A.formatted(IMPORT, "double");
        var b = MODEL_B.formatted(IMPORT, doubleRequires, doubleText);
        DmnReader.ImportResolver resolver = (namespace, location) -> stream(namespace.endsWith("/a") ? a : b);
        return DecisionGraph.builder().model(DmnReader.readModel(stream(a), resolver)).logValidationReport(false).build();
    }

    @Test
    void models_that_import_each_other_read_each_others_elements_and_types() {
        var graph = mutual("base", "a.Base * 2");

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.evaluate("Total", Map.of())).isEqualTo(new java.math.BigDecimal("21"));
        assertThat(graph.type("b.Double")).as("a type of the model that imports it").isEqualTo(FeelType.of(ColumnType.NUMBER));
        assertThat(graph.model().imports()).extracting(DecisionModel.Import::name).containsExactly("b");
        assertThat(graph.model().imports().getFirst().model().imports().getFirst().model().namespace())
                .as("the import that closes the cycle names the model by its namespace").isEqualTo("https://example.com/a");
    }

    /**
     * Two models that import each other without a name (#219): each reads the other's elements and types by their own
     * names (DMN 1.5, 6.3.3), as with named imports, which the DMN TCK's 1159-prefix-imports tests 16 to 18 use.
     */
    @Test
    void models_that_import_each_other_without_a_name_read_each_others_elements() {
        var a = MODEL_A.replace("name=\"b\"", "name=\"\"").replace("b.Double", "Double").formatted(IMPORT, "double");
        var b = MODEL_B.replace("name=\"a\"", "name=\"\"").formatted(IMPORT, "base", "Base * 2").replace("a.tAmount", "tAmount");
        DmnReader.ImportResolver resolver = (namespace, location) -> stream(namespace.endsWith("/a") ? a : b);
        var graph = DecisionGraph.builder().model(DmnReader.readModel(stream(a), resolver)).logValidationReport(false).build();

        assertThat(a).as("model A imports B without a name").contains("<import name=\"\" ");
        assertThat(b).as("model B imports A without a name").contains("<import name=\"\" ");
        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.evaluate("Total", Map.of())).isEqualTo(new java.math.BigDecimal("21"));
        assertThat(graph.type("Double")).as("a type of the model that imports it").isEqualTo(FeelType.of(ColumnType.NUMBER));
        assertThat(graph.model().imports()).extracting(DecisionModel.Import::name).containsExactly("");
    }

    /** A model of one input data {@code x} and one decision {@code V} that doubles it, and the imports given. */
    private static String doubling(String name, String input, String imports) {
        return """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="%1$s" name="%1$s" namespace="https://example.com/%1$s">
                  %3$s
                  <inputData id="x" name="%2$s"><variable name="%2$s" typeRef="number"/></inputData>
                  <decision id="v" name="V of %1$s"><informationRequirement><requiredInput href="#x"/></informationRequirement>
                    <literalExpression><text>%2$s * 2</text></literalExpression></decision>
                </definitions>""".formatted(name, input, imports);
    }

    private static String importOf(String importName, String model) {
        return "<import name=\"%s\" namespace=\"https://example.com/%s\" %s/>".formatted(importName, model, IMPORT);
    }

    private static DecisionGraph.Builder graphOf(String root, Map<String, String> models) {
        DmnReader.ImportResolver resolver = (namespace, location) -> stream(models.get(namespace.substring(namespace.lastIndexOf('/') + 1)));
        return DecisionGraph.builder().model(DmnReader.readModel(stream(root), resolver)).logValidationReport(false);
    }

    /** An import without a name brings the imported elements in by their own names, which must differ from the model's. */
    @Test
    void two_elements_of_one_name_through_an_import_without_a_name_are_rejected_naming_both_models() {
        var clash = graphOf(doubling("main", "amount", importOf("", "lib")), Map.of("lib", doubling("lib", "amount", "")));

        assertThatThrownBy(clash::build).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessage("'amount' names two elements once the models are imported: one of the decision model 'main' "
                        + "(https://example.com/main) and one of the decision model 'lib' (https://example.com/lib). Their names must differ "
                        + "(DMN 1.5, 6.3.7 and 6.3.11): give the import another name");

        var named = graphOf(doubling("main", "amount", importOf("lib", "lib")), Map.of("lib", doubling("lib", "amount", ""))).build();
        assertThat(named.evaluate("lib.V of lib", Map.of("amount", 1, "lib.amount", 2))).isEqualTo(new java.math.BigDecimal("4"));
    }

    @Test
    void two_elements_of_one_name_through_two_imports_without_a_name_are_rejected() {
        var clash = graphOf(doubling("main", "other", importOf("", "one") + importOf("", "two")),
                Map.of("one", doubling("one", "amount", ""), "two", doubling("two", "amount", "")));

        assertThatThrownBy(clash::build).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("'amount' names two elements").hasMessageContaining("one of the decision model 'one'")
                .hasMessageContaining("and one of the decision model 'two'");
    }

    /**
     * The clash is in the model between, whichever import the root reaches the library by first: read through the other
     * order, the middle model's requirement of the library's element would read its own element of that name.
     */
    @Test
    void a_clash_in_an_imported_model_is_rejected_whatever_the_order_of_the_imports() {
        var models = Map.of("lib", doubling("lib", "amount", ""), "middle", doubling("middle", "amount", importOf("", "lib")));
        for (var imports : java.util.List.of(importOf("m", "middle") + importOf("l", "lib"), importOf("l", "lib") + importOf("m", "middle"))) {
            var clash = graphOf(doubling("main", "other", imports), models);

            assertThatThrownBy(clash::build).as(imports).isInstanceOf(InvalidDecisionTableException.class)
                    .hasMessageContaining("'amount' names two elements").hasMessageContaining("one of the decision model 'middle'")
                    .hasMessageContaining("and one of the decision model 'lib'");
        }
    }

    /**
     * Nothing reads the library's element the middle model hides, but which of the two the name means is not said: the
     * model is rejected (the upgrade note of 0.18.0), and loads once the import has a name.
     */
    @Test
    void a_clash_in_an_imported_model_is_rejected_though_nothing_reads_the_hidden_element() {
        var lib = doubling("lib", "x", "");
        var root = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="main" name="main" namespace="https://example.com/main">
                  %s%s
                  <decision id="r" name="R">
                    <informationRequirement><requiredDecision href="https://example.com/middle#v"/></informationRequirement>
                    <literalExpression><text>m.V of middle</text></literalExpression></decision>
                </definitions>""".formatted(importOf("l", "lib"), importOf("m", "middle"));

        assertThatThrownBy(graphOf(root, Map.of("lib", lib, "middle", doubling("middle", "x", importOf("", "lib"))))::build)
                .isInstanceOf(InvalidDecisionTableException.class).hasMessageContaining("'x' names two elements");
        var named = graphOf(root, Map.of("lib", lib, "middle", doubling("middle", "x", importOf("inner", "lib")))).build();
        assertThat(named.evaluate("R", Map.of("m.x", 3))).isEqualTo(new java.math.BigDecimal("6"));
    }

    /** The namespaces a file imports are read from its import elements, whether or not the model can be read. */
    @Test
    void the_namespaces_a_model_imports_are_those_of_its_import_elements() {
        var model = doubling("main", "amount", importOf("gone", "gone") + importOf("", "lib") + importOf("again", "lib")
                + "<import name=\"s\" namespace=\" urn:s \" importType=\"http://www.w3.org/2001/XMLSchema\"/>"
                + "<decision id=\"e\" name=\"e\"><literalExpression><text>not ( FEEL</text></literalExpression></decision>");

        assertThat(DmnReader.importedNamespaces(stream(model))).containsExactly("https://example.com/gone", "https://example.com/lib", "urn:s");
        assertThat(DmnReader.importedNamespaces(stream(doubling("lib", "amount", "")))).isEmpty();
        var text = stream("no model");
        assertThatThrownBy(() -> DmnReader.importedNamespaces(text)).isInstanceOf(InvalidDecisionTableException.class);
    }

    /** Names with dots may meet too: the element {@code lib.amount} of a model, and {@code amount} of one it imports as {@code lib}. */
    @Test
    void an_element_named_as_an_imported_one_with_its_imports_name_is_rejected() {
        var lib = Map.of("lib", doubling("lib", "amount", ""), "middle", doubling("middle", "other", importOf("lib", "lib")));
        var own = graphOf(doubling("main", "lib.amount", importOf("lib", "lib")), lib);
        var further = graphOf(doubling("main", "m.lib.amount", importOf("m", "middle")), lib);

        assertThatThrownBy(own::build).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("'lib.amount' names two elements").hasMessageContaining("one of the decision model 'main'")
                .hasMessageContaining("and one of the decision model 'lib'");
        assertThatThrownBy(further::build).isInstanceOf(InvalidDecisionTableException.class)
                .hasMessageContaining("'m.lib.amount' names two elements").hasMessageContaining("one of the decision model 'main'")
                .hasMessageContaining("and one of the decision model 'lib'");
    }

    @Test
    void decisions_that_require_each_other_across_models_are_a_cycle() {
        var graph = mutual("total", "a.Total * 2");

        assertThat(graph.canEvaluate("Total")).isFalse();
        assertThat(graph.validationReport().toString()).contains("cycle");
    }

    /** A model that imports itself (#211, the DMN TCK's 1159-prefix-imports, test 17) reads its own elements by the import's name too. */
    @Test
    void a_model_may_import_itself() {
        var self = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="s" name="S" namespace="https://example.com/s">
                  <import name="me" namespace="https://example.com/s" %s/>
                  <decision id="one" name="One"><literalExpression><text>1</text></literalExpression></decision>
                  <decision id="two" name="Two">
                    <informationRequirement><requiredDecision href="https://example.com/s#one"/></informationRequirement>
                    <literalExpression><text>One + me.One</text></literalExpression></decision>
                </definitions>""".formatted(IMPORT);
        var graph = DecisionGraph.builder().model(DmnReader.readModel(stream(self), (namespace, location) -> stream(self)))
                .logValidationReport(false).build();

        assertThat(graph.evaluate("Two", Map.of())).isEqualTo(new java.math.BigDecimal("2"));
    }

    /**
     * A model on a cycle that the imports reach through the cycle before they reach it by another path (#211): the
     * import that closes the cycle holds a model without elements, which must not stand for the model read. R imports A,
     * then B; A reaches X through A2 and A3; X and Y import each other; B imports Y. Reading X reads Y, whose import of X
     * closes the cycle, and B gets that Y; breadth first, Y's import of X comes before A3's.
     */
    @Test
    void a_model_reached_first_through_a_cycle_keeps_its_elements() {
        var models = Map.of(
                "r", chained("r", "a.V + b.V", "a", "b"),
                "a", chained("a", "a2.V + 1", "a2"),
                "a2", chained("a2", "a3.V + 1", "a3"),
                "a3", chained("a3", "x.V + 1", "x"),
                "x", chained("x", "1", "y"),
                "y", chained("y", "x.V + 1", "x"),
                "b", chained("b", "y.V + 1", "y"));
        DmnReader.ImportResolver resolver = (namespace, location) -> stream(models.get(namespace.substring(namespace.lastIndexOf('/') + 1)));
        var model = DmnReader.readModel(stream(models.get("r")), resolver);
        var graph = DecisionGraph.builder().model(model).logValidationReport(false).build();

        assertThat(graph.validationReport().issues()).isEmpty();
        assertThat(graph.evaluate("V", Map.of())).isEqualTo(new java.math.BigDecimal("7"));
        assertThat(model.importedModels().values()).as("every imported model is the one read, with its decision")
                .hasSize(6).allSatisfy(imported -> assertThat(imported.decisions()).hasSize(1));
        assertThat(model.importedModels().keySet()).containsExactly("https://example.com/a", "https://example.com/b", "https://example.com/a2",
                "https://example.com/y", "https://example.com/a3", "https://example.com/x");
    }

    /**
     * A model of the namespace {@code https://example.com/<name>} that imports the models named, each under its name; its
     * one decision, {@code V}, is the text given, and requires each imported {@code V} the text reads.
     */
    private static String chained(String name, String text, String... imports) {
        var xml = new StringBuilder(("<definitions xmlns=\"https://www.omg.org/spec/DMN/20230324/MODEL/\" id=\"%s\" name=\"%s\""
                + " namespace=\"https://example.com/%s\">%n").formatted(name, name, name));
        for (var imported : imports) {
            xml.append("  <import name=\"%s\" namespace=\"https://example.com/%s\" %s/>%n".formatted(imported, imported, IMPORT));
        }
        xml.append("  <decision id=\"v\" name=\"V\">%n".formatted());
        for (var imported : imports) {
            if (text.contains(imported + ".V")) {
                xml.append("    <informationRequirement><requiredDecision href=\"https://example.com/%s#v\"/></informationRequirement>%n"
                        .formatted(imported));
            }
        }
        return xml.append("    <literalExpression><text>%s</text></literalExpression></decision>%n</definitions>".formatted(text)).toString();
    }
}
