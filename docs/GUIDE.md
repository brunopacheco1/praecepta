<!--
SPDX-FileCopyrightText: Bruno Pacheco

SPDX-License-Identifier: Apache-2.0
-->

# User guide

How to write decision tables, evaluate them, and evaluate whole DMN models. For the build plugins and
the framework integrations, see [INTEGRATIONS.md](INTEGRATIONS.md). For how Praecepta works inside, see
[ARCHITECTURE.md](ARCHITECTURE.md).

Praecepta follows the [DMN 1.5 specification](https://www.omg.org/spec/DMN/1.5/) and the
[DMN TCK](https://github.com/dmn-tck/tck). This guide does not repeat them. Where the two leave a case
open, [DMN-CONFORMANCE.md](DMN-CONFORMANCE.md) records what Praecepta does.

- [Decision tables in code](#decision-tables-in-code)
- [Cells](#cells)
- [Typed columns and input values](#typed-columns-and-input-values)
- [List inputs](#list-inputs)
- [Hit policies and results](#hit-policies-and-results)
- [Validation](#validation)
- [DMN files](#dmn-files)
- [Decision requirement graphs](#decision-requirement-graphs)
- [Java functions a model calls](#java-functions-a-model-calls)
- [FEEL expressions on their own](#feel-expressions-on-their-own)
- [Excel and CSV files](#excel-and-csv-files)

## Decision tables in code
A rule (`Praeceptum`) maps input columns to cells and output columns to values. The engine evaluates
rules in the order you give them, which is DMN's rule order.

```java
record Order(String country, String segment) {}
record Discount(String grade) {}

var rules = List.of(
        new Praeceptum(1, new PraeceptaInput(Map.of("country", "PT", "segment", "SMB")),
                new PraeceptaOutput(Map.of("grade", "A"))),
        new Praeceptum(2, new PraeceptaInput(Map.of("country", "PT,ES", "segment", "")),
                new PraeceptaOutput(Map.of("grade", "B"))));

var engine = PraeceptaEngine.<Order, Discount>builder()
        .hitPolicy(HitPolicy.FIRST)
        .input("country", Order::country)          // bind each column to a getter
        .input("segment", Order::segment)
        .output(output -> new Discount(output.values().get("grade")))
        .rules(rules)
        .build();

engine.evaluate(new Order("PT", "SMB"));   // [Discount[grade=A]]
engine.evaluate(new Order("FR", "SMB"));   // [] - no rule matches
engine.evaluateOne(new Order("PT", "SMB")); // Discount[grade=A], without the list; null if no rule matches
engine.validationReport();                 // static findings, such as unreachable rules
```

`evaluate` returns a list whatever the hit policy. A single-hit table (`UNIQUE`, `ANY`, `FIRST`, `PRIORITY`) or
an aggregation selects one output at most: `evaluateOne` returns it without the list, the default output if no rule
matches and the table has one, else null. It throws `IllegalStateException` for `RULE_ORDER`, `OUTPUT_ORDER` and
`COLLECT` without an aggregation, whatever the input, as they select several outputs.

An engine is immutable. Build it once and share it between threads.

Builder options:

| Call | What it does |
|---|---|
| `.input(name, getter)` and its typed forms | Binds a column to a getter; see [typed columns](#typed-columns-and-input-values). |
| `.inputs(order -> new PraeceptaInput(...))` | Binds all columns from one map of text instead. |
| `.enumInput(name, Country.class, Order::country)` | Binds a column to an enum. The constants become the column's input values, and lookups index an array instead of hashing. Each constant stands for its `name()`, or pass a function such as `Country::code`. |
| `.outputPriority("grade", List.of("A", "B"))` | The output value list that `PRIORITY` and `OUTPUT_ORDER` need, highest priority first. |
| `.defaultOutput(...)` | The output when no rule matches. |
| `.failOn(Severity.ERROR)` | Makes `build()` reject a table whose validation report has errors. |
| `.logValidationReport(false)` | Stops `build()` from logging the validation issues. By default it logs them as one warning through `System.Logger` (logger `io.github.brunopacheco1.praecepta.engine.PraeceptaEngine`). |
| `.table(decisionTable)` | Takes hit policy, columns, value lists and rules from a [DMN file](#dmn-files). |

## Cells
A cell is a list of DMN FEEL *unary tests* (DMN 1.5, 10.3.1.2, grammar rules 13 to 17). Praecepta
parses it according to the column's type.

| Cell | Matches | Columns |
|---|---|---|
| blank or `-` | any value, including a missing one | all |
| `"PT","ES"` or `PT,ES` | one of the values (in Excel, CSV and code, an unquoted word is a string) | STRING |
| `18`, `2.5`, `.5`, `1.2e3` | that number (`1.0` equals `1`) | NUMBER |
| `date("2025-01-31")` or `2025-01-31` | that date | DATE |
| `true`, `false` | that boolean | BOOLEAN |
| `time("08:30:00")` or `08:30:00` | that time of day | TIME |
| `time("08:30:00+01:00")`, `08:30:00Z`, `08:30:00@Europe/Paris` | a time at an offset or in a zone | TIME |
| `date and time("2025-01-31T08:30:00")` or `2025-01-31T08:30:00` | that date and time, with or without `Z`, an offset or `@Europe/Paris` | DATE_TIME |
| `duration("P1DT2H")` or `P1DT2H` | that length of time (`PT24H` equals `P1D`) | DAY_TIME_DURATION |
| `duration("P1Y2M")` or `P1Y2M` | that number of months (`P12M` equals `P1Y`) | YEAR_MONTH_DURATION |
| `@"2025-01-31"`, `date(2025, 1, 31)`, `time(8, 30, 0)` | the other FEEL literal forms (DMN 1.5, Table 72) | its type |
| `< 18`, `<= 18`, `> 18`, `>= 18`, `< "N"` | comparisons | all but BOOLEAN |
| `[18..65)`, `(0..1]`, `]a..b[`, `["A".."M"]` | intervals: `[` `]` closed; `(` `)` or outward brackets open | all but BOOLEAN |
| `= 18`, `!= "PT"` | equal, or not equal (a missing value is not equal) | all |
| `null`, `= null`, `!= null` | a missing value, or any value that is there | all |
| `not(...)` | anything the tests inside do not match | all |

Rules to remember:
- **Missing values follow FEEL.** A missing value fails every comparison and interval, equals only
  `null`, and so matches `not("FR")` and `!= "FR"`. Blank text counts as missing.
- **Strings compare by Unicode code point**, case-sensitively: `"Zed" < "apple"`.
- **Quoted strings take FEEL's escapes**: `\"`, `\\`, `\n`, `\t`, `\u00e9`. Write a Windows path as
  `"C:\\temp"`.
- **Comments are ignored**: `< 18 // minors`, `/* adults */ >= 18`.
- **Time zones.** Two values with a zone compare by instant. A value with a zone and one without compare
  by local time. A time with a zone id (`@Europe/Paris`) compares only with times in the same zone,
  except a zone with one fixed offset (`@Etc/UTC`), which is the time at that offset. Cases 4, 5, 9 and
  10 of [DMN-CONFORMANCE.md](DMN-CONFORMANCE.md) have the details.

In a DMN file a cell is strict FEEL: strings are quoted, and an unquoted word names another input. A DMN
cell may also be any FEEL unary test; see [DMN files](#dmn-files).

## Typed columns and input values
```java
var engine = PraeceptaEngine.<Applicant, String>builder()
        .hitPolicy(HitPolicy.FIRST)
        .input("country", Applicant::country)             // STRING
        .numberInput("age", Applicant::age)               // any Number, compared as exact decimals
        .dateInput("since", Applicant::since)             // LocalDate
        .booleanInput("student", Applicant::student)      // Boolean
        .timeInput("callTime", Applicant::callTime)       // LocalTime
        .dateTimeInput("appliedAt", Applicant::appliedAt) // LocalDateTime
        .offsetTimeInput("cutOff", Applicant::cutOff)     // OffsetTime, compared by instant
        .zonedTimeInput("callAt", Applicant::callAt)      // ZonedTime: a time with a zone id
        .zonedDateTimeInput("signedAt", Applicant::signedAt) // ZonedDateTime
        .durationInput("waited", Applicant::waited)       // Duration
        .periodInput("tenure", Applicant::tenure)         // Period of years and months
        .allowedValues("country", List.of("PT", "ES", "FR"))
        .allowedValues("age", "[0..120]")
        .output(output -> output.values().get("tier"))
        .rules(rules)
        .build();
```

- **Declared input values** (`allowedValues`, DMN's input values) limit a column. Any other value that
  is not missing throws `InvalidInputException`.
- **Map inputs** (`.inputs(...)`) carry text. Declare each column that is not a string with
  `.columnType("age", ColumnType.NUMBER)`, and the engine parses the text. A time or date-time column
  then takes values with and without a zone.

## List inputs
A column may hold several values, such as a customer's nationalities. Write its cells as usual. A cell
matches when **some element** passes one of its tests. `not(...)` matches when **no element** does.

```java
var engine = PraeceptaEngine.<Customer, String>builder()
        .hitPolicy(HitPolicy.FIRST)
        .listInput("nationalities", Customer::nationalities)          // a Collection<String>
        .listInput("ages", ColumnType.NUMBER, Customer::childrenAges) // a Collection of numbers
        .output(output -> output.values().get("offer"))
        .rules(rules)
        .build();
```

| Cell | `["PT","BR"]` | `["BR"]` | `[]` (empty) | `null` (missing) |
|---|---|---|---|---|
| `"PT","ES"` (holds PT or ES) | yes | | | |
| `not("PT")` (holds no PT) | | yes | yes | |
| `null` (no list) | | | | yes |
| `-` | yes | yes | yes | yes |

These are the semantics of FEEL's `list contains` (DMN 1.5, Table 75). A list may hold missing
elements: a literal is then false for that element, and a comparison is unknown.

With map inputs, declare the column with `.listColumnType("nationalities", ColumnType.STRING)` and give
a FEEL list as text: `["PT", "BR"]`, `[]`, or `["PT", null]`.

In a DMN file, type the column with a collection (`isCollection="true"`) and write its entries with
FEEL's list functions: `list contains(?, "PT")`, `some x in ? satisfies x >= 18`.

## Hit policies and results
Praecepta supports every DMN hit policy (DMN 1.5, 8.2.10): UNIQUE, ANY, PRIORITY, FIRST, OUTPUT ORDER,
RULE ORDER, and COLLECT with SUM, MIN, MAX or COUNT.

- `evaluate` returns a list: one output for a single-hit policy or an aggregation, and one per matching
  rule otherwise.
- **No match** gives an empty list, or the table's default output when it declares one. This holds for
  every hit policy and aggregation, so COUNT gives no output, not 0 (DMN 1.5, 10.3.2.10).
- **A violation throws** `HitPolicyViolationException`: several matching rules under UNIQUE, or rules
  with different outputs under ANY, which compares [values](DMN-CONFORMANCE.md#47-equal-outputs-under-any), not text.
- **SUM, MIN and MAX are null** when a matching rule's output is missing, as FEEL's `sum`, `min` and
  `max` are for a list that holds null.

[How a null result is returned](DMN-CONFORMANCE.md#how-a-null-result-is-returned) lists each case.

## Validation
`build()` analyses the table and reports what it finds in `engine.validationReport()`. The analysis is
exact: it searches the same value classes the index uses, so it reports nothing it cannot prove.

| Kind | Severity | Meaning |
|---|---|---|
| `OVERLAPPING_RULES` | ERROR | Two rules of a UNIQUE table match the same input. |
| `CONFLICTING_OUTPUTS` | ERROR | Two rules of an ANY table match the same input with different outputs. |
| `UNREACHABLE_DEFAULT_OUTPUT` | ERROR | The table is complete, so no input can reach its default output (DMN 1.5, 10.3.2.10). |
| `UNREACHABLE_RULE` | WARNING | A rule of a FIRST or PRIORITY table can never be selected: other rules match all its inputs. |
| `UNMATCHABLE_CELL` | WARNING | A cell matches no value of its column, such as `"MULTI"` where the input values are `"FAST","SMALL"`, so its rule is lost. Reported for every hit policy. In a DMN table, also a cell whose type does not fit, such as the condition `kind = "A"` in a string column. |
| `GAP` | WARNING | No rule matches some declared inputs. The issue gives an example. |
| `ALWAYS_NULL` | WARNING | An output entry or a decision is null whatever its inputs, such as `"a" + 1`. |
| `CONFLICTING_TYPE_REF` | ERROR | A DMN table declares a `typeRef` of another type than its decision's (DMN 1.5, 7.3.1). |

A [decision graph](#decision-requirement-graphs) adds `DECISION_CYCLE`, `MISSING_REQUIREMENT`,
`TYPE_MISMATCH`, `UNSUPPORTED_FEATURE`, `EXTERNAL_FUNCTION`, `INVALID_EXPRESSION` and `INVALID_NAME`, all errors, and
`UNUSED_EXTERNAL_FUNCTION`, a warning. It reports a `CONFLICTING_TYPE_REF` of any logic, not only of a table.

Limits of the analysis:
- It looks for gaps only when every string column declares its input values, or uses only comparisons
  and intervals.
- A rule whose cell is a FEEL test beyond literals, comparisons and intervals (such as `> Limit * 2`)
  is never counted as overlapping or hiding another rule, and its table is not searched for gaps. Such a cell is
  an `UNMATCHABLE_CELL` only where its types show it. Where a cell reads a value of unknown type, such as a decision,
  only what it gives whatever that value is can show it.
- A column without a `typeRef`, over a value of unknown type, is read as strings, and its cells are judged so: `? > 5`
  in it is an `UNMATCHABLE_CELL`. Declare its `typeRef`, as the warning says.
- The report lists the first 100 overlapping pairs and the first 100 gaps.

**A condition in a cell.** DMN compares a cell's value with the input. So `kind = "A"` in a column of strings is a
boolean compared with a string, and its rule is lost ([case 24](DMN-CONFORMANCE.md#24-a-unary-test-that-does-not-name--and-gives-a-boolean)).
Add a boolean column whose input expression is `kind = "A"`, and write `true` in it.

## DMN files
`DmnReader` reads decision tables from DMN 1.1 to 1.5 files, as Camunda Modeler, Drools and Trisotech
write them. `Builder.table(...)` applies the table's hit policy, column types, value lists, default
outputs and rules. You bind the inputs as usual.

```java
DecisionTable table;
try (var dmn = Files.newInputStream(Path.of("discount.dmn"))) {
    table = DmnReader.read(dmn);               // or read(dmn, "Decision name") if there are several
}
var engine = PraeceptaEngine.<Customer, String>builder()
        .table(table)
        .input("country", Customer::country)
        .numberInput("age", Customer::age)
        .output(output -> output.values().get("tier"))
        .build();
```

`DmnReader.readAll(dmn)` reads every decision table of a file. `DmnWriter.write(table)` writes a table as
DMN 1.3, which Camunda and Drools evaluate the same way.

What a DMN table may hold:

| Part | Supported |
|---|---|
| Input expressions | A name (`age`, `customer.age`, `Credit Score`) or any FEEL expression (`Age * 12`, `Birth.year`), of a FEEL simple type or an item definition of one. An empty one reads the variable `camunda:inputVariable` names, else the input's label. Several inputs may read one value. |
| Input entries | The [cells](#cells) above, as strict FEEL, and any FEEL unary test: `> Limit * 2`, `[Low..Low + 10]`, `? > 5 and ? < 10`. A name that is not a column becomes an input of the engine. |
| Output entries | A literal, or any FEEL expression: `(price - discount) * 1.2`, `if score > 700 then "A" else "B"`. The engine parses and types each entry when it is built, and evaluates it only for the rules that match. In a [model](#decision-requirement-graphs), an output may also be a list, a context or of type `Any`. |
| Default outputs | `defaultOutputEntry`: a literal, or a FEEL expression that reads no input. |
| Hit policies | All, with every aggregation. |

The bitset index evaluates cells made of literals, comparisons and intervals. The engine applies any
other FEEL test to the rules the index matches.

The reader rejects what it cannot read with an error that names the decision, rule and column. It
rejects an external function (Java or PMML) that a table defines in its own text with an
`UnsupportedFeatureException` ([known deviations](DMN-CONFORMANCE.md#known-deviations)). In a model, a table may call a
[Java function](#java-functions-a-model-calls) that a business knowledge model defines.

## Decision requirement graphs
A DMN model whose decisions require other decisions is a decision requirement graph (DMN 1.5,
chapter 6). `DecisionGraph` reads the model and evaluates any decision by name. It evaluates each
required decision once, in dependency order.

```java
DecisionGraph graph;
try (var dmn = Files.newInputStream(Path.of("credit.dmn"))) {
    graph = DecisionGraph.read(dmn);
}
graph.evaluate("Monthly Limit", Map.of("Applicant Age", 30, "Income", 1200));   // 200
graph.requiredInputData("Monthly Limit");      // [Applicant Age, Income]
graph.validationReport();                      // cycles, missing requirements, type mismatches...
graph.validationReport("Credit Limit");        // that table's own analysis
```

A graph is immutable and thread-safe. It parses every table, expression and name when it is built.
On a platform thread, its evaluations reuse a scratch space that belongs to the thread, holding no value of an
evaluation once it is done, for the thread's life. So an application server that redeploys a web application in
place, such as Tomcat, keeps the engine's classes loaded until its threads are renewed. Spring Boot, Micronaut and
Quarkus applications, which run in a JVM of their own, are unaffected.

What a model may hold:

| DMN element | Notes |
|---|---|
| Decision tables | Each keeps its bitset index and its own validation report. An output may hold a list or a context (`["a", "b"]`), as its clause or its decision types it, or any value (`typeRef="Any"`); a table read alone holds single values only. |
| Literal expressions | The full FEEL language (DMN 1.5, chapter 10) with every built-in function (10.3.4). |
| Boxed expressions | Contexts, invocations, function definitions, relations, lists, conditionals, iterators and filters (10.2). |
| Business knowledge models | A decision invokes them by name: `PMT(Principal, Rate, 12)`. |
| Decision services | A decision invokes them by name. From outside: `graph.evaluateService("Pricing", arguments)`, with the arguments by parameter name. |
| Imports | `DmnReader.readModel(dmn, imports)` reads a model with the models it imports. The importing model reads an element as `importName.elementName`. A decision service keeps its own names for its parameters and outputs: `Lib.Twice(x: 3)`, `graph.evaluateService("Lib.Twice", Map.of("x", 3))`. An import without a name brings the elements in under their own names, which must then differ from the importing model's: two elements of one name are rejected, even if nothing reads one of them. |
| External functions | In Java: only [those the application lists](#java-functions-a-model-calls); without a list, rejected. In PMML: rejected. |

The [DMN TCK results](../praecepta-tck/RESULTS.md) show, model by model, what Praecepta evaluates.

**Input data.** Give Java values (`Integer`, `BigDecimal`, `LocalDate`, `List`, `Map` for a structured
type) or, for simple types, text. `evaluateService` and `invokeKnowledgeModel` take their arguments in the same
forms. They also take a single value for a list, and a list of one for a single value. A value of the wrong type
makes them null with an error, where `evaluate` throws an `InvalidInputException`. All three throw it for a number
that is not finite (`NaN`) and for values nested more than 64 levels deep.

**Types.** A `typeRef` names a FEEL simple type, `Any`, or an item definition. `context`, `list` and `function` alone are
read too: the value must be one, and keeps all it holds.

**Values.** A table with one output gives its value. A table with several outputs gives a context (a
`Map`). A multi-hit table gives a list. No match without a default output gives null. The graph binds
each value to the type the decision declares (DMN 1.5, 10.3.2.9.4).

**Errors.** Where FEEL defines no value, the value is null. `graph.evaluateWithErrors(decision,
inputData)` returns the value with FEEL's errors.

**Checks.** The graph's validation report lists what is wrong with the model. A decision with an error,
and every decision that requires it, cannot be evaluated; the others can. A `CONFLICTING_TYPE_REF` and an
`INVALID_NAME` are the exceptions: the decision is evaluated, bound to its variable's type.
`DecisionGraph.builder().failOn(Severity.ERROR)` rejects the graph instead.

| Kind | Meaning |
|---|---|
| `DECISION_CYCLE` | Decisions require one another in a cycle. |
| `MISSING_REQUIREMENT` | A decision reads a name that no requirement provides. |
| `TYPE_MISMATCH` | A value does not fit where it goes, such as a string into a number column. |
| `UNSUPPORTED_FEATURE` | The model uses an external function, and the application gave no list of Java functions. |
| `EXTERNAL_FUNCTION` | A decision needs a Java function that is not on the application's list. |
| `UNUSED_EXTERNAL_FUNCTION` (WARNING) | A business knowledge model defines a Java function that is not on the list, and no decision needs it. |
| `INVALID_EXPRESSION` | A literal expression is not FEEL. |
| `CONFLICTING_TYPE_REF` | A decision's logic declares a `typeRef` of another type than its variable's (DMN 1.5, 7.3.1). |
| `INVALID_NAME` | A name starts with a FEEL keyword, such as an input data `for x` (DMN 1.5, 10.3.1.4: "A name start (grammar rule 26) SHALL NOT be a literal terminal symbol"). |
| `ALWAYS_NULL` (WARNING) | A decision is null whatever its inputs. |

**In code.** `DecisionGraph.builder()` assembles a graph from input data, decision tables, literal
expressions and business knowledge models. `graph.model()` is its `DecisionModel`, which
`DmnWriter.write(model)` writes as DMN.

## Java functions a model calls
DMN lets a model define a function in Java (DMN 1.5, 10.3.2.13.3), in FEEL or as a business knowledge model or boxed
function of `kind="Java"`:

```
{max: function(a, b) external {java: {class: "java.lang.Math", method signature: "max(double,double)"}},
 result: max(Price, 100)}.result
```

Praecepta calls it only if the application lists it:

```java
var functions = ExternalFunctions.builder()
        .add("java.lang.Math.max(double,double)", a -> Math.max((double) a[0], (double) a[1]))
        .add("com.acme.Fraud.score(java.lang.String,int)", a -> Fraud.score((String) a[0], (int) a[1]))
        .build();
var graph = DecisionGraph.read(dmn, functions);
```

For a model that imports others, give the list to both the reader and the graph:
`DmnReader.readModel(dmn, imports, functions)`, then `DecisionGraph.builder().externalFunctions(functions).model(model)`.
For FEEL alone, `FeelExpression.scope(names, types).externalFunctions(functions)`.

- **Only functions on the list run.** An empty list allows none. There is no wildcard: each entry names one method
  with its parameter types, and an overload is an entry of its own.
- **Without a list**, a model that defines a function in Java is rejected when it is read.
- **With a list, even an empty one, such a model is read.** A decision that needs a function that is not on the list
  cannot be evaluated: an ERROR, `EXTERNAL_FUNCTION`, names the function. The other decisions are evaluated. Where no
  decision needs it, it is a WARNING, `UNUSED_EXTERNAL_FUNCTION`.
- **Nothing is looked up by name.** The entry and the model's text are only compared. The code after each entry makes the
  call. Where you write it yourself, Praecepta does not check that it calls the method the entry names.
- **Still rejected with a list:** a function in PMML, a class or signature that is not a string literal, and a function in
  Java in a table's own text (cells, input expressions, output entries, default outputs). A table may call one that a
  business knowledge model defines.

**In the build plugins** the list is the setting `externalFunctions`, and the plugin writes the calls:

```xml
<executions><execution><goals><goal>generate</goal><goal>check-functions</goal></goals></execution></executions>
<configuration>
  <packageName>com.acme.pricing</packageName>
  <externalFunctions>
    <externalFunction>java.lang.Math.max(double,double)</externalFunction>
    <externalFunction>com.acme.Fraud$Rules.score(java.lang.String,java.util.List)</externalFunction>
  </externalFunctions>
  <tables>...</tables>
</configuration>
```

```kotlin
praecepta {
    packageName = "com.acme.pricing"
    // a $ between double quotes needs a backslash
    externalFunctions = listOf("java.lang.Math.max(double,double)", "com.acme.Fraud\$Rules.score(java.lang.String,java.util.List)")
    tables { ... }
}
```

- **`PraeceptaFunctions`**, a generated Java class in `packageName`, calls each function. The generated classes of a model use
  it. For a model your application reads itself, `PraeceptaFunctions.functions()` is the list; `tables` may then be empty.
- **A function that does not exist as listed fails the build.** Where Java finds no method to call, the compiler reports an
  error in `PraeceptaFunctions`. Where it finds another one, as `sqrt(double)` for `java.lang.Math.sqrt(int)`, it says
  nothing. In Maven the goal `check-functions` finds that, in the phase `process-classes`, which `mvn compile` does not
  reach; `generate` fails if the build does not have the goal. In Gradle every Java compilation ends with the check.
- **What a function needs:** to be `public` and `static`, and to return a value. One declared `throws Throwable` needs a
  method of your own around it.
- **Setting a list, even an empty one, changes how files are compiled.** Without it, a file that defines a Java function has
  its decision table compiled alone, or is rejected. With it, the file is compiled as any other. It may become a
  [decision graph](#decision-requirement-graphs), with other classes, and a decision that needs an unlisted function fails
  the build, unless `failOn` is `NONE`.
- **A nested class follows a `$`**, `com.acme.Fraud$Rules`, not a dot as in Java source. The check says so.
- **An empty list** is `<externalFunctions/>` or `externalFunctions = emptyList()`. In a Maven module whose parent has a
  list, write `<externalFunctions combine.self="override"/>`: Maven merges the two otherwise, and the build fails. To add to a
  parent's list, write `<externalFunctions combine.children="append">`.
- **If the parent's list is in an `<execution>`**, write yours in the `<configuration>` of the same `<execution>`, with its
  `<id>`. For Maven a list in an execution beats the one in the plugin's own `<configuration>`, whichever pom has it, and
  `combine.self` there does not change that.
- **The build fails where Maven makes the list longer** than the nearest pom that sets it has it, a parent's or a profile
  included. Maven also fills in an empty entry, and adds the parent's entries to those under another element name. Only the
  number of entries is compared: the log shows the list that counts.
- **A function taken off the list** cannot be called after the next build, also without `mvn clean`. If you remove
  `externalFunctions` altogether, run `mvn clean`, as classes generated before may use `PraeceptaFunctions`.
- Maven executions that write into one package need the same list. Functions written in
  [Kotlin](INTEGRATIONS.md#kotlin-in-generated-code) in the same Maven module must be compiled first.

**In the frameworks** the list is a setting. [Spring Boot and Micronaut](INTEGRATIONS.md#java-functions-in-spring-boot-and-micronaut)
need each function in two places: in the build plugin, which writes the call, and in the setting, which allows it. In
[Quarkus](INTEGRATIONS.md#java-functions-in-quarkus) the setting is all it takes.

**Writing an entry.** The class with its package, the method and the parameter types in full:
`com.acme.Fraud$Rules.check(java.util.List,java.lang.Object[])`. A nested class follows a `$`, and a method's variable
arguments are an array. Spaces do not count. The model writes the class and the signature with a comma alone or a comma
and one space, and an array as `java.lang.Object[]` or `[Ljava.lang.Object;`. Any other spelling is a function that is
not on the list, and the ERROR shows the model's text: each of the two up to 512 characters, a control character as
`�`.

**Values.** A parameter has one of these types, or is an array of one of them:

| Parameter | FEEL value it takes |
|---|---|
| `byte`, `short`, `int`, `long`, their classes, `BigInteger` | A whole number in the type's range |
| `float`, `double`, their classes | A number, as the nearest value |
| `BigDecimal` | A number |
| `char`, `Character`; `String` | A string of one character; a string |
| `boolean`, `Boolean` | A boolean |
| `javax.xml.datatype.XMLGregorianCalendar` | A date, a time, or a date and time |
| `javax.xml.datatype.Duration` | A duration of either kind |
| `java.util.List`; `java.util.Map` | A list; a context. Both are copies that cannot be changed, their numbers `BigDecimal` |
| `Object` | Any of these values |
| An array | A list, or a single value as an array of one |

Null is passed as null, but not to a primitive type. The result converts back the same way; a list or a map is copied.
Ranges and functions do not convert, nor does a result such as an `Optional`, an array, a `NaN` or a date of `java.time`.

**What does not convert is null, with an error.** DMN 1.5 has it so (10.3.2.13.3), for a result and for an argument: the
function is called with null in the argument's place. Where one element of a list, a context or an array does not
convert, the whole of it is null. Only a parameter of a primitive type has no null: then the function is not called, and
the value is null ([case 48](DMN-CONFORMANCE.md#48-an-argument-that-a-java-function-does-not-take)). So a function that
decides something must not take null for a harmless value: a check `isBlocked(String account)` that answers false for null
answers "not blocked" for a model that passes a number. Throw an exception instead, which gives null with an error.

**Dates, times and durations** are of the two classes that DMN 1.5 names (10.3.2.12, Table 47), and convert exactly or
not at all ([case 49](DMN-CONFORMANCE.md#49-a-date-a-time-or-a-duration-for-a-java-function)). A date and time in a named
zone is passed with the offset of that moment; a time in such a zone has no offset and does not convert. A function may
change a calendar it is given: each call gets its own. Make a result with `DatatypeFactory.newDefaultInstance()`, and a
duration from its fields, as in `newDuration(true, null, null, days, hours, minutes, seconds)`. `newDuration(long)` sets
the years and months too, so its value does not convert.

**What a function throws.** An exception gives null with an error that names its class, and not its message. So does a
`LinkageError`, as where the function's class is not there, and a `StackOverflowError`, which a model can cause by what it
passes to a function that recurses. Any other `Error`, such as an `OutOfMemoryError` or an `AssertionError`, reaches the
caller of the evaluation.

**Rules within a function.** A function may evaluate rules itself. On the same thread, such an evaluation shares the
[limits](DMN-CONFORMANCE.md#23-limits-of-one-evaluation) of the one that calls the function, and the thread's stack. Where
it reaches one, or a regular expression or a listed function within it overflows the stack, the function's result is not
used: the value is null, with an error that names the function, and so it is for every function being called at the time.
An evaluation on another thread has limits of its own, and Praecepta does not know that it reached them. So a function that evaluates rules should check their errors
(`DecisionGraph.evaluateWithErrors`, `FeelExpression.evaluate(values, errors)`): a null from rules that failed is no
answer. It should not keep a result that came with errors for later calls either.

**What to list.** A listed function runs with your application's permissions, and the model chooses its arguments. List
functions written for your decisions, not general tools: `System.getProperty` would give a model your secrets, and
`String.format` can fill the memory. How often a function is called, and in which order, is not specified: one evaluation
may call it hundreds of thousands of times, and a table more. So list only fast, thread-safe functions without side
effects. Praecepta cannot stop one that takes long. Every model read with a list may call all of it;
`functions.only(names)` gives a shorter one ([security assurance](SECURITY-ASSURANCE.md#what-users-can-and-cannot-expect)).

## FEEL expressions on their own
`FeelExpression` parses and evaluates FEEL without a model:

```java
var expression = FeelExpression.parse("if Score > 700 then Limit / 12 else 0", List.of("Score", "Limit"));
expression.evaluate(Map.of("Score", new BigDecimal(720), "Limit", new BigDecimal(2400))::get);   // 200
```

Parse once, then evaluate from any thread. One evaluation has limits, so a hostile expression cannot
run without end: case 23 of [DMN-CONFORMANCE.md](DMN-CONFORMANCE.md) lists them.

## Excel and CSV files
`praecepta-loader` reads rules from the first sheet of an Excel file, or from a semicolon-separated CSV
file, on the class path or from an `InputStream`. The header row names the columns. Each following row
is a rule, identified by its row number. Cells use the [syntax above](#cells).

```java
var rules = new ExcelLoader("rules/discounts.xlsx", Set.of("country", "segment"), Set.of("grade"))
        .getPraecepta();
```

Pass the rules to a builder as in [Decision tables in code](#decision-tables-in-code). To keep Apache POI
out of your application, compile the spreadsheet at build time with the
[Maven or Gradle plugin](INTEGRATIONS.md#build-plugins) instead.
