/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.gradle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.assertj.core.api.Assertions;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Real Gradle builds (TestKit) of small projects that apply the plugin as users do: by id and version, resolved
 * through its marker from a Maven repository holding this build's artifacts (and Maven Central, for the BOMs that
 * third-party POMs import). Run by the {@code gradle-functional}
 * profile, which fills that repository and names the Gradle version ({@code praecepta.gradle.version}); TestKit
 * downloads that distribution.
 */
class PraeceptaPluginFunctionalTest {

    private static final String GRADLE_VERSION = property("praecepta.gradle.version");

    private static final String VERSION = property("praecepta.version");

    private static final Path REPOSITORY = Path.of(property("praecepta.repository")).toAbsolutePath();

    private static final Path GOLDEN = Path.of(property("praecepta.golden"));

    /** The Kotlin Gradle plugin's version, the Kotlin compiler's of the build. */
    private static final String KOTLIN_VERSION = property("praecepta.kotlin.version");

    private static final String FEES = """
            praecepta {
                packageName = 'com.acme.rules'
                fileHeader = 'Golden test header\\nsecond line'
                tables {
                    register('fees') {
                        source = file('src/main/rules/fees.csv')
                        className = 'Fees'
                        hitPolicy = 'COLLECT'
                        aggregation = 'SUM'
                        inputs {
                            column('zone') { allowedValues = '"islands","mainland"' }
                        }
                        outputs {
                            column('fee') { type = 'NUMBER' }
                        }
                    }
                }
            }
            """;

    /** The list of a build script: a function of the JDK, and one of the project's class, followed by more. */
    private static final String LIST = """
            praecepta.externalFunctions = ['java.lang.Math.max(double,double)', '%s.score(java.lang.String,java.util.List)'%s]
            """;

    /**
     * A model whose decisions call these two functions, the project's by its class, and whose decision table calls none, so that
     * it compiles alone without a list.
     */
    private static final String FUNCTIONS = """
            <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/" id="d" name="Functions" namespace="n">
              <inputData id="price" name="Price"><variable name="Price" typeRef="number"/></inputData>
              <inputData id="account" name="Account"><variable name="Account" typeRef="string"/></inputData>
              <decision id="fee" name="Fee"><variable name="Fee" typeRef="number"/>
                <informationRequirement><requiredInput href="#price"/></informationRequirement>
                <literalExpression>
                  <text>{max: function(a, b) external {java: {class: "java.lang.Math", method signature: "max(double,double)"}},
                    result: max(Price, 100)}.result</text>
                </literalExpression>
              </decision>
              <decision id="risk" name="Risk"><variable name="Risk" typeRef="number"/>
                <informationRequirement><requiredInput href="#account"/></informationRequirement>
                <literalExpression>
                  <text>{score: function(a, b) external {java: {class: "%s", method signature: "score(java.lang.String, java.util.List)"}},
                    result: score(Account, ["A-1", "A-2"])}.result</text>
                </literalExpression>
              </decision>
              <decision id="tier" name="Tier"><informationRequirement><requiredInput href="#price"/></informationRequirement>
                <decisionTable hitPolicy="FIRST">
                <input><inputExpression typeRef="number"><text>Price</text></inputExpression></input>
                <output name="tier" typeRef="string"/>
                <rule><inputEntry><text>-</text></inputEntry><outputEntry><text>"any"</text></outputEntry></rule>
              </decisionTable></decision>
            </definitions>
            """;

    @TempDir
    Path directory;

