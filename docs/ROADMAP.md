<!--
SPDX-FileCopyrightText: Bruno Pacheco

SPDX-License-Identifier: Apache-2.0
-->

# Roadmap

What Praecepta intends to do next. These are intentions, not promises: priorities follow what users ask
for, so a 👍 or a comment on an issue moves it up. [GOVERNANCE.md](../GOVERNANCE.md) explains how the
project decides. The [changelog](../CHANGELOG.md) lists what each release brought.

## Where it stands
Praecepta evaluates all of DMN 1.5 except external functions, which it rejects by design. It passes
3,514 of the 3,541 checks of the DMN TCK ([results](../praecepta-tck/RESULTS.md)). It has modules for Spring Boot 4,
Micronaut 4 and 5, and Quarkus 3 and 4. The results of 0.14 are to be listed on the
[DMN TCK results site](https://dmn-tck.github.io/tck/) ([#149](https://github.com/brunopacheco1/praecepta/issues/149)), and the
[performance report](https://bruno.pacheco.lu/praecepta/performance/) compares it with Camunda 8 and Drools.

## Before 1.0
Everything planned comes before 1.0, in one release. The milestones list every issue. The project's
baselines do not change before 1.0: Java 21, and the oldest framework and build-tool versions supported
today.

**[0.15](https://github.com/brunopacheco1/praecepta/milestone/14): the playground and Kotlin**
- An online playground ([#21](https://github.com/brunopacheco1/praecepta/issues/21)): paste a table, see its validation report and evaluate inputs,
  without installing anything.
- Praecepta for Kotlin: a null-safe API through [JSpecify](https://jspecify.dev) ([#104](https://github.com/brunopacheco1/praecepta/issues/104)), Kotlin
  code from the build plugins ([#105](https://github.com/brunopacheco1/praecepta/issues/105)) and a Kotlin DSL ([#106](https://github.com/brunopacheco1/praecepta/issues/106)).
- Website guides for the Maven plugin, Spring Boot, Micronaut and Quarkus, as the Gradle plugin has
  ([#206](https://github.com/brunopacheco1/praecepta/issues/206)): what each supports, its versions, settings, beans,
  endpoints and native images.
- Benchmarks of Praecepta's three modes, runtime loading, generated classes and native image
  ([#222](https://github.com/brunopacheco1/praecepta/issues/222)): start-up, steady-state latency, memory and size
  of each, on the same models, so that the website can state what each mode costs or saves.

## 1.0
1.0 is released only once Praecepta has been tested with a real use case ([#162](https://github.com/brunopacheco1/praecepta/issues/162)): real tables or
models that an application depends on, run on a release candidate as a user would, with every problem it
finds fixed first. Nothing else waits for 1.0.

With 1.0 come a stable API, after which breaking changes wait for a major version, and the
[statement of what Praecepta implements of DMN 1.5](DMN-CONFORMANCE.md#conformance-claim): that it is based on DMN
1.5, with every clause it implements and the TCK's evidence, and what it does not implement. Unless imported values
([#245](https://github.com/brunopacheco1/praecepta/issues/245)) and imports of anything but DMN models
([#246](https://github.com/brunopacheco1/praecepta/issues/246)) come first, which a claim of Conformance Level 2 needs,
1.0 claims no conformance level; Level 3 is not possible while external functions are rejected, which is permanent.

## The project itself
- Find a second maintainer, so that someone other than its author reviews every change.
- Keep the OpenSSF Best Practices silver badge current, and work towards gold, which needs a second
  maintainer.
- Keep the security work current: fuzzing, dependency updates and the
  [assurance case](SECURITY-ASSURANCE.md).
