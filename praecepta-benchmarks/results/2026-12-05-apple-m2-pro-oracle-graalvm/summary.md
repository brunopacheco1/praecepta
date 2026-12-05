# Benchmark results

```
date: 2026-12-04T23:13:48Z
profile: full (-f 3 -wi 5 -w 2s -i 5 -r 3s)
suites: modes
commit: b6a1073
cpu: Apple M2 Pro
cores: 12 (8 performance)
memory: 16 GiB
os: macOS 27.2.1
java: 25.0.5.1+2-LTS (OpenJDK 64-Bit Server VM)
praecepta: 0.15.0-SNAPSHOT
camunda dmn-scala: 1.12.7
drools (kie-dmn-core): 10.2.0
jmh: 1.37
benchmarks.jar sha256: bcec4c02e940424642c5d17b759461bc6965dc84fd301caee30fc0104f29703c
modes.jar sha256: c0bf4ad7c61fc1628564a2eff8d019a270d70edf30ece10c186791dca9dae7e0
graalvm: GraalVM Runtime Environment GraalVM CE 25.6.5.1+2.1 (build 25.0.5.1+2-jvmci-25.6-b29)
native-image: native-image 25.0.5.1 2026-11-17
praecepta-modes sha256: 89ff20bf062cad7fb9615849025395a53eab6f24f714f41398cd1015fc6a4e85
oracle graalvm: GraalVM Runtime Environment Oracle GraalVM 25.6.5.1+4.1 (build 25.0.5.1+4-LTS-jvmci-25.6-b29)
oracle native-image: native-image 25.0.5.1 2026-11-17
oracle options: none, the defaults
praecepta-modes-oracle sha256: 65221ab513c750e9cf987f7e3f5238fb31a2270029f62bc1372d76d2ea26f899
oracle-pgo graalvm: GraalVM Runtime Environment Oracle GraalVM 25.6.5.1+4.1 (build 25.0.5.1+4-LTS-jvmci-25.6-b29)
oracle-pgo native-image: native-image 25.0.5.1 2026-11-17
oracle-pgo options: --pgo=praecepta-benchmarks/target/pgo/oracle-pgo/real.iprof,praecepta-benchmarks/target/pgo/oracle-pgo/mixed-1000.iprof,praecepta-benchmarks/target/pgo/oracle-pgo/credit.iprof
praecepta-modes-oracle-pgo sha256: 54a2d5f1205785d792128c3ae7ab0896a4536136ffb1ffc17251a387805b9f82
pgo training: --warmup-seconds 0 --decisions 1000000, on each model
```

## Praecepta in its three modes

Each mode, on each model, in fresh processes started by `run-benchmarks.sh` and timed by a plain `main` harness (`ModesHarness`), as JMH does not run in a native image. Every mode's answers are checked against runtime loading's before timing.

- Runtime loading: the DMN document read at startup (`DmnReader`, `DecisionGraph.read`), inputs as maps.
- Generated classes: the classes praecepta-maven-plugin generates, inputs as their typed records.
- Native image: the same generated classes compiled by GraalVM's `native-image`.
- Native, Oracle GraalVM: the native image built by Oracle GraalVM with its defaults: Serial GC, profiles inferred by its machine-learning model.
- Native, Oracle GraalVM, PGO: with profile-guided optimisation, from a training run of the harness on the measured workload.
- `real`: the bundled 119-rule FIRST table, generated with enums for its value lists.
- `mixed-1000`: 1,000 COLLECT rules over string, number and date columns.
- `credit`: `MonthlyLimit`, a decision of a decision requirement graph (`graphs/credit.dmn`).

Start-up and memory: the time from process start to the first answer (median, with the range), to the start of `main`, the peak resident memory at the first answer and over the steady-state run, and the size of the jar (both JVM modes run the same jar, which needs a JVM besides) or of the executable:

