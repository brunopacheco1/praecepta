<!--
SPDX-FileCopyrightText: Bruno Pacheco

SPDX-License-Identifier: Apache-2.0
-->

# Contributing to Praecepta

Thanks for helping. Bug reports, questions and pull requests are all welcome.

## Before you start
[GOVERNANCE.md](GOVERNANCE.md) explains how the project is run and how to become a maintainer.
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) explains the design.

- For anything larger than a small fix, open an issue first so we can agree on the approach.
- Security problems: do **not** open a public issue; see [SECURITY.md](SECURITY.md).
- Everyone taking part follows the [code of conduct](CODE_OF_CONDUCT.md).

## Building
Praecepta needs **Java 21** or later and Maven 3.9+:

```
mvn verify
```

This runs the unit tests and the property-based tests, runs the Maven plugin's integration tests
(`praecepta-maven-plugin/src/it`, skip with `-Dinvoker.skip`), checks the SPDX header of every Java
source and POM, writes a CycloneDX SBOM per module (`target/bom.json`), and compares each published
module's public API with the release that `praecepta.api.baseline` names in the parent POM
([japicmp](https://siom79.github.io/japicmp/), report in `target/japicmp`). Until 1.0 the API check only
reports: CI lists every module's changes in the job summary of *Build & test (Java 25)*, and warns about
incompatible ones.

Every build runs the checks of the native-image test project (`praecepta-maven-plugin/src/it/native-app`)
on the JVM. To build it as a native executable and run that too, use GraalVM (for JDK 21 or later) as the
JDK and enable the `native` profile; it takes a few minutes, and CI does it in the `Native image` workflow:

```
mvn -pl praecepta-maven-plugin -am verify -Pnative
```

The Spring Boot, Micronaut and Quarkus integrations are built natively by the test applications of
`praecepta-native-tests` (`src/it/*-app`), which are in the reactor only with the `native-frameworks`
profile. Each takes a few minutes and GraalVM for JDK 25 (on GraalVM for JDK 21 only the Micronaut one runs:
Spring Boot 4 and Quarkus 3.40 need 25), and CI runs them in the `Native frameworks` workflow;
`-Dinvoker.test` picks one:

```
mvn -P native-frameworks -pl praecepta-native-tests -am verify -DskipTests -Dinvoker.test=quarkus3-app
```

The Gradle plugin's functional tests build small Gradle projects with Gradle TestKit, which downloads
a Gradle distribution, so they run only when asked for, on a Java that Gradle version runs on:

```
mvn -pl praecepta-gradle-plugin -am verify -P gradle-functional [-Dpraecepta.gradle.version=8.5]
```

The Spring Boot, Micronaut and Quarkus modules are tested in the default build, each against its
framework (Quarkus with `QuarkusExtensionTest` and `QuarkusDevModeTest`, dev mode included).
[docs/INTEGRATIONS.md](docs/INTEGRATIONS.md) has what every integration must do alike.

The code targets **Java 21** (`--release 21`): newer language features or APIs fail to compile.
CI builds and tests with the latest long-term-support JDK (25), as the release is built, and tests on
Java 21, the baseline ([support policy](GOVERNANCE.md#what-is-supported)). It runs the Maven plugin's integration tests on Maven 3.9,
3.10 and 4.0 (on pull requests only when the plugin, the engine or a POM changes), and the Gradle
plugin's functional tests on Gradle 8.5, 8.14 and 9 and a check that the Plugin Portal build publishes
Maven's files unchanged (on pull requests only when that plugin, the compiler, loader or engine changes),
the native-image test project with GraalVM for JDK 21 (on pull requests only when what goes into
the executable changes), and the framework applications natively, one per framework major, each once, on
GraalVM for the higher of Java 21 and its framework's baseline (on main, weekly, and on pull requests only when
a framework module, the integration core or the applications change). A pull request builds only the
applications its changes concern: a framework module's change builds that framework's application, and a
change to what they all depend on builds them all (`.github/scripts/native_apps.py`, which lists the
applications). A newer push to a pull request cancels the checks still running for the previous one.

### Dependency downloads
A build downloads its dependencies from Maven Central, and so do the test projects the invoker builds, each
into a repository of its own (`target/it-repo`). To keep a failed download from failing a build:
- **Retries:** `.mvn/maven.config` makes Maven retry a request that fails on the network or gets 429, 500,
  502, 503 or 504, up to five times, in every build, local ones included (both property names: the
  resolver of Maven 3.10 reads `aether.transport.http.*`, that of Maven 3.9 `aether.connector.http.*`).
- **Once more, on a 404:** Maven Central sometimes answers 404 for a few seconds for artifacts it has, and
  Maven neither retries a 404 nor asks again later. In CI, `.github/scripts/retry_downloads.py` runs a build
  that failed on an unresolved artifact once more, after deleting the resolver's records of failed
  downloads. A build that fails for any other reason is not run again.
- **Cache:** the workflows restore the Maven repositories, the invoker's included, with
  `.github/actions/maven-cache`, so a build downloads only what the cache lacks. A pull request that changes
  a POM restores the newest cache and downloads only what is new. Caches are saved from main only, so a
  pull request cannot put anything in one, and main starts them afresh each month, so versions no longer
  used do not pile up. Neither cache holds Praecepta's own artifacts. The release builds without a cache:
  it resolves everything from Maven Central ([docs/RELEASING.md](docs/RELEASING.md)).

To work without the network once the dependencies are downloaded, build offline: `./mvnw -o verify`.

## Code style
The code follows standard Java conventions; the build enforces them, so a pull request that breaks
them fails before the tests run:
- **Checkstyle** (`checkstyle.xml`, in the `validate` phase): Java naming (test methods may use
  `snake_case`), 4-space indentation without tabs, braces on every block, explicit imports with
  none unused, whitespace around operators and after commas and keywords, no trailing whitespace,
  and lines of at most 150 characters (long string literals, imports and URLs excepted).
- **ktlint** (its `ktlint_official` style, in the `validate` phase) checks the Kotlin of `praecepta-kotlin`,
  the one Kotlin module; `./mvnw -pl praecepta-kotlin ktlint:format` fixes most of what it reports.
- **Compiler warnings are errors** (`-Xlint:all -Werror`; for Kotlin, `-Werror`, with explicit API mode for
  the published API). Suppress a warning only where it cannot be fixed, as narrowly as possible, with a
  comment saying why.
- **SonarCloud** reviews every pull request. Its quality gate must pass: on new code, A ratings for
  reliability, security and maintainability, at least 80 % coverage, at most 3 % duplication, and every
  security hotspot reviewed. Beyond the gate, a pull request must leave **no open SonarCloud issue**: CI
  lists them at their lines and fails. Where a rule does not fit, a maintainer marks the issue "won't fix"
  or "false positive" in SonarCloud, with the reason.
- **CodeQL** runs GitHub's `security-and-quality` queries on the Java code and the workflows. Fix what it
  reports, or dismiss the alert with the reason.
- **Package layers** of the engine: `LayeringTest` fails if `feel`, `beans` or `dmn` use the engine's
  root package, or if `feel` or `beans` use `dmn` or `exceptions`.
- **No reflection, network, file or process access** in what runs in an application: `CodeRulesTest`, in the
  engine's tests, has lists of what the code may use of the JDK, and fails the build of the module whose code uses
  anything else. Where that is harmless, such as another stream that reads what it is given, add it to the lists.
  A class that cannot do without something more gets an exemption in the test for just that, with its reason. The
  parent POM's `code-rules` execution runs the test on each module whose POM sets `praecepta.code-rules.phase` to
  `test`; a new module that runs in an application sets it too.

Run `mvn validate` to check the style alone.

## Fuzzing
`CellParser` and `DmnReader` read untrusted input, so they have [Jazzer](https://github.com/CodeIntelligenceTesting/jazzer)
fuzz tests (`*FuzzTest`). Every build replays their saved inputs; to fuzz for real (5 minutes per
target), run:

```
JAZZER_FUZZ=1 mvn -pl praecepta-engine test -Dtest=CellParserFuzzTest
```

`Camunda7ConverterFuzzTest` of `praecepta-camunda7` does the same for the converter, which any file must convert once
or reject; the weekly workflow runs it, ClusterFuzzLite does not.

A crash saves its input under `src/test/resources/.../<Test>Inputs/<method>/crash-*`: fix the bug
and commit that file, so it stays a regression test. The `Fuzzing` workflow does the same weekly.

Each fuzz test calls a plain Jazzer target (`*Fuzzer`), which [ClusterFuzzLite](https://google.github.io/clusterfuzzlite/)
also runs for 5 minutes on every pull request that touches the engine (`.clusterfuzzlite/`, the
`ClusterFuzzLite` workflow). Its report names the crashing input; save it the same way.

## Mutation testing
[PIT](https://pitest.org) changes the compiled engine a little at a time (a `<` becomes a `<=`, a
method returns null) and runs the tests that cover the changed line against each change, a *mutant*.
A mutant that no test fails for has *survived*: the tests run that line but do not check what it does.

PIT is not part of the default build. Run it on the classes you work on, as globs separated by commas:

```
mvn -pl praecepta-engine -P mutation test-compile pitest:mutationCoverage \
    -Dpit.targetClasses='io.github.brunopacheco1.praecepta.engine.Masks,io.github.brunopacheco1.praecepta.engine.HitPolicies*'
```

Without `-Dpit.targetClasses` it mutates the whole engine, which takes hours. It takes about two
seconds per mutant: 4 minutes for `Masks` (126 mutants). Most of that goes to the property-based tests,
which run hundreds of tries per mutant; `-Dpit.excludedTestClasses='**.*PropertiesTest'` leaves them
out. The ten classes of the table engine (1,369 mutants) then take 10 minutes, but mutants that only
a property kills count as survivors. `-Dpit.threads` sets the number of test JVMs (4). The fuzz tests
and `FeelExpressionStackTest` never run under PIT; `FeelNestingTest` checks the parser's nesting bounds in its place. With two JVMs and without the property tests, the
whole `feel` package (about 3,000 mutants) takes 20 minutes and the `dmn` package (810) 4; the table engine
with the property tests, 37 minutes.

The engine's own tests do not reach everything the DMN TCK does. The profile `mutation-tck`, with `mutation`, counts
the TCK too: it puts `praecepta-tck`'s classes and test classes on PIT's class path and runs `TckMutationTest`, which evaluates the
whole kit (about 3 seconds) and fails on the first result node that `baseline.txt` has passing and that no longer
passes. PIT runs it only for a mutant the faster engine tests do not kill. Compile the TCK's tests first:

```
mvn -pl praecepta-tck -am test-compile
mvn -pl praecepta-engine -P mutation,mutation-tck test-compile pitest:mutationCoverage \
    -Dpit.targetClasses='io.github.brunopacheco1.praecepta.engine.feel.FeelParser' -Dpit.threads=2 \
    -Dpit.excludedTestClasses='**.*PropertiesTest'
```

With the TCK, `FeelParser` (310 mutants) takes 10 minutes with two JVMs and without the property tests.

The report is `praecepta-engine/target/pit-reports/index.html`, with `mutations.xml` beside it. It
shows each class's source: a red line has a mutant that survived, and its number in the margin says
which change no test noticed. To read a survivor, ask what the change does to the result:
- if a caller would see a different value, exception or message, a test is missing: write the one
  that fails with the change, in the test class of that area;
- if nothing outside the method can tell (a faster path that gives the same answer, a bound a caller
  never reaches), the mutant is *equivalent*: leave it;
- "no coverage" means no test runs the line at all, with or without the change.

Some survivors are PIT's, not the tests': a mutant in a static initializer (the `register` methods that
list FEEL's built-in functions) runs once per JVM, before PIT can change it, and a removed call to
`steps(...)`, which counts an evaluation's work, shows only against the limit of a million steps.

The score is a way to find missing tests, not a target: do not write a test only to kill a mutant.

`praecepta-compiler` has a `mutation` profile too, which mutates the compiler and runs its tests. PIT runs on one
module, and the compiler reads the engine, the loader and the integration from the local repository, so install them
first, then run PIT on the compiler alone:

```
mvn -pl praecepta-compiler -am install -DskipTests
mvn -pl praecepta-compiler -P mutation test-compile pitest:mutationCoverage \
    -Dpit.targetClasses='io.github.brunopacheco1.praecepta.compiler.JavaNames,io.github.brunopacheco1.praecepta.compiler.Kotlin*'
```

The tests that run the Java and Kotlin compilers on the generated sources make it slower per mutant than the engine;
`-Dpit.excludedTestClasses='**.Kotlin*Test'` leaves the Kotlin ones out. The report is
`praecepta-compiler/target/pit-reports/index.html`.

## Adding a module
A new integration or other module needs these, and nothing else:
1. **Reactor:** a `<module>` line in the parent POM, after `praecepta-maven-plugin` and before
   `praecepta-benchmarks`. The module is a directory directly under the repository root, and its parent
   is the reactor's parent POM (`../pom.xml`), so the release command and Reproducible Central's version
   rewrite (`pom.xml */pom.xml`) reach it as they are.
2. **Versions:** every dependency and plugin version is a property in the parent POM, in a block
   commented with the issue (`<!-- Spring Boot starter (#20) -->`), and only exact, current, stable
   releases from Maven Central. A framework's BOM is imported in the module's own
   `<dependencyManagement>` (importing it in the parent would change the versions every other module
   resolves), with its version property in the parent. The parent's JUnit artifacts are declared one by
   one rather than imported from `junit-bom`, since a module's `<dependencyManagement>` is published with
   it and no consumer needs JUnit's; being declared, they also win over the JUnit a framework's BOM
   manages. A test that needs another JUnit artifact adds it there. The enforcer's `dependencyConvergence`
   applies to every module.
3. **Publishing:** nothing to list. The release builds every module but the benchmarks
   and publishes every one that does not opt out; the GitHub release, provenance and third-party notices
   find the published jars themselves (`.github/scripts/published_modules.py`). A module that must never
   be published (test projects, samples) sets `skipPublishing`, `maven.deploy.skip`,
   `maven.install.skip`, `cyclonedx.skip` and `japicmp.skip` to `true`, as `praecepta-native-tests` does; it is
   still built and tested in the release. A published module's API is checked from the first release
   that has it: until then the module sets `japicmp.skip`, which the pull request that sets
   `praecepta.api.baseline` to that release removes ([docs/RELEASING.md](docs/RELEASING.md), step 4).
4. **SBOM and licences:** every published module writes `target/bom.json`, and CI checks all of them
   against the licence allowlist and scans them for known vulnerabilities, without being told about new
   modules. Framework dependencies the application always has (Spring Boot, Micronaut, the Gradle and Maven
   APIs) are `provided`, so they are not part of what Praecepta ships. Quarkus is the exception: an
   extension must depend on `quarkus-arc` (and its deployment module on `quarkus-arc-deployment`), so
   the licence check allows the Jakarta EE APIs for every module and Quarkus' build-time licences for
   `praecepta-quarkus3-deployment` and `praecepta-quarkus4-deployment` only. If the licence
   check rejects a dependency, raise it in the pull request rather than widening the allowlist there.
5. **API documentation:** the website publishes every published module's Javadoc at
   `api/<directory without "praecepta-">` (`api/spring-boot-starter`, `api/quarkus`) with no change to
   `pages.yml`; link it from `site/index.html` when the module is released.
6. **CI load:** the default `mvn verify` (every pull request, on Java 21 and 25) runs a module's fast
   tests only, seconds rather than minutes. Slow checks (other Gradle or framework versions, native
   images) get a workflow of their own that runs on pull requests only when the module's paths (or what it
   is built from) change, always on main and weekly, and cancels superseded runs, as
   `maven-versions.yml` does. The required checks need no change.
7. **Files:** SPDX headers, Checkstyle and `-Werror`, as for every module (see *Pull requests*).
8. **Documentation:** a row in the README's installation table, a row in the modules table of
   [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), a section in
   [docs/INTEGRATIONS.md](docs/INTEGRATIONS.md) for an integration, a line under `## [Unreleased]` in
   `CHANGELOG.md`, and Javadoc on public types.

## Pull requests
1. Fork the repository and create a branch from `main`.
2. Keep the change focused, and add or update tests. Engine changes should keep
   `EngineMatchesReferencePropertiesTest` (the engine against a naive reference) passing.
3. New files need an SPDX header. `mvn license:format` adds it to Java sources and POMs; for other
   files copy an existing header, or list data files in `REUSE.toml`. CI runs
   [`reuse lint`](https://reuse.software).
4. New dependencies must have a licence compatible with Apache-2.0; CI checks the SBOMs against an
   allowlist in `.github/scripts/check_sbom_licenses.py`.
5. Describe what changed and why in the pull request, and add a line to `CHANGELOG.md` under
   *Unreleased*. A change the API check reports as incompatible gets an upgrade note there.
6. `main` only changes through pull requests that pass the required checks, are up to date with
   `main`, and are approved by a code owner (`.github/CODEOWNERS`). Every commit on `main` is signed:
   pull requests are squash-merged, so the commit GitHub creates for the merge is the signed one, and
   the commits on your branch need not be signed.

## Licensing of contributions
Praecepta is licensed under the [Apache License 2.0](LICENSE). Unless you state otherwise, any
contribution you submit is licensed under the same terms, as section 5 of the licence describes.
No separate contributor agreement or sign-off is required.
