<!--
SPDX-FileCopyrightText: Bruno Pacheco

SPDX-License-Identifier: Apache-2.0
-->

# Security assurance case

Why Praecepta's security requirements are met: what users can expect, the threats considered, the
trust boundaries, the design principles applied, the common weaknesses countered, and the evidence.
How to report a vulnerability is in [SECURITY.md](../SECURITY.md); the design itself is in
[ARCHITECTURE.md](ARCHITECTURE.md).

## What users can and cannot expect
Praecepta is a library that runs inside the application that calls it, with that application's
permissions. It opens no network connections, starts no processes, uses no cryptography and stores no
data. The engine needs no configuration; the framework integrations read a few settings of the
application's (`praecepta.locations`, `praecepta.fail-on`, `praecepta.enabled`), which only choose the
tables to load and how strictly to check them.

**Users can expect:**
- **Reading untrusted DMN does not reach outside the document:** `DmnReader` resolves no DTDs and no
  external entities, so a DMN file cannot read local files or make network requests (XXE). It always
  parses with the JDK's own XML parser, for which these settings are written, whatever other parser is on
  the class path.
- **Bad input fails cleanly:** Praecepta rejects any malformed table, cell, DMN document or decision model
  with a documented exception (`InvalidDecisionTableException`, `CellSyntaxException`) that names where the
  problem is, never with an unexpected exception or a half-built engine.
- **Input values are checked:** when a column declares its input values (a DMN value list), the engine
  rejects values outside it; it does not silently match them.
- **No surprises at runtime:** an engine is immutable and thread-safe; evaluation has no side
  effects, but for those of Java functions the application lists, and allocates little.
- **Only the Java functions the application lists run.** DMN lets a model define a function in Java by naming a class and
  a method. Without a list, Praecepta rejects such a model. With one, only the functions on it run: an empty list allows
  none, and there is no wildcard. The names in a model are compared with the list, never used to find a class or a method,
  and no function runs while a model is read or its graph is built.
- **Code the Maven and Gradle plugins generate is safe to compile:** table, column and value names
  become sanitised Java identifiers, and text copied into string literals or comments cannot break out
  of them. Both plugins generate through the same `praecepta-compiler`.
- **Bad tables stop the application early:** the framework integrations stop the application's startup
  (Spring Boot, Micronaut) or its build (Quarkus) when a table cannot be read or built, or has validation
  issues at the configured severity, listing every problem.