    /**
     * Publishes the plugin marker next to the artifacts the invoker installed, as the release publishes it to Maven
     * Central. The marker module is built after this one, and its POM is all there is to it.
     */
    @BeforeAll
    static void publish_the_plugin_marker() throws IOException {
        var marker = "io.github.brunopacheco1.praecepta.gradle.plugin";
        var target = REPOSITORY.resolve("io/github/brunopacheco1/praecepta/" + marker + "/" + VERSION + "/" + marker + "-" + VERSION + ".pom");
        Files.createDirectories(target.getParent());
        Files.copy(Path.of(property("praecepta.marker")), target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    @Test
    void a_project_applying_the_plugin_by_id_compiles_and_runs_the_generated_classes() throws IOException {
        var project = project("app", """
                plugins {
                    id 'application'
                    id 'io.github.brunopacheco1.praecepta' version '%s'
                }
                dependencies {
                    implementation 'io.github.brunopacheco1:praecepta-engine:%s'
                }
                application {
                    mainClass = 'app.Main'
                }
                """.formatted(VERSION, VERSION) + FEES);
        write(project.resolve("src/main/java/app/Main.java"), """
                package app;

                import com.acme.rules.Fees;
                import com.acme.rules.FeesInput;

                public class Main {
                    public static void main(String[] args) {
                        System.out.println("fee: " + Fees.evaluate(new FeesInput(FeesInput.Zone.ISLANDS)).orElseThrow().fee());
                    }
                }
                """);

        var result = gradle(project, "run").build();

        Assertions.assertThat(result.task(":generatePraecepta").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        Assertions.assertThat(result.task(":compileJava").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        Assertions.assertThat(result.getOutput()).contains("fee: 17.5");
        Assertions.assertThat(project.resolve("build/resources/main/com/acme/rules/Fees.dmn")).exists();
        // the Maven plugin's golden files, but for the tool they name
        var generated = new TreeMap<String, String>();
        var sources = project.resolve("build/generated/sources/praecepta/java/main/com/acme/rules");
        for (var name : List.of("Fees", "FeesInput", "FeesOutput", "FeesDecisions")) {
            generated.put(name + ".java.txt", Files.readString(sources.resolve(name + ".java"))
                    .replace("praecepta-gradle-plugin", "praecepta-maven-plugin"));
        }
        generated.put("Fees.dmn.txt", Files.readString(project.resolve("build/generated/resources/praecepta/main/com/acme/rules/Fees.dmn")));
        Assertions.assertThat(generated).isEqualTo(read(GOLDEN.resolve("fees")));
    }

    /**
     * Decision tables in the full FEEL language, compiled as a decision requirements graph: FEEL cells, a
     * column computed by its input expression, and output entries of several types, read by a literal expression.
     */
    @Test
    void a_decision_table_in_the_full_feel_language_compiles_and_runs() throws IOException, URISyntaxException {
        var project = project("feel", """
                plugins {
                    id 'application'
                    id 'io.github.brunopacheco1.praecepta' version '%s'
                }
                dependencies {
                    implementation 'io.github.brunopacheco1:praecepta-engine:%s'
                }
                application {
                    mainClass = 'app.Main'
                }
                praecepta {
                    packageName = 'com.acme.feel'
                    tables {
                        register('feel') {
                            source = file('src/main/rules/feel.dmn')
                        }
                    }
                }
                """.formatted(VERSION, VERSION));
        var rules = Files.createDirectories(project.resolve("src/main/rules"));
        Files.copy(Path.of(PraeceptaPluginFunctionalTest.class.getResource("/tables/feel.dmn").toURI()), rules.resolve("feel.dmn"));
        write(project.resolve("src/main/java/app/Main.java"), """
                package app;

                import java.math.BigDecimal;

                import com.acme.feel.Band;
                import com.acme.feel.BandInput;
                import com.acme.feel.Summary;
                import com.acme.feel.SummaryInput;

                public class Main {
                    public static void main(String[] args) {
                        System.out.println("band: " + Band.evaluate(new BandInput(new BigDecimal(30), new BigDecimal(100))));
                        System.out.println("over: " + Band.evaluate(new BandInput(new BigDecimal(30), new BigDecimal(20))));
                        System.out.println("list: " + Band.evaluate(new BandInput(new BigDecimal(10), new BigDecimal(20))));
                        System.out.println("summary: " + Summary.evaluate(new SummaryInput(new BigDecimal(30), new BigDecimal(100))));
                    }
                }
                """);

        var result = gradle(project, "run").build();

        Assertions.assertThat(result.task(":generatePraecepta").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        Assertions.assertThat(result.getOutput()).contains("band: 360", "over: over the limit", "list: [10, 20]", "summary: true");
    }

    @Test
    void the_task_is_up_to_date_and_comes_from_the_build_cache_in_another_directory() throws IOException {
        var cache = directory.resolve("build-cache");
        var first = project("first", javaProject() + FEES);
        cacheIn(first, cache);

        Assertions.assertThat(outcome(gradle(first, "generatePraecepta", "--build-cache").build())).isEqualTo(TaskOutcome.SUCCESS);
        Assertions.assertThat(outcome(gradle(first, "generatePraecepta", "--build-cache").build())).isEqualTo(TaskOutcome.UP_TO_DATE);

        // the same tables elsewhere: the cache key holds the files' names and contents, not their paths
        var second = project("second", javaProject() + FEES);
        cacheIn(second, cache);
        Assertions.assertThat(outcome(gradle(second, "generatePraecepta", "--build-cache").build())).isEqualTo(TaskOutcome.FROM_CACHE);
        Assertions.assertThat(second.resolve("build/generated/sources/praecepta/java/main/com/acme/rules/Fees.java")).exists();

        // a changed table runs it again
        Files.writeString(second.resolve("src/main/rules/fees.csv"), "zone;fee\n;5\nislands;12.5\nmainland;1\n");
        Assertions.assertThat(outcome(gradle(second, "generatePraecepta", "--build-cache").build())).isEqualTo(TaskOutcome.SUCCESS);
    }

    @Test
    void the_configuration_cache_is_stored_and_reused() throws IOException {
        var project = project("cc", javaProject() + FEES);

        var first = gradle(project, "compileJava", "--configuration-cache").build();
        Assertions.assertThat(first.getOutput()).contains("Configuration cache entry stored");
        Assertions.assertThat(outcome(first)).isEqualTo(TaskOutcome.SUCCESS);

        Files.delete(project.resolve("build/generated/sources/praecepta/java/main/com/acme/rules/Fees.java"));
        var second = gradle(project, "compileJava", "--configuration-cache").build();
        Assertions.assertThat(second.getOutput()).contains("Reusing configuration cache");
        Assertions.assertThat(outcome(second)).isEqualTo(TaskOutcome.SUCCESS);
        Assertions.assertThat(project.resolve("build/generated/sources/praecepta/java/main/com/acme/rules/Fees.java")).exists();
    }

    @Test
    void the_kotlin_dsl_takes_the_same_settings() throws IOException {
        var project = directory.resolve("kotlin");
        copyTables(project);
        write(project.resolve("settings.gradle.kts"), """
                pluginManagement {
                    repositories {
                        maven { url = uri("%s") }
                        mavenCentral()
                    }
                }
                rootProject.name = "kotlin"
                """.formatted(REPOSITORY.toUri()));
        write(project.resolve("build.gradle.kts"), """
                plugins {
                    java
                    id("io.github.brunopacheco1.praecepta") version "%s"
                }
                praecepta {
                    packageName = "com.acme.pricing"
                    failOn = "error"
                    tables {
                        register("discount") {
                            source = file("src/main/rules/discount.csv")
                            hitPolicy = "FIRST"
                            inputs {
                                column("country") { allowedValues = "\\"PT\\",\\"ES\\",\\"FR\\"" }
                                column("age") { type = "NUMBER"; allowedValues = "[0..120]" }
                                column("since") { type = "DATE" }
                            }
                            outputs {
                                column("discount") { type = "NUMBER" }
                                column("tier")
                            }
                        }
                        register("offers") {
                            source = file("src/main/rules/nationalities.csv")
                            className = "Offer"
                            hitPolicy = "PRIORITY"
                            inputs {
                                column("nationalities") { list = true }
                                column("ages") { type = "NUMBER"; list = true }
                            }
                            outputs {
                                column("offer") { priority = listOf("iberian", "senior", "standard") }
                            }
                        }
                        // an Excel workbook: Apache POI runs in the plugin's class loader
                        register("matrix") {
                            source = file("src/main/rules/matrix.xlsx")
                            hitPolicy = "FIRST"
                            inputs {
                                column("inputOne")
                                column("inputTwo")
                            }
                            outputs {
                                column("output")
                            }
                        }
                    }
                }
                """.formatted(VERSION));

        var result = gradle(project, "generatePraecepta").build();

        Assertions.assertThat(outcome(result)).isEqualTo(TaskOutcome.SUCCESS);
        var sources = project.resolve("build/generated/sources/praecepta/java/main/com/acme/pricing");
        Assertions.assertThat(sources.resolve("DiscountInput.java")).content()
                .contains("public record DiscountInput(Country country, java.math.BigDecimal age, java.time.LocalDate since)");
        Assertions.assertThat(sources.resolve("OfferInput.java")).content()
                .contains("java.util.List<java.lang.String> nationalities, java.util.List<java.math.BigDecimal> ages");
        Assertions.assertThat(project.resolve("build/generated/resources/praecepta/main/com/acme/pricing/Offer.dmn")).content()
                .contains("hitPolicy=\"PRIORITY\"");
        Assertions.assertThat(project.resolve("build/generated/resources/praecepta/main/com/acme/pricing/Matrix.dmn")).content()
                .contains("<text>\"TEST2\"</text>", "<text>\"rule3\"</text>");
    }

    @Test
    void validation_issues_fail_the_build_at_fail_on_and_are_logged_below_it() throws IOException {
        var tiers = """
                praecepta {
                    packageName = 'com.acme.rules'
                    failOn = '%s'
                    tables {
                        register('tiers') {
                            source = file('src/main/rules/overlapping.csv')
                            className = 'Tier'
                            hitPolicy = 'UNIQUE'
                            inputs { column('country') }
                            outputs { column('tier') }
                        }
                    }
                }
                """;
        var failing = project("failing", javaProject() + tiers.formatted("ERROR"));
        var failure = gradle(failing, "generatePraecepta").buildAndFail();
        Assertions.assertThat(failure.task(":generatePraecepta").getOutcome()).isEqualTo(TaskOutcome.FAILED);
        Assertions.assertThat(failure.getOutput()).contains("Table 'overlapping'", "UNIQUE");

        var warning = project("warning", javaProject() + tiers.formatted("NONE"));
        var success = gradle(warning, "generatePraecepta").build();
        Assertions.assertThat(success.getOutput()).contains("Tier: ERROR rules [0, 1] both match some inputs (UNIQUE)");
    }

    /**
     * A DMN file whose model uses what Praecepta does not evaluate compiles its decision table alone, and the
     * build says so at lifecycle level, shown without {@code --info}, once per file however many tables read it.
     */
    @Test
    void a_table_compiled_alone_for_what_praecepta_does_not_evaluate_is_logged_once_per_file() throws IOException {
        var project = project("later", javaProject() + """
                praecepta {
                    packageName = 'com.acme.rules'
                    tables {
                        register('tier') { source = file('src/main/rules/later.dmn') }
                        register('other') {
                            source = file('src/main/rules/later.dmn')
                            className = 'OtherTier'
                        }
                    }
                }
                """);
        write(project.resolve("src/main/rules/later.dmn"), """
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

        var result = gradle(project, "generatePraecepta").build();

        Assertions.assertThat(project.resolve("build/generated/sources/praecepta/java/main/com/acme/rules/OtherTier.java")).exists();
        Assertions.assertThat(result.getOutput().lines().filter(line -> line.contains("compiled alone"))).singleElement().asString()
                .endsWith("later.dmn: its decision table is compiled alone, without its decision requirements graph, which "
                        + "uses what Praecepta does not evaluate: Decision 'Rate': its literal expression uses an external function (Java or "
                        + "PMML), which Praecepta does not evaluate, by design");
    }

    @Test
    void the_skip_property_writes_nothing() throws IOException {
        var project = project("skip", javaProject() + FEES);

        var result = gradle(project, "compileJava", "-Ppraecepta.skip=true").build();

        Assertions.assertThat(result.getOutput()).contains("Skipping Praecepta table generation");
        Assertions.assertThat(project.resolve("build/generated/sources/praecepta/java/main/com/acme/rules/Fees.java")).doesNotExist();
    }

    /**
     * With the Kotlin plugin applied, Kotlin sources join the main source set's Kotlin sources, which compileKotlin
     * compiles after the task, and a Kotlin application runs them (#105). The sources are the compiler's golden files.
     */
    @Test
    void a_kotlin_project_compiles_and_runs_the_generated_kotlin() throws IOException {
        var project = project("kotlin-app", """
                plugins {
                    id 'org.jetbrains.kotlin.jvm' version '%s'
                    id 'application'
                    id 'io.github.brunopacheco1.praecepta' version '%s'
                }
                dependencies {
                    implementation 'io.github.brunopacheco1:praecepta-engine:%s'
                }
                application {
                    mainClass = 'app.MainKt'
                }
                praecepta {
                    language = 'KOTLIN'
                    kotlin { }
                }
                """.formatted(KOTLIN_VERSION, VERSION, VERSION) + FEES);
        write(project.resolve("src/main/kotlin/app/Main.kt"), """
                package app

                import com.acme.rules.Fees
                import com.acme.rules.FeesInput

                fun main() {
                    println("fee: " + Fees.evaluate(FeesInput(FeesInput.Zone.ISLANDS))?.fee)
                }
                """);

        var result = gradle(project, "run").build();

        Assertions.assertThat(result.task(":generatePraecepta").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        Assertions.assertThat(result.task(":compileKotlin").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        Assertions.assertThat(result.getOutput()).contains("fee: 17.5");
        var generated = new TreeMap<String, String>();
        var sources = project.resolve("build/generated/sources/praecepta/kotlin/main/com/acme/rules");
        for (var name : List.of("Fees", "FeesInput", "FeesOutput", "FeesDecisions")) {
            generated.put(name + ".kt.txt", Files.readString(sources.resolve(name + ".kt"))
                    .replace("praecepta-gradle-plugin", "praecepta-maven-plugin"));
        }
        generated.put("Fees.dmn.txt", Files.readString(project.resolve("build/generated/resources/praecepta/main/com/acme/rules/Fees.dmn")));
        Assertions.assertThat(generated).isEqualTo(read(GOLDEN.resolve("kotlin-fees")));
    }

    /**
     * Java functions that models call (#250), of the JDK and of the project, in one project as its list changes: the task and
     * the compilation run again only then, with the configuration cache, and without the list the class that calls them is gone.
     */
    @Test
    void a_project_s_models_call_the_java_functions_it_lists() throws IOException {
        var build = """
                plugins {
                    id 'application'
                    id 'io.github.brunopacheco1.praecepta' version '%s'
                }
                dependencies {
                    implementation 'io.github.brunopacheco1:praecepta-engine:%s'
                }
                application {
                    mainClass = 'app.Main'
                }
                tasks.withType(JavaCompile).configureEach { options.compilerArgs += ['-Xlint:all', '-Werror'] }
                praecepta {
                    packageName = 'com.acme.rules'
                    tables {
                        register('fees') { source = file('src/main/rules/functions.dmn') }
                    }
                }
                """.formatted(VERSION, VERSION);
        var project = project("functions", build + LIST.formatted("app.Main$Rules", ""));
        write(project.resolve("src/main/rules/functions.dmn"), FUNCTIONS.formatted("app.Main$Rules"));
        write(project.resolve("src/main/java/app/Main.java"), """
                package app;

                import java.math.BigDecimal;
                import java.util.List;

                import com.acme.rules.Fee;
                import com.acme.rules.FeeInput;
                import com.acme.rules.PraeceptaFunctions;
                import com.acme.rules.Risk;
                import com.acme.rules.RiskInput;

                public final class Main {
                    private Main() {
                    }

                    public static final class Rules {
                        private Rules() {
                        }

                        public static int score(String account, List<?> blocked) {
                            return blocked.contains(account) ? 100 : 0;
                        }
                    }

                    public static void main(String[] args) {
                        System.out.println("fee: " + Fee.evaluate(new FeeInput(new BigDecimal(250))));
                        System.out.println("risk: " + Risk.evaluate(new RiskInput("A-2")));
                        System.out.println("functions: " + PraeceptaFunctions.functions().names().size());
                    }
                }
                """);

        Assertions.assertThat(gradle(project, "run", "--configuration-cache").build().getOutput()).contains("fee: 250", "risk: 100", "functions: 2");
        var unchanged = gradle(project, "compileJava", "--configuration-cache").build();
        Assertions.assertThat(outcome(unchanged)).isEqualTo(TaskOutcome.UP_TO_DATE);
        Assertions.assertThat(unchanged.task(":compileJava").getOutcome()).isEqualTo(TaskOutcome.UP_TO_DATE);

        // a function that does not exist as listed, for which Java calls another: each time, until the list is corrected
        write(project.resolve("build.gradle"), build + LIST.formatted("app.Main$Rules", ", 'java.lang.Math.sqrt(int)'"));
        for (int i = 0; i < 2; i++) {
            var wrong = gradle(project, "compileJava", "--configuration-cache").buildAndFail();
            Assertions.assertThat(wrong.task(":compileJava").getOutcome()).isEqualTo(TaskOutcome.FAILED);
            Assertions.assertThat(wrong.getOutput()).contains("Functions of 'externalFunctions' do not exist as listed:",
                    "java.lang.Math.sqrt(int): java.lang.Math has no static method sqrt with exactly these parameter types");
        }

        write(project.resolve("build.gradle"), build + "praecepta.externalFunctions = []\n");
        Assertions.assertThat(gradle(project, "compileJava").buildAndFail().getOutput()).contains("add it to 'externalFunctions'");

        write(project.resolve("build.gradle"), build);
        var without = gradle(project, "compileJava").buildAndFail();
        Assertions.assertThat(without.getOutput()).contains("its decision table is compiled alone");
        Assertions.assertThat(without.task(":compileJava").getOutcome()).isEqualTo(TaskOutcome.FAILED);
        Assertions.assertThat(project.resolve("build/generated/sources/praecepta/java/main/com/acme/rules/PraeceptaFunctions.java")).doesNotExist();
        Assertions.assertThat(project.resolve("build/generated/sources/praecepta/java/main/com/acme/rules/Tier.java")).exists();
    }

    /** The class that calls the functions is Java in a Kotlin project too, and calls a function of the project's Kotlin (#250). */
    @Test
    void a_kotlin_project_s_models_call_the_kotlin_functions_it_lists() throws IOException {
        var project = project("kotlin-functions", """
                plugins {
                    id 'org.jetbrains.kotlin.jvm' version '%s'
                    id 'application'
                    id 'io.github.brunopacheco1.praecepta' version '%s'
                }
                dependencies {
                    implementation 'io.github.brunopacheco1:praecepta-engine:%s'
                }
                application {
                    mainClass = 'app.MainKt'
                }
                praecepta {
                    packageName = 'com.acme.rules'
                    language = 'KOTLIN'
                    tables {
                        register('fees') { source = file('src/main/rules/functions.dmn') }
                    }
                }
                """.formatted(KOTLIN_VERSION, VERSION, VERSION) + LIST.formatted("app.MainKt", ""));
        write(project.resolve("src/main/rules/functions.dmn"), FUNCTIONS.formatted("app.MainKt"));
        write(project.resolve("src/main/kotlin/app/Main.kt"), """
                package app

                import com.acme.rules.PraeceptaFunctions
                import com.acme.rules.Risk
                import com.acme.rules.RiskInput

                fun score(account: String?, blocked: List<*>?): Int = if (blocked.orEmpty().contains(account)) 100 else 0

                fun main() {
                    println("risk: " + Risk.evaluate(RiskInput("A-2")))
                    println("functions: " + PraeceptaFunctions.functions().names().size)
                }
                """);

        var result = gradle(project, "run", "--configuration-cache").build();

        Assertions.assertThat(result.task(":compileKotlin").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        Assertions.assertThat(result.task(":compileJava").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        Assertions.assertThat(result.getOutput()).contains("risk: 100", "functions: 2");
    }

    /** What a task registered by hand writes is checked too, in the source set it belongs to. */
    @Test
    void the_functions_of_a_task_registered_by_hand_are_checked() throws IOException {
        var project = project("by-hand", javaProject() + FEES + """
                def own = tasks.register('own', io.github.brunopacheco1.praecepta.gradle.GeneratePraecepta) {
                    packageName = 'com.acme.own'
                    failOn = 'ERROR'
                    language = 'JAVA'
                    skip = false
                    externalFunctions = ['java.lang.Math.sqrt(int)']
                    sourceDirectory = layout.buildDirectory.dir('own/java')
                    resourceDirectory = layout.buildDirectory.dir('own/resources')
                }
                sourceSets.test.java.srcDir(own.flatMap { it.sourceDirectory })
                """);

        var result = gradle(project, "compileTestJava").buildAndFail();

        Assertions.assertThat(result.task(":compileJava").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        Assertions.assertThat(result.task(":compileTestJava").getOutcome()).isEqualTo(TaskOutcome.FAILED);
        Assertions.assertThat(result.getOutput()).contains("Functions of 'externalFunctions' do not exist as listed:");
    }

    // ---- helpers -------------------------------------------------------------------------------

    private static String javaProject() {
        return """
                plugins {
                    id 'java'
                    id 'io.github.brunopacheco1.praecepta' version '%s'
                }
                dependencies {
                    implementation 'io.github.brunopacheco1:praecepta-engine:%s'
                }
                """.formatted(VERSION, VERSION);
    }

    /** A Groovy DSL project with the test tables under src/main/rules, resolving from the test repository. */
    private Path project(String name, String buildScript) throws IOException {
        var project = directory.resolve(name);
        copyTables(project);
        write(project.resolve("settings.gradle"), """
                pluginManagement {
                    repositories {
                        maven { url = uri('%1$s') }
                        mavenCentral()
                    }
                }
                dependencyResolutionManagement {
                    repositories {
                        maven { url = uri('%1$s') }
                        mavenCentral()
                    }
                }
                rootProject.name = '%2$s'
                """.formatted(REPOSITORY.toUri(), name));
        write(project.resolve("build.gradle"), buildScript);
        return project;
    }

    private static void cacheIn(Path project, Path cache) throws IOException {
        Files.writeString(project.resolve("settings.gradle"), """
                buildCache {
                    local { directory = file('%s') }
                }
                """.formatted(cache.toUri().getPath()), java.nio.file.StandardOpenOption.APPEND);
    }

    private static void copyTables(Path project) throws IOException {
        var rules = Files.createDirectories(project.resolve("src/main/rules"));
        for (var name : List.of("fees.csv", "overlapping.csv", "discount.csv", "nationalities.csv", "matrix.xlsx")) {
            try {
                Files.copy(Path.of(PraeceptaPluginFunctionalTest.class.getResource("/tables/" + name).toURI()), rules.resolve(name));
            } catch (URISyntaxException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static GradleRunner gradle(Path project, String... arguments) {
        var args = new ArrayList<>(List.of(arguments));
        args.add("--stacktrace");
        // a deprecation the plugin causes would break it in the next major Gradle release
        args.add("--warning-mode=fail");
        return GradleRunner.create()
                .withGradleVersion(GRADLE_VERSION)
                .withProjectDir(project.toFile())
                .withArguments(args);
    }

    private static TaskOutcome outcome(BuildResult result) {
        return result.task(":generatePraecepta").getOutcome();
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private static Map<String, String> read(Path directory) throws IOException {
        var files = new TreeMap<String, String>();
        try (var stream = Files.list(directory)) {
            stream.forEach(file -> {
                try {
                    files.put(file.getFileName().toString(), Files.readString(file, StandardCharsets.UTF_8));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        }
        return files;
    }

    private static String property(String name) {
        var value = System.getProperty(name);
        if (value == null) {
            throw new IllegalStateException("Run the functional tests with -P gradle-functional, which sets " + name);
        }
        return value;
    }
}
