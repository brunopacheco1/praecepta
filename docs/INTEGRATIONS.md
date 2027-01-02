<!--
SPDX-FileCopyrightText: Bruno Pacheco

SPDX-License-Identifier: Apache-2.0
-->

# Integrations

How to use Praecepta from your build tool or framework. All integrations behave alike: a table means the
same everywhere, and an invalid table fails the same way.

| You use | Add | Tables are checked |
|---|---|---|
| Maven 3.9+ | [`praecepta-maven-plugin`](#maven-plugin) | when the project builds |
| Gradle 8.5+ | [plugin `io.github.brunopacheco1.praecepta`](#gradle-plugin) | when the project builds |
| Spring Boot 4 | [`praecepta-spring-boot4-starter`](#spring-boot) | when the application starts |
| Micronaut 4.6+ | [`praecepta-micronaut4`](#micronaut) | when the application starts |
| Micronaut 5.1+ | [`praecepta-micronaut5`](#micronaut) | when the application starts |
| Quarkus 3.40+ | [`praecepta-quarkus3`](#quarkus) | when Quarkus builds the application |
| Quarkus 4 | [`praecepta-quarkus4`](#quarkus) | when Quarkus builds the application |
| Another framework, or none | [`praecepta-integration`](#without-a-framework) | when you call it |
| Kotlin, tables in code | [`praecepta-kotlin`](#kotlin-dsl) | when the engine is built |
| Camunda 7, to move its DMN files | [`praecepta-camunda7`](#files-from-camunda-7) | when you convert them |
| GraalVM | nothing | see [native images](#native-images) |

Every module needs Java 21 or later. All are on Maven Central under the groupId
`io.github.brunopacheco1`, with the same version. The Gradle plugin is on the Gradle Plugin Portal too.

The website has a guide for each build plugin and framework, from a first example to every setting: the
[Maven plugin](https://bruno.pacheco.lu/praecepta/maven-plugin/), the
[Gradle plugin](https://bruno.pacheco.lu/praecepta/gradle-plugin/),
[Spring Boot](https://bruno.pacheco.lu/praecepta/spring-boot/), [Micronaut](https://bruno.pacheco.lu/praecepta/micronaut/)
and [Quarkus](https://bruno.pacheco.lu/praecepta/quarkus/). This page stays the reference they are written from.

Each framework module is named after the framework major it supports, and a later major gets a module of
its own. [GOVERNANCE.md](../GOVERNANCE.md#what-is-supported) has the support policy. CI tests each module at
the oldest version it supports and at the latest of its line, every week and on every change to it
(`framework-versions.yml`): the module as released, run on that version.

| Module | Framework versions | Java | The vendor's support of that line |
|---|---|---|---|
| `praecepta-spring-boot4-starter` | Spring Boot 4.0.0 to the latest 4.x | 21 or later | open-source support of 4.0 until 31 December 2026, of 4.2 until 31 December 2027 |
| `praecepta-micronaut4` | Micronaut 4.6.0 to the latest 4.x (platform versions) | 21 or later | active support ended on 13 May 2026, when Micronaut 5 came out |
| `praecepta-micronaut5` | Micronaut 5.1.0 to the latest 5.x (platform versions) | 25 or later, as Micronaut 5 needs | supported |
| `praecepta-quarkus3` (and `praecepta-quarkus3-deployment`, which Quarkus adds to its build) | Quarkus 3.40.0 to the latest 3.x | 21 or later | 3.40 is a long-term support release, until 30 September 2027 |
| `praecepta-quarkus4` (and `praecepta-quarkus4-deployment`) | Quarkus 4.0.0 to the latest 4.x | 21 or later | each 4.x release until the next |

The support dates are the vendors' as [endoflife.date](https://endoflife.date) gave them on 29 November
2026. Micronaut 4 needs 4.6 or later, and Micronaut 5 needs 5.1 or later, because the modules' bean definitions
are written by the compiler of Micronaut 4.10 and 5.2, which older runtimes do not read. Quarkus 3 needs 3.40 or later because the module's build steps use
API that 3.40 added, so the 3.33 long-term support release is not supported.

There are two ways to use tables, and you can mix them:
- **Build plugins** compile Excel, CSV and DMN tables into typed Java classes. Your application ships
  only `praecepta-engine`.
- **Framework integrations** load DMN files when the application starts and give you one engine per
  decision, which takes and returns maps of text.

The generated classes are the faster per decision, 1.1 to 2.1 times as fast as maps read at runtime on the published
[benchmarks](https://bruno.pacheco.lu/praecepta/performance/#modes) (the most on a table whose value lists become
enums). They do not start faster: both read the DMN document when they load. Runtime loading is for DMN that changes
without a build.

In a Spring Boot, Micronaut or Quarkus application you can use the generated classes too, with or without the
framework module: see [typed decisions in a framework application](#typed-decisions-in-a-framework-application).

## Build plugins

### Maven plugin
```xml
<plugin>
  <groupId>io.github.brunopacheco1</groupId>
  <artifactId>praecepta-maven-plugin</artifactId>
  <version>0.17.0</version>
  <executions><execution><goals><goal>generate</goal></goals></execution></executions>
  <configuration>
    <packageName>com.acme.pricing</packageName>
    <tables>
      <table>
        <source>src/main/rules/discount.xlsx</source>
        <hitPolicy>FIRST</hitPolicy>
        <inputs>
          <input><name>country</name><allowedValues>"PT","ES","FR"</allowedValues></input>
          <input><name>age</name><type>NUMBER</type></input>
        </inputs>
        <outputs>
          <output><name>discount</name><type>NUMBER</type></output>
        </outputs>
      </table>
      <table>
        <!-- DMN files carry their own hit policy, columns and value lists -->
        <source>src/main/rules/shipping.dmn</source>
      </table>
    </tables>
  </configuration>
</plugin>
```

For each table, the `generate` goal:
1. loads it from Excel, CSV or DMN;
2. validates it, and fails the build on issues at `<failOn>` (`ERROR` by default, `WARNING` or `NONE`);
3. writes it as a DMN resource next to the generated classes;
4. generates a `<Name>Input` record, a `<Name>Output` record and a `<Name>` class that evaluates the
   table.

```java
Optional<DiscountOutput> discount = Discount.evaluate(new DiscountInput(DiscountInput.Country.PT, new BigDecimal(30)));
```

- A single-hit table or an aggregation returns an `Optional`. A multi-hit table returns a `List`.
- `Discount.validationReport()` gives the build-time findings, and `Discount.engine()` the engine.
- Generated code carries no licence header. Set `<fileHeader>` to add your own.

Settings: `packageName`, `failOn`, `fileHeader`, `language` (`JAVA` or `KOTLIN`, see
[Kotlin](#kotlin-in-generated-code)), `skip`; `externalFunctions`, the
[Java functions that models may call](GUIDE.md#java-functions-a-model-calls), which needs the goal `check-functions` too;
the options of one language in a block of its own, `<java>` (`nullMarked`, see
[null safety](#null-safety-in-generated-code)) and `<kotlin>` (none yet); per table `source`,
`name`, `decision`, `hitPolicy`, `aggregation`; per column `name`, `type`, `allowedValues`, `priority`, `list`.
A block of a language other than `language` fails the build rather than being ignored.

Generated Java types:

| Column | Java type |
|---|---|
| STRING | `String`, or an enum when the column has a value list |
| NUMBER | `BigDecimal` |
| DATE | `LocalDate` |
| TIME | `LocalTime`; `OffsetTime` when every value written for the column has an offset; the engine's `ZonedTime` when values have zone ids |
| DATE_TIME | `LocalDateTime`; `ZonedDateTime` when every value written for the column has a zone |
| durations | `Duration` or `Period` |
| a list input (`<list>true</list>`, or a DMN collection) | `java.util.List` of its type |

A time or date-time column that mixes values with and without a zone fails the build.

### Gradle plugin
The Gradle plugin does what the Maven plugin does, with the same settings and the same generated files.

```kotlin
// build.gradle.kts
plugins {
    java
    id("io.github.brunopacheco1.praecepta") version "0.17.0"
}

dependencies {
    implementation("io.github.brunopacheco1:praecepta-engine:0.17.0")
}

praecepta {
    packageName = "com.acme.pricing"
    tables {
        register("discount") {
            source = file("src/main/rules/discount.xlsx")
            hitPolicy = "FIRST"
            inputs {
                column("country") { allowedValues = "\"PT\",\"ES\",\"FR\"" }
                column("age") { type = "NUMBER" }
            }
            outputs {
                column("discount") { type = "NUMBER" }
            }
        }
        register("shipping") { source = file("src/main/rules/shipping.dmn") }
    }
}
```

- The `generatePraecepta` task writes classes to `build/generated/sources/praecepta/java/main` (`kotlin/main`
  with `language = "KOTLIN"`) and DMN resources to `build/generated/resources/praecepta/main`. Both belong to the
  `main` source set; with the Kotlin plugin, the sources are the `main` source set's Kotlin sources too
  ([Kotlin](#kotlin-in-generated-code)).
- A language's options go in a block of their own: `java { nullMarked = true }`, `kotlin { }`.
- The task is cacheable and works with the configuration cache.
- With `externalFunctions`, the [Java functions that models may call](GUIDE.md#java-functions-a-model-calls), every Java
  compilation ends by checking that they exist as listed.
- One setting differs from Maven: `name` is the name you register a table under, so `className` names the
  generated class.

The [plugin's page](https://bruno.pacheco.lu/praecepta/gradle-plugin/) lists every setting.

### Decision graphs in generated code
When a DMN file's decisions require one another, or are not decision tables, the plugins compile the file
as a [decision requirement graph](GUIDE.md#decision-requirement-graphs). They compile
[a table that needs its model](#a-table-that-needs-its-model) as a graph of that one decision, whose classes are named as
the table's would be:

```java
BigDecimal monthly = MonthlyLimit.evaluate(new MonthlyLimitInput(new BigDecimal(30), new BigDecimal(1200)));  // 200
String risk = RiskCategory.evaluate(new RiskCategoryInput(new BigDecimal(30)));                              // "Low"
DecisionGraph graph = CreditModel.graph();     // the whole graph
```

- **`<Model>Model`** (here `CreditModel`) loads the DMN once and holds the `DecisionGraph`, its
  `validationReport()` and a record for each structured input data.
- **Per decision**, `<Decision>Input` holds the input data the decision needs, and `<Decision>.evaluate`
  returns its value as a Java type: `String`, `BigDecimal`, `Boolean`, `LocalDate`, `Duration`, `Period`,
  a `List`, or a `<Decision>Output` record for a context (a `Map<String, Object>` where the model types it `context` and
  declares no entry). A date and time is a `TemporalAccessor` and a
  time an `Object`, because a FEEL value of those types may have a zone or not.
- `<decision>` compiles one decision of the file.
- The plugins find imported models beside the file, by `locationURI` or by namespace.
- A file that defines an external function is not a graph Praecepta evaluates. The plugins compile its
  decision table alone and log one line that says so. Without a table, the build fails. If it is a function in Java,
  [set `externalFunctions`](GUIDE.md#java-functions-a-model-calls), and the file is compiled as any other.

### Null safety in generated code
Praecepta's API is annotated with [JSpecify](https://jspecify.dev): every package is `@NullMarked`, and a value
that may be null is `@Nullable` (a missing input, a decision's value, a FEEL value). Kotlin sees `String?` where a
value may be null and `String` where it may not, instead of the platform type `String!`, and NullAway or IntelliJ
check your Java code the same way. JSpecify is an optional dependency of the engine: your application does not
get the jar, and does not need it. Kotlin and javac read the annotations from Praecepta's class files without it.

The generated classes carry the annotations only when you ask, because they then need the jar to compile:

| | Maven | Gradle |
|---|---|---|
| Setting | `<java><nullMarked>true</nullMarked></java>` | `java { nullMarked = true }` |
| Dependency | `org.jspecify:jspecify:1.0.1`, scope `provided` | `compileOnly("org.jspecify:jspecify:1.0.1")` |

With it, each generated class is `@NullMarked`, and every input and output record component, a decision's
value and a list's elements are `@Nullable`, as each may be missing: `DiscountInput(null, null)` compiles in
Kotlin, and `Discount.evaluate(input).get().discount()` is a `BigDecimal?`. A table's `Optional` and `List`
results are never null. Without it, the generated code references nothing beyond the engine. A Spring Boot 4
application already has JSpecify through Spring Framework.

`nullMarked` is a Java option: Kotlin sources ([below](#kotlin-in-generated-code)) say what may be null in their
types, without annotations, so it has no meaning there, and setting it with `language` `KOTLIN` fails the build.

### Kotlin in generated code
With `language` set to `KOTLIN`, the plugins generate Kotlin instead of Java, from the same tables and with the
same names, packages and DMN resources:

```kotlin
val discount: DiscountOutput? = Discount.evaluate(DiscountInput(DiscountInput.Country.PT, BigDecimal(30), null))
val offers: List<OfferOutput> = Offer.evaluate(OfferInput(nationalities = listOf("PT", "BR"), ages = null))  // multi-hit
```

| Java | Kotlin |
|---|---|
| `DiscountInput` and `DiscountOutput` records | `data class`es, one nullable property per column: any input or output may be missing |
| an enum for a value list | an `enum class`, with the value as written in the table as `value` |
| the `Discount` class of static methods | `object Discount`, with `evaluate`, `engine()`, `validationReport()` and `decision()` |
| `Optional<DiscountOutput>` from a single-hit table or an aggregation | `DiscountOutput?`: null when no rule matches |
| `List<DiscountOutput>` from a multi-hit table | `List<DiscountOutput>` |
| `java.util.List<String>` for a list input | `List<String?>?`, as a FEEL list may hold null |
| a graph decision's value, which may be FEEL's null | the same type, nullable: `BigDecimal?`, `PricingOutput?` |
| `DiscountDecisions`, the provider of the typed decisions | a `class` (not an `object`), so `ServiceLoader` creates it |

- The value types are the Java ones: `BigDecimal`, `LocalDate`, `OffsetTime`, `ZonedDateTime`, the engine's
  `ZonedTime`, `Duration`, `Period`, with the same rules as in the table above. A graph's model is an `object`
  (`CreditModel`), and each context a `data class`.
- **Names.** A column, input data or component named by one of Kotlin's hard keywords gets a trailing
  underscore, as a Java keyword does in Java: `in` becomes `in_`, `when` `when_`, `fun` `fun_` (also `as`, `is`,
  `object`, `typealias`, `typeof`, `val`), so no generated name needs backticks. Only a package with a keyword in
  its name, which you choose, is written with backticks: ``package com.acme.`in` ``.
- `java` options such as `nullMarked` apply to Java only; the `kotlin` block has no options yet.
- The generated code needs `praecepta-engine` and Kotlin's standard library at runtime, which a Kotlin project
  has already.
- The Quarkus extensions take the same `language` and `java.null-marked` per declared table, but generate no
  classes, so the setting changes no engine there.

**Maven.** The Kotlin files go to `target/generated-sources/praecepta`, which the plugin adds to the project's
compile source roots. `kotlin-maven-plugin` compiles every compile source root, so it needs no `<sourceDirs>` for
them; declare it after `praecepta-maven-plugin` as usual:

```xml
<plugin>
  <groupId>io.github.brunopacheco1</groupId>
  <artifactId>praecepta-maven-plugin</artifactId>
  <version>0.17.0</version>
  <executions><execution><goals><goal>generate</goal></goals></execution></executions>
  <configuration>
    <packageName>com.acme.pricing</packageName>
    <language>KOTLIN</language>
    <tables>...</tables>
  </configuration>
</plugin>
<plugin>
  <groupId>org.jetbrains.kotlin</groupId>
  <artifactId>kotlin-maven-plugin</artifactId>
  <version>${kotlin.version}</version>
  <executions>
    <execution><id>compile</id><goals><goal>compile</goal></goals></execution>
    <execution><id>test-compile</id><goals><goal>test-compile</goal></goals></execution>
  </executions>
</plugin>
```

If your build sets `<sourceDirs>` on `kotlin-maven-plugin`, add `${project.build.directory}/generated-sources/praecepta`
to them.

If `externalFunctions` lists a function written in Kotlin in the same module, `kotlin-maven-plugin` must compile before
`maven-compiler-plugin`, as the class that calls the functions is Java: give its `compile` execution
`<phase>process-sources</phase>`, and the build `<sourceDirectory>src/main/kotlin</sourceDirectory>`. A top-level function
`score` in `Fraud.kt` is listed as `com.acme.FraudKt.score(java.lang.String)`. One in an object or a companion object needs
`@JvmStatic`, and is listed under the object, or the class that has the companion: `com.acme.Fraud.score(java.lang.String)`.

**Gradle.** With the Kotlin plugin applied, the plugin adds its source directory,
`build/generated/sources/praecepta/kotlin/main`, to the `main` source set's Kotlin sources, so `compileKotlin`
runs `generatePraecepta` first. Nothing else is needed:

```kotlin
plugins {
    kotlin("jvm") version "2.5.0"
    id("io.github.brunopacheco1.praecepta") version "0.17.0"
}

praecepta {
    packageName = "com.acme.pricing"
    language = "KOTLIN"
    tables { register("discount") { source = file("src/main/rules/discount.dmn") } }
}
```

## Frameworks
The three framework integrations share one core, `praecepta-integration`, so they behave alike:

- **Location.** They load every DMN file under `rules/` on the class path, such as
  `src/main/resources/rules/discount.dmn`.
- **One engine per decision table**, injected by the decision's name (its DMN `name`, or its `id` when it
  has none). Its type is `PraeceptaEngine<Map<String, String>, Map<String, String>>`.
- **One `Decisions` bean** evaluates every decision by name:
  `decisions.evaluate("Discount", Map.of("country", "PT"))`. It also gives `names()`,
  `get("Discount").report()` and `describe()`.
- **Inputs** map column names to values as text: `"42"`, `"2025-01-31"`, `"08:30Z"`, `["PT", "BR"]` for a
  list column. A missing or blank value is a missing input.
- **Outputs** are one map per matching rule, in the hit policy's order. Under a COLLECT aggregation, the
  one map holds the aggregate.
- **Failures.** The application does not start (Quarkus: does not build) when a file cannot be read, two
  decisions share a name, a location you set finds no file, or a table has validation issues at
  `fail-on`. The failure lists every problem at once. The integration logs lesser issues as warnings,
  such as `Discount: WARNING rule 3 can never be selected`.

Settings (Quarkus reads them under `quarkus.praecepta`, at build time):

| Key | Default | Meaning |
|---|---|---|
| `praecepta.locations` | `classpath*:rules/**/*.dmn` | The DMN files to load: a comma-separated list or a YAML list of patterns. `classpath:` and `classpath*:` search every class path root; `file:` searches the file system. `*` matches within a directory, `**` across directories. A class path pattern must start with a directory. |
| `praecepta.fail-on` | `ERROR` | The validation severity that stops startup or the build: `ERROR`, `WARNING` or `NONE`. |
| `praecepta.enabled` | `true` | Spring Boot and Micronaut: `false` turns the integration off. |
| `praecepta.external-functions` | not set | The [Java functions that models may call](#java-functions-in-a-framework-application): a comma-separated list or a YAML list, in Micronaut not by index. Empty allows none. |

**Decision graphs.** A file whose decisions require one another, or are not decision tables, loads as a
[decision requirement graph](GUIDE.md#decision-requirement-graphs), and so does one whose tables only a model
types: an output clause of a list, a context or `Any`, or an entry that names a list. `decisions.evaluate` then evaluates
any of its decisions from the model's input data:

```java
decisions.evaluate("Monthly Limit", Map.of("Applicant Age", "30", "Income", "1200"));   // [{Monthly Limit=200}]
decisions.evaluate("Payment", Map.of("Loan.principal", "600000", "Loan.rate", "0.0375", "Loan.months", "360"));
```

- Give a structured input data by its components' paths (`Loan.principal`), and one typed `context` by the paths of the
  entries it has.
- The result is one map for a table's outputs or a context's components, the value under the decision's
  name for other logic, one map per element of a list, and no map for null. So a rule that gives the list
  `["a", "b"]` to a decision typed as a list gives two maps (`[{tag=a}, {tag=b}]`). A file of one such table that
  declares the type on the decision alone loads as a table, which holds single values, so it gives one map with each such
  output as text: a list (`[{tag=["a", "b"]}]`), a context (`[{tag={"a": 1}}]`), and, of a decision typed by components,
  each component that is a list, a context or a function. The classes a build plugin generates for it have text there
  too. Declare the type on the output clause as well to have the file evaluated as a graph.
- A decision table of a graph is still an engine bean, which evaluates that table alone. Other logic has
  no engine bean.
- Load a model and the models it imports together: the integration finds them by namespace among the
  files it loads. A file without decisions, such as a library of business knowledge models, decision services or
  types, gives no decision. Loading fails if no file with decisions imports it.
- A file that defines an external function loads its decision tables alone, and the integration logs one
  INFO line that says so. Without a table, loading fails. If it is a function in Java,
  [set a list](#java-functions-in-a-framework-application), and the file is loaded as any other.

**Excel and CSV.** The frameworks read DMN only. Compile spreadsheets with a build plugin, and add the
package of the DMN resources it writes to `praecepta.locations`
(`classpath*:com/acme/pricing/*.dmn`). The Quarkus extension can also compile them itself.

### Alone, or through a graph
Which decisions are evaluated through which graph is one rule, for the frameworks and the build plugins. The first row that
fits a file decides:

| The file | Its decisions |
|---|---|
| Praecepta does not evaluate its model: it defines a function in PMML, or one in Java while there is [no list of Java functions](#java-functions-in-a-framework-application), or is not a well-formed model | Its decision tables are evaluated alone. If one cannot be read alone, the file is rejected. |
| A decision requires another decision or a business knowledge model, or is not a decision table | All are evaluated through one graph, that of the file. |
| All are decision tables that require input data only, and one cannot be read alone, as its output is a list | All are evaluated through the graph of the file, if that evaluates every one. |
| Any other | Each table on its own: one that [needs its model](#a-table-that-needs-its-model) through a graph of that one decision, or alone if that graph has an ERROR; any other alone. |

- **A build plugin** that names a `decision` applies the rule to that decision: it has the graph of the file only if the
  decision itself needs it or cannot be read alone.
- **Java functions.** With a list, a file that defines one is a model as any other. If a decision needs the function, the
  file has one graph, by the second row. If none does, as where a business knowledge model that no decision requires
  defines it, the tables stay as they are without the function.
- **A function that is not on the list** is reported once for a file. It is in the report of the file's graph, or of the
  first graph of one decision. Where every table is evaluated alone, the integration logs it. A build plugin reports it with each
  table that it compiles from the file.

### A table that needs its model
A file whose decisions are all tables that require no other decision is read table by table. Each table is an engine, or the
classes `Discount`, `DiscountInput` and `DiscountOutput`, and takes its columns. A table read that way does not know the
model's input data. So a table that would take other inputs alone than the model declares is evaluated, and compiled,
through a graph of that one decision. The other tables of the file stay as they are.

| The table reads | Alone it would take | With the model |
|---|---|---|
| `customer.age > 17` | one value `customer` | `customer.age` |
| `vip or employee`, `terms and conditions or flag` | one value of that whole name | `vip` and `employee`, `terms and conditions` and `flag` |
| `age between 18 and 65`, or a condition such as `age > 5` in a cell or an output | `age` as a boolean, or the type of the column or output that reads it | `age` as the number it is declared |
| a column without a `typeRef`, tested by `? > 5` or `> limit` | text | the type of its input data |
| numbers in an output without a `typeRef`, with a `SUM`, `MIN` or `MAX` | text | numbers |

- **`decisions.evaluate` takes the model's input data**, and so does the class that a build plugin generates.
- **Its engine bean takes them too, where they are simple values.** Where the table's FEEL reads a component of a structured
  input data (`customer.age > 17`), a list (`count(items) > 1`), or a name that only the model can read (`Pre-tax`), there is
  no engine bean: call `decisions.evaluate`. Injecting one fails at startup, as for a literal expression.
- **Declare the type of the input data.** Text given for one without a type is read as the type it has in the table alone:
  `amount` in `amount * 2` of a number column is a number. Where that does not work, it stays a string. That is right where
  the FEEL reads text, as `task in ("a", "b")`. Where it does not, as for `customer.age > 17` or `amount > 5`, the integration
  logs a warning that names the decision and the input data, and the generated class takes any object there.
- **The same holds in a file that is evaluated through its graph, and for a table evaluated alone**: text for an input data
  without a type is a string to FEEL, unless a column reads it. So `if flag then ...` never holds, `count(items)` is 1, and
  `amount > limit` compares `40` and `5` as text. Declare the type of each input data. A warning says where such FEEL is found,
  and which input data declare no type, but [it does not find all](DMN-CONFORMANCE.md#17-an-input-data-without-a-type).
- **In a file that is evaluated through its graph, each table still has its engine bean**, which evaluates the table alone. Where
  it takes other inputs than the model declares, as `customer` as one value for `customer.age > 17`, a warning says so: call
  `decisions.evaluate`.
- **The decision must require the input data it reads**, with an information requirement. If the model does not evaluate the
  table, or has an ERROR there, the table is evaluated alone, as it is in files of Camunda Modeler without input data. The
  integration logs a warning that says why, and so does a build plugin at its informational level. Where a file declares no
  input data, only FEEL that is always null in part, as `customer.age > 17` then is, gives a warning
  ([case 25](DMN-CONFORMANCE.md#25-names-a-table-read-alone-does-not-have) says what is not found).
- **A table that only passes a value on does not need its model**, as where a string output, or one without a type, gives
  `amount` or `"Fee " + string(amount)`. It is evaluated alone and takes the value as text, and so does its generated class.
- A column that names a component (`customer.age`) or a property of a date (`birth.year`) does not make a table need its
  model: give the value under that path. In a table that needs its model for another reason, give the date, `birth`. A value
  given for `birth.year` alone is then rejected, and so is one given for the whole text `vip or employee`.

### Java functions in a framework application
A model may define a [function in Java](GUIDE.md#java-functions-a-model-calls). The setting `praecepta.external-functions`
(Quarkus: `quarkus.praecepta.external-functions`) lists the functions that models may call:

```properties
praecepta.external-functions=java.lang.Math.max(double,double),com.acme.Fraud.score(java.lang.String,int)
```

| The setting | What models may call |
|---|---|
| is not set | Nothing, as before. A file that defines a function in Java loads its decision tables alone, and the log says so and names the setting. |
| is empty | Nothing. |
| lists functions | Those, and no others. |

- **Setting a list, even an empty one, can stop an application that starts today**, or in Quarkus its build. A file whose
  tables loaded alone is then loaded as any other, and a decision that needs a function that is not listed is an ERROR. As
  every ERROR does, it stops the startup, the other files included. With `praecepta.fail-on=NONE` they all load, and only the
  decisions that need the function fail, when they are evaluated.
- **Every model loaded can call every function listed**, so
  [choose them for that](GUIDE.md#java-functions-a-model-calls): fast, without side effects, and written for decisions.
- **The log names the functions**, in one INFO line, and the place that sets the list, but not in Micronaut.
- **What the list is for:** a model must not choose which code runs. It is no defence against a dependency, which is on the
  class path and runs code of its own anyway. What Spring Boot and Quarkus applications do about a list that a dependency
  sets is there so that none changes yours by accident and unseen.
- **Typed decisions** that a build plugin compiled call the functions of the plugin's own list. This setting does not apply to
  them.
- **Native executables** call the functions listed and refuse the others, as on the JVM, with nothing to register for
  GraalVM. In Spring Boot and Micronaut the setting is still read when the executable starts, so the list can be shortened
  then. CI builds and runs an application without a framework that calls Java functions. One application each with Spring
  Boot 4, Micronaut 4, Quarkus 3 and Quarkus 4 was built and run by hand.

#### Java functions in Spring Boot and Micronaut
Name each function **in two places**: in the [build plugin](GUIDE.md#java-functions-a-model-calls), which writes the code that
calls it, and in the setting, which allows it. Only a function in both can run.

1. List it in the Maven or Gradle plugin, which generates `PraeceptaFunctions`. The plugin needs no tables for that.

   ```xml
   <executions><execution><goals><goal>generate</goal><goal>check-functions</goal></goals></execution></executions>
   <configuration>
     <packageName>com.acme.pricing</packageName>
     <externalFunctions>
       <externalFunction>java.lang.Math.max(double,double)</externalFunction>
       <externalFunction>com.acme.Fraud.score(java.lang.String,int)</externalFunction>
     </externalFunctions>
   </configuration>
   ```

2. Declare one bean that returns the generated calls.

   ```java
   // Spring Boot, in a @Configuration class: static, and without parameters
   @Bean
   static ExternalFunctions externalFunctions() {
       return PraeceptaFunctions.functions();
   }

   // Micronaut, in a @Factory
   @Singleton
   ExternalFunctions externalFunctions() {
       return PraeceptaFunctions.functions();
   }
   ```

3. List it in `praecepta.external-functions`.

- **Why in two places.** The setting is text, and Praecepta never turns text into a call: it only compares it with what the
  bean holds. A bean alone could come from any library on the class path, so it allows nothing: without the setting, or with an
  empty one, it is not asked for. So changing the setting without a build can take functions away, and never adds one that the
  application does not hold.
- **If the bean lacks a function that the setting lists**, the application does not start, and the message names it. What else
  the bean provides cannot be called.
- **Without a build plugin**, write the calls yourself, with [`ExternalFunctions.builder()`](GUIDE.md#java-functions-a-model-calls).
- **Two modules with functions each:** declare one bean that adds both, with `ExternalFunctions.builder().addAll(...)`.
  Two beans stop the startup, unless one is `@Primary`.
- **The whole list comes from one place**, the one that your framework gives precedence. Lists are never merged: a shorter
  list in `application-prod.yml` shortens the list, and an empty one allows no function.
- **What a settings file cannot do is add code.** Settings come from many places, a library's file included, and one may list
  more than you meant. But the calls are in the application's own `ExternalFunctions` bean, which you wrote or your build plugin
  generated from its list, and a function that the bean lacks stops the startup. So the most that any setting allows is what
  the bean holds: keep in it only what some model may call. If you declare no bean, a library's may be the one that counts.
- **A placeholder** in the list, such as `${fraud.functions}`, works as in any setting. What it stands for may come from
  another place, a library's file included. Write the functions out where that matters.

**Spring Boot.** The tables are read while beans are being registered, before any bean exists. So the `@Bean` method is
`static` (in Kotlin, in a companion object, with `@JvmStatic`) and has no parameters: otherwise the startup stops and says so.
A bean registered as an object or through a supplier works too. To replace the functions in a test, declare a static
`@Primary @Bean`: `@TestBean` and `@MockitoBean` replace the bean after the models were read, which stops the startup. Spring
AOT checks the models with the setting and the bean, without calling a function, and the application reads both when it starts.

- **The list** may be a text or entries by index, and still comes whole from one place. The log names it, a file by its URL.
- **A list in a dependency does not replace yours unseen.** Spring Boot reads settings from files of any jar on the class
  path: a library's `config/application.properties` comes before your `application.properties`. So the application does not
  start, and names the places:
  - if two parts of the class path set the list, such as your jar and a library's. Set it in your own files alone, as many as
    you like (`application-prod.yml`). Files in directories, as in a build, count as your own;
  - or if the list comes from a file in a jar and is set in any other place too, which the jar's file hides, such as
    `@PropertySource` or the default properties.
- **Your own jar** is the one with your `@SpringBootApplication` class. So a module that only tests the application may set a
  list in its `application-test.yml`, also where its class path has the application as a jar.
- **What you set outside the class path** before such a file is your choice, and is taken: an environment variable, a system
  property, the command line, an external file.
- **What this does not see:** a library that is the only one to set the list, or whose file has the name of yours and comes
  first on the class path. Its list counts then, still only for functions that your bean provides, and the log names its file.
  In a native executable no jar can be told from another: Spring AOT makes the check when it processes the application.

**Micronaut.** The list is the value that Micronaut gives for the setting, and nothing else is looked at. In a test, replace the
bean with `@Primary` or `@Replaces`.

- **Write the list whole**, as one text or as a YAML list, and not by index (`praecepta.external-functions[0]`,
  `PRAECEPTA_EXTERNAL_FUNCTIONS_0`). Micronaut takes a whole list from the one place it gives precedence, but puts entries by
  index together from all places, so none could shorten the list. So an entry by index stops the startup, in any file or
  place that Micronaut reads and also where a whole list takes precedence over it, and the message names the key. An index is missed only under a key that
  does not begin with a lower-case `praecepta.`, in a file that Micronaut does not show: one of two files with the same name, or
  a configuration import. To find the keys, Micronaut also resolves the placeholders of all settings under `praecepta.`, so with
  a list each of them must have a value.
- **Where several places set the list, Micronaut decides by its own order**, a library's file included: one in a library takes
  the place of yours if Micronaut gives it precedence, as it does to an `application-prod.yml` before your `application.yml`. On
  Micronaut 4 it also does if it has the same name and comes first on the class path; Micronaut 5 itself refuses two files of one
  name there. The application starts, and the log names the functions allowed, but not the place, as Micronaut does not tell it
  for certain. Compare that line with the list you wrote.
- **`config/` of the working directory counts less than the class path's files of the same name.** A list in
  `config/application-prod.yml` takes the place of the one in `application.yml`, but not of one in the class path's
  `application-prod.yml`. An environment variable takes the place of them all.
- **As an environment variable** the setting is `PRAECEPTA_EXTERNAL_FUNCTIONS`, in Spring Boot too. Micronaut does not read
  Spring Boot's other spelling, `PRAECEPTA_EXTERNALFUNCTIONS`: the log warns of it, and it is no list.

#### Java functions in Quarkus
In Quarkus the setting is all it takes, in the application's `application.properties`. It also applies to the DMN files under
`quarkus.praecepta.tables`.

- **The build writes the calls.** It finds each method in its class file, without loading the class, and writes a direct
  call to it into the application. It fails, with every problem listed, if a method is not there with exactly these parameter
  types, is not `public static`, returns nothing, or belongs to a class that the application cannot use: one that is not
  public, or in a package the JDK keeps to itself. An inherited method counts. No listed function runs in the build.
- **The list is fixed when the application is built.** Changing it takes a new build; dev mode builds again when the list or
  a listed class changes. To change a result in a test, replace what the listed method calls.
- **Only your application can set the list.** Quarkus reads settings from the files of every jar. The build fails if one
  outside your application sets the list or adds to it, and names the file. Another module of your project is outside too.
  Accepted are the files in your application's resources (in a test, the test's too), `.env` and `config/` where you build,
  system properties, environment variables and the build tool's properties, such as those of `pom.xml`. An expression such as
  `${functions}` is not accepted, as a dependency could set what it stands for.
- **The whole list comes from one place**, the one that Quarkus gives precedence, and in one file from the active profile's
  properties before the others. So an empty list for `%prod`, or a shorter one, takes the place of the whole list, whether
  either is a text or entries by index. Lists are never merged, though Quarkus merges entries by index. The log names the place.
- **In YAML**, write an empty list as `external-functions: ""`. Quarkus does not see a key without a value, nor `[]` in
  Quarkus 4. That is no list: alone it allows no function, but under `"%prod"` it leaves the list that you set for every
  profile.
- **When the tables are read.** With a list, even an empty one, the application reads the DMN when it starts, in a native
  executable too, rather than while the image is built.

### Typed decisions in a framework application
The framework modules' engines take and return maps of text. For typed inputs and outputs, compile the tables
with the [Maven](#maven-plugin) or [Gradle](#gradle-plugin) plugin. With a framework module, every decision the
plugin compiled is then a bean too, typed with the generated records, beside the map engines:

```java
// a decision of a graph, injected by its type
TypedDecision<MonthlyLimitInput, BigDecimal> monthlyLimit;
BigDecimal limit = monthlyLimit.evaluate(new MonthlyLimitInput(new BigDecimal(30), new BigDecimal(1200)));   // 200

// a decision table: its typed engine, here by its decision's name (Spring: @Qualifier or @Named; Quarkus: @Identifier)
@Named("Discount") PraeceptaEngine<DiscountInput, DiscountOutput> discount;
```

- **The beans.** Each compiled decision is a `TypedDecision<I, O>`: `I` its input record, `O` what the generated
  class's `evaluate` returns (`Optional<DiscountOutput>` or `List<DiscountOutput>` for a table, the decision's value
  for a decision of a graph). A decision table also gives its engine, `PraeceptaEngine<I, R>` with `R` its output
  record. Both are qualified by the decision's name, as the map engines are, and can be injected by their type
  alone. In Spring their bean names are `praecepta.typed.<name>` and `praecepta.typed-engine.<name>`.
- **How they are found.** The plugins list the generated classes in
  `META-INF/services/io.github.brunopacheco1.praecepta.engine.TypedDecisions`, which the modules read with
  `ServiceLoader`: no class path scanning, and it works in a native image. Spring AOT and Quarkus register the beans
  when the application is built.
- **Names.** A decision's name is its DMN name, or the table's name for a spreadsheet, as in the DMN resource the
  plugin writes. Two compiled decisions with one name stop the application from starting. A typed decision and a map
  engine may share a name: their types differ.
- **Reports.** The report endpoints list the typed decisions under `typed`, with their types and validation issues;
  `/praecepta/<name>` gives one when no DMN file loaded has a decision of that name. `Decisions` evaluates only the
  decisions of the DMN files it loaded.
- **Without a framework module**, call the generated classes from any bean (`Discount.evaluate(...)`), or declare
  `Discount.engine()` or `MonthlyLimit.decision()` as a bean yourself: a Spring `@Bean`, a Micronaut `@Factory` method,
  or a Quarkus `@Produces @Singleton` method (`@Singleton`, as `PraeceptaEngine` is a final class that no client
  proxy can wrap).

Which to choose:

| | Generated classes (build plugins) | Map engines (framework modules) |
|---|---|---|
| Inputs and outputs | records and enums, checked by the compiler | maps of text, checked when evaluated |
| The tables are validated | when the project builds | when the application starts (Quarkus: when it builds) |
| Sources | Excel, CSV and DMN | DMN found on the class path or the file system |
| Changing a table | needs a rebuild | needs a restart; no rebuild for a file outside the jar (`file:`), and dev mode reloads it on Quarkus |
| A framework module | not needed; with one, each decision is a bean | needed, and gives the report endpoint and `Decisions` |

Both can serve the same application, and the same decision: compile `rules/discount.dmn` with a plugin for the
code that knows its types, and let the framework module load it for code that evaluates decisions by name.

### What each module adds to its framework
Beyond what they share, each module fits its framework's own way of working:

| | Spring Boot | Micronaut (4 and 5) | Quarkus (3 and 4) |
|---|---|---|---|
| When the tables are validated | when the application starts | when the application starts | when Quarkus builds the application, in dev mode and in tests too |
| How you inject an engine | `@Qualifier("Discount")` | `@Named("Discount")` | `@Identifier("Discount")` or `@Named("Discount")` |
| A read-only report of the decisions | Actuator endpoint `/actuator/praecepta` | management endpoint `/praecepta`, sensitive by default | none: `decisions.describe()` gives it |
| When a table is invalid | the startup fails, and a failure analyzer lists every problem in place of a stack trace | the startup fails, with every problem listed | the build fails, with every problem listed, on dev mode's error page too |
| Excel and CSV tables | through a build plugin | through a build plugin | compiled in the Quarkus build, declared in `application.properties` |
| Changing a table | read again when the application next starts | read again when the application next starts | dev mode restarts the application with it |
| Settings | `praecepta.*`, with completion in the IDE | `praecepta.*`, bound without reflection | `quarkus.praecepta.*`, fixed at build time |
| Native images and AOT | Spring AOT validates the tables at build time | compile-time beans, no reflection | the engines are built into the image, or read at startup [with a list of Java functions](#java-functions-in-quarkus) |

None of them evaluates a decision over HTTP, adds a health check or changes how your application serves
requests: the decisions are beans your code calls. The sections below have the details.

### Spring Boot
```xml
<dependency>
  <groupId>io.github.brunopacheco1</groupId>
  <artifactId>praecepta-spring-boot4-starter</artifactId>
  <version>0.17.0</version>
</dependency>
```

```java
@Service
class Pricing {
    private final PraeceptaEngine<Map<String, String>, Map<String, String>> discount;

    Pricing(@Qualifier("Discount") PraeceptaEngine<Map<String, String>, Map<String, String>> discount) {
        this.discount = discount;
    }

    List<Map<String, String>> discounts(String country, int age) {
        return discount.evaluate(Map.of("country", country, "age", Integer.toString(age)));
    }
}
```

- Inject an engine with `@Qualifier("Discount")`, or `@Named("Discount")` when `jakarta.inject-api` is
  on the class path. The engine beans are named `praecepta.<decision name>`, and the `Decisions` bean
  `praeceptaDecisions`.
- With Actuator, the endpoint `praecepta` reports each decision's columns, hit policy and validation
  issues (`/actuator/praecepta`, `/actuator/praecepta/{name}`). Expose it as you would any endpoint:
  `management.endpoints.web.exposure.include=health,praecepta`. It evaluates nothing.
- Spring AOT works. It validates the tables at build time and reads them again at startup. Set
  `praecepta.locations` and `praecepta.enabled` for the build as for the application.

### Micronaut
```xml
<dependency>
  <groupId>io.github.brunopacheco1</groupId>
  <artifactId>praecepta-micronaut4</artifactId> <!-- or praecepta-micronaut5, for Micronaut 5 -->
  <version>0.17.0</version>
</dependency>
```

The two modules do the same, with the same settings, beans and endpoint: use the one of your Micronaut
major. `praecepta-micronaut5` is new in 0.13.0, and needs Java 25, as Micronaut 5 does.

- Inject an engine with `@Named("Discount")`.
- With `micronaut-management`, the `praecepta` endpoint reports every decision (`GET /praecepta`,
  `GET /praecepta/Discount`). It is sensitive by default, because the reports show the rules' conditions.
  Open it with `endpoints.praecepta.sensitive: false`, or secure it with Micronaut Security.
- The module needs no reflection and no annotation processing in your build.

### Quarkus
```xml
<dependency>
  <groupId>io.github.brunopacheco1</groupId>
  <artifactId>praecepta-quarkus3</artifactId> <!-- or praecepta-quarkus4, for Quarkus 4 -->
  <version>0.17.0</version>
</dependency>
```

The two extensions do the same, with the same configuration and beans: use the one of your Quarkus
major. `praecepta-quarkus4` is new in 0.13.0, and builds its beans with Quarkus 4's services
(`ServiceRegistrar`), which replace the bytecode recorders `praecepta-quarkus3` uses.

```java
@ApplicationScoped
class Pricing {

    @Inject
    @Identifier("Discount") // or @Named("Discount")
    PraeceptaEngine<Map<String, String>, Map<String, String>> discount;

    @Inject
    Decisions decisions;
}
```

The extension works while Quarkus builds the application (`quarkus:build`, dev mode and tests):
1. it finds the DMN files under `rules/` in the application and its dependencies;
2. it compiles the Excel and CSV tables you declare in `application.properties`;
3. it validates everything, and fails the build at `quarkus.praecepta.fail-on`;
4. it registers the `Decisions` bean and one `@Singleton` engine per decision.

The application then builds its engines from the DMN the build validated, so it cannot fail differently
at runtime.

To compile a spreadsheet, declare it with the Maven plugin's settings in kebab-case:

```properties
quarkus.praecepta.tables.discount.source=src/main/rules/discount.xlsx
quarkus.praecepta.tables.discount.hit-policy=FIRST
quarkus.praecepta.tables.discount.inputs[0].name=country
quarkus.praecepta.tables.discount.inputs[0].allowed-values="PT","ES","FR"
quarkus.praecepta.tables.discount.inputs[1].name=age
quarkus.praecepta.tables.discount.inputs[1].type=NUMBER
quarkus.praecepta.tables.discount.outputs[0].name=discount
quarkus.praecepta.tables.discount.outputs[0].type=NUMBER
```

- The decision is named after the file, without its extension.
- Several decisions of one DMN file may be declared, each by its `decision`. Where one needs the whole model of the file, which
  has the other, a warning names what is not loaded: name the file in `quarkus.praecepta.locations` instead.
- Keep spreadsheets out of `src/main/resources`, so Quarkus does not package them. Apache POI stays in
  the build and never reaches the application.
- In dev mode, a change to a DMN file or a declared spreadsheet restarts the application. A table that
  fails validation shows on the error page. A file added under a `file:` location needs a manual restart.
- There is no report endpoint. `decisions.describe()` gives the same data at runtime.
- A declared table also takes the build plugins' `language` and `java.null-marked`
  (`quarkus.praecepta.tables.discount.language=KOTLIN`). The extension generates no classes, so they change no
  engine, but a `java` option set with `KOTLIN` fails the build, as it does in the plugins.

## Without a framework
`praecepta-integration` is the core the frameworks share. It needs only the engine.

```xml
<dependency>
  <groupId>io.github.brunopacheco1</groupId>
  <artifactId>praecepta-integration</artifactId>
  <version>0.17.0</version>
</dependency>
```

```java
var sources = TableLocations.find(List.of(TableLocations.DEFAULT), getClass().getClassLoader());
var decisions = Decisions.load(sources, Severity.ERROR);       // throws DecisionsException

List<Map<String, String>> discount = decisions.evaluate("Discount", Map.of("country", "PT", "age", "42"));
PraeceptaEngine<Map<String, String>, Map<String, String>> engine = decisions.engine("Discount");
```

| Type | Role |
|---|---|
| `TableLocations` | Finds DMN files by pattern on the class path or the file system. `DEFAULT` is `classpath*:rules/**/*.dmn`. |
| `TableSource` | One DMN file: `TableSource.of(path)`, `of(url)`, `of(name, bytes)`. |
| `Decisions` | The decisions by name: `load`, `evaluate`, `engine`, `get`, `names`, `describe`, `models`. Immutable and thread-safe. |
| `Decision` | One decision: its table, engine, validation report and model. |
| `GraphModel` | A file's decision requirement graph. `graph()` is its `DecisionGraph`, for Java values. |
| `DecisionsLoader` | What a framework does with its settings: finds the files, loads them, logs, and words every failure alike. |
| `DecisionsException` | Everything that went wrong while loading, as `problems()`. |

**Java functions.** For models that call [Java functions](GUIDE.md#java-functions-a-model-calls), give `load` the list:

```java
var decisions = Decisions.load(sources, Severity.ERROR, true, functions);      // functions: an ExternalFunctions
```

What a list changes is the same [as in a framework](#java-functions-in-a-framework-application): without one, a file that
defines such a function loads its decision tables alone; with one, even an empty one, a decision that needs an unlisted
function fails loading, and with a null `failOn` only its own evaluation. `DecisionsLoader.externalFunctions` takes the list
from a framework's setting.

To write a build-tool integration, use `praecepta-compiler`: `TableCompiler.compile` takes a
`TableDefinition` and `CompilerOptions`, and returns a `CompiledTable` that writes the DMN resource and
the Java sources. For models that call [Java functions](GUIDE.md#java-functions-a-model-calls), give the options a list
(`withExternalFunctions(ExternalFunctionList.of(entries))`), write `PraeceptaFunctions` with `ExternalFunctionSources`, as the
generated model classes use it, and check the compiled class with `ExternalFunctionCheck`. The Javadoc of
[praecepta-compiler](https://bruno.pacheco.lu/praecepta/api/compiler/) and [praecepta-integration](https://bruno.pacheco.lu/praecepta/api/integration/) has the details.

## Files from Camunda 7
`praecepta-camunda7` converts a DMN file written for Camunda 7 into DMN that Praecepta reads, and lists the changes
([what it changes](GUIDE.md#files-from-camunda-7)). Convert a file once and commit the result: the build plugins and the
framework modules then read it as any other. They have no setting that converts files, and do not recognise one that
Camunda 7 wrote, since most such files do not say so.

```
java -p lib -m io.github.brunopacheco1.praecepta.camunda7 src/camunda/fee.dmn src/main/resources/rules/fee.dmn
```

`lib` is a directory with the jars of `praecepta-camunda7` and `praecepta-engine`.

To convert at run time instead, add the module to the application and pass the converted bytes to
[`praecepta-integration`](#without-a-framework):

```xml
<dependency>
  <groupId>io.github.brunopacheco1</groupId>
  <artifactId>praecepta-camunda7</artifactId>
  <version>VERSION</version>
</dependency>
```

```java
var conversion = Camunda7Converter.convert(dmn);
if (!conversion.isComplete()) {
    throw new IllegalStateException(String.join("\n", conversion.changes()));
}
var source = TableSource.of("fee.dmn", conversion.dmn().getBytes(StandardCharsets.UTF_8));
var decisions = Decisions.load(List.of(source), Severity.ERROR);
```

Declare the types of the file's input data, above all of those that the converter adds: it knows their names, not their types.
The framework modules take values as text, and read them by these types, of which the classes of the build plugins are too. With
`amount` declared a `number`, and `customer` a structure, the tables that read `amount > 5`, `customer.age > 17` or
`customer.vip or customer.employee` give Camunda 7's results, in a file of one table as well
([a table that needs its model](#a-table-that-needs-its-model)). Declare the type of each input data. Without a type:
- A value has the type of the table's columns that read it. Where only other FEEL reads it, it may be text: `amount > 5` in an entry of a
  `string` input and `customer.age > 17` then never match.
- The module logs a warning (`NEEDS_MODEL`) where it finds FEEL that misreads such text, with the decision and the input data
  without a type that the FEEL reads, also where two such values meet: `amount > limit` compares them as text, and `amount + limit`
  joins them. It is a help and no proof: [not found](DMN-CONFORMANCE.md#17-an-input-data-without-a-type) are, among others, `x in
  allowed`, which also works on one string, and `max(n, k) < amount`.

[`DecisionGraph`](GUIDE.md#decision-requirement-graphs) takes Java values, and needs no types.

The module needs only the engine, and is a JPMS module, `io.github.brunopacheco1.praecepta.camunda7`.

## Kotlin DSL
`praecepta-kotlin` builds engines in Kotlin code, with a DSL over the engine's builder (`PraeceptaEngine.builder()`).
It adds nothing to the engine: the engine, its validation report and its errors are the builder's. It needs only the
engine and Kotlin's standard library.

```xml
<dependency>
  <groupId>io.github.brunopacheco1</groupId>
  <artifactId>praecepta-kotlin</artifactId>
  <version>0.17.0</version>
</dependency>
```

```kotlin
enum class Segment { RETAIL, SMB, CORPORATE }
data class Customer(val country: String?, val age: Int?, val segment: Segment?, val since: LocalDate?)
data class Offer(val tier: String, val discount: BigDecimal)

val offers = praeceptaEngine<Customer, Offer> {
    hitPolicy = HitPolicy.PRIORITY
    failOn = Severity.ERROR                         // building fails on an ERROR of the validation report
    input("country") { it.country }
    numberInput("age") { it.age }
    enumInput<Segment>("segment") { it.segment }    // the constants are the column's input values
    dateInput("since") { it.since }
    outputPriority("tier", "gold", "silver", "bronze")

    rule {
        "country" oneOf listOf("PT", "ES")          // "PT", "ES"
        "age" between 18..65                        // [18..65]
        "since" lt LocalDate.of(2020, 1, 1)         // < date("2020-01-01")
        output("tier", "gold")
        output("discount", 0.15)
    }
    rule {
        "country" noneOf listOf("FR")               // not("FR")
        "segment" matches (eq(Segment.SMB) or eq(Segment.CORPORATE))
        "age" matches interval(18, 65, endIncluded = false)  // [18..65)
        output("tier", "silver")
        output("discount", 0.05)
    }
    rule(id = 10) {                                 // the id the validation report names; else its position
        "age" ge 65
        output("tier", "bronze")
        output("discount", 0.02)
    }
    defaultOutput("tier" to "none", "discount" to 0)
    output { Offer(it["tier"]!!, it["discount"]!!.toBigDecimal()) }
}

offers.evaluate(Customer("PT", 30, Segment.SMB, LocalDate.of(2019, 5, 1)))  // [Offer(tier=gold, discount=0.15)]
offers.evaluate(Customer("FR", 30, Segment.SMB, null))                     // [Offer(tier=none, discount=0)]
val issues = offers.validationReport().issues()
```

| In the DSL | The builder's |
|---|---|
| `hitPolicy`, `aggregation`, `failOn`, `logValidationReport` | `hitPolicy(...)`, `aggregation(...)`, `failOn(...)`, `logValidationReport(...)` |
| `input`, `numberInput`, `dateInput`, `booleanInput`, `timeInput`, `offsetTimeInput`, `zonedTimeInput`, `dateTimeInput`, `zonedDateTimeInput`, `durationInput`, `periodInput`, `enumInput<E>`, `listInput` | the same bindings, with Kotlin lambdas, and `enumInput`'s class inferred |
| `inputs { map }`, `columnType`, `listColumnType` | `inputs(...)`, reading every column from a map of text |
| `allowedValues(column, interval(0, 150))`, `allowedValues(column, listOf("PT", "ES"))` | `allowedValues(...)` |
| `outputPriority(output, "gold", "silver")` | `outputPriority(...)`, for PRIORITY and OUTPUT ORDER |
| `defaultOutput("tier" to "none")` | `defaultOutput(...)` |
| `rule { ... }`, `rules(list)` | `rules(...)`, in the order given |
| `output { ... }`, `output(sum = ..., min = ..., max = ..., count = ...) { ... }`, `output(strategy)` | `output(...)`; COLLECT's aggregation needs the function it names |
| `table(DmnReader.read(stream))` | `table(...)`, whose rules a `rule { }` cannot add to |

**Cells.** A rule's cell is FEEL unary tests, as in any table, and the DSL writes them from Kotlin values: a string
is quoted, with `"`, `\` and line breaks escaped (`eq("say \"hi\"")` is `"say \"hi\""`), a number is a
decimal without an exponent (`0.1`, never NaN), and a date, time or duration is a FEEL literal
(`date("2025-01-31")`, `duration("P1Y2M")` for `Period.of(1, 2, 0)`); an enum constant is its name. A column with no
cell matches any value, missing ones too.

| Write | Cell |
|---|---|
| `"country" eq "PT"`, `"country" eq null` | `"PT"`, `null` (only a missing value) |
| `"country" ne "PT"`, `"country" ne null` | `!= "PT"`, `!= null` |
| `"age" lt 18`, `le`, `gt`, `ge` | `< 18`, `<=`, `>`, `>=` |
| `"age" between 18..65` | `[18..65]`: both ends included. `18..<65` and `18 until 65` are `IntRange`s too, `18..64`, and give `[18..64]`, which 64.5 is not in: for a number column, use `interval` |
| `"age" matches interval(18, 65, endIncluded = false)` | `[18..65)` |
| `"country" oneOf listOf("PT", "ES")` | `"PT", "ES"` |
| `"country" noneOf listOf("FR", "DE")` | `not("FR", "DE")` |
| `"age" matches (lt(18) or ge(65))` | `< 18, >= 65` |
| `"age" matches not(between(18..65))` | `not([18..65])` |
| `"age" matches feel("[18..65), > 100")` | the text as written, unquoted |

A rule takes one cell per column; `or` lists several tests in it. An output is plain text, as in a rule written in
Java: `output("discount", 0.15)` is `0.15`, `output("tier", Tier.GOLD)` is `GOLD`. `outputFrom("country",
"country")` gives an input's value, and `outputExpression("limit", "income * 3")` computes a FEEL expression;
`output { it["tier"] }` reads a value back. The same functions make the tests outside a rule:
`FeelTests.interval(0, 150)`, and `Feel.literal(value)` writes any value as a FEEL literal.

**Scopes.** The DSL is marked with `@DslMarker`, so a `rule { }` block reaches only the rule's functions: `input(...)`
or the engine's `output { }` in it do not compile.

Decision graphs and models are not in the DSL: read them with `DmnReader.readModel` and use `DecisionGraph`, which
Kotlin sees null-safe ([Null safety in generated code](#null-safety-in-generated-code)), or generate Kotlin for
them ([Kotlin in generated code](#kotlin-in-generated-code)). The
[API documentation](https://bruno.pacheco.lu/praecepta/api/kotlin/) has the details.

## Native images
Applications that use Praecepta build as GraalVM native executables with no configuration for Praecepta.
The engine uses no reflection, and each jar carries the metadata it needs under
`META-INF/native-image/io.github.brunopacheco1/<artifactId>/`.

| Works natively | Notes |
|---|---|
| The engine, `DmnReader`, `DmnWriter` | |
| Classes the build plugins generate | Nothing to do, also for [Java functions](GUIDE.md#java-functions-a-model-calls). |
| `praecepta-integration` and the frameworks | The default location, `rules/**/*.dmn`, is registered. Register files elsewhere yourself. |
| `CsvLoader` | Register the CSV files it reads. |
| `ExcelLoader` | **Not supported**: Apache POI does not run in a native image. Compile Excel tables at build time instead. |

Register files your own code reads by a computed name, for example in
`src/main/resources/META-INF/native-image/<groupId>/<artifactId>/resource-config.json`:

```json
{ "resources": { "includes": [ { "pattern": "\\Qtables/discount.csv\\E" }, { "pattern": "tables/.*\\.dmn" } ] } }
```

Use each framework's own native build: Spring Boot's `native` profile, Micronaut's
`-Dpackaging=native-image`, Quarkus' `-Dnative`. Without a framework, use GraalVM's
`native-maven-plugin` or the Gradle plugin `org.graalvm.buildtools.native`.

`--exact-reachability-metadata` (GraalVM for JDK 24 and later) works for Praecepta's own reads. Applied to
the whole program, it stops `java.util.logging` from printing the engine's validation warnings unless you
register the JDK's logging resources for your locale. To avoid that, limit it to your packages:
`--exact-reachability-metadata=com.acme`.

A native image trades a little speed per decision for start-up and memory. On the published
[benchmarks](https://bruno.pacheco.lu/praecepta/performance/#modes) (an Apple M2 Pro, GraalVM CE 25.6), the generated
classes compiled to a native executable answer their first decision 7.2–94 ms after the process starts, against
155–349 ms on the JVM, and peak at 62–66 MB of resident memory, against 220–426 MB for a JVM with its default heap
settings. Each decision takes 1.2–1.5 times as long as on the JVM, as the native image has no JIT compiler.

CI builds and runs a native application of each kind: one without a framework (GraalVM for JDK 21),
and a Spring Boot, a Micronaut and a Quarkus application (`praecepta-native-tests`).