- **Releases are authentic:** signed, with SLSA Build Level 2 provenance and an SBOM, and reproducible:
  [Reproducible Central](https://github.com/jvm-repo-rebuild/reproducible-central/blob/master/content/io/github/brunopacheco1/praecepta/README.md) rebuilds each release independently and checks it is bit-for-bit
  identical to Maven Central. The Gradle Plugin Portal serves the same files as Maven Central: the
  release uploads the jars Maven built, fetched from Maven Central, rather than building them again.

**Users cannot expect (out of scope):**
- **Protection from a malicious table's logic.** A table decides what the application does with
  its answer; who may change tables is the application's responsibility.
- **Bounded build time for crafted FIRST or PRIORITY tables.** The unreachable-rule check is exact,
  so a table built to defeat it can still be slow to validate. Large realistic tables build in under a
  second ([#29](https://github.com/brunopacheco1/praecepta/issues/29)): 1,000 rules on 9 columns read from DMN and
  built, validation included, in 0.15 s as FIRST and 0.44 s as PRIORITY (`praecepta-benchmarks`, `LifecycleBenchmark`
  on `mixed-1000-first` and `mixed-1000-priority`, on a desktop, November 2026). Applications that build engines
  from untrusted tables should limit the table size, or build them off the request path.
- **Limits on the size of input documents** beyond XML processing limits: the JDK's
  (`FEATURE_SECURE_PROCESSING`), and elements nested at most 100 levels, which Praecepta sets on every JDK;
  applications should cap upload sizes.
- **Spreadsheet safety beyond Apache POI's.** Apache POI parses Excel files; Dependabot keeps it up to
  date.
- **Protection from the Java functions it lists itself.** A listed function runs with the application's permissions, and
  the model chooses its arguments and sees its result. List functions written for decisions, not general tools:
  `System.getProperty` gives away secrets, and `String.format` with a large width fills the memory before its result can be
  counted. The number and the order of the calls are not specified, and one evaluation may make hundreds of thousands, so a
  listed function should be fast, thread-safe and without side effects. Praecepta cannot stop one that takes long: where
  models are not trusted, the application limits the time inside the function or around the evaluation. An exception, a
  `LinkageError` or a `StackOverflowError` that a function throws gives null with an error; any other `Error` reaches the
  caller of the evaluation. A function that evaluates rules itself must check their errors, as a null from rules that
  failed is no answer, and must not keep such a result for later calls. Nor must a function take null for a harmless value:
  DMN has it called with null in the place of an argument that does not convert
  ([case 48](DMN-CONFORMANCE.md#48-an-argument-that-a-java-function-does-not-take)). Every model read
  with a list may call every function on it; `ExternalFunctions.only` makes a shorter list for some of them.
- **Isolation between models loaded together.** The framework integrations resolve a model's imports by namespace
  among every file their `locations` setting names, so a model can import, and so evaluate or read the types of, any
  other model loaded with it. An application that loads models from several parties must keep them apart itself
  ([#257](https://github.com/brunopacheco1/praecepta/issues/257); see [Threats and risks](#threats-and-risks)).
- **Confidential rules behind the report endpoints.** The Spring Boot Actuator endpoint and the
  Micronaut management endpoint `praecepta` describe every table, its columns and the rules' conditions.
  They only read, and nothing is evaluated through them; Actuator exposes the endpoint only when the
  application says so, and Micronaut treats it as sensitive by default. Who may read them is the
  application's decision.

## Threat model
| Asset | Threat | Countered by |
|---|---|---|
| The host application's files and network | A crafted DMN document using XXE or a DTD to read files or make requests | DTDs disallowed, external entities off, secure processing on, always with the JDK's own parser (`DmnReader`) |
| The host application's availability | Documents, models or cells crafted to crash the parser or exhaust memory | Fuzzing of the cell parser, FEEL expressions, FEEL unary tests (cells beyond the simple ones) and the DMN reader, decision models and their graphs included. JDK XML limits. A DMN document's elements nest at most 100 levels, on every JDK, and a boxed expression built in code at most 300, so reading, writing and composing one cannot overflow the stack ([#153](https://github.com/brunopacheco1/praecepta/issues/153), [#178](https://github.com/brunopacheco1/praecepta/issues/178)). FEEL expressions and unary tests (literal expressions, and tables' input expressions, cells and output entries) nest at most 300 levels, or are a syntax error. An evaluation takes at most 1,000,000 steps and 800 levels of nested invocations, and its strings hold at most 10,000,000 characters in all; beyond these limits its value is null ([DMN conformance, case 23](DMN-CONFORMANCE.md#23-limits-of-one-evaluation)). An evaluation started within another (a decision table within a boxed expression or a business knowledge model) counts against the same limits. Item definitions nest at most 32 deep, so parsing and evaluation depth is bounded on a 512 KiB stack. No walk over a decision requirement graph recurses, so a long chain of decisions or a cycle cannot overflow the stack (Praecepta reports cycles and does not follow them) |
| The host application's classes, secrets and permissions | A model that names a Java class and method to run (remote code execution) | No class or method is found by a name a model gives: `ExternalFunctions` compares the name with the application's list, in one place. No list by default, no wildcard, and no function found on the class path. The class and the signature must be string literals. The build plugins write a direct call for each function of their list, and fail if the compiled class calls another method (`ExternalFunctionCheck`) |
| Correct decisions | Ambiguous or overlapping rules giving different answers than intended | Strict DMN hit policies; validation of overlaps, unreachable rules and gaps; property-based tests that compare the engine with a naive reference implementation |
| A build using the Maven or Gradle plugin | Table content injected into generated Java code | `JavaNames` sanitises identifiers (reserved words included); string literals are escaped; comments escape unicode escapes and comment terminators |
| Users' supply chain | A tampered release or dependency | Signed releases with provenance; pinned CI actions; Dependabot, dependency review and OSV scans; a signed-commit, pull-request-only `main` |

## Threats and risks
A threat review in December 2026 (0.16) asked what a model may reach beyond what its caller hands over: the
features DMN 1.5 has for it, which Praecepta rejects, and what Praecepta does today. This section lists every
risk it found, whether it is countered, and what would mitigate the rest. Each mitigation has an issue, planned
after 1.0 ([roadmap](ROADMAP.md#after-10)).

**Who writes models sets how much each risk matters.** A model in the application's own source tree, read at build
time or startup, can only be changed by someone who can already change the application. A model from a business
analyst's modelling tool crosses a review or a deployment step. A model uploaded at runtime by the application's
users, in a multi-tenant service, is written by an attacker as soon as one user is hostile. Praecepta treats every
DMN document as untrusted, and rates each risk below for the last case.

### Risks in what Praecepta does today
| Risk | How it would happen | Today | Mitigation |
|---|---|---|---|
| A model makes Praecepta fetch a URL (server-side request forgery) | A URL in the document that the parser follows: `xsi:schemaLocation`, a DOCTYPE, an XInclude. Camunda followed `xsi:schemaLocation` when parsing BPMN and DMN until December 2026 ([Camunda 8 Notice 107](https://docs.camunda.io/docs/reference/notices/)) | **Not affected, by reading the code:** the parser does not validate, disallows DTDs and turns XInclude and external entities off (`DmnXml`). No test proves it yet | A test that points every such URL at a local server and file and asserts that nothing is opened ([#255](https://github.com/brunopacheco1/praecepta/issues/255)) |
| Models loaded together import one another | The framework integrations resolve an import by namespace among every file they load, whatever its `locationURI` says (`Decisions`) | **Residual, the application's to control:** stated under *Users cannot expect* | A setting that limits imports, for example to the importing model's directory ([#257](https://github.com/brunopacheco1/praecepta/issues/257)) |
| The build plugins read a file that is not a model | Their resolver accepts any regular file inside the model's directory as the target of a `locationURI`, not only `.dmn` files (`GraphCompiler`) | **Low:** such a file fails to parse as "Not a DMN model". It would matter once Praecepta reads other kinds of imported documents | Resolve an import only to a file of the kind it names ([#256](https://github.com/brunopacheco1/praecepta/issues/256)) |
| "No reflection, network, file or process access at runtime" stops being true | A later change adds reflection or class loading by name. A guarded reflective path is how Camunda's FEEL had a critical remote code execution in 2026 (below) | **Countered in Praecepta's own code:** the build fails if the engine, the loader, the compiler, the integrations, the Kotlin DSL or the converter of Camunda 7's files use a package, type or member of the JDK that is not on the lists of `CodeRulesTest`. These leave out reflection (but for generic types), method handles, whatever finds a class by its name, the network, files, processes, native libraries and deserialization. The few exceptions name the class, what it may use and why. Not checked: what libraries such as Spring and Apache POI do for this code, and the sources the compiler generates ([#258](https://github.com/brunopacheco1/praecepta/issues/258)) | |
| A resolver serves a document it was not written for | `ImportResolver.open(namespace, locationUri)` is not told the import's type. Today every import is a DMN model, so this is no risk yet | **No risk today** | The resolver learns the type, and existing resolvers keep serving DMN models only ([#259](https://github.com/brunopacheco1/praecepta/issues/259)), before any new kind of document is read |
| FEEL reaches the methods of Java objects | An input value or a function result is a Java object whose members an expression navigates to the class loader, as in Camunda's connectors ([Camunda 8 Notice 104](https://docs.camunda.io/docs/reference/notices/)) | **Countered:** FEEL in Praecepta has no member access to Java objects and the engine uses no reflection. The result of a listed Java function becomes a string, number, boolean, date, time, duration, list or context, or null with an error. A number of a subclass of `BigDecimal` or `BigInteger` is copied to the JDK's class, and a calendar or duration is read into one of FEEL's own, so no object of the application's own classes reaches FEEL | |
| A model runs Java code of its choice | It names any class and static method, as DMN 1.5 lets it (10.3.2.13.3, a boxed function of kind `Java`): `java.lang.Runtime`, `System.exit`, `System.getenv`. Loading a named class runs its static initialiser, even if the method is then refused. Drools loads any class a model names, with `Class.forName(name, true, …)`, and has no allow-list ([`FunctionDefNode`](https://github.com/apache/incubator-kie-drools/blob/main/kie-dmn/kie-dmn-feel/src/main/java/org/kie/dmn/feel/lang/ast/FunctionDefNode.java)). Camunda's FEEL disabled them by default in 2020, yet had a critical remote code execution through them while disabled, because the validator did not look inside function arguments ([GHSA-vx3p-v6cf-vfjw](https://github.com/camunda/feel-scala/security/advisories/GHSA-vx3p-v6cf-vfjw), CVSS 9.9, September 2026) | **Countered by leaving the path out** ([#250](https://github.com/brunopacheco1/praecepta/issues/250)): a function is code the application adds to a list (`ExternalFunctions`), by exact class name and method signature. The model's text is the key of one map lookup, and is not parsed, changed or used for anything else, so there is no check to get around. Nothing loads a named class, which a test shows with a class that leaves a trace. Without a list the model is rejected. A function that is not on the list, one that does not exist and a wrong signature give the same message, made of the model's own text without control characters, so a model cannot probe the class path. A definition in a table's own text stays rejected, as some of that text is evaluated while the model is read. The fuzzers run with the empty list and with a list of two functions | |
| A library lets models call its Java functions, or more of the application's | Spring Boot and Micronaut find beans in every jar, and they and Quarkus read configuration files from every jar. A library can bring a bean of type `ExternalFunctions`, or an `application.yml` or `config/application.properties` that sets `praecepta.external-functions` and takes the place of the application's list or adds to it. In Quarkus the setting alone is enough, as the build writes the calls | **Countered in Quarkus:** the build fails where a part of the list that counts is set anywhere but in the application's own files, the system properties, the environment or the build tool, or through an expression, and entries from two places are never put together (`ExternalFunctionsSetting`). **In Spring Boot and Micronaut, bounded rather than countered:** the list is there so that a model does not choose which code runs, and a library on the class path runs code of its own anyway. Without the setting the bean is not asked for. With it only functions in both can run: the calls are in the application's own bean, written by the application or generated from its build plugin's list, and a function that the bean lacks stops the startup. So neither a model nor a settings file can add code, and a wider setting allows at most what the bean holds. The whole list comes from one place. **In Spring Boot** the log names that place, and the application does not start where two parts of the class path set the list, nor where a file in a jar that is not known to be the application's hides a list set anywhere else (`DecisionsLoader.externalFunctionsSetIn` and `externalFunctionsTakenFrom`). **In Micronaut** its own order of places decides, also where a library's file sets the list, and the log shows the functions allowed: Micronaut does not show all its sources, so a check of where the list comes from would have gaps. Entries by index, which Micronaut would put together from all places, stop the startup. **In both**, where the application sets none, or a library's file of the same name comes before the application's on the class path (Micronaut 5 refuses two such files), the library's list counts, for the functions of the one bean there is. A placeholder in the list may take its value from any place, and is not reported. In a native executable jars cannot be told apart, so there Spring Boot's check is made when Spring AOT processes the application | |
| A listed Java function gets around an evaluation's limits | It returns a huge or endless list or string, or a list whose methods throw, or evaluates a model that calls it again | **Countered:** each element passed or returned is a step, those of an array before it is made, each character returned counts, and an evaluation it starts on the same thread shares the caller's limits. An exception, a `LinkageError` or a `StackOverflowError` that it throws gives null with an error; any other `Error` reaches the caller. Its own time and memory are not limited, which *Users cannot expect* states | |
| A model changes the answer of a listed function's own rules | The function evaluates rules of the application's own on the caller's thread, which share the caller's limits and its stack. A model that calls it deep within its own recursion leaves them no room, so they give null, and a function that asks "is it blocked?" and takes null for "no" says the opposite of what it should | **Countered on the same thread:** where such an evaluation is refused a level of nesting, stops at the steps or the characters, or gives null for an overflow of the thread's stack (in a regular expression or in another listed function), the result of every function being called is dropped, whatever the function makes of the null, and the invocation is null with an error that names the function. On another thread the limits are not shared. Errors of other kinds are for the function to check, which *Users cannot expect* states | |
| A model makes a listed check answer "no" by what it passes | DMN 1.5 has a function called with null in the place of an argument that does not convert (10.3.2.13.3), such as a number for a `String`, a list with one range in it, or a time without an offset. A check that takes null for "nothing to report" then says that nothing is wrong | **Residual, the application's to control:** Praecepta follows the standard, and reports an error that names the function, the parameter and the value with every such call. For a parameter of a primitive type the function is not called. A function should throw an exception for a null it has no answer for, which gives null with an error, as *Users cannot expect* and the [guide](GUIDE.md#java-functions-a-model-calls) state | |

### Features rejected for these risks
Praecepta rejects three DMN 1.5 features when it reads a model, with an `UnsupportedFeatureException` that names
the element ([DMN conformance](DMN-CONFORMANCE.md#known-deviations)). Each lets a model reach something its
caller did not hand over. None is rejected for good: each has an issue with a design that removes the risk, rather
than guarding it. Functions in Java were the fourth, and are still rejected where the application gives no list of them
(above).

| Feature | Threats if supported as other engines do | Evidence | Safe design |
|---|---|---|---|
| **PMML functions and imports** (10.3.2.13.3, 6.3.3) | A PMML evaluator becomes a dependency, with its own XML parsing of the model author's document, its size and its licence: JPMML-Evaluator, the usual Java one, is AGPL-3.0 | [JPMML-Evaluator](https://github.com/jpmml/jpmml-evaluator) | Not decided: keep rejecting, or bind a PMML definition to a function the application registers, so that Praecepta never opens the PMML document ([#254](https://github.com/brunopacheco1/praecepta/issues/254)) |
| **Imported values** (7.3.5, `importedValues`) | The engine fetches the document a URI names (request forgery, local file reads). A second parser setup weaker than the first (XXE). Text selected from a document the model's author should not read, quoted in an error or returned as a value. An expensive selection language (XPath) on a large document | DMN 1.5 fixes neither the kind of document nor the selection language. No other engine evaluates it and no DMN TCK test uses it | Text of a literal expression, chosen by id, in a DMN model the caller's resolver returns; the same parser, FEEL parser and limits as the model's own text; every other kind of document rejected by name ([#245](https://github.com/brunopacheco1/praecepta/issues/245)) |
| **XML Schema imports** (6.3.3, 7.3.3) | `xs:include`, `xs:import` and `xs:redefine` make the JDK's schema compiler fetch further documents by default (request forgery, file reads). Schema compilation can exhaust memory or time. `xs:pattern` puts the author's regular expression on input values (ReDoS). A type read differently from what its author meant lets a value through. Type names written into generated code | Camunda 8 Notice 107 (above). The JDK allows external schema access by default (`ACCESS_EXTERNAL_SCHEMA`, [JAXP security guide](https://docs.oracle.com/en/java/javase/21/security/java-api-xml-processing-jaxp-security-guide.html)). DMN 1.5 defines no mapping from XML Schema types to FEEL types | Praecepta's own reader of a small subset, on the document its one hardened parser read, never the JDK's schema compiler; `include`, `import`, `redefine`, `pattern` and every other construct outside the subset rejected by name ([#246](https://github.com/brunopacheco1/praecepta/issues/246)) |

### Rules for any feature that reaches outside a model
The issues above follow these rules, and so should any later feature:
1. **Remove the dangerous code path; do not guard it.** Reflection, fetching and schema compilation must be absent
   from the jar, not switched off by a flag or a check.
2. **The caller's `ImportResolver` is the only way in.** The engine opens no file and no URL itself, and a resolver
   is told what kind of document it is asked for.
3. **Nothing new works unless the caller acts.** No resolver, no imports; no list of Java functions, no model that
   defines one. An upgrade never changes what an existing application accepts.
4. **One parser.** Every XML document, of any kind, is read by the same hardened parser setup (`DmnXml`).
5. **Build time and run time read the same thing.** What the build plugins resolve is packaged with the generated
   code, and the generated code reads nothing else.

## Trust boundaries
1. **Table sources** (DMN, Excel and CSV files, and rule lists built in code) cross into the engine
   through `DmnReader`, the loaders, `CellParser` and the builder. These validate everything;
   nothing after that point trusts the table to be well formed.
2. **Input values** cross through the getters the application binds; the engine matches them, and never
   evaluates them as code.
3. **The Maven and Gradle plugins** (and the Quarkus extension, for spreadsheets it compiles) turn
   tables into source code or DMN at build time; the output is the boundary that matters, and names are
   sanitised before they are written.
4. **The framework integrations** load the files that the application's own settings name, from its class
   path or file system, and expose the tables' descriptions through a management endpoint only where the
   framework's own rules for endpoints allow it.

5. **The converter of Camunda 7's files** (`praecepta-camunda7`) is one more reader of untrusted DMN, used by hand
   or by an application that asks for it; no other module calls it. It parses with the same settings as `DmnReader`,
   evaluates no decision, and opens nothing the file names. It writes valid XML whatever the
   file's names hold. It is made to run when an application is built, on files of its own. A limit of 50,000,000 bounds the characters it
   writes into a file, counted before they are written, five for an `&amp;`, together with the steps of the work that a small
   file could ask much of; a file that needs more is rejected (`HostileFilesTest`). That bounds the result's length, not the
   time: the work on a large file, and the engine's when it reads the result, have no limit of their own. A service that converts
   files of strangers has to limit their size, and the time and memory of a conversion, itself. Its command writes only the file
   it is told to, and replaces one only with `--overwrite`, by a complete one with the same permissions.
   Its change lines quote the file's names and expressions: each is cut to a length and kept to one line of
   printable text, so that a name cannot forge a line in a log or send a terminal a command.

## Secure design principles applied
- **Economy of mechanism:** FEEL is an expression language without side effects, input or output. The cells,
  output entries, literal and boxed expressions of DMN files read the values they are given and compute values.
  They invoke only the functions the model defines (function definitions and business knowledge models, which
  the same interpreter evaluates within the same limits), FEEL's built-in functions, and the Java functions the
  application lists. The built-in functions compute values from their arguments, and none reads or writes anything,
  except `now()` and `today()`, which read the clock. Praecepta rejects PMML functions, and Java functions where there
  is no list ([DMN conformance](DMN-CONFORMANCE.md#known-deviations); why, in [Threats and risks](#threats-and-risks)).
  So evaluating a table or a graph cannot run code the application did not choose, and each built-in function's work, a
  regular expression's matching included, counts against the evaluation's limits. The engine has no runtime dependencies (JSpecify's annotations, which it is compiled
  with, are optional and hold no code).
- **Fail-safe defaults:** Praecepta rejects unsupported DMN features, unknown cell syntax and undeclared
  values; it does not ignore them. It reads a decision without logic but does not evaluate it, as its value is a
  person's to give. XML features are off unless needed.
- **Complete mediation:** every table goes through the same parser and validation, whatever its
  source.
- **Least privilege and least common mechanism:** no network, file (except reading the tables the
  caller or the application's settings name), process or reflection access at runtime, in the engine and
  in the integrations alike, but for what a Java function on the application's list does itself; no shared
  mutable state. Praecepta looks for a model's imports among the files
  the integrations load, or, at build time, in the model's own directory, never outside it, whatever its
  `locationURI` says; the engine reads only what the caller's `ImportResolver` gives it.
- **Open design:** everything, including the threat model and the fuzzing, is public.
- **Psychological acceptability:** validation errors name the decision, rule and column, so the safe
  path is also the easy one.

## Common weaknesses countered
| Weakness | How |
|---|---|
| CWE-611, XML external entities | DTDs disallowed, external entities disabled |
| CWE-776, entity expansion | DTDs disallowed; JDK secure-processing limits |
| CWE-20, improper input validation | Cells parsed against a grammar; value lists enforced; DMN elements checked |
| CWE-94, code injection (build plugins) | Identifiers sanitised; string literals and comment text escaped |
| CWE-470, a class or code chosen by external input | A Java function a model names is compared with the application's list; no class is loaded and no method found by name |
| CWE-400, resource exhaustion | Fuzzed parsers; JDK limits; a limit to what the conversion of a file of Camunda 7's writes; FIRST and PRIORITY validation is fast on large realistic tables, but a crafted table can still be slow |
| CWE-362, race conditions | Immutable engines, no shared mutable state |
| CWE-117, output not neutralised for logs (the converter of Camunda 7's files) | Control, format and line-breaking characters of a file's names written as escapes in its change lines |
| CWE-1104, unmaintained components | One third-party dependency Praecepta ships (Apache POI, in the loader and the build-time modules only; frameworks are the application's own), and JSpecify's nullness annotations, an optional dependency that no application needs at runtime, monitored by Dependabot and OSV |

## Evidence
- **Tests:** line coverage above 90% (the SonarCloud badge has the current figure); property-based tests
  compare the engine with a naive reference implementation; tests run on Java 21 and 25 on every pull
  request. An architecture test (`CodeRulesTest`) fails the build when the code uses something of the JDK that is not
  on its lists, which leave out reflection, classes found by name, and network, file and process access.
- **Fuzzing:** Jazzer targets for the cell parser, FEEL expressions, FEEL unary tests and the DMN reader
  (single tables, and whole decision models built into graphs and evaluated) run on every pull request that
  touches the engine (ClusterFuzzLite) and weekly for longer. Text that defines an external function is run with an empty
  list of Java functions too, and with two that fail the run if they get a value of a wrong type, or are called
  while a model is read or built. The converter of Camunda 7's files has a target too, run weekly. Every build replays
  their saved inputs.
- **Static analysis:** CodeQL, with GitHub's `security-and-quality` queries, and SonarCloud on every pull
  request. Both are required checks: SonarCloud's quality gate must pass, and a pull request with any open
  SonarCloud issue fails. Compiler warnings fail the build; Checkstyle enforces the code style.
- **Supply chain:** signed commits and releases, build provenance, CycloneDX SBOMs, reproducible
  builds verified independently by Reproducible Central, pinned workflow actions, least-privilege workflow tokens, OpenSSF Scorecard.
- **Process:** the OpenSSF Best Practices badge
  ([project 16426](https://www.bestpractices.dev/projects/16426)), a private vulnerability
  reporting channel, and a security policy with response times ([SECURITY.md](../SECURITY.md)).

## What one maintainer cannot provide
Praecepta has one maintainer. Three OpenSSF Scorecard checks stay below their maximum for that reason alone,
and no setting can raise them without stopping every change (as of 0.14, Scorecard 8.9 / 10, [#193](https://github.com/brunopacheco1/praecepta/issues/193)):

- **Branch-Protection (8).** The `main` ruleset already requires a pull request, signed commits, the build,
  REUSE, CodeQL, SonarCloud and dependency-review checks on an up-to-date branch, code-owner review, approval
  of the last push, and dismisses stale reviews; it forbids force pushes and deletion. Scorecard also wants
  two approvals and no bypass for administrators. GitHub does not let authors approve their own pull requests,
  so the maintainer merges through the administrators' bypass. Without it, nothing could be merged.
- **Code-Review (0).** No change has been approved by someone other than its author.
- **Contributors (3).** Every contributor so far works for one organisation.

The same holds the [Best Practices](https://www.bestpractices.dev/projects/16426) badge at silver: gold needs
a second maintainer. Finding one is on the [roadmap](ROADMAP.md#the-project-itself). The ruleset then gains
two required approvals and loses the bypass.
