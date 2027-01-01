/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.maven.plugin;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.apache.maven.model.Resource;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.apache.maven.project.MavenProject;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.brunopacheco1.praecepta.compiler.Language;
import io.github.brunopacheco1.praecepta.compiler.TypedDecisionsServices;
import io.github.brunopacheco1.praecepta.engine.beans.AggregationOperator;
import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.HitPolicy;

/** The Maven wiring of the generate goal: where files go and what the project learns about them. */
class GenerateMojoTest {

    @TempDir
    Path basedir;

    private MavenProject project;

    @BeforeEach
    void project() throws IOException, URISyntaxException {
        project = new MavenProject();
        project.setFile(basedir.resolve("pom.xml").toFile());
        var rules = Files.createDirectories(basedir.resolve("src/main/rules"));
        for (var name : List.of("fees.csv", "overlapping.csv", "credit.dmn")) {
            Files.copy(Path.of(GenerateMojoTest.class.getResource("/tables/" + name).toURI()), rules.resolve(name));
        }
    }

    @Test
    void writes_sources_and_dmn_and_registers_them_with_the_project() throws Exception {
        var mojo = mojo(List.of(fees("Fees")), "ERROR", "SPDX-FileCopyrightText: Acme");
        mojo.execute();

        var sources = basedir.resolve("target/generated-sources/praecepta/com/acme/rules");
        var resources = basedir.resolve("target/generated-resources/praecepta/com/acme/rules");
        Assertions.assertThat(sources.resolve("Fees.java")).exists();
        Assertions.assertThat(sources.resolve("FeesInput.java")).exists();
        Assertions.assertThat(sources.resolve("FeesOutput.java")).exists();
        Assertions.assertThat(resources.resolve("Fees.dmn")).content().contains("aggregation=\"SUM\"");
        Assertions.assertThat(sources.resolve("Fees.java")).content().startsWith("// SPDX-FileCopyrightText: Acme\n");
        // the typed decisions, for the framework integrations (#191)
        Assertions.assertThat(sources.resolve("FeesDecisions.java")).exists();
        Assertions.assertThat(basedir.resolve("target/generated-resources/praecepta/" + TypedDecisionsServices.PATH)).content()
                .isEqualTo("com.acme.rules.FeesDecisions\n");

        Assertions.assertThat(project.getCompileSourceRoots())
                .contains(basedir.resolve("target/generated-sources/praecepta").toString());
        Assertions.assertThat(project.getResources()).extracting(Resource::getDirectory)
                .contains(basedir.resolve("target/generated-resources/praecepta").toString());
    }

    /** A DMN model whose decisions require one another: a model class, and an input record and a class per decision. */
    @Test
    void a_decision_requirements_graph_generates_a_class_per_decision() throws Exception {
        var credit = new TableConfig(new File("src/main/rules/credit.dmn"), null, null, null, null, List.of(), List.of());
        mojo(List.of(credit), "ERROR", null).execute();

        var sources = basedir.resolve("target/generated-sources/praecepta/com/acme/rules");
        for (var name : List.of("CreditModel", "RiskCategory", "RiskCategoryInput", "CreditLimit", "CreditLimitInput", "MonthlyLimit",
                "MonthlyLimitInput")) {
            Assertions.assertThat(sources.resolve(name + ".java")).exists();
        }
        Assertions.assertThat(basedir.resolve("target/generated-resources/praecepta/com/acme/rules/CreditModel.dmn")).content()
                .contains("<literalExpression");

        // a second execution into the same directories keeps the first one's providers (#191)
        mojo(List.of(fees("Fees")), "ERROR", null).execute();
        Assertions.assertThat(basedir.resolve("target/generated-resources/praecepta/" + TypedDecisionsServices.PATH)).content()
                .isEqualTo("com.acme.rules.CreditModelDecisions\ncom.acme.rules.FeesDecisions\n");

        // the model and a decision of it, compiled apart, would both generate the decision's classes
        var monthly = new TableConfig(new File("src/main/rules/credit.dmn"), null, "Monthly Limit", null, null, List.of(), List.of());
        Assertions.assertThatThrownBy(() -> mojo(List.of(credit, monthly), "ERROR", null).execute())
                .isInstanceOf(MojoFailureException.class)
                .hasMessage("Two tables generate the class MonthlyLimitInput; set <name> on one");
    }

