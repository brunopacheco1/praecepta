<!--
SPDX-FileCopyrightText: Bruno Pacheco

SPDX-License-Identifier: Apache-2.0
-->

# Roadmap

What Praecepta intends to do next. These are intentions, not promises: priorities follow what users ask
for, so a 👍 or a comment on an issue moves it up. [GOVERNANCE.md](../GOVERNANCE.md) explains how the
project decides. The [changelog](../CHANGELOG.md) lists what each release brought.

## Where it stands
Praecepta implements DMN 1.5 but for three features it rejects: external functions, by design for now
([#250](https://github.com/brunopacheco1/praecepta/issues/250)), imported values ([#245](https://github.com/brunopacheco1/praecepta/issues/245)) and imports of anything but DMN models
([#246](https://github.com/brunopacheco1/praecepta/issues/246)); [what it implements](DMN-CONFORMANCE.md#conformance-claim)
lists the rest by clause. It passes 3,514 of the 3,541 checks of the DMN TCK ([results](../praecepta-tck/RESULTS.md)),
and the results of 0.14.0 are submitted to the [DMN TCK results site](https://dmn-tck.github.io/tck/). It has modules for
Spring Boot 4, Micronaut 4 and 5, and Quarkus 3 and 4, a Kotlin DSL and Kotlin code from its build plugins, and the
[performance report](https://bruno.pacheco.lu/praecepta/performance/) compares it with Camunda 8 and Drools, and its
three modes with each other.

## Before 1.0
Everything planned comes before 1.0. The project's baselines do not change before 1.0: Java 21, and the oldest
framework and build-tool versions supported today.

### 0.16: benchmarks on Linux, and a steadier CI
- A Linux benchmark machine that can be rebuilt exactly, for long runs and native builds ([#249](https://github.com/brunopacheco1/praecepta/issues/249)).
- On that machine, benchmarks of Oracle GraalVM's G1 native images, which macOS cannot build ([#243](https://github.com/brunopacheco1/praecepta/issues/243)).
- CI jobs that no longer fail on Maven Central's rate limits ([#238](https://github.com/brunopacheco1/praecepta/issues/238)).

### 0.17: what a model may reach
External functions ([#250](https://github.com/brunopacheco1/praecepta/issues/250)), imported values ([#245](https://github.com/brunopacheco1/praecepta/issues/245)) and XML Schema imports
([#246](https://github.com/brunopacheco1/praecepta/issues/246)) all let a model reach something its caller did not hand over. 0.17 starts with a threat review of
the three, then decides for each whether Praecepta supports it, and how, or keeps rejecting it. Imported values and
XML Schema imports are what a claim of Conformance Level 2 needs.

### Not in a milestone
- A reusable evaluator for a graph decision, if a use case needs it ([#234](https://github.com/brunopacheco1/praecepta/issues/234)).
- Unnamed patterns, once the baseline is the next LTS ([#227](https://github.com/brunopacheco1/praecepta/issues/227)).

## 1.0
1.0 is released only once Praecepta has been tested with a real use case ([#162](https://github.com/brunopacheco1/praecepta/issues/162)): real tables or
models that an application depends on, run on a release candidate as a user would, with every problem it
finds fixed first. Nothing else waits for 1.0.

With 1.0 come a stable API, after which breaking changes wait for a major version, and the
[statement of what Praecepta implements of DMN 1.5](DMN-CONFORMANCE.md#conformance-claim): that it is based on DMN
1.5, with every clause it implements and the TCK's evidence, and what it does not implement. Unless imported values
([#245](https://github.com/brunopacheco1/praecepta/issues/245)) and imports of anything but DMN models
([#246](https://github.com/brunopacheco1/praecepta/issues/246)) come first, which a claim of Conformance Level 2 needs,
1.0 claims no conformance level; Level 3 is not possible while external functions are rejected ([#250](https://github.com/brunopacheco1/praecepta/issues/250)).

## The project itself
- Find a second maintainer, so that someone other than its author reviews every change.
- Keep the OpenSSF Best Practices silver badge current, and work towards gold, which needs a second
  maintainer.
- Keep the security work current: fuzzing, dependency updates and the
  [assurance case](SECURITY-ASSURANCE.md).
