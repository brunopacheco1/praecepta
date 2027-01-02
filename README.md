<!--
SPDX-FileCopyrightText: Bruno Pacheco

SPDX-License-Identifier: Apache-2.0
-->

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="site/brand/wordmark-dark.svg">
    <img src="site/brand/wordmark-light.svg" alt="Praecepta" width="380">
  </picture>
</p>

[![Maven Central](https://img.shields.io/maven-central/v/io.github.brunopacheco1/praecepta-engine)](https://central.sonatype.com/artifact/io.github.brunopacheco1/praecepta-engine) [![Javadoc](https://img.shields.io/maven-central/v/io.github.brunopacheco1/praecepta-engine?label=javadoc&color=brightgreen)](https://bruno.pacheco.lu/praecepta/api/engine/) [![Build](https://github.com/brunopacheco1/praecepta/actions/workflows/build.yml/badge.svg)](https://github.com/brunopacheco1/praecepta/actions/workflows/build.yml) [![CodeQL](https://github.com/brunopacheco1/praecepta/actions/workflows/codeql.yml/badge.svg)](https://github.com/brunopacheco1/praecepta/actions/workflows/codeql.yml) [![OpenSSF Scorecard](https://api.scorecard.dev/projects/github.com/brunopacheco1/praecepta/badge)](https://scorecard.dev/viewer/?uri=github.com/brunopacheco1/praecepta) [![OpenSSF Best Practices](https://www.bestpractices.dev/projects/16426/badge)](https://www.bestpractices.dev/projects/16426) [![OpenSSF Baseline](https://www.bestpractices.dev/projects/16426/baseline)](https://www.bestpractices.dev/projects/16426) [![License](https://img.shields.io/badge/license-Apache--2.0-blue)](LICENSE) [![REUSE status](https://api.reuse.software/badge/github.com/brunopacheco1/praecepta)](https://api.reuse.software/info/github.com/brunopacheco1/praecepta) [![Reproducible Builds](https://img.shields.io/endpoint?url=https://raw.githubusercontent.com/jvm-repo-rebuild/reproducible-central/master/content/io/github/brunopacheco1/praecepta/badge.json)](https://github.com/jvm-repo-rebuild/reproducible-central/blob/master/content/io/github/brunopacheco1/praecepta/README.md) [![Contributor Covenant](https://img.shields.io/badge/Contributor%20Covenant-2.1-4baaaa.svg)](CODE_OF_CONDUCT.md) [![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=brunopacheco1_praecepta&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=brunopacheco1_praecepta) [![Coverage](https://sonarcloud.io/api/project_badges/measure?project=brunopacheco1_praecepta&metric=coverage)](https://sonarcloud.io/summary/new_code?id=brunopacheco1_praecepta)

# Praecepta
**DMN decision tables for Java.** *Praecepta* is Latin for "rules" (say *pry-KEP-ta*).
[Website](https://bruno.pacheco.lu/praecepta/) ·
[API documentation](https://bruno.pacheco.lu/praecepta/api/engine/)

Praecepta is a DMN 1.5 engine for Java. It evaluates decision tables in a fraction of a microsecond, and
the decision requirement graphs around them. Write tables in a DMN modeller, Excel, CSV or code. Validate
them when you build. Evaluate them with an engine that has no runtime dependencies, on its own or as beans in
Spring Boot, Quarkus or Micronaut.

> **Status: 0.x.** The API may change between minor versions until 1.0. Praecepta passes 3,536 of the
> 3,545 checks of the DMN TCK (99.7 %), and calls only the Java functions an application lists. It is
> [based on DMN 1.5](docs/DMN-CONFORMANCE.md#conformance-claim) and claims no conformance level: it does not
> implement functions in PMML, imported values and imports of anything but DMN models.

# Features
- **Every DMN hit policy**: UNIQUE, ANY, PRIORITY, FIRST, OUTPUT ORDER, RULE ORDER, and COLLECT with SUM,
  MIN, MAX and COUNT.
- **Validation when the table is built**: overlapping rules, conflicting outputs, rules that can never be
  selected, gaps, and default outputs no input can reach.
- **Bitset matching**: one lookup per column and a bitwise AND. Memory grows linearly with the table.
- **The full FEEL language**, with its built-in functions, in cells, input expressions, output entries and literal
  expressions.
- **[Java functions](docs/GUIDE.md#java-functions-a-model-calls) a model defines**, only those the application lists.
- **Decision requirement graphs**: decision tables, literal and boxed expressions, business knowledge
  models, decision services and imported models.
- **Rules from code, Excel, CSV or DMN** (DMN 1.1 to 1.5), and DMN export.
- **Typed columns**: strings, numbers, booleans, dates, times, date-times and durations, with or without
  a time zone, and list inputs.
- **Immutable, thread-safe engines** with no runtime dependencies.
- **Null-safe from Kotlin**: the API is annotated with [JSpecify](https://jspecify.dev), so Kotlin, NullAway and
  IntelliJ see which values may be null. A [Kotlin DSL](docs/INTEGRATIONS.md#kotlin-dsl) builds engines in code.
- **[Maven and Gradle plugins](docs/INTEGRATIONS.md#build-plugins)** that validate tables at build time
  and generate typed classes, in Java or [Kotlin](docs/INTEGRATIONS.md#kotlin-in-generated-code).
- **[Spring Boot, Micronaut and Quarkus integrations](docs/INTEGRATIONS.md#frameworks)** that inject one
  engine per decision and refuse to start with an invalid table.
- **[GraalVM native images](docs/INTEGRATIONS.md#native-images)** with no configuration for Praecepta.

# Installation
Praecepta needs Java 21 or later. CI tests it on Java 21 and on Java 25, the latest long-term-support release.

```xml
<!-- the engine: no runtime dependencies, a JPMS module (io.github.brunopacheco1.praecepta.engine) -->
<dependency>
  <groupId>io.github.brunopacheco1</groupId>
  <artifactId>praecepta-engine</artifactId>
  <version>0.17.0</version>
</dependency>

<!-- optional: load rules from Excel or CSV at runtime (brings Apache POI) -->
<dependency>
  <groupId>io.github.brunopacheco1</groupId>
  <artifactId>praecepta-loader</artifactId>
  <version>0.17.0</version>
</dependency>
```

Or let your build or framework do it:

| You use | Add | What it does |
|---|---|---|
| Maven | [`praecepta-maven-plugin`](docs/INTEGRATIONS.md#maven-plugin) | Validates tables at build time and generates typed classes. Your application ships only the engine. |
| Gradle | [plugin `io.github.brunopacheco1.praecepta`](docs/INTEGRATIONS.md#gradle-plugin) | The same, for Gradle 8.5 and later. |
| Spring Boot 4 | [`praecepta-spring-boot4-starter`](docs/INTEGRATIONS.md#spring-boot) | Loads the DMN files under `rules/` at startup and injects one engine per decision. Adds an Actuator endpoint that reports each decision. |
| Micronaut 4.6+ | [`praecepta-micronaut4`](docs/INTEGRATIONS.md#micronaut) | The same, for Micronaut, with a management endpoint. |
| Micronaut 5.1+ | [`praecepta-micronaut5`](docs/INTEGRATIONS.md#micronaut) | The same, for Micronaut 5, on Java 25 or later. |
| Quarkus 3.40+ | [`praecepta-quarkus3`](docs/INTEGRATIONS.md#quarkus) | Validates the tables while Quarkus builds the application, and injects one engine per decision. Compiles the Excel and CSV tables you declare, and reloads tables in dev mode. |
| Quarkus 4 | [`praecepta-quarkus4`](docs/INTEGRATIONS.md#quarkus) | The same, for Quarkus 4. |
| Another framework, or none | [`praecepta-integration`](docs/INTEGRATIONS.md#without-a-framework) | Loads DMN files into named engines. |
| Kotlin | [`praecepta-kotlin`](docs/INTEGRATIONS.md#kotlin-dsl) | A DSL that builds engines in Kotlin code: `praeceptaEngine { rule { "age" between 18..65 } }`. |
| DMN files written for Camunda 7 | [`praecepta-camunda7`](docs/GUIDE.md#files-from-camunda-7) | Converts a file once into DMN that Praecepta reads and that gives Camunda 7's results, and lists every change. |

[What each framework module adds](docs/INTEGRATIONS.md#what-each-module-adds-to-its-framework) compares the three side by side.
The framework modules' engines take maps of text; for typed inputs and outputs in a framework application, use the
build plugins' generated classes, with or without a module
([typed decisions in a framework application](docs/INTEGRATIONS.md#typed-decisions-in-a-framework-application)).

Every module is on Maven Central under the same version. Every release is signed and has an SBOM, SLSA
Build Level 2 provenance (`gh attestation verify`) and third-party notices on its
[GitHub release](https://github.com/brunopacheco1/praecepta/releases).
[Reproducible Central](https://github.com/jvm-repo-rebuild/reproducible-central/blob/master/content/io/github/brunopacheco1/praecepta/README.md)
rebuilds each release and checks that it matches Maven Central bit for bit.

# Getting started
The [user guide](docs/GUIDE.md) covers cells, typed columns, list inputs, hit policies, validation, DMN
files and decision graphs.

## A table in code
```java
record Order(String country, String segment) {}
record Discount(String grade) {}

var rules = List.of(
        new Praeceptum(1, new PraeceptaInput(Map.of("country", "PT", "segment", "SMB")),
                new PraeceptaOutput(Map.of("grade", "A"))),
        new Praeceptum(2, new PraeceptaInput(Map.of("country", "PT,ES", "segment", "")),
                new PraeceptaOutput(Map.of("grade", "B"))));

var engine = PraeceptaEngine.<Order, Discount>builder()
        .hitPolicy(HitPolicy.FIRST)
        .input("country", Order::country)          // bind each column to a getter
        .input("segment", Order::segment)
        .output(output -> new Discount(output.values().get("grade")))
        .rules(rules)
        .build();

engine.evaluate(new Order("PT", "SMB"));   // [Discount[grade=A]]
engine.evaluate(new Order("FR", "SMB"));   // [] - no rule matches
engine.evaluateOne(new Order("PT", "SMB")); // Discount[grade=A], without the list; null if no rule matches
engine.validationReport();                 // static findings, such as unreachable rules
```

In a cell, blank means "any value" and `PT,ES` means "PT or ES". Cells are DMN FEEL unary tests:
`< 18`, `[18..65)`, `not("FR")`, `date("2025-01-31")`. See [cells](docs/GUIDE.md#cells).

The same table in Kotlin, with [`praecepta-kotlin`](docs/INTEGRATIONS.md#kotlin-dsl):

```kotlin
val engine = praeceptaEngine<Order, Discount> {
    hitPolicy = HitPolicy.FIRST
    input("country") { it.country }
    input("segment") { it.segment }
    rule { "country" eq "PT"; "segment" eq "SMB"; output("grade", "A") }
    rule { "country" oneOf listOf("PT", "ES"); output("grade", "B") }
    output { Discount(it["grade"]!!) }
}
```

## A table from a DMN file
```java
DecisionTable table;
try (var dmn = Files.newInputStream(Path.of("discount.dmn"))) {
    table = DmnReader.read(dmn);
}
var engine = PraeceptaEngine.<Customer, String>builder()
        .table(table)                              // hit policy, columns, value lists and rules
        .input("country", Customer::country)
        .numberInput("age", Customer::age)
        .output(output -> output.values().get("tier"))
        .build();
```

## A decision requirement graph
```java
DecisionGraph graph;
try (var dmn = Files.newInputStream(Path.of("credit.dmn"))) {
    graph = DecisionGraph.read(dmn);
}
graph.evaluate("Monthly Limit", Map.of("Applicant Age", 30, "Income", 1200));   // 200
graph.validationReport();                      // cycles, missing requirements, type mismatches...
```

## Typed classes from your build
The Maven and Gradle plugins compile a table into records and a class
([setup](docs/INTEGRATIONS.md#build-plugins)):

```java
Optional<DiscountOutput> discount = Discount.evaluate(new DiscountInput(DiscountInput.Country.PT, new BigDecimal(30)));
```

## Beans in your framework
Put DMN files under `src/main/resources/rules/` and add the integration for
[Spring Boot, Micronaut or Quarkus](docs/INTEGRATIONS.md#frameworks):

```java
@Service
class Pricing {
    private final Decisions decisions;

    Pricing(Decisions decisions) {
        this.decisions = decisions;
    }

    List<Map<String, String>> discounts(String country, int age) {
        return decisions.evaluate("Discount", Map.of("country", country, "age", Integer.toString(age)));
    }
}
```

# What Praecepta is not
- **Not a process engine, a modeller or a server.** It is a library your application calls.
- **Not an engine that runs the Java code a model names.** Only functions on the application's list run, an empty list
  allows none, and there is no wildcard. Without a list, a model that defines a function in Java is rejected, and so are
  functions in PMML, list or not. This is a deliberate exception to DMN 1.5, for security
  ([known deviations](docs/DMN-CONFORMANCE.md#known-deviations)). The list is a setting of the
  [build plugins](docs/GUIDE.md#java-functions-a-model-calls) and the
  [frameworks](docs/INTEGRATIONS.md#java-functions-in-a-framework-application), or an object in your code.

If you need one of these, use an engine that has it, such as Camunda or Drools.

# DMN conformance
`praecepta-tck` runs the whole [DMN Technology Compatibility Kit](https://github.com/dmn-tck/tck)
(TCK) in every build: every model of compliance levels 2 and 3.

| | Result nodes | Share |
|---|---:|---:|
| Pass | 3,536 | 99.7 % |
| Fail | 9 | 0.3 % |
| **Total** | **3,545** | |

- The 9 failures are [known](praecepta-tck/README.md#known-failures): loan payments that the kit states to about
  15 digits, several of them off in their last digits, where FEEL has 34 decimal digits.
- 18 of those that pass are the kit's Java functions: the run
  [lists the ones they call](praecepta-tck/README.md#java-functions). Without a list, 3,518 pass.
- [praecepta-tck/RESULTS.md](praecepta-tck/RESULTS.md) has the results per model.
- The build fails when a check that passed stops passing.
- Praecepta judges semantics by DMN 1.5 and the TCK alone. Where both leave a case open,
  [docs/DMN-CONFORMANCE.md](docs/DMN-CONFORMANCE.md) records what Praecepta does.
- Praecepta is [based on DMN 1.5](docs/DMN-CONFORMANCE.md#conformance-claim), as DMN 1.5's clause 2.1 lets software
  that does not fully match its compliance points say: it rejects functions in PMML
  ([#254](https://github.com/brunopacheco1/praecepta/issues/254)), imported values ([#245](https://github.com/brunopacheco1/praecepta/issues/245)) and imports of anything but DMN
  models ([#246](https://github.com/brunopacheco1/praecepta/issues/246)), and calls only the Java functions an application
  lists ([#250](https://github.com/brunopacheco1/praecepta/issues/250)). A claim of Conformance Level 2 needs imported values
  and those imports; Level 3 is not possible while functions in PMML are rejected.

# Benchmarks
`praecepta-benchmarks` compares Praecepta in-process with Camunda 8's DMN engine and Drools DMN, using
[JMH](https://github.com/openjdk/jmh). Every engine reads the same DMN document, and each run first
checks that all engines give the same answers.

| On an Apple M2 Pro | Praecepta | Camunda 8 | Drools |
|---|---:|---:|---:|
| One decision, a real table of 119 rules | 0.21 µs | 17.4 µs | 40.6 µs |
| One decision, 1,000 mixed rules | 0.49 µs | 278 µs | 234 µs |
| One decision of a decision requirement graph | 0.38 µs | 4.72 µs | 5.82 µs |
| Heap retained, 10,000 mixed rules | 5.8 MB | 147 MB | 116 MB |
| First decision in a fresh JVM | 101 ms | 480 ms | 372 ms |

These numbers come from the [run of
2026-12-01](praecepta-benchmarks/results/2026-12-01-apple-m2-pro-full/summary.md) on the code of Praecepta 0.14
(commit `fb211d9`), with Java 25. On decision tables Praecepta is 28 to 2,000 times faster than both engines, from
10 to 10,000 rules, and 3,600 to 4,400 times on a lookup table of 10,000 codes; on a decision requirement graph, 12
to 15 times. Beyond decision tables the lead is smaller: on business knowledge models, boxed contexts and
relations, FEEL over lists, string and date built-ins, and the boxed expressions of DMN 1.4, the [feature
models](praecepta-benchmarks/results/2026-12-01-apple-m2-pro-full/features/summary.md) put Praecepta 2 to 51 times
ahead. The narrowest gap is a loan formula in a business knowledge model, where Praecepta is twice as fast as
Camunda. Camunda does not read the boxed expressions of DMN 1.4.

Praecepta runs in three modes, each timed on the same models in fresh processes:

| On an Apple M2 Pro | Runtime loading | Generated classes | Native image |
|---|---:|---:|---:|
| One decision, the real table of 119 rules | 0.23 µs | 0.11 µs | 0.16 µs |
| One decision, 1,000 mixed rules | 0.53 µs | 0.48 µs | 0.59 µs |
| First decision, from process start | 155–349 ms | 161–333 ms | 7.2–94 ms |
| Peak resident memory, steady state | 227–426 MB | 220–363 MB | 62–66 MB |
| Throughput, 4 threads against 1 | 3.9–4.0× | 3.9–4.0× | 3.8× |

These come from a [later run](praecepta-benchmarks/results/2026-12-01-apple-m2-pro-full/modes/summary.md), on the
code of Praecepta 0.15.0-SNAPSHOT (commit `afc0b27`), with Java 25 and GraalVM CE 25.6 for the native image, timed by
a plain `main` harness, as JMH does not run in a native image. The native image starts in milliseconds and needs a
fraction of the memory; the generated classes are the fastest per decision, 1.1 to 2.1 times as fast as runtime
loading; runtime loading reads DMN that changes without a build. The JVM ran with its default heap settings, so its
memory is how far the heap grew, not what Praecepta needs.

The website's [performance report](https://bruno.pacheco.lu/praecepta/performance/) shows the whole run as
charts. [praecepta-benchmarks/README.md](praecepta-benchmarks/README.md) explains the tables, the benchmarks and
how to run them. Every published run is kept whole under
[praecepta-benchmarks/results](praecepta-benchmarks/results), with its logs and raw results.

# Building and testing
Building Praecepta needs Java 21 or later and Maven 3.9 or later:

```
mvn clean verify
```

This runs the unit tests, the property-based tests, which check the engine against a naive reference
implementation on random tables, and the DMN TCK. [CONTRIBUTING.md](CONTRIBUTING.md) has the rest.

# Documentation
- [User guide](docs/GUIDE.md): tables, cells, DMN files and decision graphs.
- [Integrations](docs/INTEGRATIONS.md): the build plugins, the framework integrations and native images.
- [Architecture](docs/ARCHITECTURE.md): how Praecepta is built, in C4 diagrams.
- [DMN conformance](docs/DMN-CONFORMANCE.md): what Praecepta implements of DMN 1.5, the cases DMN 1.5 and its TCK leave
  open, and the known deviations.
- [Roadmap](docs/ROADMAP.md) and [changelog](CHANGELOG.md).
- [Security assurance case](docs/SECURITY-ASSURANCE.md) and [security policy](SECURITY.md).
- [Governance](GOVERNANCE.md), [contributing](CONTRIBUTING.md) and
  [code of conduct](CODE_OF_CONDUCT.md).

# License
Praecepta is licensed under the [Apache License 2.0](LICENSE); see also [NOTICE](NOTICE). Every file
carries an SPDX header or is covered by [REUSE.toml](REUSE.toml), and the repository is
[REUSE](https://reuse.software)-compliant. Each published module ships a CycloneDX SBOM.