| Model | Mode | First decision, ms | Start of main, ms | Peak RSS at first decision, MB | Peak RSS in steady state, MB | Jar or executable, MB |
|---|---|---:|---:|---:|---:|---:|
| `real` | Runtime loading | 155 (154–184, 10 runs) | 29.2 | 81 | 228 | 0.9 |
| `real` | Generated classes | 177 (174–180, 10 runs) | 30.1 | 90 | 225 | 0.9 |
| `real` | Native image | 14.3 (12.9–57.4, 10 runs) | 7.15 | 19 | 62 | 18.3 |
| `real` | Native, Oracle GraalVM | 12.2 (11.2–682, 10 runs) | 5.85 | 20 | 63 | 22.5 |
| `real` | Native, Oracle GraalVM, PGO | 10.3 (9.90–415, 10 runs) | 5.65 | 16 | 60 | 16.1 |
| `mixed-1000` | Runtime loading | 334 (319–435, 10 runs) | 29.2 | 134 | 261 | 0.9 |
| `mixed-1000` | Generated classes | 338 (328–356, 10 runs) | 28.9 | 141 | 250 | 0.9 |
| `mixed-1000` | Native image | 92.2 (91.4–133, 10 runs) | 5.35 | 64 | 66 | 18.3 |
| `mixed-1000` | Native, Oracle GraalVM | 86.8 (86.0–134, 10 runs) | 5.35 | 65 | 67 | 22.5 |
| `mixed-1000` | Native, Oracle GraalVM, PGO | 52.5 (52.1–76.2, 10 runs) | 5.30 | 33 | 63 | 16.1 |
| `credit` | Runtime loading | 171 (164–253, 10 runs) | 31.1 | 81 | 430 | 0.9 |
| `credit` | Generated classes | 162 (161–169, 10 runs) | 28.6 | 81 | 360 | 0.9 |
| `credit` | Native image | 6.70 (6.50–16.3, 10 runs) | 5.20 | 15 | 63 | 18.3 |
| `credit` | Native, Oracle GraalVM | 6.80 (6.70–179, 10 runs) | 5.30 | 16 | 65 | 22.5 |
| `credit` | Native, Oracle GraalVM, PGO | 6.50 (6.50–145, 10 runs) | 5.20 | 12 | 60 | 16.1 |

Steady state, after the warm-up: nanoseconds per decision. The mean times one loop of decisions; the percentiles time each decision on its own, so they include reading the clock (`timer_ns` in `modes.txt`).

| Model | Mode | mean | p50 | p90 | p99 | p99.9 | max |
|---|---|---:|---:|---:|---:|---:|---:|
| `real` | Runtime loading | 229 | 251 | 294 | 374 | 580 | 2,206,792 |
| `real` | Generated classes | 114 | 125 | 209 | 251 | 334 | 415,458 |
| `real` | Native image | 158 | 167 | 167 | 251 | 374 | 383,250 |
| `real` | Native, Oracle GraalVM | 133 | 125 | 167 | 209 | 334 | 184,458 |
| `real` | Native, Oracle GraalVM, PGO | 129 | 125 | 167 | 209 | 334 | 207,625 |
| `mixed-1000` | Runtime loading | 514 | 540 | 628 | 836 | 1,048 | 697,750 |
| `mixed-1000` | Generated classes | 482 | 502 | 628 | 796 | 916 | 530,583 |
| `mixed-1000` | Native image | 585 | 580 | 668 | 748 | 2,008 | 1,234,333 |
| `mixed-1000` | Native, Oracle GraalVM | 574 | 580 | 668 | 748 | 956 | 569,667 |
| `mixed-1000` | Native, Oracle GraalVM, PGO | 544 | 540 | 628 | 708 | 1,464 | 201,917 |
| `credit` | Runtime loading | 366 | 374 | 458 | 628 | 1,048 | 1,485,375 |
| `credit` | Generated classes | 359 | 374 | 458 | 788 | 1,128 | 823,792 |
| `credit` | Native image | 523 | 540 | 588 | 708 | 1,336 | 248,333 |
| `credit` | Native, Oracle GraalVM | 480 | 502 | 540 | 668 | 1,624 | 215,625 |
| `credit` | Native, Oracle GraalVM, PGO | 395 | 418 | 458 | 540 | 1,208 | 204,167 |

The harness against JMH (`ModesBenchmark`, the same deciders and workloads), for the JVM modes: nanoseconds per decision.

| Model | Mode | Harness mean | JMH mean | Harness / JMH | Harness p50 | JMH p50 | Harness p99 | JMH p99 |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| `real` | Runtime loading | 229 | 203 ± 13.6 | 1.13 | 251 | 208 | 374 | 333 |
| `real` | Generated classes | 114 | 105 ± 1.73 | 1.09 | 125 | 125 | 251 | 167 |
| `mixed-1000` | Runtime loading | 514 | 497 ± 5.83 | 1.03 | 540 | 500 | 836 | 709 |
| `mixed-1000` | Generated classes | 482 | 462 ± 3.56 | 1.04 | 502 | 500 | 796 | 750 |
| `credit` | Runtime loading | 366 | 334 ± 10.2 | 1.10 | 374 | 334 | 628 | 542 |
| `credit` | Generated classes | 359 | 342 ± 1.54 | 1.05 | 374 | 375 | 788 | 625 |