    /**
     * A DMN file whose model uses what Praecepta does not evaluate compiles its decision table alone, and the
     * build says so at info level, once per file however many tables read it, naming the file and the feature.
     */
    @Test
    void a_table_compiled_alone_for_what_praecepta_does_not_evaluate_is_logged_once_per_file() throws Exception {
        Files.writeString(basedir.resolve("src/main/rules/later.dmn"), """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="d" name="d" namespace="n">
                  <decision id="rate" name="Rate"><literalExpression>
                    <text>function(x) external {java: {class: "java.lang.Math", method signature: "abs(double)"}}</text>
                  </literalExpression></decision>
                  <decision id="tier" name="Tier"><decisionTable hitPolicy="FIRST">
                    <input><inputExpression typeRef="number"><text>age</text></inputExpression></input>
                    <output name="tier" typeRef="string"/>
                    <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"any"</text></outputEntry></rule>
                  </decisionTable></decision>
                </definitions>""");
        var tiers = List.of(new TableConfig(new File("src/main/rules/later.dmn"), "Tier", null, null, null, List.of(), List.of()),
                new TableConfig(new File("src/main/rules/later.dmn"), "OtherTier", null, null, null, List.of(), List.of()));
        var infos = new ArrayList<String>();
        var mojo = mojo(tiers, "ERROR", null);
        mojo.setLog(new SystemStreamLog() {
            @Override
            public void info(CharSequence content) {
                infos.add(content.toString());
            }
        });
        mojo.execute();

        Assertions.assertThat(basedir.resolve("target/generated-sources/praecepta/com/acme/rules/OtherTier.java")).exists();
        Assertions.assertThat(infos).filteredOn(line -> line.contains("compiled alone")).singleElement().asString()
                .startsWith(basedir.resolve("src/main/rules/later.dmn") + ": its decision table is compiled alone, "
                        + "without its decision requirements graph, which uses what Praecepta does not evaluate: ")
                .contains("an external function (Java or PMML)");
        Assertions.assertThat(infos).filteredOn(line -> line.startsWith("Compiled table")).hasSize(2);
    }

    /** A package name is no path: one that led out of the output directory would have the build write anywhere. */
    @Test
    void a_package_name_that_is_a_path_fails_the_build_and_writes_nothing() {
        var mojo = mojo(List.of(fees("Fees")), "ERROR", null);
        set(mojo, "packageName", "../../evil");

        Assertions.assertThatThrownBy(mojo::execute).isInstanceOf(MojoFailureException.class)
                .hasMessage("<packageName> is not a package name, such as com.acme.pricing: '../../evil'");
        Assertions.assertThat(basedir.resolve("target")).doesNotExist();
    }

    /**
     * A source the engine rejects, or that uses what Praecepta does not evaluate with no table to compile alone, fails the
     * build as a MojoFailureException, with the engine's message and exception as its cause.
     */
    @Test
    void a_source_the_engine_rejects_fails_the_build() throws Exception {
        Files.writeString(basedir.resolve("src/main/rules/bkm.dmn"), """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="d" name="d" namespace="n">
                  <decision id="rate" name="Rate"><literalExpression>
                    <text>function(x) external {java: {class: "java.lang.Math", method signature: "abs(double)"}}</text>
                  </literalExpression></decision>
                  <decision id="a" name="A"><literalExpression><text>1</text></literalExpression></decision>
                </definitions>""");
        var later = new TableConfig(new File("src/main/rules/bkm.dmn"), null, null, null, null, List.of(), List.of());
        Assertions.assertThatThrownBy(() -> mojo(List.of(later), "ERROR", null).execute())
                .isInstanceOf(MojoFailureException.class)
                .hasMessageContaining("an external function (Java or PMML)")
                .hasRootCauseInstanceOf(io.github.brunopacheco1.praecepta.engine.exceptions.UnsupportedFeatureException.class);

        Files.writeString(basedir.resolve("src/main/rules/broken.dmn"), """
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="d" name="d" namespace="n">
                  <decision id="t" name="T"><decisionTable hitPolicy="FIRST">
                    <input><inputExpression typeRef="number"><text>age</text></inputExpression></input>
                    <output name="tier" typeRef="string"/>
                    <rule><inputEntry><text>&gt; (1</text></inputEntry><outputEntry><text>"any"</text></outputEntry></rule>
                  </decisionTable></decision>
                </definitions>""");
        var broken = new TableConfig(new File("src/main/rules/broken.dmn"), null, null, null, null, List.of(), List.of());
        Assertions.assertThatThrownBy(() -> mojo(List.of(broken), "ERROR", null).execute())
                .isInstanceOf(MojoFailureException.class)
                .hasMessageContaining("rule 1")
                .hasRootCauseInstanceOf(io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException.class);
    }

