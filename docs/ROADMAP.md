<!--
SPDX-FileCopyrightText: Bruno Pacheco

SPDX-License-Identifier: Apache-2.0
-->

# Roadmap

What Praecepta intends to do next. These are intentions, not promises: priorities follow what users ask
for, so a 👍 or a comment on an issue moves it up. [GOVERNANCE.md](../GOVERNANCE.md) explains how the
project decides. The [changelog](../CHANGELOG.md) lists what each release brought.

## Where it stands
Praecepta implements DMN 1.5 but for three features it rejects: functions in PMML, by design for now
([#254](https://github.com/brunopacheco1/praecepta/issues/254)), imported values ([#245](https://github.com/brunopacheco1/praecepta/issues/245)) and imports of anything but DMN models
([#246](https://github.com/brunopacheco1/praecepta/issues/246)). Functions in Java it calls only where the application lists them
([#250](https://github.com/brunopacheco1/praecepta/issues/250), not released yet);
[what it implements](DMN-CONFORMANCE.md#conformance-claim)
lists the rest by clause. It passes 3,536 of the 3,545 checks of the DMN TCK ([results](../praecepta-tck/RESULTS.md)), 18 of
them with a list of the Java functions the kit calls, and its results are submitted to the [DMN TCK results site](https://dmn-tck.github.io/tck/) with the kit's own runner for
Praecepta, so that anyone can reproduce them. It has modules for
Spring Boot 4, Micronaut 4 and 5, and Quarkus 3 and 4, a Kotlin DSL and Kotlin code from its build plugins, and the
[performance report](https://bruno.pacheco.lu/praecepta/performance/) compares it with Camunda 8 and Drools, and its
three modes with each other.

## Before 1.0
Before 1.0, only the real use case remains ([1.0](#10)). The rest waits until after it, for real use cases to show what
matters ([After 1.0](#after-10)): the project's own tooling, the hardening a threat review found, and the DMN features
that let a model reach outside itself. The project's baselines do not change before 1.0:
Java 21, and the oldest framework and build-tool versions supported today.

### Not in a milestone
- A reusable evaluator for a graph decision, if a use case needs it ([#234](https://github.com/brunopacheco1/praecepta/issues/234)).
- Unnamed patterns, once the baseline is the next LTS ([#227](https://github.com/brunopacheco1/praecepta/issues/227)).

## 1.0
1.0 is released only once Praecepta has been tested with a real use case ([#162](https://github.com/brunopacheco1/praecepta/issues/162)): real tables or
models that an application depends on, run on a release candidate as a user would, with every problem it
finds fixed first. Nothing else waits for 1.0.

With 1.0 come a stable API, after which breaking changes wait for a major version, and the
[statement of what Praecepta implements of DMN 1.5](DMN-CONFORMANCE.md#conformance-claim): that it is based on DMN
1.5, with every clause it implements and the TCK's evidence, and what it does not implement. 1.0 claims no conformance level:
imported values and XML Schema imports, which Level 2 needs, come after it ([1.4](#14-what-a-model-may-reach)), and
Level 3 is not possible while functions in PMML are rejected ([1.5](#15-pmml)).

## After 1.0
What waits for real use cases. The tooling of 1.1 and 1.2 is marked as technical debt.

### 1.1: a simpler, steadier CI
A pull request runs about 30 jobs, and one in three needs a re-run because Maven Central refused a download. CI is to
build Praecepta once, run fewer and larger jobs, and run the full compatibility matrix on release pull requests and
weekly instead of on every pull request ([#252](https://github.com/brunopacheco1/praecepta/issues/252)), with caches and retries for what is left ([#238](https://github.com/brunopacheco1/praecepta/issues/238)).

### 1.2: benchmarks on Linux
A Linux benchmark machine on Gcore, created and deleted for each batch of runs ([#249](https://github.com/brunopacheco1/praecepta/issues/249)), and on it benchmarks
of Oracle GraalVM's G1 native images, which macOS cannot build ([#243](https://github.com/brunopacheco1/praecepta/issues/243)).

### 1.3: hardening
The residual risks the threat review found in what Praecepta does today
([threats and risks](SECURITY-ASSURANCE.md#threats-and-risks)): a test that reading DMN never follows a URL in the
document ([#255](https://github.com/brunopacheco1/praecepta/issues/255)), the build plugins resolving an import only to a file of its kind ([#256](https://github.com/brunopacheco1/praecepta/issues/256)), a way
for framework applications to keep models loaded together from importing one another ([#257](https://github.com/brunopacheco1/praecepta/issues/257)).
The architecture test that enforces "no reflection, network, file or process access" ([#258](https://github.com/brunopacheco1/praecepta/issues/258)) is
done, for the next release.

### 1.4: what a model may reach
Each in the narrowest form the threat review allows. Java functions, which the application lists and adds in code, never
found by reflection, are done in the engine, for the next release ([#250](https://github.com/brunopacheco1/praecepta/issues/250)). To come are the setting for that list in
the build plugins, and then in the framework integrations ([#260](https://github.com/brunopacheco1/praecepta/issues/260)). The resolver is told the import's type, so existing resolvers
never serve new kinds of documents ([#259](https://github.com/brunopacheco1/praecepta/issues/259)). Imported values, as text taken from a DMN model the resolver
returns ([#245](https://github.com/brunopacheco1/praecepta/issues/245)). XML Schema imports, as a small subset
read by Praecepta's own reader ([#246](https://github.com/brunopacheco1/praecepta/issues/246)).

### 1.5: PMML
What PMML is, what DMN uses it for, and whether to support it: keep rejecting it, or bind it to functions the
application registers, so that Praecepta never opens a PMML document ([#254](https://github.com/brunopacheco1/praecepta/issues/254)).

## The project itself
- Find a second maintainer, so that someone other than its author reviews every change.
- Keep the OpenSSF Best Practices silver badge current, and work towards gold, which needs a second
  maintainer.
- Keep the security work current: fuzzing, dependency updates and the
  [assurance case](SECURITY-ASSURANCE.md).
