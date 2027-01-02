<!--
SPDX-FileCopyrightText: Bruno Pacheco

SPDX-License-Identifier: Apache-2.0
-->

# DMN conformance

Two sources alone judge Praecepta's semantics: the
[DMN 1.5 specification](https://www.omg.org/spec/DMN/1.5/) and the
[DMN Technology Compatibility Kit](https://github.com/dmn-tck/tck) (TCK), at the commit
[`83608b1`](https://github.com/dmn-tck/tck/tree/83608b156ec261462f55d9826ea11bc44f3d9c7d) that
`praecepta-tck` runs. No other engine is a reference.

This document states Praecepta's [conformance claim](#conformance-claim), then records the
[open cases](#open-cases) and the [known deviations](#known-deviations).

## Conformance claim
**Praecepta is based on DMN 1.5.** It implements clauses 6 to 10 but for three features, which it rejects:
functions in PMML; imported values (`importedValues`); and imports of anything but a DMN model. Functions in Java, the
other kind of externally defined function, it calls only where the application lists them, for security
([#250](https://github.com/brunopacheco1/praecepta/issues/250)). So it makes no claim of conformance at any of DMN 1.5's
Conformance Levels.

The statement is made for Praecepta 1.0 and applies from that release on. 1.0 is not released: it waits for a test with
a real use case ([#162](https://github.com/brunopacheco1/praecepta/issues/162)). Until then, the statement describes the
code on `main` that leads to 1.0, and the evidence below is that code's. Each release checks the counts below against
its own run ([releasing](RELEASING.md#releasing-a-version)).

- **What clause 2.1 allows.** DMN 1.5, clause 2.1: "Software may claim compliance or conformance with DMN if and only
  if the software fully matches the applicable compliance points as stated in the specification. Software developed
  only partially matching the applicable compliance points may claim that the software was based on this
  specification but may not claim compliance or conformance with this specification." Every level requires all of
  clauses 6, 7 and 8: an implementation claiming any of them "SHALL comply with all of the specifications set forth
  in clauses 6 (Decision Requirements), 7 (Decision Logic) and 8 (Decision Table) of this document"; Level 2 adds
  S-FEEL (clause 9), Level 3 all of clause 10 (Expression language), and every level clause 2.2. Praecepta leaves out
  compliance points of clauses 6, 7 and 10, below, so it is based on DMN 1.5, and claims no level.
- **What it implements, by clause.**
  - Clause 6 (Decision Requirements): decision requirements graphs of decisions, input data, business knowledge
    models and decision services, and the imports of other DMN models (6.3.3), whose elements a model reads by
    qualified names.
  - Clause 7 (Decision Logic): item definitions (7.3.3) of the built-in types, of components, of collections and of
    function types, literal expressions in FEEL (7.3.5), invocations, and the binding of a decision's value to its
    variable's type.
  - Clause 8 (Decision Table): decision tables with every hit policy and aggregation, input and output values,
    default output values, and the tables' static analysis.
  - Clause 9 (S-FEEL), and clause 10 (Expression language): the whole of FEEL with every built-in function (10.3.4),
    and every boxed expression (10.2 and 10.5): contexts, function definitions in FEEL, lists, relations,
    conditionals, filters and iterators. Function definitions in Java (10.3.2.13.3, 10.5.3), for the functions the
    application lists.
  - Clause 2.2: Praecepta draws no diagrams, so 2.2.1, which binds "An implementation that creates and displays
    decision model diagrams", does not apply to it; it gives each element DMN's meaning (2.2.2), as the evidence
    below checks; and 2.2.3 asks for "some mechanism by which values of that attribute or property can be created and
    displayed": a model's attributes are created and displayed in its DMN file, which Praecepta reads and writes
    (`DmnReader`, `DmnWriter`), or in code (`DecisionModel`).
- **The evidence.** `praecepta-tck` runs the [DMN TCK](https://github.com/dmn-tck/tck) in every build: every model of
  compliance levels 2 and 3 at the commit
  [`83608b1`](https://github.com/dmn-tck/tck/tree/83608b156ec261462f55d9826ea11bc44f3d9c7d).
  **3,536 of 3,545 result nodes pass (99.7 %).** Failed: 9. Not supported: 0.
  [praecepta-tck/RESULTS.md](../praecepta-tck/RESULTS.md) lists every model, and the build fails when it no longer
  matches the run. The [DMN TCK results site](https://dmn-tck.github.io/tck/) counts test cases instead of result
  nodes: the results of Praecepta 0.16.0, 3,412 of 3,439 test cases successful, 9 in error and 18 ignored, are
  submitted to it in [dmn-tck/tck#764](https://github.com/dmn-tck/tck/pull/764), with the kit's own runner for Praecepta
  (`runners/dmn-tck-runner-praecepta`), which reproduces them
  ([#149](https://github.com/brunopacheco1/praecepta/issues/149)). The 18 ignored there are the kit's model of
  functions in Java, `0076-feel-external-java`, which passes now: the run lists the 12 functions of `java.lang` that
  the model calls ([how](../praecepta-tck/README.md#java-functions)). Without a list 3,518 pass and those 18 are not
  supported. The kit has no model of functions in PMML, of imported values or of a non-DMN import.
- **The 9 failures are not deviations.** They are loan payments, which the kit states to about 15 digits, several of
  them off in their last digits. FEEL's numbers have 34 significant digits (10.3.2.3.1), and Praecepta's payments
  have them: a 50-digit computation, Camunda and Drools all give Praecepta's value
  ([case 33](#33-real-numbers-the-tck-states-to-some-digits)). They are reported to the kit as
  [dmn-tck/tck#763](https://github.com/dmn-tck/tck/issues/763)
  ([#211](https://github.com/brunopacheco1/praecepta/issues/211)); if it corrects them, Praecepta passes them
  unchanged.
- **What it does not implement** ([known deviations](#known-deviations)). Praecepta rejects each when it reads the
  model, naming it (`UnsupportedFeatureException`):
  - **Functions in PMML** ([#254](https://github.com/brunopacheco1/praecepta/issues/254)): a boxed function of kind PMML
    (10.2.1.7, 10.5.3) and a FEEL function definition that is `external` with `pmml` (10.3.2.13.3). A PMML import, which
    brings the functions a model invokes, belongs here too.
  - **Functions in Java without the application's list** ([#250](https://github.com/brunopacheco1/praecepta/issues/250)).
    With a list, a model that defines one is read, and only the functions on the list run.
  - **Imported values**: a literal expression's `importedValues` (7.3.5)
    ([#245](https://github.com/brunopacheco1/praecepta/issues/245)).
  - **Imports of anything but a DMN model** (6.3.3, 7.3.3), such as an XML Schema that item definitions take their
    types from ([#246](https://github.com/brunopacheco1/praecepta/issues/246)).
- **Toward a conformance claim.** A claim of Conformance Level 2 needs imported values (#245) and non-DMN imports
  (#246), which clauses 6 and 7 hold; both are planned after 1.0 in the narrow form a threat review allows
  ([threats and risks](SECURITY-ASSURANCE.md#threats-and-risks)). Conformance Level 3 is not possible while functions
  in PMML are rejected, as clause 10 holds them, which is undecided
  ([#254](https://github.com/brunopacheco1/praecepta/issues/254)).
- **The open cases.** Where DMN 1.5 contradicts itself or says nothing, and the TCK has no test, neither source
  decides, so Praecepta's behaviour is no deviation. The [open cases](#open-cases) record it case by case, with what
  Camunda and Drools do and the test that pins it ([#214](https://github.com/brunopacheco1/praecepta/issues/214)).

## Open cases
These are the cases where the two sources leave the behaviour open: DMN 1.5 contradicts
itself or says nothing, and the TCK has no test. In those cases Praecepta does not change what it does on
its own reading. It records here what it does, so the case can be settled when a later DMN version or the
TCK decides. Do not describe any of these choices as "FEEL's behaviour". A settled case stays here, marked
as such. Where DMN 1.5 or the TCK decides and Praecepta does otherwise, the case is a
[known deviation](#known-deviations), listed apart.

**Checked again for [#214](https://github.com/brunopacheco1/praecepta/issues/214) (December 2026).** The TCK's
`master` (`ce9dbb4`) had no new test since the commit `praecepta-tck` ran then (`22f109c`). `praecepta-tck` now runs
`83608b1`, which adds two test cases of decision services over imported models
([dmn-tck/tck#753](https://github.com/dmn-tck/tck/pull/753)). The DMN RTF's issue list needs an OMG
login, and was not read. Each case still open records what Camunda (Camunda 8's
engine: dmn-scala 1.12.7 with FEEL 1.22.1) and Drools (KIE 10.2.0) give on the same models, run as
`praecepta-benchmarks` runs them, and the test that pins Praecepta's choice (in `praecepta-engine` unless it says
otherwise). Where all three engines agree, that is the behaviour in practice. Cases 4, 5, 9, 10, 13, 16 and 23 have a
TCK test or DMN RTF issue drafted for the maintainer to post; case 33's is posted. Cases 41 and 42, which mutation testing
found ([#203](https://github.com/brunopacheco1/praecepta/issues/203)), were not run on Camunda and Drools. Cases 43 and
up come from running public DMN files that other engines evaluate; each says which engines it was run on (Camunda 7 there
is 7.24).

Camunda 7 has another engine than Camunda 8, and reads some files otherwise. "Camunda" means Camunda 8 here; where a
case says what Camunda 7.24 does, it names it. [`praecepta-camunda7`](GUIDE.md#files-from-camunda-7) writes what it does into the
files written for it.

| # | Case | Status |
|---|---|---|
| 1 | [`-` and a missing input](#1---and-a-missing-input) | open in DMN; the three engines agree |
| 2 | [Values outside the declared input values](#2-values-outside-the-declared-input-values) | open; Praecepta differs from Camunda and Drools |
| 3 | [An interval whose ends are inputs that are missing or out of order](#3-an-interval-whose-ends-are-inputs-that-are-missing-or-out-of-order) | open; Praecepta and Camunda agree, Drools differs |
| 4 | [`=` between a time or date-time with a zone and one without](#4--between-a-time-or-date-time-with-a-zone-and-one-without) | open; Praecepta and Drools agree, Camunda differs |
| 5 | [Two times with different offsets](#5-two-times-with-different-offsets) | open; the three engines differ |
| 6 | [COUNT when no rule matches](#6-count-when-no-rule-matches) | settled |
| 7 | [A `null` default output value beside output values](#7-a-null-default-output-value-beside-output-values) | open in DMN; the three engines agree on `null` |
| 8 | [A complete table, and missing inputs](#8-a-complete-table-and-missing-inputs) | open in DMN; the three engines agree |
| 9 | [A time with a zone id against a time in another zone, at an offset or without a zone](#9-a-time-with-a-zone-id-against-a-time-in-another-zone-at-an-offset-or-without-a-zone) | open; settled for a zone with one fixed offset (#211); the three engines differ |
| 10 | [The difference of two times in different zones, or one with a zone and one without](#10-the-difference-of-two-times-in-different-zones-or-one-with-a-zone-and-one-without) | open; the three engines differ |
| 11 | [A date and time moved by months onto a local time its zone skips](#11-a-date-and-time-moved-by-months-onto-a-local-time-its-zone-skips) | open in DMN; the three engines agree |
| 12 | [Blank text as a missing value](#12-blank-text-as-a-missing-value) | open; Praecepta differs from Camunda and Drools on blank text |
| 13 | [A value of another type than the decision table input it feeds](#13-a-value-of-another-type-than-the-decision-table-input-it-feeds) | open; Praecepta differs from Camunda and Drools |
| 14 | [The default output of a table with several results](#14-the-default-output-of-a-table-with-several-results) | decided by DMN 1.5; followed |
| 15 | [A name that both a requirement and a path into another could mean](#15-a-name-that-both-a-requirement-and-a-path-into-another-could-mean) | open; Praecepta and Drools agree, Camunda differs |
| 16 | [Input data whose values are not of its type or allowed values](#16-input-data-whose-values-are-not-of-its-type-or-allowed-values) | open; the three engines agree on allowed values, Praecepta differs on a value of another type |
| 17 | [An input data without a type](#17-an-input-data-without-a-type) | open; Praecepta differs from Camunda and Drools on text |
| 18 | [Times and date-times that differ below the millisecond](#18-times-and-date-times-that-differ-below-the-millisecond) | decided by the TCK |
| 19 | [Hour 24 in a time and a date and time](#19-hour-24-in-a-time-and-a-date-and-time) | decided by DMN 1.5 for a time, by the TCK for a date and time |
| 20 | [Which nulls are errors](#20-which-nulls-are-errors) | decided by the TCK, open beyond it |
| 21 | [A filter whose condition is a number for some elements only](#21-a-filter-whose-condition-is-a-number-for-some-elements-only) | open; a value that is not a list decided by DMN 1.5; the three engines differ |
| 22 | [A name in no scope](#22-a-name-in-no-scope) | open in DMN; the three engines agree |
| 23 | [Limits of one evaluation](#23-limits-of-one-evaluation) | open; Praecepta's alone: Camunda and Drools set no such limits |
| 24 | [A unary test that does not name `?` and gives a boolean](#24-a-unary-test-that-does-not-name--and-gives-a-boolean) | decided by DMN 1.5 (7.3.2); followed; open for `?` in a range after `in`, where Praecepta agrees with Drools, and Camunda 7 differs on an interval |
| 25 | [Names a table read alone does not have](#25-names-a-table-read-alone-does-not-have) | open; Praecepta's alone: Camunda and Drools read no table outside its model |
| 26 | [A literal entry of another type than its column or output](#26-a-literal-entry-of-another-type-than-its-column-or-output) | decided by DMN 1.5 for output entries (8.3.3); open for input entries |
| 27 | [A default output that reads an input](#27-a-default-output-that-reads-an-input) | open; Praecepta differs from Camunda and Drools |
| 28 | [A value of another type than its output](#28-a-value-of-another-type-than-its-output) | decided by DMN 1.5 for an entry whose type shows it (8.3.3); open for a value known only when evaluated |
| 29 | [A position, length or scale that is not a whole number](#29-a-position-length-or-scale-that-is-not-a-whole-number) | decided by the TCK |
| 30 | [The regular expressions of `matches`, `replace` and `split`](#30-the-regular-expressions-of-matches-replace-and-split) | decided by DMN 1.5 and the TCK where they say; open beyond |
| 31 | [`string()` of a list, a context, a range or a function](#31-string-of-a-list-a-context-a-range-or-a-function) | open; Praecepta and Camunda agree, Drools differs |
| 32 | [The zone of `now()` and the day of `today()`](#32-the-zone-of-now-and-the-day-of-today) | open in DMN; the three engines agree on the zone |
| 33 | [Real numbers the TCK states to some digits](#33-real-numbers-the-tck-states-to-some-digits) | open; Praecepta and Drools agree, Camunda differs |
| 34 | [A boxed condition that is not a boolean](#34-a-boxed-condition-that-is-not-a-boolean) | decided by the TCK for a value that is not a boolean; open for null |
| 35 | [A business knowledge model that invokes itself](#35-a-business-knowledge-model-that-invokes-itself) | open; Praecepta and Drools agree, Camunda differs |
| 36 | [A decision service nothing invokes, and a decision without logic nothing requires](#36-a-decision-service-nothing-invokes-and-a-decision-without-logic-nothing-requires) | settled: Praecepta reads both |
| 37 | [What a decision service evaluates, and in what order it takes its arguments](#37-what-a-decision-service-evaluates-and-in-what-order-it-takes-its-arguments) | decided by the TCK for the order; open for decisions it does not list |
| 38 | [Invoking a function nothing names](#38-invoking-a-function-nothing-names) | decided by the TCK; followed |
| 39 | [A built-in function as a value, of a function type](#39-a-built-in-function-as-a-value-of-a-function-type) | decided by the TCK for binding; open for `instance of` |
| 40 | [Logic that declares another type than its decision](#40-logic-that-declares-another-type-than-its-decision) | decided by DMN 1.5 (7.3.1); followed |
| 41 | [A name that starts with a keyword or a built-in function's name](#41-a-name-that-starts-with-a-keyword-or-a-built-in-functions-name) | decided by DMN 1.5 (10.3.1.4) for a keyword, reported; open for a built-in function's name, Praecepta's choice, not compared with Camunda and Drools |
| 42 | [A string as a context type's key, and a parameter of no known type](#42-a-string-as-a-context-types-key-and-a-parameter-of-no-known-type) | open; Praecepta's choice, not compared with Camunda and Drools |
| 43 | [An input whose expression is empty](#43-an-input-whose-expression-is-empty) | open; Praecepta reads the variable Camunda 7 reads, an extension |
| 44 | [Type names without their parameters](#44-type-names-without-their-parameters) | open; Praecepta checks the kind of the value, Drools does not |
| 45 | [An output entry that is a list or a context](#45-an-output-entry-that-is-a-list-or-a-context) | decided by DMN 1.5 for the value; open for a literal among lists |
| 46 | [Two inputs that read the same value](#46-two-inputs-that-read-the-same-value) | open; each tests it, as in Camunda 7 |
| 47 | [Equal outputs under ANY](#47-equal-outputs-under-any) | open; values that no column type holds are compared as FEEL's `=` compares them |
| 48 | [An argument that a Java function does not take](#48-an-argument-that-a-java-function-does-not-take) | decided by DMN 1.5 (10.3.2.13.3); followed; open for a primitive type and for an element of a list |
| 49 | [A date, a time or a duration for a Java function](#49-a-date-a-time-or-a-duration-for-a-java-function) | decided by DMN 1.5 (Table 47) for the types; open for a value only one side has, Praecepta's choice, not compared |
| 50 | [A name or an expression in a table](#50-a-name-or-an-expression-in-a-table) | decided by DMN 1.5 (10.3.2.11) where the model declares the names; open where it declares none, Praecepta reads a name |

How Praecepta returns DMN's null result is a choice of representation, not of semantics:
see [the end](#how-a-null-result-is-returned).

## 1. `-` and a missing input
- **DMN 1.5.** 8.1: an input entry `-` means "irrelevant", and every value of the input expression
  satisfies it; 8.2.8: it can be used to mean any input value. But 10.3.2.10, on the same entry (grammar
  rule 15.c): when no input values are given, the input satisfies it when `e != null`; when they are
  given, when `FEEL(e in (v))=true`. Read that way, a missing input satisfies `-` in no table.
- **TCK.** No decision-table test case gives a table a missing input.
- **Praecepta.** `-` (and a blank cell) matches every value, a missing one included, with or without
  declared input values.
- **Other engines.** All three agree: `-` matches a missing input, with or without input values. That is the
  behaviour in practice, against 10.3.2.10 read literally.
- **Pinned by** `ConformanceCasesTest.case_01_a_dash_matches_a_missing_input`.

## 2. Values outside the declared input values
- **DMN 1.5.** 8.2.4: the input values are "a list of unary tests that must be satisfied by the
  corresponding input". 10.3.2.10 uses them only for `-` (case 1); nothing says what a table returns for a
  value outside them.
- **TCK.** No test.
- **Praecepta.** Such a value throws `InvalidInputException` before any rule is matched. A missing value
  is always allowed. So a cell that holds for none of the input values (`"c"` in a column of `"a","b"`) never
  matches, under any hit policy. The table is evaluated all the same, and its report has a WARNING
  (`UNMATCHABLE_CELL`) that names the rule, the column and the cell. Correct the cell, or add its value to the input
  values. `not("c")` is not reported: every input value satisfies it.
- **Other engines.** Camunda and Drools ignore input values: `"c"` in a column of `"a","b"` matches `-`. Praecepta
  keeps its check: the input values are "a list of unary tests that must be satisfied by the corresponding input"
  (8.2.4), and a value that does not satisfy them is an error of the input, not a value to decide on. Camunda 7.24
  ignores them too: [its converter](GUIDE.md#files-from-camunda-7) removes them.
- **Pinned by** `ConformanceCasesTest.case_02_a_value_outside_the_input_values_throws`, and `UnmatchableCellsTest` for
  the report.

## 3. An interval whose ends are inputs that are missing or out of order
- **DMN 1.5.** 10.3.2.7: the endpoints "must be ordered such that range start <= range end", without saying
  what the range is otherwise. Table 55 expands `e1 in [e2..e3]` to `e1 >= e2 and e1 <= e3`, which by
  Table 50 is false, not null, when one comparison is false and the other null.
- **TCK.** No test.
- **Praecepta.** With literal ends, Praecepta rejects an interval that starts after it ends when it parses
  the cell. With ends that name inputs (`[low..high]`, [#51](https://github.com/brunopacheco1/praecepta/issues/51)),
  a missing end makes the test unknown, so neither the cell nor its `not(...)` matches. (Table 55 read
  literally would let `not([low..high])` match a value above `high` when `low` is missing.) Ends out of
  order make the test false, so its `not(...)` matches.
  In an expression, a range whose ends are out of order (`[2..1]`) or not of one type FEEL orders (`[1.."a"]`) is
  null, with an error, and so is one with a null end it includes (`[null..1]`); a null end it excludes
  (`(null..1]`) gives a range, which, as the TCK has it, includes no value there (`5 in (null..10]` is null).
- **Other engines.** With `low` missing, Camunda agrees: neither `[low..high]` nor `not([low..high])` matches. Drools
  matches `not([low..high])`, as Table 55 read literally has it. With the ends out of order, all three match
  `not([low..high])`.
- **Pinned by** `ConformanceCasesTest.case_03_an_interval_with_a_missing_end_is_unknown`, and the tests of #51; for an
  expression's range, `NodeTest.a_null_says_why_it_is_null` and `NodeTest.a_range_open_at_a_null_endpoint_is_a_range`.

## 4. `=` between a time or date-time with a zone and one without
- **DMN 1.5.** Table 54 defines `<`: "If one input has a null timezone offset, that input uses the timezone
  offset of the other input." Table 53 defines `=` as `value(e1) = value(e2)` and does not mention the
  case.
- **TCK.** `0068-feel-equality` has these tests commented out, pending a clarification of equality with
  zones.
- **Praecepta.** `=` follows the rule of Table 54, because 10.3.2.15 defines `e1 <= e2` as
  `e1 < e2 or e1 = e2`: the two are equal when their local times are. A zone's offset is the one it has at
  the value's own date and time.
- **Other engines.** Drools agrees: `time("10:00:00") = time("10:00:00+01:00")` and `time("09:00:00") <
  time("10:00:00+01:00")` are true, and so are the same with date-times, at an offset or in a zone. Camunda gives null
  for each: it compares no value without a zone with one that has one. The test the TCK comments out,
  `datetime_007` (`date and time("2018-12-08T00:00:00") = date and time("2018-12-08T00:00:00@Asia/Dhaka")`), expects
  false, which Praecepta and Drools do not give; the RTF has not decided it.
- **Pinned by** `ConformanceCasesTest.case_04_a_value_without_a_zone_takes_the_others_offset`.
- **Upstream.** A TCK test proposal is drafted for the maintainer to post.

## 5. Two times with different offsets
- **DMN 1.5.** 10.3.2.3.4: a time is a value of the XML Schema time datatype, and one with an offset is
  comparable to all time values that have UTC forms; its value is the number of seconds since midnight,
  with no word on the offset.
- **TCK.** Only `time("10:30:00Z") = time("10:30:00+00:00")`; `time("10:30:00+02:00") =
  time("10:30:00+01:00")` is commented out.
- **Praecepta.** By instant, as XML Schema compares them: `time("09:00:00+01:00")` equals
  `time("08:00:00Z")`.
- **Other engines.** Each differs. Camunda's `=` holds only for the same local time at the same offset (both
  `time("09:00:00+01:00") = time("08:00:00Z")` and `time("10:30:00+02:00") = time("10:30:00+01:00")` are false), and
  its `<` compares instants. Drools compares local times and ignores offsets: the second is true, the first false, and
  `time("10:30:00+02:00") < time("10:00:00+01:00")` false. Praecepta keeps XML Schema's reading, which 10.3.2.3.4
  points to: true, false, true.
- **Pinned by** `ConformanceCasesTest.case_05_times_at_different_offsets_compare_by_instant`.
- **Upstream.** A TCK test proposal is drafted for the maintainer to post.

## 6. COUNT when no rule matches
**Settled.** DMN 1.5, 10.3.2.10, step 2, deals with "no rules match" before any aggregation: the
result is the default output value if one is specified, else null. Step 3b aggregates only the rules that
match. So when no rule matches, Praecepta gives the default output, or no output, under every aggregation,
COUNT included (it does not give 0). The engine, the generated classes and the framework integrations all do so.

## 7. A `null` default output value beside output values
- **DMN 1.5.** Table 46: "The default output value is one of the output values." A `null` default is not
  one of them (FEEL's `null in ("Approved", "Declined")` is false), yet 10.3.2.10, step 2, gives null itself
  when no default is specified, and the specification does not say what an engine does with a model that
  breaks the constraint.
- **TCK.** No test declares a `null` default.
- **Praecepta ([#92](https://github.com/brunopacheco1/praecepta/issues/92)).** Praecepta accepts a `null`
  default whatever the output values, and treats it as a default: with several outputs, defaults that are
  all `null` give an output of nulls rather than none. It rejects any other default outside the output
  values when it reads the table.
- **Other engines.** All three agree on a `null` default beside output values: when no rule matches, the output is
  null. Camunda and Drools also take a default outside the output values (`"Maybe"`), which Praecepta rejects.
- **Pinned by** `ConformanceCasesTest.case_07_a_null_default_beside_output_values_is_accepted`, and the tests of #92.

## 8. A complete table, and missing inputs
- **DMN 1.5.** 10.3.2.10: "A complete decision table SHALL NOT specify a default output value." 8.2.4: a
  table is complete when "its rules cover all combinations of expected input values"; whether a missing
  input is an expected value is not said. With declared input values, 10.3.2.10's reading of `-` (case 1)
  suggests it is not; without them, nothing says.
- **TCK.** No test has a complete table with a default output; the TCK's tables with defaults are all
  incomplete.
- **Praecepta ([#91](https://github.com/brunopacheco1/praecepta/issues/91)).** A missing value counts as an
  input in every column, because the engine accepts one (case 2) and `-` matches it (case 1). So Praecepta
  reports a table as complete (`UNREACHABLE_DEFAULT_OUTPUT`, an ERROR) only when its default can never be
  given. It does not report a table whose rules cover every declared value but not a missing one: a missing
  input gives that table's default. For the same reason the search counts every list a list column takes (a
  missing list, the empty list and lists holding missing elements), and a time with a zone id wherever a
  time column takes one (case 9).
- **Other engines.** All three agree: a table whose rules cover every number but not a missing one gives its default
  for a missing input, and none rejects it.
- **Pinned by** `ConformanceCasesTest.case_08_a_missing_input_reaches_the_default_of_a_table_complete_without_it`, and
  the tests of #91.

## 9. A time with a zone id against a time in another zone, at an offset or without a zone
- **DMN 1.5.** 10.3.4.1 lets a time name a zone id (`time("10:30:00@Europe/Paris")`), which has no offset
  without a date. Neither 10.3.2.3.4 nor Tables 53 and 54 say how such a time compares with one in another
  zone, with one at an offset, or with one without a zone. One example decides a narrower case: Table 72, for
  `time(from)`, has `time("23:59:00z") + duration("PT2M") = time("00:01:00@Etc/UTC")` true, so a time in a
  zone with one fixed offset (`Etc/UTC`) equals the time at that offset. The TCK points the same way for
  date-times (`0068-feel-equality`: `date and time("2018-12-08T00:00:00+00:00") = date and
  time("2018-12-08T00:00:00@Etc/UTC")`).
- **TCK.** `0068-feel-equality` compares two times in the same zone, and leaves the other cases out
  "pending RTF equality comparisons with zones clarification".
- **Praecepta ([#82](https://github.com/brunopacheco1/praecepta/issues/82)).** Two times in the same zone
  compare by local time. Date-times compare by instant, a zone id by the offset it has at the date and time, so
  `0068-feel-equality`'s case holds for them.

  **A zone with one fixed offset** (`Etc/UTC`, `Etc/GMT-2`, `UTC`: a zone whose rules never change its offset)
  follows Table 72: a time in it is the time at that offset. This holds wherever the time is written (cells, input
  value lists, output entries and expressions, map-based inputs, `time(date and time(...))` of a date and time in
  such a zone) or given (a `ZonedTime` bound with `zonedTimeInput` or held by a list). So
  `time("00:01:00@Etc/UTC")` matches `00:01:00Z` and `02:01:00+02:00`, and compares, subtracts and aggregates as
  they do. A column bound with `zonedTimeInput` takes times at an offset too, and the analyses look for overlaps
  and gaps among them. A cell or an input is read at its offset: the DMN writer writes a cell's
  `time("00:01:00Z")`, which reads back equal, and an output that names an input gives `00:01:00Z`. A FEEL
  expression keeps the zone id, as the TCK expects ([#211](https://github.com/brunopacheco1/praecepta/issues/211)):
  `string(time("00:01:00@Etc/UTC"))` is `"00:01:00@Etc/UTC"` (`1116-feel-time-function`),
  `is(@"23:00:50@Etc/GMT", @"23:00:50Z")` is false though the two are equal (`0103-feel-is-function`), and an output
  that computes such a time gives it with its zone id, as an output written as text does. Its `time offset` is that
  offset (`PT0S` in `Etc/UTC`) and its `timezone` the zone id, as for a date and time in that zone, on which DMN 1.5
  (Table 65) is silent. With the ANY hit policy, two rules that give `00:01:00@Etc/UTC` and `00:01:00Z` give the same
  output. A cell or an input loses the zone id: in a model, `string` of such an input is `"00:01:00Z"`, of the same
  time written in an expression `"00:01:00@Etc/UTC"`. The generated classes give an `OffsetTime`
  to a time column whose zone ids all have a fixed offset, and a `ZonedTime`, which may be in a zone with a fixed
  offset, to one that mixes zone ids with offsets.

  **Still open:** how a time in a zone whose offset changes (`Europe/Paris`) compares with one in another zone, at
  an offset or without a zone. Praecepta takes such a comparison as one FEEL does not define, which is null
  (10.3.2.2). So neither a test nor its `not(...)` matches, and an interval's ends must be in one zone. A COLLECT
  MIN or MAX over such times in two zones is null, as FEEL's `min` and `max` take a list of comparable items
  (Table 75) and a built-in function is null outside its domain (10.3.2.16). (This happens in the framework
  integrations' map-based engine; the generated classes aggregate numbers only.) A column of map-based inputs
  (or a list's elements) whose cells name no such zone id still takes such a time, which only the cells that
  accept any value match. The analyses of overlaps, unreachable rules and gaps count it
  ([#114](https://github.com/brunopacheco1/praecepta/issues/114)), as the completeness search does (case 8). So
  Praecepta does not report as unreachable a rule that only such a time reaches, and a table whose rules all
  compare in that column has a gap there.
- **Other engines.** For `time("10:00:00@Europe/Paris")` against `time("09:00:00Z")`, `time("10:00:00")` and
  `time("09:00:00@Europe/Lisbon")`, Camunda gives false, null and false, Drools false, true and false, Praecepta null,
  with an error, for all three. All three agree within one zone. `time("00:01:00@Etc/UTC") = time("00:01:00Z")`,
  Table 72's example, is true for Praecepta and Drools, false for Camunda.
- **Pinned by** `ConformanceCasesTest.case_09_a_time_in_a_zone_compares_only_within_it`, and the tests of #82 and #211.
- **Upstream.** A TCK test proposal is drafted for the maintainer to post.

## 10. The difference of two times in different zones, or one with a zone and one without
- **DMN 1.5.** Table 57 defines `e1 - e2` of two times as the difference of their values (10.3.2.3.4), which
  says nothing of offsets or zone ids (case 5); for date-times it makes the subtraction undefined where only
  one has a zone, but it does not say so for times.
- **TCK.** `0100-arithmetic` subtracts times without a zone, at one offset, and in one zone id
  (`@"10:10:10@Australia/Melbourne" - @"11:10:10@Australia/Melbourne"`), and no others.
- **Praecepta ([#85](https://github.com/brunopacheco1/praecepta/issues/85)).** Times subtract as they compare
  (cases 4, 5 and 9):
  - by instant when both have an offset;
  - by local time when one has no offset, or both have a zone id in one zone;
  - and give null for a time with a zone id and any time not in its zone. A zone with one fixed offset is the
    exception: a time in it is the time at that offset (case 9).

  By instant, two times are taken on one day, so times at offsets far apart can be more than a day apart:
  `@"00:00:00+14:00" - @"23:59:59-12:00"` is `-PT49H59M59S`. That is beyond the range 10.3.2.3.4 gives `valuet`
  ([0..86400]), within which Table 57's `valuet(e1) - valuet(e2)` would stay. Taking each time's seconds since
  midnight UTC instead would keep that range, but break the TCK's subtractions at one offset:
  `@"10:10:10+11:00" - @"11:10:10+11:00"` is `-PT1H`, where it would give `PT23H`. So neither reading is settled.
- **Other engines.** All three give `PT0S` for `time("10:00:00+02:00") - time("09:00:00+01:00")`. For a time without
  a zone minus one at an offset (`time("10:00:00") - time("09:00:00+01:00")`), Praecepta gives `PT1H`, Camunda null and
  Drools an evaluation error. For a zone id minus an offset (`time("10:00:00@Europe/Paris") - time("09:00:00Z")`),
  Camunda and Drools give `PT0S`, taking the zone's offset of some date, Praecepta null with an error. For
  `@"00:00:00+14:00" - @"23:59:59-12:00"` and the TCK's `@"10:10:10+11:00" - @"11:10:10+11:00"`, Praecepta and Drools
  give `-PT49H59M59S` and `-PT1H`, Camunda `PT49H59M59S` and `PT1H`.
- **Pinned by** `ConformanceCasesTest.case_10_times_subtract_as_they_compare`.
- **Upstream.** A TCK test proposal is drafted for the maintainer to post.

## 11. A date and time moved by months onto a local time its zone skips
- **DMN 1.5.** Table 57 moves a date and time by a years and months duration as
  `date and time(date(e1.year + ..., e1.month + ..., e1.day), time(e1))`, keeping its time of day and zone.
  When the zone skips that local time on the new date (a change to daylight saving time), nothing says what
  the result is.
- **TCK.** `0100-arithmetic` moves date-times with a zone id by months only where no time is skipped.
- **Praecepta ([#85](https://github.com/brunopacheco1/praecepta/issues/85)).** Praecepta moves the local time
  forward by the length of the gap, as `java.time` does:
  `date and time("2025-01-30T02:30:00@Europe/Paris") + @"P2M"` is `2025-03-30T03:30:00+02:00`. A days and time
  duration moves a date and time by instant (10.3.2.3.5), so it never meets this case.
- **Other engines.** All three agree: `2025-03-30T03:30:00@Europe/Paris`. That is the behaviour in practice.
- **Pinned by** `ConformanceCasesTest.case_11_a_skipped_local_time_moves_forward_by_the_gap`.

## 12. Blank text as a missing value
- **DMN 1.5.** `""` is a string (10.3.2.3.2), distinct from null.
- **TCK.** No decision-table test gives a blank input.
- **Praecepta.** Blank text is a missing value wherever Praecepta reads an input from text or a Java value. This
  holds for a single value, as Excel and CSV cells and maps of text have no other way to leave a value out, and
  for an element of a list from a `Collection` ([#84](https://github.com/brunopacheco1/praecepta/issues/84)). So
  `[""]` is a list holding a missing element, which `list contains(?, null)` matches. A quoted `""` in a cell is
  the empty string.
- **One exception.** Where a cell of the column names the empty string (`""`), an input `""` matches that cell, as
  the value the cell names, and no `null` cell; text of spaces is still missing.
- **Other engines.** Camunda and Drools take every text as a string: `""` matches `""`, and `"  "` only `-`, never
  `null`. They agree with Praecepta on `""` where a cell names it, and differ on blank text, which they do not take as
  missing. Praecepta keeps its choice, for the inputs it reads from text (Excel, CSV, maps of text), which have no
  other way to leave a value out.
- **Pinned by** `ConformanceCasesTest.case_12_blank_text_is_missing_but_where_a_cell_names_the_empty_string`, and the
  tests of #84.

## 13. A value of another type than the decision table input it feeds
- **DMN 1.5.** A decision's logic reads the variables of its information requirements (7.3.4), and a decision
  table's input expression may declare a `typeRef`, which "specifies the Expression's range of possible values"
  (7.3.1). 7.3.4 requires that "the datatype indicated by the typeRef that is associated with an instance of
  InformationItem SHALL be compatible with the datatype that is associated with the DMN model element from which it
  takes its value". 10.3.2.9.4 names three kinds of contexts in which a value is converted: a filter context (the
  expression filtered becomes a singleton list), an invocation context (Table 63: an actual parameter bound to a
  formal one) and binding contexts ("the result of a DRG Element's logic is bound to the output variable"). A
  decision table's input expression is none of them, nor an InformationItem: what a table does with an input
  expression whose value is of another type than its `typeRef` (a string into a number input, a list into an input
  of single values) is not said; FEEL itself would compare the value with the entries of the other type and get null
  for each comparison.
- **TCK.** No test gives a table an input of another type than its input expression declares.
- **Praecepta.** `DecisionGraph` reports it as an ERROR (`TYPE_MISMATCH`) when it builds the graph, and evaluates
  neither that decision nor any that requires it. The report is Praecepta's choice where DMN 1.5 leaves the case open,
  after 7.3.4's requirement of compatible types, not a "SHALL" it enforces, unlike `CONFLICTING_TYPE_REF`
  ([case 40](#40-logic-that-declares-another-type-than-its-decision)). The same holds for a decision table's column that reads a path
  into a value whose type has no such component. A column of lists takes a single value as a list of one, the
  conversion 10.3.2.9.4 calls "to singleton list". A column of a model whose input expression declares no `typeRef`
  has the type of the input data or decision it reads (7.3.4), so it never mismatches it.

  Where DMN 1.5 decides, Praecepta follows it:
  - **Binding.** A decision's value, a decision table's as well as a literal expression's, is bound to the type
    its variable declares (10.3.2.9.4): a date to a date and time at UTC midnight, a single value to a list as a
    list of one, and a list of one value to that value. Any other value of a type that does not conform
    (10.3.2.9.2) becomes null.
  - **Operands FEEL does not combine.** A literal expression whose operands FEEL's arithmetic does not combine (a
    string and a number, a boolean, a list) is null, as the text before Tables 56 and 58 has it ("if input values
    are not of the listed types, the result is null") and the TCK's `0100-arithmetic` expects. So is a decision
    table's output entry.
  - **A path to a component its type does not have.** In a literal expression, such a path (`Applicant.age` where
    `Applicant`'s item definition has no `age`) is null: the TCK's `0057-feel-context` has `{a: 1}.b` null, with an
    error.
  - **Always null.** Praecepta evaluates a decision whose value is therefore always null, and reports it as a
    WARNING (`ALWAYS_NULL`). For an output entry, the WARNING is in the table's report.
  - **Untyped outputs.** An output that declares no type takes the one type its entries give, as FEEL types them
    (10.3.2.10, step 3c): the entry `10` is the number 10, and `Base * 2` is a number. Where the entries give
    several types, a list or a context, the output gives each entry's own value. An output with an output value
    list or a default output whose entries are single values of several types keeps a type, a string where nothing
    else gives one; one with an entry that is a list or a context gives each entry's own value, and the default's.
  - **Outputs of type `Any`.** An output clause whose `typeRef` is `Any` says nothing of its values, and is read as one
    that declares none, but that it is never a string for its default or its output values: each entry, and the default,
    gives its own value. Its output values must then be of one type, and a hit policy that ranks it by them (PRIORITY,
    OUTPUT ORDER) needs entries of one type; Praecepta rejects it otherwise.
  - **A table read alone** (`DmnReader.read`) holds simple values. It rejects an output clause of type `Any`, of a list or
    of a context ([case 45](#45-an-output-entry-that-is-a-list-or-a-context)), and types every untyped output as a
    string, whatever its entries give
    (`10` and `Base * 2` alike), and every untyped input expression that names what it reads, even where the input
    data it reads declares a type. An input
    expression that computes its value (`Age * 12`) is typed as FEEL types it from the file's input data, read
    alone or not.
- **Other engines.** Camunda and Drools evaluate the table: the text `"10"` compares with no number, so only `-`
  matches, and neither reports anything. Praecepta keeps its report: 7.3.4 requires the types to be compatible, and
  a table that silently matches nothing hides the model's error.
- **Pinned by** `ConformanceCasesTest.case_13_a_value_of_another_type_than_a_column_is_a_type_mismatch`, and
  `GraphAnalysisTest`.
- **Upstream.** An issue for the DMN RTF is drafted for the maintainer to post.

## 14. The default output of a table with several results
- **DMN 1.5.** 10.3.2.10, step 2: when no rule matches, "if a default output value d is specified, DTI=FEEL(d)", a
  single value, also under RULE ORDER, OUTPUT ORDER and COLLECT, whose results are otherwise lists. Bound to a
  decision whose variable is typed by a list, that value becomes a list of one (10.3.2.9.4, "to singleton list"); a
  decision whose variable declares no type keeps the single value.
- **TCK.** `0109-ruleOrder-hitpolicy` (test 003) expects the list of one, its decision's variable being typed by a
  collection.
- **Praecepta.** DMN 1.5 decides this case, so it is not open. A decision graph gives a table's default output as
  the single value it is, bound to the decision's variable: a list of one where the variable is typed by a list, as
  the TCK expects, and the value itself where the variable declares a single value or no type. The graph types as
  `Any` a decision of no declared type whose table has several results and a default output, as its value is a list
  or that single value. The engine of a table on its own returns the default as one output among the results it
  returns (`[{Status=Declined, Rate=Standard}]`), which is no DMN value.

## 15. A name that both a requirement and a path into another could mean
- **DMN 1.5.** A name may hold a dot (10.3.1.6 on ambiguity; grammar rules 27 to 30), so `Pricing.discount` may name
  a variable of that name or the component `discount` of `Pricing`; scope decides (10.3.2.11), and a decision's
  scope is its requirements (7.3.4).
- **TCK.** No test has both.
- **Praecepta.** A name a decision reads is the requirement of that whole name if the decision has one, else a
  path into the requirement named by its longest part before a dot. A component's own name is not split further:
  `a.b.c` is the path `b`, `c` into `a`. A literal expression is parsed with its requirements' names in scope, and
  the longest name in scope wins wherever the text holds one (case 22). That reads `Pricing.discount` the same way:
  the requirement of that whole name if there is one, else the path `discount` into `Pricing`. A path into a list
  of lists keeps the outer list and gives null for each inner one, as 10.3.2.5 defines the selection only on "a
  list of contexts".
- **Other engines.** With input data `Pricing` (whose `discount` is 0.1) and `Pricing.discount` (0.5) both required,
  Drools agrees: `Pricing.discount` is 0.5, the whole name. Camunda gives 0.1, the path. With `Pricing` alone, all
  three give 0.1.
- **Pinned by** `ConformanceCasesTest.case_15_the_whole_name_wins_over_a_path`.

## 16. Input data whose values are not of its type or allowed values
- **DMN 1.5.** An input data's variable "is assigned a value by an external data source that is attached at runtime"
  (7.3.4), whose type the
  variable's `typeRef` gives; an item definition's `allowedValues` constrain it (7.3.3). What an engine does with a
  value outside them is not said.
- **TCK.** `0003-input-data-string-allowed-values` gives only allowed values.
- **Praecepta.** A value not of the input data's type (text that is not a number, a list for a number) throws
  `InvalidInputException` when the decision is evaluated, as an input of a table does. Praecepta does not check an
  item definition's allowed values for input data; a decision table still checks its own input values. Blank text
  is a missing value for every simple type but `string`. For a `string`, the engine's `DecisionGraph` and the
  framework integrations' maps of text both pass `""` on as a string, as FEEL has it; a decision table that reads
  it takes it as missing (case 12).
- **Arguments from outside the model.** `DecisionGraph.evaluateService` and `invokeKnowledgeModel` take a value in
  every form input data take: an `Integer`, also within a list or a context, text for a simple type, and a context
  without some of the entries its type declares, which are then null. They then bind it as FEEL binds an argument
  (10.3.2.9.4), so a single value is also taken for a list, and a list of one for a single value. A value that does
  not conform makes the invocation null, with an error, as the TCK has it (`0085-decision-services`, `002_c`), rather
  than throw. Only an argument FEEL cannot hold throws `InvalidInputException`: a number that is not finite, or lists and
  contexts nested more than 64 levels deep. An invocation within the model takes no such forms: there, a context
  without a declared entry does not conform to its type (10.3.2.9.2).
- **Other engines.** None checks an item definition's allowed values for input data: all three take `200` for an
  age of `[0..120]`. Given the text `"abc"` for a number, Camunda and Drools give null, without failing; Praecepta
  throws. Given `""`, all three give null.
- **Pinned by** `InvocationArgumentsTest`, `ConformanceCasesTest.case_16_input_data_of_another_type_throws_and_allowed_values_are_not_checked`.
- **Upstream.** An issue for the DMN RTF is drafted for the maintainer to post.

## 17. An input data without a type
- **DMN 1.5.** An input data's variable "may include a typeRef" (6.3.11); without one, its values are of any type.
  Table 28 lists an InformationItem's `typeRef` as `typeRef: String [1]`, which reads as required, against 6.3.11's
  "may"; the TCK and Praecepta follow 6.3.11.
- **TCK.** Every TCK input data has a `typeRef`.
- **Praecepta.** Its type is that of the decision table columns that read it whole, when they agree; where they do
  not, Praecepta reports a `TYPE_MISMATCH`. Read by path, or by a table that types it otherwise, its value is taken,
  when it is read, as an input data of the column's type would be (text, an `Integer`, an `OffsetDateTime`...); a
  value that is not one throws `InvalidInputException`. A literal expression that reads it is typed when it is
  evaluated: FEEL's arithmetic applies to the values given, and gives null for those it does not combine. The
  framework integrations take such an input data as text under its name, which is a string, or as text under the
  paths a decision reads into it (`Applicant.age`), a context of those components.

  **Declare the type of each input data.** Its text is then read as that type, and nothing below arises.

  Text that is a string is read wrongly where it stands for a number, a boolean, a date or a list: `if flag then ...`
  takes `true` for no condition, `amount > 5` is null, `count(items)` is 1, and `amount > limit`, of two such input
  data, compares characters, by which `40` is before `5`, as do `min` and `max`. The answers are FEEL's for a string,
  so they stay, but the framework integrations look for FEEL that does not work on strings for a reason that it does not
  have for values of any type, and report a WARNING (`NEEDS_MODEL`). It says where and why, and names all the input
  data without a type that this FEEL reads, those that it reads rightly too.
  `DecisionGraph.Builder.inputDataFromText` asks any graph for it.

  This is a help and no proof: a file without the warning may still read such text wrongly. Looked at are the types of
  the decision's own FEEL, and of that of the decisions that take the text from a literal or boxed expression of
  another. Not found are, among others, such text
  - in the logic of a business knowledge model, in a decision table within a boxed expression, and where a decision
    table's output passes it on;
  - in a list beside values of another type (`sum([amount, 5])`), and in the function that `sort` is given;
  - compared by order with a column without a type, but in a cell such as `> limit`;
  - beside a value whose type is known only when it is evaluated: `max(n, k) < a`, `abs(n - k) < a`;
  - given to a function that takes other than values of one simple type or a list of them: `list contains(ns, a)`,
    `date(y, m, 1)`;
  - in `x in allowed`, which for one string is `x = allowed` (7.3.2): right, unless the text was to be a list;
  - in FEEL that has the same fault with a value of a declared type, which is reported (`NEVER_WORKS`), until that is
    repaired.
- **Other engines.** Given a number, all three agree. Given the text `"10"` for an input data without a type that a
  number column reads, Camunda and Drools take it as a string, which compares with no number, and match `-` only;
  Praecepta reads it as the number 10. Praecepta keeps its choice: an input data without a type takes the type of
  the columns that read it, and the inputs it reads from text are text.
- **Pinned by** `ConformanceCasesTest.case_17_an_untyped_input_data_takes_the_type_of_the_column_that_reads_it`, and
  `TextInputsTest`.

## 18. Times and date-times that differ below the millisecond
- **DMN 1.5.** 10.3.2.3.4 makes a time a value of XML Schema's `time` datatype, and 10.3.2.3.6 a date and time one of
  its `dateTime`, compared by their values in seconds, fraction included (Tables 53 and 54); it does not say to what
  precision. XML Schema 1.0 lets an application limit the digits of a fraction of a second it supports, to the
  millisecond at the least, if it documents the limit. So DMN 1.5 leaves the precision open.
- **TCK.** `0068-feel-equality` expects `time("10:30:00.0001") = time("10:30:00.0002")` (`time_005`) and
  `date and time("2018-12-08T00:00:00.0001") = date and time("2018-12-08T00:00:00.0000")` (`datetime_003_a`) true,
  saying "value resolution is seconds"; `1116-feel-time-function` and `1117-feel-date-and-time-function` give times and
  date-times with nanoseconds as their values.
- **Praecepta.** Times and date-times keep their fraction to the nanosecond, as values and as the property `second`
  reads them. FEEL compares them to the millisecond: `=`, `!=`, `<`, `<=`, `>`, `>=`, `between`, `in`, ranges, and
  decision tables' cells beyond the simple unary tests leave out what is below it, so both TCK nodes pass. The
  difference of two such values (`-`) keeps their nanoseconds: `@"10:30:00.0002" - @"10:30:00.0001"` is
  `PT0.0001S`, though the two are equal.

  Three things compare to the nanosecond: a decision table's simple cells, which its bitset index and its analysis
  evaluate; the cells that compare with another input; and the MIN and MAX of a COLLECT. The index works out its
  classes, gaps and overlaps to the nanosecond. So a cell `@"10:30:00.0001"` does not match `10:30:00.0002`, where
  the same test in a FEEL cell, `= @"10:30:00.0001" + @"PT0S"`, does. No TCK node has such a cell.

## 19. Hour 24 in a time and a date and time
- **DMN 1.5.** 10.3.4.1 reads a time string in XML Schema's lexical form for `time`, which takes `24:00:00` as
  `00:00:00`; so `time("24:00:00")` is midnight. It composes a date time string from a date string, `T` and a time
  string, which says what the time is but not on which day `24:00:00` falls.
- **TCK.** `0100-arithmetic` has `@"2021-01-01T24:00:00" + @"PT1S"` give `2021-01-02T00:00:01`, the first instant of
  the next day, as XML Schema's `dateTime` reads it; `1116-feel-time-function` and `1117-feel-date-and-time-function`
  have `24:00:01` and `24:01:00` invalid.
- **Praecepta.** A time at `24:00:00` (with any zero fraction, and any offset or zone),
  `time("24:00:00")` or `@"24:00:00Z"`, is `00:00:00`. A date and time at `24:00:00`, `@"2021-01-01T24:00:00"` or
  `date and time("2021-01-01T24:00:00")`, is midnight of the next day. Any other time past `23:59:59` is invalid,
  which FEEL makes null, with an error. Decision tables' cells read them as literal expressions do:
  `< @"2021-01-01T24:00:00"` holds for the values before `2021-01-02T00:00:00`.

## 20. Which nulls are errors
- **DMN 1.5.** Where FEEL defines no value, the value is null (10.3.2.15's semantic mappings, and the text before
  Tables 56 and 58: "if input values are not of the listed types, the result is null"). 10.3.2.16 says that a built-in
  function given input outside its domain "SHOULD report or log diagnostic information if appropriate and SHALL return
  null"; it does not say which other nulls are errors.
- **TCK.** Its `errorResult` nodes say: arithmetic with a null operand (`10 + null`) or operands of types it does not
  combine, a division by zero, `=` between values of two types (`1 = "1"`, `[100] = 100`), comparisons and `between`
  with null, `in` against a range with a null included endpoint, a context with a key twice, a path to an entry a
  context does not have or a property a value does not have, an iteration over what is not a list, an invalid date
  and time literal. Each is null, with an error. An index beyond a list (`[1, 2, 3][4]`, `[1, 2, 3][0]`,
  `[1, 2, 3][-4]`: `0069-feel-list`'s `decision002`, `decision003` and `decision008`) and a range open at a null
  endpoint (`5 in (null..10]`) are plain nulls, not error results, and `true in [false, 2, 3]` is false, as
  `list contains` is.
- **Praecepta.** Each error result is null with an error; `DecisionGraph.evaluateWithErrors` and
  `FeelExpression.evaluate(values, errors)` give the errors. So is any other null an operation gives from values: a
  comparison of values FEEL does not order, an invocation of what is not a function or with the wrong arguments, an
  invocation that names an argument twice, `instance of` a type FEEL does not have, the limits of case 23. An index
  beyond a list is null without an error, as the TCK has it. `and`, `or`, `if` and `instance of` a type FEEL has
  report no error, as FEEL defines them for every value. A Java function that throws an exception, a `LinkageError` or a
  `StackOverflowError`, an argument it does not take
  ([case 48](#48-an-argument-that-a-java-function-does-not-take)) and a result FEEL has no type for are errors too; any
  other `Error` a Java function throws reaches the caller of the evaluation.
  Neither does the condition of a filter of an empty list,
  which tests no element. Praecepta reports a test's null (`5 in (null..10]`), which the TCK leaves open: it reports
  an error where the value is null, and that only matters where null is the value. A decision table's output
  entries report their errors as a literal expression does. Its input entries report none: a cell FEEL gives null
  for is a rule that does not match, which is all a decision table asks of it, and reporting each rule a value does
  not match would be noise.

## 21. A filter whose condition is a number for some elements only
- **DMN 1.5.** 10.3.2.5: `e1[e2]` is the element at a position when `e2` is a number, and the elements for which it
  is true when it is a boolean; `e2` is evaluated with each element in scope, so it could be either. A value that is
  not a list is filtered as the list of one it converts to (10.3.2.9.4; 10.3.2.5, and Table 45's `3[item > 2]`, which
  is `[3]`): that much DMN 1.5 decides.
- **TCK.** `0069-feel-list` filters by a number literal, a boolean literal, or a test of each element.
- **Praecepta.** The condition's value for the first element decides: a number makes the filter an
  index (whatever the condition gives for other elements), anything else a test, in which only `true` keeps an
  element. An empty list filtered by a number is null (case 20: no error); filtered by anything else, it is the
  empty list. To tell the two apart, Praecepta evaluates the condition with `item` null, and reports no error from
  it. A value that is not a list is filtered as a list of one. Where the type of `i` in `xs[i]` is not known, the value may
  be an element or a list: FEEL's operators take the one it is, so `xs[i] + 1` is a sum where `i` is 2. A decision that
  gives `xs[i]` itself is still typed as the list.
- **Other engines.** For `[1, 2, 3][if item = 1 then 1 else item > 1]`, Camunda agrees (`1`, an index), Drools gives
  `[2, 3]`. For `[1, 2, 3][if item = 1 then true else 1]`, Camunda and Drools give `1`, Praecepta `[1]`, the first
  element deciding a test. All three give null for `[][1]` and `[]` for `[][item > 1]`. For `3[item > 2]`, which DMN
  1.5 decides (`[3]`), Drools agrees and Camunda gives null.
- **Pinned by** `ConformanceCasesTest.case_21_the_first_element_decides_index_or_test` and
  `case_21_an_element_at_a_position_of_no_known_type_is_an_operand`.

## 22. A name in no scope
- **DMN 1.5.** 10.3.1.2 lets names hold spaces, keywords and `. / - ' + *`, and resolves them by scope (10.3.2.11);
  it does not say how an expression reads a name that is in no scope.
- **TCK.** Its names are all in scope, but for the entries of the elements a filter tests (`0069-feel-list`:
  `[{a: 1}, {a: 2}][a > 1]`).
- **Praecepta.** A name in scope is read as the longest name in scope the text holds, with whitespace where the
  name has a space and none where it has none. So `Date-Time` is a name where it is in scope, and `Date - Time`
  otherwise. A name in no scope is read as words separated by whitespace, up to a keyword (`and`, `or`, `in`,
  `between`, `instance`, `of`, `then`, `else`, `return`, `satisfies`) or anything that is not a word. Outside a filter,
  it is a name the decision reads, which no requirement provides (`MISSING_REQUIREMENT`). Inside one, it is an
  entry of the element tested, null where the element has none. There a built-in function's name is the function
  only where it is invoked: `[{count: 1}][count > 0]` reads the entry `count`, and `[1, 2][count(item) = 0]` invokes
  the function. Outside a filter, in a graph, a built-in function's name that no requirement provides is the function
  as a value ([case 39](#39-a-built-in-function-as-a-value-of-a-function-type)).
- **Other engines.** All three agree. None evaluates a decision that reads a name in no scope: Camunda and Drools
  reject the model (`Unknown Name + 1` does not parse), Praecepta reports a `MISSING_REQUIREMENT`. In a filter, all
  three read a name as an entry of the element tested, null where it has none (Praecepta with an error, the others
  without), and `count` as the entry where it is not invoked. Camunda 7.24 differs: it reads such a name, in a filter
  too where the element has no entry of it, as a variable the caller gives, null if there is none.
  [Its converter](GUIDE.md#files-from-camunda-7) declares it as input data.
  A decision table's input expressions and cells that hold a keyword have rules of their own where nothing declares
  their names ([case 50](#50-a-name-or-an-expression-in-a-table)).
- **Pinned by** `ConformanceCasesTest.case_22_a_name_in_no_scope`.

## 23. Limits of one evaluation
- **DMN 1.5.** FEEL defines no limit; a function may invoke itself (10.3.2.13), and `for` iterates any list.
- **TCK.** Its expressions are small.
- **Praecepta.** Each evaluation has limits, so that an expression of a few characters takes bounded time, memory
  and stack:
  - **Nesting**, a syntax error beyond it: an expression's tree nests at most 300 levels, and its text at most 1,751 of
    the parser's calls, which is 250 levels of parentheses, brackets or braces, 218 of `if` or `function`, 194 of
    `1 + (...)`, 74 of `for`, `some` or `every` (each four levels of the tree), 149 of filters, invocations, `in` or
    contexts (two levels each), and 582 of types (`list<list<...>>`). Every construct nested as deeply as it may be is
    parsed, typed and evaluated on a thread stack of 448 KiB (checked in an interpreted JVM), an eighth less than
    512 KiB, half the default thread stack of Linux on x64.
  - **Steps**: one evaluation takes at most 1,000,000: an iteration of a `for`, `some` or `every` is one, and so is
    each element of a range it iterates (`1..1000`, which holds none of them, is a thousand when it is made), a
    function invocation, an element a filter tests, a path projects (`xs.a`) or `in` looks through, and an element or
    entry equality and `instance of` look at. A built-in function counts a step for each element or entry it looks
    at, each comparison of a sort, and each hundred characters a regular expression reads (case 30). A function
    body nests at most 800 levels with the expression's own depth.
  - **Memory**: the strings `+` and the built-in functions make in one evaluation hold at most 10,000,000 characters in
    all; the steps that make other values bound them. An error's message quotes a string by its first 64
    characters, and is built only where errors are reported. One evaluation reports at most 100 errors, then one
    that counts the others.
  - **Java functions** count too, where the application lists them: each call, and each element of a list, a context
    or an array passed to one or returned by it, is a step; what a function returns counts its characters; and an
    evaluation that the function starts on the same thread counts against the one that called it. Where that evaluation
    goes beyond the nesting, the steps or the characters, the function's result is not used, as it may rest on a null that
    only the limit gave: the invocation is null, with an error that names the function. So it is where that evaluation has
    a null because the thread's stack overflowed, which the two share too: in a regular expression over a long text or with
    deep groups, or in another listed function. The time and the memory a function takes itself are not limited.
  - Beyond the steps or the characters, the evaluation stops, and its value is null, with an error; beyond the nesting
    of function bodies, the invocation that goes beyond it is null, with an error.
  - Each evaluation has limits of its own: a literal expression's, each of a decision table's cells and output
    entries for each rule it is applied to, and each invocation from Java of a function value
    (`FeelFunction.invoke`). A function value invoked inside an evaluation counts against that evaluation.
- **Other engines.** Camunda and Drools set no limit on steps: `count(for i in 1..2000000 return i)` is 2,000,000 for
  both, null with an error for Praecepta. A recursion 5,000 deep is null in all three (Drools fails the decision,
  Camunda gives null; Praecepta stops at 800 levels, with an error). A string of 2,000,000 characters is within every
  engine's reach. Praecepta keeps its limits, so that a model of a few characters cannot hold a thread or its memory
  ([security assurance](SECURITY-ASSURANCE.md)).
- **Pinned by** `ConformanceCasesTest.case_23_an_evaluation_beyond_its_limits_is_null`, `FeelLimitsTest`, and, for Java
  functions, `ExternalInvocationTest`.
- **Upstream.** An issue for the DMN RTF is drafted for the maintainer to post.

## 24. A unary test that does not name `?` and gives a boolean
- **DMN 1.5.** Grammar rule 13 makes a positive unary test any expression, and 7.3.2 says when unary tests are
  satisfied: (a) an expression's value equals the input value; (b) its value is a list the input value is in; (c) its
  value is a function that is true applied to the input value; (d) it is "a boolean expression using the special '?'
  variable" that is true with the input value as `?`. Only (d) makes an expression a test of the input, and only one
  that names `?`; an expression that does not name `?` but gives a boolean (`Income > 2 * Rent` in a column of another
  input) is (a), a value the input equals. Table 55's last row reads `e1 in e2`, for `e2` a boolean expression that
  uses `?`, as `{? : e1, r : e2}.r` likewise.
- **TCK.** Its boolean columns (`0004-simpletable-U` to `0007-simpletable-P2` among the decision tables, and
  `0072-feel-in` for `in`) hold `true` and `false`, which match only those values, as (a) has them.
- **Praecepta.** As DMN 1.5 has it: such a test is a value, compared with the input (`true in [true]`). So
  `Income > 2 * Rent` in a boolean column holds when the column's value equals it. A test that names `?` is a test
  (`? > 5 and ? < 10`). One whose value is a function is applied to the input (`function(x) x > 3`). And `= e` and
  `!= e` compare the input with `e` (`= null` holds for a
  missing value, as `null` does).
  So a condition on other inputs (`kind = "FL401"`) in a column of strings matches no string, as FEEL gives null for a
  string and a boolean (Table 53). Files written for engines that take such a cell as a condition of its own lose the rule.
  The table's report has a WARNING (`UNMATCHABLE_CELL`) that names the rule, the column and the cell. To keep the rule,
  move the condition to a boolean column: make it the column's input expression, and write `true` in the cell. The
  same WARNING reports any cell whose types show that no value of the column satisfies it: a value, a list or a
  range of another type (`upper case(kind)`, `[1, 2]`), and a test that compares `?` with one (`? = 5`) or gives no
  boolean. It does not say that the rule never matches: a cell that is null equals a missing input (`n > 5` where both are
  missing). A cell that reads something whose type is not known, such as a decision, a filter's value or an input data
  without a type that no column reads, is reported only for what it gives whatever that value is. A column without a
  `typeRef` over a value of unknown type is not such a case: it is read as strings (a graph rejects the number `10` for
  it), so its cells are judged as those of a string column, and `? > 5` and `[1, 2]` are reported. The warning then
  says to declare the column's `typeRef`.
- **Other engines.** Camunda 7.24 has such a test satisfied when its value is true, or equals the input.
  [Its converter](GUIDE.md#files-from-camunda-7) writes it so.
- **Pinned by** `ConformanceCasesTest.case_24_a_condition_that_does_not_name_the_input_is_compared_with_it`, and
  `CellTypesTest` and `UnmatchableCellsTest` for the report.
- **Open: `?` in a range after `in`.** 7.3.2(d) and Table 55's last row give `?` a value for a boolean expression. A
  comparison or an interval after `in` (`100 in (> ?)`, `5 in [?..10]`) is a form of its own: Table 55 expands
  `e1 in [e2..e3]` to `e1 >= e2 and e1 <= e3` ([case 3](#3-an-interval-whose-ends-are-inputs-that-are-missing-or-out-of-order)),
  and the TCK's `0072-feel-in` lists `e1 in >e2` apart from the boolean expression. DMN 1.5 does not say what `?` is in
  such an endpoint, and the TCK has no test of it. Praecepta reads it as it is around the `in`: in a cell, the value the
  cell tests, so `100 in (> ?)` holds for 5 and not for 200. Where no cell tests a value, as in a literal expression, it
  is a name in no scope ([case 22](#22-a-name-in-no-scope)). In a boolean expression after `in`, `?` is the value before
  `in`, so `100 in (? > 5)` holds whatever the cell tests. So one list of tests may use `?` in two meanings.
- **Other engines, for that open part.** Run on Drools (KIE 10.2.0) and, unlike the other cases, Camunda 7
  (`camunda-engine-dmn` 7.24.0 with FEEL 1.19.3), for a column of 5 and of 200:

  | Cell | Praecepta | Drools | Camunda 7 |
  |---|---|---|---|
  | `100 in (> ?)` | holds for 5 | holds for 5 | holds for 5 |
  | `5 in [?..10]` | holds for 5 | holds for 5 | holds for neither |
  | `100 in (? > 5)` | holds for both | holds for neither | holds for both |

  So no two of them agree on all three. Camunda 8 was not run.
- **Pinned by**, for that open part,
  `ConformanceCasesTest.case_24_a_question_mark_in_a_range_after_in_is_the_value_the_cell_tests` and
  `case_24_a_question_mark_in_a_range_that_no_cell_tests_is_a_missing_requirement`.

## 25. Names a table read alone does not have
- **DMN 1.5.** A decision's logic reads the variables of its information requirements (7.3.4), typed by their
  `typeRef`. A decision table read on its own, outside a model, has no requirements to read a name from.
- **TCK.** It evaluates decisions within their models.
- **Praecepta.** A table's FEEL (a cell beyond the simple unary tests, an input expression, an output entry) may
  read a name that is not one of its columns. That name is an input of the engine, as is an input a simple cell
  compares with. It is bound by its own getter. With map-based inputs, it is read from text with the type
  `columnType(...)` declares, else that of the column or output whose entry reads it first
  (`DecisionTable.namedInputs`). In a decision graph it is the value of the requirement it names, of that
  requirement's type, as DMN 1.5 has it.
  - **What differs.** Alone, such an input is one simple value, so it has no components (`customer.age > 17`), it may be of
    another type than its input data (`age between 18 and 65` reads `age` as a boolean), and words that only the model knows
    to be names and keywords are one name (`vip or employee`). A column without a `typeRef` holds strings.
  - **Files.** `DmnReader.readModel` compares the two readings of each table whose decision requires input data only. Where
    the table cannot be read alone, or a name or a type differs and can change what the table gives, its decision needs its
    model (`DecisionModel.Decision.needsModel`, `DecisionModel.needsGraph`). The framework integrations and build plugins evaluate
    such a table through a graph of that one decision, and each other table of its file alone
    ([the rule](INTEGRATIONS.md#alone-or-through-a-graph)). Where that graph has an ERROR,
    as where the decision reads what it does not require, they evaluate the table alone, and say why.
  - **Alike in both.** A component that a column names by its path (`customer.age`) is given by that path. So is a property of
    a date, a time or a duration (`birth.year`, `customer.since.year`) in a table alone; in the model it is the property of
    the date given as `birth`. This difference alone does not make a table need its model.
  - **Read as text.** Nor does a simple value or a list that the table takes as text, where its FEEL reads no more than that:
    it gives the value in a string output or one of no type (`amount`, `if vip then amount else null`), makes a string of it
    (`string(amount)`) or tests it for null. The table then gives a number as it is written, `5.50`, where the model gives
    `5.5`, and compares that text in `string(amount) = "5.5"`. SUM, MIN and MAX need the numbers of an output of no type,
    which is text alone, so such a table needs its model.
  - **Input data without a type.** A table that needs its model reads a value given as text as the type it has in the table
    alone: `amount` in `amount * 2` of a number column is a number. Where its comparisons, arithmetic or paths do not work on
    that type (`customer.age > 17`, or `amount > 5` in a column of strings), the value stays a string. Its conditions and
    what its functions take do not count: `amount` in `if contains(amount, "-") then 0 else amount` of a number output is a
    number, and a WARNING (`NEVER_WORKS`) says that `contains` takes none. Where it does not work on a string either, the
    framework integrations report a WARNING (`NEEDS_MODEL`), as they do for any decision ([case
    17](#17-an-input-data-without-a-type)); it does in `task in ("a", "b")`, the input of a boolean column.
  - **Engines beside a graph.** Where a file is evaluated through its graph, the engine of each of its tables, which the
    frameworks give as a bean, still evaluates the table alone. Where it takes an input by another name or type than the
    model declares, as `customer` as one boolean for `customer.age > 17`, the integrations report a WARNING (`NEEDS_MODEL`) in
    the decision's report.
  - **Reported.** In a table evaluated alone, an input expression, a cell or an output entry of which a part is null whatever
    its inputs is a WARNING (`ALWAYS_NULL`): it reads a component of a simple value, or its arithmetic combines types FEEL
    does not. An input expression or an output entry is a WARNING (`NEVER_WORKS`) where a part of it never works on values of
    its types: a comparison of two types (`amount > 5` where `amount` is a string), a condition that is no boolean (`if
    amount then ...`), or a built-in function given a value, or a list of values, of a wrong type (`string length(age)`). In
    a graph, whose model declares the types, the graph's report has the latter of its decisions' FEEL. Of a cell, such a part
    is not reported, as `? = 5 or ? = "5"` has one by design; a cell that matches nothing is ([case
    24](#24-a-unary-test-that-does-not-name--and-gives-a-boolean)). Not found are, among others, words read as one name.
- **Other engines.** Camunda and Drools evaluate a decision table within its model only, so the case does not arise
  for them.
- **Pinned by** `ConformanceCasesTest.case_25_a_table_read_alone_reads_a_name_it_does_not_have_as_an_input`,
  `VariableCellsTest`, `AloneReadingTest`, and, for files, `AloneOrGraphTest` of the integration core.

## 26. A literal entry of another type than its column or output
- **DMN 1.5.** For outputs, 8.3.3 decides: "The ith outputEntry SHALL be consistent with the typeRef of the ith
  OutputClause", so a model whose output entry is a literal of another type than its output's is not valid. For input
  entries it says only that "the ith inputExpression must satisfy the ith inputEntry"; FEEL compares a number with a
  string as null (Table 53), so a cell `"10"` in a number column holds for no input, and whether a model with such a
  cell is valid is not said.
- **TCK.** No test has one.
- **Praecepta.** When it reads a table, Praecepta rejects an output entry or a default output that is a single
  literal of another type than its output (`"one"` in a number output), or a date and time literal that gives no
  value (`time("08:00:00+14:01")`): 8.3.3 makes the model invalid. An output of a list of numbers, say, takes no
  such literal either ([case 45](#45-an-output-entry-that-is-a-list-or-a-context)). It also rejects a cell that is a literal, a
  comparison with one or an interval between two (the simple unary tests the bitset index evaluates) of another
  type than its column's, and a cell whose interval starts after it ends. Such a cell can never hold, and the table
  is wrong where it can be shown to be; for input entries, that is Praecepta's choice. An entry that computes a
  value is FEEL (cases 13 and 28): null where its operands do not combine, with a WARNING. A cell that computes a
  value of another type than its column's (`upper case(kind)` in a number column) loads, and its rule is reported by a
  WARNING (`UNMATCHABLE_CELL`, [case 24](#24-a-unary-test-that-does-not-name--and-gives-a-boolean)).
- **Pinned by** `ConformanceCasesTest.case_26_a_literal_of_another_type_than_its_output_or_column_is_rejected`.

## 27. A default output that reads an input
- **DMN 1.5.** 10.3.2.10, step 2: "if a default output value d is specified, DTI=FEEL(d)", an expression; Table 46:
  "The default output value is one of the output values", a value.
- **TCK.** Its default outputs are literals.
- **Praecepta.** A default output is a literal, or a FEEL expression that reads no input (`-1`, `"N/" + "A"`). Its
  value is the same whatever the inputs, so Praecepta takes it when it reads the table. It rejects a default
  output that reads an input, which no output value list could hold.
- **Other engines.** Camunda and Drools evaluate a default output that reads an input (`x * 2` is 4 for `x` = 2), as
  10.3.2.10's `DTI=FEEL(d)` reads. Praecepta keeps its rejection, as Table 46 makes the default "one of the output
  values", which no input changes; a default output that reads no input (`2 * 2`) is taken.
- **Pinned by** `ConformanceCasesTest.case_27_a_default_output_that_reads_an_input_is_rejected`.

## 28. A value of another type than its output
- **DMN 1.5.** An output clause of a table with several outputs may declare a `typeRef`; that of a table with one
  output "SHALL NOT specify a typeRef" (Table 34), its decision's variable typing the table's value. 8.3.3 requires
  that "The ith outputEntry SHALL be consistent with the typeRef of the ith OutputClause", so an entry whose type shows
  it gives a value of another type makes the model invalid. 10.3.2.9.4 binds a value to a declared type where a
  decision's value is bound to its variable; what a value known only when the entry is evaluated (of a name of no
  declared type, say) becomes when it is not of its output's type is not said.
- **TCK.** Its output entries give values of their output's type.
- **Praecepta.** An output entry's value is bound to its output's type as 10.3.2.9.4 binds a decision's: as it is
  where it conforms, a date to a date and time at UTC midnight, a list of one to its element, and null otherwise.
  8.3.3 makes invalid an entry whose type shows that its value is not of its output's type. Praecepta does not
  reject it, as it does a literal entry of another type (case 26): it reports a WARNING (`ALWAYS_NULL`) when the
  table is built, and evaluates the entry to null. It reads a single output clause's `typeRef` where one is given,
  though Table 34 says the clause has none. A string output takes any value as its text: unquoted numbers and
  dates become their text.

## 29. A position, length or scale that is not a whole number
- **DMN 1.5.** `substring`, `sublist`, `insert before`, `remove` and `list replace` take positions and lengths, and
  `decimal`, `floor`, `ceiling` and the `round` functions a scale, each a number (10.3.4); what one that is not whole
  means is not said.
- **TCK.** `substring("foobar",3,3.8)` is `"oba"` (`1103-feel-substring-function`), `decimal(1/3, 2.5)` is `0.33`
  (`1100-feel-decimal-function`), and `list replace([1,2,3], 2.5, 4)` and `list replace([1,2,3], -1.5, 4)` are
  `[1, 4, 3]` and `[1, 2, 4]` (`1155-list-replace-function`): the number's whole part.
- **Praecepta.** Every position, length and scale is its number's whole part, toward zero, as the TCK has them.

## 30. The regular expressions of `matches`, `replace` and `split`
- **DMN 1.5.** `matches` and `replace` are XQuery 1.0 and XPath 2.0 Functions and Operators' `fn:matches` and
  `fn:replace` (7.6), and `split` splits by a pattern of the same kind (10.3.4.3), whose regular expressions are XML
  Schema's with XPath's additions, and its flags `s`, `m`, `i`, `x` and `q`.
- **TCK.** `1109-feel-replace-function`, `1111-feel-matches-function` and `0067-feel-split-function` test flags,
  back-references, block escapes (`\p{IsBasicLatin}`), whitespace with `x`, and the patterns that are errors: an
  unknown flag, a back-reference to a group the pattern does not have, a pattern that matches the empty string in
  `replace`.
- **Praecepta.** Java's regular expressions read the pattern. First Praecepta writes XML Schema's character class
  subtraction (`[a-z-[aeiou]]`) as Java's intersection and its block escapes (`\p{IsBasicLatin}`) as Java's
  (`\p{InBasicLatin}`); with `x`, it removes the whitespace outside character classes, as XPath has it. Praecepta
  follows every case the TCK has. It reads a pattern that XML Schema does not allow but Java does, such as a
  possessive quantifier (`a*+`) or an inline flag (`(?i)`), as Java reads it, and does not reject it. Matching
  counts against the evaluation's steps (case 23). So a pattern that backtracks without end, such as `(.*a){12}!x`,
  gives null with an error. So does a match that Java's regular expressions would make by recursing deeper than the
  thread's stack, as they do for an alternation repeated over a long text (`(a|b)*` over a hundred thousand
  characters).

## 31. `string()` of a list, a context, a range or a function
- **DMN 1.5.** `string(from)` converts "from" to a string (Table 72), and its examples are a number and a string;
  FEEL's other values are written by their literals elsewhere, but what `string()` gives for a list, a context, a range
  or a function is not said.
- **TCK.** Its cases convert simple values: numbers, strings, dates, times, date-times and durations.
- **Praecepta.** `string()` writes:
  - a simple value as its text (`1.5`, `2025-01-31T08:30:00@Europe/Paris`, `P1DT2H`), and a string as it is;
  - a list as `[1, "a", null]` and a context as `{a: 1}`, with the strings in them quoted, and each element as it
    would be written on its own;
  - a range as FEEL writes it (`[1..10)`);
  - a built-in function by its name.

  `string(null)` is null.
- **Other engines.** Camunda agrees on a list (`[1, "a", null]`), a range (`[1..10)`) and a function defined in FEEL
  (`function(x)`), and writes a context without spaces (`{a:1, b:"x"}`); it gives null for a built-in function.
  Drools writes `[ 1, a, null ]`, `{ a : 1, b : x }` and `[ 1 .. 10 )`, without quotes, and a built-in function by its
  Java class.
- **Pinned by** `ConformanceCasesTest.case_31_string_of_a_list_a_context_a_range_and_a_function`.

## 32. The zone of `now()` and the day of `today()`
- **DMN 1.5.** `now()` is "the current date and time" and `today()` "the current date" (10.3.4.11), whose zone is not
  said.
- **TCK.** `1148-feel-now-function` and `1149-feel-today-function` check their types alone.
- **Praecepta.** `now()` is the date and time in the JVM's default zone, with its zone id, to the millisecond;
  `today()` is the date there. Each invocation reads the clock, so two in one expression may differ.
- **Other engines.** All three agree on the zone: the JVM's default zone, with its zone id. Camunda and Drools give
  `now()` to the nanosecond, Praecepta to the millisecond.
- **Pinned by** `ConformanceCasesTest.case_32_now_and_today_are_in_the_default_zone`.

## 33. Real numbers the TCK states to some digits
- **DMN 1.5.** A number is a decimal128 (10.3.2.3.1): 34 significant digits. `exp`, `log`, `sqrt` and `stddev` give
  real numbers that no decimal holds exactly, so FEEL's value is the real number rounded to 34 digits.
- **TCK.** It writes such results to fewer digits, cut or rounded from a double's 15 or so: `exp(4)` is `54.59815003`
  (`0052-feel-exp-function`), the sample standard deviation of `[2, 4, 7, 5]` is `2.0816659994661`
  (`0063-feel-stddev-function`), `5 ** 2.55` is `60.58617166606` (`0100-arithmetic`). Two values of
  `0008-LX-arithmetic`, the monthly payment of a loan, are off in their last digits: for a principal of 30,000 at 4.75 %
  over 60 months it states `562.707359373292`, where the payment is `562.7073593732659271562143285576...` (and a double
  gives `562.7073593732719`).
- **Praecepta.** FEEL's values have their 34 digits. `praecepta-tck` takes a number the kit writes to at least 8
  significant digits as the real number it states: a result of more decimals passes when it is less than one unit
  of the kit's last digit away from it. `praecepta-tck` compares a number of fewer digits, such as `0.33`, exactly.
  The two payments of `0008-LX-arithmetic` that the kit states wrongly fail. So do the seven payments of the same
  formula that a business knowledge model computes, which the kit states to about 15 digits, several of them off in
  their last digits
  (`0009-invocation-arithmetic`, `0003-iteration`, `0004-lending`, `0005-literal-invocation`,
  `0014-loan-comparison`).
- **Other engines.** Drools agrees: `exp(4)`, `stddev([2, 4, 7, 5])`, `5 ** 2.55` and `sqrt(2)` have 34 digits.
  Camunda gives a double's 17 (`54.598150033144236`). All three give the loan payment to 34 digits,
  `562.7073593732659271562143285576524`, which differs from the TCK's `562.707359373292` in its last digits.
- **Pinned by** `ConformanceCasesTest.case_33_real_numbers_have_34_digits`, and the TCK run.
- **Upstream.** A correction of the TCK's expected values is proposed in
  [dmn-tck/tck#763](https://github.com/dmn-tck/tck/issues/763).

## 34. A boxed condition that is not a boolean
- **DMN 1.5.** A boxed conditional, filter and iterator (10.2.7 to 10.2.9) are FEEL's `if`, filter, `some` and `every`
  in boxes. In FEEL text, `if` gives its `else` value for a condition that is not true, so `if "abc" then 1 else 2` is
  `2`, and a filter or quantifier counts only `true`.
- **TCK.** The boxed forms are stricter: a conditional whose `if` is `"abc"`, a filter whose `match` is a string for
  some element, and `some` or `every` whose `satisfies` is a string for some element are null, with an error
  (`1150-boxed-conditional` to `1154-boxed-every`), even where another element satisfies `some`. It has no boxed
  condition that is null.
- **Praecepta.** A boxed condition that is neither a boolean nor null makes its construct null, with an error. A
  null condition is not true and gives no error, as in FEEL. A boxed filter's `match` that is a number is not a
  boolean either: the filter is null, with an error, where a filter in FEEL text selects the element at that
  position (case 21). The forms in FEEL text keep FEEL's semantics.

## 35. A business knowledge model that invokes itself
- **DMN 1.5.** A business knowledge model reads its parameters and the business knowledge models its knowledge
  requirements name (6.3.10, 7.3.4); it does not say whether one may name itself, or whether such requirements may form
  a cycle, as decisions' information requirements may not.
- **TCK.** It has no such model.
- **Praecepta.** A business knowledge model's own name is in scope in its logic, as an entry's is in a context it
  defines a function in (10.3.2.6), so it may invoke itself. Praecepta does not report business knowledge models
  that require one another in a cycle. Each is a function made once, so a cycle only recurses when invoked. An
  invocation that never ends is null, with an error, beyond the evaluation's limits (case 23).
- **Other engines.** Drools agrees: a business knowledge model `fact` whose logic invokes `fact` gives `fact(5)` = 120,
  with or without requiring itself. Camunda gives null, as the model's own name is not in its scope, and rejects a
  model whose business knowledge model requires itself. One that recurses without end is null in all three
  (Drools and Praecepta with an error).
- **Pinned by** `ConformanceCasesTest.case_35_a_business_knowledge_model_may_invoke_itself`.

## 36. A decision service nothing invokes, and a decision without logic nothing requires
- **DMN 1.5.** A decision service (6.3.9) is an invocable that encapsulates decisions; a decision's logic is optional
  (6.3.7), as for a decision a person makes.
- **TCK.** `0087-chapter-11-example` has two decision services that nothing invokes, and a decision without logic
  that no decision requires; its decision tables are evaluated from the test cases' input data alone.
  `0088-no-decision-logic` gives the value of a decision without logic that others require.
- **Praecepta.** Praecepta reads every decision service, whether anything invokes it or not, and evaluates it when
  invoked (case 37). It reads every decision without logic (`DecisionLogic.NoLogic`). The graph evaluates neither
  such a decision nor a decision that requires it, and reports neither: the model is valid, and the value is a
  person's to give. A decision service that takes such a decision as an input decision is given that value as an
  argument, as `0088-no-decision-logic` has it.

## 37. What a decision service evaluates, and in what order it takes its arguments
- **DMN 1.5.** A decision service (6.3.9) has output decisions, encapsulated decisions, input decisions and input
  data; invoked, it evaluates its output decisions from its inputs, and its value is its one output decision's, or a
  context of them.
- **TCK.** `0085-decision-services` invokes services positionally with their input data first, then their input
  decisions, whatever order the service lists them in (`decisionService_011("A", "B", "C", "D")`), and by parameter name;
  an input decision is not evaluated, its argument taking its place ("I never get invoked"), and invoking a service
  leaves the model's own decisions and input data as they are. An argument of another type than its parameter's makes
  the invocation null, with an error (`decision_007_1`).
- **Praecepta.** As the TCK has it. A service evaluates its output decisions and every decision they require,
  directly or not, except its input decisions. It does so whether it lists those decisions as encapsulated or not:
  it evaluates one it does not list as it would an encapsulated decision. One of those that requires input data the
  service does not take could only read null. Praecepta reports it (`MISSING_REQUIREMENT`), and evaluates neither
  the service nor what invokes it. Arguments are bound to their parameters' types as a function's are
  (10.3.2.9.4), and the service's value to the output type of the function type its variable declares, if any.
- **Over imports.** DMN 1.5 (6.3.3) says how an importing model names the elements of the model it imports, not how it
  names their parameters. Praecepta names a service's parameters and its outputs as the service's own model names them,
  whatever name the import has: `Lib.Twice(x: 3)`, `Lib.Multi(3, 1).twice`, and the same names in
  `DecisionGraph.evaluateService`. Where the service takes or gives an element that its own model imports, the name is
  the one that model reads it by (`modelA.DecisionA`), as the TCK's `0085-decision-services` (test 016) names its
  result. Drools gives the same values, but names such an output without the prefix (`DecisionA`).
- **Pinned by** `ConformanceCasesTest.case_37_an_imported_service_keeps_its_own_models_names`, `ImportedServicesTest`.

## 38. Invoking a function nothing names
- **DMN 1.5.** A decision reads only what its requirements provide (7.3.4), and invoking what is not a function is
  an error, whose value is null (10.3.2.16); it does not say whether invoking a name nothing provides makes the
  model invalid or the decision null.
- **TCK.** `1131-feel-function-invocation` has `non_existing_function()` be null, with an error, as it has `null()`
  and `"abs"(-1)`.
- **Praecepta.** As the TCK has it. An invocation of a name that no requirement, and no element of the model,
  provides is null, with an error. The graph reports the decision as always null (`ALWAYS_NULL`, a WARNING), so
  `failOn(Severity.WARNING)` rejects it; it is not a missing requirement, and blocks nothing. An invocation of an
  element of the model that the decision does not require, such as a business knowledge model it forgot, is a
  missing requirement (`MISSING_REQUIREMENT`, an ERROR), so a model's slip is not taken for a null.

## 39. A built-in function as a value, of a function type
- **DMN 1.5.** A function conforms to a function type whose parameters conform to its own and whose result its own
  result conforms to (10.3.2.9.1); built-in functions are named in every scope (10.3.4), but their types are not
  given, and some give values of several types (`abs` of a number is a number, of a duration a duration).
- **TCK.** `0092-feel-lambda` passes `abs` and `sqrt` to a business knowledge model whose parameter is a
  `function<number> -> number`, and expects `abs` to be invoked through it (`decision_014_1`); a built-in passed
  where it does not fit, `sqrt` for a function of two parameters, is null with an error (`decision_016_1`).
- **Praecepta.** In a graph, a name of a decision or business knowledge model that no requirement provides, but a
  built-in function does, is that function as a value. A table read alone reads every unknown name as an input, so
  there it is not (a column may be named `date` or `count`). A built-in's type gives its result as `Any` where it
  depends on its arguments, and `Any` conforms to no other type. So `abs` is not of the type
  `function<number> -> number`: `abs instance of function<number> -> number` is false. Bound to that type, as an
  argument or a declared value, `abs` is taken where its parameters fit. Each of its results is then bound to
  `number` as a value of a declared type is (10.3.2.9.4): a duration, which is not one, is null with an error. So
  binding follows the TCK, and `instance of` answers by the type the function has.

## 40. Logic that declares another type than its decision
- **DMN 1.5.** 7.3.1: an expression "references an optional typeRef", and "If an instance of Expression that defines
  the output of a Decision element includes a typeRef, the referenced type SHALL be the same as the type of the
  containing Decision element". That holds for any expression that is a decision's logic: a literal expression, a
  decision table or an invocation (7.3: "DMN defines three concrete kinds of Expression"), and a context, a function
  definition, a list, a relation, a conditional, a filter or an iterator (`for`, `some`, `every`), each of which
  "inherits all the attributes and model associations from Expression" (10.5). It does not say so of the parts of a
  boxed expression, or of a business knowledge model's logic. The decision's value is bound to the type its variable
  declares (10.3.2.9.4). A decision table's single output is typed by its decision, not by its own clause: 8.3.2,
  Table 34, "The OutputClause of a single output decision table SHALL NOT specify a typeRef".
- **TCK.** None of its models has a decision whose logic declares another type than the decision; a test of
  `praecepta-tck` checks it.
- **Praecepta.** Where both the decision's variable and its logic declare a `typeRef` and they are not the same type,
  the graph reports it as an ERROR (`CONFLICTING_TYPE_REF`), as it does the other "SHALL" of the decision
  requirements graph it checks (a cycle, `DECISION_CYCLE`, 6.3.7; a missing requirement, `MISSING_REQUIREMENT`, 7.3.4;
  a default output a complete table never gives, `UNREACHABLE_DEFAULT_OUTPUT`, 10.3.2.10), and as it reports, by
  its own choice where DMN 1.5 leaves the case open, a value of another type than a column (`TYPE_MISMATCH`,
  [case 13](#13-a-value-of-another-type-than-the-decision-table-input-it-feeds)). The detail names the decision, the expression and both types:
  `decision 'Greeting' declares the type 'string', but its literal expression declares 'number'; ...`. Two `typeRef`s
  are the same type when they name the same type once the reader resolves their item definitions, as it types the
  decision: an item definition `tNumber` of base type `number` is a `number`, and its allowed values do not count. A
  `typeRef` that names no type of the model is not the same type as another. The decision is evaluated all the same,
  its value bound to its variable's type; a graph built with `failOn(Severity.ERROR)`, and every build plugin and
  framework integration at `failOn = ERROR`, rejects the model. A decision table's conflict is in the table's own
  report, as its other issues are: the engine's `validationReport()` for a table read alone (`DmnReader.read` and
  `readAll`, and the tables of a file the build plugins and framework integrations evaluate one by one, without a
  graph), the graph's `validationReport(decision)` in a graph. Where the variable declares no type, the logic's own
  `typeRef` is the decision's type. A decision table's single output, where it declares no type, is of the
  decision's type too, not of the table's `typeRef`, which won there until #213. A value bound to a context type
  conforms as 10.3.2.9.2 has it: `{a: 1}` bound to `context<a: number, b: string>` is null, with an `ALWAYS_NULL`
  WARNING, and a context with components beyond the type's keeps them. A single output's clause that specifies a
  `typeRef` anyway, against Table 34, is not reported: Praecepta reads it as that output's type, as it reads an output
  clause's `typeRef` in a table of several outputs; where the clause specifies none, the output takes the decision's
  type, else the `decisionTable` element's. The table's value is then bound to the decision's type, as any
  decision's is. `TypeRefConflictsTest` pins all of this, and `DecisionsTest` the integrations' loading.

## 41. A name that starts with a keyword or a built-in function's name
- **DMN 1.5.** The keyword half is decided. 10.3.1.4: "A name start (grammar rule 26) SHALL NOT be a literal terminal
  symbol", and "A name part (grammar rule 27) MAY be a literal terminal symbol" (grammar rules 25 and 26 define a
  name and its start): `for x` and `if only` are not valid names, `date of birth` is. 10.3.1.4 also says that "list",
  "context" and "range" "are not considered literal terminal symbols". The built-in function half is open: nothing
  says how the text reads where a name in scope and a built-in function's name both start at the same word (`date`
  and `date and time(...)`), and `not`, `date`, `time` and `duration` are both literal terminal symbols (grammar
  rules 17 and 60) and built-in functions' names (10.3.4).
- **TCK.** No model has a name that starts with a keyword. The only name a model gives that is also a built-in
  function's is a context entry `max` in `0076-feel-external-java`, which holds a function in Java and is called by that name.
- **Praecepta.** A decision graph reports a name of its model that starts with a keyword as an ERROR
  (`INVALID_NAME`), quoting 10.3.1.4, as it reports the other "SHALL"s of a model: of an input data, a decision, a
  business knowledge model, an item definition component or a context entry. The keywords are the words of FEEL's
  grammar (`if`, `then`, `else`, `for`, `in`, `return`, `some`, `every`, `satisfies`, `and`, `or`, `between`,
  `instance`, `of`, `function`, `external`, `true`, `false`, `null`), but `not`, `date`, `time` and `duration`,
  which are built-in functions' names too, so a name in scope may be one. The model is still evaluated: the longest
  name the text holds wins, as for names in scope ([case 22](#22-a-name-in-no-scope)), so where `for x` is in scope,
  `for x + 1` reads it, and `for x in [1] return x` is a syntax error. A keyword alone (`true`, `null`) is always the
  keyword, even where a name `true` is in scope. A built-in function's name, where it is invoked, wins over a shorter
  name in scope at the same word: with `date` in scope, `date and time("2020-01-01T10:00:00")` is the function's value.
  A name in scope as long as the function's wins over it: with `date and time` in scope, the same text invokes that
  name's value.
- **Other engines.** Not compared.
- **Pinned by** `ConformanceCasesTest.case_41_a_name_that_starts_with_a_keyword_or_a_built_in_function`, and
  `KeywordNamesTest` for the report.

## 42. A string as a context type's key, and a parameter of no known type
- **DMN 1.5.** Grammar rule 52 writes a context type's keys as names (`context<a: number>`), where a context's own
  keys may be names or strings (rule 59). Table 61 makes `e instance of T` null where `T` is no type FEEL or the model
  has; it does not say what a function definition whose parameter declares such a type is.
- **TCK.** Its context types have names as keys, and its parameters' types are FEEL's or the model's.
- **Praecepta.** A context type's key may be a string, as a context's may (`{"a b": 1} instance of context<"a b": number>`
  is true). A function definition with a parameter of a type neither FEEL nor the model has is null, with an error,
  as `instance of` that type is, whichever of its parameters declares it.
- **Other engines.** Not compared.
- **Pinned by** `ConformanceCasesTest.case_42_a_context_type_s_string_key_and_a_parameter_of_no_known_type`.

## 43. An input whose expression is empty
- **DMN 1.5.** Its XML Schema requires an input clause to have an `inputExpression`, whose `text` is optional. What an
  input whose expression has no text reads is not said.
- **TCK.** No model has one.
- **Praecepta.** Such a model is not complete DMN, but Camunda Modeler writes it, and names what the input reads in an
  attribute of its own, `camunda:inputVariable` (namespace `http://camunda.org/schema/1.0/dmn`). Praecepta reads the
  variable that attribute names; where there is none, the input's `label`. Both are extensions, not DMN. An input
  expression that has text is always the one read, and an input that nothing names is rejected by its position
  (`input 2 has no input expression`). A variable whose name is not one FEEL reads, such as `my-var`, which FEEL reads as
  a subtraction, is rejected with a message that quotes it, unless the model has an input data or a decision of that name.
  Two inputs may name one variable ([case 46](#46-two-inputs-that-read-the-same-value)). A variable is always a name,
  whatever keywords it holds; a label is read as an input expression is ([case 50](#50-a-name-or-an-expression-in-a-table)).
- **Other engines.** Camunda 7 tests the variable `camunda:inputVariable` names, whatever its name, and ignores the label:
  with the variable `state` and the label `Case Label`, a value given as `state` matches, and one given as `Case Label`
  does not.
- **Pinned by** `ConformanceCasesTest.case_43_an_empty_input_expression_reads_camundas_input_variable`, and
  `DmnReaderBehaviourTest`.

## 44. Type names without their parameters
- **DMN 1.5.** FEEL's types are `list<T>`, `context<k: T, ...>` and `function<T, ...> -> R` (10.3.2.9). A `typeRef` of a
  variable, a parameter or a component that says `list`, `context` or `function` alone names a kind of value and not what
  it holds; what that means is not said. Within FEEL, such a name is no type: Table 61 has `123 instance of list` null.
- **TCK.** No model has such a `typeRef`; `Any` is the only name of them it uses.
- **Praecepta.** A `typeRef` may be `context`, `list` or `function`, as it may be `Any`, with or without a namespace
  prefix (`feel:context`), in FEEL's own spelling alone; an item definition of the same name wins. `list` is a list of
  any values. `context` is a context of any entries: a value of it keeps every entry it has, and what is no context is
  handled as for any other type. An input given as something else throws `InvalidInputException`
  ([case 16](#16-input-data-whose-values-are-not-of-its-type-or-allowed-values)); a decision's value is bound to it
  (10.3.2.9.4), so another value is null, with an error, and a WARNING (`ALWAYS_NULL`) where its type shows it.
  `function` is any function, alike. An entry of a boxed context, like any other part of a boxed expression, is bound to
  such a type too: another value is null, with an error. Any other spelling (`Context`, `any`) is a name of no type, and the model is rejected.
  In FEEL itself, `x instance of context` stays null, as Table 61 has it. A table's input or output clause may be of none
  of them but where [case 45](#45-an-output-entry-that-is-a-list-or-a-context) says so.
- **Other engines.** Drools reads all of them, and checks a value against none: a decision of type `context` may give 5.
- **Pinned by** `ConformanceCasesTest.case_44_a_context_of_no_declared_entries_is_checked_to_be_one`, and `OpenTypesTest`.

## 45. An output entry that is a list or a context
- **DMN 1.5.** An output entry is an expression, and the table's value is its value (10.3.2.10, step 3c), whatever its
  type; 8.3.3 requires it to be consistent with its output clause's `typeRef`. Under a hit policy with one result, that
  value is the decision's, bound to its variable's type (10.3.2.9.4): as it is where it conforms, a single value to a
  list as a list of one, and null otherwise. What a literal of another type among entries that are lists is, and what an
  entry of a table of several outputs becomes when it is a single value and its component a list, is not said.
- **TCK.** `0109-ruleOrder-hitpolicy` binds a default to a list ([case 14](#14-the-default-output-of-a-table-with-several-results)).
  No single-hit table of it has an output entry that is a list, or a list for a default.
- **Praecepta.** In a model, an output holds lists, contexts or functions where its clause declares such a type, or, for
  one that declares none, where the decision's variable does and the hit policy gives one result, or the variable's
  component of the output's name. Each entry's value, and the default's, is then bound to that type as 10.3.2.9.4 binds a
  decision's: `["a", "b"]` is that list, `"a"` a list of one, and a value that does not conform is null, with an error,
  and a WARNING (`ALWAYS_NULL`) where its type shows it. An entry may be the name of an input that holds a list. Output
  values beside such an output are those of the list's elements, and a default must be among them element by element.
  - A single literal that is not of the type of the list's elements is rejected when the table is read (`"one"` for a
    list of numbers), as for an output of that type ([case 26](#26-a-literal-entry-of-another-type-than-its-column-or-output)).
    An element of a list of strings may be written as another literal, and is its text as written, as for a string output
    ([case 28](#28-a-value-of-another-type-than-its-output)): `10.50` is `["10.50"]`.
  - A default whose value does not conform is null, and is an error each time the table gives it.
  - Under COLLECT, RULE ORDER and OUTPUT ORDER, a decision of a list takes one element from each matching rule, so its
    output is of the elements' type, as before; an output clause of a list makes each of them a list.
  - Lists are not ranked or combined: a PRIORITY or OUTPUT ORDER table with output values, and SUM, MIN or MAX, reject
    an output of such a type. An output that declares no type may give values of several. MIN and MAX of values that
    FEEL does not order, such as `false` and `[{a: 1}]` or `1` and `"a"`, are null, with the error of FEEL's `min` and `max`, which
    they are (8.2.11, 10.3.2.10) and whose domain is a "list of comparable items" (10.3.4.4).
  - A table read alone holds single values only, and rejects an output clause of such a type, as the framework
    integrations and build plugins would if they read it alone: they evaluate the file through its graph instead.
- **Other engines.** Drools and Camunda 7 give the entry's list. Drools gives a default of a single value as a list of
  one, and keeps a literal of another type than the list's elements (`["one"]` for a list of numbers).
- **Pinned by** `ConformanceCasesTest.case_45_an_output_entry_that_is_a_list_is_that_list` and
  `case_45_min_and_max_of_values_that_feel_does_not_order_are_null`, and `ListOutputsTest`.

## 46. Two inputs that read the same value
- **DMN 1.5.** Nothing says that the input expressions of a table must differ: a rule matches when every one of its
  input entries holds for its own input (10.3.2.10), so two inputs of one expression each test its value.
- **TCK.** No table has two inputs of the same expression.
- **Praecepta.** Each input tests the value, whether an input expression or `camunda:inputVariable`
  ([case 43](#43-an-input-whose-expression-is-empty)) names what it reads. A column is known by what it reads, so a later
  input of the same expression is read as that expression in parentheses, which has the same value: `x`, then `(x)`. That is
  its name in `DecisionTable.inputs()`, in messages and in a file `DmnWriter` writes. The caller gives the value once, as
  `x`, and a generated input class has one component for it. As for any input that is an expression, the static analysis
  does not look for overlaps and gaps in the rules that test the second one. Inputs that declare two types for the one
  value are rejected when the table is read; one that declares none has the type the other declares.
- **Other engines.** Camunda 7 tests both inputs, given two of one expression or two of one `camunda:inputVariable`. It
  also takes two of different types, and converts the variable to each.
- **Pinned by** `ConformanceCasesTest.case_46_two_columns_of_one_input_each_test_it`, and `DmnReaderBehaviourTest`.

## 47. Equal outputs under ANY
- **DMN 1.5.** Under ANY, rules may overlap where "all of the matching rules show equal output entries for each output"
  (8.2.10). Whether entries are equal as they are written or as the values they give, and what two values that FEEL's `=`
  does not compare are (Table 53 has `"10" = 10` null), is not said.
- **TCK.** Its ANY tables give values of one simple type.
- **Praecepta.** It compares values. An output of a simple type has one text for each value, a number whatever its scale.
  An output that is a list, a context or of no one type
  ([cases 13](#13-a-value-of-another-type-than-the-decision-table-input-it-feeds) and
  [45](#45-an-output-entry-that-is-a-list-or-a-context)) is compared as FEEL's `=` compares values: `[1.0]` and `[1]` are equal,
  as are `{a: 1, b: 2}` and `{b: 2, a: 1}`; the string `"10"` and the number 10 are not, nor any two values for which `=` is
  null. Two entries written alike are equal whatever they give, a function included. The static analysis reports
  `CONFLICTING_OUTPUTS` in the same way for entries that read no input, and compares others as they are written.
- **Other engines.** Camunda 7 compares values too: it takes `[1.0]` with `[1]` and the two contexts, and rejects `"10"`
  with 10. Drools rejects `[1.0]` with `[1]`.
- **Pinned by** `ConformanceCasesTest.case_47_any_compares_values_as_feel_does`, and `ListOutputsTest`.

## 48. An argument that a Java function does not take
- **DMN 1.5.** 10.3.2.13.3 decides it: arguments and results are converted by Table 47 (10.3.2.12) where that is possible,
  and "When a conversion is not possible, null is substituted". The function is called with null in the argument's place.
  The section does not say what happens where Java has no null for the parameter's type, nor what a list is whose
  elements do not all convert. Table 47 maps a number to `BigDecimal` alone, and names no `int`, no array and no `Object`.
- **TCK.** `0076-feel-external-java` calls functions that take `double`, `float`, `long`, `int`, `short`, `byte`, `char`,
  `String` and `Object[]`. Its `literal_007_a` passes the string `"abc"` to `String.valueOf(char)` and expects an error, which is null.
- **Praecepta.** It follows 10.3.2.13.3: null is passed, and an error names the function, the parameter and the value. So a
  check such as `isBlocked(null)` runs, and a listed function must not take null for a harmless value
  ([guide](GUIDE.md#java-functions-a-model-calls)). What is Praecepta's own choice:
  - **A parameter of a primitive type** has no null, so the function is not called, and the invocation is null, with an
    error. That holds for null itself too.
  - **A list, a context or an array** of which one element does not convert is null as a whole, as an argument and as a
    result. 10.3.2.13.3 speaks of argument values and result values, not of their elements, and a null among the elements
    would look like one the model wrote.
  - **What converts to the types Table 47 does not name.** A number becomes a `byte`, `short`, `int`, `long` or
    `BigInteger` only if it is whole and in range (`1.5` and `3000000000` are no `int`), and a `float` or `double` as the
    nearest one. A string of one character becomes a `char`. A list becomes an array, and a single value an array of one.
    An `Object` is of the class that Table 47 has for the value.
  - **At a limit of the evaluation** ([case 23](#23-limits-of-one-evaluation)), the function is not called.

  An argument that does not conform to the type that the function's definition declares for the parameter is another
  matter: the invocation is null and no function is called (10.3.2.13.2), as for a function in FEEL.
- **Other engines.** Not compared.
- **Pinned by** `ConformanceCasesTest.case_48_null_takes_the_place_of_an_argument_that_does_not_convert`, and
  `ExternalInvocationTest`.

## 49. A date, a time or a duration for a Java function
- **DMN 1.5.** Table 47 (10.3.2.12) maps a date, a time and a date and time to
  `javax.xml.datatype.XMLGregorianCalendar`, and a duration of either kind to `javax.xml.datatype.Duration`. 10.3.2.3.6
  lets a date and time in a time zone be converted to its form with an offset. What becomes of a value that only FEEL or
  only the Java class has is not said, but for 10.3.2.13.3's rule that what does not convert is null
  ([case 48](#48-an-argument-that-a-java-function-does-not-take)).
- **TCK.** `0076-feel-external-java` passes only numbers and strings.
- **Praecepta.** Each field is the same on both sides, so a value without an offset stays without one. A value without an
  exact counterpart does not convert, and nothing is cut.
  - **To Java.** A date and time in a named zone has the offset of that zone at that moment, and loses the zone's name. Not
    converted: a time in a zone whose offset changes, as it has no offset without a date; an offset with seconds or beyond
    14 hours, as some zones once had; and the year 0, which XML Schema 1.0 does not have.
  - **To FEEL.** A calendar converts if exactly the fields of a date, of a time or of both are set. Not converted: a part
    of a date, such as a year or a month and a day; a date with an offset, which FEEL's dates do not have (10.3.2.3.5); a
    second of 60; decimals of a second beyond the ninth, but for zeros; the year 0, and years beyond those of FEEL. The
    JDK reads `24:00:00` as the start of the next day, as FEEL does
    ([case 19](#19-hour-24-in-a-time-and-a-date-and-time)).
  - **Durations.** FEEL has two kinds, with years and months or with days to seconds (10.3.2.3.7, 10.3.2.3.8). A Java
    duration with fields of both kinds set does not convert, also where those of one are 0: which kind it is would then
    depend on its value. `DatatypeFactory.newDuration(long)` makes such durations. Nor does one beyond 9223372036854775807
    seconds, or as many months, either way.
  - **Other classes**, such as those of `java.time`, are not in Table 47 and do not convert.
- **Other engines.** Not compared.
- **Pinned by** `ConformanceCasesTest.case_49_a_date_time_or_duration_converts_exactly_or_not_at_all`, and
  `ExternalTemporalsTest`.

## 50. A name or an expression in a table
- **DMN 1.5.** A name may hold keywords (10.3.1.2), and names are resolved by scope, the longest in scope first
  (10.3.2.11 and 10.3.1.4). So `a or b` is a disjunction where `a` and `b` are in scope, and a name where `a or b` is. In
  scope are what the decision requires (7.3.4) and what the boxed expression around binds. What such text is in a table
  whose file declares none of its names is not said.
- **TCK.** The only input expressions or cells of it that hold one of these keywords are names in scope, such as
  `Another Date and Time` (`0036-dt-variable-input`).
- **Praecepta.** Words with `and`, `or`, `in` or `between` among them, such as `customer.vip or customer.employee`, in a
  table's input expression, or where a cell names an input:
  - They are a name where something in scope has that whole name (`days in weekend`): an element the decision requires, or
    what the boxed expression or business knowledge model around the table binds. An element of that name that the decision
    does not require is not in scope, and nor is the decision itself: a decision named `a or b` that requires `a` and `b`
    may read `a or b`. So may an entry `a or b` of a context, boxed or in FEEL, whose value may not reference its own key
    (10.3.2.6). Only a function defined in the value may, to invoke itself.
  - They are a name where the declared type of their first name has a component of it: `period.days in weekend`, which a
    literal expression reads as `(period.days) in weekend`. The variable of a boxed iterator, and a filter's `item`, have
    the type of the elements of what they run over, as its `typeRef` or the types of what it reads give it. The iterator's
    `<in>` has a `typeRef` for it (Table 91), which comes first; in a filter, it is on the expression within. A list that a
    function or a conditional gives, such as `reverse(periods)`, needs one. A component
    that no type declares is not known to be there, so the text is then the expression: one of a value without a type, and
    also one that only the logic of a decision or of a context entry gives, as an output of a table with several does.
  - Else they are an expression, as in a literal expression, where the first name FEEL reads in them is declared: by an
    input data or a decision of the file, required or not, by an element the decision requires of a model the file
    imports, or by what is around the table. Where FEEL cannot read them (`customer.age between 18`, or `customer.check in`
    of a `customer` without a type), they are rejected, as they are in a literal expression.
  - In a table read alone (`DmnReader.read` and `readAll`), which knows no model, they are always the name of one input. A
    table that reads them as an expression in its model needs its model
    ([case 25](#25-names-a-table-read-alone-does-not-have)).
  - They are a name where the file does not declare the first name, as in files of Camunda Modeler without input data.
    The columns of a table from Excel, CSV or code are always names.
  - A column that is such an expression is known by it in parentheses, `(customer.vip or customer.employee)`, which has the
    same value: in `DecisionTable.inputs()`, in messages and in a file `DmnWriter` writes, as in
    [case 46](#46-two-inputs-that-read-the-same-value). A cell is kept alike.
  - A cell that compares with such words, `= customer.vip or customer.employee`, is not FEEL, and is rejected.
- **Other engines.** Camunda 7 and Drools read `customer.vip or customer.employee` and `customer.age between 18 and 65` as
  these expressions, in an input expression and in a cell. Drools also reads `days in weekend` and
  `period.days in weekend` as names where an input data, or a component of its type, is so named, and the latter as an
  expression where its type declares nothing. Camunda 7, which reads no declarations, always reads an expression.
- **Pinned by** `ConformanceCasesTest.case_50_an_input_expression_that_holds_a_keyword`, and
  `InputExpressionKeywordsTest`.

## Known deviations
Where DMN 1.5 or the TCK decides and Praecepta does otherwise. Praecepta reports or documents each where it shows.
Three are left, and the [conformance claim](#conformance-claim) lists them as what Praecepta does not implement:
external functions, but for the Java functions an application lists, for security; imported values; and imports of
anything but a DMN model.
A literal expression's own `typeRef` that differs from its decision's was a known deviation until
[#213](https://github.com/brunopacheco1/praecepta/issues/213); it is reported now
([case 40](#40-logic-that-declares-another-type-than-its-decision)).

- **Only the Java functions that the application lists are called, and functions in PMML are rejected, by design.** DMN
  1.5 lets a model define a function in Java or PMML. The model does so in FEEL
  (`function(d1, d2) external {java: {class: "java.lang.Math", method signature: "max(double,double)"}}`, 10.3.2.13.3)
  or as a boxed function definition of kind `Java` or `PMML` (10.2.1.7, 10.5.3). The class it names is one on the class
  path, whose configuration 10.3.2.13.3 leaves to the implementation. Evaluating a DMN file must not reach
  the class path, the file system or anything else of the application around it, whatever the file says
  ([security assurance](SECURITY-ASSURANCE.md)). So the application decides which Java functions models may call
  ([#250](https://github.com/brunopacheco1/praecepta/issues/250)):
  - **Only functions on the list run.** The application adds each in code (`ExternalFunctions`), named by class, method
    and parameter types. An empty list allows none, and there is no wildcard. What a model writes is compared with the
    list, and never used to find a class or a method ([how to](GUIDE.md#java-functions-a-model-calls)).
  - **Without a list**, Praecepta rejects a model that defines a function in Java when it reads it (an
    `UnsupportedFeatureException`), or, for a graph built in code, reports it (`UNSUPPORTED_FEATURE`).
  - **With a list, where DMN gives null, Praecepta does not evaluate the decision.** A decision that needs a function that
    is not on the list is an ERROR (`EXTERNAL_FUNCTION`), and evaluating it throws, as for every other error of a model.
    The other decisions are evaluated. Where only a business knowledge model that no decision needs defines the function,
    it is a WARNING (`UNUSED_EXTERNAL_FUNCTION`). In FEEL evaluated without a model, the invocation is null with an error,
    as DMN has it.
  - **Rejected with a list too:** a function in PMML; a class or a method signature that is not a string literal; and
    a function in Java in a decision table's own text (a cell, an input expression, an output entry or a default output),
    some of which is evaluated while the model is read. A table may invoke a function that a business knowledge model
    defines.
  - **Values convert as Table 47 has it** (10.3.2.12), dates, times and durations included
    ([case 49](#49-a-date-a-time-or-a-duration-for-a-java-function)). It maps no range and no function, so these do not
    convert.
  - **A function marked as Java in Drools' namespace is read as FEEL.** DMN 1.1 has no `kind` attribute, so Drools wrote
    its own in files of that version: `drools:kind="J"` for Java, `"P"` for PMML (namespace
    `http://www.drools.org/kie/dmn/1.1`). Praecepta does not read it. The function is then one in FEEL that gives a context
    of a class name and a method signature, with a list or without one: no Java runs, no issue says so, and `DmnWriter`
    writes the model without a kind. Write `kind="Java"`, with the namespace of DMN 1.2 or later, for a list to apply.

  PMML is undecided ([#254](https://github.com/brunopacheco1/praecepta/issues/254)), and a PMML import is rejected with the
  other non-DMN imports, below. Until then Praecepta can claim no Conformance Level 3
  ([conformance claim](#conformance-claim)). [Threats and risks](SECURITY-ASSURANCE.md#threats-and-risks) has why, with the
  remote code executions other engines had.
- **Imported values are not read** ([#245](https://github.com/brunopacheco1/praecepta/issues/245)). A literal
  expression may take its value from an imported document through `importedValues` (7.3.5). Praecepta rejects such a
  model when it reads it (`UnsupportedFeatureException`: `... imports values (importedValues), which Praecepta does
  not read`). The TCK has no model of it. Planned after 1.0, as text taken from a DMN model the caller's resolver
  returns ([threats and risks](SECURITY-ASSURANCE.md#threats-and-risks)).
- **Only DMN models are imported** ([#246](https://github.com/brunopacheco1/praecepta/issues/246)). A model may import
  other kinds of documents (6.3.3), such as an XML Schema whose types item definitions name (7.3.3), or a PMML model.
  Praecepta reads imports of DMN models (an `importType` that is a model's XML namespace in any version of DMN, with or
  without its last slash, DMN 1.1's `http://www.omg.org/spec/DMN/20151101/dmn.xsd` and the `DMN1-2Alpha` of old files
  included), and rejects a model that imports anything else when it reads it
  (`UnsupportedFeatureException`: `DMN model imports '...' of type '...', which Praecepta does not read: it imports
  DMN models`). The TCK has no model of it. XML Schema imports are planned after 1.0, as a small subset read by
  Praecepta's own reader, never by the JDK's schema compiler, which fetches further documents
  ([threats and risks](SECURITY-ASSURANCE.md#threats-and-risks)); PMML imports go with PMML functions ([#254](https://github.com/brunopacheco1/praecepta/issues/254)).

Not a deviation: **expression languages other than FEEL**. DMN 1.5 lets a model name the language of its expressions
(`expressionLanguage`, on an expression or on `definitions` for all of them), and asks no implementation to read one
other than FEEL. Praecepta rejects an expression in any other language, B-FEEL among them, which gives other values than
FEEL for the same text: a literal expression, and a table's input expressions, entries, value lists and defaults
(`... is in 'https://www.omg.org/spec/DMN/20240513/B-FEEL/'; Praecepta reads FEEL`).

## How a null result is returned
DMN 1.5 gives a decision table one result, which may be null. Praecepta's engine returns a list of
outputs (`List<O>`), the generated classes an `Optional` or a `List`, and the framework integrations a list
of maps. They return DMN's null in two ways. DMN decides each case; only the representation is
Praecepta's:
- **No output** (an empty list, an empty `Optional`, no map) when no rule matches and the table declares no
  default output (10.3.2.10, step 2: "else DTI=null"), whatever the hit policy or aggregation.
- **An output whose value is null** (`[{fee=null}]`, `FeesOutput[fee=null]`) when a rule, a default or an
  aggregate gives null for an output: a matching rule's `null` entry or an expression with a missing
  operand; a `null` default output value (case 7); and a SUM, MIN or MAX over a matching rule whose output is
  missing, as FEEL's `sum`, `min` and `max` are null for a list that holds null (10.3.4.4, 10.3.2.16;
  [#90](https://github.com/brunopacheco1/praecepta/issues/90)), or over values that do not compare (case 9).

With one output and a single-hit policy or an aggregation, both mean DMN's null. With several outputs, the
second is a context with null entries, which DMN tells from null. Under COLLECT without an operator, RULE
ORDER and OUTPUT ORDER, the result is a list of the matching rules' outputs (10.3.2.10, steps 3a and 3b). There
the same `[{fee=null}]` stands for two DMN results that the representation does not tell apart: DMN's `[null]`,
when one rule matches and its entry is `null`, and DMN's null, when no rule matches and the default is
`null` (step 2a).

A decision of a decision requirements graph has DMN's value itself, so each evaluator tells more of these apart:
- **`DecisionGraph`** returns Java's `null` for DMN's null, a `List` for a list (`[null]` is a list holding
  `null`, distinct from `null`), and a `Map` for a context, whose components may be `null`.
- **The generated decision classes** return what the graph returns, as their Java types: `null` for DMN's null, a
  `List` whose elements may be `null`, and for a context a record, whose components may be `null`.
- **The framework integrations** (`Decisions.evaluate`, `GraphModel`) give maps of text, as a table's map-based
  engine does: no map for DMN's null, one map per element of a list (an element that is null maps the decision's
  value name to null, so `[null]` is `[{fee=null}]`), and one map of the components for a context. An empty list
  gives no map, like null.