Throughput: decisions per millisecond with one decider shared by every thread, each thread walking the workload from its own offset (the harness's `--threads`). In brackets, for the JVM modes, JMH's measurement of the same (`ModesThroughputBenchmark`).

| Model | Mode | 1 thread | 4 threads | 8 threads |
|---|---|---:|---:|---:|
| `real` | Runtime loading | 5,100 (5,225 ± 85.6) | 19,399 (19,963 ± 116) | 38,597 (28,517 ± 1,061) |
| `real` | Generated classes | 7,603 (9,242 ± 85.0) | 35,498 (36,278 ± 668) | 56,828 (51,557 ± 6,032) |
| `real` | Native image | 6,193 | 24,552 | 45,937 |
| `real` | Native, Oracle GraalVM | 7,394 | 28,542 | 54,013 |
| `real` | Native, Oracle GraalVM, PGO | 7,744 | 28,932 | 56,010 |
| `mixed-1000` | Runtime loading | 1,957 (2,010 ± 5.16) | 7,516 (7,567 ± 70.8) | 14,852 (13,789 ± 732) |
| `mixed-1000` | Generated classes | 2,144 (2,146 ± 41.9) | 7,879 (8,118 ± 96.3) | 15,957 (14,620 ± 472) |
| `mixed-1000` | Native image | 1,704 | 6,497 | 12,638 |
| `mixed-1000` | Native, Oracle GraalVM | 1,707 | 6,521 | 12,765 |
| `mixed-1000` | Native, Oracle GraalVM, PGO | 1,915 | 7,240 | 14,094 |
| `credit` | Runtime loading | 2,413 (2,988 ± 73.0) | 9,971 (11,398 ± 99.5) | 19,110 (21,993 ± 652) |
| `credit` | Generated classes | 2,578 (2,874 ± 46.5) | 12,229 (11,147 ± 64.0) | 19,355 (20,778 ± 234) |
| `credit` | Native image | 1,922 | 7,222 | 13,809 |
| `credit` | Native, Oracle GraalVM | 2,103 | 7,888 | 15,122 |
| `credit` | Native, Oracle GraalVM, PGO | 2,596 | 9,808 | 18,959 |

Oracle GraalVM's native images against the native mode's (`native`, built by the GraalVM in `environment.txt`), on the same machine: each measurement as a ratio, variant / `native`. Below 1 is less time, memory or size; for throughput, above 1 is more decisions per ms. Oracle GraalVM is not open source (GraalVM Free Terms and Conditions); its PGO profile comes from a training run on the measured workload, which suits it better than a profile of production traffic would.

| Model | Image | First decision | Mean | p99 | Peak RSS | Throughput, 1 thread | Throughput, 4 threads | Throughput, 8 threads | Size |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| `real` | Native, Oracle GraalVM | 0.85 | 0.84 | 0.83 | 1.01 | 1.19 | 1.16 | 1.18 | 1.23 |
| `real` | Native, Oracle GraalVM, PGO | 0.72 | 0.82 | 0.83 | 0.96 | 1.25 | 1.18 | 1.22 | 0.88 |
| `mixed-1000` | Native, Oracle GraalVM | 0.94 | 0.98 | 1.00 | 1.02 | 1.00 | 1.00 | 1.01 | 1.23 |
| `mixed-1000` | Native, Oracle GraalVM, PGO | 0.57 | 0.93 | 0.95 | 0.96 | 1.12 | 1.11 | 1.12 | 0.88 |
| `credit` | Native, Oracle GraalVM | 1.01 | 0.92 | 0.94 | 1.02 | 1.09 | 1.09 | 1.10 | 1.23 |
| `credit` | Native, Oracle GraalVM, PGO | 0.97 | 0.76 | 0.76 | 0.95 | 1.35 | 1.36 | 1.37 | 0.88 |

Input paths (`InputPathBenchmark`): the real table fed three ways, under JMH, in nanoseconds and bytes allocated per decision.

| Input | As | ns per decision | Bytes per decision |
|---|---|---:|---:|
| `map` | a map of strings, read by runtime loading | 229 ± 1.89 | 32 |
| `strings` | the generated record with `String` components | 157 ± 9.93 | 32 |
| `enums` | the generated record with enum components, for the columns' value lists | 109 ± 3.27 | 32 |
