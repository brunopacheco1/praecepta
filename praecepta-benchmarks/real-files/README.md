<!--
SPDX-FileCopyrightText: Bruno Pacheco

SPDX-License-Identifier: Apache-2.0
-->

# Real DMN files

Runs Praecepta on decision models that other organisations publish and use, and compares it with the engine each was
written for ([#162](https://github.com/brunopacheco1/praecepta/issues/162)). The
[website](https://bruno.pacheco.lu/praecepta/real-files/) has the outcome.

| Source | What it decides | Written for | Files | Licence |
|---|---|---|---|---|
| Eight repositories of [HMCTS](https://github.com/hmcts), the courts and tribunals of England and Wales | Which tasks court staff get, when, and who may do them | Camunda 7 | 87 | MIT |
| [Benefit Decision Toolkit](https://github.com/CodeForPhilly/benefit-decision-toolkit) of Code for Philly | Who qualifies for Philadelphia's property tax relief | Drools (Kogito) | 40 | MIT |

`sources.sh` names the commit of each. No file of theirs is copied here: `sources.sh` downloads them. `run.sh` runs none of their code;
`record-hmcts.sh` runs HMCTS's tests.

## Running it
Until 0.18.0 is released, install it from this checkout first:

```bash
./mvnw -pl praecepta-camunda7 -am install -DskipTests
praecepta-benchmarks/real-files/run.sh
```

It takes about a minute after the downloads, with the Praecepta that `pom.xml` names, Camunda 7.24.0 and Drools 10.2.0.
`PRAECEPTA=<version>` runs another, from 0.18.0 on: the programs need `praecepta-camunda7`. This project is not a module of
the build, so neither CI nor a release runs it.

### HMCTS's own tests
```bash
praecepta-benchmarks/real-files/record-hmcts.sh
```

HMCTS tests its tables on Camunda 7 with inputs and results its developers wrote. This script runs those tests, records
every input with Camunda's result, and gives Praecepta the same inputs. **It compiles and runs HMCTS's test code on your
machine**, which `run.sh` does not: read `sources.sh` for the commits, or run it in a container. It needs Java 21, Perl and Maven Central, and
changes one thing in a copy of the tests: they evaluate through `recorder/Recorder.java`.

To give Praecepta a recording again, running none of HMCTS's code:

```bash
RECORDING=praecepta-benchmarks/real-files/target/recording praecepta-benchmarks/real-files/record-hmcts.sh
```

Some results depend on the day, and so do the inputs: HMCTS's tests count days from today. So a recording made on another
day may have other counts. Replayed on another day, a recording shows differences that come from the date alone: that of 2027-01-01
had 328 different answers of 4,517 on the next day, and 2 with the clock set to its own day. To replay one, set the clock and
the time zone to the recording's, such as with [libfaketime](https://github.com/wolfcw/libfaketime):
`TZ=Europe/Luxembourg faketime '2027-01-01 15:00:00'` before the script.

## How they are compared
- **As published:** whether Praecepta reads the file with no change, as its tables and as a decision graph, and whether the
  framework modules would load it.
- **HMCTS:** Camunda reads the original, and Praecepta the file as [`praecepta-camunda7`](../../docs/GUIDE.md#files-from-camunda-7)
  converts it, with nothing else changed. Both get the inputs as Java values, Praecepta through `DecisionGraph`: no answers
  to an application's text are compared. Whether the framework modules load the converted file is counted too. The files come
  with no inputs that can be read as data, so `Inputs` makes them from each table's expressions and cells, with a fixed seed:
  eight of ten cases aim at a rule. The results count the rules that fire. The inputs are not real cases.
- **Philadelphia:** both engines read the originals. Praecepta does so once without a list of the
  [Java functions](../../docs/GUIDE.md#java-functions-a-model-calls) that models may call, and once with an empty list, which allows none.
  The inputs and expected results are those of the toolkit's own API tests.
- **Times:** the time of the evaluation itself, `now()`, is not compared, as no two evaluations share it. An answer that differs only
  in how a time is written, `16:00` or `16:00:00`, is counted apart.

## The runs
| `results/` | Praecepta | Programs |
|---|---|---|
| `2027-01-02-praecepta-0.18.0-SNAPSHOT` | commit f9ed836, before the release of 0.18.0 | these |
| `2027-01-01-praecepta-0.17.0` | 0.17.0, from Maven Central | those of commit f9ed836 |

`summary.txt` has the numbers of `run.sh`, and `hmcts-tests.txt` ends with those of `record-hmcts.sh`. Both runs replay one
recording, of 2027-01-01. The run before 0.18.0 was repeated at commit 1e6a84b, with the same numbers.

0.17.0 had no converter and no list of Java functions, so its programs changed in memory what stopped a file, as their
README says: "adapted". Their numbers came out the same on 2027-01-02. To get them again:

```bash
git worktree add --detach ../praecepta-0.17.0 f9ed836
../praecepta-0.17.0/praecepta-benchmarks/real-files/run.sh
```

`philadelphia-with-parameter-names.patch.txt` is the same run with that engine patched as `parameter-names.patch` shows, to
see what else that defect hid. It is fixed in 0.18.0.

## What it does not show
The files were chosen because they are public and in use, not as a sample of all DMN. Agreeing with Camunda on generated
inputs is not the same as running in an application, which #162 asks for too.
