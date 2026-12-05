<!--
SPDX-FileCopyrightText: Bruno Pacheco

SPDX-License-Identifier: Apache-2.0
-->

# praecepta-benchmarks

Compares Praecepta in-process with Camunda 8's DMN engine (dmn-scala, as Zeebe embeds it) and Drools
DMN, using [JMH](https://github.com/openjdk/jmh). Not published.

Every engine reads the same DMN document. Before a run measures anything, it checks that every engine
returns the same answers as Praecepta built straight from the rules (`CrossCheck`), and the harness
refuses to time engines that disagree.

## Running
```
mvn -pl praecepta-benchmarks -am package -DskipTests
praecepta-benchmarks/run-benchmarks.sh               # everything, about 3.5 hours
praecepta-benchmarks/run-benchmarks.sh quick         # a few tables, about 25 minutes
praecepta-benchmarks/run-benchmarks.sh smoke         # every suite at its smallest: checks they run, measures nothing
SUITES=features praecepta-benchmarks/run-benchmarks.sh full <directory>   # only these suites
java -jar praecepta-benchmarks/target/benchmarks.jar EvaluationBenchmark -p table=real   # one benchmark
java -cp praecepta-benchmarks/target/benchmarks.jar \
  io.github.brunopacheco1.praecepta.benchmarks.FootprintReport praecepta real           # retained heap
```

`run-benchmarks.sh` runs the whole matrix and writes everything into one directory under `results/`: the
raw JMH results, every log, the machine and versions (`environment.txt`), each command line
(`commands.txt`), the SHA-256 of the jar that ran, and a summary (`summary.md`, `results.csv`).
`SUITES` limits a run to the suites it names, separated by commas: `footprint`, `scale`, `columns`,
`policies`, `nomatch`, `graph`, `features`, `tails`, `throughput`, `build`, `first-decision` and `modes`
(see [Modes](#modes)). Such a run records the suites in `environment.txt`.

To publish numbers, use the `full` profile on a quiet machine on mains power. The `Benchmarks` GitHub
workflow runs either profile on demand and uploads the results. Shared runners are noisy: use them to
spot large regressions, not to publish numbers.

## Benchmarks

| Benchmark | Measures |
|---|---|
| `EvaluationBenchmark` | Latency of one decision. `-p workload=match` (every input matches a rule) or `nomatch` (none does). Add `-bm sample` for percentiles and `-prof gc` for the memory allocated per decision. |
| `ThroughputBenchmark` | Decisions per millisecond with one engine shared by `-t <n>` threads. |
| `LifecycleBenchmark` | Reading the DMN and building the engine, in a warm JVM. |
| `FirstDecisionBenchmark` | Reading the DMN, building the engine and evaluating one input in a fresh JVM. Needs fixtures; see `run-benchmarks.sh`. |
| `InputPathBenchmark` | The real table fed as a map, as generated records or as enums. Praecepta only; `run-benchmarks.sh` runs it in the `modes` suite. |
| `GraphBenchmark` | One decision of a decision requirement graph: two decision tables and a literal expression. |
| `GraphVirtualThreadBenchmark` | `GraphBenchmark`'s decision, each on a new virtual thread, as a server that starts one per request evaluates it; `startOnly` is the thread alone. Praecepta only, and not in a suite of `run-benchmarks.sh`. Add `-prof gc` for the memory allocated per decision, which counts what a thread's first evaluation allocates. |
| `FeatureBenchmark` | One decision of a model of decision logic beyond a decision table, `-p model=...` (see [Feature models](#feature-models)). Add `-prof gc` for the memory allocated per decision. |
| `FootprintReport` | Retained heap and build time. A `main`, not JMH. |
| `ModesHarness` | Praecepta in one of its three modes: the first decision in a fresh process, steady-state latency, peak memory. A `main`, not JMH, so that it runs in a native image too. See [Modes](#modes). |
| `ModesBenchmark` | The JVM modes of `ModesHarness` under JMH, to check the harness against JMH. |

## Tables
Choose a table with `-p table=...`:

| Table | Content | Hit policy |
|---|---|---|
| `real` | The bundled table of 119 rules and 13 columns. | FIRST |
| `synthetic-<rules>[x<columns>]` | Generated string tables whose rules overlap. | COLLECT |
| `mixed-<rules>[x<columns>]` | Generated tables that mix string, number and date columns, with comparisons, intervals and `not(...)`. | COLLECT |
| `unique-<rules>[x<columns>]` | Generated string tables whose rules never overlap. | UNIQUE |
| `lookup-<rules>[x<columns>]` | Generated string tables with a value per rule, as in a price list by product code. | COLLECT |

A suffix `-first`, `-priority`, `-ruleorder`, `-collect` or `-unique` changes only the hit policy:
`mixed-1000-first` has the rules of `mixed-1000`.

## Feature models
`FeatureBenchmark` evaluates one decision of each model under
[`src/main/resources/features`](src/main/resources/features). Every model checks each engine against its
answers computed in plain Java (`FeatureModel`), judged by the DMN 1.5 specification, before it times it.

| Model | Decision | Exercises | Engines |
|---|---|---|---|
| `bkm` | `MonthlyPayment` | Business knowledge models: a boxed invocation of a literal expression, and a FEEL call of a decision table. | all |
| `context` | `Quote` | A boxed context whose entries read one another, with a nested context and a final result. | all |
| `relation` | `ShippingPrice` | A boxed relation of 24 rows, queried with a filter, a path and `min`. | all |
| `lists` | `OrderTotal` | FEEL over a list of structured input: `for`, `every`, a filter, a path, `sum`, `count`, `min`. | all |
| `strings` | `Label` | String built-ins: `substring`, `upper case`, `lower case`, `split`, `string join`, `matches`, `replace`, `string length`. | all |
| `dates` | `Schedule` | Date built-ins and arithmetic: `years and months duration`, `day of week`, `week of year`, a date plus `P1M`. | all |
| `boxed` | `Score` | The boxed filter, iterator, quantifiers and conditional that DMN 1.4 added. | Praecepta, Drools |

An engine that cannot read or evaluate a model is not run on it (`FeatureModel.engines()`), and the
summary marks it "not supported". `FeatureContendersAgreeTest` fails when such an engine starts to give
the model's answers, so a newer release is noticed. Camunda 1.12.7 does not read the boxed expressions of
DMN 1.4.

## Modes
An application runs Praecepta in one of three ways, and the `modes` suite measures each on the same models:

| Mode | What runs |
|---|---|
| `runtime` | The DMN document, read at startup with `DmnReader` (a table) or `DecisionGraph.read` (a graph); inputs as maps. |
| `generated` | The classes praecepta-maven-plugin generates; inputs as their records, with enums for value lists. They read the same engine from their DMN resource when they load: what they save is the build-time validation, Apache POI at runtime, and maps. |
| `native` | The generated classes compiled by GraalVM's `native-image` (with its defaults: Serial GC, no profile-guided optimisation). |
| `oracle`, `oracle-pgo`, `oracle-g1`, `oracle-pgo-g1` | The same, compiled by Oracle GraalVM: its defaults, with profile-guided optimisation, with G1, or both. Only with `ORACLE_GRAALVM_HOME`: see [Oracle GraalVM](#oracle-graalvm-profile-guided-optimisation-and-g1). |

The models are `real` (the real table; generated as `RealEnums`), `mixed-1000` (the `mixed-1000` table; generated from
[`src/main/rules/mixed-1000.csv`](src/main/rules/mixed-1000.csv), which `ModesTest` keeps equal to the generator)
and `credit` (the `MonthlyLimit` decision of [`graphs/credit.dmn`](src/main/resources/graphs/credit.dmn)).

JMH does not run in a native image, so a plain `main`, `ModesHarness`, times every mode. It runs from `modes.jar`,
which holds only the harness, the generated classes and praecepta-engine, as an application would ship them; the
native image is that jar compiled. Each run is a fresh process:

1. It reads the first input, builds the decision in its mode (the runtime mode reads `<model>.dmn`), evaluates it,
   and prints the times `main` started and the answer came (`main_us`, `answer_us`, microseconds since the epoch).
   The script notes the process start just before it starts the process, so it has the time from process start to
   the first answer. With `--first`, the harness stops there.
2. Otherwise it prepares every input of the workload (4,096, as the JMH benchmarks use) as its mode takes them, and
   checks every answer against those of runtime loading (`<model>.answers`, which `ModeFixtures` writes after
   checking runtime loading against Praecepta built straight from the rules, or against the graph's answers computed
   in plain Java). A disagreement stops it.
3. It warms up for `--warmup-seconds`, then times `--decisions` decisions in one loop, for the mean, and as many
   again each on its own, for the percentiles (a histogram with buckets under 2% wide). The percentiles include
   reading the clock, whose cost it prints (`timer_ns`).
4. With `--threads T` it measures throughput instead of step 3: `T` threads share the one decider, as the threads of
   a web service share an engine, each walking the workload from its own offset. Each first checks one pass over the
   workload against the answers, then they warm up together for `--warmup-seconds` and decide for `--seconds`. It
   prints the decisions per millisecond of all threads together (`ops_ms`), the sum of each thread's count over its
   own measured time, as JMH's throughput mode does.

It prints one line: `result mode=... model=... main_us=... answer_us=... mean_ns=... p50_ns=... p90_ns=... p99_ns=...
p999_ns=... max_ns=... timer_ns=... rss_kb=...` (with `--threads`, `threads=... seconds=... decisions=... ops_ms=...`
in place of the latencies), where `rss_kb` is the peak resident memory from `/proc/self/status`
on Linux (`-` elsewhere).

```
java -cp praecepta-benchmarks/target/benchmarks.jar \
  io.github.brunopacheco1.praecepta.benchmarks.ModeFixtures modes-fixtures       # the models' DMN, inputs and answers
java -jar praecepta-benchmarks/target/modes.jar generated real modes-fixtures --first
java -jar praecepta-benchmarks/target/modes.jar runtime credit modes-fixtures --warmup-seconds 10 --decisions 10000000
java -jar praecepta-benchmarks/target/modes.jar generated real modes-fixtures --threads 8 --warmup-seconds 10 --seconds 10
./mvnw -pl praecepta-benchmarks -am package -DskipTests -Pmodes-native            # GraalVM only
praecepta-benchmarks/target/praecepta-modes native mixed-1000 modes-fixtures
SUITES=modes praecepta-benchmarks/run-benchmarks.sh full                          # the whole suite
```

The `modes` suite runs, for each model in each mode, 10 runs (3 with `quick`) that stop at the first answer, and one
steady-state run (10 seconds of warm-up and 10,000,000 decisions; 3 seconds and 2,000,000 with `quick`), and one
throughput run for each thread count of the `throughput` suite (1, 4 and 8; 10 seconds of warm-up and 10 of
measurement, 3 and 3 with `quick`), each a row of `modes.txt` (tab-separated: the times in ms from process start, the
peak memory in kB, the latencies in ns, the size in bytes of `modes.jar` or of the executable, and the threads and
decisions per ms of a throughput run). On Linux the harness
reads the peak memory; on macOS, which has no `/proc`, `/usr/bin/time -l` measures it, in an extra run for the first
decision, so that the runs timed for it are not wrapped. Then it runs `ModesBenchmark` (JMH's average and sample
time, `modes-jmh.json`) and `ModesThroughputBenchmark` (JMH's throughput with `-t` threads sharing one decider,
`modes-throughput-<threads>.json`) on the JVM modes, for comparing the harness with JMH, and `InputPathBenchmark`
(`modes-inputs.json`). `summarise.py` sets them side by side.

The native mode needs GraalVM: the suite builds the image with the `modes-native` Maven profile when `GRAALVM_HOME`
is set or `native-image` is on the `PATH`, and records GraalVM's edition and version in `environment.txt`. It
rebuilds an image only when `modes.jar`, the GraalVM or the options changed (`target/<image>.built` keeps them; the
build is reproducible). Without GraalVM it skips the native mode and says so. To publish a run of the modes alone
next to a full run, write it into the full run's `modes/` directory, as `features/` is; the performance report reads
it from there.

### Oracle GraalVM: profile-guided optimisation and G1
The `native` mode is GraalVM Community's image with its defaults, and the published figures stay on it: anyone can
reproduce them. Oracle GraalVM adds what Community lacks for steady-state speed: profile-guided optimisation (PGO),
profiles inferred by a machine-learning model when there is none, and the G1 collector in native images (Linux on x64
and AArch64 only). It is free to use, benchmarking included, under the
[GraalVM Free Terms and Conditions](https://www.oracle.com/downloads/licenses/graal-free-license.html), but it is
not open source, so a run with it is a labelled comparison. With `ORACLE_GRAALVM_HOME` set, the suite adds a mode for
each Oracle GraalVM variant in `ORACLE_VARIANTS` (separated by commas; by default all four, or `default,pgo` where
native images have no G1, such as macOS):

| Variant | Mode | How the image is built |
|---|---|---|
| `default` | `oracle` | Oracle GraalVM's defaults: Serial GC, profiles inferred by its model. |
| `pgo` | `oracle-pgo` | An instrumented image (`--pgo-instrument`), a training run of the harness on each model (`--warmup-seconds 0 --decisions 1000000`; the measured workload, so the profile suits it better than a profile of production traffic would), then the image built with `--pgo` and the three profiles. |
| `g1` | `oracle-g1` | `--gc=G1`. |
| `pgo-g1` | `oracle-pgo-g1` | Both. |

Each variant is the same `modes-native` build, into `target/praecepta-modes-<mode>`, with its options in
`NATIVE_IMAGE_OPTIONS`. `environment.txt` records each image's GraalVM, options and SHA-256, and `commands.txt` the
builds and training runs (their output is in `modes-native.log` and `modes-pgo.log`). `summary.md` and the
performance report set each variant against the `native` mode, as ratios, so run both GraalVMs, for the same JDK, on
one machine:

```
GRAALVM_HOME=/path/to/graalvm-community-25 ORACLE_GRAALVM_HOME=/path/to/oracle-graalvm-25 \
  SUITES=modes praecepta-benchmarks/run-benchmarks.sh full
```

G1 needs Linux, so the Apple M2 Pro runs `default` and `pgo` only. CI runs all four (the Benchmarks workflow with
`oracle`) to check that the variants build and run; its runners are too noisy for published latency figures.

What Oracle GraalVM changes, as the published run
[`results/2026-12-05-apple-m2-pro-oracle-graalvm`](results/2026-12-05-apple-m2-pro-oracle-graalvm) shows it (Praecepta
0.15.0-SNAPSHOT on the Apple M2 Pro; GraalVM CE and Oracle GraalVM 25.6.5.1, both for JDK 25.0.5.1; Temurin 25 for
the JVM modes; no G1, which macOS lacks):

- **PGO closes most of the gap to the JIT.** The PGO image takes 0.76–0.93× the time per decision of GraalVM
  Community's (`credit` gains the most: 395 ns against 523) and makes 1.11–1.37× its decisions per ms, with 1 thread as
  with 8. Against the generated classes on the JIT, in the same run, the native image goes from 1.21–1.46× their time
  per decision to 1.10–1.13×, and from 71–81% of their throughput with 8 threads to 88–99%. Its executable is the
  smallest, 16.1 MB against 18.3 MB, and its first decision comes sooner (0.57–0.97×; 52 ms against 92 on
  `mixed-1000`).
- **Oracle GraalVM's defaults gain less, and not everywhere:** 0.84–0.98× the time per decision (`mixed-1000` hardly
  changes), 1.00–1.19× the throughput, and an executable 1.23× as large (22.5 MB).
- **Memory does not change:** peak resident memory is within 5% of GraalVM Community's in both.

The profile came from training on the measured workload, so these figures are the most PGO can give here; a profile
of production traffic would suit it less. What G1 changes is still to be measured, on Linux.

What each mode is good for, as the published run
[`results/2026-12-01-apple-m2-pro-full/modes`](results/2026-12-01-apple-m2-pro-full/modes) shows it (Praecepta
0.15.0-SNAPSHOT on an Apple M2 Pro, Temurin 25 for the JVM modes, GraalVM CE 25.6.5.1 for the native image):

- **Start-up and memory: the native image.** Its first decision comes 7.2–94 ms after process start, against
  155–349 ms on the JVM, and its peak resident memory is 15–64 MB at the first decision and 62–66 MB over the
  steady-state run, against 80–141 MB and 220–426 MB (the JVM with its default heap settings, so the latter is how
  far the heap grew, not what the engine needs). The executable is 18 MB and needs nothing else; `modes.jar` is
  0.9 MB and needs a JVM. Reading a large table still costs it: on `mixed-1000` most of its 94 ms is spent there.
- **Steady state: the generated classes.** A decision takes 110–476 ns, 1.1–2.1× as fast as runtime loading; the
  most on `real`, whose value lists become enums (`InputPathBenchmark`: 237 ns as a map, 156 as a record of strings,
  115 with enums). The native image takes 1.2–1.5× the time of the generated classes per decision.
- **Throughput: every mode scales with threads.** One decider shared by 4 threads makes 3.8–4.0× the decisions per
  ms of one thread, in every mode, and by 8 threads 7.2–9.5× (above 8×, runtime loading on `credit`, is the noise of
  the 8-thread runs: JMH has it at 7.1×); the native image makes 69–82% of the generated classes' decisions per ms, with 1
  thread as with 8 (`real`: 6,459 and 47,611 against 9,177 and 67,225).
- **Runtime loading** starts no slower than the generated classes (their first decision is within 15% of each
  other, both reading the DMN document when they start, runtime loading the faster on `real`): it is for DMN
  documents that change without a build.

The harness agrees with JMH on the JVM modes within 2–22% of the mean, and within 16% on throughput with 1 and 4
threads. With 8 threads the two differ by up to 1.5× (`real`, generated classes: 67,225 against JMH's 44,861 ± 7,673),
so the 8-thread figures are rough, and differences between modes at 8 threads that JMH does not show (runtime loading
ahead of the generated classes on `credit`) are noise (`summary.md`).

## Engines
Choose engines with `-p engine=praecepta,camunda,drools`.

`drools-alphanetwork` runs Drools with its experimental alpha-network compilation of decision tables,
the closest equivalent of Praecepta's index. It is not part of the default comparison: on Drools 10.2.0
it cannot compile tables with several outputs or RULE ORDER tables, and on the tables it compiles it
disagrees with default Drools on most inputs. Use it to re-check newer Drools releases.

## Published runs
Each directory under [`results/`](results) holds one run, whole, so anyone can audit it. Its
`environment.txt` names the Praecepta version and commit that ran. Quote a number together with that
version and machine.
