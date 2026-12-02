# Benchmark results

```
date: 2026-12-01T18:00:29Z
profile: full (-f 3 -wi 5 -w 2s -i 5 -r 3s)
commit: fb211d9
cpu: Apple M2 Pro
cores: 12 (8 performance)
memory: 16 GiB
os: macOS 27.2.1
java: 25.0.5.1+2-LTS (OpenJDK 64-Bit Server VM)
praecepta: 0.14.0-SNAPSHOT
camunda dmn-scala: 1.12.7
drools (kie-dmn-core): 10.2.0
jmh: 1.37
benchmarks.jar sha256: e1d8f4d3319b77e154319a6026be700e9a1e3d735453a7a976019e0f26aa604e
```

## Latency by table size

One decision on one thread, mean (± 99.9% confidence interval). `synthetic` tables have string columns, `mixed` ones string, number and date columns, `lookup` ones string columns with many values (a code per rule); all COLLECT. `real` is the 119-rule FIRST table.

Latency in µs:

| Table | praecepta | camunda | drools | Camunda / Praecepta | Drools / Praecepta |
|---|---:|---:|---:|---:|---:|
| `real` | 0.21 ± 0.02 | 17.4 ± 1.42 | 40.6 ± 0.95 | 83× | 194× |
| `synthetic-10` | 0.17 ± 0.01 | 4.70 ± 0.69 | 6.12 ± 0.10 | 28× | 36× |
| `synthetic-100` | 0.18 ± 0.00 | 19.0 ± 0.20 | 16.9 ± 0.84 | 108× | 96× |
| `synthetic-1000` | 0.23 ± 0.02 | 168 ± 1.95 | 156 ± 26.3 | 723× | 672× |
| `synthetic-10000` | 0.86 ± 0.00 | 1,570 ± 157 | 1,448 ± 221 | 1,816× | 1,675× |
| `mixed-10` | 0.25 ± 0.02 | 7.30 ± 0.12 | 8.38 ± 0.28 | 30× | 34× |
| `mixed-100` | 0.31 ± 0.00 | 31.3 ± 0.28 | 31.8 ± 0.17 | 101× | 102× |
| `mixed-1000` | 0.49 ± 0.00 | 278 ± 12.2 | 234 ± 6.28 | 571× | 482× |
| `mixed-10000` | 1.58 ± 0.02 | 3,127 ± 211 | 3,179 ± 352 | 1,974× | 2,007× |
| `lookup-1000` | 0.19 ± 0.00 | 138 ± 17.8 | 89.5 ± 1.48 | 713× | 464× |
| `lookup-10000` | 0.33 ± 0.00 | 1,456 ± 153 | 1,201 ± 54.8 | 4,399× | 3,627× |

Memory allocated per decision, in bytes:

| Table | praecepta | camunda | drools |
|---|---:|---:|---:|
| `real` | 32 | 80,226 | 75,831 |
| `synthetic-10` | 72 | 25,686 | 18,034 |
| `synthetic-100` | 80 | 106,169 | 35,604 |
| `synthetic-1000` | 193 | 878,587 | 238,165 |
| `synthetic-10000` | 1,349 | 8,423,580 | 2,261,685 |
| `mixed-10` | 72 | 31,996 | 20,439 |
| `mixed-100` | 81 | 148,546 | 57,252 |
| `mixed-1000` | 264 | 1,229,320 | 443,741 |
| `mixed-10000` | 1,769 | 11,908,184 | 4,576,050 |
| `lookup-1000` | 224 | 715,635 | 172,356 |
| `lookup-10000` | 1,352 | 7,206,181 | 1,611,794 |

## Latency by number of columns

1,000 rules; `x<n>` is the number of input columns.

Latency in µs:

| Table | praecepta | camunda | drools | Camunda / Praecepta | Drools / Praecepta |
|---|---:|---:|---:|---:|---:|
| `synthetic-1000x5` | 0.25 ± 0.00 | 125 ± 5.24 | 128 ± 3.78 | 493× | 506× |
| `synthetic-1000x20` | 0.46 ± 0.05 | 246 ± 25.3 | 133 ± 2.73 | 539× | 292× |
| `mixed-1000x6` | 0.54 ± 0.00 | 270 ± 2.40 | 232 ± 2.83 | 501× | 430× |
| `mixed-1000x18` | 0.83 ± 0.01 | 392 ± 23.6 | 261 ± 40.3 | 472× | 314× |

Memory allocated per decision, in bytes:

| Table | praecepta | camunda | drools |
|---|---:|---:|---:|
| `synthetic-1000x5` | 313 | 633,547 | 243,377 |
| `synthetic-1000x20` | 192 | 1,481,091 | 249,323 |
| `mixed-1000x6` | 482 | 1,129,535 | 444,262 |
| `mixed-1000x18` | 192 | 1,837,773 | 450,899 |

