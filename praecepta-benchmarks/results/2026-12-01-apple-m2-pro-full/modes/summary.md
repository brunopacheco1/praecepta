# Benchmark results

```
date: 2026-12-04T20:07:46Z
profile: full (-f 3 -wi 5 -w 2s -i 5 -r 3s)
suites: modes
commit: 5d5cbaa
cpu: Apple M2 Pro
cores: 12 (8 performance)
memory: 16 GiB
os: macOS 27.2.1
java: 25.0.5.1+2-LTS (OpenJDK 64-Bit Server VM)
praecepta: 0.15.0-SNAPSHOT
camunda dmn-scala: 1.12.7
drools (kie-dmn-core): 10.2.0
jmh: 1.37
benchmarks.jar sha256: 8095ae4cbc16320ce5c665b7c7550d24fcb58004a0d34b3921ffaf4b405a185a
modes.jar sha256: d6467fa46537f315198d0ac542108ed26483d1afa51b3fb57b3fb0d22a31ba4b
graalvm: GraalVM Runtime Environment GraalVM CE 25.6.5.1+2.1 (build 25.0.5.1+2-jvmci-25.6-b29)
native-image: native-image 25.0.5.1 2026-11-17
praecepta-modes sha256: 7461bd7ac1be3442d51ee06b1cd27383e93e90aaeb6b40dd90ebd319152ee2df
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
| `real` | Runtime loading | 161 (156–182, 10 runs) | 30.5 | 81 | 227 | 0.9 |
| `real` | Generated classes | 173 (171–178, 10 runs) | 29.1 | 87 | 226 | 0.9 |
| `real` | Native image | 13.4 (12.4–367, 10 runs) | 6.30 | 19 | 62 | 18.3 |
| `mixed-1000` | Runtime loading | 336 (320–428, 10 runs) | 28.6 | 138 | 253 | 0.9 |
| `mixed-1000` | Generated classes | 337 (326–354, 10 runs) | 28.4 | 141 | 258 | 0.9 |
| `mixed-1000` | Native image | 94.2 (92.9–131, 10 runs) | 5.70 | 64 | 66 | 18.3 |
| `credit` | Runtime loading | 164 (159–277, 10 runs) | 28.2 | 81 | 408 | 0.9 |
| `credit` | Generated classes | 161 (159–181, 10 runs) | 28.1 | 81 | 432 | 0.9 |
| `credit` | Native image | 7.20 (6.60–45.5, 10 runs) | 5.65 | 15 | 63 | 18.3 |

Steady state, after the warm-up: nanoseconds per decision. The mean times one loop of decisions; the percentiles time each decision on its own, so they include reading the clock (`timer_ns` in `modes.txt`).

| Model | Mode | mean | p50 | p90 | p99 | p99.9 | max |
|---|---|---:|---:|---:|---:|---:|---:|
| `real` | Runtime loading | 232 | 251 | 294 | 374 | 580 | 2,434,792 |
| `real` | Generated classes | 111 | 125 | 167 | 251 | 458 | 489,125 |
| `real` | Native image | 156 | 167 | 167 | 209 | 334 | 214,791 |
| `mixed-1000` | Runtime loading | 516 | 540 | 628 | 836 | 956 | 558,125 |
| `mixed-1000` | Generated classes | 474 | 502 | 628 | 748 | 1,464 | 634,458 |
| `mixed-1000` | Native image | 582 | 580 | 668 | 836 | 4,016 | 1,230,750 |
| `credit` | Runtime loading | 396 | 374 | 502 | 668 | 1,048 | 1,226,167 |
| `credit` | Generated classes | 361 | 374 | 458 | 628 | 1,336 | 3,212,958 |
| `credit` | Native image | 534 | 540 | 628 | 748 | 3,760 | 313,125 |

The harness against JMH (`ModesBenchmark`, the same deciders and workloads), for the JVM modes: nanoseconds per decision.

| Model | Mode | Harness mean | JMH mean | Harness / JMH | Harness p50 | JMH p50 | Harness p99 | JMH p99 |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| `real` | Runtime loading | 232 | 193 ± 4.03 | 1.20 | 251 | 208 | 374 | 292 |
| `real` | Generated classes | 111 | 108 ± 3.33 | 1.02 | 125 | 125 | 251 | 375 |
| `mixed-1000` | Runtime loading | 516 | 511 ± 3.10 | 1.01 | 540 | 500 | 836 | 708 |
| `mixed-1000` | Generated classes | 474 | 480 ± 8.49 | 0.99 | 502 | 459 | 748 | 667 |
| `credit` | Runtime loading | 396 | 364 ± 32.1 | 1.09 | 374 | 334 | 668 | 542 |
| `credit` | Generated classes | 361 | 352 ± 8.82 | 1.03 | 374 | 375 | 628 | 667 |

Input paths (`InputPathBenchmark`): the real table fed three ways, under JMH, in nanoseconds and bytes allocated per decision.

| Input | As | ns per decision | Bytes per decision |
|---|---|---:|---:|
| `map` | a map of strings, read by runtime loading | 230 ± 6.07 | 32 |
| `strings` | the generated record with `String` components | 154 ± 3.09 | 32 |
| `enums` | the generated record with enum components, for the columns' value lists | 108 ± 1.70 | 32 |
