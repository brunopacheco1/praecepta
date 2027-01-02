<!--
SPDX-FileCopyrightText: Bruno Pacheco

SPDX-License-Identifier: Apache-2.0
-->

# Changelog

All notable changes are listed here, following [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).
Versions follow [Semantic Versioning](https://semver.org/); until 1.0, minor versions may change the API.

## [Unreleased]

### Added
- **A cell that can match no value of its column is a WARNING** (`UNMATCHABLE_CELL`) of its table's validation report,
  under every hit policy. Until now such a rule was lost in silence, but under FIRST and PRIORITY. It is a cell that
  holds for none of the column's declared input values, such as `"MULTI"` where they are `"FAST","SMALL"` (a value
  outside them is rejected), or for no value at all, such as `< time("00:00:00")`. In a DMN table it is also a cell whose
  types show that no value of the column satisfies it: a condition on other inputs (`kind = "A"`) in a column that is
  not boolean, which DMN 1.5 compares with the input
  ([case 24](docs/DMN-CONFORMANCE.md#24-a-unary-test-that-does-not-name--and-gives-a-boolean)), a value, a list or a
  range of another type, or a test that compares `?` with one. The issue names the rule, the column and the cell, and says
  why and how to correct it. Where a cell reads a value of unknown type, such as a decision, it is reported only for what
  it gives whatever that value is. A column without a `typeRef`, over a value of unknown type, is read as strings, so
  `? > 5` in it is reported, and the issue says to declare its `typeRef`. `FeelUnaryTests.mismatch` gives the reason for
  one cell. **Upgrade notes:** evaluation is unchanged, and nothing fails at
  `failOn = ERROR`, the default of the build plugins and the framework integrations, which log the warning. At
  `failOn = WARNING`, a build or an application whose tables have such a cell now fails: correct the cell or the input
  values. A rule of a FIRST or PRIORITY table that matches no valid input is now an `UNMATCHABLE_CELL`, no longer an
  `UNREACHABLE_RULE`, which means only that other rules match all its inputs. A `switch` over
  `ValidationReport.Kind` without a `default` must handle the new kind.
- **The errors of evaluating FEEL hold no control characters.** In the errors that evaluating FEEL reports, and in the one
  of a table's output whose value is of another type, a line break or another character that cannot be seen is `�`,
  whatever value or text of the model they quote, so that it cannot forge a line of a log. Values are unchanged, those of `string` included.
- **`DmnReader.importedNamespaces`** gives the namespaces a DMN file imports, also where the model cannot be read.
- **The build enforces "no reflection, network, file or process access"**
  ([#258](https://github.com/brunopacheco1/praecepta/issues/258)), which the
  [security assurance case](docs/SECURITY-ASSURANCE.md) promises. An architecture test (`CodeRulesTest`) lists what
  the code may use of the JDK, and fails the build of the engine, the loader, the compiler, each framework module, the
  Kotlin DSL or the converter of Camunda 7's files when its code uses anything else. Reflection, finding a class by its name, the network, files and processes
  are not on the lists. The exceptions, such as the reader of the files an application's settings name, are in the test
  with their reasons. What libraries do for this code is not checked. No published code changed.
- **Models may call Java functions that the application lists**
  ([#250](https://github.com/brunopacheco1/praecepta/issues/250)), DMN's external functions in Java (DMN 1.5,
  10.3.2.13.3). The application adds each function in code, named by class, method and parameter types
  (`ExternalFunctions`), and gives the list when it reads a model: `DecisionGraph.read(dmn, functions)`, or
  `DmnReader.readModel(dmn, imports, functions)` and `DecisionGraph.builder().externalFunctions(functions)`; for FEEL
  alone, `FeelExpression.Scope.externalFunctions`. **Only functions on the list run, an empty list allows none, and there
  is no wildcard.** The names a model gives are compared with the list, never used to find a class or a method.
  **Without a list nothing changes but one message:** a model that defines a function in Java is rejected when it is read,
  and for a boxed one the sentence now ends `by design, unless the application lists it: the application has listed no Java
  functions`, in place of `by design: it runs no code from outside the model`.
  - With a list, a decision that needs a function that is not on it is an ERROR (`EXTERNAL_FUNCTION`) and cannot be
    evaluated; the others can. Where only a business knowledge model that no decision needs defines it, it is a WARNING
    (`UNUSED_EXTERNAL_FUNCTION`).
  - In the place of an argument that does not convert to the parameter's type, the function gets null, with an error, as
    DMN 1.5 has it (10.3.2.13.3). For a parameter of a primitive type, which has no null, the function is not called, and
    the result is null ([case 48](docs/DMN-CONFORMANCE.md#48-an-argument-that-a-java-function-does-not-take)). A function
    should not take null for a harmless value.
  - A result FEEL has no type for gives null with an error, and so does a function that throws an exception, a
    `LinkageError` or a `StackOverflowError`; any other `Error` reaches the caller.
  - Values convert as DMN 1.5's Table 47 has it: a date, a time and a date and time to `XMLGregorianCalendar`, and both
    durations to `javax.xml.datatype.Duration`, exactly or not at all
    ([case 49](docs/DMN-CONFORMANCE.md#49-a-date-a-time-or-a-duration-for-a-java-function)).
  - What a function returns, and an evaluation that it starts, count against the limits of the evaluation that calls it.
    Where such an evaluation goes beyond them, or overflows the thread's stack, the function's result is not used: it is
    null, with an error.
  - Still rejected with a list: functions in PMML, a class or method signature that is not a string literal, and a
    function in Java in a decision table's own text.
  - `DmnWriter` writes these models back as they were.
  - **The Maven and Gradle plugins have the setting `externalFunctions`**, which is the list
    ([how](docs/GUIDE.md#java-functions-a-model-calls)). They generate `PraeceptaFunctions`, a Java class that calls each
    function, in Kotlin projects too, and `tables` may then be empty. The build fails for a function that does not exist as
    listed: in Maven through the new goal `check-functions`, which a build with a list must have, and in Gradle at the end of
    every Java compilation. In Maven, the next build deletes the class of a list that was removed or moved to another
    package. Two executions with different lists for one package fail the build, and so does a list, such as an empty one,
    that Maven made longer with the entries of a parent pom.
  - **Spring Boot and Micronaut (4 and 5) have the setting `praecepta.external-functions`**, which is the list; the
    application's bean of type `ExternalFunctions` has the calls, such as those the build plugin wrote, and only a function in
    both can run ([how](docs/INTEGRATIONS.md#java-functions-in-spring-boot-and-micronaut)). Without the setting the bean is not
    asked for, so a library that brings one allows nothing. An entry that the bean lacks stops the startup, as do two beans
    and, in Spring Boot, a `@Bean` method that is not static or has parameters. So neither a model nor a settings file can add
    code: a wider setting allows at most what the application's bean holds. The whole list comes from the one place that the
    framework gives precedence, and is never merged with another. Each message says what to do.
    - **Spring Boot:** the log names that place. A dependency's configuration file that sets the list beside the
      application's, or takes the place of a list set elsewhere, stops the startup. Spring AOT is supported.
    - **Micronaut:** the list is the value that Micronaut gives for the setting, also where a dependency's file sets it, and
      the log names the functions allowed. It is written whole, as one text or a YAML list. Entries by index
      (`praecepta.external-functions[0]`, `PRAECEPTA_EXTERNAL_FUNCTIONS_0`), which Micronaut would put together from all
      places, stop the startup.
  - **Quarkus (3 and 4) has the setting `quarkus.praecepta.external-functions`**, read when the application is built
    ([how](docs/INTEGRATIONS.md#java-functions-in-quarkus)). The build finds each method in its class file, writes a direct
    call to it into the application, and fails if there is no such public static method or the application cannot use its
    class. It also fails if a dependency's configuration file sets the list, or an entry of it. The whole list comes from the
    one place that counts, which the log names, so an empty or shorter list of a profile replaces the one for every profile.
    With the setting, even an empty one, the tables are read when the application starts, in a native executable too.
  - Native executables call the functions listed too, with nothing to register for GraalVM. CI runs one without a framework.
  - **Without these settings, builds and applications work as before.** In a framework application, the line logged of a file
    whose tables are loaded alone for a Java function now names the setting. With a list, even an empty one, a DMN file that
    defines a function in Java is compiled or loaded as any other, where without it only its decision tables are, or the file is
    rejected. So it may become a graph, with other generated classes, and an unlisted function that a decision needs fails
    the build or the startup, as any ERROR does. The message says so, and what to change; with `failOn` (`fail-on`) `NONE` the
    other decisions are compiled or loaded. No function runs in a build.
  - A file of tables of which no decision needs the function stays one of tables, each
    [alone or through a graph of its own](docs/INTEGRATIONS.md#alone-or-through-a-graph). A function in it that is not listed is a
    warning, once for the file.
  - For other build tools, `CompilerOptions.externalFunctions` takes the list (`ExternalFunctionList`), `ExternalFunctionSources`
    writes `PraeceptaFunctions`, and `ExternalFunctionCheck` checks that the compiled class calls the methods listed, as Java
    would call another overload for one that does not exist. For other frameworks, `Decisions.load(sources, failOn, logReports,
    functions)` and `GraphModel.of` take the list, and `DecisionsLoader.externalFunctions` takes it from a setting and from
    what the application provides; `externalFunctionsSetIn` says which files set it, and `externalFunctionsTakenFrom` which
    of them counts.

  **Upgrade notes:** the record `DecisionLogic.FunctionDefinition` has a fourth component, its `kind` (FEEL or JAVA), so a
  record pattern must name it; the constructor with three stays, for FEEL. The record `CompilerOptions` has a tenth
  component; its other constructors stay. A `switch` over `ValidationReport.Kind` without a `default` must handle the two
  new kinds.
- **`praecepta-camunda7` converts DMN files written for Camunda 7**, a new module that needs only the engine. Camunda 7
  evaluates files that DMN does not allow, or that mean something else in DMN: data that nothing declares, inputs that
  only `camunda:inputVariable` names, conditions that do not name `?`, outputs of a required decision read by their
  names, and others. `Camunda7Converter.convert`, or `java -p DIRECTORY -m io.github.brunopacheco1.praecepta.camunda7 FILE
  OUTPUT`, writes what Camunda 7.24 does with them into the file, and lists every change, and what it cannot
  convert ([guide](docs/GUIDE.md#files-from-camunda-7)). The method and the command are stable; the DMN they write and the wording
  of the changes may change. The engine, its reader and its defaults are as they were: no module converts a file
  unless you ask for it.

### Changed
- **`TypedDecisions.load` says that it takes a null class loader** (`@Nullable`), for the system class loader, as
  `ServiceLoader.load` does and as it already did. Code that calls it is not affected.
- **The Micronaut 4 module is built and tested with Reactor 3.8.10**, in place of the 3.7.12 that Micronaut 4.10 manages.
  Reactor 3.7 has no fix for two denial-of-service vulnerabilities in `Flux.bufferTimeout` and `Flux.windowTimeout` with
  fair backpressure (GHSA-5jp2-w3vg-5w3x, GHSA-p9xf-3946-vr35). Praecepta uses neither and does not publish a dependency
  on Reactor: an application gets the one of its own Micronaut, and one that uses these operators should set
  `reactor-core` to 3.8.7 or later itself.
- **Build and CI updated:** the Maven plugin is tested with Maven 3.10.3, the latest, instead of 3.10.0; the
  ClusterFuzzLite image uses a newer `base-builder-jvm`.

### Fixed
- **Results that were wrong without a word are now right, or are a WARNING of a validation report**, which names the decision,
  what it reads and what to do. Released versions have these faults too. No evaluation of a working decision, no input, engine
  bean or generated class changes, but where a table computes with `xs[i]` (below), and there is no new ERROR.
  - **Input data without a type, given as text** to a framework integration, are strings to FEEL. Where FEEL reads them as
    something else, the integrations report it (`NEEDS_MODEL`) for every decision: one of a file that is evaluated through
    its graph, a table evaluated alone, and a table that needs its model. It is found for a condition (`if flag then ...`,
    which never held), an argument (`floor(amount)`, `count(items)`, which is 1), a list (`for`, a filter), an index, a
    comparison (`amount > 5`) and a value of a declared type, and where two such values meet: `amount > limit` and
    `max(amount, limit)` compare `40` and `5` as text. Each such input data is named. Declare the type. Not found is `x in
    allowed`, which for one string is `x = allowed`. `DecisionGraph.Builder.inputDataFromText(true)` asks a graph built in
    code for the same, and `DecisionGraph.misreadText(model)` gives the issues without building one.
  - **FEEL that never works on the types of what it reads** is an issue of a new kind, `NEVER_WORKS`: a comparison of two
    types (`amount > 5` where `amount` is a string), a condition that is no boolean, and a function given a value of a wrong
    type (`string length(age)`). It is in the report of a table evaluated alone, and for a graph, in the graph's. Until now
    only FEEL that is null was, in a graph only as a whole. `FeelExpression.misreadParts` and `FeelUnaryTests.misreadParts`
    give the reasons.
  - **The engine bean of a table in a file that is evaluated through its graph** may take other inputs than the model declares,
    as `Fine` in Drools' Traffic Violation takes `Violation` as one number. The bean stays, and the decision's report says so
    (`NEEDS_MODEL`): call `decisions.evaluate`.
  - **MIN and MAX over values that FEEL does not order**, such as `false` and `[{a: 1}]`, threw a `ClassCastException` out of
    `evaluate`. They are null, with the error of FEEL's `min` and `max` (DMN 1.5, 8.2.11 and 10.3.4.4). So are times of two
    zones, which gave no error.
  - **An element at a position without a type is an operand** ([case 21](docs/DMN-CONFORMANCE.md#21-a-filter-whose-condition-is-a-number-for-some-elements-only)):
    `xs[i] + 1` was null, and was reported as always null, where nothing declares that `i` is a number. The class generated for a
    table that computes so in an output without a `typeRef` may have another type there, or for `i`.
  - **Quarkus loads every decision declared from one DMN file** under `quarkus.praecepta.tables`. It loaded one of them only.
    Where two cannot be loaded together, as one needs the whole model of the file, a warning names what is not.

  **Upgrade note:** nothing fails at `failOn = ERROR`, the default. At `failOn = WARNING`, a file with such an issue now fails:
  declare the types.
- **A business knowledge model with two parameters of one name** is rejected with an `InvalidDecisionTableException` that
  names it. `DmnReader.readModel` threw an `IllegalArgumentException`.
- **The build plugins reject a `packageName` that is not a package name.** One such as `../../evil` had them write the
  generated files outside the output directory. It may be empty, or Java identifiers between dots; `CompilerOptions`
  checks it, for tables, graphs and the class of Java functions, in Java and in Kotlin. Every
  name of such identifiers is still taken, one with a keyword (`com.acme.class`) among them. One in Kotlin's backticks is
  not: its generated class did not find its DMN file when it ran.
- **The least duration no longer throws out of an evaluation.** -9223372036854775808 seconds or months, which
  arithmetic can reach (`duration("-PT9223372036854775807S") - duration("PT1S")`), have no opposite: `-d` and `abs(d)` threw
  an `ArithmeticException`, and `string(d)` did too or gave `-P-8M`, as did an error that names the duration. The first
  two now give null, with an error, and the text is right.
- **A decision table's input expression with `and`, `or`, `in` or `between`, such as `customer.vip or customer.employee`,
  is that expression, where it was taken for one name. Such tables gave a wrong result before**: where `customer`
  declared no structure, the input was null, so its rules did not match, and the validation report had no issue; where it
  declared one, the decision was refused (`has no component 'vip or customer'`). So it was for such text in a cell, or in the
  label that an input without an expression is read by. The same text in parentheses or in a literal expression, and input
  expressions with a comparison (`customer.age > 17`), were read rightly. In a model, it is now read as in a literal expression
  where the file declares the first name, and rejected where FEEL cannot read it (`customer.age between 18`), unless something
  the decision requires, or a declared component, has the whole text for its name, such as `days in weekend`. A table read
  alone (`DmnReader.read`), and one from Excel, CSV or code, still reads it as the name of one input
  ([case 50](docs/DMN-CONFORMANCE.md#50-a-name-or-an-expression-in-a-table)). **Upgrade notes:** review the results
  of a decision whose table has such an input expression, label or cell: they change. Its column is named by the expression in
  parentheses, `(customer.vip or customer.employee)`, in messages and in the management endpoints. A component whose name holds
  a keyword and that no type declares was read by its name; it is now read as the expression, or rejected:
  declare the type. That is so for an input data without a type (`period.days in weekend`, `customer.check in`), and also
  for a decision that gives several outputs or a boxed context, and for a boxed context's entry, whose variable needs a
  `typeRef`. An element whose whole name is the text (`days in weekend`) must be among the decision's information
  requirements. A cell such as `= a or b`, which is not FEEL, is now rejected where the file declares `a`.
- **A table that reads its inputs otherwise alone than its model declares them is evaluated with its model** by the framework
  integrations and the build plugins
  ([case 25](docs/DMN-CONFORMANCE.md#25-names-a-table-read-alone-does-not-have)). A file whose decisions are all tables that
  require no other decision is read table by table, without the model's input data, and such a table gave wrong answers, most of
  them without an issue:
  - `customer.age > 17`, `vip or employee` and `customer.vip or customer.employee` were never true.
  - `age > 17` in a boolean column, as its input expression or in a cell, took the number `age` as a boolean and threw an
    `InvalidInputException`. An output `age * 2` of no declared type was null.
  - A name that only the model knows was read as several, such as `Pre-tax` as `Pre` and `tax`.
  - A column without a `typeRef` held text, so `> limit` compared numbers as text, and `? > 5` never matched. So did an output
    without one: its MAX of 9 and 10 was 9, and its SUM kept a file of several tables from loading.

  `DmnReader.readModel` now finds such tables (`DecisionModel.Decision.needsModel`, which `needsGraph()` takes into account), and
  each is evaluated through a graph of that one decision (`DecisionModel.forDecision`;
  [the rule](docs/INTEGRATIONS.md#alone-or-through-a-graph)). Every other table of the file, such as
  one that only passes `amount` on in a string output, and every file whose decisions require one another, is loaded and
  evaluated as before. Of 1,166 public DMN
  files, 8 have such a table. **Upgrade notes**, for such a table only:
  - **`decisions.evaluate`** takes the model's input data, each of its declared type: `customer.age`, `vip` and `employee`, or
    `birth` also where a column reads `birth.year`. A value given only for what the table alone took, `birth.year` or the whole
    text `vip or employee`, is rejected. An output that is null alone gives no map, where it gave one with a null. A
    list or a context is given as the graph gives it. Blank text for a string is the empty string, not a missing value.
  - **Its engine bean** takes the same input data, of their declared types, where they are simple values. Where the table's
    FEEL reads a component (`customer.age > 17`), a list (`count(items) > 1`) or an input data such as `Pre-tax`, whose name
    is none to an engine, the bean took the wrong inputs and is gone: `Decision.engine()` is null and `Decisions.engine(name)`
    throws, as for a literal expression. Injecting the bean fails at startup, or in the Quarkus build: call
    `decisions.evaluate(name, inputData)`.
  - **Generated classes** keep their names, `Discount` and `DiscountInput`, and there is a `DiscountModel` beside them. The input
    record holds the model's input data, a structured one as a record of its own, and `evaluate` returns the decision's value,
    such as a `String`, in place of an `Optional` or a `List` of `DiscountOutput`. There is no typed engine. Callers must be
    changed and compiled again. This holds also for such a table that the configuration names by its `decision` in a file whose
    decisions require one another.
  - **Input data without a type**: text given for one is read as the type it had in the table alone, so `amount * 2` in a number
    column still takes a number. Where that type does not work, it is a string. Where the FEEL does not work on a string
    either, as `customer.age > 17` or `amount > 5`, the integrations report a WARNING (`NEEDS_MODEL`): declare the type.
  - **What the model refuses** is evaluated alone, as before, such as a table that reads what its decision does not require. It now
    has a WARNING (`NEEDS_MODEL`) that says why, and a build plugin logs a line. To have it evaluated by its model, declare the
    input data, with their types, and require them. At `failOn = WARNING`, such a file now fails.
  - **In code**, a record pattern of `DecisionModel.Decision` needs two more parts, and so does its longest constructor.
- **FEEL that is null in part whatever its inputs, in a table evaluated alone, is a WARNING** (`ALWAYS_NULL`) of its
  validation report: `customer.age > 17` in a file without input data, where `customer` is one simple value. It was lost in
  silence. Only an output entry that is null as a whole was reported. `FeelExpression.nullParts` and
  `FeelUnaryTests.nullParts` give the reasons, and `mismatches` also those of comparisons; `namesRead` gives the names whose
  values are read for more than their text. **Upgrade note:** evaluation is
  unchanged, and nothing fails at `failOn = ERROR`, the default. At `failOn = WARNING`, such a file now fails.
- **An input that only several output entries of one rule read, with outputs of different types, has the type of the first of
  those outputs.** It had the type of any of them, which could change from one run of Java to the next, and with it the
  values the engine took and the generated input class.
- **The variable of a boxed `for`, `some` or `every`, and a boxed filter's `item`, have the type of the elements they run
  over**, for the decision tables within: an input expression or an output that declares no `typeRef`, such as `order.amount`, has
  the type its component declares, where an input was read as a string.
- **The `typeRef` of an iterator's `<in>` is read** (DMN 1.5, Table 91), where it was ignored: it is the type of the list, before
  the one its expression declares. **Upgrade note:** the list is now of that type, as the value of any expression with a
  `typeRef` is. One that does not fit it is null, with an error, and a `typeRef` that names no type of the model is rejected.
- **An entry of a context is no longer in the scope of its own value** (DMN 1.5, 10.3.2.6), in boxed contexts and in FEEL:
  `{"vip or employee": vip or employee}` is the disjunction, and `{price: price * 2}` reads the input data `price`; both gave
  null. Likewise the input expression `vip or employee` of a table in such an entry, whose rules did not match. A function
  in an entry still invokes itself by the entry's name. **Upgrade note:** an entry that reads its own name, which nothing else in
  scope has, is now reported as a `MISSING_REQUIREMENT`, as any unknown name is, where it was null.
- **`?` in a comparison or an interval after `in`**, as in a cell `100 in (> ?)` or `5 in [?..10]`, is the value the cell
  tests. It was the value before `in`, so such a cell never matched. In a boolean expression, `100 in (? > 5)`, it is
  still the value before `in`. In a literal expression, where nothing tests a value, it is now reported as a missing
  requirement, and the decision is not evaluated; its test was null, with an error. DMN 1.5 leaves this open
  ([case 24](docs/DMN-CONFORMANCE.md#24-a-unary-test-that-does-not-name--and-gives-a-boolean)).
- **A type's name in FEEL** (`x instance of the age of a person`, `function(p: lib.tPerson) ...`) is matched against
  the types in scope as any name is, the longest first. A name of more than four words was read as no type, which is
  null with an error; one with a hyphen (`x instance of t-Age`) as a subtraction, so the decision was reported to read
  `Age`; and one with a dot was rejected by `FeelExpression`. `DmnReader` still rejects a model whose FEEL names a type
  with a dot.
- **A decision service of an imported model can be invoked by parameter name**, in FEEL (`Lib.Twice(x: 3)`) and in a
  boxed invocation, and a path reads its outputs (`Lib.Multi(3, 1).twice`). Praecepta named the parameters and outputs
  of such a service as its graph names them (`Lib.x`), so these invocations were null, with an error, and so was a call
  by name inside the library itself. They now have the names the service's own model gives them
  ([conformance case 37](docs/DMN-CONFORMANCE.md#37-what-a-decision-service-evaluates-and-in-what-order-it-takes-its-arguments)).
  Services of the model itself are unchanged, and so is a positional invocation of an imported service with one output.
  **Upgrade note:** drop the import's name from the parameters and outputs of an imported service wherever one is named:
  - **In models:** a boxed invocation whose parameter is named `Lib.x`, the one form by name that worked, is now null,
    with an error. A service with several
    outputs, also invoked by position, gives `{twice: 6, less: 2}` in place of `{Lib.twice: 6, Lib.less: 2}`, so
    `get value(Lib.Multi(3, 1), "Lib.twice")` is now null. No validation report says either.
  - **In what a decision gives:** where a decision's value is such a context, its entries have the new names in
    `DecisionGraph.evaluate` and `type`, in `Decisions.evaluate` and so in the framework integrations' maps, and in the
    components of the generated classes (`twice`), whose callers must be changed and compiled again.
  - **In `evaluateService`** on an imported service, as its Javadoc says: an argument given as `Lib.x` is ignored, and
    its parameter is null; the outcome has `twice`, not `Lib.twice`.
- **`evaluateService` and `invokeKnowledgeModel` take the same Java values as `evaluate`.** An `Integer` within a list
  or a map, text for a declared number or date, and a map without some of the entries its type declares made the
  argument not conform, so the result was null, with an error. They are converted now as input data are. A value that
  still does not conform gives null with an error, as before, and invocations within a model are unchanged
  ([conformance case 16](docs/DMN-CONFORMANCE.md#16-input-data-whose-values-are-not-of-its-type-or-allowed-values)).
  **Upgrade note:** both methods now throw `InvalidInputException`, as `evaluate` does, for a number that is not finite
  (`NaN`), which gave null with an error, and for a value nested more than 64 levels deep, which was passed on. Entries
  a map holds beside those its type declares are left out, and blank text for a type other than `string` is missing.
- **A value nested too deep to write out, or that holds itself, is rejected with an `InvalidInputException`** where a
  simple type or a context is declared. Writing the value into the message overflowed the stack.
- **Two elements of one name, brought together by an import without a name, are rejected with an error that names the
  element and both models**, an `InvalidDecisionTableException` in place of an `IllegalArgumentException` that named
  neither model. A clash within an imported model is now rejected whatever the order of the imports: where the root
  model reached the library first through a named import, the clash went unseen, and a requirement of the library's
  element read the importing model's element of that name instead. **Upgrade note:** a model that imports another
  without a name, and shares an element's name with it, is now rejected wherever it is imported from, even if nothing
  reads the hidden element and 0.17.0 gave the right value. So is a model whose element has the name an import gives
  another (`lib.amount` beside an import `lib` of a model with `amount`). Give the import a name, or another name, or
  rename the element.
- **The framework integrations load a model without decisions with the models that import it.** A library of business
  knowledge models, decision services or types failed `Decisions.load`, and so startup, with `no decision table`, though
  the documentation says to load a model and its imports together. It is no problem now when a model with decisions
  among the files imports it, directly or through another, whatever else that model imports and in whatever order. One
  that no such model imports is still reported, and the message says so.
- **`typeRef="context"`, `"list"` and `"function"`**, FEEL's type names without their parameters, on variables, parameters,
  context entries and item definitions ([case 44](docs/DMN-CONFORMANCE.md#44-type-names-without-their-parameters)). A
  value must be one, and keeps all it holds: two new `FeelType`s, `AnyContext` and `AnyFunction`, say so, and the
  generated classes give such a context as a `Map<String, Object>`. **Upgrade note:** a file with such a name was
  rejected as a model; the framework integrations and build plugins read its tables alone, and now evaluate it through
  its graph where one of its decisions requires another or is no table. Its decisions then take the model's input data
  rather than their table's columns, and its generated classes change alike. A decision table whose variable had such a
  type was read as of no type, and its value is now bound to it: one that is no context is null.
- **Outputs that are lists or contexts, or of any type, in a model's decision tables**
  ([cases 13](docs/DMN-CONFORMANCE.md#13-a-value-of-another-type-than-the-decision-table-input-it-feeds) and
  [45](docs/DMN-CONFORMANCE.md#45-an-output-entry-that-is-a-list-or-a-context)): an output clause may declare a list, a
  structured type or `Any`, which rejected the model, and an entry may name an input that holds a list. Each entry's value
  is bound to the type declared, and one that cannot be is reported. `DecisionTable.OutputColumn` has a new component,
  `valueType`, for such a type; a record pattern of it needs one more part. The framework integrations and build plugins
  evaluate a file of such a table through its graph, where they rejected it, as they now do any file whose tables do not
  read alone but whose model does, such as one with number cells in a column that only its input data types. A table read
  alone (`DmnReader.read`) still rejects these clauses.
- **A list as an output entry is that list, not its text.** A single-hit table of a decision typed as a list gave the
  list `["a", "b"]` of a list of strings as a list of one text (`["[\"a\", \"b\"]"]`), and the list `[1, 2]` of a list of
  numbers as null; so did a list among several outputs, and a default output or output values beside lists, also where
  the model declares no type. A literal that is no element of the list is still rejected when the file is read
  ([case 45](docs/DMN-CONFORMANCE.md#45-an-output-entry-that-is-a-list-or-a-context)). A table's value that does not conform
  to its decision's type is now an error of `evaluateWithErrors`, as a literal expression's is, and so is a default
  output's. **Upgrade note:** such a decision gives other results: through the framework integrations, one map per element
  of the list in place of one map with its text, which a caller cannot tell from several matching rules. A file of that
  one table, which they read without its model, still gives its text, as it does for a decision typed as a context or by
  components. An output that is not `typed()` has its default as FEEL (`defaultValue`) and is described by its own type
  (`list<string>`, `Any`) in the management endpoints, not as `STRING`.
- **An input whose expression is empty is read from the variable `camunda:inputVariable` names**, as Camunda 7 reads it,
  not from the input's label, which is now used only where that attribute is missing (an extension of DMN,
  [case 43](docs/DMN-CONFORMANCE.md#43-an-input-whose-expression-is-empty)). An input that nothing names is rejected by
  its position. **Upgrade note:** in a file with both, the input gets another name: give its value under the variable's
  name, where it was given under the label, and expect the generated input classes to change alike. A value still given
  under the label is not read. A variable whose name FEEL does not read as a name, such as `my-var`, now rejects the
  file, which was read by its label: FEEL would read a subtraction.
- **Two inputs of a table that read the same value each test it**
  ([case 46](docs/DMN-CONFORMANCE.md#46-two-inputs-that-read-the-same-value)), as with two inputs of one
  `camunda:inputVariable`, which Camunda 7 evaluates. Where two input expressions were the same, a table read alone, and
  so the framework integrations, kept the cells of the last one only and let a rule match that should not; a graph
  rejected the table, or did the same. The later input is read as the expression in parentheses (`x`, then `(x)`), and its
  value is given once, as `x`. **Upgrade note:** such a table gives other results where its first input's cells did not
  hold. One that reads the same value as two types, by its input expressions or by `camunda:inputVariable`, is now
  rejected: declare one type.
- **An input expression that computes a list** and declares the list's type is a list in a graph's table too, where
  every evaluation failed with `... is not a string`.
- **ANY compares lists, contexts and values of any type by value, not by their text**
  ([case 47](docs/DMN-CONFORMANCE.md#47-equal-outputs-under-any)): `[1.0]` and `[1]`, or a context's entries in another
  order, are the same output, where evaluation threw a `HitPolicyViolationException` and the analysis reported
  `CONFLICTING_OUTPUTS`. **Upgrade note:** in an output of no declared type, a string and a number of the same text (`"10"`
  and `10`) passed for the same output, and are now a violation.
- **A model in another expression language is rejected, not read as FEEL.** The language is the one an expression names
  (`expressionLanguage`), else the one `definitions` names, which was ignored; it now holds for a table's input
  expressions, entries, value lists and defaults as well as for literal expressions. B-FEEL, which gives other values for
  the same text, is no longer taken for FEEL. **Upgrade note:** a file that names another language and was read as FEEL
  is rejected when it is read; if its expressions are FEEL, name FEEL's language or none.
- **An import of a model is read by the `importType` of older files too**: DMN 1.1's `dmn.xsd`, the `DMN1-2Alpha`
  namespace, and a model's namespace without its last slash were taken for something else than a DMN model. **Upgrade
  note:** a file with such an import was rejected as a model; the framework integrations and build plugins read its
  tables alone, and now evaluate it through its graph where one of its decisions requires another or is no table and the
  model it imports is found with it. Its decisions then take the model's input data rather than their table's columns,
  and its generated classes change alike. Without the imported model, its tables are still read alone.

## [0.17.0] - 2027-01-01

A release of dependency updates: `praecepta-loader` depends on Apache POI 6.0.1, and the framework modules are built and
tested with the latest Spring Boot 4.2.1, Micronaut 4.10.28 and 5.2.11, and Quarkus 3.40.2.1 and 4.0.2.1. Spring Boot
4.2.1 and Quarkus 4.0.2.1 fix critical vulnerabilities that Praecepta does not pass on, but that an application on an
earlier 4.2 or 4.0 should update for. **Upgrade notes:** none; the code of the published modules is that of 0.16.0.

### Changed
- **The Spring Boot starter is built and tested with Spring Boot 4.2.1**, up from 4.2.0, whose Tomcat 11.0.27 has a
  critical vulnerability in its `RewriteValve` (GHSA-hjgg-fgrg-v37h); 4.2.1 manages Tomcat 11.0.30. Praecepta uses
  Tomcat in the starter's tests only and does not publish a dependency on it. An application gets its Tomcat from its
  own Spring Boot version: one on 4.2.0 should update too.
- **The Quarkus 4 extension is built and tested with Quarkus 4.0.2.1**, up from 4.0.1. 4.0.2.1 is an emergency release
  of Quarkus that fixes critical vulnerabilities. The extension uses Quarkus's HTTP server in its tests only and does
  not publish a dependency on it. An application gets its Quarkus from its own BOM: one on an earlier 4.0 should update
  too.
- **Dependencies updated:** `praecepta-loader` reads Excel files with Apache POI 6.0.1; the framework modules are built
  and tested with Micronaut 4.10.28, Micronaut 5.2.11 and Quarkus 3.40.2.1; the Gradle plugin is tested with Gradle
  9.9.4, which also runs the Plugin Portal build, and 8.14.9, the last 8.x; the build uses Surefire and Failsafe 3.7.0,
  Error Prone 2.54.0, japicmp 1.1.0, PIT 1.31.1, Checkstyle 14.6.0, the exec-maven-plugin 3.8.0, the
  maven-source-plugin 3.5.0, the maven-enforcer-plugin 3.8.0, the maven-invoker-plugin 3.11.0, the Maven Wrapper 3.4.0,
  the SonarCloud scanner 5.9.0 and the OSV scanner's reusable workflow 2.8.1; the ClusterFuzzLite image uses Temurin
  25.0.5.1, which fixes the vulnerabilities of OpenJDK's advisory of 17 November 2026, and a newer `base-builder-jvm`;
  the benchmarks use Jackson 2.23.1.

## [0.16.0] - 2026-12-18

The DMN TCK's own runner for Praecepta, and a stated threat model: `praecepta-tck` is published, so that the kit's
runner (`runners/dmn-tck-runner-praecepta` of dmn-tck/tck) reproduces Praecepta's results with the same scoring as its
build; the kit is run at its latest commit, `83608b1`, whose new decision service tests over imported models pass
(3,518 of 3,545 result nodes); and the security assurance case states the threats and risks of what a model may reach,
with the issues that mitigate them after 1.0. Build plugins and actions were updated (Maven 3.10.3, the GraalVM
native-maven-plugin 1.1.21, versions-maven-plugin 2.26.0, Dokka 2.3.1). **Upgrade notes:** none; the engine's API and
behaviour are unchanged.

### Added
- **`praecepta-tck` is published**, for the DMN TCK's own Praecepta runner (`runners/dmn-tck-runner-praecepta` of
  dmn-tck/tck), which the kit's maintainers asked for so that anyone can reproduce the results submitted to its site
  ([dmn-tck/tck#764](https://github.com/dmn-tck/tck/pull/764)). `PraeceptaTck.run` scores the test cases of one test
  file of the kit as the kit's results site counts them, with the same evaluation and comparison Praecepta's build runs
  the kit with, so both give the same results. The kit's runner gives, line for line, the `tck_results.csv` that
  `-Dtck.results` writes. The module is not for applications. The release now builds and publishes it, and Reproducible
  Central's buildspec must stop leaving it out from 0.16.0 ([releasing](docs/RELEASING.md#rebuilding-a-release)).
- **The threats and risks of what a model may reach, stated** in the security assurance case
  ([Threats and risks](docs/SECURITY-ASSURANCE.md#threats-and-risks)). A threat review covered the four DMN 1.5
  features Praecepta rejects because they let a model reach outside itself (external Java functions, PMML, imported
  values, XML Schema imports) and what Praecepta does today. For each risk it says whether it is countered, with the
  evidence, or residual, with the issue that mitigates it; for each rejected feature, what other engines suffered
  (among them a critical remote code execution through Camunda's FEEL external functions while they were disabled,
  GHSA-vx3p-v6cf-vfjw) and the design that would support it safely. The mitigations and the features are planned
  after 1.0 ([roadmap](docs/ROADMAP.md#after-10)): hardening in 1.3 ([#255](https://github.com/brunopacheco1/praecepta/issues/255) to [#258](https://github.com/brunopacheco1/praecepta/issues/258)), the
  features in 1.4 ([#259](https://github.com/brunopacheco1/praecepta/issues/259), [#245](https://github.com/brunopacheco1/praecepta/issues/245), [#250](https://github.com/brunopacheco1/praecepta/issues/250), [#260](https://github.com/brunopacheco1/praecepta/issues/260), [#246](https://github.com/brunopacheco1/praecepta/issues/246)) and PMML in 1.5
  ([#254](https://github.com/brunopacheco1/praecepta/issues/254)). *Users cannot expect* now says that the framework integrations let models loaded together import
  one another by namespace ([#257](https://github.com/brunopacheco1/praecepta/issues/257)). The conformance text no longer calls the rejection of external functions
  permanent. The website's security section says so in
  short and links here, and its roadmap shows the plans after 1.0.

### Changed
- **`praecepta-tck` runs the DMN TCK at `83608b1`**, its `master` of 17 December 2026, which adds two test cases of
  decision services whose inputs and output decisions are of imported models, one of them imported without a name
  ([dmn-tck/tck#753](https://github.com/dmn-tck/tck/pull/753)). **3,518 of 3,545 result nodes pass**; the 9 that fail
  and the 18 not supported are those of 0.15.0. The site's count is 3,412 of 3,439 test cases.

### Fixed
- **`praecepta-tck` gives a decision service the test case's inputs of imported models.** It looked them up by the
  test file's namespace and name, not by the parameter's name in the graph (`modelA.InputA`), so it invoked the service
  without them, and the kit's two new test cases got null. The engine was right: it names the parameters so.

## [0.15.0] - 2026-12-05

Praecepta for Kotlin, and a precise statement of what it implements of DMN 1.5: a null-safe API (JSpecify), Kotlin code
from the Maven and Gradle plugins, and a Kotlin DSL module, `praecepta-kotlin`; website guides for the Maven plugin,
Spring Boot, Micronaut and Quarkus; `PraeceptaEngine.evaluateOne`, and a decision graph that allocates 44 % less and is
7 % faster; a decision's logic of another type than the decision, and names that start with a FEEL keyword, reported;
the cases DMN 1.5 leaves open compared with Camunda and Drools; and benchmarks of Praecepta's three modes and of
Oracle GraalVM's native images. Praecepta is now stated as based on DMN 1.5, which is what clause 2.1 allows while it
rejects external functions, imported values and imports of anything but DMN models. **Upgrade notes:** two new
validation issues are errors, so a model that loaded before may now fail at `failOn = ERROR`: `CONFLICTING_TYPE_REF`
and `INVALID_NAME` (see *Changed*); a `switch` over `ValidationReport.Kind` must handle both; and Kotlin callers see
the API's nullness (see the first entry under *Added*).

### Added
- **A null-safe API for Kotlin and other tools** ([#104](https://github.com/brunopacheco1/praecepta/issues/104)).
  Every package of `praecepta-engine`, `praecepta-loader`, `praecepta-compiler` and `praecepta-integration` is
  `@NullMarked` with [JSpecify](https://jspecify.dev), and what may be null is `@Nullable`: a missing input (a
  binding's getter may return null), a decision's value and every FEEL value, a table's aggregation and an output's
  default value, `Severity.failOn`'s result, `Decisions.load`'s `failOn`, a validation issue's detail, an exception's
  report. Kotlin now sees `Any?` and `String` where it saw the platform types `Any!` and `String!`, so it reports a
  missing null check and a needless one; NullAway and IntelliJ check Java code the same way. JSpecify is an optional
  dependency, needed to compile Praecepta, not to run it: the engine still has no runtime dependencies, and an
  application does not get the jar, nor needs it, as Kotlin and javac read the annotations from the class files.
  The build plugins' new Java option `nullMarked` (`java { nullMarked = true }` in Gradle,
  `<java><nullMarked>true</nullMarked></java>` in Maven; false by default) annotates the generated classes too:
  input and output record components and a decision's value are `@Nullable`. It needs `org.jspecify:jspecify` on
  the project's compile class path ([Null safety in generated code](docs/INTEGRATIONS.md#null-safety-in-generated-code)).
  A test compiles Kotlin code against the engine and the generated classes, with and without the JSpecify jar, and
  fails if a type becomes a platform type again. **Upgrade note for Kotlin:** code that used a nullable value as
  non-null, such as `val value: Any = graph.evaluate(...)`, no longer compiles; Java code is unaffected.
- **Kotlin from the Maven and Gradle plugins** ([#105](https://github.com/brunopacheco1/praecepta/issues/105)).
  The new `language` setting (`JAVA` by default, or `KOTLIN`) generates Kotlin from the same tables and models:
  `data class`es for inputs, outputs and contexts, with a nullable property per value, `enum class`es for value
  lists, and an `object` per decision with `evaluate`, `engine()`, `validationReport()` and `decision()`. A
  single-hit table returns `DiscountOutput?` where Java returns an `Optional`, and a multi-hit table a `List`. A
  name that is one of Kotlin's hard keywords gets a trailing underscore (`in_`), as Java keywords do. The provider
  of the typed decisions is a class `ServiceLoader` creates, so the Spring Boot, Micronaut and Quarkus integrations
  find Kotlin decisions too. The code needs `praecepta-engine` and Kotlin's standard library alone. With the Kotlin
  plugin applied, the Gradle plugin adds its sources to the `main` source set's Kotlin sources; in Maven,
  `kotlin-maven-plugin` compiles them from the compile source root the plugin adds
  ([Kotlin in generated code](docs/INTEGRATIONS.md#kotlin-in-generated-code)). Each language's options go in a
  block of their own (`java { }`, `kotlin { }`), and a block of a language not in use fails the build. The
  Quarkus extensions' declared tables take `language` and `java.null-marked` too. Golden files pin the Kotlin
  output, and a test compiles each with the Kotlin compiler and evaluates it.
- **A Kotlin DSL, `praecepta-kotlin`** ([#106](https://github.com/brunopacheco1/praecepta/issues/106)). A new
  module builds engines in Kotlin code over the engine's builder, adding nothing to the engine:
  `praeceptaEngine<Customer, String> { hitPolicy = HitPolicy.FIRST; input("country") { it.country }; rule { "country"
  eq "PT"; "age" between 18..65; output("tier", "gold") }; output { it["tier"]!! } }`. Every setting and typed
  binding of the builder is there (`numberInput`, `dateInput`, `enumInput<Segment>`, `listInput`, `inputs { map }`,
  `allowedValues`, `outputPriority`, `defaultOutput`, `table(...)`, `failOn`), and every hit policy and aggregation,
  whose functions `output(sum = ..., count = ...) { ... }` takes. A rule's cells are FEEL unary tests, written from
  Kotlin values by typed helpers (`eq`, `ne`, `lt`, `le`, `gt`, `ge`, `between`, `interval`, `oneOf`, `noneOf`,
  `not`, `or`) that quote and escape strings and write numbers, dates, times and durations as FEEL literals.
  `@DslMarker` keeps a rule's block from reaching the engine's functions. It depends on `praecepta-engine` and
  Kotlin's standard library only, is compiled for Java 21 with every warning an error, checked by ktlint, and
  documented by Dokka on the website (`api/kotlin/`). Tests build each table with the builder and with the DSL and
  compare their results over a set of inputs ([Kotlin DSL](docs/INTEGRATIONS.md#kotlin-dsl)). Decision graphs are
  not in the DSL.
- **Website guides for the Maven plugin, Spring Boot, Micronaut and Quarkus**
  ([#206](https://github.com/brunopacheco1/praecepta/issues/206)), built like the Gradle plugin's and linked from the
  home page: [maven-plugin](https://bruno.pacheco.lu/praecepta/maven-plugin/),
  [spring-boot](https://bruno.pacheco.lu/praecepta/spring-boot/), [micronaut](https://bruno.pacheco.lu/praecepta/micronaut/)
  and [quarkus](https://bruno.pacheco.lu/praecepta/quarkus/). Each has a first working example, the settings, the
  beans or generated classes, the supported versions CI tests, native images, the sample applications, and a
  "Kotlin and null safety" section (JSpecify, `nullMarked`, `language`, the Kotlin DSL), which the Gradle page has
  now too. The website fills in the latest release's version on every guide page, not only the Gradle one.
  [docs/INTEGRATIONS.md](docs/INTEGRATIONS.md) stays the reference.
- **What Praecepta implements of DMN 1.5, for 1.0** ([#215](https://github.com/brunopacheco1/praecepta/issues/215)).
  [DMN conformance](docs/DMN-CONFORMANCE.md#conformance-claim) states it as DMN 1.5's clause 2.1 allows: "Software
  developed only partially matching the applicable compliance points may claim that the software was based on this
  specification but may not claim compliance or conformance with this specification". Praecepta is based on DMN 1.5:
  it implements clauses 6 to 10, listed by clause, but externally defined functions (Java and PMML), which it rejects
  for security, permanently; imported values ([#245](https://github.com/brunopacheco1/praecepta/issues/245)); and
  imports of anything but DMN models ([#246](https://github.com/brunopacheco1/praecepta/issues/246)). A claim of
  Conformance Level 2 needs the last two, and Level 3 is not possible while external functions are rejected. The
  evidence is the DMN TCK at the pinned kit commit: 3,514 of 3,541 result nodes pass, 18 are the external functions,
  and the 9 that fail are loan payments the kit states to about 15 digits, several of them off in their last digits,
  reported upstream ([#211](https://github.com/brunopacheco1/praecepta/issues/211)). The known deviations list the
  three, and the cases DMN 1.5 and the TCK leave open are recorded with what Praecepta does (#214). The statement
  applies from 1.0, which still waits for a test with a real use case
  ([#162](https://github.com/brunopacheco1/praecepta/issues/162)). The README, the website and the roadmap link it
  where they said a claim was planned and linked #120. A script run by
  the build and the release workflow (`.github/scripts/conformance_claim.py`) fails when the claim's TCK counts or
  kit commit differ from `praecepta-tck/RESULTS.md`, and [releasing](docs/RELEASING.md#releasing-a-version) says to
  check them before tagging.
- **Benchmarks of Praecepta's three modes** ([#222](https://github.com/brunopacheco1/praecepta/issues/222)):
  runtime loading (`DmnReader` or `DecisionGraph.read`, inputs as maps), the classes praecepta-maven-plugin
  generates (typed records), and those classes in a GraalVM native image. A plain `main` harness, `ModesHarness`,
  runs in all three, as JMH does not run in a native image, on the real table, a 1,000-rule mixed table and the
  credit decision graph. Each measurement is a fresh process: the time from process start to the first answer, then,
  after every answer is checked against runtime loading's and a warm-up, the mean and percentiles of N decisions; the
  peak resident memory and the size of the jar or executable. `run-benchmarks.sh` runs it as the `modes` suite, with
  `ModesBenchmark`, the same deciders under JMH, to check the harness against JMH, and `InputPathBenchmark`, which
  published runs left out. The suite builds the native image (the new `modes-native` Maven profile of
  `praecepta-benchmarks`) when it finds GraalVM, records GraalVM's edition and version in `environment.txt`, and
  skips the native mode, saying so, without it. A new `smoke` profile runs every suite at its smallest, to check it
  works. The on-demand Benchmarks workflow sets up GraalVM, so its runs include the native mode, and takes the
  `smoke` profile and a list of suites: `smoke` with `modes` checks the suite, native image included, in minutes.
  The `modes` suite adds about half an hour to a full run, now about 3.5 hours.
  The performance report shows the modes when a run has them. The suite measures throughput too: `ModesHarness
  --threads T` shares one decider among T threads (in the native image as well), and `ModesThroughputBenchmark` does
  the same under JMH for the JVM modes, with 1, 4 and 8 threads. The [published
  run](praecepta-benchmarks/results/2026-12-01-apple-m2-pro-full/modes/summary.md) (Apple M2 Pro, Java 25, GraalVM CE
  25.6) has the modes next to the full run: the native image answers its first decision in 7.2–94 ms from process
  start, against 155–349 ms on the JVM, and peaks at 62–66 MB of resident memory, against 220–426 MB; the generated
  classes take 110–476 ns per decision, 1.1–2.1× as fast as runtime loading, and the native image 1.2–1.5× as long as
  they; with 4 threads each mode makes 3.8–4.0× the decisions of 1. The README, the integrations guide, the website's
  home page and its performance report quote them. With 8 threads the harness and JMH differ by up to 1.5×, so the
  report marks those figures rough.
- **Benchmarks of Oracle GraalVM's native images: profile-guided optimisation and G1**
  ([#237](https://github.com/brunopacheco1/praecepta/issues/237)). With `ORACLE_GRAALVM_HOME`, the modes suite adds
  Oracle GraalVM's native images next to GraalVM Community's: its defaults, PGO (an instrumented build trained on
  the measured workload), G1 (Linux only) and both (`ORACLE_VARIANTS`). `summary.md` and the performance report set
  each against GraalVM Community's image as ratios. Run on the Apple M2 Pro
  ([`results/2026-12-05-apple-m2-pro-oracle-graalvm`](praecepta-benchmarks/results/2026-12-05-apple-m2-pro-oracle-graalvm),
  without G1, which macOS lacks): PGO takes 0.76–0.93× the time per decision of GraalVM Community's image, for
  1.12–1.37× its throughput with 8 threads, and brings the native image to 1.10–1.13× the generated classes' time
  on the JIT. Oracle GraalVM is not open source, so the headline figures stay on GraalVM Community.
- **Mutation testing that counts the DMN TCK, and the gaps it showed in the FEEL parser, `Node` and the DMN readers**
  ([#203](https://github.com/brunopacheco1/praecepta/issues/203)). The new profile `mutation-tck`, beside `mutation`,
  puts `praecepta-tck`'s `TckMutationTest` on PIT's class path, which evaluates the whole kit and fails on the first
  node `baseline.txt` has passing that no longer passes ([CONTRIBUTING.md](CONTRIBUTING.md#mutation-testing)). With
  it, survivors and mutants without coverage went, before and after the new tests: `FeelParser` 100 and 4 to 20 and
  0; `Node` 60 and 9 to 15 and 2; `FeelValues` 40 and 4 to 9 and 1; `CellParser` 35 and 1 to 19 and 1;
  `TemporalLiterals` 27 and 5 to 21 and 3; `ConversionFunctions` 26 and 3 to 20 and 2 (16 of them PIT's `register`
  lines); `ModelTypes` 28 and 1 to 16 and 0; `TableReader` 21 and 12 to 17 and 1; `ExpressionReader` 20 to 3;
  `ModelReader` 16 to 9; `BoxedTypes` 20 to 2. New tests cover what a caller would notice: `and` binding more
  tightly than `or`, function types of several parameters, context keys with `. / - *`, a range open at its end
  before `}` or a keyword, `<=` and `>=` of equal values, lists and contexts that compare as null, booleans not
  ordered, the `timezone` of a value at an offset; syntax errors' messages and every null's error; the parser's
  nesting bounds in any JVM (`FeelNestingTest`), and comparisons' bounds; the types and literals a FEEL tree gives;
  date and time literals and list tests in cells; defaults bound to their output's type; the types a model gives a
  table read alone or in a boxed expression; malformed boxed expressions and models named in their errors; the
  writer declaring every boxed part's type; and the memo of `Completeness.covered` and `TableAnalysis.covered`,
  which no table reached before. Two open cases join `docs/DMN-CONFORMANCE.md`: 41, a name that starts with a keyword
  or a built-in function's name, and 42, a string as a context type's key and a parameter of no known type; case 3
  now says what a range literal out of order or with a null end is in an expression. No bug was found.
- **`PraeceptaEngine.evaluateOne`, a single-hit table's output without the list**
  ([#208](https://github.com/brunopacheco1/praecepta/issues/208)). For a table whose hit policy selects one output
  at most (`UNIQUE`, `ANY`, `FIRST`, `PRIORITY`, or `COLLECT` with an aggregation), `engine.evaluateOne(input)`
  returns that output; if no rule matches, the default output if the table has one, else null, whatever the
  aggregation (`COUNT` included, as `evaluate` gives no count either). It throws `HitPolicyViolationException` and
  `InvalidInputException` as `evaluate` does, and `IllegalStateException` for `RULE_ORDER`, `OUTPUT_ORDER` and
  `COLLECT` without an aggregation, whatever the input. `evaluate` is unchanged. The classes the Maven and Gradle
  plugins generate for such a table call it (`Optional.ofNullable(ENGINE.evaluateOne(input))` in Java, the nullable
  result itself in Kotlin), and a decision graph uses it for such tables, so neither builds a list of one any more.
  The Kotlin DSL builds a `PraeceptaEngine`, so `evaluateOne` is there as it is, typed `O?`.

### Changed
- **A decision graph allocates 44 % less per evaluation, and is 7 % faster**
  ([#208](https://github.com/brunopacheco1/praecepta/issues/208)), with no change to the API. On the Apple M2 Pro
  with Temurin 25, `GraphBenchmark` went from 664 to 373 bytes and from 379 to 352 ns per evaluation (median of three
  runs of three forks each, before and after taking turns). On a platform thread, an evaluation reuses the thread's
  scratch space instead of allocating it: the graph's slots, its decision tables' matching rules, and the root of
  each FEEL evaluation (its environment, scope and shared state). Engines and graphs stay immutable and safe to share: the scratch space
  belongs to the thread. An evaluation takes it and gives it back in a `finally`, so one that fails halfway leaves
  nothing behind; one started on the same thread while it is taken (a decision service, a business knowledge model
  whose table invokes it again) allocates its own; and slots or a FEEL root whose scope a function value keeps (a
  decision whose value is `function(x) x + Step`) are not reused. The scratch space stays with its platform thread for
  the thread's life, holding no value of an evaluation: an application server that redeploys a web application in
  place, such as Tomcat, keeps the engine's classes loaded until its threads are renewed, while Spring Boot, Micronaut
  and Quarkus applications are unaffected. A virtual thread reuses nothing, as its scratch
  space would be made again for each thread: measured with the new `GraphVirtualThreadBenchmark`, which evaluates
  each decision on a new virtual thread, reusing it there cost 1,336 bytes per evaluation against 1,315 before,
  and skipping it 1,254 to 1,295. A decision table evaluated alone allocates its 32 bytes of matching rules as
  before, as looking up a thread's scratch space took longer than allocating them. The decision graph also uses
  the single result of single-hit tables (`evaluateOne`, above), and finds a decision's plan without allocating.
  The real table alone is unchanged: 32 bytes, and 195 against 187 ns, within the runs' error. On GraalVM's JIT
  (GraalVM CE 21), which removes more short-lived objects by itself, the graph went from 577 to 425 bytes and from
  361 to 346 ns; on a busy x64 desktop with OpenJDK 21, from 683 to 392 bytes, and a few percent slower.
- **A decision's logic that declares another type than the decision is reported**
  ([#213](https://github.com/brunopacheco1/praecepta/issues/213)), as DMN 1.5, 7.3.1, requires: "If an instance of
  Expression that defines the output of a Decision element includes a typeRef, the referenced type SHALL be the same
  as the type of the containing Decision element". Where a decision's variable and its literal expression, decision
  table or other boxed expression (context, invocation, function definition, relation, list, conditional, `for`,
  `some`, `every`, filter) both declare a `typeRef`, and they are not the same type, the graph's validation report has
  a new kind, `CONFLICTING_TYPE_REF`, an ERROR, as the other "SHALL" violations of a model are. It names the decision,
  the expression and both types: `decision 'Greeting' declares the type 'string', but its literal expression declares
  'number'; ...`. Types are compared as the reader resolves them, through the item definitions: `number` and an item
  definition `tNumber` of base type `number` are the same type, whatever its allowed values. The decision is still
  evaluated, its value bound to its variable's type. `DmnReader` notes the conflict on the decision
  (`DecisionModel.Decision.typeRefConflict()`, with a new record `DecisionModel.TypeRefConflict`) or, for a decision
  table, on the table (`DecisionTable.typeRefConflict()`), whose own report has it: so a table read alone
  (`DmnReader.read`, `readAll`), and the tables of a file the plugins and integrations evaluate one by one, without a
  graph, report it too. Both are new record components; the existing constructors are kept. A decision table's single
  output that declares no type is now of its decision's type where the decision and the `decisionTable` element
  declare different ones, not of the table's `typeRef`, as the table's value is bound to the decision's type
  (10.3.2.9.4). This was the one known deviation from DMN 1.5 besides external functions
  ([DMN conformance](docs/DMN-CONFORMANCE.md), case 40). No model of the DMN TCK has such a conflict, and a test of
  `praecepta-tck` checks it. **Upgrade note:** a model whose logic declares another type than its decision loaded
  before, and now fails at `failOn = ERROR`, the default of the build plugins and framework integrations, and of
  `DecisionGraph.builder().failOn(Severity.ERROR)`. Make the two `typeRef`s name the same type, or remove the
  expression's. Such a table's single output, read before as of the table's type (a number, say), is now of the
  decision's (a string). A `switch` over `ValidationReport.Kind` without a `default` branch
  must handle the new kind.

- **A name that starts with a FEEL keyword is reported**, as DMN 1.5, 10.3.1.4, requires: "A name start (grammar
  rule 26) SHALL NOT be a literal terminal symbol." A decision graph's validation report has a new kind,
  `INVALID_NAME`, an ERROR, for an input data, decision, business knowledge model, item definition component or
  context entry whose name starts with a keyword (`for x`, `in stock`, `if any`), quoting 10.3.1.4 and naming the
  element and the keyword. A later word may be a keyword (`date of birth`), and `not`, `date`, `time` and `duration`,
  which are also built-in functions' names, may start a name. The model is still evaluated. The new
  `FeelExpression.keywordStart(name)` gives the keyword a name starts with. FEEL's parser no longer reads `of` or
  `external` as a name's first word, as a list cell's variable for instance; inside a name they are kept
  (`Applicant.Date of Birth`). No model of the DMN TCK has such a name, and its results
  are unchanged ([DMN conformance](docs/DMN-CONFORMANCE.md), case 41, whose keyword half DMN 1.5 decides).
  **Upgrade note:** a model with such a name loaded before, and now fails at `failOn = ERROR`, the default of the
  build plugins and framework integrations, and of `DecisionGraph.builder().failOn(Severity.ERROR)`. Rename the
  element so that its name does not start with a keyword. A `switch` over `ValidationReport.Kind` without a `default`
  branch must handle the new kind.
- **The cases DMN 1.5 leaves open, checked again and compared with Camunda and Drools**
  ([#214](https://github.com/brunopacheco1/praecepta/issues/214)). [DMN conformance](docs/DMN-CONFORMANCE.md) records,
  for each of the 24 open cases, that the TCK's `master` has no new test for any of them, and what Camunda 8
  (dmn-scala 1.12.7) and Drools 10.2.0 give on the same models. All three engines agree on six (cases 1, 7, 8, 11, 22
  and 32), which is the behaviour in practice; where they differ, the case keeps Praecepta's choice and says why.
  `ConformanceCasesTest` pins Praecepta's choice in each case, so it cannot change unnoticed. Case 12 now says that an empty string matches a cell that names it. No
  behaviour changes.

### Fixed
- **A table or decision named after a built-in type compiles** (`String`, `Override`, `Object`, `Boolean`,
  `Integer`, `List`, `Map`, `Any`, `Unit`...). The class of that name, generated in the package, shadowed the type
  that the generated Java and Kotlin named by its simple name, so the build failed. The generated sources now write
  every JDK and Kotlin type fully qualified: `java.lang.String`, `@java.lang.Override`, `kotlin.String`, `kotlin.Any`.
  A Kotlin class named `Nothing` would still shadow `kotlin.Nothing` in the package's own code, silently, so the
  compiler refuses a table or decision that generates it, asking to rename it. Two names that become one name
  (`"ES"` and `"es"` in a value list) are now reported as Kotlin names, not as Java names, in a Kotlin build.
- **The Gradle plugin rejects a language block for the language not in use**, as the Maven plugin and the Gradle
  plugin's guide do: an empty `java { }` with `language = "KOTLIN"`, or `kotlin { }` with `JAVA`, was ignored, and
  now fails with Maven's message (`'java' applies only when 'language' is JAVA, not KOTLIN`).
- **`language = "KOTLIN"` without the Kotlin JVM plugin fails `generatePraecepta`**, saying so; the Gradle plugin
  wrote `.kt` files that nothing compiled.
- **An output strategy that converts an output to null fails clearly.** `evaluateOne` returned null, which reads as no
  rule matching, and `evaluate` threw a bare `NullPointerException`. Both now throw an `IllegalStateException` that
  names the strategy and the rule (or the default output): when the engine is built, for an output that reads no
  input, and on the evaluation that selects the rule, for one that does. `OutputStrategy.transform` may not return
  null, as its documentation said.
- **One type spelt with and without a namespace prefix is no `CONFLICTING_TYPE_REF`** (`tFn` and `dmn:tFn`): where
  Praecepta could not read the type, such as a function item that takes a function of its own type, the two
  `typeRef`s were reported as a conflict. Names equal once the prefix is stripped are now the same type.
- **A model written as DMN reads back as it was written**, when a FEEL text of the model holds a name that `DmnWriter`
  would give an item definition of its own, such as `decision_3_input_0_list` for a decision table's list column.
  Read back, that item definition became a type of the model, which the text named, so writing the model again gave
  other ids and item definitions. The writer now leaves such names to the texts and takes the next free one
  (`decision_3_1_input_0_list`). Found by the scheduled fuzzing run.
- **A duration divided by a number so small that the quotient is beyond what a number holds** (`duration("PT1H") /
  1e-6170`) gives null, as FEEL's arithmetic does for any result out of range; it threw a `NullPointerException`.
  Found while making the engine's internals null-correct
  ([#104](https://github.com/brunopacheco1/praecepta/issues/104)).
- **A range open at its end, compared with another value** (`[1..10[ = [1..10[`, `5 in [1..10[ = true`), parses, as
  `[1..10) = [1..10)` does ([#233](https://github.com/brunopacheco1/praecepta/issues/233)). The `[` after the range's
  end was read as a filter, whose condition `= [1..10[` is a unary test, so the expression was a syntax error. In a
  range's end, a `[` before a comparison now ends the range; elsewhere it is still a filter. Found while triaging the
  mutation survivors of [#203](https://github.com/brunopacheco1/praecepta/issues/203).
- **A list column's cell whose element variable is a keyword** (`some in in ? satisfies in > 1`) is rejected, as FEEL
  rejects it ([#233](https://github.com/brunopacheco1/praecepta/issues/233)). The fast path that reads a list
  column's cells took any name as the variable, a keyword, an operator's word or a qualified name (`x.y`) included;
  it now takes only a word FEEL reads as a name there.


## [0.14.0] - 2026-12-02

Quality and speed: the build plugins' typed decisions as beans of the framework modules, a decision graph 2.5 times
faster, models that import one another in a cycle, the DMN TCK at 3,514 of its 3,541 result nodes, an API
compatibility check in the build, framework modules tested at both ends of their lines, and stricter code scanning.
The benchmarks now cover decision logic beyond a decision table, and the website has a performance report.
**Upgrade note:** a FEEL expression's time in a zone with one fixed offset (`Etc/UTC`) is now a `ZonedTime`; see
the first entry under *Fixed*.

### Added
- **`FeatureBenchmark`** in `praecepta-benchmarks` ([#147](https://github.com/brunopacheco1/praecepta/issues/147)):
  the latency and allocation of one decision of seven models of decision logic beyond a decision table, in
  Praecepta, Camunda and Drools. The models cover business knowledge models, a boxed context, a boxed relation,
  FEEL over a list of structured input, string and date built-ins, and the boxed filter, iterator, quantifiers and
  conditional of DMN 1.4. Each engine is checked against the model's answers computed in plain Java before it is
  timed; an engine that cannot evaluate a model (Camunda on the DMN 1.4 boxed expressions) is shown as not
  supported. `run-benchmarks.sh` runs it as the `features` suite, and `SUITES=...` now limits a run to the suites
  it names. A full run takes about 3 hours instead of 2.5.
- **An API compatibility check in the build** ([#159](https://github.com/brunopacheco1/praecepta/issues/159)).
  `mvn verify` compares each published module's public API with the same module of the last release
  (`praecepta.api.baseline` in the parent POM, 0.13.0 now) using [japicmp](https://siom79.github.io/japicmp/),
  and writes the report to `target/japicmp`. Until 1.0 it only reports: CI lists each module's changes in
  the job summary and warns about incompatible ones, so that every API break is seen and noted here. From
  1.0 it will fail the build on an incompatible change outside a major version.
- **Each framework module is tested at the oldest and the latest version of its line**
  ([#165](https://github.com/brunopacheco1/praecepta/issues/165)), as the
  [support policy](GOVERNANCE.md#what-is-supported) says. The new `Framework versions` workflow compiles each
  module as it is released, then runs its tests on the oldest framework version it supports and on the latest
  of the line, read from Maven Central. It runs weekly and on every change to a module. The oldest versions are
  Spring Boot 4.0.0, Micronaut 4.6.0 and 5.1.0 (platform versions), and Quarkus 3.40.0 and 4.0.0;
  [docs/INTEGRATIONS.md](docs/INTEGRATIONS.md) has them with the vendors' support dates. The weekly run also
  opens an issue for a framework major that no module supports, and Dependabot no longer proposes a Spring Boot
  major as a version bump.
- **Typed decisions in a framework application**, documented
  ([#191](https://github.com/brunopacheco1/praecepta/issues/191), first part). A new section of
  [docs/INTEGRATIONS.md](docs/INTEGRATIONS.md#typed-decisions-in-a-framework-application) shows how a Spring Boot,
  Micronaut or Quarkus application uses the classes the build plugins generate: called directly, or declared as a
  typed engine bean (a Spring `@Bean`, a Micronaut `@Factory`, a Quarkus `@Produces`), which is injected by its type
  beside the framework module's map engines. It says when to choose the generated classes and when the map engines.
  Each framework module has a test that injects such a bean, and the README and the website point to the section.
- **The framework modules make the build plugins' typed decisions beans**
  ([#191](https://github.com/brunopacheco1/praecepta/issues/191)). Each decision a plugin compiles is now a
  `TypedDecision<I, O>`, generated beside its classes (`Discount.decision()`, `MonthlyLimit.decision()`), and the
  plugins list them in `META-INF/services` through a provider per compiled file (`DiscountDecisions`). The Spring
  Boot, Micronaut and Quarkus modules read that list and register each as a bean of its full generic type, and a
  decision table's typed engine (`PraeceptaEngine<DiscountInput, DiscountOutput>`) too, qualified by the decision's
  name and injectable by type alone, beside the map engines. Spring AOT and Quarkus register them at build time, and
  the native test applications inject them. The report endpoints list them under `typed`. New public API in the
  engine: `TypedDecision` and `TypedDecisions`; in `praecepta-compiler`: `CompiledTable.providerClass()` and
  `TypedDecisionsServices`; in `praecepta-integration`: `TypedDescriptions`; in the Spring Boot starter,
  `PraeceptaAutoConfiguration.TYPED_BEAN_PREFIX` and `TYPED_ENGINE_BEAN_PREFIX`, and a constructor of its
  `PraeceptaEndpoint` that takes the typed decisions; in the Micronaut modules, a constructor of `PraeceptaEndpoint`
  that takes the `BeanContext` they are read from. A decision whose class would take the name of its file's provider
  is refused when it is compiled, as two decisions of one class name are. See
  [typed decisions in a framework application](docs/INTEGRATIONS.md#typed-decisions-in-a-framework-application).
- **Tests where coverage was thin** ([#151](https://github.com/brunopacheco1/praecepta/issues/151)). The Spring Boot
  starter's AOT processor showed no coverage although a test exercises it: the test runs in Spring's forked class
  loader, which JaCoCo left out; the starter now measures it, and a test covers a decision found ahead of time but
  not at startup. New tests for the compiler's configuration mistakes, imports found by namespace, a table compiled
  alone for a missing import and a model with nothing to evaluate (branch coverage of `TableCompiler` 76 % to 84 %,
  of `GraphCompiler` 76 % to 90 %); the Gradle plugin compiling two tables of one file alone (72 % to 79 %); the
  Quarkus build step's tables; and in the engine, FEEL tree comparison (`feel.Node`, 44 % to 79 %), the element each
  decision logic names (`DecisionLogic`, 0 % to every kind), FEEL type components and conformance, and how a table
  read alone types a computed column.
- **Mutation testing of FEEL, DMN reading and the decision graph** ([#150](https://github.com/brunopacheco1/praecepta/issues/150)),
  and tests for the gaps it showed. PIT ran on the whole `feel` package (2,979 mutants, 76 % killed) and `dmn`
  package (810, 76 %), on the decision graph's classes, and on the table engine with the property-based tests
  (1,369, 93 %, against 91 % without them in 0.12). New tests cover what a caller would notice: FEEL's string, list
  and numeric functions at their edges (positions, regular expression flags and back-references, rounding scales,
  the statistics' list sizes), the types a graph gives decisions in a cycle or behind a blocked expression and
  through business knowledge models and decision services, reports no test reached (invalid FEEL in a business
  knowledge model built in code, a computed column of another type, a decision service evaluating input data), the
  types a model gives untyped columns and outputs, and `TableAnalysis`'s column with no valid value, which had no
  test at all. It also found the `substring` bug below. The survivors left are equivalent (a faster path, a
  memo, a cap applied twice) or PIT's ([CONTRIBUTING.md](CONTRIBUTING.md#mutation-testing)).
- **Tests that every built-in function counts its work against an evaluation's bound**
  ([#202](https://github.com/brunopacheco1/praecepta/issues/202)). An evaluation stops at a million steps
  ([SECURITY-ASSURANCE.md](docs/SECURITY-ASSURANCE.md)), and the functions that walk a list or a context count their
  work, but for 19 of them (`append`, `concatenate`, `sort`, `flatten`, `split`, `string join`, the context
  functions...) no test failed if one stopped counting. Each is now tested on a long value, once within the bound
  and twelve times beyond it, and so is a regular expression that backtracks without end on a long string, which
  stops at the bound instead of holding the thread.

### Changed
- **Benchmark numbers from the 0.14 code** ([#147](https://github.com/brunopacheco1/praecepta/issues/147)). The
  README and the website quote the [run of 2026-12-01](praecepta-benchmarks/results/2026-12-01-apple-m2-pro-full/summary.md)
  on an Apple M2 Pro with Java 25, instead of the run of 2026-11-07 on Praecepta 0.2. One decision of the real
  119-rule table takes 0.21 µs (0.19 µs on 0.2), one of 1,000 mixed rules 0.49 µs (0.64 µs), and the first decision
  in a fresh JVM 101 ms (76 ms). Both now also give the decision requirement graph (12–15× ahead of Camunda and
  Drools) and the [feature models](praecepta-benchmarks/results/2026-12-01-apple-m2-pro-full/features/summary.md)
  (2–51× ahead), where the lead is smaller than on decision tables. The website has a new
  [performance report](https://bruno.pacheco.lu/praecepta/performance/): the run's latency, memory, threads and
  start-up as charts and tables, which `site/performance/make_page.py` generates from its results.
- **Stricter code scanning** ([#193](https://github.com/brunopacheco1/praecepta/issues/193)). CodeQL runs
  GitHub's `security-and-quality` queries instead of the default ones. Beyond SonarCloud's quality gate, a pull
  request with any open SonarCloud issue now fails, with each issue shown at its line; one whose rule does not
  fit is marked "won't fix" in SonarCloud with the reason. The 68 code smells SonarCloud reported are fixed, among
  them the tests' assertions on exceptions, which now make one call each, and the TCK export's line-break
  pattern, which no longer backtracks for long on a long run of spaces. [CONTRIBUTING.md](CONTRIBUTING.md#code-style)
  says what the checks require. [docs/SECURITY-ASSURANCE.md](docs/SECURITY-ASSURANCE.md#what-one-maintainer-cannot-provide)
  records why three Scorecard checks stay below their maximum while Praecepta has one maintainer.
- **A decision graph allocates about a sixth of what it did, and evaluates about 2.5 times faster**
  ([#157](https://github.com/brunopacheco1/praecepta/issues/157)). `GraphBenchmark` (a literal expression,
  `CreditLimit / 12`, over two decision tables) went from about 3.9 KB and 1.2 µs to 680 bytes and 0.45 µs per
  evaluation. Most of it was FEEL's division: the JDK divides to 34 digits through `BigInteger`s. A number of up to
  18 digits divided by one of up to 9 is now divided with longs, to the same result, scale included; a property
  test compares the two. A table's computed outputs are read without a map built for them, and each FEEL
  evaluation allocates one object fewer. Single tables allocate as before. Also: a table with the ANY hit policy
  compares its rules' outputs once, and `BitsetIndex`'s dense-only `or` and `isSubset` are renamed, as `Masks`
  has methods of those names for masks of either form.
- **Upgrade note: `praecepta-micronaut4` needs Micronaut 4.6 or later, and `praecepta-micronaut5` Micronaut 5.1 or
  later** (platform versions). They were said to support Micronaut 4 and 5 as a whole, but their bean definitions,
  written by the compiler of Micronaut 4.10 and 5.2, are not read by older runtimes: on Micronaut 4.5 the beans were
  missing, and on 5.0 the `Decisions` bean could not be created. Nothing changed in the modules; this states what
  they always needed ([#165](https://github.com/brunopacheco1/praecepta/issues/165)).
- **The longest classes and methods are split** ([#152](https://github.com/brunopacheco1/praecepta/issues/152)), with
  no change in behaviour, API or performance. `ColumnIndex` (1,282 lines) keeps what evaluation uses; the text that
  describes a column's classes in the validation report moved to `ClassDescriptions`, and which cells accept a class
  to `ClassSemantics`. The compiler's `TableCompiler.validate` and `GraphCompiler.compile`, `DecisionsLoader.load`,
  the Quarkus build steps that make the beans, and the methods SonarCloud found too complex (in `GraphTypes` and
  `FeelParser`) are split into named steps. The evaluation benchmark gives the same latency and allocation before
  and after.

### Fixed
- **Five more DMN TCK checks pass: 3,514 of 3,541** ([#211](https://github.com/brunopacheco1/praecepta/issues/211)).
  - **Models that import one another in a cycle are read.** A model that imports itself, directly or through the
    models it imports, was rejected; DMN 1.5 allows it (the TCK's `1159-prefix-imports`, tests 16 to 18). Each model
    reads the others' elements and types; a cycle of *decisions* across models is still reported. The import that
    closes the cycle holds a model of that namespace with no elements (`DecisionModel.Import`), which stands for the
    model read: the new `DecisionModel.importedModels()` gives, by namespace, every model the imports reach, the model
    read for each, wherever the cycle closes. The Maven and Gradle plugins compile such models too, each imported
    model's file naming the elements of the model read (the new `DmnWriter.write(DecisionModel, Map)`).
  - **A time in a zone with one fixed offset keeps its zone id in FEEL** (`1116-feel-time-function`,
    `0103-feel-is-function`). `string(time("00:01:00@Etc/UTC"))` is `"00:01:00@Etc/UTC"`, and
    `is(@"23:00:50@Etc/GMT", @"23:00:50Z")` is false. Such a time still equals, compares and subtracts as the time
    at its offset (DMN 1.5, Table 72), and cells and inputs are still read at their offset. Its `time offset` is that
    offset (`PT0S` in `Etc/UTC`) and its `timezone` the zone id, as for a date and time in that zone, and a table
    with the ANY hit policy takes `00:01:00@Etc/UTC` and `00:01:00Z` from two rules as the same output.
    **Upgrade note:** a FEEL expression's time in such a zone (`time("…@Etc/UTC")`, `@"…@Etc/UTC"`, one plus a
    duration, `time(date and time(…@Etc/UTC))`) is now a `ZonedTime`, not an `OffsetTime`, and an output that
    computes one is written `00:01:00@Etc/UTC`, not `00:01:00Z`. Generated classes still read it as an `OffsetTime`.
    `FeelTemporals.timeIn` keeps the zone id likewise.
  - The 9 left are the loan payments the kit states as a `double` computes them.
- **`substring` refuses a start position just past the end of the string** ([#150](https://github.com/brunopacheco1/praecepta/issues/150)).
  `substring("abc", 4)` was `""`, though `substring("abc", -4)` was null with an error and the error said positions
  run from 1 to 3. It is now null with that error too, and `substring` of the empty string says that it takes no
  start position. Mutation testing found it; the DMN TCK has no such case, and its results are unchanged.
  `sublist`, `insert before`, `remove` and `list replace` likewise say that the empty list has no position, where
  they said it took one "from 1 to 0, or -1 to -0" ([#201](https://github.com/brunopacheco1/praecepta/issues/201)).
- **A decision table within a boxed expression may read a property of a date, time or duration**
  ([#179](https://github.com/brunopacheco1/praecepta/issues/179)), as a decision's own table does: an input column
  `Birth.year` in a context entry's table is computed as FEEL reads it (DMN 1.5, Table 65). It was an
  `UNSUPPORTED_FEATURE` error that kept the decision from being evaluated. A property FEEL does not give the value
  (`Birth.hour` of a date) is a `TYPE_MISMATCH` in both places, and its message now says that the value has no such
  property, instead of that FEEL reads it.
- **A table reads a property of a date, time or duration given to an input of no declared type**
  ([#219](https://github.com/brunopacheco1/praecepta/issues/219)). Where the model does not declare an input's
  type, a column or a cell that read `Birth.year`, in a decision's own table or in one within a boxed expression,
  read null from a `LocalDate`: only a context's entry `year` was found. It now reads the property as FEEL does
  (DMN 1.5, Table 65), and still a context's entry of that name. The new `FeelExpression.property(value, name)`
  gives such a property.
- **A generated class reads a computed time in a zone with one fixed offset as an `OffsetTime`**
  ([#219](https://github.com/brunopacheco1/praecepta/issues/219)). Since FEEL keeps the zone id of such a time
  (#211, above), the Maven and Gradle plugins gave a time output a `ZonedTime` component where an output entry
  computed it from a literal in such a zone
  (`time("23:59:00@Etc/UTC") + duration("PT1M") * minutes`). Such a literal now counts as the time at its offset,
  as it already did in a cell or an output value, so the component is an `OffsetTime`.

## [0.13.0] - 2026-11-29

Firmer builds and the next framework majors: modules for Quarkus 4 and Micronaut 5, the framework modules named
after the major they support, four fixes, of which two for models that could overflow the stack, the DMN TCK at its
latest test cases (3,509 of its 3,541 result nodes pass), and CI that no longer fails on a download.
**Upgrade note:** the framework modules have new artifactIds; see the first entry under *Changed*.

### Added
- **`praecepta-micronaut5`, the module for Micronaut 5** ([#94](https://github.com/brunopacheco1/praecepta/issues/94)),
  beside `praecepta-micronaut4`, as the [support policy](GOVERNANCE.md#what-is-supported) has a new framework major
  get a module of its own. It does what `praecepta-micronaut4` does, with the same settings, beans and endpoint.
  Micronaut 5 needs Java 25, so this module alone does: it is compiled for Java 25 and built on JDK 25, and the
  project's baseline stays Java 21. Its classes are in `io.github.brunopacheco1.praecepta.micronaut5`. CI builds a
  Micronaut 5 application with it as a native executable.
- **`praecepta-quarkus4`, the Quarkus extension for Quarkus 4** ([#167](https://github.com/brunopacheco1/praecepta/issues/167)),
  with `praecepta-quarkus4-deployment`, beside `praecepta-quarkus3`, as the
  [support policy](GOVERNANCE.md#what-is-supported) has a new framework major get a module of its own. It does
  what `praecepta-quarkus3` does, with the same configuration and beans, and builds the beans with Quarkus 4's
  services (`ServiceRegistrar`), which replace the bytecode recorders Quarkus 4 deprecates. Its classes are in
  `io.github.brunopacheco1.praecepta.quarkus4`. CI builds a Quarkus 4 application with it as a native executable.

### Changed
- **The framework modules are named after the framework major they support**
  ([#163](https://github.com/brunopacheco1/praecepta/issues/163)), as the
  [support policy](GOVERNANCE.md#what-is-supported) says, so that a later major can get a module of its own.
  **Upgrade note:** change the `artifactId` in your build. Nothing else changes: the Java packages, the configuration
  keys and the bean names are the same. The old coordinates end at 0.12.0.

  | Before | Now |
  |---|---|
  | `praecepta-spring-boot-starter` | `praecepta-spring-boot4-starter` |
  | `praecepta-micronaut` | `praecepta-micronaut4` |
  | `praecepta-quarkus` | `praecepta-quarkus3` |
  | `praecepta-quarkus-deployment` | `praecepta-quarkus3-deployment` |
- **CI tests on the JDKs the support policy names** ([#164](https://github.com/brunopacheco1/praecepta/issues/164)):
  Java 25, the latest long-term-support release, which builds the release, and Java 21, the baseline. Java 27
  is no longer tested. Each native application is built once, on GraalVM for the higher of Java 21 and its
  framework's baseline.
- **The DMN TCK runs at upstream `22f109c`** ([#148](https://github.com/brunopacheco1/praecepta/issues/148)),
  with two more test cases: `1159-prefix-imports` and `1162-import-same-name`, 30 result nodes. 3,509 of 3,541
  pass (99.1 %). Three fail: models that import one another in a cycle, which Praecepta refuses, now a
  [known deviation](docs/DMN-CONFORMANCE.md#known-deviations). The kit's runner gives a test case's value to a
  decision of an imported model, and evaluates a result node of one.
- **Built and tested with the frameworks' latest releases** ([#188](https://github.com/brunopacheco1/praecepta/pull/188)):
  Spring Boot 4.2.0, Micronaut 4.10.25 and 5.2.8, Quarkus 3.40.2 and 4.0.1. The Gradle plugin's functional tests run
  on Gradle 8.5 to 9.9.
- **Native builds only for what a pull request concerns** ([#185](https://github.com/brunopacheco1/praecepta/pull/185)):
  a pull request builds natively only the framework applications its changes concern (all of them on main, weekly
  and on demand), and each test application is named after the framework major it tests (`quarkus3-app`,
  `micronaut5-app`, ...).
- **The documentation says what each framework module adds to its framework**
  ([#182](https://github.com/brunopacheco1/praecepta/pull/182)): when it validates the tables, how an engine is
  injected, its report endpoint, how an invalid table fails, Excel and CSV, dev mode and native images, side by side
  in [INTEGRATIONS](docs/INTEGRATIONS.md#what-each-module-adds-to-its-framework). The statements the 0.12 review left
  unverified are checked ([#158](https://github.com/brunopacheco1/praecepta/issues/158)): a corrected build time,
  Reproducible Central's rebuilds, and four cases of [DMN conformance](docs/DMN-CONFORMANCE.md) made precise.
- **A failed download no longer fails a CI build** ([#161](https://github.com/brunopacheco1/praecepta/issues/161)):
  Maven retries failed requests (`.mvn/maven.config`, local builds included); CI runs a build that failed on
  an unresolved artifact once more, and restores the Maven repositories, the test projects' included, from a
  cache that only main saves, so a pull request that changes a POM downloads only what is new. The release
  still resolves everything from Maven Central.

### Fixed
- **A decision table used in several places of a model is written with ids of its own in each**
  ([#155](https://github.com/brunopacheco1/praecepta/issues/155)). A model built in code that used one
  `DecisionTable` instance twice in boxed expressions (two elements of a list, or two decisions) was written by
  `DmnWriter.write(model)` with the same ids twice, which is not valid DMN. Models read from a file were not
  affected: the reader makes one instance per table.
- **A boxed expression nested deeply in code no longer overflows the stack when a graph is built**
  ([#153](https://github.com/brunopacheco1/praecepta/issues/153)). A `DecisionLogic` built in code, such as a
  context in a context 50,000 levels deep, threw `StackOverflowError`. It is now reported as an invalid
  expression that nests more than 300 levels, as a FEEL expression is. A DMN file could not do this: the reader
  stops at 32 levels.
- **A DMN file whose boxed expression nests thousands of levels no longer overflows the stack**
  ([#178](https://github.com/brunopacheco1/praecepta/issues/178)). On Java 21, `DmnReader.readModel` read contexts
  nested 5,000 levels deep by recursion until it threw `StackOverflowError`. The reader now sets the XML parser's
  element depth limit (`jdk.xml.maxElementDepth`) to 100 on every JDK, the limit Java 24 and later set by
  themselves, so a file reads the same on each and a deeper one is refused before anything reads into it.
  `DmnWriter.write(model)` refuses a model whose boxed expression nests more than 100 levels, which no reader could
  read back, and no longer overflows the stack on one built in code.
- **The reasons a decision graph gives for what it cannot evaluate are consistent**
  ([#154](https://github.com/brunopacheco1/praecepta/issues/154)). A decision without logic that also requires
  what the model does not have now gives that reason, the first one found, not "it has no decision logic". An
  invocable that cannot be evaluated is named one way in every reason: "requires business knowledge model 'X'" and
  "requires decision service 'X'", where some said "a business knowledge model" or "a decision service". No decision
  gives another value: the other fixes of the issue remove traps in the analysis that no model reached.

## [0.12.0] - 2026-11-27

A hardening release, with no new DMN features: four fixes, of which two for files that could hang the reader or
overflow the stack, simpler code, shorter documentation and more tests. The plan to grow Praecepta into a DMN 1.5
engine one layer per release is finished, so the code and the documentation no longer speak of planned releases. Of
the DMN TCK's 3,511 result nodes, 3,482 pass, as in 0.11 ([RESULTS.md](praecepta-tck/RESULTS.md)). Read *Changed*
before upgrading if you call `UnsupportedFeatureException.release()` or `issue()`, or construct
`FeelExpression.Unsupported`.

### Added
- **A user guide**, [docs/GUIDE.md](docs/GUIDE.md): cells, typed columns, list inputs, hit policies, validation, DMN
  files and decision requirement graphs, which the README held before.
- **C4 diagrams** in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): system context, containers, components and code,
  and sequence diagrams of the main flows.
- **`GraphBenchmark`** in `praecepta-benchmarks`: the latency of one decision of a decision requirement graph, in
  Praecepta, Camunda and Drools. [praecepta-benchmarks/README.md](praecepta-benchmarks/README.md) describes every
  benchmark.

- **Mutation testing, on demand.** The Maven profile `mutation` of `praecepta-engine` runs [PIT](https://pitest.org)
  on the classes you name ([CONTRIBUTING.md](CONTRIBUTING.md#mutation-testing)). Its first runs on the table engine
  and the decision graph led to about 60 new tests.
- **A test of the engine's package layers** (`LayeringTest`, with ArchUnit): `feel`, `beans` and `dmn` do not depend
  on the root package.
- **An export for the DMN TCK results site.** `mvn -pl praecepta-tck -am test -Dtck.results=<dir>` writes
  `tck_results.csv` and `tck_results.properties` in the format the [site](https://dmn-tck.github.io/tck/) reads
  ([how to publish](praecepta-tck/README.md#publishing-results-on-the-dmn-tck-site)).

### Changed
- **`praecepta-tck` scores every result node through the decision requirement graph only.** The evaluators that
  evaluated one decision on its own, and the per-release feature areas, are gone: no node needed them. The scores are
  unchanged, and [RESULTS.md](praecepta-tck/RESULTS.md) no longer has a separate decision-table score.
- **`UnsupportedFeatureException` no longer names a release.** `release()` and `issue()` are removed, and its
  constructor takes only the message. **Upgrade note:** both methods returned null and 0 for everything Praecepta
  0.11 rejects but an import read without the models it imports; tell an unsupported model from an invalid one by the
  exception's type, as before.
- **`FeelExpression.Unsupported` is `record Unsupported(String feature)`.** Its `release` and `issue` components and
  `planned()` are removed.
- **Messages no longer speak of planned releases.** A literal expression with `importedValues` is rejected with
  `... imports values (importedValues), which Praecepta does not read`. A model that imports another, read without
  it, no longer cites an issue number. The line the framework integrations and the build plugins log for a file
  whose tables they load alone always ends `which uses what Praecepta does not evaluate: ...`.
- **The engine's largest classes are split by concern**, with no change in behaviour or public API:
  `PraeceptaEngine`, `GraphAnalysis`, `DmnReader` and `DmnWriter` now delegate to package-private classes
  ([where to start reading](docs/ARCHITECTURE.md#praecepta-engine)). Evaluation is as fast as before.
- **A support policy** in [GOVERNANCE.md](GOVERNANCE.md#what-is-supported): one version for all modules, Java 21 as
  the baseline until 1.0, and one major line of each framework per module. It names what 0.13 changes: the framework
  modules are renamed after the framework major they support.
- **The documentation is shorter and has one place per fact.** The README is an overview.
  [docs/INTEGRATIONS.md](docs/INTEGRATIONS.md) is the one guide to the build plugins, the framework integrations and
  native images. [docs/ROADMAP.md](docs/ROADMAP.md) lists only what comes next.

### Fixed
- **A long chain of business knowledge models no longer overflows the stack when a graph is built.** A model of
  1,000 business knowledge models, each invoking the next, threw `StackOverflowError`.
- **A business knowledge model that requires a decision service which cannot be evaluated says so.** Its message
  named the service as a business knowledge model.
- **A DMN model with an item definition without a name no longer hangs `DmnReader.readModel`.** The reader looped
  for ever looking for that empty name in the model's expressions. A file can no longer stop a thread this way.
- **Several decision tables in one boxed list or relation row are each read as themselves.** The reader read every
  one of them as the first.

### Removed
- **`docs/MODERNISATION.md`.** The modernisation is finished. [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md#design-decisions)
  keeps its design decisions.

## [0.11.0] - 2026-11-26

Decision services, imports and the rest of DMN 1.5, the fifth step of Praecepta's plan to grow from a decision-table
engine into a full DMN 1.5 engine, one layer per release ([#120](https://github.com/brunopacheco1/praecepta/issues/120)):
decision services, models that import others and decisions without logic are read and evaluated
([#119](https://github.com/brunopacheco1/praecepta/issues/119)), and Praecepta evaluates the whole DMN TCK but for
external functions, which it rejects by design, as it runs no code from outside the model. The framework integrations
and the build plugins load and compile a model with the models it imports. Of the DMN TCK's 3,511 result nodes, 3,482
now pass (99.2 %, from 3,409 in 0.10), 3,482 of the 3,493 Praecepta evaluates
([RESULTS.md](praecepta-tck/RESULTS.md)); the 11 that fail are those of 0.10, and the 18 not supported are all in the
kit's model of external functions. Read *Changed* before upgrading if you construct `DecisionModel`, switch over
`DecisionLogic`, read `UnsupportedFeatureException.release()`, or build graphs that invoke a function nothing names.

### Added
- **Decision services** ([#119](https://github.com/brunopacheco1/praecepta/issues/119)):
  `DecisionModel.decisionServices()` and `DecisionModel.DecisionService`, read by `DmnReader.readModel`, written back
  by `DmnWriter.write`, and evaluated by a `DecisionGraph`. A decision service is a function of its input data, then its
  input decisions, which decisions and business knowledge models requiring it invoke by name, positionally or by
  parameter name; invoked, it evaluates its output decisions, and the decisions they require, from its arguments,
  without evaluating its input decisions or touching the model's own values, and gives its one output's value, or a
  context of them all, bound to the output type of the function type its variable declares.
  `DecisionGraph.evaluateService` invokes one from outside, `decisionServices()` lists them and
  `DecisionGraph.Builder.decisionService` adds one in code. The graph reports a service that evaluates a decision
  reading input data it does not take ([DMN conformance](docs/DMN-CONFORMANCE.md), case 37).
- **`FeelExpression.function`**: a function whose body FEEL does not evaluate itself, as a decision service's is.
- **Imports** ([#119](https://github.com/brunopacheco1/praecepta/issues/119)): `DmnReader.readModel(dmn, imports)`
  reads a model and the models it imports (DMN 1.5, 6.3.3), each once by namespace, found by a
  `DmnReader.ImportResolver` from the import's namespace and `locationURI`; `DecisionModel.namespace()` and
  `DecisionModel.imports()` hold them. An importing model reads an imported element as `importName.elementName` (by its
  own name for an import without a name) in FEEL, in a `typeRef` and in an href that names the imported namespace. A
  `DecisionGraph` evaluates the models as one, an imported element under the name the first path of imports gives it
  (`DecisionGraph.nameOf`), and `DmnWriter.write` writes a model's imports and the hrefs into them.
- **Imports in the framework integrations and the build plugins**: `Decisions.load` finds the models a file imports
  among the files it loads, by namespace (`DmnReader.namespace` reads a file's). The compiler finds them beside the
  source, by `locationURI` or by namespace among the directory's `.dmn` files, never outside that directory; it
  ships each as a resource beside the model's (`CompiledTable.imports`), which the generated model class reads, and
  generates classes for the model's own decisions.
- **`DecisionGraph.invokeKnowledgeModel`** invokes a business knowledge model from outside the model, by parameter
  name, as `evaluateService` does a decision service (the TCK's `1157-implicit-conversions`), and
  `DecisionGraph.knowledgeModels()` lists them. **`FeelExpression.uninvocable()`** names the functions an expression
  invokes that nothing in scope names.
- **Decisions without logic** (`DecisionLogic.NoLogic`), such as a decision a person makes: the graph does not
  evaluate one, nor what requires it, but a decision service that takes it as an input decision is given its value
  (the TCK's `0088-no-decision-logic`, [DMN conformance](docs/DMN-CONFORMANCE.md), case 36).

### Changed
- **`DecisionModel` has a component more**, `decisionServices`, before `types`; the constructors without it remain.
  **Upgrade note:** a record pattern over `DecisionModel` takes the new component.
- **A model that invokes a decision service now loads**: `DmnReader.readModel`, `DecisionGraph`, the build plugins and
  the framework integrations read and evaluate it, where they rejected it with an `UnsupportedFeatureException` naming
  0.11, and a decision service that nothing invokes is read where it was left out. **Upgrade note:** such a file's
  decisions are evaluated through its graph, where its decision tables were read alone.
- **`DecisionModel` has two components more**, `namespace` and `imports`, after `types`; the constructors without them
  remain. **Upgrade note:** a record pattern over `DecisionModel` takes them.
- **`DmnWriter.write(DecisionModel)` writes the model's own namespace**, where it wrote one of its own making
  (`https://github.com/brunopacheco1/praecepta/<name>`), so a model written reads back with its namespace, as models
  importing it name it; the DMN the build plugins write for a model changes so.
- **An href to an element of a model the model does not import is an invalid model**, an
  `InvalidDecisionTableException` naming DMN 1.5, 6.3.3, where it was an `UnsupportedFeatureException` naming 0.11; an
  href that names the model's own namespace (`namespace#id`) refers to its own element (the TCK's
  `0091-local-hrefs`).
- **A decision without logic is read**, where one that another decision required was rejected with an
  `UnsupportedFeatureException` naming 0.11, and one that none required was left out; `DmnWriter` writes it back.
  **Upgrade note:** a `switch` over `DecisionLogic` takes `NoLogic`; a file whose decision requires one loads as a
  graph, where its decision tables loaded alone.
- **External functions are rejected as what Praecepta does not evaluate, by design**, where messages named them
  planned for 0.11: an `UnsupportedFeatureException` for one has a null `release()` and an `issue()` of 0, as has a
  `FeelExpression.Unsupported`, whose `planned()` tells them apart, and the line the integrations and build plugins
  log for a file whose tables load alone says `which uses what Praecepta does not evaluate`. **Upgrade note:** code
  that reads `release()` handles null.
- **A file of the build plugins that is no well-formed model and has no table to compile alone fails naming why its
  model was rejected**, such as an import it cannot find, where it said the file has no decision table; so does a
  file of the framework integrations.
- **Invoking a function nothing names is null, with an error** (the TCK's `1131-feel-function-invocation`,
  [DMN conformance](docs/DMN-CONFORMANCE.md), case 38), and the graph reports the decision as always null
  (`ALWAYS_NULL`, a WARNING), where it reported a requirement missing (`MISSING_REQUIREMENT`, an ERROR) and did not
  evaluate the decision. Invoking an element of the model that the decision does not require is still a
  `MISSING_REQUIREMENT`. **Upgrade note:** a graph built with `failOn(Severity.ERROR)` that failed for such an
  invocation now builds, with a WARNING; `failOn(Severity.WARNING)` still rejects it.
- **A business knowledge model's value is bound to the output type of the function type its variable declares**, as a
  decision service's is: a number, where it declares a list of numbers, is a list of one, and a list of one, where it
  declares a number, its element (the TCK's `1157-implicit-conversions`).
- **A built-in function is a value** where a decision or business knowledge model of a graph names it without
  invoking it (`bkm(abs, sqrt)`, the TCK's `0092-feel-lambda`), where it was a name no requirement provides; tables
  read alone still read such a name as an input. A built-in whose result depends on its arguments (`abs`: a number
  for a number, a duration for a duration) binds to a function type of a known result (`function<number> -> number`),
  each of its results then bound to that type, null with an error where it does not conform; `instance of` still
  answers by its own type, so `abs instance of function<number> -> number` is false
  ([DMN conformance](docs/DMN-CONFORMANCE.md), case 39).
- **The DMN TCK report lists external functions apart**, as no release brings them, and counts them as what stops
  the nodes that need them, and a node of a model rejected for them. 3,482 of its 3,511 result nodes pass (99.2 %,
  from 3,409); the 11 failures are those of 0.10, and the 18 not supported are all in the model of external
  functions, which Praecepta does not evaluate by design.

## [0.10.0] - 2026-11-26

Boxed expressions and business knowledge models, the fourth step of Praecepta's plan to grow from a decision-table
engine into a full DMN 1.5 engine, one layer per release ([#120](https://github.com/brunopacheco1/praecepta/issues/120)):
a decision's logic may be any boxed expression of DMN 1.5, chapter 10, and a model's business knowledge models are
functions its decisions invoke ([#118](https://github.com/brunopacheco1/praecepta/issues/118)), where 0.9 rejected the
model. Decision tables keep their bitset index and validation report wherever they are, as a business knowledge model's
body or in a context entry. Of the DMN TCK's 3,511 result nodes, 3,409 now pass (97.1 %, from 3,276 in 0.9), 3,409 of
the 3,420 Praecepta evaluates; the decision-table checks pass 86 of 86, from 83
([RESULTS.md](praecepta-tck/RESULTS.md)). Of the 11 that fail, 9 are loan payments the kit states as a double computes
them, which differ from FEEL's 34 digits beyond the digits it states, as 0.9's two of `0008-LX-arithmetic` do, and 2 the
known deviations of 0.9. Read *Changed* before upgrading if you construct `DecisionModel` or `Decision`
records, rely on `DecisionLogic.LiteralExpression` rejecting text that is not FEEL, or on a model with business knowledge
models being loaded only in part.

### Added
- **Boxed expressions** ([#118](https://github.com/brunopacheco1/praecepta/issues/118)) as decision logic, and as parts
  of one another, new kinds of `DecisionLogic`: `Context` (entries, each in the scope of those before it and of itself,
  and an optional final result), `Invocation` (a function bound by parameter name), `FunctionDefinition` (in FEEL),
  `Relation`, `BoxedList`, `Conditional`, `Iteration` (`for`, `some`, `every`) and `Filter`. `DmnReader.readModel`
  reads them, `DmnWriter.write` writes them back (in DMN 1.5's namespace where the model has a conditional, an iterator
  or a filter, which DMN 1.3 does not), and a `DecisionGraph` evaluates each as the FEEL it boxes
  (`FeelExpression.compose`), so it is typed, limited and reports its errors as FEEL is. A part whose model declares a
  type, such as a context entry's variable, is bound to it as DMN 1.5, 10.3.2.9.4, binds a value; a boxed conditional,
  filter or iterator whose condition is neither a boolean nor null is null, with an error.
- **Business knowledge models** and knowledge requirements: `DecisionModel.knowledgeModels()`,
  `DecisionModel.BusinessKnowledgeModel` and `Decision.requiredKnowledge()`, read, written and evaluated. Each is a
  function made once when the graph is built, which the decisions requiring it invoke by name or through a boxed
  invocation, and which may invoke the business knowledge models it requires, and itself. The graph reports what one
  reads or requires that the model does not provide, and the decisions that require it are not evaluated.
  `DecisionGraph.Builder.knowledgeModel` adds one in code.
- **Decision tables within boxed expressions**: a business knowledge model's body, a context entry, or any other part.
  Each is read with the names its enclosing constructs bind in scope, named after what holds it, and built into an
  engine of its own, which keeps its validation report: `DecisionGraph.validationReport(name)` gives a decision's,
  with those of the tables within its logic, and a business knowledge model's, and `Builder.failOn` fails on them.
- **`DecisionLogic.type()` and `DecisionLogic.element()`**: every kind's declared type, and the name of the DMN element
  that holds it, which the framework integrations' `describe()` gives as a decision's `logic`.
- **The build plugins and the framework integrations** compile and load models with boxed expressions and business
  knowledge models through their decision requirements graph, as they do models whose decisions require others.

### Changed
- **`DecisionModel` and `Decision` have a component more**: `DecisionModel(name, inputData, decisions, knowledgeModels,
  types)` and `Decision(name, requiredDecisions, requiredInputs, requiredKnowledge, logic)`; the constructors without
  them remain, and `Decision.requirements()` lists the business knowledge models required last. **Upgrade note:** a
  record pattern over either takes the new component.
- **A literal expression is checked to be FEEL where the names it may read are in scope**: `DmnReader.readModel`
  checks each decision's and business knowledge model's expressions with their requirements' names, so a name such as
  `decision A 2.1` reads as the requirement it names, and `DecisionGraph` reports one built in code
  (`INVALID_EXPRESSION`). The `DecisionLogic.LiteralExpression` constructor no longer parses its text, and
  `expression()` throws an `IllegalArgumentException` for text that is not FEEL without those names in scope.
  `DecisionGraph.Builder.literalDecision` still rejects text that is not FEEL.
- **A model with business knowledge models or boxed expressions now loads whole**: `DmnReader.readModel`,
  `DecisionGraph`, the build plugins and the framework integrations read and evaluate it, where they rejected it with
  an `UnsupportedFeatureException` naming 0.10 and read its decision tables alone. **Upgrade note:** such a file's
  decisions are evaluated through its graph, and its tables report as the graph's.
- **A decision service that nothing in the model invokes, and a decision without logic that no decision requires, are
  left out** when a model is read, as they change no value Praecepta evaluates (the TCK's `0087-chapter-11-example`);
  a model that invokes a decision service, or requires a decision without logic, is rejected with an
  `UnsupportedFeatureException` naming 0.11 ([#119](https://github.com/brunopacheco1/praecepta/issues/119)), where
  0.9 rejected a decision without logic as an invalid model.
- **An item definition with neither a base type nor components is any type**, where it was rejected, and a function
  item types an input data, a decision or a parameter wherever it is.

### Fixed
- **A path may follow a range that ends with `[`**: `[1..10[.start included` is the range's property, where it was a
  syntax error (the TCK's `0074-feel-properties`).
- **A decision table column whose input expression is no FEEL name reads the requirement of that name**: a column
  `Pre-bureauRiskCategory` reads the decision so named, where the table was rejected as computing it from itself (the
  TCK's `0004-lending`).

## [0.9.0] - 2026-11-25

FEEL's built-in functions, the third step of Praecepta's plan to grow from a decision-table engine into a full DMN 1.5
engine, one layer per release ([#120](https://github.com/brunopacheco1/praecepta/issues/120)): every function of DMN
1.5, 10.3.4, is now evaluated ([#117](https://github.com/brunopacheco1/praecepta/issues/117)), in literal expressions
and in decision tables' input entries, input expressions and output entries alike, where 0.8 rejected an expression
that invoked one. Of the DMN TCK's 3,511 result nodes, 3,276 now pass (93.3 %, from 2,275 in 0.8), 3,276 of the 3,280
Praecepta evaluates; of the built-in functions' feature area, 1,066 of 1,071, where 3 others need business knowledge
models and 2 are a known deviation; the decision-table checks still pass 83 of 86 ([RESULTS.md](praecepta-tck/RESULTS.md)). Read *Changed* before
upgrading if you rely on a model being rejected for invoking a built-in function, or look for one in
`FeelExpression.unsupported()`.

### Added
- **FEEL's built-in functions** ([#117](https://github.com/brunopacheco1/praecepta/issues/117)), all of DMN 1.5,
  10.3.4, by the names and parameters it gives them:
  - **conversion** (10.3.4.1): `date`, `date and time`, `time` and `duration` of any arguments, as their date time
    literals were in 0.8; `years and months duration`, counting whole months between two dates (a date and time by its
    date, as the TCK has it); `number` with a grouping and a decimal separator; `string`; and `range`, of a range
    literal whose endpoints are literals of one type, in order (`range("[18..21)")`);
  - **boolean** (10.3.4.2) and **miscellaneous** (10.3.4.11): `not`, `is` (the same element of FEEL's domain: a time at
    an offset is not the time at another, though they are equal), `now` and `today`;
  - **string** (10.3.4.3): `substring`, `string length`, `upper case`, `lower case`, `substring before`,
    `substring after`, `replace`, `contains`, `starts with`, `ends with`, `matches`, `split` and `string join`. Strings
    are sequences of Unicode code points (`string length("\U01F40E")` is 1), and `matches`, `replace` and `split` take
    XPath's regular expressions and flags (`s`, `m`, `i`, `x`, `q`; [DMN conformance](docs/DMN-CONFORMANCE.md), case
    30);
  - **list** (10.3.4.4) and **sort** (10.3.4.9): `list contains`, `count`, `min`, `max`, `sum`, `mean`, `all`, `any`,
    `sublist`, `append`, `concatenate`, `insert before`, `remove`, `reverse`, `index of`, `union`, `distinct values`,
    `flatten`, `product`, `median`, `stddev`, `mode`, `list replace` (at a position, or where a function matches) and
    `sort` (by a `precedes` function, stable, or in ascending order without one). Items are found by FEEL's equality
    and ordered by its order;
  - **numeric** (10.3.4.5): `decimal`, `floor` and `ceiling` (with an optional scale), `round up`, `round down`,
    `round half up`, `round half down`, `abs` (of numbers and durations), `modulo`, `sqrt`, `log`, `exp`, `odd` and
    `even`, to FEEL's 34 significant digits;
  - **date and time** (10.3.4.6): `day of year`, `day of week`, `month of year` and `week of year` (ISO 8601's);
  - **range** (10.3.4.7): `before`, `after`, `meets`, `met by`, `overlaps`, `overlaps before`, `overlaps after`,
    `finishes`, `finished by`, `includes`, `during`, `starts`, `started by` and `coincides`, of points and ranges, by
    DMN 1.5's formulas; a range's missing endpoint (`< 10`) is unbounded;
  - **context** (10.3.4.10): `get value`, `get entries`, `context`, `context put` (of a key, or of a path of keys into
    nested contexts) and `context merge`, which keep a context's entries in order.

  Arguments may be positional or named, and a function of several signatures (`date(from)` and
  `date(year, month, day)`) binds named ones by the signature that names them. A parameter of a simple type takes a
  list of one value, and one of a list type a single value (10.3.2.9.4). Positions, lengths and scales are their
  numbers' whole parts, as the TCK has them (case 29). Arguments a function does not take make it null, with an error
  naming the function, the parameter and what it was given (`substring(...) takes a number as its 'start position',
  not "x"`). A function's work counts against the evaluation's limits: a step for each element it looks at, each
  comparison of a sort, and each hundred characters a regular expression reads, so that one that backtracks without
  end gives null with an error; and the strings it makes count with those `+` makes (case 23).
- **Input data typed by a collection of collections** in a decision requirement graph: an item definition that is a
  collection of another collection is a list of lists (`list<list<string>>`), where `DmnReader.readModel` rejected it.
  A decision table's column of such a type is still rejected.

### Changed
- **A model that invokes a built-in function now loads**: `DmnReader.read` and `readModel`, `DecisionGraph`, the
  engine's output expressions, the build plugins and the framework integrations read and evaluate decision tables and
  literal expressions that invoke one, where they rejected them with an `UnsupportedFeatureException` naming 0.9.
  **Upgrade note:** a file that was left out, or loaded only in part, for that reason now loads whole.
- **`FeelExpression.unsupported()` and `FeelUnaryTests.unsupported()` name external functions alone** (`function(a)
  external {...}`, planned for 0.11, [#119](https://github.com/brunopacheco1/praecepta/issues/119)), and an
  `UnsupportedFeatureException` for one names 0.11 and #119.
- **An invocation of a built-in function nests as any invocation does**, two levels of the expression's tree, so they
  nest 149 deep where 0.8 parsed 250 levels of the ones it did not evaluate ([DMN conformance](docs/DMN-CONFORMANCE.md),
  case 23).
- **`praecepta-tck` reads a number the kit states to some digits as the real number it states**: one written to at
  least 8 significant digits, as `exp(4)` is `54.59815003`, matches a result less than one unit of its last digit away
  (case 33). Two of 0.8's known failures, a power that is not whole and the first payment of `0008-LX-arithmetic`,
  now pass; the other two payments, which the kit states wrongly, still fail. Two new known failures are a known
  deviation: `string(time("00:01:00@Etc/UTC"))` is `"00:01:00Z"`, and `is(@"23:00:50@Etc/GMT", @"23:00:50Z")` true,
  where the TCK keeps a fixed-offset zone id apart from its offset ([DMN conformance](docs/DMN-CONFORMANCE.md), known
  deviations).

### Fixed
- **A model whose decision or input name holds a type's name is written as DMN that reads back the same**: `DmnReader.readModel`
  took an item definition as one the model's FEEL names wherever its name was part of an expression's text, also
  within a longer name (`tFlags` in `decision_3_input_0_listFlags`), and `DmnWriter.write` could then write a table's
  list type under the name of one of the model's types, twice. A type is now named only by its whole name, and the
  writer names a table's list types apart from the model's (found by fuzzing, `DmnReaderFuzzer`; since 0.8.0).

## [0.8.0] - 2026-11-24

The full FEEL language, the second step of Praecepta's plan to grow from a decision-table engine into a full DMN 1.5
engine, one layer per release ([#120](https://github.com/brunopacheco1/praecepta/issues/120)): literal expression
decisions, and decision tables' input entries, input expressions and output entries, are now FEEL as DMN 1.5, chapter
10, defines it ([#116](https://github.com/brunopacheco1/praecepta/issues/116)), where 0.7 read FEEL's simple unary
tests in cells and the arithmetic of names and literals in output entries and literal expressions. That brings
FEEL's three-valued logic; lists, contexts, ranges and functions as values; `if then else`, `between`, `in` and
`instance of`; paths, filters, `for`, `some` and `every`; names with spaces and keywords; and FEEL's errors, which
give null and are reported (`DecisionGraph.evaluateWithErrors`). `FeelExpression` and `FeelUnaryTests` are its public
entry points. Decision tables keep what sets Praecepta apart: a cell of the simple unary tests is indexed and
analysed as before, and one beyond them is applied to the rules the bitset index matches, so a table of literal cells
evaluates as fast as before and the analysis reports nothing it cannot prove; the build plugins and the framework
integrations compile and load such tables, and the graphs of files whose literal expressions use FEEL. FEEL's
built-in functions come next, in 0.9 ([#117](https://github.com/brunopacheco1/praecepta/issues/117)); FEEL that
invokes one is rejected, naming that release. Of the DMN TCK's 3,511 result nodes, 2,275 now pass (64.8 %, from 454
in 0.7), 2,275 of the 2,279 Praecepta evaluates, and all 1,289 of FEEL's own feature area; the
decision-table checks still pass 83 of 86 ([RESULTS.md](praecepta-tck/RESULTS.md)). Build dependencies were updated
(the versions-maven-plugin 2.25.2, Maven 3.10.1 in the Maven wrapper, and the GitHub Actions the workflows pin); no
published module's dependencies changed. Read *Changed* before upgrading if your code calls
`DecisionLogic.LiteralExpression.expression()` or uses `OutputExpression` or `ExpressionTypeException` (both
removed), deconstructs `DecisionTable.OutputColumn` or `DecisionModel` with a record pattern, switches over `FeelType`
exhaustively, or walks a table's cells with `DecisionTable.cell(...)`; if you rely on a table being rejected for an
output entry whose operands FEEL does not combine (it now loads, the entry null with a WARNING) or that holds an
unquoted word (now the name of an input); if a decision of no declared type has a table with several results and a
default output (its default is now a single value), or a literal expression reads a path to a component its type
does not have (now null with a WARNING, where it was an ERROR); or if a framework integration or build plugin loads
a DMN file whose literal expressions use FEEL beyond 0.7's subset (it now loads, and compiles, as a graph, whose
report is checked at `fail-on`); if you look for `MISSING_REQUIREMENT` where a literal expression is not FEEL (now
`INVALID_EXPRESSION`), catch an `InvalidDecisionTableException` from `TableCompiler.compile` (now the cause of its
`IllegalArgumentException`), or change the map `DecisionTable.namedInputs()` returns (now unmodifiable).

### Added
- **The full FEEL language in literal expressions** ([#116](https://github.com/brunopacheco1/praecepta/issues/116)):
  a decision requirement graph's literal expression decisions are now FEEL as DMN 1.5, chapter 10, defines it,
  where 0.7 took the arithmetic subset of output entries. Values are null, booleans with FEEL's three-valued `and`
  and `or` (Table 50), numbers (decimals of 34 digits), strings, dates, times, date-times and durations, lists,
  contexts (`{a: 1, "b c": a + 1}`, each entry seeing those before it), ranges (`[1..10)`, `(< 10)`, `(= 10)`) and
  functions (`function(a, b) a + b`, closing over their scope). The expressions are `if then else`, comparisons with
  FEEL's equality and order and their null rules (Tables 53 and 54: `null = null` is true, `1 = "1"` is null),
  `between`, `in` with positive unary tests (lists, ranges, `?`), `instance of` with FEEL's types (`list<number>`,
  `context<a: number>`, `range<date>`, `function<number>->number`, `Any`, `Null`, and the model's item definitions),
  paths (`a.b.c`, projections over lists of contexts, and the properties of dates, times, durations and ranges of
  Table 65, `Birth.year`), filters (`xs[item > 3]`, `xs[1]`, `xs[-1]`, `xs[a > 1]` on contexts), `for` with
  `partial` and iteration ranges (`1..3`, dates), `some` and `every`, invocations of function values with positional
  or named arguments, unary minus, comments, and date and time literals, an at-literal or a date and time function
  of literal arguments, hour 24 included (`24:00:00` is `00:00:00`, as XML Schema's time reads it, and
  `2021-01-01T24:00:00` midnight of the next day, as the DMN TCK has it; [DMN conformance](docs/DMN-CONFORMANCE.md),
  case 19). Number literals are rounded to FEEL's 34 significant digits (10.3.2.3.1). Times and date-times keep their
  nanoseconds and compare to the millisecond in FEEL (case 18).
  A backslash in a string that starts no escape sequence is a character of the string (`"\s"`, grammar rule 64).
  Names may hold spaces, keywords and the additional name symbols `. / - ' + *`: an expression is parsed against the
  names of its decision's requirements, the longest in scope winning wherever the text holds one, so
  `Another Date and Time` and `Date-Time` read as the input data they name. Every expression is parsed and typed
  once, when the graph is built.
- **Decision tables in the full FEEL language** ([#116](https://github.com/brunopacheco1/praecepta/issues/116)):
  - **Input entries** are any FEEL unary tests (DMN 1.5, grammar rules 13 to 17, 10.3.2.10 and Table 55): positive
    unary tests whose values and endpoints are any expression (`> Limit * 2`, `[Low..Low + 10]`, `= Base + 1`), lists
    and ranges as values (`[1, 2, Limit]`), expressions that name `?`, the value tested (`? > 5 and ? < 10`,
    `some x in ? satisfies x > Limit` in a list column), and `not(...)` of them, with FEEL's nulls: a test FEEL gives
    null for holds for no value, and neither does its `not(...)`. The simple unary tests of earlier releases are
    read, indexed and analysed exactly as before; a rule with a cell beyond them is matched by the bitset index as if
    that cell were `-`, and the cell is then applied to it, as a cell that compares with another input (`> limit`) is,
    so a table of literal cells evaluates as fast as before. The analysis treats such rules as it treats those: it
    never counts them as overlapping, hiding other rules or covering a default output, and looks for no gaps in a
    table that has them, so it reports nothing it cannot prove.
  - **Input expressions** are any FEEL expression (`Age * 12`, `Orders[amount > 100].code`), computed from the
    inputs they read, and typed, where they declare no `typeRef`, as FEEL types them from the types of the file's
    input data and decisions.
  - **Output entries** are any FEEL expression (`if score > 700 then "A" else "B"`, `{base: price, total: base *
    1.2}.total`, `[min, max]`), and default outputs any expression that reads no input (`-1`), whose value is taken
    when the table is read. They are parsed and typed when the engine or graph is built, and evaluated only for the
    rules that match; their values are bound to their output's type (10.3.2.9.4), a string output taking any value
    as its text, and a list or context a rule gives is passed to the output strategy as FEEL's text of it
    (`["PT", "BR"]`) and to a `DecisionGraph` as the value it is. An entry that is null whatever its inputs is a
    WARNING of the table's validation report (`ALWAYS_NULL`, naming the rule and the output; see *Changed*).
  - **Names** a table's FEEL reads that are not columns are inputs of the engine, as an input a cell compares with
    is: bound by its own getter, or with map-based inputs read with the type `columnType(...)` declares, else that of
    the column or output whose entry reads it first; in a decision graph, the value of the requirement it names, of
    that requirement's type ([DMN conformance](docs/DMN-CONFORMANCE.md), case 25). `DecisionTable.namedInputs()`
    lists them.
  - **In decision graphs, the framework integrations and the build plugins** such tables work as any other: a file
    whose tables use the full FEEL language loads and compiles as a file of simple cells does, its decisions served
    as graphs where their files are graphs (see *Changed* for what 0.7 rejected, and what is still rejected).
- **FEEL's errors** (DMN 1.5, 10.3.2.16): where FEEL defines no value (operands it does not combine, a null operand of
  arithmetic, a division by zero, values of two types compared, an entry a context does not have, an invalid date
  literal, an invocation of what is not a function, `instance of` a type FEEL does not have), the value is null and an
  error is reported; an index beyond a list is null without one, as the DMN TCK has it
  ([DMN conformance](docs/DMN-CONFORMANCE.md), case 20). `DecisionGraph.evaluateWithErrors(decision, inputData)` gives
  a decision's value with the errors each decision reported (`DecisionGraph.Outcome`); `evaluate` is unchanged. The
  DMN TCK counts such an error where it expects one (`errorResult`).
- **Limits that keep evaluation bounded** ([DMN conformance](docs/DMN-CONFORMANCE.md), case 23): an expression's tree
  nests at most 300 levels, and its text at most 250 levels of parentheses, fewer of constructs that take more of the
  parser's stack (`if`, `for`, filters...); deeper is a syntax error, so every construct, nested as deeply as it may
  be, is parsed and evaluated on a 448 KiB stack, an eighth less than 512 KiB (checked in an interpreted JVM, so
  whatever the JIT does). One evaluation takes at most 1,000,000 steps (iterations of its `for`, `some` and `every`
  and each element of the ranges they iterate, function invocations, and the elements its filters test, its paths
  project, its `in` looks through and its equalities and `instance of` look at), makes strings of at most 10,000,000
  characters in all with `+`, and nests function invocations at most 800 levels with the expression itself; beyond
  the steps or the characters it stops and its value is null, with an error. It reports at most 100 errors, quoting
  each string by its first 64 characters, then one that counts the others.
- **`FeelExpression`**, the FEEL language as a public entry point of `io.github.brunopacheco1.praecepta.engine.feel`:
  `parse(text)` or `parse(text, names)` (or against a `FeelExpression.Scope` of names and types made once for many
  expressions), then `names()` (the names it reads), `unsupported()` (what it uses that Praecepta does not evaluate
  yet, each a `FeelExpression.Unsupported` of the feature, the release and the issue that plan it), `literals()`,
  `type(types)` (its static type, `FeelType.NULL` where it is always null, with the reason) and `evaluate(values)` or
  `evaluate(values, errors)`, which take an `Integer`, a `Long` or a `Double` as the `BigDecimal` of its value. With
  it come the value types `FeelRange` (whose `comparison()` is a `FeelRange.Comparison`, checked against its
  endpoints) and `FeelFunction`, and `FeelType.RangeOf`, `FeelType.FunctionOf`, `FeelType.Null` and
  `FeelType.conformsTo` (10.3.2.9.2), which decision tables use too. **Upgrade note:** `FeelFunction` is sealed: only
  Praecepta makes function values, the values of function definitions an evaluation gives (and, from 0.9, the
  built-in functions); an object of a class of your own cannot implement it, and is no function in FEEL (invoking it
  is null, with an error, and `instance of function<...>` false). A function value an evaluation gave may be given
  back as input data, or invoked from Java with `invoke(arguments, errors)`, each invocation an evaluation of its
  own, with its own limits, from any number of threads at once.
- **`FeelUnaryTests`**, FEEL's unary tests as a public entry point of the same package: `parse(text, scope)`, then
  `names()`, `unsupported()`, `literals()`, `isSimple()` (whether `CellParser`'s simple unary tests, which the bitset
  index evaluates, read it) and `matches(value, values, errors)`; `parseCell(text, scope, rejected)` reads a cell the
  simple unary tests rejected, as a decision table does. A test whose value is a function is satisfied when it is
  true applied to the value (DMN 1.5, 7.3.2(c)); `- 1` and `> - 1`, which the simple unary tests do not read, are
  FEEL, and so is a cell or an input expression of words FEEL reads as an expression (`? instance of tAmount`,
  `if Flag then Low else High`), which `CellParser.isName` no longer takes for another input's name.
- **Two Jazzer fuzz targets**, run in every build on their saved inputs and by ClusterFuzzLite and the fuzzing
  workflow: `FeelExpressionFuzzer` checks that any text parses or is a syntax error, and is typed and evaluated
  without throwing, and `FeelUnaryTestsFuzzer` does the same for unary tests, read as a decision table reads its
  cells.
- **`DecisionModel.types()`**, the item definitions a model's literal expressions may name in `instance of`, which
  `DmnReader.readModel` reads (a function item as a `FeelType.FunctionOf`), `DmnWriter.write(model)` writes and
  `DecisionGraph.Builder.type(name, type)` adds in code.
- **The DMN TCK**: 2,275 of its 3,511 result nodes pass (64.8 %, from 454), 4 fail and 1,232 need a later release.
  All 1,289 nodes of FEEL's feature area pass, the equalities of times and date-times that differ below the
  millisecond among them, which FEEL compares to the millisecond ([DMN conformance](docs/DMN-CONFORMANCE.md),
  case 18). Nodes of other areas pass where they need FEEL alone, such
  as `0074-feel-properties`, `0082-feel-coercion` and the error cases of `1115-feel-date-function` to
  `1120-feel-duration-function`. Decision tables in the full FEEL language change none of these numbers: the kit's
  tables pass 83 of 86 checks as before (the other three need business knowledge models, 0.10), and its nodes not
  supported yet need FEEL's built-in functions, boxed expressions or imports. The arithmetic of
  `0099-arithmetic-negation` and `0100-arithmetic`, evaluated as decision tables' output entries
  (`OutputExpressionsTckTest`), gives the kit's result for 1,100 of its 1,101 checks, 826 of them null, where 0.7
  read 489 and rejected 212 of those. See [RESULTS.md](praecepta-tck/RESULTS.md).

### Changed
- **`DecisionLogic.LiteralExpression.expression()` returns a `FeelExpression`**, parsed with no names in scope, where
  it returned an `OutputExpression`; the constructor accepts any FEEL expression, and rejects one that is not FEEL
  with an `IllegalArgumentException` saying why. **Upgrade note:** code that called `expression()` and used the
  `OutputExpression` it returned (`names()`, `type(...)`, `evaluate(...)`) uses `FeelExpression`'s methods of the
  same names instead, after parsing the text with the names in scope (`FeelExpression.parse(literal.text(), names)`),
  as a name with spaces or keywords reads as words otherwise.
- **`OutputExpression` and `ExpressionTypeException` are removed**: the subset of FEEL that output entries computed in
  0.6 and 0.7 is replaced by the full language, `FeelExpression`, which gives null where that subset threw (operands
  FEEL does not combine). **Upgrade note:** parse an output entry with `FeelExpression.parse(text, names)`, and read
  `type(types)` (a `FeelType`, `FeelType.NULL` where it is always null, with the reasons) where you caught an
  `ExpressionTypeException`; `ExpressionSyntaxException` is unchanged.
- **An output entry whose operands FEEL does not combine (`"a" + 1`, `due + 1`), or whose value is of another type than
  its output, is evaluated to null and reported as a WARNING** (`ALWAYS_NULL`) of the table's validation report,
  where `DmnReader` and the engine rejected the table (DMN 1.5, the text before Tables 56 and 58, and 10.3.2.9.4; the
  TCK's `0100-arithmetic`). An output entry may read a list input, or any input of the table, as FEEL reads it
  (`Orders[1]`); one that is just a list input's name is still rejected. **Upgrade note:** a table such an entry
  stopped now loads; with `failOn(Severity.WARNING)` it fails as before, on the warning.
- **What 0.7 rejected as FEEL beyond its subset now loads**: `DmnReader` and the engine read a table whose input
  expression, input entry or output entry was rejected only for that, and `DmnReader.readModel` reads a model whose
  tables or literal expressions use it. So the framework integrations load such a file as a graph where it is one,
  and the build plugins compile it as a graph, where 0.7 loaded or compiled its decision tables alone: its literal
  expressions are decisions now. FEEL that invokes a built-in function (but the date and time functions of literal
  arguments, and the `list contains(?, ...)` of a list column's cells) is still rejected, now with an
  `UnsupportedFeatureException` (a subclass of the `InvalidDecisionTableException` 0.7 threw) naming 0.9
  ([#117](https://github.com/brunopacheco1/praecepta/issues/117)): `DmnReader` and the engine reject a table whose
  entry or input expression invokes one, and `DmnReader.readModel` a model that holds one, whose other decision
  tables the framework integrations and build plugins still load or compile alone, logged as before.
  **Upgrade note:** such a file's graph report is checked at `fail-on`, as any graph's is; and an unquoted word in
  an output entry (`PT`) is a FEEL name, which the engine reads as an input, where it was rejected: quote a string.
- **`DecisionTable.OutputColumn` has a sixth component, `typed`**, false for an output of a model whose type nothing
  gives, whose entries each give a value of their own type (DMN 1.5, 10.3.2.10, step 3c); the five-component
  constructor remains, typed. `DmnWriter` writes no `typeRef` for such an output. **Upgrade note:** a record pattern
  over `OutputColumn` needs the sixth component.
- **`DecisionTable.namedInputs()` also lists the names the table's FEEL reads** that are not columns (case 25), and
  **`DecisionTable.cell(...)` throws for a cell beyond the simple unary tests**, which `FeelUnaryTests.parseCell`
  reads. **Upgrade note:** code that walked a table's cells with `cell(...)` handles the `CellSyntaxException` of such
  a cell.
- **A decision of no declared type whose table has several results and a default output** is typed `Any`, and its
  default output is the single value it is, where 0.7 typed it `list<T>` and gave a list of one (DMN 1.5, 10.3.2.10,
  step 2; [DMN conformance](docs/DMN-CONFORMANCE.md), case 14). **Upgrade note:** a decision typed by a list is
  unchanged; generated code gives such an untyped decision as `Object`.
- **`DecisionModel` has a fourth component, `types`**; the three-component constructor remains, with no types.
  **Upgrade note:** a record pattern over `DecisionModel` needs the fourth component.
- **`FeelType` has three more records, `RangeOf`, `FunctionOf` and `Null`.** **Upgrade note:** a `switch` over
  `FeelType` that is exhaustive without a `default` branch must handle them; the types `DmnReader` gives an input
  data or a decision are still simple types, lists, contexts and `Any`.
- **A path in a literal expression to a component its type does not have is a WARNING** (`ALWAYS_NULL`, naming the
  reason), and evaluates to null, as FEEL has it, where it was a `TYPE_MISMATCH` ERROR that stopped the decision; a
  literal expression whose operands FEEL does not combine is an `ALWAYS_NULL` WARNING as in 0.7. A decision table's
  column that reads such a path is still a `TYPE_MISMATCH`. **Upgrade note:** a decision whose literal expression
  reads `Applicant.age` where the item definition of `Applicant` has no `age` is now evaluated, to null, rather than
  reported as an ERROR.
- **A path to a property of a date, time or duration** (`Birth.year`) is evaluated (Table 65), in a literal expression
  and in a decision table's column alike, where 0.7 reported it as `UNSUPPORTED_FEATURE`.
- **A literal expression that is not FEEL** is reported as the new `ValidationReport.Kind.INVALID_EXPRESSION`, an
  ERROR, where it was a `MISSING_REQUIREMENT`; the decision still cannot be evaluated, nor can those that require it.
  A decision table with such an entry is rejected when it is read, as before. One that names a type neither FEEL nor
  the model defines (`x instance of tUnknown`) is FEEL: that construct is null with an error, as the TCK has it, and
  the decision is reported as `ALWAYS_NULL`. **Upgrade note:** code that looks for `MISSING_REQUIREMENT`
  to find such a decision looks for `INVALID_EXPRESSION`; a `switch` over `Kind` with a `default` branch, as the
  enum's Javadoc asks, needs no change.
- **`TableCompiler.compile` throws an `IllegalArgumentException` for a source the engine rejects**, its message the
  engine's and its cause the `InvalidDecisionTableException` (or `UnsupportedFeatureException`, which names the
  release that plans what the source uses), where that exception escaped; so the Maven plugin fails the build with a
  `MojoFailureException`, and the Gradle plugin with a `GradleException`, as for any other mistake in a table.
  **Upgrade note:** code that caught `InvalidDecisionTableException` from `TableCompiler.compile` catches the
  `IllegalArgumentException` and reads its cause.
- **`DecisionTable.namedInputs()` is worked out once per table and returns an unmodifiable map**, where it parsed
  every cell on each call and returned a new, modifiable map; it reads the names an expression reads whatever the
  types it names. **Upgrade note:** copy the map to change it.
- **`DecisionLogic.LiteralExpression.expression()` says what it is for**: the expression as its syntax alone reads it,
  for its syntax and `unsupported()`, not for the names it reads, which differ from those a `DecisionGraph` reads
  where a requirement's name holds an operator (`Income - Tax`). Unchanged otherwise.
- **Build dependencies**: the versions-maven-plugin 2.25.2
  ([#132](https://github.com/brunopacheco1/praecepta/pull/132)), Maven 3.10.1 in the Maven wrapper
  ([#133](https://github.com/brunopacheco1/praecepta/pull/133)), and the GitHub Actions the workflows pin:
  `actions/setup-java` 6.3.0, `actions/dependency-review-action` 5.0.1 and `graalvm/setup-graalvm` 1.6.10
  ([#134](https://github.com/brunopacheco1/praecepta/pull/134)), and the OSV scanner's reusable workflow 2.7.1
  ([#129](https://github.com/brunopacheco1/praecepta/pull/129)). No published module's dependencies change, and
  building still needs Maven 3.9 or later.

### Fixed
- **A decision table's output entry whose value holds a list many times over** (`{a0: [1, 1], a1: [a0, a0], ...,
  a40: [a39, a39]}.a40`) no longer hangs its evaluation: a computed output is written as text only for an output
  strategy that takes text (a graph's tables take its value), and at most 65,536 characters of a list or a context,
  then `...`, where its text was written out whole, for every computed output.
- **A column computed by its input expression (`Age * 12`) is computed once per evaluation**, however many FEEL cells
  and output entries read it, where it was computed again for each; a table without one costs nothing more. A graph's
  tables compute theirs in the engine too, a single value of a column of lists being a list of one (DMN 1.5,
  10.3.2.9.4), as the graph gave it.
- **Rules that test a computed column are left out of the validation report's analysis**, as rules with FEEL cells
  are: the bitset index sees `Age * 12` as a column of its own, unrelated to `Age`, so a UNIQUE table of `< 18` on
  `Age` and `>= 216` on `Age * 12` was reported as overlapping, an ERROR that stopped the build plugins and the
  framework integrations (`failOn(ERROR)` by default).
- **A decision table's FEEL may name the model's item definitions** (`Amount instance of tAmount`), as a literal
  expression's may, where the model failed to read; the model's types are those its literal expressions or its
  tables name. A table read alone (`DmnReader.read`) has no model's types: there, such a construct is null.
- **A name a table's FEEL reads that is neither one of its inputs nor a value a graph gives** is rejected when the
  engine is built, where it was read as the table's first column.
- **A graph parses each decision table's FEEL once**, in its analysis, and its engine takes those parses, where it
  parsed them twice more; `TimeZones` in the compiler reads a table's FEEL once, where it worked out the names in
  scope once per column and per output entry.
- **The compiler gives a date-and-time output a date-time with a zone where an entry gives a date**, which DMN 1.5,
  10.3.2.9.4, binds to the date and time at UTC midnight (`date("2020-01-01") + duration("P1D")` is
  `2020-01-02T00:00:00Z`), where its generated record took a `LocalDateTime` and failed to read the value.
- **The compiler links a FEEL cell's column only with the inputs of its type that the cell reads**, where it linked
  a date-and-time column with a time column a cell read and rejected the table for times with and without a zone;
  and an input read by a computed column takes that column's kind of time (`start + @"PT1H"` compared with
  `@"2020-01-01T10:00:00Z"` makes `start` a `ZonedDateTime`), where it was a `LocalDateTime`.
- **The DMN TCK harness credits a literal expression's name from an imported model to imports** (0.11), not to 0.8's
  scopes, and fails on a baseline that lists a node twice or tags one with anything but `graph`, where it read the
  last line and dropped the check.
- **`time(date)`**, of a date literal, is the time of that date at UTC midnight, `00:00:00Z` (DMN 1.5, 10.3.2.3.5,
  and the DMN TCK's `1116-feel-time-function`), in cells and expressions alike, where it was rejected.

## [0.7.0] - 2026-11-14

Decision requirement graphs, the first step of Praecepta's plan to grow from a decision-table engine into a full DMN
1.5 engine, one layer per release ([#120](https://github.com/brunopacheco1/praecepta/issues/120)): Praecepta now
evaluates DMN models whose decisions require other decisions and input data
([#14](https://github.com/brunopacheco1/praecepta/issues/14)), where each decision is a decision table or a literal
expression in the arithmetic that output entries compute. `DecisionGraph` evaluates any decision by name from the
input data it needs, each decision it requires once, in dependency order, and reports cycles, missing requirements and
type mismatches when it is built; `DmnReader.readModel` and `DmnWriter` read and write whole models; the Maven and
Gradle plugins generate a typed class per decision; and Spring Boot, Micronaut, Quarkus and `praecepta-integration`
evaluate a graph's decisions through `Decisions`. A model that uses what later releases bring (the full FEEL
language, built-in functions, business knowledge models and boxed expressions, decision services and imports) is
rejected when it is read, naming the release that plans it. The DMN conformance kit (TCK) is now scored whole
([#115](https://github.com/brunopacheco1/praecepta/issues/115)): of the 3,511 result nodes of its compliance levels 2
and 3, 454 pass (12.9 %), 4 fail and 3,053 need a feature Praecepta does not have yet, each listed with the release
that brings it, in [RESULTS.md](praecepta-tck/RESULTS.md). That measures how much of DMN 1.5 Praecepta covers, not how
well it does what it covers: of the 458 nodes it evaluates, 454 pass. No node of the kit needs graphs alone, so they
add no pass yet; the decision-table checks still pass 83 of 86 (the other three also invoke business knowledge models,
0.10), and the build now fails only on a regression from a committed baseline. Fixes: rules reached only by a time
with a zone id that no cell names are no longer reported unreachable
([#114](https://github.com/brunopacheco1/praecepta/issues/114)), and dates, times and date-times are read in XML
Schema's lexical forms: an offset beyond -14:00..+14:00 is rejected rather than dropped
([#123](https://github.com/brunopacheco1/praecepta/issues/123)), and so is a year with a leading `+`, while a year of
more than four digits is read and written without one ([#124](https://github.com/brunopacheco1/praecepta/issues/124)).
Build and test dependencies were updated (Guava 33.8.0 and Groovy 3.0.25 in tests, Jackson 2.23.0 in the benchmarks,
the versions-maven-plugin 2.25.1); no published module's dependencies changed. Read *Changed* and *Fixed* before
upgrading if a framework integration loads DMN files in which a decision requires another decision (its decisions now
evaluate through the graph, from the model's input data, and the graph's errors stop startup), a build plugin or the Quarkus extension compiles a DMN file whose named
decision requires another decision, or that holds a literal expression decision (it now compiles as a graph, with
other classes), your code switches over `ValidationReport.Kind` exhaustively or deconstructs `integration.Decision` or
`compiler.CompilerOptions` with a record pattern, a map-based time column of yours has cells that name no
zone id with a changing offset (its report now lists a time in another zone as a gap, a WARNING), or your tables or
inputs hold a time or date and time with an offset beyond -14:00..+14:00 or a year with a leading `+` (now rejected).

### Added
- **Decision requirement graphs** ([#14](https://github.com/brunopacheco1/praecepta/issues/14)): `DecisionGraph`
  evaluates a DMN model whose decisions require other decisions and input data (DMN 1.5, chapter 6), where each
  decision's logic is a decision table or a literal expression in the subset output entries take (literals and names
  joined with `+`, `-`, `*`, `/` and `**`). `DecisionGraph.read(dmn)` reads a file, and
  `evaluate(decision, inputData)` evaluates any decision by name from the input data it needs, each decision it
  requires once, in dependency order, whatever order the file lists them in, every table, expression and name parsed
  when the graph is built; `evaluate(decisions, inputData)` evaluates several at once. A decision's value is given to the decisions that require it under its name: a table with one output gives
  that output's value, one with several a context (`Map`) whose components a decision reads by path
  (`Pricing.discount`), and one with several results (RULE ORDER, OUTPUT ORDER, COLLECT without an aggregation) a
  list, which a list input takes (`Checks.code` being the list of each result's `code`, DMN 1.5, 10.3.2.5); no match
  without a default output gives null. A table's value, as a literal expression's, is bound to the type its
  decision's variable declares (10.3.2.9.4): a single result to a list as a list of one, a list of one result to a
  single value, a date to a date and time at UTC midnight, and a value that does not conform as null. A literal
  expression that is a name alone gives the value it reads, of any type; one whose operands FEEL's arithmetic does
  not combine is null, as in FEEL; and one that reads an input data without a type is typed when it is evaluated.
  Input data are typed by their `typeRef`, a built-in type or an item definition (a collection, or a structure whose
  components are read by path, `Loan.principal`), and are given as Java values or, for simple types, as text; one
  without a type is taken as given, and a column or path that reads it converts it as it would a declared input
  data of the column's type. `requiredInputData(decision)`, `inputData()`, `type(decision)` and `decisions()` describe
  the graph, for the build plugins and framework integrations to build on (see
  [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)). `DecisionGraph.builder()` assembles a graph in code from input data,
  `DecisionTable`s (of a declared type or none) and literal expressions, each decision requiring what it reads.
- **A graph is checked when it is built** ([#14](https://github.com/brunopacheco1/praecepta/issues/14)): its
  validation report (`DecisionGraph.validationReport()`) has five new issue kinds. Four are ERRORs:
  `ValidationReport.Kind.DECISION_CYCLE` (decisions that require one another, directly or indirectly: "a Decision
  element SHALL not require itself", 6.3.7), `MISSING_REQUIREMENT` (a required decision or input data the model does
  not have, or a name a decision reads that none of its information requirements provides, 7.3.4), `TYPE_MISMATCH`
  (a value of another type than the decision table input it feeds, or a path into a value without such a component)
  and `UNSUPPORTED_FEATURE` (logic DMN 1.5 defines that Praecepta does not evaluate yet, such as a date's `.year`,
  naming the release that plans it). Such a decision, and every decision that requires it, cannot be evaluated
  (`InvalidDecisionTableException`), and the others can. The fifth, `ALWAYS_NULL`, a WARNING, is a decision whose
  value DMN 1.5 defines as null whatever its inputs: a literal expression whose operands FEEL's arithmetic does not
  combine (the text before Tables 56 and 58), or a value whose type does not conform to the type its decision declares
  (10.3.2.9.4); it is evaluated, to null. `Builder.failOn` rejects a graph with issues at a severity, and each
  decision table keeps its own analysis (`validationReport(decision)`).
- **Decision models in DMN** ([#14](https://github.com/brunopacheco1/praecepta/issues/14)): `DmnReader.readModel(dmn)`
  reads a whole model (`beans.DecisionModel`: its input data, its decisions, their information requirements and their
  logic, `beans.DecisionLogic.Table` or `LiteralExpression`, each with the type its decision's variable declares),
  and `DmnWriter.write(DecisionModel)` writes one back as DMN 1.3, which reads back as the same model. The types of
  input data and decisions are `feel.FeelType`: a simple type, a list, a context of components, or any type
  (`component(name)` gives a component's type, as a path reads it). In a model, what declares no `typeRef` is typed
  from it: a table input expression by the input data or decision it reads, and an output by its decision's variable,
  else by its output entries when they are all literals of one type (`10` is a number, as FEEL reads it, so it passes
  to other decisions as a number, not as the text a table read alone keeps). `DecisionModel.needsGraph()` says whether
  a model needs its graph, and `DecisionModel.elementOf` resolves a name a decision reads, as every part of Praecepta
  does. Later layers add kinds of logic and of types: a `switch` over `DecisionLogic`, `FeelType` or
  `ValidationReport.Kind` should keep a `default` branch. What later releases bring is rejected when the model is
  read, with an `exceptions.UnsupportedFeatureException` (an `InvalidDecisionTableException` whose `release()` and
  `issue()` name the release that plans it, which callers branch on rather than on its message) whose message names
  the feature and its issue: business knowledge models, knowledge requirements and boxed
  expressions (0.10, [#118](https://github.com/brunopacheco1/praecepta/issues/118)), FEEL beyond the subset (0.8,
  [#116](https://github.com/brunopacheco1/praecepta/issues/116)) and function calls (0.9,
  [#117](https://github.com/brunopacheco1/praecepta/issues/117)), decision services and imports (0.11,
  [#119](https://github.com/brunopacheco1/praecepta/issues/119)). `DmnReader.read(dmn)`, `read(dmn, decision)` and
  `readAll(dmn)` read single tables as before. What DMN 1.5 and the TCK leave open about graphs, and what Praecepta
  does there, is recorded in [docs/DMN-CONFORMANCE.md](docs/DMN-CONFORMANCE.md) (cases 13 to 17), with the known
  deviations where DMN 1.5 decides and Praecepta does not follow it yet (an untyped decision's default output under a
  hit policy with several results, output entries whose operands FEEL does not combine, untyped outputs whose entries
  are not literals of one type).
- **Generated classes for decision requirement graphs** ([#14](https://github.com/brunopacheco1/praecepta/issues/14)):
  the Maven and Gradle plugins (and `praecepta-compiler`) compile a DMN file whose decisions require other decisions,
  or are literal expressions, into a model class (`CreditModel`, named after the model or `name`) that loads the model
  once into a `DecisionGraph`, and per decision an input record of the input data it needs, directly or through the
  decisions it requires (`MonthlyLimitInput`), and a class whose `evaluate` evaluates it through the graph and gives
  its value as its Java type: `String`, `BigDecimal`, `LocalDate`..., a `List` for a list, a `<Decision>Output` record
  for a context (a table with several outputs), a record of the model class for a structured input data
  (`CreditModel.Loan`). `decision` compiles one decision of such a file. The graph's issues fail the build at
  `failOn`. A decision table that requires no other decision, and every file without such decisions, compiles exactly
  as before (see the upgrade note under *Changed* for the files that do not). `CompiledTable` gains `model()`, `reports()` (every report by the class it concerns), `classNames()` and
  `summary()`; its `table()` is null for a model.
- **Decision requirement graphs in the framework integrations**
  ([#14](https://github.com/brunopacheco1/praecepta/issues/14)): in Spring Boot, Micronaut and Quarkus, and in
  `praecepta-integration`, every decision of a file whose decisions require other decisions, or are literal
  expressions, is a decision of the `Decisions` bean, and `decisions.evaluate(name, inputData)` evaluates it from the
  model's input data, as text by name (a structured one, or one without a type that a decision reads by path, by its
  components' paths, `Loan.principal`; blank text missing, but the empty string for a `string`, as the engine has
  it), through the decisions it requires, giving its value as the maps a table gives. The new `GraphModel` holds a
  file's graph (`Decisions.models()`, `Decision.model()`); the graph's issues, and each of its tables' analysis as the
  graph evaluates it (a graph table's `Decision.report()`, which the build plugins check too), fail startup, or the
  Quarkus build, at `fail-on`, and are logged once below it (`Decision model Credit: ERROR ...`); the report endpoints and `Decisions.describe()` list
  each model under `models` and describe each of its decisions' logic, type, requirements and input data. Each
  decision table is still an engine bean, which evaluates the table alone from its columns; a literal expression has
  no engine bean (`Decision.table()` and `engine()` are null for it).
- **The whole DMN TCK, scored** ([#115](https://github.com/brunopacheco1/praecepta/issues/115)): `praecepta-tck` now
  runs every model of compliance levels 2 and 3 at the pinned commit (148 models, 3,511 result nodes; the test files'
  commented-out nodes are not counted), not only the decision-table checks, and scores each result node as passed,
  failed or not supported, with every feature an unsupported node needs (a FEEL construct, a built-in function by
  name, business knowledge models, invocations, boxed contexts, decision services, imports, structured inputs...) and
  the release of the DMN 1.5 plan ([#120](https://github.com/brunopacheco1/praecepta/issues/120)) that brings it. 454
  of the 3,511 pass (12.9 %): Praecepta evaluates a decision through its model's decision requirement graph
  ([#14](https://github.com/brunopacheco1/praecepta/issues/14)) where `DmnReader.readModel` reads the model, and
  otherwise on its own, a decision table as before and a literal expression as an output expression, and 454 of the
  458 nodes it evaluates pass; no node of the kit needs graphs alone, so they add no pass.
  [RESULTS.md](praecepta-tck/RESULTS.md) keeps the decision-table checks (still 83 of 86) and adds the totals by
  compliance level, by feature area, by feature, by model, and how many nodes each release would complete. The build
  now fails only on a regression, a node that passed in the committed baseline (`praecepta-tck/baseline.txt`) and no
  longer does; a node that fails or is not supported never fails it, and RESULTS.md and the baseline are regenerated
  together, deliberately, with `-Dtck.update=true`. The baseline also tags the nodes that pass through the decision
  requirements graph itself, and a tagged node that passes only on its own fallback is a regression too; the build
  workflow runs the kit with `-Dtck.strict=true`, which fails while RESULTS.md or the baseline is out of date, and a
  missing or empty baseline fails the run. A simple value is compared by its kind as well as its text, so the text
  `"10"` is not the number 10. The run takes about a second. How a model is evaluated is one
  seam, `ModelEvaluator`, which later layers plug into as graphs do. The run found that the engine read
  `time("13:20:00+19:00")` as the local time `13:20:00` and accepted `date and time("+99999-12-01T11:22:33")`, where
  the kit expects errors (both fixed, see *Fixed*), and that `0008-LX-arithmetic`'s payments, a power that is not
  whole, which graphs now evaluate, are computed to FEEL's 34 digits where the kit gives 15; they are reported as
  failures.
- A documentation page for the Gradle plugin, [bruno.pacheco.lu/praecepta/gradle-plugin](https://bruno.pacheco.lu/praecepta/gradle-plugin/),
  with every setting, the generated classes and the task; the Gradle Plugin Portal links to it.
- The Gradle plugin declares that it supports Gradle's configuration cache, so the Gradle Plugin Portal says
  so from 0.7.0 (a `compatibility.feature.configuration-cache` flag in its plugin descriptor).

### Changed
- **The framework integrations read each DMN file as a decision model** (#14). **Upgrade note:** in a file where a
  decision requires another decision, `Decisions.evaluate` and `Decision.evaluate` now evaluate that file's decisions
  from the model's input data through the graph, where 0.6 evaluated each table alone from its columns, the value of a
  decision it requires taken as an input; the table's engine bean, `Decision.engine()` and `Decisions.engine(name)`
  still do the latter. Such a file is also checked as a graph (a cycle, a missing requirement, a type mismatch are
  ERRORs, which stop the startup at the default `fail-on`), and its literal expression decisions, which 0.6 ignored,
  are decisions now (a file of literal expressions alone, which 0.6 rejected as having no decision table, loads).
  Files of decision tables that require no other decision load as before, `Decisions.describe()` included, and so does
  a file with a business knowledge model, a decision service, an import, a boxed expression or a literal expression
  beyond the expression subset: its decision tables load alone, as in 0.6, and one line is logged at INFO per such
  file, naming it, what it uses and the release and issue that plan it, so that the graph left out is seen
  (`rules/fees.dmn: its decision tables are loaded alone, without its decision requirements graph, which needs
  Praecepta 0.10 (#118): DMN model has the business knowledge model 'Rate', ...`), through the framework's logging
  (`DecisionsLoader.Log.info`), or through `Decisions`' own `System.Logger` when `Decisions.load` is called on its own
  and logs; such a file without a decision table fails with a message that names the release planning what it uses,
  rather than `no decision table`.
- **`Decision` has a sixth component, `model`** (#14), the graph the decision belongs to, null for a table read alone;
  the five-component constructor remains. **Upgrade note:** a record pattern over `Decision` needs the sixth
  component.
- **`ValidationReport.Kind` has five more constants**, `DECISION_CYCLE`, `MISSING_REQUIREMENT`, `TYPE_MISMATCH`,
  `UNSUPPORTED_FEATURE` and `ALWAYS_NULL` (see *Added*). **Upgrade note:** code that switches over
  `ValidationReport.Kind` exhaustively must handle them, and should keep a `default` branch, as later layers of DMN
  add kinds; reports of decision tables never hold them, so the results and reports of existing tables are
  unchanged.
- **The build plugins and the Quarkus extension compile some 0.6 DMN files as decision requirement graphs** (#14).
  **Upgrade note:** in 0.6, `DmnReader.read(dmn, decision)` ignored information requirements and literal
  expressions, so a definition that named a decision table requiring another decision, or that named no decision in
  a file holding one decision table and a literal expression decision, compiled one table class, whose input record
  held the table's columns (the required decision's value among them). In 0.7 such a definition compiles as a graph
  (see *Added*): the decision's class evaluates it through the graph, its input record holds the model's input data
  the decision needs, not the table's columns, a `<Name>Model` class is added, and where no decision is named,
  `name` names the model class (`<name>Model`), not the decision's. Code that calls the generated classes of such a
  file must use the new records; a definition naming a decision table that requires no other decision, and a file of
  such tables alone, compile as before.
- **The build plugins check that no two tables generate any one class** (#14), the input and output records included,
  where they compared only the decision classes; and they log `Compiled decision model ...` for a model.
- **The build plugins and the Quarkus extension log a DMN file whose decision table they compile alone** (#14): a
  file whose model uses what a later release plans (business knowledge models, boxed expressions, decision services,
  imports, FEEL beyond the expression subset) compiles its decision table alone, as in 0.6, and the build now says so
  in one line per file, naming it, what it uses and the release and issue that plan it (`.../fees.dmn: its decision
  table is compiled alone, without its decision requirements graph, which needs Praecepta 0.10 (#118): ...`), at
  Maven's info level, Gradle's lifecycle level (shown without `--info`) and the Quarkus build step's INFO. The
  compiler sends it through `CompilerOptions.log`, a new sixth component (`withLog`; the five-component constructor
  remains, and logs nothing). **Upgrade note:** a record pattern over `CompilerOptions` needs the sixth component.
- **Build and test dependencies**: Guava 33.8.0 and Groovy 3.0.25 (tests only), Jackson 2.23.0 (the benchmarks) and
  the versions-maven-plugin 2.25.1. No published module's dependencies change.

### Fixed
- **Rules reached only by a time with a zone id are no longer reported unreachable**
  ([#114](https://github.com/brunopacheco1/praecepta/issues/114)): a time column whose inputs can be times with a zone
  id (map-based inputs, as the framework integrations read them, and the elements of a list) but whose cells name no
  zone id with a changing offset left such times out of the validation report's overlaps, unreachable rules and gaps,
  though the completeness search counted them since 0.6.0. Such a time compares with none of those cells, which is
  FEEL's null, so neither a test nor its `not(...)` matches it (docs/DMN-CONFORMANCE.md, case 9): earlier rules that
  together matched every other time, such as `< time("12:00:00")` and `>= time("12:00:00")`, made a later rule look
  unreachable (`UNREACHABLE_RULE`, a WARNING) although `10:30@Europe/Paris` reaches it. The column's index now has a
  class for a time in a zone no cell names wherever the column takes one, and every analysis visits it as it does the
  others; the property tests' reference does the same. Evaluation is unchanged, and so are tables bound with typed
  getters, columns of other types and time columns whose cells name such a zone id, which had the class already. **The
  report changes** for map-based time columns, and time list columns, whose cells name no such zone id: unless a rule
  accepts any value there (`-`, `!= null`), a time in another zone is now reported as a gap
  (`cutOff in {[time("12:00:00")..+inf), any time with a zone id no cell names}`, a WARNING, which stops a startup
  only where `fail-on` is `WARNING`), and a rule that only such a time reaches is no longer reported unreachable.
  Overlaps cannot change, as a cell that matches such a time matches every time. Declared input values that rule such
  times out, such as `[time("00:00:00")..time("23:59:59")]`, leave the report as it was.
- **A time or date and time with an offset beyond -14:00..+14:00 is rejected**
  ([#123](https://github.com/brunopacheco1/praecepta/issues/123)): DMN 1.5 reads times and date-times in XML Schema's
  lexical forms (10.3.4.1, time string and date time string), whose offsets lie in -14:00..+14:00, the interval
  Table 66 gives the time offset. Praecepta read `13:20:00+19:00` as the local time `13:20:00`, dropping an offset
  beyond Java's -18:00..+18:00, and took `13:20:00+15:00` and `2017-12-31T13:20:00+15:00` at that offset. Such text is
  now rejected wherever Praecepta reads it: a cell, a value list, an output entry or a default output (the table or
  DMN file is rejected when it is read or its engine built, as for any invalid literal; the build plugins and the
  Quarkus extension fail the build), `time(8, 0, 0, duration("PT15H"))`, and a map-based input, list element or
  input data given as text, which is an `InvalidInputException`, as any text that is not of its type (the generated
  code takes typed values). **The validation report changes** for time and date and time columns whose values have a
  time zone: its analysis takes their offsets in the same interval, so a gap that only values at an offset beyond it
  would fall in, which no FEEL value is, is no longer reported (`>= time("05:00:00")` and `<= time("22:59:59Z")` left a
  gap at `04:59:59-18:00`), and no example has such an offset, which no text input could have; a Java value a getter
  gives at such an offset is still evaluated as before, and left out of the analyses. Where FEEL evaluates `time(from)` or `date and time(from)` of such a string it is null,
  as the DMN TCK expects (`1116-feel-time-function`, error cases 067 and 068; `1117-feel-date-and-time-function`,
  error cases 078 and 079); Praecepta reads these functions of literals only, so it rejects them when the table is
  built, and the kit counts the two time cases, which it reported as failures, among those that need null from an
  invalid literal (0.8). An offset a zone id gives is never rejected (`1800-01-01T00:00:00@America/Sitka` has
  +14:58:47).
- **A date or date and time whose year has a leading `+` is rejected**
  ([#124](https://github.com/brunopacheco1/praecepta/issues/124)): DMN 1.5 reads dates in XML Schema's lexical form
  (10.3.4.1, date string and date time string), whose year has an optional `-`, no `+`, and four digits or more, with
  no leading zero beyond four. Praecepta read years as Java's ISO form writes them, which takes
  `+99999-12-01` (and, in a date and time, `+2012-12-24T23:59:00`) and wants the `+` before more than four digits,
  so `99999-12-31`, a date by DMN 1.5, was rejected. Now a `+` is rejected, as is `01211-12-31`, wherever Praecepta
  reads a date or date and time, in the same places as above (a map-based input given `+99999-12-01` is an
  `InvalidInputException`); `99999-12-31` and `99999-12-31T11:22:33` are read; and such a year is written without
  the `+` (`FeelLiterals.text` and `literal`, so the outputs of the map-based engines, the DMN `DmnWriter` writes, and
  the outputs the generated classes read back, through `FeelTemporals.parseDate` and `parseLocalDateTime`, which
  they now call instead of `LocalDate.parse` and `LocalDateTime.parse`). The DMN TCK expects null from
  `date("+2012-12-02")` and `date and time("+99999-12-01T11:22:33")` (`1115-feel-date-function`, error case 041;
  `1117-feel-date-and-time-function`, error case 068, which it reported as a failure and now counts among the nodes
  that need null from an invalid literal, 0.8), and `"99999-12-31T11:22:33"` from
  `string(date and time("99999-12-31T11:22:33"))` (`1117`, case 011, which needs `string()`, 0.9).

## [0.6.0] - 2026-11-13

DMN 1.5 in single tables: Praecepta now reads the FEEL that 0.5 rejected in cells and output entries, and
analyses the rules it skipped. Cells take `=` and `!=` tests, numbers such as `.5` and `1.2e3`, at-literals
(`@"2025-01-31"`) and every form of the date and time functions, comments, and times with a zone id
(`time("10:30:00@Europe/Paris")`); output entries compute with dates, times and durations
(`due + duration("P14D")`); list inputs may hold missing elements; and the validation report covers rules
that test list columns and reports a default output that no input can reach. What DMN 1.5 and its TCK leave
open, and what Praecepta does there, is recorded in [docs/DMN-CONFORMANCE.md](docs/DMN-CONFORMANCE.md). Two
fixes follow DMN 1.5 where 0.5 did not: SUM, MIN and MAX are null when a matching rule's output is missing,
and a `null` default output value is a default; and the integrations log each validation issue once. The
Gradle plugin is now on the Gradle Plugin Portal, so applying it needs no `pluginManagement` repository, and
CI builds a Spring Boot, a Micronaut and a Quarkus application as native executables, which found a bug, now
fixed, with `@Named` engines under Spring AOT. The DMN conformance kit (TCK) still passes 83 of its 86
decision-table checks; the other three need decision requirement graphs
([#14](https://github.com/brunopacheco1/praecepta/issues/14)). Its arithmetic test cases are now run as
output expressions too: of their 1,101 checks Praecepta reads 489, of which 276 give the kit's result, 212
are rejected when the engine is built where the kit expects null, and one differs. Read *Changed* and *Fixed* before upgrading if your tables have unquoted string cells that start with
`=` or `!=` (now tests, not text), declare a default output although every input matches a rule (now an
ERROR, which fails builds and startups), test list columns (their overlaps are now found, and are errors
under UNIQUE and ANY), receive lists holding null elements (now evaluated, not rejected), declare `null`
default output values (no match now gives an output of nulls instead of none), or aggregate with SUM, MIN or
MAX over rules whose output may be missing (now null, not the aggregate of the others); and if another XML
parser on the class path read your DMN files (`DmnReader` now always uses the JDK's), or your code
deconstructs `DecisionTable.OutputColumn` or `UnaryTests.Equals`, switches over `UnaryTests.Test` or
`ValidationReport.Kind`, or assigns `FeelTemporals.parseTime` to a `Temporal`.

### Added
- **`=` and `!=` tests in cells** ([#81](https://github.com/brunopacheco1/praecepta/issues/81)): DMN 1.5
  lets a unary test start with `=` or `!=` (grammar rule 7.a), which cells, value lists and DMN files
  rejected (`'= 18' is not a number`). `= 18` is the test `18`, `= null` the test `null`. `!= x` is
  `not(= x)` for one value (10.3.2.15: "FEEL(e1 != e2) is FEEL(not(e1 = e2))"), so it holds for a missing
  value, which does not equal `x`, and `!= null` holds for any value that is not missing; unlike `not(...)`,
  which goes around a whole cell, it is one test among others (`!= 0, > 10`), and it may name another input
  in a DMN file (`!= home`). On a list column it holds when some element differs; `!= null` is rejected
  there in Praecepta's syntax, where `null` tests the list itself and the other tests its elements (write
  `not(null)` for a list that is there; a DMN file writes the elements' test
  `some x in ? satisfies x != null`). In a DMN file, `= home` of an input that holds a list is rejected when
  the engine is built, as `!= home` is: it is FEEL's `? = home`, an equality of a value and a list, which is
  null (Tables 52 and 53), while the bare `home` asks whether the value is in the list
  (`list contains(home, ?)`, Table 55); `UnaryTests.Equals.explicit` tells the two apart (see *Changed*), and
  `DmnWriter` writes `= home` back as written. `UnaryTests.NotEqual`
  holds it; `DmnWriter` writes it back as `!= x` (on a list column, `some x in ? satisfies x != "PT"`, which
  `DmnReader` reads), and the index, the validation report and every integration treat it as the engine
  does.
- **Date time literals in every form DMN 1.5 has**
  ([#81](https://github.com/brunopacheco1/praecepta/issues/81)): at-literals (grammar rule 65;
  `>= @"2019-03-31"`, `< @"08:30:00"`, `@"P1D"`), whose string's syntax says whether they are a date, a
  time, a date and time or a duration, and the other forms of the date and time functions (rule 60, Table
  72): `date(2025, 1, 31)`, `date(date and time(...))`, `time(8, 30, 0)`,
  `time(8, 30, 0, duration("PT1H"))`, `time(date and time(...))`, `date and time(date(...), time(...))`, and
  `date and time("2025-01-31")`, a date and time string without a time, which is that date at midnight
  (10.3.4.1; the TCK's `0068-feel-equality` has it equal `date and time("2025-01-31T00:00:00")`). Cells,
  value lists and DMN entries read them in columns of their type, and reject one of another type by name
  (`'@"08:30:00"' is a time, not a date`); `DmnWriter` writes them as `date("...")`, `time("...")`,
  `date and time("...")` and `duration("...")`. Input values read from text are unchanged: a date-time input
  is still written with its time.
- **Numbers that start with their fraction or have an exponent**
  ([#81](https://github.com/brunopacheco1/praecepta/issues/81)): a number in a cell, a value list or a DMN
  entry may be written `.5` or `1.2e3` (`1E-2`, `2.5E+1`), as FEEL's numeric literal allows (grammar rule
  35; 10.3.2.3.1: "FEEL supports literal scientific notation, e.g., 1.2e3"), as output expressions already
  read them. `DmnWriter` writes such a number as plain digits (`1200`). A number beyond FEEL's decimal128
  (an exponent past 6144 or -6176, 10.3.2.3.1) has no FEEL value and is rejected, in cells, value lists, DMN
  entries, the arguments of the date and time functions and output expressions alike
  (`'1e999999999' is beyond FEEL's numbers (decimal128)`): written out digit by digit, as the validation
  report and `DmnWriter` write numbers, `< 1e999999999` would exhaust the heap.
- **Comments** ([#81](https://github.com/brunopacheco1/praecepta/issues/81)): `//` to the end of the line
  and `/* ... */`, which DMN 1.5 allows in FEEL (10.3.1.2: "Java-style comments can be used"), are ignored
  outside string literals, in cells, value lists, DMN entries, default output values (`null // no fee` is a
  `null` default, [#92](https://github.com/brunopacheco1/praecepta/issues/92)) and output expressions
  (`< 18 // minors`). In Praecepta's syntax (Excel, CSV and code), a string column keeps them as text, as it
  always has, since an unquoted word there may hold `//` (a URL). `DmnWriter` leaves them out.
- **Times with a zone id** ([#82](https://github.com/brunopacheco1/praecepta/issues/82)): a time may name a
  zone instead of an offset (DMN 1.5, 10.3.4.1: a local time "followed by the character "@", followed by
  [...] a time zone identifier in the IANA Time Zones Database"), as in `time("10:30:00@Europe/Paris")`,
  `@"10:30:00@Europe/Paris"` or, in Praecepta's syntax, `10:30:00@Europe/Paris`; cells, value lists, DMN
  files and map-based inputs rejected it. Such a time is a `feel.ZonedTime` (a local time and a zone id:
  `OffsetTime` cannot hold a zone without its offset, which a zone id has only on a date), bound with
  `PraeceptaEngine.Builder.zonedTimeInput`, written back by `FeelLiterals` and `DmnWriter`, and generated as
  a `ZonedTime` component by the Maven and Gradle plugins and the Quarkus extension when the values written
  for a time column have zone ids (some of them may instead have an offset, or a zone with one fixed offset).
  Two such times in the same zone compare by local time, which is all the TCK asks (`0068-feel-equality`:
  `time("10:30:00@Europe/Paris") = time("10:30:00@Europe/Paris")`). A time in a zone with one fixed offset
  (`Etc/UTC`, `Etc/GMT-2`, `UTC`) is the time at that offset, as DMN 1.5's example of `time(from)` has it
  (Table 72: `time("23:59:00z") + duration("PT2M") = time("00:01:00@Etc/UTC")` is true), and as the TCK has it
  for date-times (`0068-feel-equality`: `date and time("2018-12-08T00:00:00+00:00") = date and
  time("2018-12-08T00:00:00@Etc/UTC")`): read from text, a cell, an output entry or a date and time, it is an
  `OffsetTime` (`FeelTemporals.parseTime("00:01:00@Etc/UTC")` is `00:01Z`), and a `ZonedTime` in such a zone
  that a getter gives is matched, compared and subtracted as one, so a `zonedTimeInput` column also takes
  times at an offset, among which the validation report looks for overlaps and gaps. Such a time is written at
  its offset (`DmnWriter` writes `time("00:01:00Z")`, which reads back equal, and an output that names or
  computes it gives `00:01:00Z`), and the generated component of a time column whose zone ids all have a fixed
  offset is an `OffsetTime`. `FeelTemporals.timeIn` and `withFixedOffset` make such a time, and generated code
  reads time outputs back with `FeelTemporals.parseOffsetTime` and `parseZonedTime`, which take either form.
  Every other comparison of a time with a zone id whose offset changes, with a time in another zone, at an
  offset or without a zone, is left open by DMN 1.5 and by the TCK ("pending RTF equality comparisons with
  zones clarification"); Praecepta does not invent one: such a comparison is FEEL's null, so neither a test
  nor its `not(...)` holds, an interval's ends must be in one zone, and a COLLECT MIN or MAX of such times in
  two zones is null (FEEL's `min` and `max` take comparable items, Table 75, and a built-in function is null
  outside its domain, 10.3.2.16). This choice is recorded in [DMN conformance](docs/DMN-CONFORMANCE.md). The
  index gives each zone id the cells name a line of local times and the other zone ids one class; a
  map-based column whose cells name no zone id takes such a time too, matching only the cells that accept
  any value, and keeps the validation report it had. `FeelTemporals.comparable(a, b)` says whether two
  values compare.
- **Output expressions over dates, times and durations**
  ([#85](https://github.com/brunopacheco1/praecepta/issues/85)): output entries combine dates, times,
  date-times and durations as DMN 1.5 defines it (Tables 57, 59 and 62), where they took strings and numbers
  only and rejected the table when the engine was built
  (`'due' is a date; output expressions combine strings and numbers`). `due + duration("P14D")` is a date,
  `returned - sent` a days and time duration (as are two times or two dates subtracted), `start + @"P1Y"`
  keeps the type of `start`, durations of a kind add, subtract and divide to a number, a duration scales by
  a number, and `-elapsed` is `elapsed * -1`. Their literals are those cells read, at-literals and the date
  and time functions in every form, through one reader. The output is null where FEEL defines no value: a
  date and time with a zone minus one without (Table 57), a date plus a month that does not have its day
  (`date("2025-01-31") + duration("P1M")`, as `date(2025, 2, 31)` is null), a division by zero, a result out
  of range. A years and months duration scaled by a number keeps whole months, toward zero, and a date
  meeting a date and time counts as UTC midnight (10.3.2.3.5), as the DMN TCK's `0100-arithmetic` expects.
  Times subtract as they compare: by instant when both have an offset, by local time when one has none or
  both have a zone id in one zone, and not at all for a time with a zone id and any other (so two times at
  offsets far apart can be more than a day apart; a time in a zone with one fixed offset is a time at that
  offset, [#82](https://github.com/brunopacheco1/praecepta/issues/82)), and a date and time with a zone id moved by months onto a
  local time its zone skips moves forward by the gap; DMN 1.5 leaves those cases open, so they are recorded
  in [DMN conformance](docs/DMN-CONFORMANCE.md). Types FEEL does not
  combine (`due + 1`, `elapsed + tenure`) are still rejected when the engine is built, now naming both types
  (`+ combines a date and a number, which gives null in FEEL`). The engine, the classes the build plugins
  generate (which evaluate through it, with a component that has the zone of the expression's operands:
  `start + duration("PT8H")` of a `ZonedDateTime` input is a `ZonedDateTime`), `praecepta-integration`'s map
  engines and `DmnWriter`, which writes the entries back as read, agree. `praecepta-tck` now also evaluates the TCK's `0099-arithmetic-negation`
  and `0100-arithmetic` literal expressions as output expressions (`OutputExpressionsTckTest`): of their
  1,101 checks, Praecepta reads 489: 276 give the kit's result, 212 are rejected when the engine is built
  where the kit expects null (operands of types FEEL does not combine, counted apart, as they give no result),
  and one differs, a power that is not whole, which the kit gives to 13 digits where FEEL's numbers have 34; the other 612 use functions, lists,
  contexts, booleans, `null` operands or hour 24. The decision-table results in `RESULTS.md` are unchanged.
- **Missing elements in list inputs** ([#84](https://github.com/brunopacheco1/praecepta/issues/84)): a list
  may hold missing (null) elements, as FEEL lists may, where 0.4 and 0.5 threw `InvalidInputException`
  ("holds a missing value"). They get FEEL's three-valued answers (DMN 1.5, Tables 49, 50 and 75): a literal
  is false for a missing element and a comparison or an interval unknown, and a cell's tests are joined over
  the elements with FEEL's `or`, so `list contains(?, "PT")` matches `["PT", null]`,
  `not(list contains(?, "PT"))` matches `["BR", null]`, `some x in ? satisfies x >= 18` matches
  `[20, null]`, and `not(some x in ? satisfies x >= 18)` does not match `[10, null]` (`false or null` is
  null). A DMN cell may ask for a missing element with `list contains(?, null)`, read by
  `CellParser.parseFeelList` as the new test `UnaryTests.NullElement` and written back by `DmnWriter`;
  Praecepta's syntax has no form for it, as `null` there asks whether the list itself is missing
  (`? = null`), which it still does. A null element of a `Collection`, a blank one (by Praecepta's convention
  that blank text is missing, as for single values, though FEEL's `""` is a string), and `null` in a list's
  text (`["PT", null]`, `BR, null`), is a missing element; the text `null` alone is still no list. Declared input
  values apply to the elements that are there. A cell naming a list input (`Flu Symptoms`) is
  `list contains(Flu Symptoms, Symptom)` (Table 55), so a missing value is in a list that holds a missing
  element. The engine, the classes the Maven and Gradle plugins generate and the framework integrations' map
  engines all evaluate them alike.
- **Analysis of rules that test list columns**
  ([#78](https://github.com/brunopacheco1/praecepta/issues/78)): the validation report, and so the Maven and
  Gradle plugins' build-time check, the Quarkus build and the Spring Boot and Micronaut startup checks, now
  look at rules whose cell in a list column is not `-`, which 0.4 and 0.5 left out. A list counts as the set
  of its elements' classes in the column's index, so rules `"PT"` and `"BR"` overlap under UNIQUE (on
  `["PT", "BR"]`), `[20..30]` after `>= 18` can never be selected under FIRST, and two rules `"PT"` and
  `"BR"` with declared values `"PT","BR"` leave the gap `nationalities = []`. Overlaps and unreachable rules
  count every list, missing lists and lists holding missing elements included; gaps are searched among lists
  of values (as for single values, missing ones are not) and described by the elements such lists hold,
  `nationalities has no element in "PT", nationalities has an element in "ES"`, with an example list
  (`{nationalities=[ES]}`). No bound on the length of lists is needed: each question is decided per rule and
  element class. A table with several list columns branches on the minimal sets of rules the lists of each
  but the last can leave; past 1024 of them a rule is not reported unreachable, or the table's gaps are not
  reported, rather than reported wrongly. The report lists the first 100 overlapping pairs, in rule order,
  as it lists the first 100 gaps: rules that each name another value of a list column all overlap, so a UNIQUE
  table of 2,000 such rules has nearly 2,000,000 pairs. Which earlier rules cover a rule on the last list
  column is found with a few mask operations per rule and element class, so a list column with a value per
  rule builds as quickly as a string column. Tables without list columns get the same report as before, but
  for the cap on overlapping pairs (see *Changed*).
- **A default output on a complete table is reported**
  ([#91](https://github.com/brunopacheco1/praecepta/issues/91)): DMN 1.5, 10.3.2.10, "A complete decision
  table SHALL NOT specify a default output value", since no input could reach it. The validation report has
  a new issue kind, `ValidationReport.Kind.UNREACHABLE_DEFAULT_OUTPUT`, an ERROR, when a table declares a
  default output (`defaultOutputEntry`, or `Builder.defaultOutput`) and every input matches a rule: a search
  over the index's classes, like the other analyses, that unlike the gap search also visits a missing value
  in every column (which the engine accepts, and `-` matches) and the strings no rule mentions in a column
  without declared values. So a table whose rules cover every declared value but not a missing one is not
  reported: its default is what a missing input gives. A list column is searched as every list it takes, a
  missing one, the empty one and lists holding missing elements included (with the list analysis of
  [#78](https://github.com/brunopacheco1/praecepta/issues/78)), and a time column of map-based inputs, or of
  lists, whose cells name no zone id as every time it takes, one with a zone id
  ([#82](https://github.com/brunopacheco1/praecepta/issues/82)) included, which only the cells that accept
  any value match. Rules that compare with another input are left out, as from the other analyses, so a
  table complete only through them is not reported. Its message is
  `ERROR every input matches a rule, so the default output is never given (a complete table declares no default output: DMN 1.5, 10.3.2.10)`,
  and `Decisions.describe()` shows it with the kind `UNREACHABLE_DEFAULT_OUTPUT`. The TCK's tables with
  default outputs are not complete, so its results are unchanged.
- **The Gradle plugin on the Gradle Plugin Portal**
  ([#93](https://github.com/brunopacheco1/praecepta/issues/93)), where Gradle looks for plugins by default,
  so `plugins { id("io.github.brunopacheco1.praecepta") version "..." }` needs no `pluginManagement`
  repository. The Portal serves the same jars and POM as Maven Central: the release uploads the files Maven
  built, fetched from Maven Central, and does not rebuild them with Gradle.
- **[docs/DMN-CONFORMANCE.md](docs/DMN-CONFORMANCE.md)**
  ([#86](https://github.com/brunopacheco1/praecepta/issues/86)): the cases DMN 1.5 and the TCK leave open,
  with what each says and what Praecepta does, kept in the repository rather than in an issue, and linked
  from the README and `praecepta-tck/RESULTS.md`: `-` and a missing input, values outside the declared input
  values, intervals whose ends are missing or out of order, `=` between a time with a zone and one without,
  times at different offsets, and, new in 0.6, a `null` default beside output values, whether a missing
  input counts towards a complete table, how a time with a zone id compares with other times, and how two
  times in different zones subtract. COUNT with no match is marked settled (0.5.0). It also says how
  Praecepta returns DMN's null result: no output, or an output whose value is null. The README no longer
  calls those choices FEEL's.
- `PraeceptaEngine.Builder.logValidationReport(boolean)`: whether `build()` logs the validation report as a
  warning through `System.Logger`, as it always did and still does by default. Turn it off when you report
  `validationReport()` yourself ([#95](https://github.com/brunopacheco1/praecepta/issues/95)).
  `praecepta-integration` gains `Decisions.load(sources, failOn, logReports)` and
  `Decision.of(location, table, logReport)` to build its engines so; `Decisions.load(sources, failOn)` and
  `Decision.of(location, table)` keep the engine's logging.
- **The framework integrations built as native executables in CI**
  ([#99](https://github.com/brunopacheco1/praecepta/issues/99)): `praecepta-native-tests` (not published; in
  the reactor only with the `native-frameworks` profile) holds a small Spring Boot, Micronaut and Quarkus
  application. Each is built as a GraalVM native executable with its framework's own native build (Spring
  Boot's `native` profile, with Spring AOT; Micronaut's `-Dpackaging=native-image`; Quarkus' `-Dnative`,
  with a DMN file under `src/main/resources/rules/` and a CSV table declared in `application.properties`),
  started, and made to evaluate decisions through the engines and the `Decisions` bean it injects, whose
  answers it checks. The `Native frameworks` workflow runs them on main, weekly, and on pull requests that
  change a framework module, the integration core, the compiler or the loader (with which the Quarkus build
  compiles its CSV table), the engine's native-image metadata or the applications, with GraalVM for JDK 25, and the Micronaut one
  with JDK 21 too (Spring Boot 4 and Quarkus 3.40 need GraalVM for JDK 25).

### Changed
- **An unquoted string cell that starts with `=` or `!=` is now a test**
  ([#81](https://github.com/brunopacheco1/praecepta/issues/81)): in Praecepta's syntax (Excel, CSV and
  code), `= PT` was the string `= PT`, and is now the test `= "PT"`; `!= PT` now matches every value but
  `PT`. **Upgrade note:** this changes results silently; before upgrading, search your string columns for
  cells that start with `=` or `!=` and quote them (`"= PT"`) if they mean the text.
- **Builds and startups fail on a default output that no input can reach**
  ([#91](https://github.com/brunopacheco1/praecepta/issues/91)): the new issue is an ERROR, the default
  `failOn` of the Maven and Gradle plugins and the default `fail-on` of the Spring Boot, Micronaut and
  Quarkus integrations, so a complete table with a default output that built or started in 0.5 now fails,
  naming the decision. Remove the default output (it is never given), or set `failOn`/`fail-on` to `NONE`
  until the table is fixed. Engines built directly fail only with `failOn(Severity.ERROR)`, as before.
  `ValidationReport.Kind` has a fifth constant, so an exhaustive `switch` over it needs a case for it.
- **Upgrade note:** tables with list columns may now get validation findings they did not get before
  ([#78](https://github.com/brunopacheco1/praecepta/issues/78)): overlaps under UNIQUE are errors, so an
  engine built with `failOn(Severity.ERROR)`, a Maven or Gradle build, a Quarkus build or a Spring Boot or
  Micronaut application at the default `fail-on` stops on such a table where it did not; the rules involved
  are named in the report.
- **The report lists at most 100 pairs of overlapping rules (UNIQUE) or of rules with conflicting outputs
  (ANY)** ([#78](https://github.com/brunopacheco1/praecepta/issues/78)), the first in rule order, as it lists at
  most 100 gaps; 0.5 listed every pair. The report's severity, and so whether a build or a startup fails, is
  unchanged; code that counts these issues sees at most 100.
- `UnaryTests.Equals` has a second component, `explicit`
  ([#81](https://github.com/brunopacheco1/praecepta/issues/81)): whether a name is written after `=`
  (`= home`), which FEEL reads as an equality rather than as the bare name's membership test of a list. It
  is false for literals, for which `= x` and `x` are the same test, and the constructor with one argument
  remains; a record pattern that deconstructs `Equals` needs the new component.
- **Upgrade note:** a list input holding a missing element is evaluated rather than rejected
  ([#84](https://github.com/brunopacheco1/praecepta/issues/84)); code that relied on the
  `InvalidInputException` to catch such lists must check them itself.
- **`DmnReader` uses the JDK's own XML parser**
  ([#96](https://github.com/brunopacheco1/praecepta/issues/96)): it created its parser with
  `DocumentBuilderFactory.newInstance()`, which JAXP looks up through the
  `javax.xml.parsers.DocumentBuilderFactory` system property and the class path's service files, and now
  with `newDefaultInstance()`, the JDK's built-in parser, which its security settings (no DTDs, no external
  entities) are written for. **Upgrade note:** an application with another DOM parser on the class path,
  such as Xerces, or with that system property set, used to read DMN files with that parser and now reads
  them with the JDK's, with its security settings applied as intended; a malformed file's message is the JDK
  parser's. The engine's native-image metadata no longer registers JAXP's service file
  (`META-INF/services/javax.xml.parsers.DocumentBuilderFactory`), which only that lookup needed; it still
  keeps the parser's messages.
- `DecisionTable.OutputColumn` has a fifth component, `hasDefault`
  ([#92](https://github.com/brunopacheco1/praecepta/issues/92)): whether the output declares a default
  value, which tells a default of `null` from none. The constructor with four arguments remains and sets it
  when the default value is not null; the canonical one rejects a default value without `hasDefault`. A
  record pattern that deconstructs `OutputColumn` needs the new component.
- `UnaryTests.Test` permits a fifth record, `NullElement`
  ([#84](https://github.com/brunopacheco1/praecepta/issues/84)): an exhaustive `switch` over a cell's tests
  needs a case for it. `DmnWriter.render` (of a single-value cell) rejects it with an
  `IllegalArgumentException`; `renderList` writes it.
- **`FeelTemporals.parseTime` returns `Object`**
  ([#82](https://github.com/brunopacheco1/praecepta/issues/82)), where it returned `Temporal`, since a time
  with a zone id is a `ZonedTime` (one in a zone with one fixed offset, such as `Etc/UTC`, is the `OffsetTime`
  at that offset); a caller that assigned the result to a `Temporal` casts it. `FeelTemporals.compare` throws an
  `IllegalArgumentException` for two values that are not `comparable`, which only a time with a zone id whose
  offset changes makes.
- **The published POMs no longer import the JUnit BOM**
  ([#98](https://github.com/brunopacheco1/praecepta/issues/98)): the parent POM, which every published
  module inherits, imported `org.junit:junit-bom` in its `dependencyManagement`, as did the Spring Boot
  starter and the Micronaut module, so every build that read a Praecepta POM (Maven and Gradle alike, the
  Gradle plugin's marker included) resolved the JUnit BOM, although no published module depends on JUnit.
  The parent now declares the JUnit artifacts the build uses (`junit-jupiter`, its `-api`, `-engine` and
  `-params`, and `junit-platform-commons`, `-engine` and `-launcher`) each at `junit.version`. Every module
  resolves the same JUnit as before.

### Fixed
- **A `null` default output value is a default**
  ([#92](https://github.com/brunopacheco1/praecepta/issues/92)): `DmnReader` read
  `<defaultOutputEntry><text>null</text></defaultOutputEntry>` as no default, so a table with several
  outputs whose declared defaults were all `null` gave no output when no rule matched. DMN 1.5 builds the
  default output from the outputs' defaults, a context with an entry per output (10.3.2.10, step 2; Table
  46), and gives null only when no default is specified. `DmnReader` now keeps a `null` default
  (`OutputColumn.hasDefault`, see *Changed*), `DmnWriter` writes it back, and
  `DecisionTable.defaultOutput()` is present when any output declares a default; the engine, the generated
  classes and the framework integrations' map-based engine all take it from there. **This changes results**
  for tables that declare a `null` default: where no rule matches, they now give an output whose values are
  null (`[{Status=null, Rate=null}]` in the integrations, an output record with null components in a
  generated class, a present `Optional` for a single-hit table or an aggregation, COUNT included) instead of
  none. A blank `defaultOutputEntry` is still no default.
- **SUM, MIN and MAX of a missing output are missing**
  ([#90](https://github.com/brunopacheco1/praecepta/issues/90)): a COLLECT aggregation skipped the matching
  rules whose output was missing (a `null` output entry, an output that names a missing input, an expression
  with a missing operand or a division by zero), so outputs of `10` and null summed to `10`. DMN 1.5
  aggregates with FEEL's `sum`, `min` and `max` (8.2.11; 10.3.2.10, step 3b), which give null for a list
  that holds null, as null is outside their parameters' domain (10.3.4.4, 10.3.2.16). The engine now applies
  this itself, before the output strategy: under SUM, MIN or MAX, a table with one output whose output is
  missing in a matching rule gives that rule's output, converted by the strategy, and `sum`, `min` and `max`
  of an `OutputStrategy` only ever see outputs that are present. COUNT counts every matching rule, as
  before, and no rule matching still gives the default output or none. **This changes results silently**:
  where some matching rules have an output and others have none, a framework integration's engine now gives
  `[{fee=null}]` where it gave the sum, minimum or maximum of the others, a generated class an output whose
  component is null (`Optional[FeesOutput[fee=null]]`), and the engine the missing rule's output; a table
  that wants the old behaviour can give such rules an output of `0` (for SUM) or split them out. Engines
  built in code with several outputs, which DMN does not aggregate, still leave a missing output to their
  strategy. The generated aggregation strategy no longer checks for null, and its `evaluate` says
  `(null if one of them is null)`, so the generated class of a COLLECT table with SUM, MIN or MAX changes in
  those lines.
- **Validation issues were logged twice in the integrations**
  ([#95](https://github.com/brunopacheco1/praecepta/issues/95)): the Spring Boot starter and the Micronaut
  module logged each issue as a warning, one line per issue, and the engine logged the whole report again
  through `System.Logger` (which Spring Boot routes to its own logging); the Quarkus extension logged the
  issues at build time and its engines logged them again when the application started. `DecisionsLoader`,
  which the three use, now builds the engines without their own logging, and Quarkus' runtime does too, so
  each issue is logged once, by the framework's logger (in Quarkus, by the build). The engine that
  `praecepta-compiler` validates a table with no longer logs either, since the Maven and Gradle plugins (and
  Quarkus, for the tables it compiles) log `CompiledTable.report()` themselves; another build tool using
  `TableCompiler` logs the report as [docs/INTEGRATIONS.md](docs/INTEGRATIONS.md) describes. The classes the
  build plugins generate are unchanged: their engines still log the report when the application loads them.
- **Spring Boot starter: `@Named` engines under Spring AOT** (found by the native build of
  [#99](https://github.com/brunopacheco1/praecepta/issues/99)): an application processed ahead of time
  (every Spring native image, and the JVM's AOT mode) did not start when a bean injected an engine with
  `@Named("<decision name>")`; `@Qualifier` worked. Spring writes a bean definition's qualifiers from a set
  in which two qualifiers with the same value are one, so only the `@Qualifier` one reached the generated
  code. The starter's AOT processor now writes both.

## [0.5.0] - 2026-11-12

Integrations: Praecepta now fits the build and the framework an application already uses. A Spring
Boot starter, a Quarkus extension and a Micronaut module load DMN decision tables as engine beans and
refuse to start (Quarkus: to build) when a table is invalid; a Gradle plugin generates the same classes
as the Maven plugin; and applications build as GraalVM native images with no configuration for
Praecepta. What the integrations share is in two new modules, `praecepta-compiler` (the Maven plugin's
build-time core, now independent of Maven) and `praecepta-integration` (DMN files to named engines);
the engine still has no dependencies. Three fixes bring tables closer to DMN 1.5: an output's default
value is the result when no rule matches, quoted strings read FEEL's escape sequences, and strings are
ordered by character. The DMN conformance kit (TCK) still passes 83 of its 86 decision-table checks;
the other three need decision requirement graphs
([#14](https://github.com/brunopacheco1/praecepta/issues/14)). Read *Fixed* before upgrading if your
DMN tables declare default output values (they now give that output instead of none), type a single
output through their decision rather than its output clause (the output, and a generated record's
component, now take that type), hold quoted strings with a backslash (`"C:\temp"` now holds a tab,
silently; a path is written `"C:\\temp"`), or COUNT matching rules (no match now gives no output, not 0),
and *Changed* if you deconstruct `DecisionTable.OutputColumn` with a record pattern.

### Added
- **`praecepta-spring-boot-starter`** ([#20](https://github.com/brunopacheco1/praecepta/issues/20)):
  Spring Boot 4 auto-configuration. At startup it loads the DMN files at `praecepta.locations`
  (`classpath*:rules/**/*.dmn` by default), registers a `Decisions` bean (`praeceptaDecisions`) and one
  engine bean per decision table, `PraeceptaEngine<Map<String, String>, Map<String, String>>` injected
  with `@Qualifier("<decision name>")` (or `@Named`, as in Micronaut and Quarkus), and stops the
  application, listing every problem, when a table cannot be loaded or has validation issues at
  `praecepta.fail-on` (`ERROR` by default); other issues are logged as warnings. With Actuator, the
  endpoint `praecepta` reports each decision's columns and validation issues. `praecepta.enabled=false`
  turns it off. Configuration metadata gives IDEs the keys. Spring AOT processes the starter (for a
  Spring native image or the JVM's AOT mode): the tables are validated then, the engine beans are those
  of the decisions found then, and the tables are read again when the application starts.
- **Quarkus extension** ([#76](https://github.com/brunopacheco1/praecepta/issues/76)):
  `praecepta-quarkus` (with its build-time module, `praecepta-quarkus-deployment`), for Quarkus 3.40 and
  later. While Quarkus builds the application, it finds the DMN files under `rules/` on the class path
  (`quarkus.praecepta.locations`), compiles the Excel and CSV tables declared under
  `quarkus.praecepta.tables."<key>"` with the Maven plugin's settings in kebab-case, validates them and
  fails the build on the configured issues (`quarkus.praecepta.fail-on`), listing every problem at once.
  The application gets a `Decisions` bean and one map-based engine bean per decision, injected with
  `@Identifier("Discount")` (or `@Named`), with the validation reports at runtime. In dev mode a changed
  table restarts the application (a new file under a `file:` location needs a manual restart, as Quarkus
  watches files, not directories). Apache POI stays in the build; the extension uses no reflection, but
  the native-image workflow does not build a Quarkus application yet. Like any Quarkus extension it
  depends on `quarkus-arc`, and its deployment module on `quarkus-arc-deployment`. That brings Quarkus'
  build-time core (EPL-2.0, UPL-1.0, and GPL-2.0 with the Classpath exception) into the deployment
  module only. The licence check allows these licences for that module alone, and Jakarta EE APIs
  (EPL-2.0 OR GPL-2.0 with the Classpath exception) for every module.
- **`praecepta-micronaut`** ([#77](https://github.com/brunopacheco1/praecepta/issues/77)): Micronaut 4
  applications get their DMN decision tables as beans. At startup the module loads the files
  `praecepta.locations` finds (`classpath*:rules/**/*.dmn` by default) into a `Decisions` bean and
  registers one engine per decision, injected with `@Named("Discount")`. Unreadable or invalid tables,
  and validation issues at `praecepta.fail-on` (`ERROR` by default), stop startup with every problem
  listed; other issues are logged as warnings. With `micronaut-management`, the `praecepta` endpoint
  reports every decision and its validation issues (`/praecepta`, `/praecepta/{name}`). Micronaut is
  `provided`, and the module needs no reflection. `praecepta.enabled=false` turns it off.
- **Gradle plugin** ([#18](https://github.com/brunopacheco1/praecepta/issues/18)), id
  `io.github.brunopacheco1.praecepta`: does for Gradle builds what the Maven plugin does, through
  `praecepta-compiler`, so the generated classes and DMN resources are the Maven plugin's byte for byte
  (but for the tool they name). The `praecepta` extension takes the Maven plugin's settings (`tables {
  register("discount") { source = file(...); hitPolicy = "FIRST"; inputs { column("age") { type =
  "NUMBER" } } } }`), except that a table's generated class is named by `className`, since `name` is the
  name it is registered under. The `generatePraecepta` task feeds the `main` source set, is cacheable
  (across machines: tables count by name and content) and works with the configuration cache. It runs on
  Gradle 8.5 and later with Java 21+, and is published to Maven Central with its plugin marker
  (`io.github.brunopacheco1.praecepta:io.github.brunopacheco1.praecepta.gradle.plugin`), not to the
  Gradle Plugin Portal.
- **GraalVM native images** ([#19](https://github.com/brunopacheco1/praecepta/issues/19)): applications
  using the engine, `praecepta-integration`, `CsvLoader` and the classes the Maven and Gradle plugins
  generate build as native executables with no configuration for Praecepta. The jars carry their
  reachability metadata
  (`META-INF/native-image/io.github.brunopacheco1/<artifactId>/resource-config.json`): the engine keeps
  the JDK XML parser's messages, without which a malformed DMN file failed natively with a
  `MissingResourceException`, and the integration core registers the default location's files
  (`rules/**/*.dmn`). `ExcelLoader` does not work in native images (Apache POI); compile Excel tables at
  build time instead. A `Native image` workflow builds and runs a test application with GraalVM for JDK
  21 and 25. See [Native images](README.md#native-images).
- **`praecepta-compiler`**: the build-time core of the Maven plugin (`TableCompiler`, and the source
  generation it drives) as a module of its own, independent of Maven, so the Gradle plugin
  ([#18](https://github.com/brunopacheco1/praecepta/issues/18)) and the Quarkus extension
  ([#76](https://github.com/brunopacheco1/praecepta/issues/76)) generate exactly what the Maven plugin
  does. `TableCompiler.compile(TableDefinition, CompilerOptions)` returns a `CompiledTable` with the
  table, its validation report, its DMN and the generated sources, and `CompiledTable.write(sourceRoot,
  resourceRoot)` writes them; `CompilerOptions` names the tool in the generated files and how messages
  name its settings. The Maven plugin's goal, configuration and messages are unchanged; for its generated
  files, see *Fixed*.
- **`praecepta-integration`**: what the Spring Boot, Micronaut and Quarkus integrations share, with no
  dependency but the engine. `TableLocations` finds DMN files by pattern (`classpath*:rules/**/*.dmn`,
  `file:...`) in directories and jars; a class path pattern with wildcards must start with a directory,
  since the class path's roots cannot be listed inside jars. `Decisions.load(sources, failOn)` builds one
  engine per decision table, bound to maps of text (`PraeceptaEngine<Map<String, String>, Map<String,
  String>>`), keeps each validation report, and fails with every problem at once (`DecisionsException`):
  unreadable or invalid files, two decisions with one name, and validation issues at the given severity.
  COLLECT aggregations give one map with the aggregate, as DMN 1.5 defines them over a single output:
  SUM adds numbers with FEEL's 34 digits and keeps their scale (`10.50` and `1.50` give `12.00`), MIN and
  MAX take the smallest or largest value of any ordered type (a string, a date, a duration...), and COUNT
  counts outputs of any type. `DecisionsLoader` is what the three frameworks do with their settings
  (`locations`, `fail-on`): it finds the files through the framework's own resource lookup, loads them,
  words every problem alike and logs what it loaded. `Decisions.describe()` gives the reports as plain
  maps for management endpoints. The design shared by the integrations is in
  [docs/INTEGRATIONS.md](docs/INTEGRATIONS.md).
- `ValidationReport.Severity.failOn(String)` reads a `failOn` setting (`ERROR`, `WARNING` or `NONE`, in
  any case, surrounding spaces ignored) as every build-tool and framework integration now does.
- `AggregationOperator.check(outputs)`: whether DMN defines the aggregation for a table's outputs (a single
  output; SUM over numbers, MIN and MAX over any type but boolean, COUNT over any), with the reason if not.
- `FeelLiterals.value(String, ColumnType)` reads back the plain text `FeelLiterals.text` writes.
- `DmnReader.readAll(InputStream)` reads every decision table of a DMN model, in document order.
- `feel.FeelStrings.compare(String, String)`: FEEL's order of strings, by code point (see *Fixed*,
  [#83](https://github.com/brunopacheco1/praecepta/issues/83)).
- `PraeceptaEngine.Builder.defaultOutput(PraeceptaOutput)`, `DecisionTable.defaultOutput()` and
  `DecisionTable.OutputColumn.defaultValue()`: the output when no rule matches (see *Fixed*,
  [#79](https://github.com/brunopacheco1/praecepta/issues/79)).

### Changed
- `DecisionTable.OutputColumn` has a fourth component, `defaultValue`
  ([#79](https://github.com/brunopacheco1/praecepta/issues/79)). Its constructors with two and three
  arguments remain; a record pattern that deconstructs it needs the new component.
- The release publishes every module but the benchmarks and the TCK runner, found by the build rather
  than listed, so new modules need no change to the release, the SBOM checks or the website. Rebuilding
  a release from 0.5.0 on uses `-pl '!praecepta-benchmarks,!praecepta-tck'` (see
  [docs/RELEASING.md](docs/RELEASING.md)).

### Fixed
- **Default output values** ([#79](https://github.com/brunopacheco1/praecepta/issues/79)): `DmnReader`
  read an output's value list but skipped its `defaultOutputEntry`, so a table that declares a default
  gave no output when no rule matched, with no warning. DMN 1.5 says the default is then the result
  (8.2.12; Table 34; 10.3.2.10, step 2: "if a default output value d is specified, DTI=FEEL(d)"), which
  applies before the hit policy and any aggregation. The engine now returns that default output,
  converted once when it is built: alone under every hit policy, as the one element of a multi-hit
  result, and as the result of a COLLECT aggregation, COUNT included (`[Status=Declined, Rate=Standard]`
  for the TCK's `0108-first-hitpolicy`, rather than `[]`). An output without a default is null in it.
  Tables without defaults behave as before. `DecisionTable.OutputColumn` gains `defaultValue` (plain
  text, like a rule's output; the three-argument constructor keeps none), so a record pattern over it
  needs the new component; `DecisionTable.defaultOutput()` builds the output, and
  `PraeceptaEngine.Builder.defaultOutput(PraeceptaOutput)` sets one for a table built in code
  (`table(...)` takes the table's). `DmnReader` reads defaults that are literals of the output's type
  (`null` is no default) and, when the output lists its values, one of them ("The default output value is
  one of the output values", Table 46); it rejects any other default naming the decision and output, and
  `DmnWriter` writes them back. The Maven plugin generates the same classes; a DMN table's default reaches its
  `evaluate`, whose Javadoc then says so, and a time or date-time default counts when deciding whether
  the output's component has a time zone. Gaps are still reported for a table with a default, since no
  rule covers them.
- **String literals in cells read FEEL's escape sequences**
  ([#80](https://github.com/brunopacheco1/praecepta/issues/80)): in a quoted string of a cell, an input
  or output value list or a DMN output entry, a backslash used to mean "the next character as it is", so
  `"a\tb"` was `atb` and `"caf\u00e9"` was `cafu00e9`. They now read as DMN 1.5 has them (grammar rule
  64, 10.3.1.1), in Praecepta's syntax and in strict FEEL alike, and as output expressions have read
  them since 0.4.0: `\n`, `\r`, `\t`, `\"`, `\\`, `\'`, and a character by its code point (`\u00e9`,
  `\U01F40E`, or a surrogate pair `\uD83D\uDC0E`). **This changes some quoted strings silently**: a
  backslash followed by `n`, `r`, `t`, `'`, `"`, `\`, `u` or `U` and hexadecimal digits is now an escape
  sequence, so `"C:\temp"` holds a tab (and no longer matches the path `C:\temp`) and `"D:\new"` a line
  feed; search your tables' quoted strings for backslashes before upgrading. A backslash before any other
  character is rejected (`\q is not an escape sequence; write \\ for a backslash`). A quoted Windows path
  needs its backslashes doubled (`"C:\\temp"`); unquoted words keep their backslashes. In strict FEEL (DMN
  files), a quoted string may no longer hold a line break itself (U+000A to U+000D, grammar rules 33 and
  62), in cells and output entries alike: it is written `\n` or `\r`. `FeelLiterals.literal`, and so
  `DmnWriter`, writes a line feed, a carriage return and a tab as `\n`, `\r` and `\t` (and the other
  vertical space, U+000B and U+000C, as code points).
- **Strings are ordered by character** ([#83](https://github.com/brunopacheco1/praecepta/issues/83)):
  comparisons and intervals of strings (`< "N"`, `["A".."M"]`) used Java's `String.compareTo`, which
  compares UTF-16 code units, while FEEL orders strings lexicographically by character, a Unicode code
  point (DMN 1.5, Table 54 and 10.3.2.3.2). The two differ when a character beyond U+FFFF (an emoji,
  many CJK ideographs), which UTF-16 writes as two surrogates, meets one from U+E000 to U+FFFF: the cell
  `< "～"` (U+FF5E) matched `"🐎"` (U+1F40E), and `["～".."🐎"]` was rejected as starting after it ended.
  The new `feel.FeelStrings.compare` orders strings by code point; the index, the validation report's
  examples and `FeelTemporals.compare` use it. Other strings compare as before. One known deviation
  remains: Table 54 pads the shorter string with U+0000 before comparing, so a string followed by U+0000
  is not after it in FEEL, while here it is.
- **A single output takes its decision's type**: DMN 1.5 says "The OutputClause of a single output
  decision table SHALL NOT specify a typeRef" (Table 34), so a conformant table types its result through the
  decision table's `typeRef` or the decision's `variable`, which `DmnReader` ignored: such an output was
  read as a string. It now takes that type when its output clause has none: the type itself for a
  single-hit table or a SUM, MIN or MAX, the item type of a list for a multi-hit table, and none for COUNT
  (whose result is a number, whatever it counts); a type that says nothing of one output, such as a
  structure, leaves it a string as before. So the TCK's `0114-min-collect-hitpolicy`,
  `0115-sum-collect-hitpolicy` and `0020-vacation-days` load in the framework integrations, and the Maven
  and Gradle plugins generate a `BigDecimal` component for such a number output where they generated a
  `String`.
- **A COUNT that no rule matches gives no output, not 0**: DMN 1.5 deals with "no rules match" before any
  aggregation (10.3.2.10, step 2: "if a default output value d is specified, DTI=FEEL(d)", "else
  DTI=null"; step 3b aggregates only the rules that match), so a COLLECT table with COUNT (`C#`) gives its
  default output when no rule matches, and null without one. Since 0.4.0 it gave 0. **This changes results
  silently**: where no rule matches and the table declares no default, the engine now returns an empty list,
  a generated class an empty `Optional`, and a framework integration's engine no map, where they returned 0
  (`[{fee=0}]` in the integrations); code that reads the count must take an empty result as no match, or the
  table can declare a default output value of `0`. SUM, MIN and MAX already gave no output there, so every
  aggregation now agrees, in the engine, the generated classes and `praecepta-integration` alike.
  `OutputStrategy.count` is now called only for one or more matches (and once when the engine is built, as
  before, so a strategy without it still fails there). A generated aggregation's `evaluate` says what it
  returns (`@return the number of matching rules, or empty if no rule matches`), so the generated classes of a
  COLLECT table with an aggregation change in that Javadoc line.
- **Generated aggregations** sum with FEEL's 34 significant digits (DMN 1.5, 10.3.2.3.1), as the framework
  integrations do, where they added exactly; a sum that needs more digits is rounded, half to even.
- `failOn` ignores surrounding spaces in the Maven and Gradle plugins too (`"ERROR "`), as in the
  framework integrations: every integration reads it with `ValidationReport.Severity.failOn`.

## [0.4.0] - 2026-11-11

Inputs that hold lists, output entries that are expressions, times and date-times with a time zone,
and compact masks for large tables. The features work together: a list may hold times with a time
zone, and a list column's elements are looked up in masks of either form. The DMN conformance kit
(TCK) now passes 83 of its 86 decision-table checks (was 78); the other three need inputs computed
by other decisions ([#14](https://github.com/brunopacheco1/praecepta/issues/14)). Tables with a value
per rule, such as a price list by product code, take about a quarter of the memory and evaluate
faster. `ColumnType` has no new constants (a list column keeps its element type), but read *Changed*
before upgrading if you deconstruct `PraeceptaOutput` or `DecisionTable` with record patterns, switch
over the value types of a cell (`UnaryTests`), or feed map-based inputs to tables that compare times.

### Added
- **Inputs that hold lists** ([#25](https://github.com/brunopacheco1/praecepta/issues/25)): a column
  may hold several values, such as a customer's nationalities. Bind it with
  `listInput("nationalities", Customer::nationalities)` (strings) or
  `listInput("ages", ColumnType.NUMBER, Customer::ages)`, or with map-based inputs declare it with
  `listColumnType(column, type)` and pass a FEEL list as text (`["PT", "BR"]`, or `PT, BR`). A cell
  of a list column holds when **some element** passes one of its tests: `"PT","ES"` matches a list
  holding `"PT"` or `"ES"`, `>= 18` one with an element of at least 18. `not(...)` holds when **no
  element** does, so `not("PT")` reads "without PT". As in FEEL's `list contains`, a missing (null)
  list makes every test unknown, so it matches only `-` and `null`, while an empty list matches no
  test, and so every `not(...)`. Elements may not be missing, must be of the Java types a getter of
  a single value returns (or text), and declared input values apply to them; a table's input of single
  values cannot be bound as a list. The elements of a TIME or DATE_TIME list may have a time zone or
  not, each compared as a single value of its kind is: by instant when the element and the cell's
  literal both have a zone, else by local time. The index ORs the masks of the elements' values, a few word operations per element (only on
  an element's own words when its mask is sparse and no cell of the column is a `not(...)`), then
  ANDs across columns as usual, list columns after the others with as many `-` cells. `DecisionTable` gains `listInputs`, and `DecisionTable.cell(rule, column)` parses a cell as
  the table holds it.
  - **DMN:** strict FEEL compares a list as a whole (`"PT"` never equals `["PT","BR"]`), so a list
    column's entries are written with FEEL's list functions, joined with `or`:
    `list contains(?, "PT")`, `some x in ? satisfies x >= 18`, `some x in ? satisfies x in [18..65)`,
    `? = null`, and `not(...)` around them (`CellParser.parseFeelList`, `DmnWriter.renderList`).
    `DmnReader` reads columns typed by a collection item definition (`isCollection="true"`), with
    allowed values on the item type, and `DmnWriter` writes them back so.
  - **A cell that names a list input** holds when the column's value is in that list, as DMN reads
    `Flu Symtoms` in the TCK's `0039-dt-list-semantics` (and `not(...)` when it is not). `DmnReader`
    takes the list from the named input's `inputData` type. Comparisons with a list (`> limits`) are
    rejected, since FEEL never orders a value against a list.
  - **The Maven plugin** declares a list column with `<list>true</list>` and generates a
    `java.util.List` component for it (also for named list inputs of a DMN table).
  - **Validation:** a list's matches cannot be read from the classes of single values (rules `"PT"`
    and `"BR"` overlap on `["PT","BR"]`), so rules whose cell in a list column is not `-` are left
    out of the static analysis, as rules that compare with another input are: they never count as
    overlapping or hiding another rule, and gaps are not searched while there are any.
- **Output entries that are expressions** ([#71](https://github.com/brunopacheco1/praecepta/issues/71)):
  an output may compute its value from literals and inputs with `+`, `-`, `*`, `/`, `**`, unary minus
  and parentheses, as in `Symptom + " is in the list of Flu symptoms"`, `(price - discount) * 1.2` or
  `amount * (1 + rate) ** years` (`feel.OutputExpression`). `+` joins two strings or adds two numbers,
  the others take numbers; numbers are decimals, every result is rounded to 34 digits, ties to even
  (FEEL's decimal128; DMN 1.5, Tables 57, 59 and 60), and a computed number is given without trailing
  zeros (`12`, not `12.00`). As FEEL has it, unary minus binds tighter than `**` (`-4 ** 2` is 16) and
  `**` associates to the left; an exponent may be any number, so `2 ** 0.5` is a square root. Number
  literals may have an exponent (`1.2e3`), and strings take FEEL's escape sequences (`\n`, `\t`,
  `\"`, `\\`, `é`, `\U01F40E`). A missing operand gives a missing output, and so does a result
  FEEL does not define: a division by zero, zero to a negative power, a negative number to a power
  that is not whole, an exponent beyond ±999,999,999, or a number out of a decimal128's range.
  `PraeceptaOutput` gains `expressions` (output column to the expression
  as written). The engine parses each expression and checks the types of the inputs it names when it
  is built (a string and a number never combine; inputs of other types are rejected), and evaluates
  it only for the rules that match, as it does for outputs that name an input. Under ANY the evaluated
  outputs are compared, number outputs by value as FEEL's `=` compares them (`1.50` agrees with
  `price * 1` for a price of 1.5, although each output keeps its text), and so are the values of a
  table's number outputs in their priority lists; an output with a priority list cannot be an expression. `DmnReader` reads such
  entries, checking that the value has the output's type (a string output takes a number as its text)
  and that they read only inputs of single values the engine has: the table's columns and the inputs
  its cells compare with (so may an entry that names an input),
  and `DmnWriter` writes them back unchanged. Other FEEL (function calls, comparisons, `if`, lists) is
  still rejected with a message saying what is not supported. With list inputs above, both checks of
  the DMN TCK's `0039-dt-list-semantics` pass.
- **Times and date-times with a time zone** ([#70](https://github.com/brunopacheco1/praecepta/issues/70)):
  TIME columns also take times with an offset (`time("16:12:00+01:00")`, `16:12:00Z`), held as
  `OffsetTime`, and DATE_TIME columns date-times with an offset or a zone id
  (`date and time("2018-07-30T16:12:00Z")`, `date and time("2018-07-30T16:12:00@Europe/Paris")`),
  held as `ZonedDateTime`. As in FEEL, two of them compare by the instant they denote, so
  `time("09:00:00+01:00")` equals `time("08:00:00Z")`. When only one of two values has a zone, the
  other takes its offset (DMN 1.5, Table 54, on `<`: "If one input has a null timezone offset, that input uses
  the timezone offset of the other input"), so the two compare by local time. DMN 1.5 does not say how
  `=` treats such a pair (Table 53) and the DMN TCK has no case for it, so equality is kept consistent
  with the comparisons, `<=` being defined as `<` or `=` (10.3.2.15): the two are equal exactly when
  neither is before the other. So the cell `time("08:00:00")` matches the inputs `08:00`, `08:00Z` and `08:00+05:00`, the
  cell `< time("12:00:00+01:00")` matches `11:59`, and an interval may have an end of each kind
  (`[time("09:00:00")..time("17:00:00Z")]`). The builder gains `offsetTimeInput` and `zonedDateTimeInput` (bind an `OffsetDateTime`
  through `toZonedDateTime()`); map-based inputs read both kinds from text, including the
  `[Europe/Paris]` form `ZonedDateTime.toString()` writes. A zoned date-time is written as FEEL
  writes it (`2025-12-24T09:00:00@Europe/Paris`), except the later of two equal local times when
  clocks go back, which also takes its offset (`2025-10-26T02:30:00+01:00[Europe/Paris]`, and in a
  FEEL literal `date and time("2025-10-26T02:30:00+01:00")`), so it reads back as the same instant. In the index, a value
  without a zone is classified by its local time among the local times of every literal; a value with
  a zone has two coordinates, its instant among the literals with a zone (keyed in `PrimitiveKeys` by
  nanoseconds) and its local time among those without, and its class is the pair. A column has only
  the classes its binding can give, and a pair that no value has (an instant and a local time more
  than 18 hours apart, or not a whole number of seconds apart) is empty, so gap analysis stays exact:
  a typed getter's column is searched for gaps among its own kind only, a map-based one among both
  (`cutOff in (-inf..time("11:00:00Z")) at local time [time("12:00:00")..+inf)` is a gap among times
  with a zone). `DmnReader` and `DmnWriter` read and write the
  zoned literals, and the new `feel.FeelTemporals` parses FEEL time text and orders values as FEEL
  does. The Maven plugin generates `OffsetTime` and `ZonedDateTime` components for columns whose
  values are all written with a zone (and for the inputs their cells compare with), and fails the
  build for a column that mixes both kinds. A time with a zone id (`time("16:12:00@Europe/Paris")`)
  is still rejected, as it has no fixed offset ([#82](https://github.com/brunopacheco1/praecepta/issues/82)). With it, the three checks of the DMN TCK's
  `0036-dt-variable-input` that use zoned inputs pass.

### Changed
- **Compact masks for large tables** ([#17](https://github.com/brunopacheco1/praecepta/issues/17)):
  the mask of a column value that only a few rules accept is stored sparse, as its non-zero 64-bit
  words, instead of one bit per rule. A mask is stored sparse only when at most a quarter of its
  words hold a bit (so it takes at most half the memory), which never happens in tables of up to 192
  rules except for empty masks; other masks stay dense, as before. When a column's mask is sparse,
  evaluation intersects the later columns only on its words. Under ANY, the masks of rules with the
  same outputs are stored the same way, and a list column looks up its elements in masks of either
  form. There is no new dependency and no API change. On an Apple M2 Pro, with the new
  `lookup-<rules>` benchmark tables (a code per rule, as in a price list), `lookup-10000` went from
  17.6 to 4.6 MB of retained heap and from 676 to 387 ns/op (`EvaluationBenchmark`); `mixed-10000`
  from 6.7 to 5.3 MB. `mixed-100`, `mixed-1000`,
  `synthetic-1000` and `synthetic-10000` are unchanged within noise (331-353 ns/op against 331-336
  before on `mixed-100`, 551-574 against 542-575 on `mixed-1000`, two runs each).
- **`PraeceptaOutput` gains a component, `expressions`.** Its former constructors remain, but record
  patterns that deconstruct it need the new component.
- **`DecisionTable` gains a component, `listInputs`.** Its former constructors remain, but record
  patterns that deconstruct it need the new component.
- **Cell values (`UnaryTests`)** may now be `OffsetTime` and `ZonedDateTime` in TIME and DATE_TIME
  columns, and `FeelLiterals` writes them: code that switches over the value types of a cell needs
  these cases.
- **Map-based inputs accept times and date-times with a time zone**, which they used to reject as
  invalid. Against cells and declared input values without a zone they count by their local time, as
  FEEL compares them (`08:30Z` and `08:30+05:00` match `time("08:30:00")`), so a table whose cells
  all lack a zone matches them as it matches the same times without one, and its validation report
  does not change. To keep a column to one kind, bind the inputs with typed getters, `timeInput` or
  `dateTimeInput` for values without a zone (`inputs(...)` does not mix with per-column bindings, so
  every input is then bound per column).
- **`DmnReader` reads columns typed by a collection** instead of rejecting them; an output of a
  collection type, a collection of collections, and allowed values on a collection itself are still
  rejected.
- **`DmnWriter` writes an `inputData` for every input the cells compare with**, not only for the
  table's columns, so a list input keeps its type and Drools can bind every input.
- **The Maven plugin validates a table with getters of the generated Java types** instead of
  map-based inputs, so the build-time analysis matches what the generated code can evaluate.

## [0.3.0] - 2026-11-11

Cells that compare with another input, duration columns, string ranges, COUNT, output entries that
name an input, and columns typed by an item definition: the DMN conformance kit (TCK) now passes 78
of its 86 decision-table checks (was 51). Number, date, time and duration columns are also faster to
evaluate. Read *Changed* before upgrading if you switch over `ColumnType` or deconstruct
`PraeceptaOutput` or `DecisionTable` with record patterns.

### Added
- **Cells that compare with another input** ([#51](https://github.com/brunopacheco1/praecepta/issues/51)):
  in a DMN table a cell may name another input, as in `> limit`, `[floor..limit]` or `not(home)`.
  `DecisionTable` gains `feelCells` (its cells are strict FEEL, set by `DmnReader`) and
  `namedInputs()`; `UnaryTests.Name` holds such a name. The index sees these cells as "any value",
  and the engine checks them, with FEEL's three-valued logic, only on the rules the index leaves, so
  tables without them keep their speed. A named input becomes an input of the engine: bound with
  its own getter, or with map-based inputs read with the type of the column that names it; the Maven
  plugin adds it to the generated input record. The static analysis stays sound: such rules never
  count as overlapping or as hiding another rule (they are still reported unreachable when their
  other cells are covered), and gaps are not searched. Praecepta's own syntax (Excel, CSV, code) is
  unchanged: there an unquoted word is still a string. With the other additions below, the DMN TCK
  passes 78 of 86 checks (was 51 in 0.2.0); the rest need times with a zone
  ([#70](https://github.com/brunopacheco1/praecepta/issues/70)), chained decisions
  ([#14](https://github.com/brunopacheco1/praecepta/issues/14)) or output entries that are
  expressions ([#71](https://github.com/brunopacheco1/praecepta/issues/71)).
- **Duration columns** ([#52](https://github.com/brunopacheco1/praecepta/issues/52)):
  `DAY_TIME_DURATION` (`java.time.Duration`, bound with `durationInput`) and `YEAR_MONTH_DURATION`
  (bound with `periodInput` from a `java.time.Period` of years and months, held as the new
  comparable `feel.YearsAndMonths`, so `P12M` equals `P1Y`). Cells write `duration("P1DT2H")` or,
  outside DMN, the bare ISO text, with comparisons and intervals. `DmnReader` and `DmnWriter` map
  them to `dayTimeDuration` and `yearMonthDuration`, and the Maven plugin generates `Duration` and
  `Period` components. Their TCK checks also compare with other inputs, and pass together with
  #51.
- **String ranges in cells** ([#13](https://github.com/brunopacheco1/praecepta/issues/13)): STRING
  columns take comparisons and intervals (`< "N"`, `["A".."M"]`, also unquoted outside DMN),
  ordered as `String.compareTo` orders them (by UTF-16 code unit, so case-sensitively). Such a
  column is indexed like a number column: values the rules mention keep the hash lookup, and other
  values find their interval by binary search. Since every string then falls in some interval, gaps
  are reported for it without an input value list. `ColumnType.supportsComparisons()` is now true
  for every type but BOOLEAN.
- **COUNT aggregation** ([#15](https://github.com/brunopacheco1/praecepta/issues/15)): a COLLECT
  table can return the number of matching rules. `OutputStrategy.count(int)` builds the output from
  it (zero when no rule matches, so a COUNT table always returns one output); the engine calls it
  once when built, so a strategy without it fails there. `DmnReader` reads `aggregation="COUNT"`,
  and the Maven plugin generates it for a COLLECT table with one NUMBER output.
- **Output entries that name an input** ([#53](https://github.com/brunopacheco1/praecepta/issues/53)):
  a DMN output entry `a` returns the input `a`. `PraeceptaOutput` gains `references` (output
  column to input column; the one-argument constructor keeps working), and the engine fills those
  outputs in from each evaluated input with the text of its value, so an `OutputStrategy` still sees
  only values. Rules without references keep their outputs built once. Under ANY such outputs are
  compared per evaluation; in an output with a priority list they are rejected. `DmnReader` reads
  them when the input has the output's type (a string output takes any input), and `DmnWriter`
  writes them back.
- **Columns typed by an item definition** ([#54](https://github.com/brunopacheco1/praecepta/issues/54)):
  `DmnReader` reads columns whose `typeRef` names one of the model's item definitions, such as
  `tBureauCallType`, a `string` with the allowed values `"FULL","MINI","NONE"`. The column takes
  the base type, and the allowed values become its input value list unless the input declares its
  own. Item definitions may build on one another; structured types and collections are still rejected.
- **`UnaryTests.values()`:** the values of a cell that is a plain list of literals (`"A","B"`), or
  empty for any other cell. The engine, the DMN reader and the Maven plugin now share this one
  definition of a value list.
- **Independently verified reproducible builds:** [Reproducible Central](https://github.com/jvm-repo-rebuild/reproducible-central)
  rebuilds Praecepta's releases and checks them against Maven Central; 0.2.0 matches bit for bit (14 of
  14 artifacts). Its badge is in the README and on the website.

### Changed
- **Faster number, date, time and duration columns** ([#16](https://github.com/brunopacheco1/praecepta/issues/16)):
  their boundaries are also kept as `long` keys (days since the epoch, nanoseconds, months, or numbers
  scaled to the finest boundary), so a lookup binary-searches a `long[]` instead of comparing
  `BigDecimal` or `LocalDate` objects; a value without an exact key falls back to the old search. On
  an Apple M2 Pro, `EvaluationBenchmark` went from 448-493 to 357-365 ns/op on `mixed-100` and from
  726-911 to 569-573 ns/op on `mixed-1000` (two runs each); string tables are unchanged.
- **Releases keep the build timestamp committed in the tag** (`project.build.outputTimestamp`), so
  a release can be rebuilt bit for bit from its tag with only the version changed. 0.2.0 was
  stamped with the time of its release run; its rebuild sets that value explicitly (see
  `docs/RELEASING.md`).
- **`ColumnType` has two new constants** (`DAY_TIME_DURATION`, `YEAR_MONTH_DURATION`): an exhaustive
  `switch` over it needs new cases.
- **Two records gain a component:** `PraeceptaOutput` gains `references` and `DecisionTable` gains
  `feelCells`. Their former constructors remain, but record patterns that deconstruct them need the
  new component.

### Fixed
- **A rule that tests a column with no input binding is rejected with a clear message** whatever its
  cell. A comparison or interval there (`> 18`, `[18..65]`) used to fail with a raw `CellSyntaxException`
  ("comparisons are only supported on NUMBER…") instead of the `InvalidDecisionTableException` "Rule 7
  tests column 'age', which has no declared input". Wildcards on such columns are still allowed.

## [0.2.0] - 2026-11-08

Boolean, time and date-time columns; the DMN conformance kit (TCK) in every build; fast builds for
large FIRST and PRIORITY tables; and strict FEEL when reading DMN files. Read *Changed* before
upgrading: DMN files that relied on unquoted strings or bare dates no longer load.

### Added
- **Boolean, time and date-time columns** ([#12](https://github.com/brunopacheco1/praecepta/issues/12)):
  `ColumnType.BOOLEAN`, `TIME` and `DATE_TIME`, with cells `true` / `false`, `time("08:30:00")` and
  `date and time("2025-01-31T08:30:00")` (or the bare ISO text), comparisons and intervals on times
  and date-times, and the bindings `booleanInput`, `timeInput` and `dateTimeInput`. `DmnReader`
  reads `boolean`, `time` and `dateTime` columns, `DmnWriter` writes them, and the Maven plugin
  generates `Boolean`, `LocalTime` and `LocalDateTime` components. Times are local: values with a
  zone or offset are rejected. The DMN TCK now passes 51 of 86 checks (was 16).
- **Input names with spaces** ([#47](https://github.com/brunopacheco1/praecepta/issues/47)):
  `DmnReader` accepts FEEL names such as `Credit Score` or `Applicant data.Monthly income`.
- **DMN TCK results** ([#22](https://github.com/brunopacheco1/praecepta/issues/22)): a new
  `praecepta-tck` module runs the decision-table test cases of the DMN Technology Compatibility Kit
  in every build, and keeps the published results (`praecepta-tck/RESULTS.md`) current: what passes,
  and what each unsupported check needs. Every supported check passes.
- **Broader benchmarks**, in which every engine, Praecepta included, reads the same DMN document:
  - tables from 10 to 10,000 rules, and with 5 to 20 columns;
  - every hit policy, including UNIQUE and PRIORITY;
  - requests that match no rule;
  - latency percentiles and memory allocated per decision;
  - throughput with an engine shared by 1, 4 and 8 threads;
  - time to build an engine from DMN, warm and in a fresh JVM;
  - `run-benchmarks.sh` runs them all and records the machine and versions with the results.
- **Fuzz tests** (Jazzer) for the cell parser and the DMN reader: they replay saved inputs in every
  build, fuzz weekly in CI, and fuzz every pull request that touches the engine (ClusterFuzzLite).
- **Releases attach their build provenance** (`praecepta-X.Y.Z.intoto.jsonl`) for offline
  verification.
- **Project documents:** governance (roles, decisions, continuity), architecture, a security
  assurance case and a one-year roadmap. The website shows the roadmap, a C4 system context diagram,
  and what users can expect on security, and links them all.
- **A project website** at https://bruno.pacheco.lu/praecepta/, with the API documentation of the
  latest release, and a Classic Rome identity: a bronze *tabula ansata* logo, Cinzel and EB Garamond.
- **An enforced code style:** Checkstyle checks every build (`checkstyle.xml`, described in
  CONTRIBUTING.md), and compiler warnings fail the build (`-Xlint:all -Werror`).

### Changed
- **`DmnReader` reads cells as strict FEEL:** an unquoted word in a string cell is a reference to
  another variable, so it is rejected as unsupported instead of being read as a string (the DMN TCK
  caught `Complex.aString` being compared as text); and dates and times need their functions
  (`date("2025-01-31")`), since in FEEL a bare `2025-01-31` is a subtraction. Excel, CSV and code
  keep the shorter `PT,ES` and bare ISO forms; `CellParser.parseFeel` is the strict parser.
- **`ColumnType` has three new constants** (`BOOLEAN`, `TIME`, `DATE_TIME`): an exhaustive `switch`
  over it needs new cases.
- **`CsvLoader` and `ExcelLoader` are `final`**, and `BaseLoader`'s helpers are `final` too: the
  loaders read their file in the constructor, which a subclass could otherwise observe half-built.
  Extend `BaseLoader` to write a loader of your own.
- **Exceptions declare a `serialVersionUID`.**

### Fixed
- **Large FIRST and PRIORITY tables build quickly** ([#29](https://github.com/brunopacheco1/praecepta/issues/29)):
  the unreachable-rule check, still exact, now remembers the regions it has proven covered, tests
  whether one rule covers the rest with a single mask intersection, and looks for an uncovered input
  before searching deeper. A 1,000-rule, 9-column table now builds in 0.5 s under FIRST (was 3.2 s)
  and 0.7 s under PRIORITY (was 65 s), against 0.3 s under COLLECT; the reports are unchanged.

## [0.1.0] - 2026-11-07

The first release since the 2022–2023 prototype: the engine, loader and Maven plugin are rewritten.
Code written against the prototype needs the changes listed under *Changed*.

### Changed
- **Licence: Praecepta is now licensed under the Apache License 2.0** (previously MIT). No version
  was ever released under MIT.
- **Java 21** baseline (tested on 21, 25 and 27). The engine is a JPMS module (`io.github.brunopacheco1.praecepta.engine`,
  requires only `java.xml`). The loader and plugin declare stable automatic module names.
- **Engine API:**
  - engines are built once with `PraeceptaEngine.builder()`, and are immutable and thread-safe;
    `register()` is gone;
  - inputs bind per column (`input`, `numberInput`, `dateInput`, `enumInput`) or as a map with
    `inputs(...)`;
  - `evaluate` returns an empty list when no rule matches.
- **Strict DMN 1.3 hit policies** (UNIQUE, ANY, PRIORITY, FIRST, OUTPUT_ORDER, RULE_ORDER, COLLECT
  with SUM/MIN/MAX):
  - rule order is the order of the rule list; `Praeceptum.priority` is only an identifier now;
  - UNIQUE overlaps and ANY disagreements throw `HitPolicyViolationException`;
  - PRIORITY and OUTPUT_ORDER take output value lists (`outputPriority`).
- **Matching uses a bitset index:** memory grows linearly with the table (10,000 rules in under
  1 MB), and engines build in milliseconds.
- **The Maven plugin is rewritten** as a real plugin (goal `praecepta:generate`):
  - it reads `.xlsx`, `.csv` or `.dmn` tables;
  - validates them at build time (`<failOn>`);
  - writes them as DMN resources;
  - generates typed input/output records (enums for string value lists) and a decision class
    that needs only the engine at runtime;
  - it runs on Maven 3.9 and later (tested on 3.9, 3.10 and 4.0);
  - the old `COMPILATION` and in-memory generation modes are gone.

### Added
- **Cells in a DMN FEEL subset** on string, number and date columns: lists, `not(...)`,
  comparisons, intervals, `null`. Unquoted `PT,ES` cells from the prototype keep working.
- **Typed columns:** number values compare as exact decimals, dates are `LocalDate`, and map-based
  inputs declare types with `columnType`.
- **Input value lists** (`allowedValues`), enforced at evaluation: other values throw
  `InvalidInputException`.
- **Validation reports** (`validationReport()`, `failOn(...)`): overlapping rules, conflicting
  outputs, unreachable rules, and gaps (declared inputs no rule matches, with an example).
- **DMN 1.1–1.5 import** (`DmnReader`), including Camunda Modeler files, and **DMN 1.3 export**
  (`DmnWriter`). `Builder.table(...)` applies a whole table.
- **Enum input bindings** (`enumInput`): lookups by ordinal instead of hashing (104 ns vs 233 ns on
  the bundled 119-rule table).
- **Maven plugin `<fileHeader>`:** your own licence header on generated sources.
- **Loaders:** the Excel and CSV loaders also read from an `InputStream`.
- **Maven Central publishing** (`io.github.brunopacheco1`): `praecepta-engine`,
  `praecepta-loader`, `praecepta-maven-plugin`. Each release is GPG-signed, with a CycloneDX SBOM
  per module, build provenance and third-party notices.
- **Project tooling:**
  - REUSE-compliant licensing (SPDX headers) and a dependency licence check;
  - reproducible builds;
  - a mandatory SonarCloud quality gate;
  - CodeQL, the OpenSSF Scorecard and ORT licence policy;
  - Dependabot with full dependency-graph submission, and dependency review;
  - pinned CI actions.

### Fixed
- **Excel loader:** numeric cells keep their exact value (they were rounded); date cells become ISO
  dates (they were serial numbers); formula cells use their cached result.

### Security
- **`DmnReader` refuses DTDs and external entities** (XXE), and parses with the JDK's secure
  processing enabled.
- **The Maven plugin rejects `<fileHeader>` text with backslashes,** which could otherwise inject
  Java unicode escapes into generated sources.

### Removed
- **The App Engine benchmark services and Gatling stress tests** (replaced by in-process JMH
  benchmarks against Camunda 8 and Drools).
- **`MissingOutputException`** (no match now yields an empty result), **`InvalidPraeceptaException`**
  and the trie visitor API.

[Unreleased]: https://github.com/brunopacheco1/praecepta/compare/v0.17.0...HEAD
[0.17.0]: https://github.com/brunopacheco1/praecepta/compare/v0.16.0...v0.17.0
[0.16.0]: https://github.com/brunopacheco1/praecepta/compare/v0.15.0...v0.16.0
[0.15.0]: https://github.com/brunopacheco1/praecepta/compare/v0.14.0...v0.15.0
[0.14.0]: https://github.com/brunopacheco1/praecepta/compare/v0.13.0...v0.14.0
[0.13.0]: https://github.com/brunopacheco1/praecepta/compare/v0.12.0...v0.13.0
[0.12.0]: https://github.com/brunopacheco1/praecepta/compare/v0.11.0...v0.12.0
[0.11.0]: https://github.com/brunopacheco1/praecepta/compare/v0.10.0...v0.11.0
[0.10.0]: https://github.com/brunopacheco1/praecepta/compare/v0.9.0...v0.10.0
[0.9.0]: https://github.com/brunopacheco1/praecepta/compare/v0.8.0...v0.9.0
[0.8.0]: https://github.com/brunopacheco1/praecepta/compare/v0.7.0...v0.8.0
[0.7.0]: https://github.com/brunopacheco1/praecepta/compare/v0.6.0...v0.7.0
[0.6.0]: https://github.com/brunopacheco1/praecepta/compare/v0.5.0...v0.6.0
[0.5.0]: https://github.com/brunopacheco1/praecepta/compare/v0.4.0...v0.5.0
[0.4.0]: https://github.com/brunopacheco1/praecepta/compare/v0.3.0...v0.4.0
[0.3.0]: https://github.com/brunopacheco1/praecepta/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/brunopacheco1/praecepta/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/brunopacheco1/praecepta/releases/tag/v0.1.0
