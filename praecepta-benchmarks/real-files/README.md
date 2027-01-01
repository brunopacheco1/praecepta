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
```bash
praecepta-benchmarks/real-files/run.sh
```

It takes about a minute after the downloads, with Praecepta 0.17.0 from Maven Central, Camunda 7.24.0 and Drools 10.2.0. `PRAECEPTA=<version>` runs
another Praecepta, such as one installed locally. This project is not a module of the build, so neither CI nor a
release runs it.

### HMCTS's own tests
```bash
praecepta-benchmarks/real-files/record-hmcts.sh
```

HMCTS tests its tables on Camunda 7 with inputs and results its developers wrote. This script runs those tests, records
every input with Camunda's result, and gives Praecepta the same inputs. **It compiles and runs HMCTS's test code on your
machine**, which `run.sh` does not: read `sources.sh` for the commits, or run it in a container. It needs Java 21, Perl and Maven Central, and
changes one thing in a copy of the tests: they evaluate through `recorder/Recorder.java`.

## How they are compared
- **As published:** whether Praecepta reads the file with no change.
- **Adapted:** the same file with what stops it changed in memory, so that the rules themselves are compared. Camunda and
  Drools always read the original. `Adaptations` and `BenefitModels` list the changes.
- **HMCTS:** the files come with no inputs that can be read as data, so `Inputs` makes them from each table's expressions and cells, with a
  fixed seed: eight of ten cases aim at a rule. The results count the rules that fire. The inputs are not real cases.
- **Philadelphia:** the inputs and expected results are those of the toolkit's own API tests.

`results/` has each run. `philadelphia-with-parameter-names.patch.txt` is the same run with the engine patched as
`parameter-names.patch` shows, to see what else that defect hides.

## What it does not show
The files were chosen because they are public and in use, not as a sample of all DMN. Agreeing with Camunda on generated
inputs is not the same as running in an application, which #162 asks for too.