    @Test
    void skip_writes_nothing() throws Exception {
        var mojo = mojo(List.of(fees("Fees")), "ERROR", null);
        set(mojo, "skip", true);
        mojo.execute();
        Assertions.assertThat(basedir.resolve("target")).doesNotExist();
        Assertions.assertThat(project.getCompileSourceRoots()).isEmpty();
    }

    @Test
    void two_tables_cannot_generate_the_same_class() {
        var mojo = mojo(List.of(fees("Fees"), fees("Fees")), "ERROR", null);
        Assertions.assertThatThrownBy(mojo::execute)
                .isInstanceOf(MojoFailureException.class)
                .hasMessageContaining("Two tables generate the class Fees");
    }

    @Test
    void fail_on_controls_whether_validation_issues_fail_the_build() throws Exception {
        var overlapping = new TableConfig(new File("src/main/rules/overlapping.csv"), "Tier", null, HitPolicy.UNIQUE, null,
                List.of(new ColumnConfig("country", ColumnType.STRING, null, List.of())),
                List.of(new ColumnConfig("tier", ColumnType.STRING, null, List.of())));
        Assertions.assertThatThrownBy(() -> mojo(List.of(overlapping), "ERROR", null).execute())
                .isInstanceOf(MojoFailureException.class)
                .hasMessageContaining("overlap");

        mojo(List.of(overlapping), "NONE", null).execute(); // reported as warnings only
        Assertions.assertThat(basedir.resolve("target/generated-sources/praecepta/com/acme/rules/Tier.java")).exists();

        Assertions.assertThatThrownBy(() -> mojo(List.of(fees("Fees")), "SOMETIMES", null).execute())
                .isInstanceOf(MojoFailureException.class)
                .hasMessageContaining("<failOn> must be ERROR, WARNING or NONE");
    }

    @Test
    void configuration_errors_become_build_failures() {
        Assertions.assertThatThrownBy(() -> mojo(List.of(), "ERROR", null).execute())
                .isInstanceOf(MojoFailureException.class)
                .hasMessageContaining("Configure at least one <table>");
        var missing = new TableConfig(new File("src/main/rules/missing.csv"), null, null, HitPolicy.FIRST, null, List.of(), List.of());
        Assertions.assertThatThrownBy(() -> mojo(List.of(missing), "ERROR", null).execute())
                .isInstanceOf(MojoFailureException.class)
                .hasMessageContaining("does not exist");
    }