## Latency by hit policy

The same 1,000 mixed rules under FIRST, PRIORITY and RULE ORDER (COLLECT is in the size table), and 1,000 non-overlapping rules under UNIQUE.

Latency in µs:

| Table | praecepta | camunda | drools | Camunda / Praecepta | Drools / Praecepta |
|---|---:|---:|---:|---:|---:|
| `mixed-1000-first` | 0.40 ± 0.01 | 53.3 ± 2.25 | 237 ± 5.17 | 135× | 599× |
| `mixed-1000-priority` | 0.40 ± 0.00 | 280 ± 15.5 | 239 ± 3.48 | 692× | 590× |
| `mixed-1000-ruleorder` | 0.49 ± 0.00 | 309 ± 13.1 | 236 ± 3.07 | 624× | 478× |
| `unique-1000` | 0.22 ± 0.01 | 155 ± 21.4 | 148 ± 4.42 | 695× | 664× |

Memory allocated per decision, in bytes:

| Table | praecepta | camunda | drools |
|---|---:|---:|---:|
| `mixed-1000-first` | 144 | 236,182 | 441,040 |
| `mixed-1000-priority` | 144 | 1,236,369 | 448,769 |
| `mixed-1000-ruleorder` | 264 | 1,259,485 | 443,451 |
| `unique-1000` | 144 | 849,778 | 199,135 |

## Latency when no rule matches

Inputs with values the table does not cover.

Latency in µs:

| Table | praecepta | camunda | drools | Camunda / Praecepta | Drools / Praecepta |
|---|---:|---:|---:|---:|---:|
| `synthetic-1000` | 0.26 ± 0.03 | 128 ± 5.56 | 124 ± 0.92 | 492× | 475× |
| `mixed-100` | 0.35 ± 0.00 | 30.5 ± 0.33 | 29.8 ± 1.11 | 88× | 86× |
| `mixed-1000` | 0.33 ± 0.00 | 256 ± 33.6 | 197 ± 14.7 | 768× | 591× |
| `unique-1000` | 0.15 ± 0.01 | 121 ± 4.57 | 104 ± 0.86 | 817× | 705× |

Memory allocated per decision, in bytes:

| Table | praecepta | camunda | drools |
|---|---:|---:|---:|
| `synthetic-1000` | 144 | 786,861 | 228,908 |
| `mixed-100` | 32 | 138,834 | 51,739 |
| `mixed-1000` | 144 | 1,251,968 | 339,338 |
| `unique-1000` | 153 | 791,405 | 194,489 |

## Decision requirement graph

One decision of a graph on one thread: a literal expression that requires a decision table, which requires another (`graphs/credit.dmn`).

Latency in µs:

| Decision | praecepta | camunda | drools | Camunda / Praecepta | Drools / Praecepta |
|---|---:|---:|---:|---:|---:|
| `MonthlyLimit` | 0.38 ± 0.00 | 4.72 ± 0.10 | 5.82 ± 0.15 | 12× | 15× |

Memory allocated per decision, in bytes:

| Decision | praecepta | camunda | drools |
|---|---:|---:|---:|
| `MonthlyLimit` | 664 | 22,884 | 20,597 |

## Latency distribution

One decision on one thread, in µs.

| Table | Engine | p50 | p90 | p99 | p99.9 | max |
|---|---|---:|---:|---:|---:|---:|
| `real` | praecepta | 0.21 | 0.25 | 0.33 | 0.58 | 120 |
| `mixed-1000` | praecepta | 0.50 | 0.58 | 0.71 | 1.37 | 2,253 |
| `unique-1000` | praecepta | 0.25 | 0.29 | 0.33 | 0.46 | 2,273 |
| `real` | camunda | 15.8 | 24.2 | 28.8 | 34.6 | 1,315 |
| `mixed-1000` | camunda | 286 | 308 | 335 | 671 | 1,958 |
| `unique-1000` | camunda | 125 | 172 | 177 | 201 | 1,532 |
| `real` | drools | 46.7 | 56.8 | 61.4 | 71.8 | 2,523 |
| `mixed-1000` | drools | 238 | 259 | 278 | 310 | 1,876 |
| `unique-1000` | drools | 136 | 166 | 178 | 185 | 4,178 |

## Throughput with a shared engine

Decisions per millisecond, all threads together, one engine instance shared by every thread.

| Table | Engine | 1 thread | 4 threads | 8 threads |
|---|---|---:|---:|---:|
| `real` | praecepta | 5,248 | 19,110 | 28,984 |
| `mixed-1000` | praecepta | 1,978 | 7,623 | 14,499 |
| `real` | camunda | 62.9 | 224 | 407 |
| `mixed-1000` | camunda | 3.45 | 13.1 | 24.6 |
| `real` | drools | 23.1 | 87.5 | 165 |
| `mixed-1000` | drools | 4.16 | 16.1 | 30.2 |

