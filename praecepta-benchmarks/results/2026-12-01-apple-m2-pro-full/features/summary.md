# Benchmark results

```
date: 2026-12-01T21:59:37Z
profile: full (-f 3 -wi 5 -w 2s -i 5 -r 3s)
suites: features
commit: ad442bf
cpu: Apple M2 Pro
cores: 12 (8 performance)
memory: 16 GiB
os: macOS 27.2.1
java: 25.0.5.1+2-LTS (OpenJDK 64-Bit Server VM)
praecepta: 0.14.0-SNAPSHOT
camunda dmn-scala: 1.12.7
drools (kie-dmn-core): 10.2.0
jmh: 1.37
benchmarks.jar sha256: def62f9c48ee2b0e5d89ab7618801949d3f9291aa438c5376af9b1041da4feea
```

## Decision logic beyond a decision table

One decision of each model under `features/`, on one thread. Each engine is checked against the model's answers, computed in plain Java, before it is timed; "not supported" marks an engine that cannot read or evaluate the model.

- `bkm`: business knowledge models: a boxed invocation of a literal expression, and a FEEL call of a decision table.
- `context`: a boxed context whose entries read one another, with a nested context and a final result.
- `relation`: a boxed relation of 24 rows, queried with a filter, a path and `min`.
- `lists`: FEEL over a list of 1 to 20 structured lines: `for`, `every`, a filter, a path, `sum`, `count` and `min`.
- `strings`: string built-ins: `substring`, `upper case`, `lower case`, `split`, `string join`, `matches`, `replace` and `string length`.
- `dates`: date built-ins and arithmetic: `years and months duration`, `day of week`, `week of year` and a date plus `P1M`.
- `boxed`: the boxed filter, iterator (`for`), quantifiers (`some`, `every`) and conditional of DMN 1.4.

Latency in µs:

| Model (decision) | praecepta | camunda | drools | Camunda / Praecepta | Drools / Praecepta |
|---|---:|---:|---:|---:|---:|
| `bkm` (`MonthlyPayment`) | 5.27 ± 0.16 | 10.5 ± 0.11 | 26.4 ± 0.74 | 2× | 5× |
| `context` (`Quote`) | 0.56 ± 0.01 | 5.63 ± 0.08 | 10.5 ± 0.14 | 10× | 19× |
| `relation` (`ShippingPrice`) | 3.45 ± 0.04 | 22.5 ± 0.50 | 59.7 ± 0.54 | 7× | 17× |
| `lists` (`OrderTotal`) | 3.34 ± 0.02 | 35.5 ± 0.12 | 15.0 ± 0.50 | 11× | 4× |
| `strings` (`Label`) | 1.17 ± 0.00 | 3.55 ± 0.01 | 60.0 ± 0.75 | 3× | 51× |
| `dates` (`Schedule`) | 0.79 ± 0.05 | 2.66 ± 0.22 | 4.92 ± 0.04 | 3× | 6× |
| `boxed` (`Score`) | 2.59 ± 0.01 | not supported | 60.1 ± 2.04 | – | 23× |

Memory allocated per decision, in bytes:

| Model (decision) | praecepta | camunda | drools |
|---|---:|---:|---:|
| `bkm` (`MonthlyPayment`) | 10,140 | 37,539 | 75,722 |
| `context` (`Quote`) | 1,601 | 21,398 | 49,841 |
| `relation` (`ShippingPrice`) | 16,267 | 113,313 | 261,752 |
| `lists` (`OrderTotal`) | 15,535 | 142,863 | 65,355 |
| `strings` (`Label`) | 6,011 | 15,557 | 374,799 |
| `dates` (`Schedule`) | 1,500 | 10,389 | 26,659 |
| `boxed` (`Score`) | 8,884 | not supported | 326,232 |
