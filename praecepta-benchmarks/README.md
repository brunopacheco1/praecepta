<!--
SPDX-FileCopyrightText: Bruno Pacheco

SPDX-License-Identifier: Apache-2.0
-->

# praecepta-benchmarks

How fast Praecepta decides, against Camunda 8's DMN engine (dmn-scala, as Zeebe embeds it) and Drools DMN, measured
with [JMH](https://github.com/openjdk/jmh). Every engine reads the same DMN document and must give the same answers
as Praecepta built straight from the rules before it is timed. Not published to Maven Central.

The full report, with every number: **[bruno.pacheco.lu/praecepta/performance](https://bruno.pacheco.lu/praecepta/performance/)**.

## Results
All on an Apple M2 Pro, Java 25. Quote a number with its run (see [Published runs](#published-runs)).

**Against Camunda and Drools:** Praecepta is 28–4,400× faster on decision tables, 12–15× on a decision requirement
graph, and 2–51× on FEEL, business knowledge models and boxed expressions. It answers in 0.21 µs on a real table of
119 rules, against 17–41 µs.

![How many times longer Camunda 8 and Drools take than Praecepta](charts/speedup.svg)

**As tables grow:** Praecepta indexes the rules, so 10,000 rules cost it a few times what 10 do; the others take about
ten times as long for ten times the rules.

![Time per decision as the table grows](charts/latency.svg)

**Runtime loading, generated classes or native image:**

- **Start-up and memory: the native image.** First answer 7.2–94 ms after the process starts, against 155–349 ms on
  the JVM; 62–66 MB of memory, against 220–426 MB (a JVM with its default heap).
- **Time per decision: the generated classes.** 1.1–2.1× as fast as runtime loading. The native image takes 1.2–1.5×
  their time.
- **DMN that changes without a build: runtime loading.** It starts as fast as the generated classes.

![Praecepta's three modes](charts/modes.svg)

**Tuning the native image:** Oracle GraalVM's profile-guided optimisation (PGO) brings the native image from
1.21–1.46× the generated classes' time to 1.10–1.13×, and its defaults take 0.84–0.98× GraalVM CE's time. Oracle
GraalVM is not open source, so every other figure stays on GraalVM CE; and the profile was trained on the measured
workload, which suits it better than production traffic would.

![Tuning the native image](charts/native-tuning.svg)

The charts are generated with the [performance report](../site/performance/make_page.py): run
`python3 site/performance/make_page.py` after publishing a run.

## Run it
```
./mvnw -pl praecepta-benchmarks -am package -DskipTests
praecepta-benchmarks/run-benchmarks.sh               # everything, about 3.5 hours
praecepta-benchmarks/run-benchmarks.sh quick         # a few tables, about 25 minutes
praecepta-benchmarks/run-benchmarks.sh smoke         # every suite at its smallest: checks they run, measures nothing
SUITES=modes praecepta-benchmarks/run-benchmarks.sh full <directory>      # only some suites
java -jar praecepta-benchmarks/target/benchmarks.jar EvaluationBenchmark -p table=real   # one benchmark
```

- A run writes everything into one directory under `results/`: raw JMH results, logs, the machine and versions
  (`environment.txt`), each command line (`commands.txt`), the jar's SHA-256, and a summary (`summary.md`,
  `results.csv`).
- To publish, run `full` on a quiet machine on mains power. The `Benchmarks` GitHub workflow runs any profile on
  demand; its runners are noisy, so use it to spot regressions, not to publish.
- The native image of the `modes` suite needs GraalVM (`GRAALVM_HOME`, or `native-image` on the `PATH`); without it
  the suite skips that mode.

## Published runs
Each directory under [`results/`](results) is one whole run; its `environment.txt` names the version and commit.

| Run | What it is |
|---|---|
| [`2026-12-01-apple-m2-pro-full`](results/2026-12-01-apple-m2-pro-full) | Every suite, Praecepta 0.14, against Camunda and Drools: the report's main run. |
| [`…/features`](results/2026-12-01-apple-m2-pro-full/features) | The models beyond decision tables, a later run. |
| [`…/modes`](results/2026-12-01-apple-m2-pro-full/modes) | Praecepta's three modes, 0.15.0-SNAPSHOT, GraalVM CE 25.6.5.1. |
| [`2026-12-05-apple-m2-pro-oracle-graalvm`](results/2026-12-05-apple-m2-pro-oracle-graalvm) | The modes again, with Oracle GraalVM's native images (defaults and PGO; no G1, which macOS lacks). |
| [`2026-11-07-…`](results) | Earlier runs, of Praecepta 0.2, on the M2 Pro and a GitHub runner. |

## Reference

<details>
<summary><strong>Benchmarks</strong>: what each class measures</summary>

| Benchmark | Measures |
|---|---|
| `EvaluationBenchmark` | Latency of one decision. `-p workload=match` (every input matches a rule) or `nomatch` (none does). Add `-bm sample` for percentiles and `-prof gc` for the memory allocated per decision. |
| `ThroughputBenchmark` | Decisions per millisecond with one engine shared by `-t <n>` threads. |
| `LifecycleBenchmark` | Reading the DMN and building the engine, in a warm JVM. |
| `FirstDecisionBenchmark` | Reading the DMN, building the engine and evaluating one input in a fresh JVM. Needs fixtures; see `run-benchmarks.sh`. |
| `GraphBenchmark` | One decision of a decision requirement graph: two decision tables and a literal expression. |
| `GraphVirtualThreadBenchmark` | `GraphBenchmark`'s decision, each on a new virtual thread, as a server that starts one per request; `startOnly` is the thread alone. Praecepta only, not in a suite. |
| `FeatureBenchmark` | One decision of a model beyond a decision table, `-p model=...` (see Feature models below). |
| `InputPathBenchmark` | The real table fed as a map, as generated records or as enums. Praecepta only, in the `modes` suite. |
| `FootprintReport` | Retained heap and build time. A `main`, not JMH: `java -cp praecepta-benchmarks/target/benchmarks.jar io.github.brunopacheco1.praecepta.benchmarks.FootprintReport praecepta real`. |
| `ModesHarness` | Praecepta in one of its modes, in a fresh process: first decision, steady-state latency, peak memory, throughput. A `main`, so that it runs in a native image too. |
| `ModesBenchmark`, `ModesThroughputBenchmark` | The JVM modes of `ModesHarness` under JMH, to check the harness against JMH. |

`SUITES` takes any of `footprint`, `scale`, `columns`, `policies`, `nomatch`, `graph`, `features`, `tails`,
`throughput`, `build`, `first-decision` and `modes`, separated by commas.
</details>

<details>
<summary><strong>Tables</strong>: <code>-p table=...</code></summary>

| Table | Content | Hit policy |
|---|---|---|
| `real` | The bundled table of 119 rules and 13 columns. | FIRST |
| `synthetic-<rules>[x<columns>]` | Generated string tables whose rules overlap. | COLLECT |
| `mixed-<rules>[x<columns>]` | Generated tables that mix string, number and date columns, with comparisons, intervals and `not(...)`. | COLLECT |
| `unique-<rules>[x<columns>]` | Generated string tables whose rules never overlap. | UNIQUE |
| `lookup-<rules>[x<columns>]` | Generated string tables with a value per rule, as in a price list by product code. | COLLECT |

A suffix `-first`, `-priority`, `-ruleorder`, `-collect` or `-unique` changes only the hit policy: `mixed-1000-first`
has the rules of `mixed-1000`.
</details>

<details>
<summary><strong>Feature models</strong>: DMN beyond decision tables, <code>-p model=...</code></summary>

Each model under [`src/main/resources/features`](src/main/resources/features) is checked against answers computed in
plain Java (`FeatureModel`), judged by the DMN 1.5 specification, before it is timed.

| Model | Decision | Exercises | Engines |
|---|---|---|---|
| `bkm` | `MonthlyPayment` | Business knowledge models: a boxed invocation of a literal expression, and a FEEL call of a decision table. | all |
| `context` | `Quote` | A boxed context whose entries read one another, with a nested context and a final result. | all |
| `relation` | `ShippingPrice` | A boxed relation of 24 rows, queried with a filter, a path and `min`. | all |
| `lists` | `OrderTotal` | FEEL over a list of structured input: `for`, `every`, a filter, a path, `sum`, `count`, `min`. | all |
| `strings` | `Label` | String built-ins: `substring`, `upper case`, `lower case`, `split`, `string join`, `matches`, `replace`, `string length`. | all |
| `dates` | `Schedule` | Date built-ins and arithmetic: `years and months duration`, `day of week`, `week of year`, a date plus `P1M`. | all |
| `boxed` | `Score` | The boxed filter, iterator, quantifiers and conditional that DMN 1.4 added. | Praecepta, Drools |

An engine that cannot read or evaluate a model is not run on it, and the summary marks it "not supported".
`FeatureContendersAgreeTest` fails when such an engine starts to give the model's answers, so a newer release is
noticed. Camunda 1.12.7 does not read the boxed expressions of DMN 1.4.
</details>

<details>
<summary><strong>Modes</strong>: how the <code>modes</code> suite measures runtime loading, generated classes and native image</summary>

| Mode | What runs |
|---|---|
| `runtime` | The DMN document, read at startup with `DmnReader` (a table) or `DecisionGraph.read` (a graph); inputs as maps. |
| `generated` | The classes praecepta-maven-plugin generates; inputs as their records, with enums for value lists. They read the same engine from their DMN resource when they load. |
| `native` | The generated classes compiled by GraalVM's `native-image`, with its defaults (Serial GC, no profile-guided optimisation). |
| `oracle`, `oracle-pgo`, `oracle-g1`, `oracle-pgo-g1` | The same, compiled by Oracle GraalVM (see below). |

The models are `real` (the real table), `mixed-1000` (generated from
[`src/main/rules/mixed-1000.csv`](src/main/rules/mixed-1000.csv)) and `credit` (the `MonthlyLimit` decision of
[`graphs/credit.dmn`](src/main/resources/graphs/credit.dmn)).

JMH does not run in a native image, so a plain `main`, `ModesHarness`, times every mode, from `modes.jar` (the harness,
the generated classes and praecepta-engine, as an application ships them) or from that jar compiled. Each run is a
fresh process:

1. It reads the first input, builds the decision, evaluates it and prints when `main` started and when the answer
   came; the script notes the process start, so it has the time to the first answer. `--first` stops there.
2. Otherwise it prepares the whole workload (4,096 inputs) and checks every answer against runtime loading's
   (`ModeFixtures`). A disagreement stops it.
3. It warms up for `--warmup-seconds`, then times `--decisions` decisions in one loop (the mean) and as many again each
   on its own (the percentiles, which include reading the clock, `timer_ns`).
4. With `--threads T`, `T` threads share the decider instead, each checking a pass over the workload first, and it
   prints the decisions per millisecond of all threads together (`ops_ms`).

For each model and mode, the suite runs 10 first-decision runs (3 with `quick`), one steady-state run (10 s of warm-up
and 10,000,000 decisions; 3 s and 2,000,000 with `quick`) and one throughput run per thread count (1, 4, 8), each a row
of `modes.txt`. Peak memory comes from `/proc` on Linux and from `/usr/bin/time -l` on macOS. It then runs
`ModesBenchmark`, `ModesThroughputBenchmark` and `InputPathBenchmark` under JMH. The harness agrees with JMH within
2–22% on the mean and within 16% on throughput with 1 and 4 threads; with 8 threads they differ by up to 1.5×, so
those figures are rough.

```
java -cp praecepta-benchmarks/target/benchmarks.jar \
  io.github.brunopacheco1.praecepta.benchmarks.ModeFixtures modes-fixtures       # the models' DMN, inputs and answers
java -jar praecepta-benchmarks/target/modes.jar generated real modes-fixtures --first
java -jar praecepta-benchmarks/target/modes.jar runtime credit modes-fixtures --warmup-seconds 10 --decisions 10000000
java -jar praecepta-benchmarks/target/modes.jar generated real modes-fixtures --threads 8 --seconds 10
./mvnw -pl praecepta-benchmarks -am package -DskipTests -Pmodes-native            # GraalVM only
praecepta-benchmarks/target/praecepta-modes native mixed-1000 modes-fixtures
```

The suite builds each native image with the `modes-native` Maven profile and rebuilds it only when `modes.jar`, the
GraalVM or the options change (`target/<image>.built`). To publish a modes run next to a full run, write it into the
full run's `modes/` directory; the report reads it from there.
</details>

<details>
<summary><strong>Oracle GraalVM</strong>: profile-guided optimisation and G1</summary>

Oracle GraalVM adds profile-guided optimisation (PGO), profiles inferred by a machine-learning model when there is
none, and the G1 collector in native images (Linux on x64 and AArch64 only). It is free to use under the
[GraalVM Free Terms and Conditions](https://www.oracle.com/downloads/licenses/graal-free-license.html), but not open
source, so a run with it is a labelled comparison. With `ORACLE_GRAALVM_HOME` set, the `modes` suite adds one mode per
variant in `ORACLE_VARIANTS` (by default all four; `default,pgo` where there is no G1, as on macOS):

| Variant | Mode | How the image is built |
|---|---|---|
| `default` | `oracle` | Oracle GraalVM's defaults: Serial GC, profiles inferred by its model. |
| `pgo` | `oracle-pgo` | An instrumented image (`--pgo-instrument`), a training run on each model (`--warmup-seconds 0 --decisions 1000000`), then `--pgo` with the three profiles. |
| `g1` | `oracle-g1` | `--gc=G1`. |
| `pgo-g1` | `oracle-pgo-g1` | Both. |

Run both GraalVMs for the same JDK on one machine; `summary.md` and the report compare each variant with `native`:

```
GRAALVM_HOME=/path/to/graalvm-community-25 ORACLE_GRAALVM_HOME=/path/to/oracle-graalvm-25 \
  SUITES=modes praecepta-benchmarks/run-benchmarks.sh full
```

`environment.txt` records each image's GraalVM, options and SHA-256; `commands.txt` the builds and training runs. The
G1 variants are still to be measured on Linux ([#243](https://github.com/brunopacheco1/praecepta/issues/243)); CI's
`Benchmarks` workflow with `oracle` checks that they build and run.
</details>

<details>
<summary><strong>Engines</strong>: <code>-p engine=...</code></summary>

`praecepta`, `camunda` and `drools` by default. `drools-alphanetwork` runs Drools with its experimental alpha-network
compilation of decision tables, the closest equivalent of Praecepta's index. It is not in the default comparison: on
Drools 10.2.0 it cannot compile tables with several outputs or RULE ORDER tables, and on those it compiles it disagrees
with default Drools on most inputs. Use it to re-check newer Drools releases.
</details>
