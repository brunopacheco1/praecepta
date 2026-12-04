# Benchmark results

```
date: 2026-12-04T20:46:45Z
profile: full (-f 3 -wi 5 -w 2s -i 5 -r 3s)
suites: modes
commit: afc0b27 (with uncommitted changes)
cpu: Apple M2 Pro
cores: 12 (8 performance)
memory: 16 GiB
os: macOS 27.2.1
java: 25.0.5.1+2-LTS (OpenJDK 64-Bit Server VM)
praecepta: 0.15.0-SNAPSHOT
camunda dmn-scala: 1.12.7
drools (kie-dmn-core): 10.2.0
jmh: 1.37
benchmarks.jar sha256: 2f4f76ef32af95c15f17b7e4a390f4f310cd44e03e5ce96ce235552594956050
modes.jar sha256: f98aa32ad7dba5da7484044b7c2ff45b4206e451dff954d91863d044cc88c297
graalvm: GraalVM Runtime Environment GraalVM CE 25.6.5.1+2.1 (build 25.0.5.1+2-jvmci-25.6-b29)
native-image: native-image 25.0.5.1 2026-11-17
praecepta-modes sha256: 756f1d031b563370aec0f84b8fb0e50aa29d3cab4e33fd8c6848c6ac0c9813fb
```

## Praecepta in its three modes

Each mode, on each model, in fresh processes started by `run-benchmarks.sh` and timed by a plain `main` harness (`ModesHarness`), as JMH does not run in a native image. Every mode's answers are checked against runtime loading's before timing.

- Runtime loading: the DMN document read at startup (`DmnReader`, `DecisionGraph.read`), inputs as maps.
- Generated classes: the classes praecepta-maven-plugin generates, inputs as their typed records.
- Native image: the same generated classes compiled by GraalVM's `native-image`.
- `real`: the bundled 119-rule FIRST table, generated with enums for its value lists.
- `mixed-1000`: 1,000 COLLECT rules over string, number and date columns.
- `credit`: `MonthlyLimit`, a decision of a decision requirement graph (`graphs/credit.dmn`).

Start-up and memory: the time from process start to the first answer (median, with the range), to the start of `main`, the peak resident memory at the first answer and over the steady-state run, and the size of the jar (both JVM modes run the same jar, which needs a JVM besides) or of the executable:

| Model | Mode | First decision, ms | Start of main, ms | Peak RSS at first decision, MB | Peak RSS in steady state, MB | Jar or executable, MB |
|---|---|---:|---:|---:|---:|---:|
| `real` | Runtime loading | 155 (152–169, 10 runs) | 29.3 | 80 | 227 | 0.9 |
| `real` | Generated classes | 178 (174–180, 10 runs) | 29.7 | 85 | 220 | 0.9 |
| `real` | Native image | 12.4 (11.8–438, 10 runs) | 5.70 | 19 | 62 | 18.3 |
| `mixed-1000` | Runtime loading | 349 (328–406, 10 runs) | 31.6 | 129 | 262 | 0.9 |
| `mixed-1000` | Generated classes | 333 (322–356, 10 runs) | 28.5 | 141 | 259 | 0.9 |
| `mixed-1000` | Native image | 94.2 (92.2–134, 10 runs) | 5.45 | 64 | 66 | 18.3 |
| `credit` | Runtime loading | 167 (162–238, 10 runs) | 29.2 | 81 | 426 | 0.9 |
| `credit` | Generated classes | 161 (161–178, 10 runs) | 28.6 | 81 | 363 | 0.9 |
| `credit` | Native image | 7.20 (6.70–43.2, 10 runs) | 5.65 | 15 | 63 | 18.3 |

Steady state, after the warm-up: nanoseconds per decision. The mean times one loop of decisions; the percentiles time each decision on its own, so they include reading the clock (`timer_ns` in `modes.txt`).