## Building the engine from DMN

Read the DMN document and build a ready engine, in a warm JVM. Milliseconds.

| Table | praecepta | camunda | drools |
|---|---:|---:|---:|
| `real` | 5.99 ± 0.61 | 18.3 ± 3.60 | 33.4 ± 3.80 |
| `mixed-100` | 7.33 ± 0.73 | 17.8 ± 2.89 | 54.8 ± 3.25 |
| `mixed-1000` | 47.0 ± 2.30 | 53.7 ± 2.80 | 436 ± 3.25 |

## First decision in a fresh JVM

Read the DMN document, build the engine and evaluate one input, in a new JVM with nothing loaded. Milliseconds, mean over the forks.

| Table | praecepta | camunda | drools |
|---|---:|---:|---:|
| `real` | 101 ± 1.16 | 480 ± 9.29 | 372 ± 26.1 |
| `mixed-100` | 110 ± 5.18 | 507 ± 18.8 | 426 ± 10.2 |
| `mixed-1000` | 265 ± 8.78 | 765 ± 48.9 | 977 ± 17.5 |

## Retained heap and build time

Heap retained by one built engine, and the time to build it once in a fresh JVM.

```
engine     table                 retained heap      build
praecepta  real                    0.4 MB     113 ms
camunda    real                    6.5 MB     475 ms
drools     real                    7.6 MB     413 ms
praecepta  synthetic-10            0.5 MB      97 ms
camunda    synthetic-10            5.2 MB     463 ms
drools     synthetic-10            7.1 MB     355 ms
praecepta  synthetic-100           0.6 MB     127 ms
camunda    synthetic-100           6.5 MB     508 ms
drools     synthetic-100           7.9 MB     406 ms
praecepta  synthetic-1000          0.9 MB     230 ms
camunda    synthetic-1000         19.0 MB     694 ms
drools     synthetic-1000         15.4 MB     638 ms
praecepta  synthetic-10000         3.6 MB     559 ms
camunda    synthetic-10000       147.2 MB    1781 ms
drools     synthetic-10000        96.4 MB    1735 ms
praecepta  mixed-10                0.7 MB     110 ms
camunda    mixed-10                5.4 MB     494 ms
drools     mixed-10                7.4 MB     387 ms
praecepta  mixed-100               0.8 MB     166 ms
camunda    mixed-100               6.6 MB     573 ms
drools     mixed-100               8.4 MB     495 ms
praecepta  mixed-1000              1.3 MB     347 ms
camunda    mixed-1000             19.1 MB     819 ms
drools     mixed-1000             17.6 MB    1065 ms
praecepta  mixed-10000             5.8 MB    1146 ms
camunda    mixed-10000           146.8 MB    1908 ms
drools     mixed-10000           116.2 MB    5467 ms
praecepta  lookup-1000             1.0 MB     216 ms
camunda    lookup-1000            14.5 MB     688 ms
drools     lookup-1000            13.0 MB     540 ms
praecepta  lookup-10000            5.0 MB    1362 ms
camunda    lookup-10000          100.1 MB    1560 ms
drools     lookup-10000           70.1 MB    1373 ms
praecepta  synthetic-1000x5         0.8 MB     183 ms
camunda    synthetic-1000x5        13.2 MB     643 ms
drools     synthetic-1000x5        12.0 MB     518 ms
praecepta  synthetic-1000x20         0.9 MB     289 ms
camunda    synthetic-1000x20        30.7 MB     759 ms
drools     synthetic-1000x20        21.9 MB     810 ms
praecepta  mixed-1000x6            1.2 MB     309 ms
camunda    mixed-1000x6           15.3 MB     761 ms
drools     mixed-1000x6           14.5 MB     882 ms
praecepta  mixed-1000x18           1.7 MB     423 ms
camunda    mixed-1000x18          30.7 MB     930 ms
drools     mixed-1000x18          26.3 MB    1582 ms
praecepta  mixed-1000-first         2.0 MB     493 ms
camunda    mixed-1000-first        19.1 MB     828 ms
drools     mixed-1000-first        17.6 MB    1085 ms
praecepta  mixed-1000-priority         2.1 MB     687 ms
camunda    mixed-1000-priority        20.4 MB     842 ms
drools     mixed-1000-priority        18.7 MB    1115 ms
praecepta  mixed-1000-ruleorder         1.3 MB     323 ms
camunda    mixed-1000-ruleorder        19.1 MB     822 ms
drools     mixed-1000-ruleorder        17.5 MB    1068 ms
praecepta  unique-1000             0.9 MB     227 ms
camunda    unique-1000            19.0 MB     686 ms
drools     unique-1000            15.7 MB     619 ms
```