    @Test
    void messages_and_generated_files_name_the_maven_plugin_and_its_pom_elements() throws Exception {
        var withoutHitPolicy = new TableConfig(new File("src/main/rules/fees.csv"), "Fees", null, null, null,
                List.of(new ColumnConfig("zone", ColumnType.STRING, null, List.of())),
                List.of(new ColumnConfig("fee", ColumnType.NUMBER, null, List.of())));
        Assertions.assertThatThrownBy(() -> mojo(List.of(withoutHitPolicy), "ERROR", null).execute())
                .isInstanceOf(MojoFailureException.class)
                .hasMessageEndingWith(": <hitPolicy> is required for Excel and CSV tables");
        var withoutSource = new TableConfig(null, "Fees", null, null, null, List.of(), List.of());
        Assertions.assertThatThrownBy(() -> mojo(List.of(withoutSource), "ERROR", null).execute())
                .isInstanceOf(MojoFailureException.class)
                .hasMessage("Every <table> needs a <source>");

        mojo(List.of(fees("Fees")), "ERROR", null).execute();
        Assertions.assertThat(basedir.resolve("target/generated-sources/praecepta/com/acme/rules/Fees.java")).content()
                .startsWith("// Generated by praecepta-maven-plugin from fees.csv. Do not edit.\n");
    }

    /** With {@code <language>KOTLIN</language>}, Kotlin files go where the Java ones would, a compile source root (#105). */
    @Test
    void kotlin_sources_go_to_the_same_compile_source_root() throws Exception {
        var mojo = mojo(List.of(fees("Fees")), "ERROR", null);
        set(mojo, "language", Language.KOTLIN);
        set(mojo, "kotlin", new KotlinConfig());
        mojo.execute();

        var sources = basedir.resolve("target/generated-sources/praecepta/com/acme/rules");
        Assertions.assertThat(sources.resolve("Fees.kt")).content().contains("object Fees {");
        Assertions.assertThat(sources.resolve("FeesDecisions.kt")).exists();
        Assertions.assertThat(sources.resolve("Fees.java")).doesNotExist();
        Assertions.assertThat(basedir.resolve("target/generated-resources/praecepta/" + TypedDecisionsServices.PATH)).content()
                .isEqualTo("com.acme.rules.FeesDecisions\n");
        Assertions.assertThat(project.getCompileSourceRoots())
                .contains(basedir.resolve("target/generated-sources/praecepta").toString());
    }

    /** {@code <java><nullMarked>} annotates the Java sources; with Kotlin, a {@code <java>} block fails the build. */
    @Test
    void the_java_options_apply_to_java_only() throws Exception {
        var mojo = mojo(List.of(fees("Fees")), "ERROR", null);
        set(mojo, "java", new JavaConfig(true));
        mojo.execute();
        Assertions.assertThat(basedir.resolve("target/generated-sources/praecepta/com/acme/rules/FeesInput.java")).content()
                .contains("@org.jspecify.annotations.NullMarked");

        set(mojo, "language", Language.KOTLIN);
        Assertions.assertThatThrownBy(mojo::execute).isInstanceOf(MojoFailureException.class)
                .hasMessage("<java> applies only when <language> is JAVA, not KOTLIN");
    }

    // ---- helpers -------------------------------------------------------------------------------

    /** A COLLECT/SUM table with a relative source, resolved against the project directory by the mojo. */
    private static TableConfig fees(String name) {
        return new TableConfig(new File("src/main/rules/fees.csv"), name, null, HitPolicy.COLLECT, AggregationOperator.SUM,
                List.of(new ColumnConfig("zone", ColumnType.STRING, null, List.of())),
                List.of(new ColumnConfig("fee", ColumnType.NUMBER, null, List.of())));
    }

    /** The mojo as Maven would configure it from a pom. */
    private GenerateMojo mojo(List<TableConfig> tables, String failOn, String fileHeader) {
        var mojo = new GenerateMojo();
        set(mojo, "project", project);
        set(mojo, "packageName", "com.acme.rules");
        set(mojo, "tables", tables);
        set(mojo, "failOn", failOn);
        set(mojo, "fileHeader", fileHeader);
        set(mojo, "outputDirectory", basedir.resolve("target/generated-sources/praecepta").toFile());
        set(mojo, "resourceDirectory", basedir.resolve("target/generated-resources/praecepta").toFile());
        set(mojo, "skip", false);
        return mojo;
    }

    private static void set(Object target, String field, Object value) {
        try {
            var declared = GenerateMojo.class.getDeclaredField(field);
            declared.setAccessible(true);
            declared.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("No field " + field + " on GenerateMojo", e);
        }
    }
}