| Model | Mode | mean | p50 | p90 | p99 | p99.9 | max |
|---|---|---:|---:|---:|---:|---:|---:|
| `real` | Runtime loading | 232 | 251 | 294 | 374 | 2,544 | 2,157,291 |
| `real` | Generated classes | 110 | 125 | 209 | 334 | 458 | 2,936,250 |
| `real` | Native image | 155 | 167 | 167 | 209 | 334 | 224,708 |
| `mixed-1000` | Runtime loading | 525 | 540 | 668 | 836 | 4,704 | 570,459 |
| `mixed-1000` | Generated classes | 476 | 502 | 628 | 836 | 3,824 | 4,847,166 |
| `mixed-1000` | Native image | 586 | 580 | 668 | 796 | 3,760 | 255,958 |
| `credit` | Runtime loading | 392 | 374 | 502 | 708 | 1,336 | 1,428,708 |
| `credit` | Generated classes | 352 | 374 | 458 | 580 | 836 | 1,349,500 |
| `credit` | Native image | 527 | 540 | 628 | 748 | 1,880 | 1,475,291 |

The harness against JMH (`ModesBenchmark`, the same deciders and workloads), for the JVM modes: nanoseconds per decision.

| Model | Mode | Harness mean | JMH mean | Harness / JMH | Harness p50 | JMH p50 | Harness p99 | JMH p99 |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| `real` | Runtime loading | 232 | 190 ± 3.76 | 1.22 | 251 | 208 | 374 | 333 |
| `real` | Generated classes | 110 | 106 ± 1.36 | 1.04 | 125 | 125 | 334 | 167 |
| `mixed-1000` | Runtime loading | 525 | 505 ± 6.52 | 1.04 | 540 | 500 | 836 | 750 |
| `mixed-1000` | Generated classes | 476 | 465 ± 3.71 | 1.03 | 502 | 459 | 836 | 667 |
| `credit` | Runtime loading | 392 | 344 ± 8.74 | 1.14 | 374 | 334 | 708 | 542 |
| `credit` | Generated classes | 352 | 344 ± 2.59 | 1.02 | 374 | 375 | 580 | 542 |

Throughput: decisions per millisecond with one decider shared by every thread, each thread walking the workload from its own offset (the harness's `--threads`). In brackets, for the JVM modes, JMH's measurement of the same (`ModesThroughputBenchmark`).

| Model | Mode | 1 thread | 4 threads | 8 threads |
|---|---|---:|---:|---:|
| `real` | Runtime loading | 5,093 (5,057 ± 97.9) | 19,922 (18,525 ± 1,197) | 38,378 (30,983 ± 2,372) |
| `real` | Generated classes | 9,177 (9,377 ± 185) | 36,027 (34,317 ± 1,603) | 67,225 (44,861 ± 7,673) |
| `real` | Native image | 6,459 | 24,576 | 47,611 |
| `mixed-1000` | Runtime loading | 1,948 (1,970 ± 23.9) | 7,591 (7,368 ± 50.3) | 14,978 (13,384 ± 522) |
| `mixed-1000` | Generated classes | 2,073 (2,153 ± 34.7) | 8,313 (7,973 ± 101) | 15,830 (14,374 ± 995) |
| `mixed-1000` | Native image | 1,700 | 6,487 | 12,536 |
| `credit` | Runtime loading | 2,567 (2,973 ± 34.6) | 10,147 (11,394 ± 123) | 24,491 (21,022 ± 3,483) |
| `credit` | Generated classes | 2,650 (2,903 ± 18.9) | 10,285 (11,147 ± 65.5) | 20,016 (21,380 ± 177) |
| `credit` | Native image | 1,896 | 7,228 | 13,746 |

Input paths (`InputPathBenchmark`): the real table fed three ways, under JMH, in nanoseconds and bytes allocated per decision.

| Input | As | ns per decision | Bytes per decision |
|---|---|---:|---:|
| `map` | a map of strings, read by runtime loading | 237 ± 8.32 | 32 |
| `strings` | the generated record with `String` components | 156 ± 1.97 | 32 |
| `enums` | the generated record with enum components, for the columns' value lists | 115 ± 3.35 | 32 |
